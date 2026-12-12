/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.FeedCacheEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.network.ChannelRssParser
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.workers.NotificationWorkScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SubscriptionsFeedDurationTest {

    private lateinit var testScope: CoroutineScope

    private val channelIdA = "UC_x5XG1OV2P6uZZ5FSM9Ttw"
    private val channelIdB = "UCBJycsmduvYEL83R_U4JriQ"

    private fun rssVideo(
        id: String,
        channelId: String,
        rawDate: Long,
        viewCount: Long = 100L,
        uploadDate: String = "1 hour ago",
        duration: Long = 0L,
        uploaderThumbnailUrl: String? = null
    ): VideoItem {
        return VideoItem(
            id = id,
            title = "Video $id",
            thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            uploaderName = "Channel $channelId",
            uploaderUrl = Constants.YouTube.CHANNEL_URL_PREFIX + channelId,
            uploaderThumbnailUrl = uploaderThumbnailUrl,
            viewCount = viewCount,
            uploadDate = uploadDate,
            rawUploadDate = rawDate,
            duration = duration
        )
    }

    @Before
    fun setUp() {
        SubscriptionsFeedViewModel.resetSyncStateForTests()
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic("androidx.lifecycle.ViewModelKt")
        every { any<ViewModel>().viewModelScope } returns testScope
    }

    @After
    fun tearDown() {
        testScope.cancel()
        unmockkStatic("androidx.lifecycle.ViewModelKt")
        unmockkObject(PTLog)
        SubscriptionsFeedViewModel.resetSyncStateForTests()
    }

    private fun createViewModel(
        libraryRepository: LibraryRepository,
        videoRepository: VideoRepository,
        channelRssParser: ChannelRssParser
    ): SubscriptionsFeedViewModel {
        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.isSubscriptionNotificationsEnabled } returns flowOf(true)
        every { libraryRepository.getHistory() } returns flowOf(emptyList())

        return SubscriptionsFeedViewModel(
            libraryRepository = libraryRepository,
            videoRepository = videoRepository,
            channelRssParser = channelRssParser,
            toggleFavoriteUseCase = mockk<ToggleFavoriteUseCase>(relaxed = true),
            getVideoStreamsUseCase = mockk<GetVideoStreamsUseCase>(relaxed = true),
            downloadVideoUseCase = mockk<DownloadVideoUseCase>(relaxed = true),
            preferencesManager = preferencesManager,
            notificationWorkScheduler = mockk<NotificationWorkScheduler>(relaxed = true)
        )
    }

    @Test
    fun `RSS feed videos with zero duration get enriched via channel duration lookup and persisted to cache`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>()

        val subs = listOf(
            SubscriptionEntity(channelIdA, "Google Developers", thumbnailUrl = "https://img/avatarA.jpg"),
            SubscriptionEntity(channelIdB, "MKBHD", thumbnailUrl = "https://img/avatarB.jpg")
        )
        every { libraryRepository.getSubscriptions() } returns flowOf(subs)
        every { libraryRepository.getCachedFeed("subs_all") } returns flowOf(null)

        // Video B1 already has a cached duration; A1 needs background enrichment
        every { videoRepository.getCachedVideoDuration("vid_a1_0001") } returns null
        every { videoRepository.getCachedVideoDuration("vid_b1_0001") } returns 542L

        coEvery { channelRssParser.fetchChannelFeed(channelIdA) } returns listOf(
            rssVideo("vid_a1_0001", channelIdA, rawDate = 2000L)
        )
        coEvery { channelRssParser.fetchChannelFeed(channelIdB) } returns listOf(
            rssVideo("vid_b1_0001", channelIdB, rawDate = 1000L)
        )

        val persistedWithDuration = CompletableDeferred<List<VideoItem>>()
        coEvery { libraryRepository.updateCachedFeed("subs_all", any()) } answers {
            val saved = secondArg<List<VideoItem>>()
            if (saved.any { it.id == "vid_a1_0001" && it.duration == 815L }) {
                persistedWithDuration.complete(saved)
            }
        }

        coEvery { videoRepository.getChannelVideoDurations(channelIdA) } returns mapOf(
            "vid_a1_0001" to 815L
        )
        coEvery { videoRepository.getChannelVideoDurations(channelIdB) } returns emptyMap()

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)

        val enrichedState = withTimeout(5_000L) {
            viewModel.uiState.first { state ->
                val vA = state.activeFeed.videos.find { it.id == "vid_a1_0001" }
                val vB = state.activeFeed.videos.find { it.id == "vid_b1_0001" }
                vA?.duration == 815L && vB?.duration == 542L
            }
        }

        val vA = enrichedState.activeFeed.videos.first { it.id == "vid_a1_0001" }
        val vB = enrichedState.activeFeed.videos.first { it.id == "vid_b1_0001" }
        assertEquals(815L, vA.duration)
        assertEquals("https://img/avatarA.jpg", vA.uploaderThumbnailUrl)
        assertEquals(542L, vB.duration)
        assertEquals("https://img/avatarB.jpg", vB.uploaderThumbnailUrl)

        // Channel B already had cached duration, so no network duration lookup should be needed for it
        coVerify(exactly = 1) { videoRepository.getChannelVideoDurations(channelIdA) }
        coVerify(exactly = 0) { videoRepository.getChannelVideoDurations(channelIdB) }

        val savedVideos = withTimeout(5_000L) { persistedWithDuration.await() }
        assertEquals(815L, savedVideos.first { it.id == "vid_a1_0001" }.duration)
    }

    @Test
    fun `fresh RSS merge updates view count and upload date while preserving previously enriched duration`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>()

        val subsFlow = MutableStateFlow<List<SubscriptionEntity>>(emptyList())
        val cachedVideo = rssVideo(
            id = "vid_a1_0001",
            channelId = channelIdA,
            rawDate = 2000L,
            viewCount = 150L,
            uploadDate = "10 minutes ago",
            duration = 620L,
            uploaderThumbnailUrl = "https://img/avatarA.jpg"
        )
        every { libraryRepository.getSubscriptions() } returns subsFlow
        every { libraryRepository.getCachedFeed("subs_all") } returns flowOf(
            FeedCacheEntity(feedKey = "subs_all", videos = listOf(cachedVideo), timestamp = 1000L)
        )
        every { videoRepository.getCachedVideoDuration(any()) } returns null
        coEvery { channelRssParser.fetchChannelFeed(channelIdA) } returns listOf(
            rssVideo(
                id = "vid_a1_0001",
                channelId = channelIdA,
                rawDate = 2000L,
                viewCount = 9_500L,
                uploadDate = "2 hours ago",
                duration = 0L
            )
        )

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)

        // Trigger sync after cached feed is hydrated
        subsFlow.value = listOf(
            SubscriptionEntity(channelIdA, "Google Developers", thumbnailUrl = "https://img/avatarA.jpg")
        )

        val mergedState = withTimeout(5_000L) {
            viewModel.uiState.first { state ->
                state.activeFeed.videos.any { it.id == "vid_a1_0001" && it.viewCount == 9_500L }
            }
        }

        val merged = mergedState.activeFeed.videos.first { it.id == "vid_a1_0001" }
        assertEquals(9_500L, merged.viewCount)
        assertEquals("2 hours ago", merged.uploadDate)
        assertEquals(620L, merged.duration)
        assertEquals("https://img/avatarA.jpg", merged.uploaderThumbnailUrl)
        // Since duration was preserved from cached item, no extra duration fetch is required
        coVerify(exactly = 0) { videoRepository.getChannelVideoDurations(any()) }
    }

    @Test
    fun `metadata-only subscription updates during active sync do not restart feed fetch, preserve chronological order, and hydrate avatars`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>()

        val channelASyncStarted = CompletableDeferred<Unit>()
        val releaseChannelASync = CompletableDeferred<Unit>()
        val fetchCountA = java.util.concurrent.atomic.AtomicInteger(0)
        val fetchCountB = java.util.concurrent.atomic.AtomicInteger(0)

        val subsFlow = MutableStateFlow(
            listOf(
                SubscriptionEntity(channelIdA, "Google Developers", thumbnailUrl = null, subscriberCount = null),
                SubscriptionEntity(channelIdB, "MKBHD", thumbnailUrl = null, subscriberCount = null)
            )
        )
        every { libraryRepository.getSubscriptions() } returns subsFlow
        every { libraryRepository.getCachedFeed("subs_all") } returns flowOf(null)
        every { videoRepository.getCachedVideoDuration(any()) } returns 300L

        coEvery { channelRssParser.fetchChannelFeed(channelIdA) } coAnswers {
            fetchCountA.incrementAndGet()
            channelASyncStarted.complete(Unit)
            releaseChannelASync.await()
            listOf(
                rssVideo("vid_a_old", channelIdA, rawDate = 1_000L, duration = 300L),
                rssVideo("vid_a_newest", channelIdA, rawDate = 5_000L, duration = 300L)
            )
        }
        coEvery { channelRssParser.fetchChannelFeed(channelIdB) } coAnswers {
            fetchCountB.incrementAndGet()
            listOf(
                rssVideo("vid_b_mid", channelIdB, rawDate = 3_000L, duration = 300L)
            )
        }

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)

        // Wait until the single feed fetch is actively in progress
        withTimeout(5_000L) { channelASyncStarted.await() }

        // Simulate background SyncSubscriptionMetadataUseCase updating avatars & sub counts in Room
        subsFlow.value = listOf(
            SubscriptionEntity(channelIdA, "Google Developers", thumbnailUrl = "https://img/avatarA.jpg", subscriberCount = 1_000_000L),
            SubscriptionEntity(channelIdB, "MKBHD", thumbnailUrl = null, subscriberCount = null)
        )
        subsFlow.value = listOf(
            SubscriptionEntity(channelIdA, "Google Developers", thumbnailUrl = "https://img/avatarA.jpg", subscriberCount = 1_000_000L),
            SubscriptionEntity(channelIdB, "MKBHD", thumbnailUrl = "https://img/avatarB.jpg", subscriberCount = 19_000_000L)
        )

        // Let the single in-flight fetch finish
        releaseChannelASync.complete(Unit)

        val finalState = withTimeout(5_000L) {
            viewModel.uiState.first { state ->
                !state.isThoroughSearching && state.activeFeed.videos.size == 3
            }
        }

        // Each channel must have been fetched EXACTLY ONCE (no cancel/restart thrashing)
        assertEquals(1, fetchCountA.get())
        assertEquals(1, fetchCountB.get())

        // Videos must appear strictly sorted newest-first
        assertEquals(
            listOf("vid_a_newest", "vid_b_mid", "vid_a_old"),
            finalState.activeFeed.videos.map { it.id }
        )

        // Late-arriving subscription avatars must hydrate onto feed cards without re-fetching
        assertEquals(
            "https://img/avatarA.jpg",
            finalState.activeFeed.videos.first { it.id == "vid_a_newest" }.uploaderThumbnailUrl
        )
        assertEquals(
            "https://img/avatarB.jpg",
            finalState.activeFeed.videos.first { it.id == "vid_b_mid" }.uploaderThumbnailUrl
        )
    }
}
