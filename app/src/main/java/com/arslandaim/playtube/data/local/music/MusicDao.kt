/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local.music

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MusicDao {

    // --- History ---
    @Query("SELECT * FROM music_history ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecentHistory(limit: Int = 100): Flow<List<MusicHistoryEntity>>

    @Query("SELECT * FROM music_history ORDER BY lastPlayedAt DESC LIMIT :limit")
    suspend fun getRecentHistory(limit: Int = 100): List<MusicHistoryEntity>

    @Query("SELECT * FROM music_history ORDER BY playCount DESC, avgCompletionRatio DESC, lastPlayedAt DESC LIMIT :limit")
    suspend fun getMostPlayedHistory(limit: Int = 50): List<MusicHistoryEntity>

    @Query("SELECT * FROM music_history WHERE videoId = :videoId LIMIT 1")
    suspend fun getHistoryItem(videoId: String): MusicHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entity: MusicHistoryEntity)

    @Query("DELETE FROM music_history WHERE videoId = :videoId")
    suspend fun deleteHistoryItem(videoId: String)

    @Query("DELETE FROM music_history")
    suspend fun clearHistory()

    @Query("SELECT * FROM music_history")
    suspend fun getAllHistoryStatic(): List<MusicHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertHistoryIgnoreSync(items: List<MusicHistoryEntity>)

    @Query("DELETE FROM music_history")
    fun clearHistorySync()

    // --- Likes & Dislikes ---
    @Query("SELECT * FROM music_likes WHERE isLiked = 1 ORDER BY updatedAt DESC")
    fun observeLikedTracks(): Flow<List<MusicLikeEntity>>

    @Query("SELECT * FROM music_likes WHERE isLiked = 1 ORDER BY updatedAt DESC")
    suspend fun getLikedTracks(): List<MusicLikeEntity>

    @Query("SELECT videoId FROM music_likes WHERE isLiked = 0")
    suspend fun getDislikedVideoIds(): List<String>

    @Query("SELECT * FROM music_likes WHERE videoId = :videoId LIMIT 1")
    fun observeLikeState(videoId: String): Flow<MusicLikeEntity?>

    @Query("SELECT * FROM music_likes WHERE videoId = :videoId LIMIT 1")
    suspend fun getLikeState(videoId: String): MusicLikeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLike(entity: MusicLikeEntity)

    @Query("DELETE FROM music_likes WHERE videoId = :videoId")
    suspend fun deleteLike(videoId: String)

    @Query("SELECT * FROM music_likes")
    suspend fun getAllLikesStatic(): List<MusicLikeEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertLikesIgnoreSync(items: List<MusicLikeEntity>)

    @Query("DELETE FROM music_likes")
    fun clearLikesSync()

    // --- Artist Affinity ---
    @Query("SELECT * FROM music_artist_affinity ORDER BY affinityScore DESC LIMIT :limit")
    suspend fun getTopArtistAffinities(limit: Int = 50): List<MusicArtistAffinityEntity>

    @Query("SELECT * FROM music_artist_affinity WHERE artistKey = :artistKey LIMIT 1")
    suspend fun getArtistAffinity(artistKey: String): MusicArtistAffinityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtistAffinity(entity: MusicArtistAffinityEntity)

    @Query("DELETE FROM music_artist_affinity")
    suspend fun clearArtistAffinities()

    @Query("SELECT * FROM music_artist_affinity")
    suspend fun getAllArtistAffinitiesStatic(): List<MusicArtistAffinityEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertArtistAffinitiesIgnoreSync(items: List<MusicArtistAffinityEntity>)

    @Query("DELETE FROM music_artist_affinity")
    fun clearArtistAffinitiesSync()

    // --- Co-Play Graph ---
    @Query("SELECT * FROM music_co_play_graph ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentCoPlayEdges(limit: Int = 300): List<MusicCoPlayEntity>

    @Query("SELECT * FROM music_co_play_graph WHERE sourceVideoId = :sourceVideoId ORDER BY weight DESC LIMIT :limit")
    suspend fun getCoPlayEdgesForSource(sourceVideoId: String, limit: Int = 30): List<MusicCoPlayEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCoPlayEdges(edges: List<MusicCoPlayEntity>)

    @Query("DELETE FROM music_co_play_graph WHERE updatedAt < :cutoffMs")
    suspend fun pruneOldCoPlayEdges(cutoffMs: Long)

    @Query("DELETE FROM music_co_play_graph")
    suspend fun clearCoPlayEdges()

    @Query("SELECT * FROM music_co_play_graph")
    suspend fun getAllCoPlayEdgesStatic(): List<MusicCoPlayEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertCoPlayEdgesIgnoreSync(items: List<MusicCoPlayEntity>)

    @Query("DELETE FROM music_co_play_graph")
    fun clearCoPlayEdgesSync()

    // --- Playlists & Saved Collections ---
    @Query("SELECT * FROM music_playlists ORDER BY updatedAt DESC")
    fun observePlaylists(): Flow<List<MusicPlaylistEntity>>

    @Query("SELECT * FROM music_playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): MusicPlaylistEntity?

    @Query("SELECT * FROM music_playlists WHERE remoteBrowseId = :browseId LIMIT 1")
    suspend fun getPlaylistByRemoteId(browseId: String): MusicPlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: MusicPlaylistEntity): Long

    @Query("UPDATE music_playlists SET name = :name, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE music_playlists SET thumbnailUrl = :thumbnailUrl, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistThumbnail(playlistId: Long, thumbnailUrl: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM music_playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT * FROM music_playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    fun observePlaylistTracks(playlistId: Long): Flow<List<MusicPlaylistTrackEntity>>

    @Query("SELECT * FROM music_playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
    suspend fun getPlaylistTracks(playlistId: Long): List<MusicPlaylistTrackEntity>

    @Query("SELECT COUNT(*) FROM music_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getPlaylistTrackCount(playlistId: Long): Int

    @Query("SELECT playlistId FROM music_playlist_tracks WHERE videoId = :videoId")
    suspend fun getPlaylistIdsContainingTrack(videoId: String): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(track: MusicPlaylistTrackEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTracks(tracks: List<MusicPlaylistTrackEntity>)

    @Query("DELETE FROM music_playlist_tracks WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, videoId: String)

    @Query("DELETE FROM music_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("SELECT * FROM music_playlists")
    suspend fun getAllPlaylistsStatic(): List<MusicPlaylistEntity>

    @Query("SELECT * FROM music_playlist_tracks")
    suspend fun getAllPlaylistTracksStatic(): List<MusicPlaylistTrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertPlaylistsIgnoreSync(items: List<MusicPlaylistEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertPlaylistTracksIgnoreSync(items: List<MusicPlaylistTrackEntity>)

    @Query("DELETE FROM music_playlists")
    fun clearPlaylistsSync()

    @Query("DELETE FROM music_playlist_tracks")
    fun clearPlaylistTracksSync()

    // --- Offline Music Downloads ---
    @Query("SELECT * FROM music_downloads ORDER BY downloadedAt DESC")
    fun observeDownloads(): Flow<List<MusicDownloadEntity>>

    @Query("SELECT * FROM music_downloads WHERE status = 'COMPLETED' ORDER BY downloadedAt DESC")
    fun observeCompletedDownloads(): Flow<List<MusicDownloadEntity>>

    @Query("SELECT * FROM music_downloads WHERE videoId = :videoId LIMIT 1")
    fun observeDownload(videoId: String): Flow<MusicDownloadEntity?>

    @Query("SELECT * FROM music_downloads WHERE videoId = :videoId LIMIT 1")
    suspend fun getDownload(videoId: String): MusicDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(download: MusicDownloadEntity)

    @Query("UPDATE music_downloads SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, status = :status WHERE videoId = :videoId")
    suspend fun updateDownloadProgress(videoId: String, downloadedBytes: Long, totalBytes: Long, status: String)

    @Query("DELETE FROM music_downloads WHERE videoId = :videoId")
    suspend fun deleteDownload(videoId: String)

    @Query("SELECT * FROM music_downloads WHERE status = 'COMPLETED' ORDER BY downloadedAt DESC")
    suspend fun getCompletedDownloadsStatic(): List<MusicDownloadEntity>

    @Query("SELECT * FROM music_downloads")
    suspend fun getAllDownloadsStatic(): List<MusicDownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertDownloadsReplaceSync(items: List<MusicDownloadEntity>)

    @Query("DELETE FROM music_downloads")
    fun clearDownloadsSync()

    // --- Music Search History ---
    @Query("SELECT * FROM music_search_history ORDER BY timestamp DESC LIMIT :limit")
    fun observeSearchHistory(limit: Int = 20): Flow<List<MusicSearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchQuery(entity: MusicSearchHistoryEntity)

    @Query("DELETE FROM music_search_history WHERE `query` = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM music_search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT * FROM music_search_history")
    suspend fun getAllSearchHistoryStatic(): List<MusicSearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSearchHistoryIgnoreSync(items: List<MusicSearchHistoryEntity>)

    @Query("DELETE FROM music_search_history")
    fun clearSearchHistorySync()
}
