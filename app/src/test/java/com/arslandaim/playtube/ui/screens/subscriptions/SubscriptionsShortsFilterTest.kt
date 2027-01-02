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
import com.arslandaim.playtube.domain.model.ChannelDetails
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.ChannelSubscriptionEnrichment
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
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.Page

class SubscriptionsShortsFilterTest {

    private lateinit var testScope: CoroutineScope
    private val channelIdA = "UC_x5XG1OV2P6uZZ5FSM9Ttw"
    private val channelIdB = "UCBJycsmduvYEL83R_U4JriQ"

    private fun makeVideo(
        id: String,
        channelId: String = channelIdA,
        title: String = "Video $id",
        rawDate: Long = 1_000L,
        duration: Long = 600L,
        isShort: Boolean = false,
        isLive: Boolean = false
    ): VideoItem = VideoItem(
        id = id,
        title = title,
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        uploaderName = "Channel $channelId",
        uploaderUrl = Constants.YouTube.CHANNEL_URL_PREFIX + channelId,
        viewCount = 1_000L,
        uploadDate = "1 hour ago",
        rawUploadDate = rawDate,
        duration = duration,
        isShort = isShort,
        isLive = isLive
    )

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
    fun `cold start strips stale cached Shorts from subs_all and persists sanitized cache`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>(relaxed = true)

        val cachedItems = listOf(
            makeVideo("short_cached_1", isShort = true, duration = 45L, rawDate = 3_000L),
            makeVideo("short_cached_2", title = "Behind the scenes #shorts", isShort = false, duration = 30L, rawDate = 2_500L),
            makeVideo("video_cached_1", isShort = false, duration = 720L, rawDate = 2_000L),
            makeVideo("live_cached_1", title = "Live Q&A #shorts", isShort = false, isLive = true, duration = 0L, rawDate = 1_500L)
        )

