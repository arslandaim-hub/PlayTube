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
    val query: String,
    val playlistsQuery: String = "$label music playlist",
    val subtitle: String = ""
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
        MusicMoodChip(
            id = "workout",
            label = "Workout",
            params = null,
            query = "best workout gym training hype songs",
            playlistsQuery = "workout gym motivation music playlist",
            subtitle = "HIGH-ENERGY GYM & TRAINING"
        ),
        MusicMoodChip(
            id = "energize",
            label = "Energize",
            params = null,
            query = "energetic upbeat high energy pop electronic songs",
            playlistsQuery = "energy boost upbeat hits playlist",
            subtitle = "UPBEAT ENERGY BOOST"
        ),
        MusicMoodChip(
            id = "relax",
            label = "Relax",
            params = null,
            query = "relaxing chill acoustic lofi calm songs",
            playlistsQuery = "chill relax unwind music playlist",
            subtitle = "CHILL & UNWIND"
        ),
        MusicMoodChip(
            id = "focus",
            label = "Focus",
            params = null,
            query = "deep focus study instrumental lofi beats",
            playlistsQuery = "deep focus study instrumental playlist",
            subtitle = "DEEP FOCUS & STUDY"
        ),
        MusicMoodChip(
            id = "feel_good",
            label = "Feel good",
            params = null,
            query = "feel good happy upbeat pop hits songs",
            playlistsQuery = "feel good happy mood playlist",
            subtitle = "GOOD VIBES ONLY"
        ),
        MusicMoodChip(
            id = "commute",
            label = "Commute",
            params = null,
            query = "road trip driving indie pop hits songs",
            playlistsQuery = "driving commute road trip music playlist",
            subtitle = "MADE FOR THE DRIVE"
        ),
        MusicMoodChip(
            id = "party",
            label = "Party",
            params = null,
            query = "party dance club edm remix hits songs",
            playlistsQuery = "party dance club hits playlist",
            subtitle = "DANCE & CLUB HITS"
        ),
        MusicMoodChip(
            id = "romance",
            label = "Romance",
            params = null,
            query = "romantic love songs r&b slow ballads",
            playlistsQuery = "romantic love songs r&b playlist",
            subtitle = "LOVE SONGS & BALLADS"
        ),
        MusicMoodChip(
            id = "sad",
            label = "Sad",
            params = null,
            query = "sad emotional heartbreak acoustic indie songs",
            playlistsQuery = "sad emotional songs playlist",
            subtitle = "EMOTIONAL & HEARTFELT"
        ),
        MusicMoodChip(
            id = "sleep",
            label = "Sleep",
            params = null,
            query = "sleep calm peaceful piano ambient music",
            playlistsQuery = "deep sleep relaxing ambient piano playlist",
            subtitle = "CALM & RESTFUL SLEEP"
        )
    )
}
