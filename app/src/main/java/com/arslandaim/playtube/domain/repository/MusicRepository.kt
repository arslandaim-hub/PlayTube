/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.repository

import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicCoPlayEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistTrackEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicCollectionDetail
import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicLyrics
import com.arslandaim.playtube.domain.model.music.MusicNextResult
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
import com.arslandaim.playtube.domain.model.music.MusicSearchResult
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicTrack
import kotlinx.coroutines.flow.Flow

data class ResolvedMusicStream(
    val uri: String,
    val isLocalFile: Boolean,
    val mimeType: String?,
    val bitrateKbps: Int,
    val durationMs: Long,
    val userAgent: String? = null,
    val contentLength: Long = -1L
)

interface MusicRepository {
    // --- Remote YouTube Music ---
    suspend fun fetchHomeShelves(moodParams: String? = null): List<MusicShelf>
    suspend fun fetchHomeFeed(moodParams: String? = null): com.arslandaim.playtube.data.network.music.YouTubeMusicClient.HomeFeedResponse =
        com.arslandaim.playtube.data.network.music.YouTubeMusicClient.HomeFeedResponse(
            shelves = fetchHomeShelves(moodParams),
            moodChips = emptyList()
        )
    suspend fun fetchExploreShelves(): List<MusicShelf>
    suspend fun searchMusic(query: String, filter: MusicSearchFilter = MusicSearchFilter.ALL): MusicSearchResult
    suspend fun fetchSearchSuggestions(query: String): List<String>
    suspend fun fetchNext(videoId: String, playlistId: String? = null): MusicNextResult
    suspend fun fetchLyrics(lyricsBrowseId: String): MusicLyrics?
    suspend fun fetchRelated(relatedBrowseId: String): List<MusicShelf>
    suspend fun fetchCollectionDetail(
        browseId: String,
        fallbackTitle: String = "",
        fallbackType: MusicCollectionType = MusicCollectionType.ALBUM
    ): MusicCollectionDetail?

    suspend fun resolveAudioStream(
        videoId: String,
        quality: MusicAudioQuality = MusicAudioQuality.HIGH,
        forceRefresh: Boolean = false
    ): ResolvedMusicStream?

    /**
     * Non-suspending fast check returning an already-cached or completed offline audio stream
     * when immediately available in memory, or `null` if async resolution is required.
     */
    fun peekResolvedAudioStream(
        videoId: String,
        quality: MusicAudioQuality = MusicAudioQuality.HIGH
    ): ResolvedMusicStream? = null

    fun prewarmConnections() {}

    suspend fun prefetchAudioStream(
        videoId: String,
        quality: MusicAudioQuality = MusicAudioQuality.HIGH
    ): ResolvedMusicStream? = resolveAudioStream(videoId, quality, forceRefresh = false)

    fun clearStreamCache() {}

    // --- Local Music History & Behavioral Graph ---
    fun observeHistory(limit: Int = 100): Flow<List<MusicHistoryEntity>>
    suspend fun getRecentHistory(limit: Int = 100): List<MusicHistoryEntity>
    suspend fun getMostPlayedHistory(limit: Int = 50): List<MusicHistoryEntity> = getRecentHistory(limit)
    suspend fun getHistoryItem(videoId: String): MusicHistoryEntity?
    suspend fun upsertHistory(entity: MusicHistoryEntity)
    suspend fun deleteHistoryItem(videoId: String)
    suspend fun clearHistory()

    fun observeLikedTracks(): Flow<List<MusicLikeEntity>>
    suspend fun getLikedTracks(): List<MusicLikeEntity>
    suspend fun getDislikedVideoIds(): Set<String>
    fun observeLikeStatus(videoId: String): Flow<MusicLikeStatus>
    suspend fun getLikeStatus(videoId: String): MusicLikeStatus
    suspend fun setLikeStatus(track: MusicTrack, status: MusicLikeStatus)

    suspend fun getTopArtistAffinities(limit: Int = 50): List<MusicArtistAffinityEntity>
    suspend fun getArtistAffinity(artistKey: String): MusicArtistAffinityEntity?
    suspend fun upsertArtistAffinity(entity: MusicArtistAffinityEntity)

    suspend fun getRecentCoPlayEdges(limit: Int = 300): List<MusicCoPlayEntity>
    suspend fun getCoPlayEdgesForSource(sourceVideoId: String, limit: Int = 30): List<MusicCoPlayEntity>
    suspend fun upsertCoPlayEdges(edges: List<MusicCoPlayEntity>)
    suspend fun pruneOldCoPlayEdges(cutoffMs: Long)
    suspend fun resetTasteProfile() {}

    // --- Local Music Playlists & Saved Collections ---
    fun observePlaylists(): Flow<List<MusicPlaylistEntity>>
    fun observePlaylistTracks(playlistId: Long): Flow<List<MusicPlaylistTrackEntity>>
    suspend fun getPlaylistTracks(playlistId: Long): List<MusicPlaylistTrackEntity>
    suspend fun getPlaylistIdsContainingTrack(videoId: String): Set<Long>
    suspend fun createPlaylist(name: String, description: String? = null): Long
    suspend fun renamePlaylist(playlistId: Long, newName: String)
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun addTrackToPlaylist(playlistId: Long, track: MusicTrack)
    suspend fun removeTrackFromPlaylist(playlistId: Long, videoId: String)
    suspend fun saveRemoteCollection(detail: MusicCollectionDetail): Long
    suspend fun isRemoteCollectionSaved(browseId: String): Boolean

    // --- Local Music Downloads ---
    fun observeDownloads(): Flow<List<MusicDownloadEntity>>
    fun observeCompletedDownloads(): Flow<List<MusicDownloadEntity>>
    fun observeDownload(videoId: String): Flow<MusicDownloadEntity?>
    suspend fun getDownload(videoId: String): MusicDownloadEntity?
    suspend fun upsertDownload(download: MusicDownloadEntity)
    suspend fun updateDownloadProgress(videoId: String, downloadedBytes: Long, totalBytes: Long, status: String)
    suspend fun deleteDownloadRecord(videoId: String)

    // --- Music Search History ---
    fun observeSearchHistory(limit: Int = 20): Flow<List<MusicSearchHistoryEntity>>
    suspend fun saveSearchQuery(query: String)
    suspend fun deleteSearchQuery(query: String)
    suspend fun clearSearchHistory()
}
