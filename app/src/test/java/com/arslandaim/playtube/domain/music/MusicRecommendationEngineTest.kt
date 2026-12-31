/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.music

import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.repository.MusicRepository
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicRecommendationEngineTest {

    private val repository = mockk<MusicRepository>(relaxed = true)
    private val engine = MusicRecommendationEngine(repository)

    private fun track(id: String, artist: String) = MusicTrack(
        videoId = id,
        title = "Song $id",
        artist = artist,
        thumbnailUrl = "https://img/$id.jpg",
        durationMs = 200_000L
    )

    @Test
    fun `computeDecayedAffinity decays older listens exponentially`() {
        val now = 1_700_000_000_000L
        val fresh = engine.computeDecayedAffinity(
            previousScore = 10f,
            lastUpdatedMs = now,
            delta = 0f,
            nowMs = now
        )
        val threeWeeksOld = engine.computeDecayedAffinity(
            previousScore = 10f,
            lastUpdatedMs = now - 21L * 86_400_000L,
            delta = 0f,
            nowMs = now
        )
        assertEquals(10f, fresh, 0.01f)
        assertTrue("Expected 21-day half-life decay near 5.0, got $threeWeeksOld", threeWeeksOld in 4.8f..5.2f)
    }

    @Test
    fun `rankCandidates prioritizes high artist affinity and liked tracks over neutral tracks`() {
        val now = 1_700_000_000_000L
        val likedArtistTrack = track("v1", "Daft Punk")
        val neutralTrack = track("v2", "Unknown Artist")
        val coPlayedTrack = track("v3", "Justice")

        val affinities = engine.buildAffinityMap(
            listOf(
                MusicArtistAffinityEntity(
                    artistKey = "daft punk",
                    artistName = "Daft Punk",
                    affinityScore = 15f,
                    playCount = 10,
                    likeCount = 3,
                    lastListenedAt = now
                )
            )
        )

        val ranked = engine.rankCandidates(
            candidates = listOf(neutralTrack, coPlayedTrack, likedArtistTrack),
            affinityMap = affinities,
            coPlayStrength = mapOf("v3" to 2.5f),
            historyById = emptyMap(),
            likedIds = setOf("v1"),
            nowMs = now
        )

        assertEquals("v1", ranked.first().videoId)
        assertEquals("v2", ranked.last().videoId)
    }

    @Test
    fun `enforceArtistDiversity prevents consecutive repeats from the same artist`() {
        val input = listOf(
            track("1", "Artist A"),
            track("2", "Artist A"),
            track("3", "Artist A"),
            track("4", "Artist B"),
            track("5", "Artist C"),
            track("6", "Artist D")
        )
        val diversified = engine.enforceArtistDiversity(input, maxPerArtist = 2, limit = 6)

        assertEquals(5, diversified.size)
        assertEquals(2, diversified.count { it.artist == "Artist A" })
        for (i in 1 until diversified.size) {
            assertFalse(
                "Adjacent tracks should not share artist: ${diversified[i - 1]} and ${diversified[i]}",
                diversified[i - 1].artist == diversified[i].artist
            )
        }
    }

    @Test
    fun `buildForgottenFavorites surfaces older heavily played songs not in recent top 10`() {
        val now = 1_700_000_000_000L
        val oldTime = now - 10L * 86_400_000L
        val recentTime = now - 2L * 3_600_000L

        val recentTen = (1..10).map { idx ->
            MusicHistoryEntity(
                videoId = "recent_$idx",
                title = "Fresh Song $idx",
                artist = "Band $idx",
                thumbnailUrl = "",
                playCount = 3,
                avgCompletionRatio = 0.9f,
                lastPlayedAt = recentTime - idx * 60_000L
            )
        }
        val oldFavorite = MusicHistoryEntity(
            videoId = "oldFav",
            title = "Classic Hit",
            artist = "Band X",
            thumbnailUrl = "",
            playCount = 8,
            avgCompletionRatio = 0.9f,
            lastPlayedAt = oldTime
        )
        val dislikedOld = MusicHistoryEntity(
            videoId = "dislikedOld",
            title = "Skip Me",
            artist = "Band Bad",
            thumbnailUrl = "",
            playCount = 5,
            avgCompletionRatio = 0.8f,
            lastPlayedAt = oldTime
        )

        val likes = listOf(
            MusicLikeEntity(
                videoId = "oldLiked",
                title = "Old Gem",
                artist = "Band Z",
                thumbnailUrl = "",
                isLiked = true,
                updatedAt = oldTime
            )
        )

        val forgotten = engine.buildForgottenFavorites(
            history = recentTen + oldFavorite + dislikedOld,
            liked = likes,
            dislikedIds = setOf("dislikedOld"),
            nowMs = now
        )

        val ids = forgotten.map { it.videoId }.toSet()
        assertTrue("oldFav" in ids)
        assertTrue("oldLiked" in ids)
        assertFalse("recent_1" in ids)
        assertFalse("dislikedOld" in ids)
    }

    @Test
    fun `isGenuineMoodBrowseResponse rejects stale generic home overlap and accepts distinct mood shelves`() {
        val unfilteredHomeIds = setOf("h1", "h2", "h3", "h4", "h5")

        val staleFallbackShelves = listOf(
            com.arslandaim.playtube.domain.model.music.MusicShelf(
                id = "stale",
                title = "Quick picks",
                layout = com.arslandaim.playtube.domain.model.music.MusicShelfLayout.QUICK_PICKS_GRID,
                tracks = listOf(
                    track("h1", "Pop A"),
                    track("h2", "Pop B"),
                    track("h3", "Pop C"),
                    track("h4", "Pop D"),
                    track("new1", "Pop E")
                )
            )
        )
        assertFalse(
            "Should reject response with 80% overlap with unfiltered home",
            engine.isGenuineMoodBrowseResponse(staleFallbackShelves, unfilteredHomeIds)
        )

        val genuineWorkoutShelves = listOf(
            com.arslandaim.playtube.domain.model.music.MusicShelf(
                id = "workout",
                title = "Workout hits",
                layout = com.arslandaim.playtube.domain.model.music.MusicShelfLayout.QUICK_PICKS_GRID,
                tracks = listOf(
                    track("w1", "Gym Artist 1"),
                    track("w2", "Gym Artist 2"),
                    track("w3", "Gym Artist 3"),
                    track("h1", "Pop A")
                )
            )
        )
        assertTrue(
            "Should accept genuine mood response with low overlap (25%)",
            engine.isGenuineMoodBrowseResponse(genuineWorkoutShelves, unfilteredHomeIds)
        )
    }

    @Test
    fun `buildHomeShelves for Workout mood returns genuine workout songs and playlists even when browse ignores params`() =
        kotlinx.coroutines.runBlocking {
            val homeTracks = listOf(
                track("home1", "Ballad A"),
                track("home2", "Ballad B"),
                track("home3", "Ballad C")
            )
            val homeShelf = com.arslandaim.playtube.domain.model.music.MusicShelf(
                id = "home",
                title = "Quick picks",
                layout = com.arslandaim.playtube.domain.model.music.MusicShelfLayout.QUICK_PICKS_GRID,
                tracks = homeTracks
            )
            val workoutTracks = listOf(
                track("gym1", "Eminem"),
                track("gym2", "DMX"),
                track("gym3", "David Guetta")
            )
            val workoutPlaylist = com.arslandaim.playtube.domain.model.music.MusicCollectionItem(
                id = "PL_workout_1",
                title = "Ultimate Gym Workout Hits",
                subtitle = "Playlist",
                thumbnailUrl = "https://img/pl.jpg",
                type = com.arslandaim.playtube.domain.model.music.MusicCollectionType.PLAYLIST
            )

            io.mockk.coEvery { repository.getRecentHistory(any()) } returns emptyList()
            io.mockk.coEvery { repository.getLikedTracks() } returns emptyList()
            io.mockk.coEvery { repository.getDislikedVideoIds() } returns emptySet()
            io.mockk.coEvery { repository.getTopArtistAffinities(any()) } returns emptyList()
            io.mockk.coEvery { repository.getRecentCoPlayEdges(any()) } returns emptyList()
            io.mockk.coEvery { repository.fetchHomeFeed(null) } returns
                com.arslandaim.playtube.data.network.music.YouTubeMusicClient.HomeFeedResponse(
                    shelves = listOf(homeShelf),
                    moodChips = listOf(
                        com.arslandaim.playtube.domain.model.music.MusicMoodChip(
                            id = "workout",
                            label = "Workout",
                            params = "staleOrIgnoredParam",
                            query = "workout music"
                        )
                    )
                )
            // Simulate YouTube Music returning the exact same generic home tracks when given mood params
            io.mockk.coEvery { repository.fetchHomeShelves(moodParams = "staleOrIgnoredParam") } returns listOf(homeShelf)
            io.mockk.coEvery {
                repository.searchMusic(any(), com.arslandaim.playtube.domain.model.music.MusicSearchFilter.SONGS)
            } returns com.arslandaim.playtube.domain.model.music.MusicSearchResult(tracks = workoutTracks)
            io.mockk.coEvery {
                repository.searchMusic(any(), com.arslandaim.playtube.domain.model.music.MusicSearchFilter.PLAYLISTS)
            } returns com.arslandaim.playtube.domain.model.music.MusicSearchResult(collections = listOf(workoutPlaylist))

            // 1. Load unfiltered home first so unfiltered IDs & live chip params are recorded
            engine.buildHomeShelves(selectedMood = null, forceRefresh = true)

            // 2. Select Workout mood
            val workoutMood = com.arslandaim.playtube.domain.model.music.MusicMoodPresets.defaultMoods
                .first { it.id == "workout" }
            val moodShelves = engine.buildHomeShelves(selectedMood = workoutMood, forceRefresh = true)

            val returnedTrackIds = moodShelves.flatMap { it.tracks }.map { it.videoId }.toSet()
            val returnedPlaylistIds = moodShelves.flatMap { it.collections }.map { it.id }.toSet()

            assertTrue("Workout picks should contain targeted gym tracks", "gym1" in returnedTrackIds)
            assertTrue("Workout picks should contain targeted gym tracks", "gym2" in returnedTrackIds)
            assertFalse("Stale generic home tracks must not leak into Workout", "home1" in returnedTrackIds)
            assertTrue("Workout playlists should be included", "PL_workout_1" in returnedPlaylistIds)
        }

    @Test
    fun `buildForYouShelf prioritizes most-played artists and radio neighbors while deduplicating Quick Picks`() {
        val now = 1_700_000_000_000L
        val mostPlayed = listOf(
            MusicHistoryEntity(
                videoId = "fav1",
                title = "Starboy",
                artist = "The Weeknd",
                thumbnailUrl = "",
                playCount = 24,
                avgCompletionRatio = 0.95f,
                lastPlayedAt = now - 3_600_000L
            ),
            MusicHistoryEntity(
                videoId = "fav2",
                title = "Instant Crush",
                artist = "Daft Punk",
                thumbnailUrl = "",
                playCount = 15,
                avgCompletionRatio = 0.9f,
                lastPlayedAt = now - 7_200_000L
            )
        )

        val candidates = listOf(
            track("qp1", "Random Artist"),
            track("wknd_fresh", "The Weeknd"),
            track("dp_fresh", "Daft Punk"),
            track("radio_neighbor", "Kavinsky"),
            track("neutral_1", "Generic Band 1"),
            track("neutral_2", "Generic Band 2"),
            track("disliked_wknd", "The Weeknd")
        )

        val shelf = engine.buildForYouShelf(
            mostPlayed = mostPlayed,
            affinities = emptyList(),
            coPlayEdges = listOf(
                com.arslandaim.playtube.data.local.music.MusicCoPlayEntity(
                    edgeKey = "fav1->radio_neighbor",
                    sourceVideoId = "fav1",
                    candidateVideoId = "radio_neighbor",
                    title = "Nightcall",
                    artist = "Kavinsky",
                    thumbnailUrl = "",
                    weight = 2.5f,
                    updatedAt = now
                )
            ),
            mostPlayedRadioTracks = listOf(track("radio_neighbor", "Kavinsky")),
            candidatePool = candidates,
            excludeQuickPickIds = setOf("qp1"),
            historyById = mostPlayed.associateBy { it.videoId },
            likedIds = emptySet(),
            dislikedIds = setOf("disliked_wknd"),
            affinityMap = emptyMap(),
            nowMs = now
        )

        assertTrue("For you shelf should be produced", shelf != null)
        assertEquals("For you", shelf!!.title)
        assertTrue(
            "Subtitle should reference top played artists, got: ${shelf.subtitle}",
            shelf.subtitle.orEmpty().contains("The Weeknd") && shelf.subtitle.orEmpty().contains("Daft Punk")
        )
        val ids = shelf.tracks.map { it.videoId }
        assertFalse("Disliked tracks must be excluded", "disliked_wknd" in ids)
        assertFalse("Quick Picks tracks should be deduplicated when fresh candidates exist", "qp1" in ids)
        assertTrue("Most-played artist fresh track should rank in top 3", "wknd_fresh" in ids.take(3))
        assertTrue("Most-played radio neighbor should rank in top 3", "radio_neighbor" in ids.take(3))
    }

    @Test
    fun `buildHomeShelves includes For you shelf seeded from most-played songs`() =
        kotlinx.coroutines.runBlocking {
            val now = 1_700_000_000_000L
            val mostPlayed = listOf(
                MusicHistoryEntity(
                    videoId = "topPlayed1",
                    title = "Blinding Lights",
                    artist = "The Weeknd",
                    thumbnailUrl = "",
                    playCount = 30,
                    avgCompletionRatio = 0.96f,
                    lastPlayedAt = now - 3_600_000L
                )
            )
            val radioFromMostPlayed = listOf(
                track("fy1", "The Weeknd"),
                track("fy2", "Kavinsky"),
                track("fy3", "Gesaffelstein"),
                track("fy4", "Daft Punk"),
                track("fy5", "Tame Impala")
            )
            val remoteHomeTracks = (1..16).map { i -> track("rh_$i", "Artist $i") }

            io.mockk.coEvery { repository.getRecentHistory(any()) } returns mostPlayed
            io.mockk.coEvery { repository.getMostPlayedHistory(any()) } returns mostPlayed
            io.mockk.coEvery { repository.getLikedTracks() } returns emptyList()
            io.mockk.coEvery { repository.getDislikedVideoIds() } returns emptySet()
            io.mockk.coEvery { repository.getTopArtistAffinities(any()) } returns emptyList()
            io.mockk.coEvery { repository.getRecentCoPlayEdges(any()) } returns emptyList()
            io.mockk.coEvery { repository.fetchNext("topPlayed1", any()) } returns
                com.arslandaim.playtube.domain.model.music.MusicNextResult(radioTracks = radioFromMostPlayed)
            io.mockk.coEvery { repository.fetchHomeFeed(null) } returns
                com.arslandaim.playtube.data.network.music.YouTubeMusicClient.HomeFeedResponse(
                    shelves = listOf(
                        com.arslandaim.playtube.domain.model.music.MusicShelf(
                            id = "remote_qp",
                            title = "Quick picks",
                            layout = com.arslandaim.playtube.domain.model.music.MusicShelfLayout.QUICK_PICKS_GRID,
                            tracks = remoteHomeTracks
                        )
                    ),
                    moodChips = emptyList()
                )

            val shelves = engine.buildHomeShelves(selectedMood = null, forceRefresh = true)
            val forYou = shelves.firstOrNull { it.id == "personalized_for_you" }
            assertTrue("Expected personalized_for_you shelf on Music Home", forYou != null)
            assertEquals("For you", forYou!!.title)
            assertTrue("For you shelf should have tracks", forYou.tracks.isNotEmpty())
        }

    @Test
    fun `formatStorageSize formats zero, KB, MB, and GB cleanly`() {
        assertEquals("0 MB", com.arslandaim.playtube.ui.screens.music.MusicViewModel.formatStorageSize(0L))
        assertEquals("512 KB", com.arslandaim.playtube.ui.screens.music.MusicViewModel.formatStorageSize(512L * 1024L))
        assertEquals("2.5 MB", com.arslandaim.playtube.ui.screens.music.MusicViewModel.formatStorageSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", com.arslandaim.playtube.ui.screens.music.MusicViewModel.formatStorageSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
