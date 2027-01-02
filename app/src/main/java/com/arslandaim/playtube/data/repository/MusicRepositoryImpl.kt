/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import android.net.Uri
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicCoPlayEntity
import com.arslandaim.playtube.data.local.music.MusicDao
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistTrackEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.data.network.music.YouTubeMusicClient
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicCollectionDetail
import com.arslandaim.playtube.domain.model.music.MusicCollectionItem
import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicLyrics
import com.arslandaim.playtube.domain.model.music.MusicNextResult
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
import com.arslandaim.playtube.domain.model.music.MusicSearchResult
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.domain.repository.ResolvedMusicStream
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepositoryImpl @Inject constructor(
    private val youTubeMusicClient: YouTubeMusicClient,
    private val videoRepository: VideoRepository,
    private val newPipeInitializer: NewPipeInitializer,
    private val musicDao: MusicDao,
    private val preferencesManager: PreferencesManager
) : MusicRepository {

    private data class CachedAudioStream(
        val stream: ResolvedMusicStream,
        val expiresAtMs: Long
    )

    private val streamCache = ConcurrentHashMap<String, CachedAudioStream>()
    private val inFlightStreams = ConcurrentHashMap<String, Deferred<ResolvedMusicStream?>>()
    private val offlineDownloadsById = ConcurrentHashMap<String, MusicDownloadEntity>()
    private val streamResolutionScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        musicDao.observeCompletedDownloads()
            .onEach { completed ->
                val activeIds = HashSet<String>(completed.size)
                for (entity in completed) {
                    activeIds.add(entity.videoId)
                    offlineDownloadsById[entity.videoId] = entity
                }
                offlineDownloadsById.keys.removeIf { it !in activeIds }
            }
            .launchIn(streamResolutionScope)
    }

    override fun prewarmConnections() {
        youTubeMusicClient.prewarmConnections()
    }

    override fun peekResolvedAudioStream(
        videoId: String,
        quality: MusicAudioQuality
    ): ResolvedMusicStream? {
        if (videoId.isBlank()) return null
        val offline = offlineDownloadsById[videoId]
        if (offline != null && offline.status == MusicDownloadStatus.COMPLETED) {
            val localFile = File(offline.filePath)
            if (localFile.exists() && localFile.length() > 0L) {
                return ResolvedMusicStream(
                    uri = Uri.fromFile(localFile).toString(),
                    isLocalFile = true,
                    mimeType = offline.mimeType,
                    bitrateKbps = offline.bitrateKbps,
                    durationMs = offline.durationMs,
                    contentLength = localFile.length()
                )
            }
        }
        val cacheKey = "${videoId}:${quality.name}"
        val cached = streamCache[cacheKey]
        val now = System.currentTimeMillis()
        if (cached != null && cached.expiresAtMs > now) {
            return cached.stream
        }
        return null
    }

    private suspend fun getCountryCode(): String {
        return runCatching { preferencesManager.contentCountry.first() }
            .getOrNull()
            ?.takeIf { it.length == 2 }
            ?: Locale.getDefault().country.ifBlank { "US" }
    }

    override suspend fun fetchHomeShelves(moodParams: String?): List<MusicShelf> = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchHomeShelves(moodParams = moodParams, countryCode = country)
    }

    override suspend fun fetchHomeFeed(moodParams: String?): YouTubeMusicClient.HomeFeedResponse =
        withContext(Dispatchers.IO) {
            val country = getCountryCode()
            youTubeMusicClient.fetchHomeFeed(moodParams = moodParams, countryCode = country)
        }

    override suspend fun fetchExploreShelves(): List<MusicShelf> = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchExploreShelves(countryCode = country)
    }

    override suspend fun searchMusic(
        query: String,
        filter: MusicSearchFilter
    ): MusicSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext MusicSearchResult()

        val country = getCountryCode()
        val ytmResult = if (filter == MusicSearchFilter.ALL) {
            coroutineScope {
                val allDeferred = async {
                    try {
                        youTubeMusicClient.search(trimmed, MusicSearchFilter.ALL, country)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        MusicSearchResult()
                    }
                }
                val songsDeferred = async {
                    try {
                        youTubeMusicClient.search(trimmed, MusicSearchFilter.SONGS, country)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        MusicSearchResult()
                    }
                }
                mergeAllAndSongsSearchResults(allDeferred.await(), songsDeferred.await())
            }
        } else {
            youTubeMusicClient.search(trimmed, filter, country)
        }

        if (ytmResult.tracks.isNotEmpty() || ytmResult.collections.isNotEmpty() ||
            ytmResult.topResultTrack != null || ytmResult.topResultCollection != null
        ) {
            return@withContext ytmResult
        }

        // Resilient fallback using NewPipeExtractor's YouTube Music search filters
        searchWithNewPipeMusicFallback(trimmed, filter)
    }

    private suspend fun searchWithNewPipeMusicFallback(query: String, filter: MusicSearchFilter): MusicSearchResult {
        return runCatching {
            newPipeInitializer.ensureInitialized()
            val contentFilter = when (filter) {
                MusicSearchFilter.SONGS, MusicSearchFilter.ALL -> "music_songs"
                MusicSearchFilter.VIDEOS -> "music_videos"
                MusicSearchFilter.ALBUMS -> "music_albums"
                MusicSearchFilter.ARTISTS -> "music_artists"
                MusicSearchFilter.PLAYLISTS -> "music_playlists"
            }
            val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(contentFilter), "")
            extractor.fetchPage()
            val tracks = mutableListOf<MusicTrack>()
            val collections = mutableListOf<MusicCollectionItem>()

            for (item in extractor.initialPage.items) {
                when (item) {
                    is StreamInfoItem -> {
                        val videoId = VideoUtils.extractVideoId(item.url)
                        if (videoId.isBlank()) continue
                        val thumb = item.thumbnails.maxByOrNull { it.width }?.url
                            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                        tracks.add(
                            MusicTrack(
                                videoId = videoId,
                                title = item.name.orEmpty().ifBlank { "Unknown Track" },
                                artist = item.uploaderName.orEmpty().ifBlank { "Unknown Artist" },
                                artistId = VideoUtils.extractChannelId(item.uploaderUrl),
                                thumbnailUrl = thumb,
                                durationMs = if (item.duration > 0) item.duration * 1000L else 0L
                            )
                        )
                    }
                    is PlaylistInfoItem -> {
                        val plId = VideoUtils.extractPlaylistId(item.url)
                        if (plId.isBlank()) continue
                        val thumb = item.thumbnails.maxByOrNull { it.width }?.url.orEmpty()
                        collections.add(
                            MusicCollectionItem(
                                id = plId,
                                title = item.name.orEmpty().ifBlank { "Playlist" },
                                subtitle = item.uploaderName.orEmpty(),
                                thumbnailUrl = thumb,
                                type = if (filter == MusicSearchFilter.ALBUMS) MusicCollectionType.ALBUM else MusicCollectionType.PLAYLIST
                            )
                        )
                    }
                    is ChannelInfoItem -> {
                        val chId = VideoUtils.extractChannelId(item.url) ?: continue
                        val thumb = item.thumbnails.maxByOrNull { it.width }?.url.orEmpty()
                        collections.add(
                            MusicCollectionItem(
                                id = chId,
                                title = item.name.orEmpty().ifBlank { "Artist" },
                                subtitle = "Artist",
                                thumbnailUrl = thumb,
                                type = MusicCollectionType.ARTIST
                            )
                        )
                    }
                }
            }
            MusicSearchResult(
                topResultTrack = tracks.firstOrNull(),
                topResultCollection = if (tracks.isEmpty()) collections.firstOrNull() else null,
                tracks = tracks.distinctBy { it.videoId },
                collections = collections.distinctBy { it.id }
            )
        }.onFailure { e ->
            PTLog.w(TAG, "NewPipe music fallback search failed: ${e.message}")
        }.getOrDefault(MusicSearchResult())
    }

    override suspend fun fetchSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchSearchSuggestions(query, country)
    }

    override suspend fun fetchNext(videoId: String, playlistId: String?): MusicNextResult = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchNext(videoId = videoId, playlistId = playlistId, countryCode = country)
    }

    override suspend fun fetchLyrics(lyricsBrowseId: String): MusicLyrics? = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchLyrics(lyricsBrowseId = lyricsBrowseId, countryCode = country)
    }

    override suspend fun fetchRelated(relatedBrowseId: String): List<MusicShelf> = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchRelated(relatedBrowseId = relatedBrowseId, countryCode = country)
    }

    override suspend fun fetchCollectionDetail(
        browseId: String,
        fallbackTitle: String,
        fallbackType: MusicCollectionType
    ): MusicCollectionDetail? = withContext(Dispatchers.IO) {
        val country = getCountryCode()
        youTubeMusicClient.fetchCollectionDetail(
            rawBrowseId = browseId,
            fallbackTitle = fallbackTitle,
            fallbackType = fallbackType,
            countryCode = country
        )
    }

    override suspend fun resolveAudioStream(
        videoId: String,
        quality: MusicAudioQuality,
        forceRefresh: Boolean
    ): ResolvedMusicStream? = withContext(Dispatchers.IO) {
        // 1. Offline downloaded music takes priority for instant zero-data playback
        val downloaded = musicDao.getDownload(videoId)
        if (downloaded != null && downloaded.status == MusicDownloadStatus.COMPLETED) {
            val localFile = File(downloaded.filePath)
            if (localFile.exists() && localFile.length() > 0L) {
                return@withContext ResolvedMusicStream(
                    uri = Uri.fromFile(localFile).toString(),
                    isLocalFile = true,
                    mimeType = downloaded.mimeType,
                    bitrateKbps = downloaded.bitrateKbps,
                    durationMs = downloaded.durationMs,
                    contentLength = localFile.length()
                )
            }
        }

        val cacheKey = "${videoId}:${quality.name}"
        val now = System.currentTimeMillis()
        if (forceRefresh) {
            // Invalidate all quality entries for this videoId on forced refresh (e.g. expired URL)
            streamCache.keys.removeIf { it.startsWith("$videoId:") }
        } else {
            val cached = streamCache[cacheKey]
            if (cached != null && cached.expiresAtMs > now) {
                return@withContext cached.stream
            }
            // Coalesce concurrent requests (e.g. user pressed Next while prefetch was already running).
            // Because in-flight tasks run on streamResolutionScope, cancelling a prefetch caller never
            // cancels or poisons a foreground playback caller awaiting the same Deferred.
            val existing = inFlightStreams[cacheKey]
            if (existing != null) {
                val coalesced = existing.await()
                if (coalesced != null) return@withContext coalesced
            }
        }

        val deferred = streamResolutionScope.async {
            val resolved = runCatching {
                resolveAudioStreamUncached(videoId, quality, forceRefresh)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                PTLog.w(TAG, "Stream resolution failed for $videoId: ${e.message}")
            }.getOrNull()

            if (resolved != null) {
                val completedAt = System.currentTimeMillis()
                pruneStreamCacheIfNeeded(completedAt)
                streamCache[cacheKey] = CachedAudioStream(
                    stream = resolved,
                    expiresAtMs = completedAt + STREAM_CACHE_TTL_MS
                )
            }
            resolved
        }
        deferred.invokeOnCompletion {
            inFlightStreams.remove(cacheKey, deferred)
        }

        val activeDeferred = if (forceRefresh) {
            inFlightStreams[cacheKey] = deferred
            deferred
        } else {
            val previous = inFlightStreams.putIfAbsent(cacheKey, deferred)
            if (previous != null) {
                deferred.cancel()
                previous
            } else {
                deferred
            }
        }

        activeDeferred.await()
    }

    override suspend fun prefetchAudioStream(
        videoId: String,
        quality: MusicAudioQuality
    ): ResolvedMusicStream? {
        return runCatching {
            resolveAudioStream(videoId = videoId, quality = quality, forceRefresh = false)
        }.getOrNull()
    }

    override fun clearStreamCache() {
        streamCache.clear()
    }

    private suspend fun resolveAudioStreamUncached(
        videoId: String,
        quality: MusicAudioQuality,
        forceRefresh: Boolean
    ): ResolvedMusicStream? {
        val country = getCountryCode()
        // Fast path: Staggered hedged race across lightweight InnerTube audio-only `/player` profiles
        // (`ANDROID_VR` + `IOS_PRODUCER`, ~200-350ms). If primary responds quickly, only 1 call is made;
        // if primary stalls >420ms or returns null/403, secondary fires immediately without waiting for full scraping.
        val direct = fetchDirectAudioHedged(
            profiles = youTubeMusicClient.orderedDirectAudioProfiles(),
            hedgeDelayMs = HEDGE_DELAY_MS
        ) { profile ->
            youTubeMusicClient.fetchDirectAudioStreams(
                videoId = videoId,
                countryCode = country,
                profile = profile
            )
        }
        if (direct != null && direct.streams.isNotEmpty()) {
            val chosen = selectAudioStream(direct.streams, quality)
            if (chosen != null && chosen.url.isNotBlank()) {
                return ResolvedMusicStream(
                    uri = chosen.url,
                    isLocalFile = false,
                    mimeType = chosen.mimeType ?: "audio/webm",
                    bitrateKbps = kbps(chosen).takeIf { it > 0 } ?: 128,
                    durationMs = direct.durationMs,
                    userAgent = direct.userAgent,
                    contentLength = chosen.size
                )
            }
        }

        // Resilient fallback: full extractor stream bundle (read-only, does not mutate video playback state)
        val bundle = runCatching {
            videoRepository.getStreamBundle(videoId, forceRefresh = forceRefresh)
        }.onFailure { e ->
            PTLog.w(TAG, "Audio stream resolution failed for $videoId: ${e.message}")
        }.getOrNull() ?: return null

        val chosen = selectAudioStream(bundle.audioStreams, quality)
        val url = chosen?.url
            ?: bundle.bestAudioStreamUrl
            ?: bundle.lowBitrateAudioStreamUrl
            ?: bundle.videoStreams.firstOrNull()?.url
            ?: return null

        return ResolvedMusicStream(
            uri = url,
            isLocalFile = false,
            mimeType = chosen?.mimeType ?: "audio/webm",
            bitrateKbps = chosen?.let { kbps(it).takeIf { b -> b > 0 } } ?: 128,
            durationMs = bundle.durationMs,
            userAgent = bundle.clientUserAgent,
            contentLength = chosen?.size ?: -1L
        )
    }

    private fun pruneStreamCacheIfNeeded(now: Long) {
        if (streamCache.size < MAX_STREAM_CACHE_ENTRIES) return
        streamCache.entries.removeIf { it.value.expiresAtMs <= now }
        if (streamCache.size >= MAX_STREAM_CACHE_ENTRIES) {
            val oldestKeys = streamCache.entries
                .sortedBy { it.value.expiresAtMs }
                .take(streamCache.size - MAX_STREAM_CACHE_ENTRIES / 2)
                .map { it.key }
            oldestKeys.forEach { streamCache.remove(it) }
        }
    }

    private fun selectAudioStream(streams: List<StreamItem>, quality: MusicAudioQuality): StreamItem? {
        return selectPreferredAudioStream(streams, quality)
    }

    private fun kbps(item: StreamItem): Int = if (item.bitrate > 1000) item.bitrate / 1000 else item.bitrate

    // --- Local History & Behavioral Graph ---

    override fun observeHistory(limit: Int): Flow<List<MusicHistoryEntity>> = musicDao.observeRecentHistory(limit)
    override suspend fun getRecentHistory(limit: Int): List<MusicHistoryEntity> = musicDao.getRecentHistory(limit)
    override suspend fun getMostPlayedHistory(limit: Int): List<MusicHistoryEntity> = musicDao.getMostPlayedHistory(limit)
    override suspend fun getHistoryItem(videoId: String): MusicHistoryEntity? = musicDao.getHistoryItem(videoId)
    override suspend fun upsertHistory(entity: MusicHistoryEntity) = musicDao.upsertHistory(entity)
    override suspend fun deleteHistoryItem(videoId: String) = musicDao.deleteHistoryItem(videoId)
    override suspend fun clearHistory() = musicDao.clearHistory()

    override fun observeLikedTracks(): Flow<List<MusicLikeEntity>> = musicDao.observeLikedTracks()
    override suspend fun getLikedTracks(): List<MusicLikeEntity> = musicDao.getLikedTracks()
    override suspend fun getDislikedVideoIds(): Set<String> = musicDao.getDislikedVideoIds().toSet()

    override fun observeLikeStatus(videoId: String): Flow<MusicLikeStatus> {
        return musicDao.observeLikeState(videoId).map { entity ->
            when {
                entity == null -> MusicLikeStatus.NONE
                entity.isLiked -> MusicLikeStatus.LIKED
                else -> MusicLikeStatus.DISLIKED
            }
        }
    }

    override suspend fun getLikeStatus(videoId: String): MusicLikeStatus {
        val entity = musicDao.getLikeState(videoId)
        return when {
            entity == null -> MusicLikeStatus.NONE
            entity.isLiked -> MusicLikeStatus.LIKED
            else -> MusicLikeStatus.DISLIKED
        }
    }

    override suspend fun setLikeStatus(track: MusicTrack, status: MusicLikeStatus) {
        when (status) {
            MusicLikeStatus.NONE -> musicDao.deleteLike(track.videoId)
            MusicLikeStatus.LIKED, MusicLikeStatus.DISLIKED -> {
                musicDao.upsertLike(
                    MusicLikeEntity(
                        videoId = track.videoId,
                        title = track.title,
                        artist = track.artist,
                        artistId = track.artistId,
                        album = track.album,
                        albumId = track.albumId,
                        thumbnailUrl = track.thumbnailUrl,
                        durationMs = track.durationMs,
                        isLiked = status == MusicLikeStatus.LIKED,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    override suspend fun getTopArtistAffinities(limit: Int): List<MusicArtistAffinityEntity> =
        musicDao.getTopArtistAffinities(limit)

    override suspend fun getArtistAffinity(artistKey: String): MusicArtistAffinityEntity? =
        musicDao.getArtistAffinity(artistKey)

    override suspend fun upsertArtistAffinity(entity: MusicArtistAffinityEntity) =
        musicDao.upsertArtistAffinity(entity)

    override suspend fun getRecentCoPlayEdges(limit: Int): List<MusicCoPlayEntity> =
        musicDao.getRecentCoPlayEdges(limit)

    override suspend fun getCoPlayEdgesForSource(sourceVideoId: String, limit: Int): List<MusicCoPlayEntity> =
        musicDao.getCoPlayEdgesForSource(sourceVideoId, limit)

    override suspend fun upsertCoPlayEdges(edges: List<MusicCoPlayEntity>) =
        musicDao.upsertCoPlayEdges(edges)

    override suspend fun pruneOldCoPlayEdges(cutoffMs: Long) =
        musicDao.pruneOldCoPlayEdges(cutoffMs)

    override suspend fun resetTasteProfile() {
        musicDao.clearArtistAffinities()
        musicDao.clearCoPlayEdges()
    }

    // --- Local Playlists & Saved Collections ---

    override fun observePlaylists(): Flow<List<MusicPlaylistEntity>> = musicDao.observePlaylists()
    override fun observePlaylistTracks(playlistId: Long): Flow<List<MusicPlaylistTrackEntity>> =
        musicDao.observePlaylistTracks(playlistId)
    override suspend fun getPlaylistTracks(playlistId: Long): List<MusicPlaylistTrackEntity> =
        musicDao.getPlaylistTracks(playlistId)
    override suspend fun getPlaylistIdsContainingTrack(videoId: String): Set<Long> =
        musicDao.getPlaylistIdsContainingTrack(videoId).toSet()

    override suspend fun createPlaylist(name: String, description: String?): Long {
        val now = System.currentTimeMillis()
        return musicDao.upsertPlaylist(
            MusicPlaylistEntity(
                name = name.trim(),
                description = description,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    override suspend fun renamePlaylist(playlistId: Long, newName: String) {
        musicDao.renamePlaylist(playlistId, newName.trim())
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        musicDao.clearPlaylistTracks(playlistId)
        musicDao.deletePlaylist(playlistId)
    }

    override suspend fun addTrackToPlaylist(playlistId: Long, track: MusicTrack) {
        val nextPos = musicDao.getPlaylistTrackCount(playlistId)
        musicDao.insertPlaylistTrack(
            MusicPlaylistTrackEntity(
                playlistId = playlistId,
                videoId = track.videoId,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId,
                album = track.album,
                albumId = track.albumId,
                thumbnailUrl = track.thumbnailUrl,
                durationMs = track.durationMs,
                position = nextPos
            )
        )
        val playlist = musicDao.getPlaylistById(playlistId)
        if (playlist != null && playlist.thumbnailUrl.isNullOrBlank() && track.thumbnailUrl.isNotBlank()) {
            musicDao.updatePlaylistThumbnail(playlistId, track.thumbnailUrl)
        }
    }

    override suspend fun removeTrackFromPlaylist(playlistId: Long, videoId: String) {
        musicDao.removeTrackFromPlaylist(playlistId, videoId)
    }

    override suspend fun saveRemoteCollection(detail: MusicCollectionDetail): Long {
        val existing = musicDao.getPlaylistByRemoteId(detail.id)
        if (existing != null) return existing.id

        val now = System.currentTimeMillis()
        val id = musicDao.upsertPlaylist(
            MusicPlaylistEntity(
                name = detail.title,
                description = detail.subtitle,
                thumbnailUrl = detail.thumbnailUrl.takeIf { it.isNotBlank() },
                remoteBrowseId = detail.id,
                isAlbum = detail.type == MusicCollectionType.ALBUM || detail.type == MusicCollectionType.SINGLE,
                createdAt = now,
                updatedAt = now
            )
        )
        val entities = detail.tracks.mapIndexed { idx, track ->
            MusicPlaylistTrackEntity(
                playlistId = id,
                videoId = track.videoId,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId,
                album = track.album ?: detail.title,
                albumId = track.albumId ?: detail.id,
                thumbnailUrl = track.thumbnailUrl,
                durationMs = track.durationMs,
                position = idx,
                addedAt = now
            )
        }
        musicDao.insertPlaylistTracks(entities)
        return id
    }

    override suspend fun isRemoteCollectionSaved(browseId: String): Boolean {
        return musicDao.getPlaylistByRemoteId(browseId) != null
    }

    // --- Downloads ---

    override fun observeDownloads(): Flow<List<MusicDownloadEntity>> = musicDao.observeDownloads()
    override fun observeCompletedDownloads(): Flow<List<MusicDownloadEntity>> = musicDao.observeCompletedDownloads()
    override fun observeDownload(videoId: String): Flow<MusicDownloadEntity?> = musicDao.observeDownload(videoId)
    override suspend fun getDownload(videoId: String): MusicDownloadEntity? = musicDao.getDownload(videoId)
    override suspend fun upsertDownload(download: MusicDownloadEntity) = musicDao.upsertDownload(download)
    override suspend fun updateDownloadProgress(
        videoId: String,
        downloadedBytes: Long,
        totalBytes: Long,
        status: String
    ) = musicDao.updateDownloadProgress(videoId, downloadedBytes, totalBytes, status)

    override suspend fun deleteDownloadRecord(videoId: String) = musicDao.deleteDownload(videoId)

    // --- Search History ---

    override fun observeSearchHistory(limit: Int): Flow<List<MusicSearchHistoryEntity>> =
        musicDao.observeSearchHistory(limit)

    override suspend fun saveSearchQuery(query: String) {
        val cleaned = query.trim()
        if (cleaned.isNotEmpty()) {
            musicDao.upsertSearchQuery(MusicSearchHistoryEntity(cleaned, System.currentTimeMillis()))
        }
    }

    override suspend fun deleteSearchQuery(query: String) = musicDao.deleteSearchQuery(query)
    override suspend fun clearSearchHistory() = musicDao.clearSearchHistory()

    companion object {
        private const val TAG = "MusicRepository"
        private const val STREAM_CACHE_TTL_MS = 25L * 60L * 1000L // 25 minutes
        private const val MAX_STREAM_CACHE_ENTRIES = 80
        private const val HEDGE_DELAY_MS = 420L

        private fun streamKbps(item: StreamItem): Int =
            if (item.bitrate > 1000) item.bitrate / 1000 else item.bitrate

        private fun isWebmOpus(item: StreamItem): Boolean {
            val mime = item.mimeType?.lowercase(Locale.ROOT).orEmpty()
            val codec = item.codec?.lowercase(Locale.ROOT).orEmpty()
            val format = item.format.lowercase(Locale.ROOT)
            return mime.contains("webm") || codec.contains("opus") || format.contains("webm")
        }

        /**
         * Selects the optimal adaptive audio stream for PlayTube Music:
         * - Filters out `source=yt_otf` segmented streams and non-original dubbed/descriptive tracks.
         * - Prioritizes WebM/Opus (`itag 251/250/249`) over MP4/M4A (`itag 140/139`) because Media3's
         *   `MatroskaExtractor` decodes from the very first cluster byte with zero moov/sidx seeking,
         *   delivering faster cold-start playback and superior perceptual audio quality per byte.
         */
        internal fun selectPreferredAudioStream(
            streams: List<StreamItem>,
            quality: MusicAudioQuality
        ): StreamItem? {
            if (streams.isEmpty()) return null
            val valid = streams.filter {
                it.url.isNotBlank() && !it.url.contains("source=yt_otf", ignoreCase = true)
            }
            if (valid.isEmpty()) return null

            // Prefer original/primary audio track over auto-dubbed or descriptive tracks
            val originals = valid.filter { track ->
                val type = track.trackType?.uppercase(Locale.ROOT)
                type == null || type == "ORIGINAL" || type == "PRIMARY"
            }
            val pool = originals.ifEmpty { valid }
            val sorted = pool.sortedWith(
                compareBy<StreamItem> { streamKbps(it) }
                    .thenBy { if (isWebmOpus(it)) 1 else 0 }
            )

            return when (quality) {
                MusicAudioQuality.LOW -> {
                    val lowCandidates = sorted.filter { streamKbps(it) in 40..quality.maxBitrateKbps }
                    lowCandidates.firstOrNull { isWebmOpus(it) }
                        ?: lowCandidates.firstOrNull()
                        ?: sorted.firstOrNull { isWebmOpus(it) && streamKbps(it) >= 40 }
                        ?: sorted.first()
                }
                MusicAudioQuality.MEDIUM -> {
                    val medCandidates = sorted.filter { streamKbps(it) <= quality.maxBitrateKbps }
                    if (medCandidates.isNotEmpty()) {
                        // Prefer ~70-135 kbps WebM/Opus (itag 250/251 within cap) or ~128 kbps M4A, favoring WebM near top of tier
                        val topMedKbps = streamKbps(medCandidates.last())
                        medCandidates.lastOrNull { isWebmOpus(it) && streamKbps(it) >= (topMedKbps - 64).coerceAtLeast(64) }
                            ?: medCandidates.last()
                    } else {
                        sorted.first()
                    }
                }
                MusicAudioQuality.HIGH -> {
                    val maxKbps = streamKbps(sorted.last())
                    // Prefer high-bitrate WebM/Opus (e.g. ~140-165 kbps itag 251) first for instant Matroska startup;
                    // fall back to highest bitrate M4A (e.g. itag 140/141) when Opus isn't within top quality band.
                    sorted.lastOrNull { isWebmOpus(it) && streamKbps(it) >= (maxKbps - 36).coerceAtLeast(112) }
                        ?: sorted.last()
                }
            }
        }

        /**
         * Executes a staggered hedged lookup across [profiles]:
         * starts `profiles[0]` immediately, and only fires `profiles[1]` if `profiles[0]` either
         * fails early or exceeds [hedgeDelayMs]. Cancels any slower still-running attempt as soon
         * as one profile returns a non-null result with non-empty streams.
         */
        internal suspend fun <P> fetchDirectAudioHedged(
            profiles: List<P>,
            hedgeDelayMs: Long = HEDGE_DELAY_MS,
            fetcher: suspend (P) -> YouTubeMusicClient.DirectAudioResult?
        ): YouTubeMusicClient.DirectAudioResult? = coroutineScope {
            if (profiles.isEmpty()) return@coroutineScope null
            if (profiles.size == 1) {
                return@coroutineScope runCatching { fetcher(profiles[0]) }
                    .getOrNull()
                    ?.takeIf { it.streams.isNotEmpty() }
            }

            val winner = CompletableDeferred<YouTubeMusicClient.DirectAudioResult?>()
            val primaryFailedEarly = CompletableDeferred<Unit>()

            val primaryJob = launch {
                val res = runCatching { fetcher(profiles[0]) }
                    .getOrNull()
                    ?.takeIf { it.streams.isNotEmpty() }
                if (res != null) {
                    winner.complete(res)
                } else {
                    primaryFailedEarly.complete(Unit)
                }
            }

            val secondaryJob = launch {
                // Wait up to hedgeDelayMs, or wake immediately if primary already returned null/error
                val waiter = launch {
                    delay(hedgeDelayMs)
                    primaryFailedEarly.complete(Unit)
                }
                primaryFailedEarly.await()
                waiter.cancel()
                if (winner.isCompleted) return@launch

                for (idx in 1 until profiles.size) {
                    if (winner.isCompleted) break
                    val res = runCatching { fetcher(profiles[idx]) }
                        .getOrNull()
                        ?.takeIf { it.streams.isNotEmpty() }
                    if (res != null) {
                        winner.complete(res)
                        break
                    }
                }
                if (!primaryJob.isActive && !winner.isCompleted) {
                    winner.complete(null)
                }
            }

            primaryJob.invokeOnCompletion {
                if (!secondaryJob.isActive && !winner.isCompleted) {
                    winner.complete(null)
                }
            }

            val result = winner.await()
            primaryJob.cancel()
            secondaryJob.cancel()
            result
        }

        /**
         * Combines YouTube Music's unfiltered ALL search (Top Result + preview tracks +
         * Albums/Artists/Playlists) with the dedicated SONGS search so the unified "All" tab
         * delivers a full song catalog alongside top results and collections.
         */
        internal fun mergeAllAndSongsSearchResults(
            allResult: MusicSearchResult,
            songsResult: MusicSearchResult
        ): MusicSearchResult {
            val topTrack = allResult.topResultTrack
                ?: if (allResult.topResultCollection == null) songsResult.topResultTrack else null
            val topCollection = allResult.topResultCollection
                ?: if (topTrack == null) songsResult.topResultCollection else null
            val mergedTracks = (songsResult.tracks + allResult.tracks).distinctBy { it.videoId }
            val mergedCollections = (allResult.collections + songsResult.collections).distinctBy { it.id }
            return MusicSearchResult(
                topResultTrack = topTrack,
                topResultCollection = topCollection,
                tracks = mergedTracks,
                collections = mergedCollections
            )
        }
    }
}
