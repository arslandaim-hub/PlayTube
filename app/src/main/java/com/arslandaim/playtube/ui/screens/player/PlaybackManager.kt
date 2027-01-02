/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.SubtitleCue
import com.arslandaim.playtube.utils.SubtitleSanitizer
import com.arslandaim.playtube.utils.VideoUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@UnstableApi
@Singleton
class PlaybackManager internal constructor(
    @ApplicationContext private val context: Context,
    val player: ExoPlayer,
    private val libraryRepository: com.arslandaim.playtube.domain.repository.LibraryRepository,
    private val bandwidthSampleTracker: BandwidthSampleTracker,
    private val networkUtils: com.arslandaim.playtube.utils.NetworkUtils,
    private val okHttpClient: okhttp3.OkHttpClient,
    @Named("HttpDataSourceFactory") private val httpDataSourceFactory: DataSource.Factory,
    private val dataSourceFactory: DataSource.Factory,
    private val trackManager: PlayerTrackManager,
    private val dashManifestGenerator: com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator,
    mainDispatcher: CoroutineDispatcher
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        player: ExoPlayer,
        libraryRepository: com.arslandaim.playtube.domain.repository.LibraryRepository,
        bandwidthSampleTracker: BandwidthSampleTracker,
        networkUtils: com.arslandaim.playtube.utils.NetworkUtils,
        okHttpClient: okhttp3.OkHttpClient,
        @Named("HttpDataSourceFactory") httpDataSourceFactory: DataSource.Factory,
        dataSourceFactory: DataSource.Factory,
        trackManager: PlayerTrackManager,
        dashManifestGenerator: com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator
    ) : this(
        context = context,
        player = player,
        libraryRepository = libraryRepository,
        bandwidthSampleTracker = bandwidthSampleTracker,
        networkUtils = networkUtils,
        okHttpClient = okHttpClient,
        httpDataSourceFactory = httpDataSourceFactory,
        dataSourceFactory = dataSourceFactory,
        trackManager = trackManager,
        dashManifestGenerator = dashManifestGenerator,
        mainDispatcher = Dispatchers.Main
    )
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _bufferedPosition = MutableStateFlow(0L)
    val bufferedPosition: StateFlow<Long> = _bufferedPosition.asStateFlow()

    private val _playbackError = MutableSharedFlow<PlaybackException>()
    val playbackError: SharedFlow<PlaybackException> = _playbackError.asSharedFlow()

    private val _mediaItemTransition = MutableSharedFlow<String?>(replay = 1)
    val mediaItemTransition: SharedFlow<String?> = _mediaItemTransition.asSharedFlow()

    private val _playbackEnded = MutableSharedFlow<Unit>()
    val playbackEnded: SharedFlow<Unit> = _playbackEnded.asSharedFlow()

    private val _recoveryRequired = MutableSharedFlow<Long>()
    val recoveryRequired: SharedFlow<Long> = _recoveryRequired.asSharedFlow()

    private val _onSponsorSkipped = MutableSharedFlow<com.arslandaim.playtube.domain.model.SponsorSegment>()
    val onSponsorSkipped: SharedFlow<com.arslandaim.playtube.domain.model.SponsorSegment> = _onSponsorSkipped.asSharedFlow()

    private val _playbackStats = MutableStateFlow(PlaybackStats())
    val playbackStats: StateFlow<PlaybackStats> = _playbackStats.asStateFlow()

    private val _abLoopState = MutableStateFlow(ABLoopState())
    val abLoopState: StateFlow<ABLoopState> = _abLoopState.asStateFlow()

    private val audioEnhancerManager = com.arslandaim.playtube.utils.AudioEnhancerManager()
    private val _volumeBoostLevel = MutableStateFlow(com.arslandaim.playtube.utils.VolumeBoostLevel.OFF)
    val volumeBoostLevel: StateFlow<com.arslandaim.playtube.utils.VolumeBoostLevel> = _volumeBoostLevel.asStateFlow()

    private val _isAudioOnlyMode = MutableStateFlow(false)
    val isAudioOnlyMode: StateFlow<Boolean> = _isAudioOnlyMode.asStateFlow()

    private var _lastPauseTimestamp = 0L
    val lastPauseTimestamp: Long get() = _lastPauseTimestamp

    private var currentExtractedAt = 0L
    private var currentBundle: StreamBundle? = null
    private var currentStream: StreamItem? = null
    private var isAutoQualityEnabled = true
    private var hasCustomAudioSelection = false
    private var isActiveDashAbr = false
    private var activeDashVideoStreams: List<StreamItem> = emptyList()
    private var pendingManualDashHeight: Int? = null
    private var pendingManualDashHighFps: Boolean = false
    private var queuedNextDashVideoId: String? = null
    private var queuedNextDashVideoStreams: List<StreamItem> = emptyList()
    private val dashDisabledVideoIds = mutableSetOf<String>()
    private var activeDashAutoMaxHeight: Int = AutoQualityPolicy.AUTO_MAX_HEIGHT
    private var dashStartupCapActive: Boolean = false
    private var dashWatchdogDowngradeCount: Int = 0
    private var lastQualitySwitchTime = 0L
    private var lastPlaybackDisruptionTime = 0L
    private var lastSwitchWasDowngrade = false
    private var autoUpgradesForCurrentVideo = 0
    private var consecutiveLowBufferTicks = 0
    private var currentCcEnabled = false
    private var currentPreferredLang: String? = null
    private var currentSelectedSubtitle: SubtitleItem? = null

    private val _activeStreamQuality = MutableStateFlow<String?>(null)
    val activeStreamQuality: StateFlow<String?> = _activeStreamQuality.asStateFlow()

    val isUsingNativeDashAbr: Boolean
        get() = isActiveDashAbr

    private val _renderedVideoId = MutableStateFlow<String?>(null)
    val renderedVideoId: StateFlow<String?> = _renderedVideoId.asStateFlow()
    private var awaitingFirstFrameReset = false

    private val _currentCues = MutableStateFlow<List<Cue>>(emptyList())
    val currentCues: StateFlow<List<Cue>> = _currentCues.asStateFlow()

    private val _activeSubtitleText = MutableStateFlow<String?>(null)
    val activeSubtitleText: StateFlow<String?> = _activeSubtitleText.asStateFlow()

    private var externalSubtitleCues: List<SubtitleCue> = emptyList()
    private var loadedSubtitleVideoId: String? = null
    private var loadedSubtitleTrackKey: String? = null

    private var sponsorSegments: List<com.arslandaim.playtube.domain.model.SponsorSegment> = emptyList()
    private val skippedSponsorSegmentIds = mutableSetOf<String>()
    private var sponsorBlockMode: com.arslandaim.playtube.domain.model.SponsorBlockMode =
        com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP
    private val _sponsorSegmentsFlow = MutableStateFlow<List<com.arslandaim.playtube.domain.model.SponsorSegment>>(emptyList())
    val sponsorSegmentsFlow: StateFlow<List<com.arslandaim.playtube.domain.model.SponsorSegment>> = _sponsorSegmentsFlow.asStateFlow()
    private val _activeFlaggedSponsorSegment = MutableStateFlow<com.arslandaim.playtube.domain.model.SponsorSegment?>(null)
    val activeFlaggedSponsorSegment: StateFlow<com.arslandaim.playtube.domain.model.SponsorSegment?> =
        _activeFlaggedSponsorSegment.asStateFlow()

    private var managerScope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private var progressJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var heartbeatJob: Job? = null
    private var subtitleTickerJob: Job? = null

    fun getBandwidthEstimate(): Long {
        return bandwidthSampleTracker.bitrateEstimate
    }

    fun selectAutoQualityStream(streams: List<StreamItem>): StreamItem? {
        return AutoQualityPolicy.selectInitialStream(
            streams = streams,
            bandwidthEstimateBps = bandwidthSampleTracker.bitrateEstimate,
            hasMeasuredBandwidth = bandwidthSampleTracker.hasMeasuredBandwidth,
            isMobileData = networkUtils.isMobileData()
        )
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _isBuffering.value = playbackState == Player.STATE_BUFFERING
            val rawDuration = player.duration
            _duration.value = if (rawDuration == C.TIME_UNSET) 0L else rawDuration.coerceAtLeast(0L)
            
            if (playbackState == Player.STATE_READY) {
                val currentId = player.currentMediaItem?.mediaId
                if (!awaitingFirstFrameReset && currentId != null && _renderedVideoId.value != currentId) {
                    _renderedVideoId.value = currentId
                }
                dashWatchdogDowngradeCount = 0
                liftDashStartupCapIfNeeded()
                stopBufferingWatchdog()
                startProgressUpdate()
                refreshActiveSubtitleCue(player.currentPosition.coerceAtLeast(0L))
                syncSubtitleTicker()
            } else {
                stopProgressUpdate()
                if (playbackState == Player.STATE_BUFFERING) {
                    startBufferingWatchdog()
                } else {
                    stopBufferingWatchdog()
                }
            }

            if (playbackState == Player.STATE_ENDED) {
                stopSubtitleTicker()
                _activeSubtitleText.value = null
                managerScope.launch { _playbackEnded.emit(Unit) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val cause = error.cause
            val invalidResp = generateSequence<Throwable>(error) { it.cause }
                .take(8)
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()
            val failedUri = invalidResp?.dataSpec?.uri?.toString() ?: ""
            val causeMsg = cause?.message ?: ""
            val causeClass = cause?.javaClass?.name ?: ""

            // Check if this error belongs to an auxiliary subtitle request or text renderer decoding
            val isSubtitleUri = failedUri.contains("/api/timedtext") ||
                                failedUri.endsWith(".vtt") ||
                                failedUri.endsWith(".srt") ||
                                failedUri.endsWith(".ttml") ||
                                failedUri.contains("sub_") ||
                                failedUri.contains("subtitles")

            val isExplicitSubtitleError = causeClass.contains("SubtitleDecoderException") ||
                                          causeMsg.contains("Subtitle", ignoreCase = true) ||
                                          causeMsg.contains("WEBVTT", ignoreCase = true)

            val isSubtitleError = isSubtitleUri || isExplicitSubtitleError ||
                    (currentCcEnabled && (causeMsg.contains("application/x-media3-cues") || causeClass.contains("Subtitle")))

            if (isSubtitleError) {
                PTLog.w("PlaybackManager", "Subtitle load/decode failed ($failedUri, cause: $causeMsg). Disabling text track gracefully and recovering video playback.")
                updateCcState(enabled = false, preferredLang = currentPreferredLang, selectedSubtitle = null)
                val pos = player.currentPosition
                val isPlaying = player.isPlaying
                val bundle = currentBundle
                val stream = currentStream
                val videoId = player.currentMediaItem?.mediaId
                if (bundle != null && stream != null && videoId != null) {
                    // Completely strip all subtitle tracks to guarantee safe recovery
                    val cleanBundle = bundle.copy(subtitles = emptyList())
                    currentBundle = cleanBundle
                    
                    val isManifest = stream.format == "m3u8" || stream.format == "mpd"
                    val effectiveDataSourceFactory = if (isManifest) {
                        androidx.media3.datasource.DefaultDataSource.Factory(context, httpDataSourceFactory)
                    } else {
                        dataSourceFactory
                    }
                    val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(effectiveDataSourceFactory)
                        .setLoadOnlySelectedTracks(true)
                    val compositeSource = buildCompositeMediaSource(videoId, cleanBundle, stream, mediaSourceFactory)
                    
                    player.setMediaSource(compositeSource, false)
                    player.prepare()
                    if (pos > 0) player.seekTo(pos)
                    if (isPlaying) player.play()
                } else {
                    player.prepare()
                }
                return
            }

            val isNetworkError = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                                error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
                                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED

            if (isNetworkError && invalidResp != null && (invalidResp.responseCode == 403 || invalidResp.responseCode == 410)) {
                PTLog.w("PlaybackManager", "HTTP ${invalidResp.responseCode} on primary stream detected. Triggering stream URL recovery.")
                val pos = player.currentPosition.coerceAtLeast(0L)
                managerScope.launch { _recoveryRequired.emit(pos) }
            } else if (isActiveDashAbr && shouldFallbackFromDashOnError(error, invalidResp, isNetworkError)) {
                val reason = "errorCode=${error.errorCode}, http=${invalidResp?.responseCode}"
                if (!fallbackFromDashToSingleStream(reason, preferConservativeStartupStream = awaitingFirstFrameReset)) {
                    managerScope.launch { _playbackError.emit(error) }
                }
            } else {
                // Route offline/timeout/transient IO errors and non-recoverable errors to PlayerViewModel
                // so it can wait for connectivity and perform 2-stage auto-resume without blind offline re-extraction.
                managerScope.launch { _playbackError.emit(error) }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            if (!isPlaying) {
                _lastPauseTimestamp = System.currentTimeMillis()
                if (player.playbackState == Player.STATE_READY) {
                    startHeartbeat()
                } else {
                    stopHeartbeat()
                }
            } else {
                _lastPauseTimestamp = 0L
                stopHeartbeat()
            }
            refreshActiveSubtitleCue(player.currentPosition.coerceAtLeast(0L))
            syncSubtitleTicker()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (player.mediaItemCount > 0) {
                val pos = newPosition.positionMs.coerceAtLeast(0L)
                _currentPosition.value = pos
                refreshActiveSubtitleCue(pos)
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                lastPlaybackDisruptionTime = System.currentTimeMillis()
                consecutiveLowBufferTicks = 0
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val newMediaId = mediaItem?.mediaId
            if (newMediaId == null) {
                _renderedVideoId.value = null
            } else if (newMediaId != _renderedVideoId.value) {
                when (reason) {
                    Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                        awaitingFirstFrameReset = false
                        _renderedVideoId.value = newMediaId
                    }
                    Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> {
                        if (player.playbackState == Player.STATE_READY) {
                            awaitingFirstFrameReset = false
                            _renderedVideoId.value = newMediaId
                        } else {
                            _renderedVideoId.value = null
                        }
                    }
                    else -> {
                        if (awaitingFirstFrameReset) {
                            _renderedVideoId.value = null
                        }
                    }
                }
            }
            if (newMediaId != loadedSubtitleVideoId) {
                clearExternalSubtitleCues()
            }
            skippedSponsorSegmentIds.clear()
            _activeFlaggedSponsorSegment.value = null
            if (mediaItem != null) {
                if (newMediaId != null && newMediaId == queuedNextDashVideoId) {
                    isActiveDashAbr = queuedNextDashVideoStreams.isNotEmpty()
                    activeDashVideoStreams = queuedNextDashVideoStreams
                    queuedNextDashVideoId = null
                    queuedNextDashVideoStreams = emptyList()
                    if (isActiveDashAbr && isAutoQualityEnabled) {
                        trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
                    }
                }
                val pos = player.currentPosition.coerceAtLeast(0L)
                _currentPosition.value = pos
                val rawDuration = player.duration
                _duration.value = if (rawDuration == C.TIME_UNSET) 0L else rawDuration.coerceAtLeast(0L)
                refreshActiveSubtitleCue(pos)
            }
            managerScope.launch { 
                _mediaItemTransition.emit(newMediaId) 
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _playbackStats.update { it.copy(width = videoSize.width, height = videoSize.height) }
            if (isActiveDashAbr && videoSize.height > 0) {
                syncActiveDashQualityFromPlayer(videoSize.height)
            }
        }

        override fun onRenderedFirstFrame() {
            val videoId = player.currentMediaItem?.mediaId
            if (videoId != null) {
                awaitingFirstFrameReset = false
                _renderedVideoId.value = videoId
                liftDashStartupCapIfNeeded()
                com.arslandaim.playtube.utils.InstantPlaybackTracker.onFirstFrameRendered(videoId)
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            _currentCues.value = cueGroup.cues
        }

        override fun onTracksChanged(tracks: Tracks) {
            val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
            trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
            if (isActiveDashAbr) {
                val pendingHeight = pendingManualDashHeight
                if (!isAutoQualityEnabled && pendingHeight != null && pendingHeight > 0) {
                    val matched = trackManager.applyManualVideoSelection(
                        player = player,
                        targetHeight = pendingHeight,
                        preferHighFps = pendingManualDashHighFps
                    )
                    if (matched) {
                        pendingManualDashHeight = null
                    }
                }
                val activeHeight = player.videoFormat?.height?.takeIf { it > 0 }
                    ?: findSelectedVideoTrackHeight(tracks)
                if (activeHeight != null) {
                    syncActiveDashQualityFromPlayer(activeHeight)
                }
            }
            PTLog.d("PlaybackManager", "onTracksChanged: updated CC state (native=$useNativeTracks, enabled=$currentCcEnabled, lang=$currentPreferredLang)")
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            audioEnhancerManager.attachToAudioSession(audioSessionId)
        }

        override fun onMetadata(metadata: Metadata) {
            // Handle metadata if needed
        }
    }

    init {
        ensureListenerRegistered()
        player.repeatMode = Player.REPEAT_MODE_OFF
        if (player.audioSessionId > 0) {
            audioEnhancerManager.attachToAudioSession(player.audioSessionId)
        }
        
        // Emit current media item if already exists (e.g. Service restoration)
        player.currentMediaItem?.mediaId?.let { id ->
            managerScope.launch { _mediaItemTransition.emit(id) }
        }
    }

    fun ensureListenerRegistered() {
        // Safe-guard to prevent duplicate listeners if called multiple times
        player.removeListener(playerListener)
        player.addListener(playerListener)
    }


    private fun createMediaSourceFactory(isManifest: Boolean): androidx.media3.exoplayer.source.DefaultMediaSourceFactory {
        val effectiveDataSourceFactory = if (isManifest) {
            androidx.media3.datasource.DefaultDataSource.Factory(context, httpDataSourceFactory)
        } else {
            dataSourceFactory
        }
        return androidx.media3.exoplayer.source.DefaultMediaSourceFactory(effectiveDataSourceFactory)
            .setLoadOnlySelectedTracks(true)
    }

    private fun mergeCachedSubtitles(incomingBundle: StreamBundle): StreamBundle {
        val existingSubs = currentBundle?.subtitles ?: return incomingBundle
        val localSubsById = existingSubs.filter {
            it.url.startsWith("file:") || it.url.startsWith("content:")
        }
        if (localSubsById.isEmpty()) return incomingBundle

        val merged = incomingBundle.subtitles.map { sub ->
            localSubsById.find {
                (it.id.isNotBlank() && it.id == sub.id) ||
                (it.languageTag.equals(sub.languageTag, ignoreCase = true) && it.isAutoGenerated == sub.isAutoGenerated)
            } ?: sub
        }
        return incomingBundle.copy(subtitles = merged)
    }

    private data class BuiltMediaSourceResult(
        val mediaSource: androidx.media3.exoplayer.source.MediaSource,
        val isDashAbr: Boolean,
        val dashVideoStreams: List<StreamItem> = emptyList()
    )

    private fun findSelectedVideoTrackHeight(tracks: Tracks): Int? {
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO || !group.isSelected) continue
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val h = group.getTrackFormat(i).height
                    if (h > 0) return h
                }
            }
        }
        return null
    }

    private fun syncActiveDashQualityFromPlayer(renderedHeight: Int) {
        if (renderedHeight <= 0) return
        val renderedFps = player.videoFormat?.frameRate ?: 0f
        val isHighFps = renderedFps >= 48f
        val matchedStream = activeDashVideoStreams
            .filter {
                val h = if (it.height > 0) it.height else VideoUtils.parseResolutionHeight(it.quality)
                h == renderedHeight
            }
            .minByOrNull { stream ->
                val streamHighFps = stream.fps >= 48 || VideoUtils.isHighFrameRate(stream.quality)
                if (streamHighFps == isHighFps) 0 else 1
            }

        if (matchedStream != null) {
            currentStream = matchedStream
            _activeStreamQuality.value = matchedStream.quality
        } else {
            val label = if (isHighFps) "${renderedHeight}p60" else "${renderedHeight}p"
            _activeStreamQuality.value = label
        }
    }

    private fun dashStreamsContainTarget(streams: List<StreamItem>, target: StreamItem): Boolean {
        val targetHeight = if (target.height > 0) target.height else VideoUtils.parseResolutionHeight(target.quality)
        if (targetHeight <= 0) return false
        return streams.any { candidate ->
            val h = if (candidate.height > 0) candidate.height else VideoUtils.parseResolutionHeight(candidate.quality)
            h == targetHeight
        }
    }

    private fun resolveEffectiveAudioUrl(bundle: StreamBundle, stream: StreamItem): String? {
        val streamHeight = VideoUtils.parseResolutionHeight(stream.quality)
        val bwEstimate = bandwidthSampleTracker.bitrateEstimate
        val preferLowBitrateAudio = !hasCustomAudioSelection &&
            isAutoQualityEnabled &&
            ((streamHeight in 1..360) || (bandwidthSampleTracker.hasMeasuredBandwidth && bwEstimate in 1 until 1_200_000L))
        return if (preferLowBitrateAudio) {
            bundle.lowBitrateAudioStreamUrl ?: bundle.bestAudioStreamUrl
        } else {
            bundle.bestAudioStreamUrl ?: bundle.lowBitrateAudioStreamUrl
        }
    }

    private fun buildPlaybackSource(
        videoId: String,
        bundle: StreamBundle,
        stream: StreamItem,
        mediaSourceFactory: androidx.media3.exoplayer.source.DefaultMediaSourceFactory,
        allowDashAbr: Boolean = true
    ): BuiltMediaSourceResult {
        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val canTryDash = allowDashAbr &&
            !_isAudioOnlyMode.value &&
            !bundle.isLive &&
            !bundle.isUpcoming &&
            !isManifest &&
            videoId !in dashDisabledVideoIds &&
            dashManifestGenerator.canGenerateDashManifest(bundle)

        if (canTryDash) {
            val candidateDashStreams = dashManifestGenerator.selectDashVideoStreams(bundle)
            val supportsRequestedTier = isAutoQualityEnabled || dashStreamsContainTarget(candidateDashStreams, stream)
            if (supportsRequestedTier) {
                val preferredAudioUrl = if (hasCustomAudioSelection) {
                    bundle.bestAudioStreamUrl
                } else {
                    bundle.bestAudioStreamUrl ?: bundle.lowBitrateAudioStreamUrl
                }
                val builtDash = dashManifestGenerator.buildDashManifest(
                    bundle = bundle,
                    preferredAudioUrl = preferredAudioUrl
                )
                if (builtDash != null) {
                    val metadata = MediaMetadata.Builder()
                        .setTitle(bundle.title)
                        .setArtist(bundle.uploaderName)
                        .setArtworkUri(bundle.thumbnailUrl?.let { Uri.parse(it) })
                        .build()
                    val dashMediaItem = MediaItem.Builder()
                        .setUri(Uri.EMPTY)
                        .setMediaId(videoId)
                        .setMimeType(MimeTypes.APPLICATION_MPD)
                        .setMediaMetadata(metadata)
                        .build()
                    val dashSource = DashMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(builtDash.manifest, dashMediaItem)

                    val finalSource = if (builtDash.includesAudio) {
                        dashSource
                    } else {
                        val audioUrl = preferredAudioUrl ?: resolveEffectiveAudioUrl(bundle, stream)
                        if (!audioUrl.isNullOrBlank()) {
                            val audioSource = mediaSourceFactory.createMediaSource(MediaItem.fromUri(audioUrl))
                            MergingMediaSource(/* adjustPeriodTimeOffsets= */ true, /* clipDurations= */ true, dashSource, audioSource)
                        } else {
                            dashSource
                        }
                    }

                    return BuiltMediaSourceResult(
                        mediaSource = finalSource,
                        isDashAbr = true,
                        dashVideoStreams = builtDash.videoStreams
                    )
                }
            }
        }

        return BuiltMediaSourceResult(
            mediaSource = buildSingleStreamMediaSource(videoId, bundle, stream, mediaSourceFactory),
            isDashAbr = false
        )
    }

    private fun buildSingleStreamMediaSource(
        videoId: String,
        bundle: StreamBundle,
        stream: StreamItem,
        mediaSourceFactory: androidx.media3.exoplayer.source.DefaultMediaSourceFactory
    ): androidx.media3.exoplayer.source.MediaSource {
        val metadata = MediaMetadata.Builder()
            .setTitle(bundle.title)
            .setArtist(bundle.uploaderName)
            .setArtworkUri(bundle.thumbnailUrl?.let { Uri.parse(it) })
            .build()

        val isManifest = stream.format == "m3u8" || stream.format == "mpd"

        if (_isAudioOnlyMode.value && !bundle.isLive && !bundle.bestAudioStreamUrl.isNullOrBlank()) {
            val audioOnlyItem = MediaItem.Builder()
                .setUri(bundle.bestAudioStreamUrl)
                .setMediaId(videoId)
                .setMediaMetadata(metadata)
                .build()
            return mediaSourceFactory.createMediaSource(audioOnlyItem)
        }

        val videoMediaItemBuilder = MediaItem.Builder()
            .setUri(stream.url)
            .setMediaId(videoId)
            .setMediaMetadata(metadata)

        if (bundle.isLive || isManifest) {
            val mimeType = if (stream.format == "mpd") MimeTypes.APPLICATION_MPD else MimeTypes.APPLICATION_M3U8
            videoMediaItemBuilder.setMimeType(mimeType)
            if (bundle.isLive) {
                videoMediaItemBuilder.setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(10000)
                        .setMaxPlaybackSpeed(1.1f)
                        .setMinPlaybackSpeed(0.9f)
                        .build()
                )
            }
        }

        val videoSource = mediaSourceFactory.createMediaSource(videoMediaItemBuilder.build())
        val effectiveAudioUrl = resolveEffectiveAudioUrl(bundle, stream)

        val audioSource = if (stream.isAdaptive) {
            effectiveAudioUrl?.let { audioUrl ->
                val audioMediaItem = MediaItem.fromUri(audioUrl)
                mediaSourceFactory.createMediaSource(audioMediaItem)
            }
        } else null

        val allSources = buildList {
            add(videoSource)
            if (audioSource != null) add(audioSource)
        }

        return if (allSources.size == 1) {
            allSources.first()
        } else {
            MergingMediaSource(/* adjustPeriodTimeOffsets= */ true, /* clipDurations= */ true, *allSources.toTypedArray())
        }
    }

    private fun buildCompositeMediaSource(
        videoId: String,
        bundle: StreamBundle,
        stream: StreamItem,
        mediaSourceFactory: androidx.media3.exoplayer.source.DefaultMediaSourceFactory
    ): androidx.media3.exoplayer.source.MediaSource {
        return buildSingleStreamMediaSource(videoId, bundle, stream, mediaSourceFactory)
    }

    private fun applyVideoTrackDisabled(disabled: Boolean) {
        val currentParams = player.trackSelectionParameters ?: return
        val isCurrentlyDisabled = currentParams.disabledTrackTypes?.contains(C.TRACK_TYPE_VIDEO) == true
        if (isCurrentlyDisabled == disabled) return
        player.trackSelectionParameters = currentParams
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
            .build()
    }

    private fun shouldFallbackFromDashOnError(
        error: PlaybackException,
        invalidResp: HttpDataSource.InvalidResponseCodeException?,
        isNetworkError: Boolean
    ): Boolean {
        if (!isNetworkError) return true
        if (!networkUtils.isNetworkAvailable()) return false
        val statusCode = invalidResp?.responseCode
        if (statusCode in setOf(400, 404, 416)) return true
        return awaitingFirstFrameReset &&
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
    }

    private fun liftDashStartupCapIfNeeded() {
        if (isActiveDashAbr && isAutoQualityEnabled && dashStartupCapActive) {
            dashStartupCapActive = false
            if (activeDashAutoMaxHeight < AutoQualityPolicy.AUTO_MAX_HEIGHT) {
                activeDashAutoMaxHeight = AutoQualityPolicy.AUTO_MAX_HEIGHT
                PTLog.d("PlaybackManager", "First frame ready; lifting Auto DASH cap to ${AutoQualityPolicy.AUTO_MAX_HEIGHT}p")
                trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
            }
        }
    }

    private fun fallbackFromDashToSingleStream(
        reason: String,
        preferConservativeStartupStream: Boolean = false
    ): Boolean {
        val failedVideoId = player.currentMediaItem?.mediaId ?: return false
        val bundle = currentBundle ?: return false
        val fallbackStream = if (preferConservativeStartupStream && isAutoQualityEnabled) {
            bundle.videoStreams
                .filter { VideoUtils.parseResolutionHeight(it.quality) in 240..480 }
                .maxByOrNull { VideoUtils.parseResolutionHeight(it.quality) }
                ?: selectAutoQualityStream(bundle.videoStreams)
                ?: currentStream
                ?: bundle.videoStreams.firstOrNull()
        } else {
            currentStream
                ?: selectAutoQualityStream(bundle.videoStreams)
                ?: bundle.videoStreams.firstOrNull()
        } ?: return false

        PTLog.w(
            "PlaybackManager",
            "Synthetic DASH fallback ($reason) for $failedVideoId -> single-stream ${fallbackStream.quality}."
        )
        dashDisabledVideoIds.add(failedVideoId)
        isActiveDashAbr = false
        activeDashVideoStreams = emptyList()
        pendingManualDashHeight = null
        dashStartupCapActive = false
        dashWatchdogDowngradeCount = 0
        activeDashAutoMaxHeight = AutoQualityPolicy.AUTO_MAX_HEIGHT
        currentStream = fallbackStream
        _activeStreamQuality.value = fallbackStream.quality
        lastPlaybackDisruptionTime = System.currentTimeMillis()
        trackManager.clearVideoTrackConstraints(player)

        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        val isManifest = fallbackStream.format == "m3u8" || fallbackStream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)
        val fallbackSource = buildSingleStreamMediaSource(failedVideoId, bundle, fallbackStream, mediaSourceFactory)
        player.setMediaSource(fallbackSource, pos)
        player.prepare()
        player.playWhenReady = wasPlaying
        val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
        return true
    }

    private fun applyTrackParametersForCurrentSource(
        targetStream: StreamItem,
        isInitialStart: Boolean = false
    ) {
        if (isActiveDashAbr) {
            if (isAutoQualityEnabled) {
                pendingManualDashHeight = null
                val targetCap = if (isInitialStart) {
                    AutoQualityPolicy.selectInitialAutoDashMaxHeight(
                        bandwidthEstimateBps = bandwidthSampleTracker.bitrateEstimate,
                        hasMeasuredBandwidth = bandwidthSampleTracker.hasMeasuredBandwidth,
                        isMobileData = networkUtils.isMobileData()
                    )
                } else {
                    AutoQualityPolicy.AUTO_MAX_HEIGHT
                }
                activeDashAutoMaxHeight = targetCap
                dashStartupCapActive = isInitialStart && targetCap < AutoQualityPolicy.AUTO_MAX_HEIGHT
                dashWatchdogDowngradeCount = 0
                trackManager.applyAutoVideoSelection(player, targetCap)
            } else {
                dashStartupCapActive = false
                dashWatchdogDowngradeCount = 0
                activeDashAutoMaxHeight = AutoQualityPolicy.AUTO_MAX_HEIGHT
                val targetHeight = if (targetStream.height > 0) {
                    targetStream.height
                } else {
                    VideoUtils.parseResolutionHeight(targetStream.quality)
                }
                val preferHighFps = targetStream.fps >= 48 || VideoUtils.isHighFrameRate(targetStream.quality)
                val matched = trackManager.applyManualVideoSelection(player, targetHeight, preferHighFps)
                pendingManualDashHeight = if (matched) null else targetHeight
                pendingManualDashHighFps = preferHighFps
            }
        } else {
            pendingManualDashHeight = null
            dashStartupCapActive = false
            dashWatchdogDowngradeCount = 0
            activeDashAutoMaxHeight = AutoQualityPolicy.AUTO_MAX_HEIGHT
            trackManager.clearVideoTrackConstraints(player)
        }
    }

    fun play(videoId: String, bundle: StreamBundle, stream: StreamItem, startPosition: Long = 0) {
        val now = System.currentTimeMillis()
        val effectiveStartMs = if (!bundle.isLive && startPosition > 0L) startPosition else 0L
        currentExtractedAt = bundle.extractedAt
        currentBundle = bundle
        currentStream = stream
        hasCustomAudioSelection = false
        _activeStreamQuality.value = stream.quality
        lastQualitySwitchTime = now
        lastPlaybackDisruptionTime = now
        lastSwitchWasDowngrade = false
        autoUpgradesForCurrentVideo = 0
        consecutiveLowBufferTicks = 0
        dashWatchdogDowngradeCount = 0
        queuedNextDashVideoId = null
        queuedNextDashVideoStreams = emptyList()
        
        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)
        
        stopProgressUpdate()
        stopHeartbeat()
        stopBufferingWatchdog()
        skippedSponsorSegmentIds.clear()
        _activeFlaggedSponsorSegment.value = null
        if (videoId != loadedSubtitleVideoId) {
            clearExternalSubtitleCues()
        }
        awaitingFirstFrameReset = true
        _renderedVideoId.value = null
        player.stop()
        player.clearMediaItems()
        _currentPosition.value = effectiveStartMs
        _duration.value = 0L
        _bufferedPosition.value = effectiveStartMs
        _currentCues.value = emptyList()
        
        val builtSource = buildPlaybackSource(videoId, bundle, stream, mediaSourceFactory)
        isActiveDashAbr = builtSource.isDashAbr
        activeDashVideoStreams = builtSource.dashVideoStreams
        applyTrackParametersForCurrentSource(stream, isInitialStart = true)
        val shouldDisableVideoTrack = _isAudioOnlyMode.value &&
            (bundle.isLive || bundle.bestAudioStreamUrl.isNullOrBlank())
        applyVideoTrackDisabled(shouldDisableVideoTrack)
        player.setMediaSource(builtSource.mediaSource, effectiveStartMs)
        
        player.prepare()
        player.playWhenReady = true
        val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
        refreshActiveSubtitleCue(effectiveStartMs)
        syncSubtitleTicker()
    }

    /**
     * Switches the video quality without stopping the player or resetting position.
     * When playing via native DASH ABR, switches track selection parameters in-place with zero buffering.
     */
    fun switchQualitySeamlessly(videoId: String, bundle: StreamBundle, stream: StreamItem) {
        val isSameActiveVideo = player.currentMediaItem?.mediaId == videoId &&
            player.playbackState != Player.STATE_IDLE

        // Fast path: DASH is already active on this video -> switch via TrackSelectionParameters (zero reload/loading)
        if (isActiveDashAbr && isSameActiveVideo) {
            if (isAutoQualityEnabled) {
                pendingManualDashHeight = null
                trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
                return
            }
            if (dashStreamsContainTarget(activeDashVideoStreams, stream)) {
                val targetHeight = if (stream.height > 0) {
                    stream.height
                } else {
                    VideoUtils.parseResolutionHeight(stream.quality)
                }
                val preferHighFps = stream.fps >= 48 || VideoUtils.isHighFrameRate(stream.quality)
                val matched = trackManager.applyManualVideoSelection(player, targetHeight, preferHighFps)
                pendingManualDashHeight = if (matched) null else targetHeight
                pendingManualDashHighFps = preferHighFps
                currentStream = stream
                _activeStreamQuality.value = stream.quality
                lastQualitySwitchTime = System.currentTimeMillis()
                PTLog.d("PlaybackManager", "Switched DASH quality in-place via TrackSelectionParameters to ${stream.quality}")
                return
            }
        }

        if (!isAutoQualityEnabled &&
            currentStream?.url == stream.url &&
            currentStream?.quality == stream.quality &&
            isSameActiveVideo
        ) {
            _activeStreamQuality.value = stream.quality
            return
        }

        val now = System.currentTimeMillis()
        val mergedBundle = mergeCachedSubtitles(bundle)
        currentBundle = mergedBundle
        currentStream = stream
        _activeStreamQuality.value = stream.quality
        lastQualitySwitchTime = now
        lastPlaybackDisruptionTime = now
        consecutiveLowBufferTicks = 0
        val currentPosition = player.currentPosition.coerceAtLeast(0L)
        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)

        val builtSource = buildPlaybackSource(videoId, mergedBundle, stream, mediaSourceFactory)
        isActiveDashAbr = builtSource.isDashAbr
        activeDashVideoStreams = builtSource.dashVideoStreams
        applyTrackParametersForCurrentSource(stream)

        player.setMediaSource(builtSource.mediaSource, currentPosition)
        player.prepare()
        val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
        refreshActiveSubtitleCue(currentPosition)
    }

    fun playLocal(
        videoId: String,
        file: java.io.File,
        title: String,
        uploader: String,
        thumbnail: String?,
        bundle: StreamBundle? = null,
        startPosition: Long = 0L
    ) {
        val effectiveStartMs = startPosition.coerceAtLeast(0L)
        currentBundle = bundle
        currentStream = null
        isActiveDashAbr = false
        activeDashVideoStreams = emptyList()
        pendingManualDashHeight = null
        queuedNextDashVideoId = null
        queuedNextDashVideoStreams = emptyList()
        trackManager.clearVideoTrackConstraints(player)
        _activeStreamQuality.value = null
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(uploader)
            .setArtworkUri(thumbnail?.let { Uri.parse(it) })
            .build()

        val videoMediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setMediaId(videoId)
            .setMediaMetadata(metadata)
            .build()

        val mediaSourceFactory = createMediaSourceFactory(isManifest = false)
        val finalMediaSource = mediaSourceFactory.createMediaSource(videoMediaItem)

        stopProgressUpdate()
        stopBufferingWatchdog()
        stopHeartbeat()
        skippedSponsorSegmentIds.clear()
        _activeFlaggedSponsorSegment.value = null
        if (videoId != loadedSubtitleVideoId) {
            clearExternalSubtitleCues()
        }
        awaitingFirstFrameReset = true
        _renderedVideoId.value = null
        player.stop()
        player.clearMediaItems()
        _currentPosition.value = effectiveStartMs
        _duration.value = 0L
        _bufferedPosition.value = effectiveStartMs
        _currentCues.value = emptyList()
        applyVideoTrackDisabled(_isAudioOnlyMode.value)
        player.setMediaSource(finalMediaSource, effectiveStartMs)
        player.prepare()
        player.playWhenReady = true

        if (bundle != null && bundle.subtitles.isNotEmpty()) {
            val activeSub = bundle.subtitles.first()
            updateCcState(currentCcEnabled, activeSub.languageTag, activeSub)
        } else {
            val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
            trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
            refreshActiveSubtitleCue(effectiveStartMs)
            syncSubtitleTicker()
        }
    }

    fun stop() {
        stopProgressUpdate()
        stopBufferingWatchdog()
        stopHeartbeat()
        skippedSponsorSegmentIds.clear()
        _activeFlaggedSponsorSegment.value = null
        clearExternalSubtitleCues()
        awaitingFirstFrameReset = true
        _renderedVideoId.value = null
        player.stop()
        player.clearMediaItems()
        currentBundle = null
        currentStream = null
        currentExtractedAt = 0L
        hasCustomAudioSelection = false
        isActiveDashAbr = false
        activeDashVideoStreams = emptyList()
        pendingManualDashHeight = null
        queuedNextDashVideoId = null
        queuedNextDashVideoStreams = emptyList()
        lastSwitchWasDowngrade = false
        autoUpgradesForCurrentVideo = 0
        consecutiveLowBufferTicks = 0
        _activeStreamQuality.value = null
        _isPlaying.value = false
        _isBuffering.value = false
        _currentPosition.value = 0L
        _duration.value = 0L
        _bufferedPosition.value = 0L
        _currentCues.value = emptyList()
    }

    fun pause() {
        player.pause()
    }

    fun resume() {
        val now = System.currentTimeMillis()
        val pauseDuration = if (_lastPauseTimestamp > 0) now - _lastPauseTimestamp else 0L
        
        val isPausedTooLong = pauseDuration > 60 * 60 * 1000 // 60 minutes
        val isLinkExpired = currentExtractedAt > 0 && now - currentExtractedAt > 5.5 * 60 * 60 * 1000
        
        if (isPausedTooLong || isLinkExpired) {
            val pos = player.currentPosition
            PTLog.d("PlaybackManager", "Resume check: isPausedTooLong=$isPausedTooLong, isLinkExpired=$isLinkExpired. Requesting recovery.")
            managerScope.launch { _recoveryRequired.emit(pos) }
            _lastPauseTimestamp = 0L // Reset to prevent multiple emissions
        } else {
            // Phase 1: Contextual Rewind
            if (pauseDuration > 60_000L) {
                val rewindPos = (player.currentPosition - 3000L).coerceAtLeast(0L)
                PTLog.d("PlaybackManager", "Applying contextual rewind: -3s to $rewindPos")
                player.seekTo(rewindPos)
            }
            player.play()
        }
    }

    /**
     * Seamlessly swaps the current media source with a fresh one (e.g. after 403 recovery).
     * Retains the current position and state.
     */
    fun hotSwapSource(videoId: String, bundle: StreamBundle, stream: StreamItem, position: Long) {
        val now = System.currentTimeMillis()
        val mergedBundle = mergeCachedSubtitles(bundle)
        currentExtractedAt = mergedBundle.extractedAt
        currentBundle = mergedBundle
        currentStream = stream
        _activeStreamQuality.value = stream.quality
        lastQualitySwitchTime = now
        lastPlaybackDisruptionTime = now
        consecutiveLowBufferTicks = 0

        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)

        val builtSource = buildPlaybackSource(videoId, mergedBundle, stream, mediaSourceFactory)
        isActiveDashAbr = builtSource.isDashAbr
        activeDashVideoStreams = builtSource.dashVideoStreams
        applyTrackParametersForCurrentSource(stream)

        PTLog.d("PlaybackManager", "Performing hot-swap for $videoId at position $position (dashAbr=$isActiveDashAbr)")
        player.setMediaSource(builtSource.mediaSource, position.coerceAtLeast(0L))
        player.prepare()
        player.play()
        val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
        refreshActiveSubtitleCue(position.coerceAtLeast(0L))
    }

    fun seekTo(position: Long) {
        lastPlaybackDisruptionTime = System.currentTimeMillis()
        consecutiveLowBufferTicks = 0
        val clamped = position.coerceAtLeast(0L)
        refreshActiveSubtitleCue(clamped)
        // Fast ±350ms keyframe tolerance cuts seek decode latency dramatically without noticeable drift
        player.setSeekParameters(FAST_SEEK_PARAMETERS)
        player.seekTo(clamped)
    }

    fun setPlaybackSpeed(speed: Float) {
        player.setPlaybackParameters(PlaybackParameters(speed, player.playbackParameters.pitch))
    }

    fun setPitch(pitch: Float) {
        player.setPlaybackParameters(PlaybackParameters(player.playbackParameters.speed, pitch))
    }

    fun switchAudioTrack(videoId: String, bundle: StreamBundle, audioStream: StreamItem) {
        val position = player.currentPosition
        val isPlaying = player.isPlaying
        
        val videoStream = currentStream ?: bundle.videoStreams.firstOrNull() ?: return
        currentStream = videoStream
        hasCustomAudioSelection = true

        val customBundle = mergeCachedSubtitles(bundle).copy(bestAudioStreamUrl = audioStream.url)
        currentBundle = customBundle
        val isManifest = videoStream.format == "m3u8" || videoStream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)
        val builtSource = buildPlaybackSource(videoId, customBundle, videoStream, mediaSourceFactory)
        isActiveDashAbr = builtSource.isDashAbr
        activeDashVideoStreams = builtSource.dashVideoStreams
        applyTrackParametersForCurrentSource(videoStream)

        PTLog.d("PlaybackManager", "Switching audio track for $videoId to ${audioStream.quality}")
        player.setMediaSource(builtSource.mediaSource, false)
        player.prepare()
        if (position > 0) {
            player.seekTo(position)
        }
        if (isPlaying) {
            player.play()
        }
        val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
    }

    fun hasLoadedExternalSubtitles(videoId: String, trackKey: String): Boolean {
        return loadedSubtitleVideoId == videoId &&
            loadedSubtitleTrackKey == trackKey &&
            externalSubtitleCues.isNotEmpty()
    }

    /**
     * Applies parsed sidecar subtitle cues directly to the overlay cue engine without rebuilding
     * ExoPlayer's MediaSource or interrupting video/audio playback.
     */
    fun setExternalSubtitleCues(
        videoId: String,
        trackKey: String,
        cues: List<SubtitleCue>,
        subtitleItem: SubtitleItem? = null,
        enableCc: Boolean = currentCcEnabled
    ) {
        val activeMediaId = player.currentMediaItem?.mediaId
        if (activeMediaId != null && activeMediaId != videoId) {
            return
        }

        externalSubtitleCues = cues
        loadedSubtitleVideoId = videoId
        loadedSubtitleTrackKey = trackKey
        currentCcEnabled = enableCc
        if (subtitleItem != null) {
            currentSelectedSubtitle = subtitleItem
            currentPreferredLang = subtitleItem.languageTag
        }

        // Disable ExoPlayer's native text track when sidecar cues drive the overlay so they never
        // compete; fall back to native embedded tracks (e.g. HLS/DASH live captions) when empty.
        val useNativeTracks = enableCc && cues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
        refreshActiveSubtitleCue(player.currentPosition.coerceAtLeast(0L))
        syncSubtitleTicker()
    }

    fun clearExternalSubtitleCues() {
        stopSubtitleTicker()
        externalSubtitleCues = emptyList()
        loadedSubtitleVideoId = null
        loadedSubtitleTrackKey = null
        _activeSubtitleText.value = null
    }

    private fun refreshActiveSubtitleCue(positionMs: Long) {
        _activeSubtitleText.value = if (currentCcEnabled && externalSubtitleCues.isNotEmpty()) {
            SubtitleSanitizer.findActiveCueText(externalSubtitleCues, positionMs)
        } else {
            null
        }
    }

    private fun syncSubtitleTicker() {
        val shouldRun = currentCcEnabled && externalSubtitleCues.isNotEmpty() && player.isPlaying
        if (!shouldRun) {
            stopSubtitleTicker()
            return
        }
        if (subtitleTickerJob?.isActive == true) return
        subtitleTickerJob = managerScope.launch {
            while (isActive && currentCcEnabled && externalSubtitleCues.isNotEmpty()) {
                refreshActiveSubtitleCue(player.currentPosition.coerceAtLeast(0L))
                delay(100L)
            }
        }
    }

    private fun stopSubtitleTicker() {
        subtitleTickerJob?.cancel()
        subtitleTickerJob = null
    }

    fun updateCcState(enabled: Boolean, preferredLang: String?, selectedSubtitle: SubtitleItem? = null) {
        currentCcEnabled = enabled
        currentPreferredLang = preferredLang
        currentSelectedSubtitle = selectedSubtitle
        val useNativeTracks = enabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, selectedSubtitle, preferredLang)
        refreshActiveSubtitleCue(player.currentPosition.coerceAtLeast(0L))
        syncSubtitleTicker()
    }

    fun updateCcState(enabled: Boolean, preferredLang: String?) {
        updateCcState(enabled = enabled, preferredLang = preferredLang, selectedSubtitle = null)
    }

    fun setABLoopPointA(pointA: Long?) {
        _abLoopState.update { it.copy(pointA = pointA) }
    }

    fun setABLoopPointB(pointB: Long?) {
        _abLoopState.update { it.copy(pointB = pointB) }
    }

    fun clearABLoop() {
        _abLoopState.value = ABLoopState()
    }

    fun setSponsorBlockMode(mode: com.arslandaim.playtube.domain.model.SponsorBlockMode) {
        sponsorBlockMode = mode
        when (mode) {
            com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED -> {
                sponsorSegments = emptyList()
                skippedSponsorSegmentIds.clear()
                _sponsorSegmentsFlow.value = emptyList()
                _activeFlaggedSponsorSegment.value = null
            }
            com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP -> {
                _activeFlaggedSponsorSegment.value = null
            }
            com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY -> {
                val pos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
                updateActiveFlaggedSponsorSegment(pos)
            }
        }
    }

    fun setSponsorSegments(segments: List<com.arslandaim.playtube.domain.model.SponsorSegment>) {
        if (sponsorBlockMode == com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED) {
            sponsorSegments = emptyList()
            skippedSponsorSegmentIds.clear()
            _sponsorSegmentsFlow.value = emptyList()
            _activeFlaggedSponsorSegment.value = null
            return
        }
        sponsorSegments = segments
        skippedSponsorSegmentIds.clear()
        _sponsorSegmentsFlow.value = segments
        if (sponsorBlockMode == com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY) {
            val pos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
            updateActiveFlaggedSponsorSegment(pos)
        } else {
            _activeFlaggedSponsorSegment.value = null
        }
    }

    internal fun findActiveSponsorSegment(currentPos: Long): com.arslandaim.playtube.domain.model.SponsorSegment? {
        if (sponsorSegments.isEmpty()) return null
        return sponsorSegments.firstOrNull { segment ->
            val durationMs = segment.endMs - segment.startMs
            durationMs > 0L && currentPos >= segment.startMs && currentPos < segment.endMs
        }
    }

    internal fun updateActiveFlaggedSponsorSegment(currentPos: Long): com.arslandaim.playtube.domain.model.SponsorSegment? {
        val active = if (sponsorBlockMode == com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY) {
            findActiveSponsorSegment(currentPos)
        } else {
            null
        }
        if (_activeFlaggedSponsorSegment.value != active) {
            _activeFlaggedSponsorSegment.value = active
        }
        return active
    }

    fun skipSponsorSegment(segment: com.arslandaim.playtube.domain.model.SponsorSegment) {
        skippedSponsorSegmentIds.add(segment.UUID)
        _activeFlaggedSponsorSegment.value = null
        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
        player.seekTo(segment.endMs)
        player.setSeekParameters(FAST_SEEK_PARAMETERS)
    }

    internal fun checkAndSkipSponsorSegment(currentPos: Long): com.arslandaim.playtube.domain.model.SponsorSegment? {
        if (sponsorBlockMode != com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP) return null
        if (sponsorSegments.isEmpty()) return null
        val matchingSegment = sponsorSegments.firstOrNull { segment ->
            val durationMs = segment.endMs - segment.startMs
            if (durationMs <= 0L) return@firstOrNull false
            val effectiveEndMs = if (durationMs > 500L) segment.endMs - 250L else segment.endMs
            currentPos >= segment.startMs &&
                currentPos < effectiveEndMs &&
                segment.UUID !in skippedSponsorSegmentIds
        } ?: return null

        skippedSponsorSegmentIds.add(matchingSegment.UUID)
        PTLog.d("PlaybackManager", "Skipping sponsor segment: ${matchingSegment.category}")
        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
        player.seekTo(matchingSegment.endMs)
        player.setSeekParameters(FAST_SEEK_PARAMETERS)
        return matchingSegment
    }

    @OptIn(UnstableApi::class)
    fun prepareNextSource(video: com.arslandaim.playtube.domain.model.VideoItem, bundle: StreamBundle) {
        if (player.mediaItemCount > 1) return
        
        val stream = selectAutoQualityStream(bundle.videoStreams)
            ?: bundle.videoStreams.firstOrNull() ?: return

        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)
        val builtSource = buildPlaybackSource(video.id, bundle, stream, mediaSourceFactory)
        if (builtSource.isDashAbr) {
            queuedNextDashVideoId = video.id
            queuedNextDashVideoStreams = builtSource.dashVideoStreams
        } else {
            queuedNextDashVideoId = null
            queuedNextDashVideoStreams = emptyList()
        }

        player.addMediaSource(1, builtSource.mediaSource)
    }

    fun prepareNextLocalSource(video: com.arslandaim.playtube.domain.model.VideoItem, file: java.io.File) {
        if (player.mediaItemCount > 1) return

        val metadata = MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.uploaderName)
            .setArtworkUri(video.thumbnailUrl.let { Uri.parse(it) })
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setMediaId(video.id)
            .setMediaMetadata(metadata)
            .build()

        player.addMediaItem(1, mediaItem)
    }

    fun setAutoQualityEnabled(enabled: Boolean) {
        isAutoQualityEnabled = enabled
        consecutiveLowBufferTicks = 0
        if (!enabled) {
            dashStartupCapActive = false
            dashWatchdogDowngradeCount = 0
            stopBufferingWatchdog()
        } else if (isActiveDashAbr) {
            pendingManualDashHeight = null
            dashStartupCapActive = false
            dashWatchdogDowngradeCount = 0
            activeDashAutoMaxHeight = AutoQualityPolicy.AUTO_MAX_HEIGHT
            trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
        }
    }

    fun setVolumeBoostLevel(level: com.arslandaim.playtube.utils.VolumeBoostLevel) {
        _volumeBoostLevel.value = level
        if (player.audioSessionId > 0) {
            audioEnhancerManager.attachToAudioSession(player.audioSessionId)
        }
        audioEnhancerManager.setBoostLevel(level)
    }

    fun setAudioOnlyMode(enabled: Boolean) {
        if (_isAudioOnlyMode.value == enabled) return
        _isAudioOnlyMode.value = enabled

        val bundle = currentBundle
        val stream = currentStream
        val videoId = player.currentMediaItem?.mediaId

        val canSwapDedicatedAudioSource =
            bundle != null &&
                stream != null &&
                !videoId.isNullOrBlank() &&
                !bundle.isLive &&
                bundle.videoStreams.isNotEmpty() &&
                !bundle.bestAudioStreamUrl.isNullOrBlank()

        if (!canSwapDedicatedAudioSource) {
            // Local files, live streams, or muxed streams without a dedicated audio URL:
            // toggle video track decoding in-place for instant, gapless continuity.
            if (!enabled) {
                awaitingFirstFrameReset = true
                _renderedVideoId.value = null
            }
            applyVideoTrackDisabled(enabled)
            return
        }

        val pos = player.currentPosition.coerceAtLeast(0L)
        val shouldPlay = player.isPlaying || player.playWhenReady
        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val mediaSourceFactory = createMediaSourceFactory(isManifest)
        val builtSource = buildPlaybackSource(videoId, bundle, stream, mediaSourceFactory)
        isActiveDashAbr = builtSource.isDashAbr
        activeDashVideoStreams = builtSource.dashVideoStreams
        applyTrackParametersForCurrentSource(stream)
        applyVideoTrackDisabled(false)

        awaitingFirstFrameReset = !enabled
        _renderedVideoId.value = null

        lastPlaybackDisruptionTime = System.currentTimeMillis()
        consecutiveLowBufferTicks = 0
        player.setMediaSource(builtSource.mediaSource, pos)
        player.prepare()
        player.playWhenReady = shouldPlay
        val useNativeTracks = currentCcEnabled && externalSubtitleCues.isEmpty()
        trackManager.updateCcState(player, useNativeTracks, currentSelectedSubtitle, currentPreferredLang)
        refreshActiveSubtitleCue(pos)
    }

    private fun dropQuality(): Boolean {
        val bundle = currentBundle ?: return false
        val currentVideoId = player.currentMediaItem?.mediaId ?: return false
        val currentHeight = VideoUtils.parseResolutionHeight(currentStream?.quality)
        val nextLowerStream = AutoQualityPolicy.selectDowngradeStream(
            streams = bundle.videoStreams,
            currentHeight = currentHeight,
            bandwidthEstimateBps = bandwidthSampleTracker.bitrateEstimate,
            hasMeasuredBandwidth = bandwidthSampleTracker.hasMeasuredBandwidth
        ) ?: return false

        lastSwitchWasDowngrade = true
        consecutiveLowBufferTicks = 0
        switchQualitySeamlessly(currentVideoId, bundle, nextLowerStream)
        return true
    }

    private fun applyAutoUpgrade(targetStream: StreamItem): Boolean {
        val bundle = currentBundle ?: return false
        val currentVideoId = player.currentMediaItem?.mediaId ?: return false
        if (targetStream.url == currentStream?.url && targetStream.quality == currentStream?.quality) {
            return false
        }
        lastSwitchWasDowngrade = false
        autoUpgradesForCurrentVideo++
        consecutiveLowBufferTicks = 0
        switchQualitySeamlessly(currentVideoId, bundle, targetStream)
        return true
    }

    private fun startBufferingWatchdog() {
        bufferingWatchdogJob?.cancel()
        if (!isAutoQualityEnabled || _isAudioOnlyMode.value) return
        bufferingWatchdogJob = managerScope.launch {
            if (isActiveDashAbr) {
                while (isActive && player.playbackState == Player.STATE_BUFFERING) {
                    delay(AutoQualityPolicy.DASH_BUFFERING_WATCHDOG_STALL_MS)
                    val dur = if (player.duration == C.TIME_UNSET) 0L else player.duration
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val bufPos = player.bufferedPosition.coerceAtLeast(0L)
                    val isNearEnd = AutoQualityPolicy.isNearEndOfVideo(pos, bufPos, dur)
                    if (player.playbackState != Player.STATE_BUFFERING || !isActiveDashAbr) break
                    if (!player.playWhenReady ||
                        !networkUtils.isNetworkAvailable() ||
                        !isAutoQualityEnabled ||
                        _isAudioOnlyMode.value ||
                        player.isCurrentMediaItemLive ||
                        isNearEnd
                    ) {
                        continue
                    }

                    // Stage 1: Step down Auto DASH max-height cap in-place without rebuilding MediaSource
                    val currentRenderedHeight = player.videoFormat?.height?.takeIf { it > 0 }
                    val effectiveCurrentCap = if (currentRenderedHeight != null) {
                        minOf(activeDashAutoMaxHeight, currentRenderedHeight)
                    } else {
                        activeDashAutoMaxHeight
                    }
                    val availableHeights = activeDashVideoStreams.map {
                        if (it.height > 0) it.height else VideoUtils.parseResolutionHeight(it.quality)
                    }
                    val nextLowerCap = if (dashWatchdogDowngradeCount < 2) {
                        AutoQualityPolicy.selectNextLowerDashCap(effectiveCurrentCap, availableHeights)
                    } else {
                        null
                    }
                    if (nextLowerCap != null) {
                        dashStartupCapActive = false
                        activeDashAutoMaxHeight = nextLowerCap
                        dashWatchdogDowngradeCount++
                        lastQualitySwitchTime = System.currentTimeMillis()
                        PTLog.w(
                            "PlaybackManager",
                            "DASH buffering stall (pos=$pos, bw=${bandwidthSampleTracker.bitrateEstimate}). Stepping down Auto cap to ${nextLowerCap}p."
                        )
                        trackManager.applyAutoVideoSelection(player, nextLowerCap)
                        continue
                    }

                    // Stage 2: Still stalled after cap step-down (or already at lowest rung) -> fall back to single-stream
                    PTLog.w(
                        "PlaybackManager",
                        "Persistent DASH buffering stall (pos=$pos). Falling back to single-stream playback."
                    )
                    fallbackFromDashToSingleStream(
                        reason = "persistent DASH buffering stall",
                        preferConservativeStartupStream = awaitingFirstFrameReset || pos < 5_000L
                    )
                    break
                }
                return@launch
            }

            while (isActive && player.playbackState == Player.STATE_BUFFERING) {
                delay(AutoQualityPolicy.BUFFERING_WATCHDOG_STALL_MS)
                val now = System.currentTimeMillis()
                val dur = if (player.duration == C.TIME_UNSET) 0L else player.duration
                val pos = player.currentPosition.coerceAtLeast(0L)
                val bufPos = player.bufferedPosition.coerceAtLeast(0L)
                val isNearEnd = AutoQualityPolicy.isNearEndOfVideo(pos, bufPos, dur)
                if (player.playbackState == Player.STATE_BUFFERING &&
                    player.playWhenReady &&
                    networkUtils.isNetworkAvailable() &&
                    isAutoQualityEnabled &&
                    !isActiveDashAbr &&
                    !_isAudioOnlyMode.value &&
                    !player.isCurrentMediaItemLive &&
                    !isNearEnd &&
                    now - lastPlaybackDisruptionTime >= AutoQualityPolicy.BUFFERING_WATCHDOG_GRACE_MS
                ) {
                    val currentHeight = VideoUtils.parseResolutionHeight(currentStream?.quality)
                    if (currentHeight > 144) {
                        PTLog.w(
                            "PlaybackManager",
                            "Buffering stall at ${currentStream?.quality} (bw=${bandwidthSampleTracker.bitrateEstimate}). Auto-downgrading."
                        )
                        if (!dropQuality()) break
                    } else {
                        break
                    }
                }
            }
        }
    }

    private fun stopBufferingWatchdog() {
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogJob = null
    }

    private fun startProgressUpdate() {
        progressJob?.cancel()
        progressJob = managerScope.launch {
            while (true) {
                val currentPos = player.currentPosition
                val dur = if (player.duration == C.TIME_UNSET) 0L else player.duration
                val bufPos = player.bufferedPosition
                
                _currentPosition.value = currentPos
                _duration.value = dur
                _bufferedPosition.value = bufPos

                // Dynamic ABR fallback for non-DASH streams; for DASH ABR, restore any temporary watchdog cap once buffer recovers
                val now = System.currentTimeMillis()
                if (isAutoQualityEnabled && isActiveDashAbr && !_isAudioOnlyMode.value && !player.isCurrentMediaItemLive && player.playWhenReady) {
                    val bufferedAheadMs = (bufPos - currentPos).coerceAtLeast(0L)
                    if (!dashStartupCapActive &&
                        activeDashAutoMaxHeight < AutoQualityPolicy.AUTO_MAX_HEIGHT &&
                        bufferedAheadMs >= AutoQualityPolicy.MIN_BUFFER_FOR_UPGRADE_MS &&
                        now - lastQualitySwitchTime >= AutoQualityPolicy.UPGRADE_COOLDOWN_MS
                    ) {
                        activeDashAutoMaxHeight = AutoQualityPolicy.AUTO_MAX_HEIGHT
                        dashWatchdogDowngradeCount = 0
                        lastQualitySwitchTime = now
                        PTLog.d("PlaybackManager", "Healthy DASH buffer (${bufferedAheadMs}ms); restoring Auto cap to ${AutoQualityPolicy.AUTO_MAX_HEIGHT}p")
                        trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
                    }
                    consecutiveLowBufferTicks = 0
                } else if (isAutoQualityEnabled && !isActiveDashAbr && !_isAudioOnlyMode.value && !player.isCurrentMediaItemLive && player.playWhenReady) {
                    val estimate = bandwidthSampleTracker.bitrateEstimate
                    val hasMeasured = bandwidthSampleTracker.hasMeasuredBandwidth
                    val bufferedAheadMs = (bufPos - currentPos).coerceAtLeast(0L)
                    val remainingDurationMs = if (dur > 0L) (dur - currentPos).coerceAtLeast(0L) else 0L
                    val currentHeight = VideoUtils.parseResolutionHeight(currentStream?.quality)
                    val timeSinceDisruption = now - lastPlaybackDisruptionTime

                    if (!AutoQualityPolicy.isNearEndOfVideo(currentPos, bufPos, dur) &&
                        timeSinceDisruption >= AutoQualityPolicy.STARTUP_OR_SEEK_DOWNGRADE_GRACE_MS &&
                        bufferedAheadMs < AutoQualityPolicy.LOW_BUFFER_THRESHOLD_MS
                    ) {
                        consecutiveLowBufferTicks++
                    } else {
                        consecutiveLowBufferTicks = 0
                    }

                    if (AutoQualityPolicy.shouldDowngradeForLowBuffer(
                            currentHeight = currentHeight,
                            currentPositionMs = currentPos,
                            bufferedPositionMs = bufPos,
                            durationMs = dur,
                            timeSinceLastDisruptionMs = timeSinceDisruption,
                            consecutiveLowBufferTicks = consecutiveLowBufferTicks,
                            bandwidthEstimateBps = estimate,
                            hasMeasuredBandwidth = hasMeasured
                        )
                    ) {
                        PTLog.w(
                            "PlaybackManager",
                            "Sustained low buffer (${bufferedAheadMs}ms) & bw=$estimate at ${currentStream?.quality}. Downgrading."
                        )
                        dropQuality()
                    } else {
                        val upgradeTarget = currentBundle?.videoStreams?.let { streams ->
                            AutoQualityPolicy.selectUpgradeStream(
                                streams = streams,
                                currentHeight = currentHeight,
                                bandwidthEstimateBps = estimate,
                                hasMeasuredBandwidth = hasMeasured,
                                bufferedAheadMs = bufferedAheadMs,
                                remainingDurationMs = remainingDurationMs,
                                timeSinceLastSwitchMs = now - lastQualitySwitchTime,
                                lastSwitchWasDowngrade = lastSwitchWasDowngrade,
                                upgradesPerformedForVideo = autoUpgradesForCurrentVideo
                            )
                        }
                        if (upgradeTarget != null) {
                            PTLog.d(
                                "PlaybackManager",
                                "Healthy buffer (${bufferedAheadMs}ms) & bw=$estimate. Direct-upgrading from ${currentStream?.quality} to ${upgradeTarget.quality}."
                            )
                            applyAutoUpgrade(upgradeTarget)
                        }
                    }
                } else {
                    consecutiveLowBufferTicks = 0
                }

                // Update Stats
                val videoFormat = player.videoFormat
                val bandwidth = bandwidthSampleTracker.bitrateEstimate
                _playbackStats.update { stats ->
                    stats.copy(
                        videoFormat = videoFormat?.sampleMimeType,
                        bitrate = videoFormat?.bitrate ?: 0,
                        resolution = videoFormat?.let { "${it.width}x${it.height}" } ?: "",
                        droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: 0,
                        bandwidthEstimate = bandwidth
                    )
                }

                // SponsorBlock Logic
                when (sponsorBlockMode) {
                    com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP -> {
                        if (_activeFlaggedSponsorSegment.value != null) {
                            _activeFlaggedSponsorSegment.value = null
                        }
                        checkAndSkipSponsorSegment(currentPos)?.let { matchingSegment ->
                            _onSponsorSkipped.emit(matchingSegment)
                        }
                    }
                    com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY -> {
                        updateActiveFlaggedSponsorSegment(currentPos)
                    }
                    com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED -> {
                        if (_activeFlaggedSponsorSegment.value != null) {
                            _activeFlaggedSponsorSegment.value = null
                        }
                    }
                }

                // AB Loop Enforcement
                val abState = _abLoopState.value
                if (abState.isActive) {
                    val start = abState.pointA!!
                    val end = abState.pointB!!
                    if (currentPos >= end || currentPos < start) {
                        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
                        player.seekTo(start)
                        player.setSeekParameters(FAST_SEEK_PARAMETERS)
                    }
                }

                delay(500)
            }
        }
    }

    private fun stopProgressUpdate() {
        progressJob?.cancel()
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        val url = currentStream?.url ?: return
        if (url.isBlank() || !url.contains("googlevideo.com")) return

        val streamUserAgent = com.arslandaim.playtube.utils.Constants.resolveStreamUserAgent(url)
        heartbeatJob = managerScope.launch(Dispatchers.IO) {
            // Cap paused keep-alive pings to 6 cycles (~9 minutes) so an abandoned paused player
            // never hammers googlevideo.com indefinitely in the background.
            var pings = 0
            while (isActive && pings < 6) {
                delay(90_000L)
                pings++
                try {
                    val request = okhttp3.Request.Builder()
                        .url(url)
                        .header("User-Agent", streamUserAgent)
                        .header("Range", "bytes=0-1")
                        .build()

                    okHttpClient.newCall(request).execute().use { response ->
                        PTLog.d("PlaybackManager", "Heartbeat sent to stream server. Status: ${response.code}")
                        if (response.code == 403 || response.code == 410) {
                            return@launch
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PTLog.w("PlaybackManager", "Heartbeat failed: ${e.message}")
                }
            }
        }
    }

    private fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    fun cleanUp() {
        stopProgressUpdate()
        stopBufferingWatchdog()
        stopHeartbeat()
        stopSubtitleTicker()
        // We don't remove the listener here because this is a Singleton.
        // If we remove it, subsequent uses of this instance (e.g. re-entering the app) 
        // will not receive updates. The listener is managed by process lifecycle.
        managerScope.coroutineContext.cancelChildren()
    }

    fun release() {
        cleanUp()
        audioEnhancerManager.release()
        // DO NOT call player.release() here. 
        // Both PlaybackManager and ExoPlayer are Singletons. 
        // Releasing the singleton player makes it unusable for the rest of the process lifetime.
    }

    companion object {
        @UnstableApi
        internal val FAST_SEEK_PARAMETERS = androidx.media3.exoplayer.SeekParameters(350_000L, 350_000L)
    }
}

/**
 * Single source of truth for whether playback is permitted to continue when PlayTube is minimized.
 * Audio-Only mode always enables background playback automatically without altering the user's
 * persisted Background Play setting for standard video playback (which defaults to disabled).
 */
fun shouldAllowBackgroundPlayback(
    isBackgroundPlaySettingEnabled: Boolean,
    isAudioOnlyMode: Boolean
): Boolean = isBackgroundPlaySettingEnabled || isAudioOnlyMode

data class PlaybackStats(
    val width: Int = 0,
    val height: Int = 0,
    val videoFormat: String? = null,
    val bitrate: Int = 0,
    val resolution: String = "",
    val droppedFrames: Int = 0,
    val bandwidthEstimate: Long = 0
)

data class ABLoopState(
    val pointA: Long? = null,
    val pointB: Long? = null
) {
    val isActive: Boolean get() = pointA != null && pointB != null && pointB > pointA
}
