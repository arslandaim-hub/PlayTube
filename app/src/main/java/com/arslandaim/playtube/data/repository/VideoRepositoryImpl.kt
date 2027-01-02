/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import android.util.LruCache
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.domain.model.*
import com.arslandaim.playtube.domain.repository.ChannelSubscriptionEnrichment
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.CaptionTrackResolver
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.*
import com.arslandaim.playtube.data.network.BoundedMemoryCookieJar
import com.arslandaim.playtube.data.network.ClientGateTracker
import com.arslandaim.playtube.data.network.InFlightRequestCoalescer
import com.arslandaim.playtube.data.network.InnerTubeFallbackClient
import com.arslandaim.playtube.data.network.ResolvedStreamCache
import com.arslandaim.playtube.data.network.YouTubeChannelPostsHelper
import com.arslandaim.playtube.di.ExtractorHttpClient
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VideoRepositoryImpl @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val initializer: NewPipeInitializer,
    private val resolvedStreamCache: ResolvedStreamCache,
    private val inFlightRequestCoalescer: InFlightRequestCoalescer,
    private val clientGateTracker: ClientGateTracker,
    private val cookieJar: BoundedMemoryCookieJar,
    @ExtractorHttpClient private val extractorHttpClient: OkHttpClient,
    private val innerTubeFallbackClient: InnerTubeFallbackClient,
    private val channelPostsHelper: YouTubeChannelPostsHelper
) : VideoRepository {
    private val commentsCache = LruCache<String, CommentsInfoItem>(100)
    private val videoDurationCache = LruCache<String, Long>(4000)
    private val knownShortIdsCache = LruCache<String, Boolean>(4000)
    private val longFormChannelCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<VideoItem>>>()
    private val fastStreamCacheLock = Any()
    private val fastStreamCache = object : LinkedHashMap<String, Pair<StreamBundle, Long>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<StreamBundle, Long>>?): Boolean {
            return size > MAX_FAST_STREAM_CACHE_ENTRIES
        }
    }
    private val inFlightFastRequests = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<StreamBundle?>>()
    private val fastRequestMutex = Mutex()

    private fun getFastCachedBundle(videoId: String): StreamBundle? = synchronized(fastStreamCacheLock) {
        val entry = fastStreamCache[videoId] ?: return null
        val (bundle, cachedAt) = entry
        if (System.currentTimeMillis() - cachedAt > FAST_STREAM_CACHE_TTL_MS || bundle.isExpired()) {
            fastStreamCache.remove(videoId)
            return null
        }
        bundle
    }

    private fun putFastCachedBundle(videoId: String, bundle: StreamBundle) = synchronized(fastStreamCacheLock) {
        fastStreamCache[videoId] = bundle to System.currentTimeMillis()
    }

    private fun evictFastCachedBundle(videoId: String) = synchronized(fastStreamCacheLock) {
        fastStreamCache.remove(videoId)
    }

    private suspend fun ensureInit() {
        initializer.ensureInitialized()
    }

    override suspend fun getFastPlayableStreamBundle(videoId: String, forceRefresh: Boolean): StreamBundle {
        if (videoId.isBlank()) throw IllegalArgumentException("Video ID cannot be blank")

        val isIncognito = preferencesManager.isIncognitoMode.first()
        if (forceRefresh) {
            resolvedStreamCache.evict(videoId)
            evictFastCachedBundle(videoId)
            return getStreamBundle(videoId, forceRefresh = true)
        }

        if (!isIncognito) {
            resolvedStreamCache.get(videoId)?.let { return it }
            getFastCachedBundle(videoId)?.let { return it }
        }

        if (clientGateTracker.isClientHealthy(FAST_PATH_CLIENT_PROFILE) && !clientGateTracker.isBotCheckCooldownActive()) {
            val fastBundle = coalesceFastFetch(videoId)
            if (fastBundle != null && (fastBundle.videoStreams.isNotEmpty() || fastBundle.dashVideoStreams.isNotEmpty())) {
                if (!isIncognito) {
                    putFastCachedBundle(videoId, fastBundle)
                }
                PTLog.d("VideoRepository", "Fast /player stream resolved for $videoId (skipping /next wait)")
                return fastBundle
            }
        }

        return getStreamBundle(videoId, forceRefresh = false)
    }

    override suspend fun cacheEnrichedStreamBundle(videoId: String, bundle: StreamBundle) {
        if (videoId.isBlank() || bundle.videoStreams.isEmpty()) return
        val isIncognito = preferencesManager.isIncognitoMode.first()
        if (!isIncognito) {
            resolvedStreamCache.put(videoId, bundle)
            evictFastCachedBundle(videoId)
        }
    }

    private suspend fun coalesceFastFetch(videoId: String): StreamBundle? {
        inFlightFastRequests[videoId]?.let { return it.await() }

        val newDeferred = CompletableDeferred<StreamBundle?>()
        val existing = fastRequestMutex.withLock {
            val current = inFlightFastRequests[videoId]
            if (current != null) {
                current
            } else {
                inFlightFastRequests[videoId] = newDeferred
                null
            }
        }
        if (existing != null) return existing.await()

        return try {
            val result = withContext(Dispatchers.IO) {
                innerTubeFallbackClient.fetchStreamBundle(videoId)
            }
            newDeferred.complete(result)
            result
        } catch (e: CancellationException) {
            newDeferred.cancel(e)
            throw e
        } catch (e: Throwable) {
            newDeferred.complete(null)
            PTLog.w("VideoRepository", "Fast /player fetch failed for $videoId: ${e.message}")
            null
        } finally {
            inFlightFastRequests.remove(videoId, newDeferred)
        }
    }

    override suspend fun getStreamBundle(videoId: String, forceRefresh: Boolean): StreamBundle {
        if (videoId.isBlank()) throw IllegalArgumentException("Video ID cannot be blank")
        
        ensureInit()
        val isIncognito = preferencesManager.isIncognitoMode.first()
        
        if (forceRefresh) {
            resolvedStreamCache.evict(videoId)
            evictFastCachedBundle(videoId)
        } else if (!isIncognito) {
            resolvedStreamCache.get(videoId)?.let { 
                return it 
            }
        }
        
        return inFlightRequestCoalescer.coalesce(videoId) {
            withContext(Dispatchers.IO) {
                var attemptedFreshSocketRetry = false
                while (true) {
                    try {
                        val service = ServiceList.YouTube
                        val videoUrl = Constants.YouTube.VIDEO_URL_PREFIX + videoId
                        val streamInfo = StreamInfo.getInfo(service, videoUrl)

                        val isLive = streamInfo.streamType == StreamType.LIVE_STREAM ||
                            streamInfo.streamType == StreamType.AUDIO_LIVE_STREAM ||
                            streamInfo.streamType.name == "LIVE"

                        val videoStreamsDeferred = async { extractVideoStreams(streamInfo, isLive) }
                        val dashVideoStreamsDeferred = async { extractDashVideoStreams(streamInfo, isLive) }
                        val audioStreamsDeferred = async { extractAudioStreams(streamInfo) }
                        val subtitlesDeferred = async { extractSubtitles(streamInfo) }

                        val bestAudioStream = selectBestAudioStream(streamInfo)
                        val lowBitrateAudioStream = selectLowBitrateAudioStream(streamInfo)

                        val videoStreams = videoStreamsDeferred.await()
                        val dashVideoStreams = dashVideoStreamsDeferred.await()
                        val durationMs = resolveDurationMs(streamInfo)
                        val isUpcoming = isUpcomingStream(
                            isLive = isLive,
                            hasPlayableStreams = videoStreams.isNotEmpty() || dashVideoStreams.isNotEmpty(),
                            viewCount = streamInfo.viewCount
                        )
                        val scheduledStartTime = if (isUpcoming) {
                            streamInfo.uploadDate?.offsetDateTime()?.toString() ?: streamInfo.textualUploadDate
                        } else null

                        val relatedVideos = streamInfo.relatedItems
                            ?.filterIsInstance<StreamInfoItem>()
                            ?.map { mapToVideoItem(it) } ?: emptyList()
                        val firstRelatedId = relatedVideos.firstOrNull { it.id.isNotBlank() && it.id != videoId }?.id
                        val nextRelatedPage = firstRelatedId?.let {
                            Page(Constants.YouTube.VIDEO_URL_PREFIX + it, it)
                        }

                        val bundle = StreamBundle(
                            videoStreams = videoStreams,
                            audioStreams = audioStreamsDeferred.await(),
                            title = streamInfo.name ?: "Unknown",
                            uploaderName = streamInfo.uploaderName ?: "Unknown",
                            uploaderUrl = streamInfo.uploaderUrl,
                            uploaderThumbnailUrl = streamInfo.uploaderAvatars.maxByOrNull { it.width }?.url ?: streamInfo.uploaderAvatars.firstOrNull()?.url,
                            uploaderSubscriberCount = streamInfo.uploaderSubscriberCount,
                            description = VideoUtils.sanitizeDescription(streamInfo.description?.content()),
                            viewCount = streamInfo.viewCount,
                            likeCount = streamInfo.likeCount,
                            uploadDate = streamInfo.textualUploadDate ?: streamInfo.uploadDate?.offsetDateTime()?.toLocalDate()?.toString(),
                            thumbnailUrl = streamInfo.thumbnails.maxByOrNull { it.width }?.url ?: VideoUtils.getBestThumbnailUrl(videoId),
                            isLive = isLive,
                            isUpcoming = isUpcoming,
                            scheduledStartTime = scheduledStartTime,
                            relatedVideos = relatedVideos,
                            nextRelatedVideosPage = nextRelatedPage,
                            bestAudioStreamUrl = bestAudioStream?.url,
                            lowBitrateAudioStreamUrl = lowBitrateAudioStream?.url ?: bestAudioStream?.url,
                            subtitles = subtitlesDeferred.await(),
                            durationMs = durationMs,
                            dashVideoStreams = dashVideoStreams,
                            category = streamInfo.category?.trim()?.takeIf { it.isNotBlank() },
                            tags = streamInfo.tags?.map { it.trim() }?.filter { it.isNotBlank() }?.take(25) ?: emptyList()
                        )

                        val resolvedBundle = if (bundle.videoStreams.isEmpty() && !bundle.isUpcoming) {
                            val fallback = innerTubeFallbackClient.fetchStreamBundle(videoId)
                            if (fallback != null && fallback.videoStreams.isNotEmpty()) {
                                PTLog.w("VideoRepository", "NewPipe returned empty streams for $videoId; merged IOS_PRODUCER fallback streams")
                                bundle.copy(
                                    videoStreams = fallback.videoStreams,
                                    dashVideoStreams = fallback.dashVideoStreams,
                                    audioStreams = bundle.audioStreams.ifEmpty { fallback.audioStreams },
                                    bestAudioStreamUrl = bundle.bestAudioStreamUrl ?: fallback.bestAudioStreamUrl,
                                    lowBitrateAudioStreamUrl = bundle.lowBitrateAudioStreamUrl ?: fallback.lowBitrateAudioStreamUrl,
                                    clientUserAgent = fallback.clientUserAgent,
                                    durationMs = if (bundle.durationMs > 0L) bundle.durationMs else fallback.durationMs
                                )
                            } else {
                                bundle
                            }
                        } else {
                            bundle
                        }

                        if (!isIncognito && resolvedBundle.videoStreams.isNotEmpty()) {
                            resolvedStreamCache.put(videoId, resolvedBundle)
                            evictFastCachedBundle(videoId)
                        }
                        clientGateTracker.clearBotCheckCooldown()
                        return@withContext resolvedBundle
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val botCheck = isBotCheckError(e)
                        val transientSession = isTransientSessionError(e)
                        if (botCheck || transientSession) {
                            // Evict the flagged/stale HTTP/2 session (equivalent to toggling Wi-Fi off/on)
                            runCatching { extractorHttpClient.connectionPool.evictAll() }
                            cookieJar.clearAllYouTubeCookies()
                            val canRetry = !attemptedFreshSocketRetry &&
                                (!botCheck || !clientGateTracker.isBotCheckCooldownActive())
                            if (canRetry) {
                                attemptedFreshSocketRetry = true
                                PTLog.w("VideoRepository", "Transient/bot-check failure for $videoId; evicted pool and retrying once on fresh socket")
                                delay(350L)
                                continue
                            }
                            if (botCheck) {
                                clientGateTracker.recordBotCheck()
                            }
                        }

                        if (shouldTryFallbackClient(e)) {
                            val fallbackBundle = innerTubeFallbackClient.fetchStreamBundle(videoId)
                            if (fallbackBundle != null && fallbackBundle.videoStreams.isNotEmpty()) {
                                PTLog.w("VideoRepository", "Primary VISIONOS extraction failed for $videoId (${e.message}); recovered via IOS_PRODUCER fallback")
                                if (!isIncognito) resolvedStreamCache.put(videoId, fallbackBundle)
                                if (!botCheck) clientGateTracker.clearBotCheckCooldown()
                                return@withContext fallbackBundle
                            }
                        }

                        PTLog.e("VideoRepository", "Error fetching stream bundle for $videoId", e)
                        throw e
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                throw IllegalStateException("Unreachable")
            }
        }
    }

    private fun isBotCheckError(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.take(8).any { cause ->
            if (cause is SignInConfirmNotBotException || cause is ReCaptchaException) {
                true
            } else {
                val msg = cause.message.orEmpty()
                if (msg.contains("confirm your age", ignoreCase = true)) {
                    false
                } else {
                    msg.contains("not a bot", ignoreCase = true) ||
                        msg.contains("LOGIN_REQUIRED", ignoreCase = true) ||
                        msg.contains("Sign in to confirm", ignoreCase = true)
                }
            }
        }
    }

    private fun isTransientSessionError(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.take(8).any { cause ->
            val msg = cause.message.orEmpty()
            msg.contains("page needs to be reloaded", ignoreCase = true) ||
                msg.contains("player response is not valid", ignoreCase = true) ||
                msg.contains("visitor_id", ignoreCase = true)
        }
    }

    private fun shouldTryFallbackClient(error: Throwable): Boolean {
        val chain = generateSequence(error) { it.cause }.take(8).toList()
        val isPermanentRestriction = chain.any { cause ->
            cause is PrivateContentException ||
                cause is AgeRestrictedContentException ||
                cause is GeographicRestrictionException ||
                cause.message.orEmpty().let { msg ->
                    msg.contains("confirm your age", ignoreCase = true) ||
                        msg.contains("this video is private", ignoreCase = true) ||
                        msg.contains("has been removed", ignoreCase = true) ||
                        msg.contains("account associated with this video has been terminated", ignoreCase = true) ||
                        msg.contains("copyright claim", ignoreCase = true)
                }
        }
        if (isPermanentRestriction) return false

        val isOfflineNetworkError = chain.any { cause ->
            cause is UnknownHostException ||
                cause is ConnectException ||
                cause is NoRouteToHostException
        }
        if (isOfflineNetworkError) return false

        return chain.any { cause ->
            cause is ContentNotAvailableException ||
                cause is ExtractionException ||
                isBotCheckError(cause) ||
                isTransientSessionError(cause)
        }
    }

    private fun resolveDurationMs(streamInfo: StreamInfo): Long {
        val approxFromVideo = streamInfo.videoOnlyStreams
            ?.firstOrNull { (it.itagItem?.approxDurationMs ?: 0L) > 0L }
            ?.itagItem?.approxDurationMs
        if (approxFromVideo != null && approxFromVideo > 0L) return approxFromVideo

        val approxFromAudio = streamInfo.audioStreams
            ?.firstOrNull { (it.itagItem?.approxDurationMs ?: 0L) > 0L }
            ?.itagItem?.approxDurationMs
        if (approxFromAudio != null && approxFromAudio > 0L) return approxFromAudio

        return streamInfo.duration.takeIf { it > 0L }?.times(1000L) ?: 0L
    }

    private fun mapAdaptiveVideoStream(stream: VideoStream, qualityLabel: String): StreamItem {
        val suffix = stream.format?.suffix ?: "webm"
        val resolvedMime = stream.format?.mimeType?.takeIf { it.isNotBlank() }
            ?: if (suffix.equals("webm", ignoreCase = true)) "video/webm" else "video/mp4"
        return StreamItem(
            url = stream.url ?: "",
            quality = qualityLabel,
            format = suffix,
            isAdaptive = true,
            bitrate = stream.bitrate.coerceAtLeast(0),
            width = stream.width.coerceAtLeast(0),
            height = stream.height.coerceAtLeast(0),
            fps = stream.fps.coerceAtLeast(0),
            codec = stream.codec,
            mimeType = resolvedMime,
            itag = stream.itag,
            initStart = stream.initStart,
            initEnd = stream.initEnd,
            indexStart = stream.indexStart,
            indexEnd = stream.indexEnd
        )
    }

    private fun extractDashVideoStreams(streamInfo: StreamInfo, isLive: Boolean): List<StreamItem> {
        if (isLive) return emptyList()
        return streamInfo.videoOnlyStreams
            ?.asSequence()
            ?.filter { !it.url.isNullOrBlank() && it.url?.contains("source=yt_otf") != true }
            ?.map { stream ->
                val res = stream.getResolution().takeIf { it.isNotBlank() } ?: "${stream.height}p"
                mapAdaptiveVideoStream(stream, res)
            }
            ?.filter { it.hasDashByteRanges }
            ?.sortedWith(
                compareByDescending<StreamItem> { VideoUtils.parseResolutionHeight(it.quality) }
                    .thenByDescending { it.fps }
                    .thenByDescending { it.bitrate }
            )
            ?.toList()
            ?: emptyList()
    }

    private fun extractVideoStreams(streamInfo: StreamInfo, isLive: Boolean): List<StreamItem> {
        val streamsMap = mutableMapOf<String, StreamItem>()
        if (isLive) {
            val liveUrl = streamInfo.hlsUrl?.takeIf { it.isNotBlank() }
                ?: streamInfo.dashMpdUrl?.takeIf { it.isNotBlank() }
            liveUrl?.let { url ->
                val format = if (url == streamInfo.dashMpdUrl) "mpd" else "m3u8"
                val item = StreamItem(url = url, quality = "Auto (Live)", format = format, isAdaptive = false)
                streamsMap[item.quality] = item
            }
        } else {
            // 1. Progressive (muxed) streams as initial fallback
            streamInfo.videoStreams
                ?.filter { !it.url.isNullOrBlank() }
                ?.forEach {
                    val res = it.getResolution() ?: "Unknown"
                    streamsMap[res] = StreamItem(
                        url = it.url ?: "",
                        quality = res,
                        format = it.format?.suffix ?: "mp4",
                        isAdaptive = false,
                        bitrate = it.bitrate.coerceAtLeast(0),
                        width = it.width.coerceAtLeast(0),
                        height = it.height.coerceAtLeast(0),
                        fps = it.fps.coerceAtLeast(0),
                        codec = it.codec,
                        mimeType = it.format?.mimeType,
                        itag = it.itag
                    )
                }

            // 2. Adaptive video-only streams override progressive streams across all resolutions.
            // Prefer WebM (VP9) first because MatroskaExtractor starts immediately on chunked SABR byte-range streams
            // with C.LENGTH_UNSET without requiring end-of-file moov atom seeks, then MP4 (AVC1), and avoid yt_otf streams.
            streamInfo.videoOnlyStreams
                ?.filter { !it.url.isNullOrBlank() }
                ?.groupBy { it.getResolution() ?: "Unknown" }
                ?.forEach { (res, group) ->
                    val height = VideoUtils.parseResolutionHeight(res)
                    val nonOtfGroup = group.filter { it.url?.contains("source=yt_otf") != true }
                    val candidates = nonOtfGroup.ifEmpty { group }
                    val bestAdaptive = candidates.maxWithOrNull(
                        compareBy<VideoStream> { stream ->
                            val codec = stream.codec?.lowercase() ?: ""
                            val suffix = stream.format?.suffix?.lowercase() ?: ""
                            when {
                                codec.startsWith("vp9") || codec.startsWith("vp09") || suffix == "webm" -> 3
                                codec.startsWith("avc1") || (suffix == "mp4" && !codec.startsWith("av01")) -> 2
                                else -> 1
                            }
                        }.thenBy { stream ->
                            // For <= 480p tiers, prefer efficient lower-bitrate variants for slow connections;
                            // for HD tiers (>= 720p), prefer highest quality bitrate.
                            if (height in 1..480 && stream.bitrate > 0) -stream.bitrate else stream.bitrate
                        }
                    )
                    if (bestAdaptive != null) {
                        streamsMap[res] = mapAdaptiveVideoStream(bestAdaptive, res)
                    }
                }

            // 3. Fallback to HLS/DASH manifest if no direct streams were extracted
            if (streamsMap.isEmpty()) {
                val fallbackUrl = streamInfo.hlsUrl?.takeIf { it.isNotBlank() }
                    ?: streamInfo.dashMpdUrl?.takeIf { it.isNotBlank() }
                fallbackUrl?.let { url ->
                    val format = if (url == streamInfo.dashMpdUrl) "mpd" else "m3u8"
                    streamsMap["Auto"] = StreamItem(url = url, quality = "Auto", format = format, isAdaptive = false)
                }
            }
        }
        val streams = streamsMap.values.toMutableList()
        if (!isLive) {
            streams.sortWith(
                compareByDescending<StreamItem> { VideoUtils.parseResolutionHeight(it.quality) }
                    .thenByDescending { VideoUtils.isHighFrameRate(it.quality) }
            )
        }
        return streams
    }

    private fun extractAudioStreams(streamInfo: StreamInfo): List<StreamItem> {
        val streams = streamInfo.audioStreams?.filter { !it.url.isNullOrBlank() } ?: return emptyList()

        val distinctLocales = streams.mapNotNull { it.audioLocale?.language }.filter { it.isNotBlank() }.distinct()
        val hasDubbedOrDescriptive = streams.any {
            it.audioTrackType == AudioTrackType.DUBBED ||
            it.audioTrackType == AudioTrackType.DESCRIPTIVE ||
            (it.audioTrackName?.contains("dubbed", ignoreCase = true) == true || it.audioTrackName?.contains("descriptive", ignoreCase = true) == true)
        }
        val hasMultipleTracks = distinctLocales.size > 1 || hasDubbedOrDescriptive

        // Group streams by (locale, trackType, format) and pick the highest bitrate stream for each format
        // Keeping both m4a and webm per track ensures adaptive MP4 and WebM downloads always have a compatible audio stream to mux
        val distinctTracks = streams.groupBy {
            val lang = it.audioLocale?.toLanguageTag() ?: it.audioLocale?.language ?: "default"
            val type = it.audioTrackType?.name ?: it.audioTrackName ?: "default"
            val format = it.format?.suffix?.lowercase() ?: "m4a"
            "$lang:$type:$format"
        }.values.mapNotNull { trackGroup ->
            trackGroup.maxByOrNull { it.averageBitrate }
        }

        // Sort distinct tracks: ORIGINAL first, non-dubbed second, English/system locale third, highest bitrate fourth
        val sortedTracks = distinctTracks.sortedWith(
            compareByDescending<AudioStream> { it.audioTrackType == AudioTrackType.ORIGINAL }
                .thenByDescending { it.audioTrackType != AudioTrackType.DUBBED }
                .thenByDescending { it.audioLocale?.language == "en" }
                .thenByDescending { it.averageBitrate }
                .thenBy { it.audioLocale?.displayName ?: it.audioTrackName ?: "" }
        )

        return sortedTracks.map {
            val bitrateKbps = it.averageBitrate.takeIf { b -> b > 0 } ?: 128
            val langName = it.audioLocale?.displayName?.replaceFirstChar { c -> c.uppercase() }
                ?: it.audioLocale?.displayLanguage?.replaceFirstChar { c -> c.uppercase() }
            val trackType = when (it.audioTrackType?.name) {
                "ORIGINAL" -> "Original"
                "DUBBED" -> "Dubbed"
                "DESCRIPTIVE" -> "Descriptive"
                else -> it.audioTrackName
            }
            val labelParts = mutableListOf<String>()
            if (hasMultipleTracks) {
                if (!langName.isNullOrBlank()) labelParts.add(langName)
                if (!trackType.isNullOrBlank() && !labelParts.contains(trackType)) labelParts.add("($trackType)")
            }
            labelParts.add("${bitrateKbps}kbps")

            val displayQuality = labelParts.joinToString(" ")
            val suffix = it.format?.suffix ?: "m4a"
            val resolvedMime = it.format?.mimeType?.takeIf { m -> m.isNotBlank() }
                ?: if (suffix.equals("webm", ignoreCase = true) || suffix.equals("opus", ignoreCase = true)) {
                    "audio/webm"
                } else {
                    "audio/mp4"
                }
            val effectiveBitrate = it.bitrate.takeIf { b -> b > 0 } ?: (bitrateKbps * 1000)

            StreamItem(
                url = it.url ?: "",
                quality = displayQuality,
                format = suffix,
                languageTag = it.audioLocale?.toLanguageTag() ?: it.audioLocale?.language,
                trackType = it.audioTrackType?.name ?: it.audioTrackName ?: "ORIGINAL",
                bitrate = effectiveBitrate,
                codec = it.codec,
                mimeType = resolvedMime,
                itag = it.itag,
                initStart = it.initStart,
                initEnd = it.initEnd,
                indexStart = it.indexStart,
                indexEnd = it.indexEnd
            )
        }
    }

    private fun extractSubtitles(streamInfo: StreamInfo): List<SubtitleItem> {
        return streamInfo.subtitles?.map { sub ->
            val rawLang = (sub.languageTag ?: "und").lowercase(java.util.Locale.ROOT)
            val trackId = "$rawLang:${if (sub.isAutoGenerated) "asr" else "manual"}"
            val (normalizedUrl, mimeType) = CaptionTrackResolver.normalizeSubtitleUrl(
                rawUrl = sub.url ?: "",
                format = sub.format?.suffix
            )
            val formatSuffix = if (mimeType == androidx.media3.common.MimeTypes.APPLICATION_TTML) "ttml" else (sub.format?.suffix ?: "vtt")
            val label = CaptionTrackResolver.buildDisplayLabel(rawLang, sub.isAutoGenerated)

            SubtitleItem(
                id = trackId,
                url = normalizedUrl,
                languageTag = rawLang,
                format = formatSuffix,
                isAutoGenerated = sub.isAutoGenerated,
                name = label
            )
        }?.sortedWith(compareBy({ it.isAutoGenerated }, { it.languageTag })) ?: emptyList()
    }

    private fun selectBestAudioStream(streamInfo: StreamInfo): AudioStream? {
        val streams = streamInfo.audioStreams ?: return null
        val originals = streams.filter { it.audioTrackType == AudioTrackType.ORIGINAL }
        if (originals.isNotEmpty()) {
            return originals.maxByOrNull { it.averageBitrate }
        }
        val nonDubbed = streams.filter {
            it.audioTrackType != AudioTrackType.DUBBED &&
            it.audioTrackType != AudioTrackType.DESCRIPTIVE &&
            (it.audioTrackName == null || it.audioTrackName?.contains("dubbed", ignoreCase = true) == false)
        }
        val candidatePool = if (nonDubbed.isNotEmpty()) nonDubbed else streams

        return candidatePool.filter { it.audioLocale?.language == "en" }.maxByOrNull { it.averageBitrate }
            ?: candidatePool.maxByOrNull { it.averageBitrate }
    }

    /**
     * Selects a lightweight (~48-64 kbps Opus/WebM) original-language audio stream
     * for instant startup on slow connections and inline feed previews.
     */
    private fun selectLowBitrateAudioStream(streamInfo: StreamInfo): AudioStream? {
        val streams = streamInfo.audioStreams?.filter { !it.url.isNullOrBlank() } ?: return null
        val originals = streams.filter { it.audioTrackType == AudioTrackType.ORIGINAL }
        val nonDubbed = streams.filter {
            it.audioTrackType != AudioTrackType.DUBBED &&
                it.audioTrackType != AudioTrackType.DESCRIPTIVE &&
                (it.audioTrackName == null || !it.audioTrackName!!.contains("dubbed", ignoreCase = true))
        }
        val candidatePool = when {
            originals.isNotEmpty() -> originals
            nonDubbed.isNotEmpty() -> nonDubbed
            else -> streams
        }
        val preferredLocalePool = candidatePool.filter { it.audioLocale?.language == "en" }.ifEmpty { candidatePool }
        return preferredLocalePool.minWithOrNull(
            compareBy<AudioStream> { stream ->
                val suffix = stream.format?.suffix?.lowercase() ?: ""
                val codec = stream.codec?.lowercase() ?: ""
                if (suffix == "webm" || codec.contains("opus")) 0 else 1
            }.thenBy { stream ->
                if (stream.averageBitrate > 0) stream.averageBitrate else Int.MAX_VALUE
            }
        )
    }

    override suspend fun getCachedStreamBundle(videoId: String): StreamBundle? {
        return resolvedStreamCache.get(videoId)
    }

    override suspend fun preloadStreamBundle(videoId: String) {
        if (videoId.isBlank()) return
        if (clientGateTracker.isBotCheckCooldownActive()) {
            PTLog.d("VideoRepository", "Skipping preload for $videoId (bot-check cooldown active)")
            return
        }
        if (resolvedStreamCache.get(videoId) != null) return
        try { getStreamBundle(videoId, forceRefresh = false) } catch (e: Exception) { PTLog.w("VideoRepository", "Preload failed for $videoId: ${e.message}") }
    }

    override suspend fun fetchNextRelatedPage(videoId: String, page: Page): PaginatedList<VideoItem> {
        ensureInit()
        if (clientGateTracker.isBotCheckCooldownActive()) {
            PTLog.d("VideoRepository", "Skipping next related page fetch during bot-check cooldown")
            return PaginatedList(emptyList(), null)
        }
        return withContext(Dispatchers.IO) {
            try {
                val seedVideoId = page.id?.takeIf { it.isNotBlank() }
                    ?: VideoUtils.extractVideoId(page.url)
                if (seedVideoId.isBlank()) return@withContext PaginatedList(emptyList(), null)

                val bundle = getStreamBundle(seedVideoId, forceRefresh = false)
                val items = bundle.relatedVideos.filter { it.id.isNotBlank() && it.id != videoId && it.id != seedVideoId }
                val nextSeedId = items.firstOrNull()?.id
                val nextPage = nextSeedId?.let { Page(Constants.YouTube.VIDEO_URL_PREFIX + it, it) }
                PaginatedList(items, nextPage)
            } catch (e: Exception) {
                PTLog.w("VideoRepository", "Failed to fetch next related videos page for $videoId: ${e.message}")
                PaginatedList(emptyList(), null)
            }
        }
    }

    override suspend fun getChannelInfo(channelUrl: String): ChannelInfoBasic {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val finalUrl = if (channelUrl.startsWith("UC") && !channelUrl.contains("/")) Constants.YouTube.CHANNEL_URL_PREFIX + channelUrl else channelUrl
                val info = ChannelInfo.getInfo(ServiceList.YouTube, finalUrl)
                ChannelInfoBasic(id = info.id ?: "", name = info.name ?: "Unknown", avatarUrl = info.avatars?.find { it.width in 150..300 }?.url ?: info.avatars?.firstOrNull()?.url, subscriberCount = info.subscriberCount)
            } catch (e: Exception) {
                PTLog.e("VideoRepository", "Error fetching channel info for $channelUrl", e)
                throw e
            }
        }
    }

    override fun getCachedVideoDuration(videoId: String): Long? {
        if (videoId.isBlank()) return null
        return videoDurationCache.get(videoId)
    }

    override fun isKnownShort(videoId: String): Boolean {
        if (videoId.isBlank()) return false
        return knownShortIdsCache.get(videoId) == true
    }

    override suspend fun getChannelVideoDurations(channelId: String): Map<String, Long> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val cid = normalizeChannelId(channelId)

            // Fast single-request path: YouTube's built-in UU<channelId> uploads playlist returns
            // up to 100 recent videos + Shorts with exact durations in 1 InnerTube request.
            if (cid != null) {
                try {
                    val uploadsPlaylistUrl = "https://www.youtube.com/playlist?list=UU${cid.substring(2)}"
                    val info = PlaylistInfo.getInfo(ServiceList.YouTube, uploadsPlaylistUrl)
                    val durations = extractAndCacheDurations(info.relatedItems.filterIsInstance<StreamInfoItem>())
                    if (durations.isNotEmpty()) {
                        return@withContext durations
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PTLog.d("VideoRepository", "Uploads playlist duration lookup fallback for $cid: ${e.message}")
                }
            }

            // Fallback: fetch only the /videos channel tab (skipping playlists)
            try {
                val items = fetchChannelVideosTabItems(channelId).first
                extractAndCacheDurations(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("VideoRepository", "Failed to fetch channel video durations for $channelId: ${e.message}")
                emptyMap()
            }
        }
    }

    override suspend fun getChannelSubscriptionEnrichment(channelId: String): ChannelSubscriptionEnrichment {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val cid = normalizeChannelId(channelId)
            var uushShortIds: Set<String> = emptySet()

            if (cid != null) {
                val uploadsDeferred = async {
                    try {
                        val uploadsPlaylistUrl = "https://www.youtube.com/playlist?list=UU${cid.substring(2)}"
                        val info = PlaylistInfo.getInfo(ServiceList.YouTube, uploadsPlaylistUrl)
                        extractSubscriptionEnrichment(info.relatedItems.filterIsInstance<StreamInfoItem>())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PTLog.d("VideoRepository", "UU uploads enrichment fallback for $cid: ${e.message}")
                        null
                    }
                }

                // Authoritative server-side Shorts playlist for the channel (catches untagged 1-3 min Shorts).
                // Channels with zero Shorts may return 404/ContentNotAvailableException, which is expected.
                val shortsDeferred = async {
                    try {
                        val shortsPlaylistUrl = "https://www.youtube.com/playlist?list=UUSH${cid.substring(2)}"
                        val info = PlaylistInfo.getInfo(ServiceList.YouTube, shortsPlaylistUrl)
                        val ids = HashSet<String>()
                        for (item in info.relatedItems.filterIsInstance<StreamInfoItem>()) {
                            val vId = VideoUtils.extractVideoId(item.url)
                            if (vId.isNotBlank()) {
                                ids.add(vId)
                                knownShortIdsCache.put(vId, true)
                            }
                        }
                        ids
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptySet()
                    }
                }

                val uploadsResult = uploadsDeferred.await()
                uushShortIds = shortsDeferred.await()
                if (uploadsResult != null && (uploadsResult.durations.isNotEmpty() || uploadsResult.shortVideoIds.isNotEmpty())) {
                    return@withContext ChannelSubscriptionEnrichment(
                        durations = uploadsResult.durations,
                        shortVideoIds = uploadsResult.shortVideoIds + uushShortIds
                    )
                }
            }

            try {
                val items = fetchChannelVideosTabItems(channelId).first
                val fallback = extractSubscriptionEnrichment(items)
                ChannelSubscriptionEnrichment(
                    durations = fallback.durations,
                    shortVideoIds = fallback.shortVideoIds + uushShortIds
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("VideoRepository", "Failed to fetch subscription enrichment for $channelId: ${e.message}")
                ChannelSubscriptionEnrichment(shortVideoIds = uushShortIds)
            }
        }
    }

    override suspend fun getChannelLongFormVideos(channelId: String, limit: Int): List<VideoItem> {
        if (limit <= 0) return emptyList()
        ensureInit()
        return withContext(Dispatchers.IO) {
            val cid = normalizeChannelId(channelId)
            val cacheKey = cid ?: channelId.trim()
            val now = System.currentTimeMillis()

            longFormChannelCache[cacheKey]?.let { (cachedAt, cachedVideos) ->
                if (now - cachedAt <= LONG_FORM_CACHE_TTL_MS) {
                    return@withContext cachedVideos
                        .filter { !it.isShort && !VideoUtils.isShort(it) && !isKnownShort(it.id) }
                        .take(limit)
                }
            }

            var resolved: List<VideoItem> = emptyList()

            // Fast single-request path: UULF<channelId> contains strictly long-form channel videos (no Shorts).
            if (cid != null) {
                try {
                    val longFormPlaylistUrl = "https://www.youtube.com/playlist?list=UULF${cid.substring(2)}"
                    val info = PlaylistInfo.getInfo(ServiceList.YouTube, longFormPlaylistUrl)
                    val fallbackUploaderUrl = info.uploaderUrl?.takeIf { it.isNotBlank() }
                        ?: (Constants.YouTube.CHANNEL_URL_PREFIX + cid)
                    val fallbackUploaderName = info.uploaderName?.takeIf { it.isNotBlank() }
                    val fallbackAvatar = info.uploaderAvatars?.firstOrNull()?.url

                    resolved = info.relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .map { item ->
                            val mapped = mapToVideoItem(item, fallbackAvatar)
                            mapped.copy(
                                uploaderUrl = mapped.uploaderUrl?.takeIf { it.isNotBlank() } ?: fallbackUploaderUrl,
                                uploaderName = if (mapped.uploaderName == "Unknown" && fallbackUploaderName != null) {
                                    fallbackUploaderName
                                } else {
                                    mapped.uploaderName
                                }
                            )
                        }
                        .filter { !it.isShort && !VideoUtils.isShort(it) && !isKnownShort(it.id) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PTLog.d("VideoRepository", "UULF long-form playlist fallback for $cid: ${e.message}")
                }
            }

            // Fallback (or when channel only has livestreams/VODs not in UULF): query /videos tab only (no /playlists).
            if (resolved.isEmpty()) {
                try {
                    val (items, avatar) = fetchChannelVideosTabItems(channelId)
                    val fallbackUrl = if (cid != null) Constants.YouTube.CHANNEL_URL_PREFIX + cid else channelId
                    resolved = items
                        .map { item ->
                            val mapped = mapToVideoItem(item, avatar)
                            mapped.copy(uploaderUrl = mapped.uploaderUrl?.takeIf { it.isNotBlank() } ?: fallbackUrl)
                        }
                        .filter { !it.isShort && !VideoUtils.isShort(it) && !isKnownShort(it.id) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PTLog.w("VideoRepository", "Failed to fetch long-form videos for $channelId: ${e.message}")
                }
            }

            if (longFormChannelCache.size >= MAX_LONG_FORM_CHANNEL_CACHE_ENTRIES) {
                val cutoff = now - LONG_FORM_CACHE_TTL_MS
                val expiredKeys = longFormChannelCache.entries
                    .filter { it.value.first < cutoff }
                    .map { it.key }
                expiredKeys.forEach { longFormChannelCache.remove(it) }
                if (longFormChannelCache.size >= MAX_LONG_FORM_CHANNEL_CACHE_ENTRIES) {
                    longFormChannelCache.keys.firstOrNull()?.let { longFormChannelCache.remove(it) }
                }
            }
            longFormChannelCache[cacheKey] = now to resolved.take(50)
            resolved.take(limit)
        }
    }

    private fun normalizeChannelId(channelIdOrUrl: String): String? {
        val trimmed = channelIdOrUrl.trim()
        val cid = if (trimmed.startsWith("UC") && !trimmed.contains("/")) {
            trimmed
        } else {
            VideoUtils.extractChannelId(trimmed)
        }
        return cid?.takeIf { it.startsWith("UC") && it.length > 2 }
    }

    private fun fetchChannelVideosTabItems(channelIdOrUrl: String): Pair<List<StreamInfoItem>, String?> {
        val finalUrl = if (channelIdOrUrl.startsWith("UC") && !channelIdOrUrl.contains("/")) {
            Constants.YouTube.CHANNEL_URL_PREFIX + channelIdOrUrl
        } else {
            channelIdOrUrl
        }
        val info = ChannelInfo.getInfo(ServiceList.YouTube, finalUrl)
        val avatar = info.avatars?.find { it.width in 150..300 }?.url ?: info.avatars?.firstOrNull()?.url
        val handler = info.tabs.find { it.url.endsWith("/videos") || it.url.contains("flow=grid") }
            ?: ServiceList.YouTube.channelTabLHFactory.fromUrl(info.url + "/videos")
        val extractor = ServiceList.YouTube.getChannelTabExtractor(handler)
        extractor.fetchPage()
        return extractor.initialPage.items.filterIsInstance<StreamInfoItem>() to avatar
    }

    private fun extractAndCacheDurations(items: List<StreamInfoItem>): Map<String, Long> {
        return extractSubscriptionEnrichment(items).durations
    }

    private fun extractSubscriptionEnrichment(items: List<StreamInfoItem>): ChannelSubscriptionEnrichment {
        val durations = HashMap<String, Long>(items.size)
        val shortIds = HashSet<String>()
        for (item in items) {
            val vId = VideoUtils.extractVideoId(item.url)
            if (vId.isBlank()) continue
            if (item.duration > 0L) {
                durations[vId] = item.duration
                videoDurationCache.put(vId, item.duration)
            }
            if (VideoUtils.isShort(item)) {
                shortIds.add(vId)
                knownShortIdsCache.put(vId, true)
            }
        }
        return ChannelSubscriptionEnrichment(
            durations = durations,
            shortVideoIds = shortIds
        )
    }

    override suspend fun getChannelDetails(channelUrl: String): ChannelDetails {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val finalUrl = normalizeChannelUrl(channelUrl)
                val info = ChannelInfo.getInfo(ServiceList.YouTube, finalUrl)
                val avatar = info.avatars?.find { it.width in 150..300 }?.url ?: info.avatars?.firstOrNull()?.url

                val videosTask = async {
                    try {
                        val handler = info.tabs.find { it.url.endsWith("/videos") || it.url.contains("flow=grid") }
                            ?: ServiceList.YouTube.channelTabLHFactory.fromUrl(info.url.trimEnd('/') + "/videos")
                        val extractor = ServiceList.YouTube.getChannelTabExtractor(handler)
                        extractor.fetchPage()
                        val page = extractor.initialPage
                        val mapped = page.items
                            .filterIsInstance<StreamInfoItem>()
                            .map { mapToVideoItem(it, avatar) }
                            .filter { !it.isShort && !VideoUtils.isShort(it) }
                        Pair(mapped, if (page.hasNextPage()) page.nextPage else null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PTLog.w("VideoRepository", "Failed to fetch channel videos", e)
                        Pair(emptyList<VideoItem>(), null)
                    }
                }

                val playlistsTask = async {
                    try {
                        val handler = info.tabs.find { it.url.endsWith("/playlists") }
                            ?: ServiceList.YouTube.channelTabLHFactory.fromUrl(info.url.trimEnd('/') + "/playlists")
                        val extractor = ServiceList.YouTube.getChannelTabExtractor(handler)
                        extractor.fetchPage()
                        val page = extractor.initialPage
                        val mapped = page.items.filterIsInstance<PlaylistInfoItem>().map(::mapToPlaylistItem)
                        Pair(mapped, if (page.hasNextPage()) page.nextPage else null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PTLog.w("VideoRepository", "Failed to fetch channel playlists", e)
                        Pair(emptyList<PlaylistItem>(), null)
                    }
                }

                val (videos, nextPage) = videosTask.await()
                val (playlists, nextPlaylistsPage) = playlistsTask.await()
                ChannelDetails(
                    id = info.id ?: "",
                    name = info.name ?: "Unknown",
                    description = info.description,
                    bannerUrl = info.banners?.find { it.width in 800..1500 }?.url ?: info.banners?.firstOrNull()?.url,
                    avatarUrl = avatar,
                    subscriberCount = info.subscriberCount,
                    videos = videos,
                    nextVideosPage = nextPage,
                    playlists = playlists,
                    nextPlaylistsPage = nextPlaylistsPage
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e("VideoRepository", "Error fetching channel details for $channelUrl", e)
                throw e
            }
        }
    }

    override suspend fun fetchNextChannelVideosPage(channelUrl: String, page: Page): PaginatedList<VideoItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val finalUrl = normalizeChannelUrl(channelUrl)
                val handler = ServiceList.YouTube.channelTabLHFactory.fromUrl(finalUrl.trimEnd('/') + "/videos")
                val nextPage = ServiceList.YouTube.getChannelTabExtractor(handler).getPage(page)
                val mapped = nextPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .map { mapToVideoItem(it) }
                    .filter { !it.isShort && !VideoUtils.isShort(it) }
                PaginatedList(mapped, if (nextPage.hasNextPage()) nextPage.nextPage else null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e("VideoRepository", "Error fetching next channel page", e)
                PaginatedList(emptyList(), null)
            }
        }
    }

    override suspend fun getChannelShorts(
        channelUrl: String,
        fallbackAvatarUrl: String?
    ): PaginatedList<VideoItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val finalUrl = normalizeChannelUrl(channelUrl)
            val cid = normalizeChannelId(channelUrl)
            val fallbackUploaderUrl = cid?.let { Constants.YouTube.CHANNEL_URL_PREFIX + it } ?: finalUrl

            try {
                val handler = ServiceList.YouTube.channelTabLHFactory.fromUrl(finalUrl.trimEnd('/') + "/shorts")
                val extractor = ServiceList.YouTube.getChannelTabExtractor(handler)
                extractor.fetchPage()
                val page = extractor.initialPage
                val items = page.items
                    .filterIsInstance<StreamInfoItem>()
                    .map { mapToChannelShortItem(it, fallbackAvatarUrl, fallbackUploaderUrl) }
                    .distinctBy { it.id }
                if (items.isNotEmpty() || page.hasNextPage()) {
                    return@withContext PaginatedList(items, if (page.hasNextPage()) page.nextPage else null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.d("VideoRepository", "Channel /shorts tab fallback for $channelUrl: ${e.message}")
            }

            // Fallback: YouTube's built-in UUSH<cid> Shorts playlist
            if (cid != null) {
                try {
                    val shortsPlaylistUrl = "https://www.youtube.com/playlist?list=UUSH${cid.substring(2)}"
                    val info = PlaylistInfo.getInfo(ServiceList.YouTube, shortsPlaylistUrl)
                    val avatar = fallbackAvatarUrl ?: info.uploaderAvatars?.firstOrNull()?.url
                    val items = info.relatedItems
                        .filterIsInstance<StreamInfoItem>()
                        .map { mapToChannelShortItem(it, avatar, fallbackUploaderUrl) }
                        .distinctBy { it.id }
                    return@withContext PaginatedList(items, null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PTLog.d("VideoRepository", "Channel UUSH Shorts playlist empty/unavailable for $cid: ${e.message}")
                }
            }

            PaginatedList(emptyList(), null)
        }
    }

    override suspend fun fetchNextChannelShortsPage(
        channelUrl: String,
        page: Page,
        fallbackAvatarUrl: String?
    ): PaginatedList<VideoItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val finalUrl = normalizeChannelUrl(channelUrl)
                val cid = normalizeChannelId(channelUrl)
                val fallbackUploaderUrl = cid?.let { Constants.YouTube.CHANNEL_URL_PREFIX + it } ?: finalUrl
                val handler = ServiceList.YouTube.channelTabLHFactory.fromUrl(finalUrl.trimEnd('/') + "/shorts")
                val nextPage = ServiceList.YouTube.getChannelTabExtractor(handler).getPage(page)
                val items = nextPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .map { mapToChannelShortItem(it, fallbackAvatarUrl, fallbackUploaderUrl) }
                    .distinctBy { it.id }
                PaginatedList(items, if (nextPage.hasNextPage()) nextPage.nextPage else null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("VideoRepository", "Error fetching next channel shorts page: ${e.message}")
                PaginatedList(emptyList(), null)
            }
        }
    }

    override suspend fun fetchNextChannelPlaylistsPage(
        channelUrl: String,
        page: Page
    ): PaginatedList<PlaylistItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val finalUrl = normalizeChannelUrl(channelUrl)
                val handler = ServiceList.YouTube.channelTabLHFactory.fromUrl(finalUrl.trimEnd('/') + "/playlists")
                val nextPage = ServiceList.YouTube.getChannelTabExtractor(handler).getPage(page)
                val items = nextPage.items
                    .filterIsInstance<PlaylistInfoItem>()
                    .map(::mapToPlaylistItem)
                    .distinctBy { it.id }
                PaginatedList(items, if (nextPage.hasNextPage()) nextPage.nextPage else null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("VideoRepository", "Error fetching next channel playlists page: ${e.message}")
                PaginatedList(emptyList(), null)
            }
        }
    }

    override suspend fun getChannelPosts(
        channelId: String,
        fallbackChannelName: String?,
        fallbackAvatarUrl: String?
    ): PaginatedList<ChannelPostItem> {
        return channelPostsHelper.fetchChannelPosts(
            channelId = channelId,
            fallbackChannelName = fallbackChannelName,
            fallbackAvatarUrl = fallbackAvatarUrl,
            page = null
        )
    }

    override suspend fun fetchNextChannelPostsPage(
        channelId: String,
        page: Page,
        fallbackChannelName: String?,
        fallbackAvatarUrl: String?
    ): PaginatedList<ChannelPostItem> {
        return channelPostsHelper.fetchChannelPosts(
            channelId = channelId,
            fallbackChannelName = fallbackChannelName,
            fallbackAvatarUrl = fallbackAvatarUrl,
            page = page
        )
    }

    private fun normalizeChannelUrl(channelUrl: String): String {
        val trimmed = channelUrl.trim()
        return if (trimmed.startsWith("UC") && !trimmed.contains("/")) {
            Constants.YouTube.CHANNEL_URL_PREFIX + trimmed
        } else {
            trimmed
        }
    }

    private fun mapToPlaylistItem(item: PlaylistInfoItem): PlaylistItem {
        return PlaylistItem(
            id = VideoUtils.extractPlaylistId(item.url),
            title = item.name ?: "Unknown",
            thumbnailUrl = item.thumbnails?.find { t -> t.width in 400..800 }?.url
                ?: item.thumbnails?.firstOrNull()?.url
                ?: "",
            uploaderName = item.uploaderName ?: "Unknown",
            uploaderUrl = item.uploaderUrl ?: "",
            streamCount = item.streamCount
        )
    }

    private fun mapToChannelShortItem(
        item: StreamInfoItem,
        fallbackAvatarUrl: String?,
        fallbackUploaderUrl: String
    ): VideoItem {
        val mapped = mapToVideoItem(item, fallbackAvatarUrl)
        if (mapped.id.isNotBlank()) {
            knownShortIdsCache.put(mapped.id, true)
        }
        val verticalThumb = item.thumbnails.maxByOrNull { it.height.coerceAtLeast(it.width) }?.url
            ?.takeIf { it.isNotBlank() }
            ?: mapped.thumbnailUrl
        return mapped.copy(
            thumbnailUrl = verticalThumb,
            uploaderUrl = mapped.uploaderUrl?.takeIf { it.isNotBlank() } ?: fallbackUploaderUrl,
            isShort = true,
            isLive = false
        )
    }

    override suspend fun getTrendingVideos(): PaginatedList<VideoItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val sourceTimeoutMs = 8_000L
            val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()

            // YouTube deprecated the legacy /feed/trending endpoint globally (especially in EU/EEA).
            // Query active YouTube kiosks + a broad search concurrently with resilient timeouts.
            val kioskIds = listOf("trending_music", "trending_gaming", "trending_movies_and_shows", "live")
            val kioskDeferreds = kioskIds.map { kioskId ->
                async {
                    kotlinx.coroutines.withTimeoutOrNull(sourceTimeoutMs) {
                        try {
                            val extractor = ServiceList.YouTube.kioskList.getExtractorById(kioskId, null)
                            extractor.fetchPage()
                            extractor.initialPage.items
                                .filterIsInstance<StreamInfoItem>()
                                .map { mapToVideoItem(it) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            PTLog.w("VideoRepository", "Kiosk '$kioskId' failed: ${e.message}")
                            errors.add(e)
                            emptyList()
                        }
                    } ?: run {
                        errors.add(java.net.SocketTimeoutException("Kiosk '$kioskId' timed out"))
                        emptyList()
                    }
                }
            }

            val searchDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(sourceTimeoutMs) {
                    try {
                        val searchExtractor = ServiceList.YouTube.getSearchExtractor(
                            "Trending videos",
                            listOf("videos"),
                            null
                        )
                        searchExtractor.fetchPage()
                        val page = searchExtractor.initialPage
                        Pair(
                            page.items.filterIsInstance<StreamInfoItem>().map { mapToVideoItem(it) },
                            if (page.hasNextPage()) page.nextPage else null
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PTLog.w("VideoRepository", "Trending search fallback failed: ${e.message}")
                        errors.add(e)
                        Pair(emptyList<VideoItem>(), null)
                    }
                } ?: run {
                    errors.add(java.net.SocketTimeoutException("Trending search timed out"))
                    Pair(emptyList(), null)
                }
            }

            val kioskLists = kioskDeferreds.map { it.await() }
            var (searchItems, searchNextPage) = searchDeferred.await()

            // Interleave results across active kiosks and search so the Trending feed is diverse
            val interleaved = mutableListOf<VideoItem>()
            val allSources = kioskLists.filter { it.isNotEmpty() } +
                listOfNotNull(searchItems.takeIf { it.isNotEmpty() })
            val maxLen = allSources.maxOfOrNull { it.size } ?: 0
            for (i in 0 until maxLen) {
                for (source in allSources) {
                    if (i < source.size) {
                        interleaved.add(source[i])
                    }
                }
            }

            // If regional kiosks and primary trending search both returned empty (e.g. EU consent
            // or sparse regional kiosk), attempt one broad global search before failing.
            if (interleaved.isEmpty()) {
                val fallbackPair = kotlinx.coroutines.withTimeoutOrNull(sourceTimeoutMs) {
                    try {
                        val fallbackExtractor = ServiceList.YouTube.getSearchExtractor(
                            "popular music gaming tech",
                            listOf("videos"),
                            null
                        )
                        fallbackExtractor.fetchPage()
                        val page = fallbackExtractor.initialPage
                        Pair(
                            page.items.filterIsInstance<StreamInfoItem>().map { mapToVideoItem(it) },
                            if (page.hasNextPage()) page.nextPage else null
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PTLog.w("VideoRepository", "Global trending fallback search failed: ${e.message}")
                        errors.add(e)
                        Pair(emptyList<VideoItem>(), null)
                    }
                }
                if (fallbackPair != null && fallbackPair.first.isNotEmpty()) {
                    interleaved.addAll(fallbackPair.first)
                    searchNextPage = fallbackPair.second
                }
            }

            val combined = interleaved.distinctBy { it.id }
            if (combined.isEmpty() && errors.isNotEmpty()) {
                val primaryError = errors.firstOrNull { isBotCheckError(it) } ?: errors.first()
                PTLog.e("VideoRepository", "All trending sources failed (${errors.size} errors)", primaryError)
                throw primaryError
            }
            PaginatedList(items = combined, nextPage = searchNextPage)
        }
    }

    override suspend fun fetchNextTrendingPage(page: Page): PaginatedList<VideoItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val searchExtractor = ServiceList.YouTube.getSearchExtractor("Trending videos", listOf("videos"), null)
                val nextPage = searchExtractor.getPage(page)
                val items = nextPage.items.filterIsInstance<StreamInfoItem>().map { mapToVideoItem(it) }
                if (items.isNotEmpty()) {
                    return@withContext PaginatedList(
                        items = items,
                        nextPage = if (nextPage.hasNextPage()) nextPage.nextPage else null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("VideoRepository", "Trending search pagination failed: ${e.message}")
            }
            try {
                val nextKiosk = KioskInfo.getMoreItems(ServiceList.YouTube, Constants.YouTube.TRENDING_URL, page)
                PaginatedList(
                    items = nextKiosk.items.filterIsInstance<StreamInfoItem>().map { mapToVideoItem(it) },
                    nextPage = if (nextKiosk.hasNextPage()) nextKiosk.nextPage else null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e("VideoRepository", "Error fetching next trending page", e)
                PaginatedList(emptyList(), null)
            }
        }
    }

    private fun mapToVideoItem(item: StreamInfoItem, uploaderThumbnailUrl: String? = null): VideoItem {
        val vId = VideoUtils.extractVideoId(item.url)
        val streamType = item.streamType
        val isLive = streamType == StreamType.LIVE_STREAM ||
            streamType == StreamType.AUDIO_LIVE_STREAM ||
            streamType?.name == "LIVE"
        val isShort = !isLive && (VideoUtils.isShort(item) || isKnownShort(vId))
        if (isShort && vId.isNotBlank()) {
            knownShortIdsCache.put(vId, true)
        }
        val thumbnailUrl = if (isShort) {
            item.thumbnails.maxByOrNull { it.width }?.url?.takeIf { it.isNotBlank() }
                ?: VideoUtils.getThumbnailForList(vId)
        } else {
            VideoUtils.getThumbnailForList(vId)
        }
        if (vId.isNotBlank() && item.duration > 0L) {
            videoDurationCache.put(vId, item.duration)
        }
        return VideoItem(
            id = vId,
            title = item.name ?: "Unknown",
            thumbnailUrl = thumbnailUrl,
            uploaderName = item.uploaderName ?: "Unknown",
            uploaderUrl = item.uploaderUrl ?: "",
            uploaderThumbnailUrl = uploaderThumbnailUrl ?: item.uploaderAvatars?.firstOrNull()?.url,
            viewCount = item.viewCount,
            subscriberCount = null,
            duration = item.duration,
            uploadDate = item.textualUploadDate ?: item.uploadDate?.offsetDateTime()?.toLocalDate()?.toString() ?: "",
            rawUploadDate = item.uploadDate?.instant?.toEpochMilli(),
            watchProgress = null,
            isShort = isShort,
            isLive = isLive
        )
    }

    override suspend fun getPlaylistDetails(playlistUrl: String): PlaylistDetails {
        ensureInit()
        return withContext(Dispatchers.IO) {
            try {
                val info = PlaylistInfo.getInfo(ServiceList.YouTube, playlistUrl)
                PlaylistDetails(id = VideoUtils.extractPlaylistId(info.url), title = info.name ?: "Unknown", uploaderName = info.uploaderName ?: "Unknown", uploaderUrl = info.uploaderUrl, thumbnailUrl = info.thumbnails?.find { it.width in 400..800 }?.url ?: info.thumbnails?.firstOrNull()?.url ?: "", videos = info.relatedItems.filterIsInstance<StreamInfoItem>().map { mapToVideoItem(it) })
            } catch (e: Exception) {
                PTLog.e("VideoRepository", "Error fetching playlist details for $playlistUrl", e)
                throw e
            }
        }
    }

    override suspend fun getComments(videoId: String): PaginatedList<CommentItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val url = Constants.YouTube.VIDEO_URL_PREFIX + videoId
            val commentsInfo = CommentsInfo.getInfo(ServiceList.YouTube, url)
            val items = commentsInfo.relatedItems.filterIsInstance<CommentsInfoItem>().map { mapToCommentItem(it) }
            PaginatedList(items, if (commentsInfo.hasNextPage()) commentsInfo.nextPage else null)
        }
    }

    override suspend fun fetchNextCommentsPage(videoId: String, page: Page): PaginatedList<CommentItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val url = Constants.YouTube.VIDEO_URL_PREFIX + videoId
            val nextPage = CommentsInfo.getMoreItems(ServiceList.YouTube, url, page)
            val items = nextPage.items.filterIsInstance<CommentsInfoItem>().map { mapToCommentItem(it) }
            PaginatedList(items, if (nextPage.hasNextPage()) nextPage.nextPage else null)
        }
    }

    override suspend fun getCommentReplies(videoId: String, comment: CommentItem): PaginatedList<CommentItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val infoItem = commentsCache.get(comment.commentId) 
                ?: throw IllegalStateException("Comment info not found in cache")
            
            val repliesPage = infoItem.getReplies()
            if (repliesPage == null) {
                return@withContext PaginatedList(emptyList(), null)
            }
            
            val videoUrl = Constants.YouTube.VIDEO_URL_PREFIX + videoId
            val result = CommentsInfo.getMoreItems(ServiceList.YouTube, videoUrl, repliesPage)
            val items = result.items.filterIsInstance<CommentsInfoItem>().map { mapToCommentItem(it) }
            PaginatedList(items, if (result.hasNextPage()) result.nextPage else null)
        }
    }

    override suspend fun fetchNextCommentRepliesPage(videoId: String, commentId: String, page: Page): PaginatedList<CommentItem> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val videoUrl = Constants.YouTube.VIDEO_URL_PREFIX + videoId
            val result = CommentsInfo.getMoreItems(ServiceList.YouTube, videoUrl, page)
            val items = result.items.filterIsInstance<CommentsInfoItem>().map { mapToCommentItem(it) }
            PaginatedList(items, if (result.hasNextPage()) result.nextPage else null)
        }
    }

    private fun mapToCommentItem(item: CommentsInfoItem): CommentItem {
        item.commentId?.let { commentsCache.put(it, item) }
        return CommentItem(
            authorName = item.uploaderName ?: "Unknown",
            authorThumbnailUrl = item.uploaderAvatars?.firstOrNull()?.url,
            authorUrl = item.uploaderUrl,
            commentText = VideoUtils.sanitizeDescription(item.commentText.content()),
            publishedTime = item.textualUploadDate,
            likeCount = item.likeCount,
            isHeartedByUploader = item.isHeartedByUploader,
            replyCount = item.replyCount,
            commentId = item.commentId ?: "",
            isPinned = item.isPinned,
            isChannelOwner = item.isChannelOwner,
            hasCreatorReply = item.hasCreatorReply(),
            isEdited = item.isEdited,
            isUploaderVerified = item.isUploaderVerified
        )
    }

    companion object {
        private const val FAST_PATH_CLIENT_PROFILE = "IOS_PRODUCER"
        private const val MAX_FAST_STREAM_CACHE_ENTRIES = 32
        private const val FAST_STREAM_CACHE_TTL_MS = 15 * 60 * 1000L
        private const val LONG_FORM_CACHE_TTL_MS = 15 * 60 * 1000L
        private const val MAX_LONG_FORM_CHANNEL_CACHE_ENTRIES = 250

        internal fun isUpcomingStream(
            isLive: Boolean,
            hasPlayableStreams: Boolean,
            viewCount: Long
        ): Boolean {
            return !hasPlayableStreams && (isLive || viewCount == -1L)
        }
    }
}
