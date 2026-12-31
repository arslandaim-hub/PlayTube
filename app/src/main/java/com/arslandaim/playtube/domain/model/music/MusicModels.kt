/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.model.music

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Keep
@Immutable
@Serializable
data class MusicTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val thumbnailUrl: String,
    val durationMs: Long = 0L,
    val isExplicit: Boolean = false,
    val playCountText: String? = null,
    val moodTag: String? = null
)

enum class MusicCollectionType {
    ALBUM,
    PLAYLIST,
    ARTIST,
    MIX,
    SINGLE
}

@Immutable
data class MusicCollectionItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String,
    val type: MusicCollectionType,
    val tracks: List<MusicTrack> = emptyList()
)

enum class MusicShelfLayout {
    QUICK_PICKS_GRID,
    LISTEN_AGAIN_GRID,
    TRACK_CAROUSEL,
    COLLECTION_CAROUSEL
}

@Immutable
data class MusicShelf(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val layout: MusicShelfLayout,
    val tracks: List<MusicTrack> = emptyList(),
    val collections: List<MusicCollectionItem> = emptyList()
)

@Immutable
data class MusicMoodChip(
    val id: String,
    val label: String,
    val params: String? = null,
    val query: String
)

@Immutable
data class MusicLyrics(
    val text: String,
    val source: String? = null
)

enum class MusicSearchFilter(val ytmParams: String?) {
    ALL(null),
    SONGS("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    ALBUMS("EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"),
    ARTISTS("EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D"),
    PLAYLISTS("EgWKAQIoAWoKEAkQBRAKEAMQBA%3D%3D"),
    VIDEOS("EgWKAQIQAWoKEAkQBRAKEAMQBA%3D%3D")
}

@Immutable
data class MusicSearchResult(
    val topResultTrack: MusicTrack? = null,
    val topResultCollection: MusicCollectionItem? = null,
    val tracks: List<MusicTrack> = emptyList(),
    val collections: List<MusicCollectionItem> = emptyList()
)

@Immutable
data class MusicCollectionDetail(
    val id: String,
    val title: String,
    val subtitle: String,
    val description: String? = null,
    val thumbnailUrl: String,
    val type: MusicCollectionType,
    val tracks: List<MusicTrack>,
    val relatedCollections: List<MusicCollectionItem> = emptyList()
)

@Immutable
data class MusicNextResult(
    val radioTracks: List<MusicTrack> = emptyList(),
    val lyricsBrowseId: String? = null,
    val relatedBrowseId: String? = null
)

enum class MusicAudioQuality(val label: String, val maxBitrateKbps: Int) {
    LOW("Low (64 kbps)", 72),
    MEDIUM("Normal (128 kbps)", 140),
    HIGH("High (Best)", Int.MAX_VALUE)
}

enum class MusicRepeatMode {
    OFF,
    ALL,
    ONE
}

enum class MusicLikeStatus {
    NONE,
    LIKED,
    DISLIKED
}

object MusicMoodPresets {
    val defaultMoods: List<MusicMoodChip> = listOf(
        MusicMoodChip("energize", "Energize", "ggMPOg1uX1JOQWZFeDByc2Jm", "energetic upbeat pop electronic music"),
        MusicMoodChip("relax", "Relax", "ggMPOg1uX2lRZUZiMnNrQnJW", "relaxing chill acoustic lofi music"),
        MusicMoodChip("workout", "Workout", "ggMPOg1uX09LWkhnTjRGRUJh", "workout gym hip hop electronic hype music"),
        MusicMoodChip("focus", "Focus", "ggMPOg1uX0NvNGNhWThMYWRh", "deep focus instrumental ambient study music"),
        MusicMoodChip("feel_good", "Feel good", "ggMPOg1uXzZQbDB5eThLRTQ3", "feel good happy upbeat hits music"),
        MusicMoodChip("commute", "Commute", "ggMPOg1uX044Z2o5WERLckpU", "driving commute indie pop hits music"),
        MusicMoodChip("party", "Party", "ggMPOg1uX0V6S29uT0h1", "party dance club remix music"),
        MusicMoodChip("romance", "Romance", "ggMPOg1uX054d1h0Z2h2", "romantic love ballads r&b music"),
        MusicMoodChip("sad", "Sad", "ggMPOg1uX1N6a1l5", "sad emotional indie acoustic songs"),
        MusicMoodChip("sleep", "Sleep", "ggMPOg1uX1M4a1l5", "sleep calm piano rain ambient music")
    )
}
