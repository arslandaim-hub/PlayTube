/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local.music

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.arslandaim.playtube.domain.model.music.MusicTrack
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "music_history",
    indices = [Index(value = ["lastPlayedAt"])]
)
data class MusicHistoryEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val playCount: Int = 1,
    val skipCount: Int = 0,
    val avgCompletionRatio: Float = 0f,
    val moodTag: String? = null,
    val lastPlayedAt: Long = System.currentTimeMillis()
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs,
        moodTag = moodTag
    )
}

@Serializable
@Entity(
    tableName = "music_likes",
    indices = [Index(value = ["isLiked", "updatedAt"])]
)
data class MusicLikeEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val isLiked: Boolean, // true = liked, false = disliked
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs
    )
}

@Serializable
@Entity(
    tableName = "music_artist_affinity",
    indices = [Index(value = ["affinityScore"])]
)
data class MusicArtistAffinityEntity(
    @PrimaryKey val artistKey: String, // normalized lowercase artist name or artistId
    val artistId: String? = null,
    val artistName: String,
    val thumbnailUrl: String? = null,
    val affinityScore: Float = 0f,
    val playCount: Int = 0,
    val skipCount: Int = 0,
    val likeCount: Int = 0,
    val dominantMood: String? = null,
    val lastListenedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "music_co_play_graph",
    indices = [
        Index(value = ["candidateVideoId"]),
        Index(value = ["updatedAt"])
    ]
)
data class MusicCoPlayEntity(
    @PrimaryKey val edgeKey: String, // "$sourceVideoId->$candidateVideoId"
    val sourceVideoId: String,
    val candidateVideoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val weight: Float = 1f,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        videoId = candidateVideoId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs
    )
}

@Serializable
@Entity(tableName = "music_playlists")
data class MusicPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val remoteBrowseId: String? = null, // non-null if saved from YTMusic album/playlist
    val isAlbum: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "music_playlist_tracks",
    indices = [
        Index(value = ["playlistId", "videoId"], unique = true),
        Index(value = ["playlistId", "position"])
    ]
)
data class MusicPlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs
    )
}

@Serializable
@Entity(
    tableName = "music_downloads",
    indices = [Index(value = ["status", "downloadedAt"])]
)
data class MusicDownloadEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val filePath: String,
    val mimeType: String = "audio/mp4",
    val bitrateKbps: Int = 128,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val status: String = MusicDownloadStatus.QUEUED, // QUEUED, DOWNLOADING, COMPLETED, FAILED
    val downloadedAt: Long = System.currentTimeMillis()
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs
    )
}

object MusicDownloadStatus {
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
}

@Serializable
@Entity(
    tableName = "music_search_history",
    indices = [Index(value = ["timestamp"])]
)
data class MusicSearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long = System.currentTimeMillis()
)
