package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.*
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.recommendation.CanonicalTopic
import com.arslandaim.playtube.domain.recommendation.TopicClassifier
import com.arslandaim.playtube.domain.repository.LibraryRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdateUserInterestsUseCaseTest {

    private lateinit var fakeRepository: FakeLibraryRepository
    private lateinit var fakePreferencesManager: PreferencesManager
    private lateinit var updateUserInterestsUseCase: UpdateUserInterestsUseCase

    @Before
    fun setup() {
        fakeRepository = FakeLibraryRepository()
        fakePreferencesManager = mockk(relaxed = true) {
            every { isRecommendationsPaused } returns flowOf(false)
            every { isIncognitoMode } returns flowOf(false)
        }
        updateUserInterestsUseCase = UpdateUserInterestsUseCase(fakeRepository, fakePreferencesManager)
    }

    @Test
    fun `recordVideoEngagement stores only canonical topics, channel affinity, and non-short related graph edges`() = runBlocking {
        val relatedLong = VideoItem(
            id = "rel_long_1",
            title = "Jetpack Compose Architecture",
            thumbnailUrl = "https://i.ytimg.com/vi/rel_long_1/hqdefault.jpg",
            uploaderName = "Android Developers",
            uploaderUrl = "https://www.youtube.com/channel/UCVHFbqXqoYvEWM1Ddxl0QDg",
            viewCount = 50_000L,
            uploadDate = "3 days ago",
            duration = 900L,
            isShort = false
        )
        val relatedShort = VideoItem(
            id = "rel_short_1",
            title = "Quick Coding Tip #shorts",
            thumbnailUrl = "https://i.ytimg.com/vi/rel_short_1/hqdefault.jpg",
            uploaderName = "ShortCreator",
            uploaderUrl = null,
            viewCount = 10_000L,
            uploadDate = "1 day ago",
            duration = 30L,
            isShort = true
        )

        updateUserInterestsUseCase.recordVideoEngagement(
            VideoEngagementSignal(
                videoId = "seed_vid_1",
                title = "I Rebuilt My Entire App In Kotlin!",
                category = "Science & Technology",
                tags = listOf("kotlin", "android dev"),
                uploaderName = "Philipp Lackner",
                uploaderUrl = "https://www.youtube.com/channel/UCKNTZMRHPLXfqlbdOI7mCkg",
                watchRatio = 0.90f,
                relatedVideos = listOf(relatedLong, relatedShort)
            )
        )

        // 1. Only canonical topics stored — zero raw title words or channel names
        assertTrue(fakeRepository.interests.isNotEmpty())
        assertTrue(
            "Only canonical topic names may be stored: ${fakeRepository.interests.keys}",
            fakeRepository.interests.keys.all { TopicClassifier.isCanonicalTopicName(it) }
        )
        assertTrue(fakeRepository.interests.containsKey(CanonicalTopic.PROGRAMMING_DEV.displayName))
        assertFalse(fakeRepository.interests.containsKey("Rebuilt"))
        assertFalse(fakeRepository.interests.containsKey("Philipp Lackner"))

        // 2. Channel affinity recorded with real UC channel ID
        assertEquals(1, fakeRepository.channelEngagements.size)
        assertEquals("Philipp Lackner", fakeRepository.channelEngagements.first().channelName)
        assertEquals(CanonicalTopic.PROGRAMMING_DEV.displayName, fakeRepository.channelEngagements.first().dominantTopic)

        // 3. Co-watch graph stored only non-Short related videos
        assertEquals(1, fakeRepository.savedEdges.size)
        assertEquals("rel_long_1", fakeRepository.savedEdges.first().candidateVideoId)
    }

    @Test
    fun `high watch ratio produces stronger canonical topic weight than low watch ratio`() = runBlocking {
        val lowRepo = FakeLibraryRepository()
        val highRepo = FakeLibraryRepository()

        UpdateUserInterestsUseCase(lowRepo, fakePreferencesManager).invoke(
            text = "Awesome Science Documentary",
            baseWeight = 1.0f,
            watchRatio = 0.05f
        )
        UpdateUserInterestsUseCase(highRepo, fakePreferencesManager).invoke(
            text = "Awesome Science Documentary",
            baseWeight = 1.0f,
            watchRatio = 0.95f
        )

        val lowWeight = lowRepo.interests.values.sum()
        val highWeight = highRepo.interests.values.sum()
        assertTrue("Expected high watch ratio weight ($highWeight) > low ($lowWeight)", highWeight > lowWeight)
    }

    @Test
    fun `vague title with only stop words writes nothing to user interests`() = runBlocking {
        updateUserInterestsUseCase("The Best Official Video of Today", 1.0f, 1.0f)

        assertTrue("Expected no interests for vague stop-word title", fakeRepository.interests.isEmpty())
    }

    @Test
    fun `onboarding alias AI maps cleanly to canonical AI and Tech topic`() = runBlocking {
        updateUserInterestsUseCase("AI", 10.0f, 0.5f)

        assertTrue(fakeRepository.interests.containsKey(CanonicalTopic.AI_TECH.displayName))
        assertFalse(fakeRepository.interests.containsKey("Ai"))
    }

    @Test
    fun `markNotInterested penalizes canonical topic, records channel dismissal, and purges graph edges`() = runBlocking {
        fakeRepository.interests[CanonicalTopic.GAMING.displayName] = 5.0f
        val video = VideoItem(
            id = "bad_vid_1",
            title = "Minecraft Speedrun Fails",
            thumbnailUrl = "",
            uploaderName = "SpamGamer",
            uploaderUrl = "https://www.youtube.com/channel/UC1234567890123456789012",
            viewCount = 100L,
            uploadDate = "1 day ago",
            duration = 600L
        )

        MarkNotInterestedUseCase(fakeRepository).invoke(video)

        assertTrue("bad_vid_1" in fakeRepository.blacklistedIds)
        assertTrue("bad_vid_1" in fakeRepository.removedGraphVideoIds)
        assertTrue("SpamGamer" in fakeRepository.dismissedChannels)
        assertTrue(
            "Gaming canonical topic weight should be reduced",
            (fakeRepository.interests[CanonicalTopic.GAMING.displayName] ?: 5.0f) < 5.0f
        )
        assertFalse("Raw title word must not be written", fakeRepository.interests.containsKey("fails"))
    }

    data class RecordedChannelEngagement(
        val channelId: String?,
        val channelName: String,
        val affinityDelta: Float,
        val completionRatio: Float?,
        val dominantTopic: String?
    )

    class FakeLibraryRepository : LibraryRepository {
        val interests = mutableMapOf<String, Float>()
        val savedEdges = mutableListOf<RelatedGraphEntity>()
        val channelEngagements = mutableListOf<RecordedChannelEngagement>()
        val dismissedChannels = mutableListOf<String>()
        val removedGraphVideoIds = mutableListOf<String>()
        val blacklistedIds = mutableSetOf<String>()

        override fun getHistory(): Flow<List<HistoryEntity>> = flowOf(emptyList())
        override suspend fun getRecentHistory(limit: Int): List<HistoryEntity> = emptyList()
        override suspend fun addToHistory(history: HistoryEntity) {}
        override suspend fun updateWatchProgress(videoId: String, progressMs: Long, durationMs: Long) {}
        override suspend fun removeFromHistory(videoId: String) {}
        override suspend fun clearHistory() {}
        override suspend fun getWatchProgressForVideos(videoIds: List<String>): Map<String, Float?> = emptyMap()
        override fun getFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
        override fun isFavorite(videoId: String): Flow<Boolean> = flowOf(false)
        override suspend fun addToFavorites(favorite: FavoriteEntity) {}
        override suspend fun removeFromFavorites(favorite: FavoriteEntity) {}
        override fun getPlaylistFavorites(): Flow<List<PlaylistFavoriteEntity>> = flowOf(emptyList())
        override fun isPlaylistFavorite(playlistId: String): Flow<Boolean> = flowOf(false)
        override suspend fun addToPlaylistFavorites(favorite: PlaylistFavoriteEntity) {}
        override suspend fun removeFromPlaylistFavorites(favorite: PlaylistFavoriteEntity) {}
        override fun getSubscriptions(): Flow<List<SubscriptionEntity>> = flowOf(emptyList())
        override fun isSubscribed(channelId: String): Flow<Boolean> = flowOf(false)
        override suspend fun subscribe(subscription: SubscriptionEntity) {}
        override suspend fun unsubscribe(subscription: SubscriptionEntity) {}
        override suspend fun unsubscribeByIdFuzzy(channelId: String) {}
        override fun getSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun addSearchQuery(query: String) {}
        override suspend fun deleteSearchQuery(query: String) {}
        override suspend fun clearSearchHistory() {}
        override suspend fun getTopInterests(limit: Int): List<UserInterestEntity> =
            interests.entries.sortedByDescending { it.value }.take(limit).map { UserInterestEntity(it.key, it.value) }
        override suspend fun updateInterest(keyword: String, weightDelta: Float) {
            interests[keyword] = (interests[keyword] ?: 0f) + weightDelta
        }
        override suspend fun setInterestWeight(keyword: String, weight: Float) {
            interests[keyword] = weight
        }
        override suspend fun removeInterest(keyword: String) {
            interests.remove(keyword)
        }
        override suspend fun applyInterestDecay(decayFactor: Float) {}
        override suspend fun clearAllInterests() {
            interests.clear()
            savedEdges.clear()
            channelEngagements.clear()
        }
        override suspend fun hasInterests(): Boolean = interests.isNotEmpty()
        override suspend fun saveRelatedGraphEdges(edges: List<RelatedGraphEntity>) {
            savedEdges.addAll(edges)
        }
        override suspend fun removeRelatedEdgesForVideo(videoId: String) {
            removedGraphVideoIds.add(videoId)
        }
        override suspend fun recordChannelEngagement(
            channelId: String?,
            channelName: String,
            thumbnailUrl: String?,
            affinityDelta: Float,
            completionRatio: Float?,
            dominantTopic: String?
        ) {
            channelEngagements.add(
                RecordedChannelEngagement(channelId, channelName, affinityDelta, completionRatio, dominantTopic)
            )
        }
        override suspend fun recordChannelDismissal(channelId: String?, channelName: String, penalty: Float) {
            dismissedChannels.add(channelName)
        }
        override fun getBlacklist(): Flow<List<BlacklistEntity>> = flowOf(emptyList())
        override suspend fun getBlacklistStatic(): List<BlacklistEntity> = emptyList()
        override suspend fun addToBlacklist(id: String, type: BlacklistType) {
            blacklistedIds.add(id)
        }
        override suspend fun removeFromBlacklist(id: String) {
            blacklistedIds.remove(id)
        }
        override suspend fun isBlacklisted(id: String): Boolean = id in blacklistedIds

        override fun getLocalPlaylists(): Flow<List<LocalPlaylistEntity>> = flowOf(emptyList())
        override suspend fun createLocalPlaylist(name: String, description: String?): Long = 0L
        override suspend fun deleteLocalPlaylist(playlist: LocalPlaylistEntity) {}
        override fun getVideosForLocalPlaylist(playlistId: Int): Flow<List<LocalPlaylistVideoEntity>> = flowOf(emptyList())
        override suspend fun addVideoToLocalPlaylist(playlistId: Int, video: VideoItem) {}
        override suspend fun removeVideoFromLocalPlaylist(playlistId: Int, videoId: String) {}
        override suspend fun isVideoInLocalPlaylist(playlistId: Int, videoId: String): Boolean = false
        override fun isVideoInAnyLocalPlaylist(videoId: String): Flow<Boolean> = flowOf(false)
        override fun getAllSavedVideoIds(): Flow<List<String>> = flowOf(emptyList())
        override fun getPlaylistsContainingVideo(videoId: String): Flow<List<Int>> = flowOf(emptyList())
        override fun getCachedFeed(key: String): Flow<FeedCacheEntity?> = flowOf(null)
        override suspend fun updateCachedFeed(key: String, videos: List<VideoItem>) {}
    }
}