        every { libraryRepository.getSubscriptions() } returns MutableStateFlow(emptyList())
        every { libraryRepository.getCachedFeed("subs_all") } returns flowOf(
            FeedCacheEntity(feedKey = "subs_all", videos = cachedItems, timestamp = 1_000L)
        )

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)

        val state = withTimeout(5_000L) {
            viewModel.uiState.first { it.activeFeed.videos.isNotEmpty() }
        }

        assertEquals(listOf("video_cached_1", "live_cached_1"), state.activeFeed.videos.map { it.id })
        coVerify {
            libraryRepository.updateCachedFeed(
                "subs_all",
                match { list -> list.map { it.id } == listOf("video_cached_1", "live_cached_1") }
            )
        }
    }

    @Test
    fun `RSS sync filters Shorts before take(10) and falls back to getChannelLongFormVideos when all RSS items are Shorts`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>()

        val subs = listOf(
            SubscriptionEntity(channelIdA, "Mixed Creator", thumbnailUrl = "https://img/a.jpg"),
            SubscriptionEntity(channelIdB, "Shorts Heavy Creator", thumbnailUrl = "https://img/b.jpg")
        )
        every { libraryRepository.getSubscriptions() } returns flowOf(subs)
        every { libraryRepository.getCachedFeed("subs_all") } returns flowOf(null)
        every { videoRepository.getCachedVideoDuration(any()) } returns 480L

        // Channel A: 11 Shorts first, followed by 2 regular videos at indices 11 and 12
        val channelARss = (1..11).map { idx ->
            makeVideo("a_short_$idx", channelIdA, isShort = true, duration = 0L, rawDate = 9_000L - idx)
        } + listOf(
            makeVideo("a_video_12", channelIdA, isShort = false, duration = 0L, rawDate = 5_000L),
            makeVideo("a_video_13", channelIdA, isShort = false, duration = 0L, rawDate = 4_000L)
        )
        coEvery { channelRssParser.fetchChannelFeed(channelIdA) } returns channelARss

        // Channel B: all 15 RSS items are Shorts -> must trigger getChannelLongFormVideos fallback
        val channelBRss = (1..15).map { idx ->
            makeVideo("b_short_$idx", channelIdB, title = "Clip $idx #shorts", isShort = true, duration = 0L, rawDate = 8_000L - idx)
        }
        coEvery { channelRssParser.fetchChannelFeed(channelIdB) } returns channelBRss
        coEvery { videoRepository.getChannelLongFormVideos(channelIdB, 10) } returns listOf(
            makeVideo("b_longform_1", channelIdB, duration = 950L, rawDate = 6_000L)
        )

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)

        val finalState = withTimeout(5_000L) {
            viewModel.uiState.first { !it.isThoroughSearching && it.activeFeed.videos.size == 3 }
        }

        assertEquals(
            listOf("b_longform_1", "a_video_12", "a_video_13"),
            finalState.activeFeed.videos.map { it.id }
        )
        assertFalse(finalState.activeFeed.videos.any { it.isShort })
        coVerify(exactly = 1) { videoRepository.getChannelLongFormVideos(channelIdB, 10) }
    }

    @Test
    fun `untagged Short discovered via UUSH enrichment is evicted from feed and cache`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>()

        val subs = listOf(SubscriptionEntity(channelIdA, "Creator A"))
        every { libraryRepository.getSubscriptions() } returns flowOf(subs)
        every { libraryRepository.getCachedFeed("subs_all") } returns flowOf(null)
        every { videoRepository.getCachedVideoDuration(any()) } returns null

        // Both RSS items initially look like regular untagged uploads with unknown duration (0L)
        coEvery { channelRssParser.fetchChannelFeed(channelIdA) } returns listOf(
            makeVideo("untagged_2min_short", channelIdA, title = "Clean Title", duration = 0L, isShort = false, rawDate = 5_000L),
            makeVideo("real_full_video", channelIdA, title = "Deep Dive Review", duration = 0L, isShort = false, rawDate = 4_000L)
        )

        val knownShorts = HashSet<String>()
        every { videoRepository.isKnownShort(any()) } answers { knownShorts.contains(firstArg()) }
        coEvery { videoRepository.getChannelSubscriptionEnrichment(channelIdA) } coAnswers {
            knownShorts.add("untagged_2min_short")
            ChannelSubscriptionEnrichment(
                durations = mapOf(
                    "untagged_2min_short" to 125L,
                    "real_full_video" to 840L
                ),
                shortVideoIds = setOf("untagged_2min_short")
            )
        }

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)

        val enrichedState = withTimeout(5_000L) {
            viewModel.uiState.first { state ->
                state.activeFeed.videos.size == 1 &&
                    state.activeFeed.videos.first().id == "real_full_video" &&
                    state.activeFeed.videos.first().duration == 840L
            }
        }

        assertEquals(listOf("real_full_video"), enrichedState.activeFeed.videos.map { it.id })
        coVerify {
            libraryRepository.updateCachedFeed(
                "subs_all",
                match { saved -> saved.map { it.id } == listOf("real_full_video") && saved.first().duration == 840L }
            )
        }
    }

    @Test
    fun `selected channel bubble filters Shorts and auto-skips Short-only continuation pages on loadMore`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>(relaxed = true)

        val subs = listOf(SubscriptionEntity(channelIdA, "Creator A"))
        every { libraryRepository.getSubscriptions() } returns flowOf(subs)
        every { libraryRepository.getCachedFeed(any()) } returns flowOf(null)
        coEvery { channelRssParser.fetchChannelFeed(channelIdA) } returns listOf(
            makeVideo("all_feed_vid", channelIdA, duration = 500L)
        )

        val page1Token = Page("https://www.youtube.com/channel/$channelIdA/videos?page=1")
        val page2Token = Page("https://www.youtube.com/channel/$channelIdA/videos?page=2")

        coEvery { videoRepository.getChannelDetails(channelIdA) } returns ChannelDetails(
            id = channelIdA,
            name = "Creator A",
            description = null,
            bannerUrl = null,
            avatarUrl = null,
            subscriberCount = 10_000L,
            videos = listOf(
                makeVideo("ch_short_1", channelIdA, isShort = true, duration = 35L, rawDate = 9_000L),
                makeVideo("ch_video_1", channelIdA, isShort = false, duration = 610L, rawDate = 8_000L)
            ),
            nextVideosPage = page1Token
        )

        // First continuation page contains ONLY Shorts; second page contains a regular video
        coEvery { videoRepository.fetchNextChannelVideosPage(channelIdA, page1Token) } returns PaginatedList(
            items = listOf(
                makeVideo("ch_short_page1_a", channelIdA, isShort = true, duration = 20L, rawDate = 7_500L),
                makeVideo("ch_short_page1_b", channelIdA, title = "Quick clip #shorts", duration = 45L, rawDate = 7_000L)
            ),
            nextPage = page2Token
        )
        coEvery { videoRepository.fetchNextChannelVideosPage(channelIdA, page2Token) } returns PaginatedList(
            items = listOf(
                makeVideo("ch_video_2", channelIdA, isShort = false, duration = 900L, rawDate = 6_000L)
            ),
            nextPage = null
        )

        val viewModel = createViewModel(libraryRepository, videoRepository, channelRssParser)
        viewModel.onChannelSelected(channelIdA)

        val initialChannelState = withTimeout(5_000L) {
            viewModel.uiState.first {
                it.selectedChannelId == channelIdA &&
                    !it.activeFeed.isLoading &&
                    it.activeFeed.videos.map { v -> v.id } == listOf("ch_video_1")
            }
        }
        assertEquals(listOf("ch_video_1"), initialChannelState.activeFeed.videos.map { it.id })

        viewModel.loadMore()

        val pagedChannelState = withTimeout(5_000L) {
            viewModel.uiState.first {
                it.selectedChannelId == channelIdA &&
                    !it.activeFeed.isLoadingMore &&
                    it.activeFeed.videos.size == 2
            }
        }
        assertEquals(listOf("ch_video_1", "ch_video_2"), pagedChannelState.activeFeed.videos.map { it.id })
    }
}
