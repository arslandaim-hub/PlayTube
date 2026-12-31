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
}
