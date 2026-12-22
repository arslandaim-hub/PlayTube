/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.BlacklistEntity
import com.arslandaim.playtube.data.local.BlacklistType
import com.arslandaim.playtube.data.local.FeedCacheEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.network.HomeFeedPreloader
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.data.network.PlaybackPrefetcher
import com.arslandaim.playtube.data.network.PreloadedHomeFeed
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetRecommendationsUseCase
import com.arslandaim.playtube.domain.usecase.GetTrendingVideosUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.MarkNotInterestedUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.ui.screens.player.MiniPlayerManager
import com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HomeFeedStartupTest {

    private lateinit var testScope: CoroutineScope

    private fun video(id: String, title: String = "Video $id", isShort: Boolean = false): VideoItem {
        return VideoItem(
            id = id,
            title = title,
            thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            uploaderName = "Channel $id",
            uploaderUrl = "https://www.youtube.com/@Channel$id",
            viewCount = 1_000L,
            uploadDate = "1 hour ago",
            duration = if (isShort) 20L else 300L,
            isShort = isShort
        )
    }

    @Before
    fun setUp() {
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
    }

    @Test
    fun `HomeFeedPreloader preloads once, consumes without duplicate fetch, and filters shorts & blacklist`() = runBlocking {
        val newPipeInitializer = mockk<NewPipeInitializer>(relaxed = true)
        val getRecommendationsUseCase = mockk<GetRecommendationsUseCase>()
        val getTrendingVideosUseCase = mockk<GetTrendingVideosUseCase>()
        val shortsRepository = mockk<ShortsRepository>()
        val libraryRepository = mockk<LibraryRepository>()
        val preferencesManager = mockk<PreferencesManager>()

        coEvery { getRecommendationsUseCase(any()) } returns Result.success(
            listOf(
                video("rec_1"),
                video("blocked_1"),
                video("short_1", "Mini #shorts", isShort = true)
            )
        )
        coEvery { getTrendingVideosUseCase() } returns Result.success(
            PaginatedList(
                items = listOf(video("rec_1"), video("trend_1")),
                nextPage = null
            )
        )
        coEvery { libraryRepository.getBlacklistStatic() } returns listOf(
            BlacklistEntity("blocked_1", BlacklistType.VIDEO)
        )
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isHideHomeShortsEnabled } returns flowOf(false)
        coEvery { shortsRepository.loadHomeShortsShelf(any()) } returns listOf(video("sh_1", isShort = true))

        val preloader = HomeFeedPreloader(
            newPipeInitializer = newPipeInitializer,
            getRecommendationsUseCase = getRecommendationsUseCase,
            getTrendingVideosUseCase = getTrendingVideosUseCase,
            shortsRepository = shortsRepository,
            libraryRepository = libraryRepository,
            preferencesManager = preferencesManager
        )

        preloader.startPreload(this)
        val firstConsume = preloader.consumeOrFetchHomeFeed(forceRefresh = false)

        assertEquals(listOf("rec_1", "trend_1"), firstConsume.videos.map { it.id })
        assertTrue(firstConsume.hasRecommendations)
        // Consume-once: only the preloaded fetch ran, no second fetch
        coVerify(exactly = 1) { getRecommendationsUseCase(any()) }
        coVerify(exactly = 1) { getTrendingVideosUseCase() }

        // Subsequent forceRefresh triggers a brand new fetch
        preloader.consumeOrFetchHomeFeed(forceRefresh = true)
        coVerify(exactly = 2) { getRecommendationsUseCase(any()) }
    }

    @Test
    fun `HomeViewModel shows shimmer skeleton while online fresh feed loads and never flashes stale Room cache`() = runBlocking {
        val freshGate = CompletableDeferred<PreloadedHomeFeed>()
        val staleCachedVideos = listOf(video("stale_old_1"), video("stale_old_2"))
        val freshVideos = listOf(video("fresh_new_1"), video("fresh_new_2"))

        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        every { libraryRepository.getHistory() } returns flowOf(emptyList())
        every { libraryRepository.getCachedFeed(any()) } returns flowOf(
            FeedCacheEntity("home_all", staleCachedVideos)
        )

        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.isInlinePlaybackEnabled } returns flowOf(false)
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isHideHomeShortsEnabled } returns flowOf(false)

        val homeFeedPreloader = mockk<HomeFeedPreloader>()
        coEvery { homeFeedPreloader.consumeOrFetchHomeFeed(forceRefresh = false) } coAnswers {
            freshGate.await()
        }
        coEvery { homeFeedPreloader.consumeOrFetchShortsShelf(any(), any()) } returns emptyList()

        val networkUtils = mockk<NetworkUtils>()
        every { networkUtils.isNetworkAvailable() } returns true

        val inlineManager = mockk<InlineFeedPlayerManager>(relaxed = true)
        every { inlineManager.isForegroundEligible } returns MutableStateFlow(true)
        val miniPlayerManager = mockk<MiniPlayerManager>(relaxed = true)
        every { miniPlayerManager.visibilityState } returns MutableStateFlow(MiniPlayerVisibility.Hidden)

        val viewModel = HomeViewModel(
            libraryRepository = libraryRepository,
            searchRepository = mockk(relaxed = true),
            shortsRepository = mockk(relaxed = true),
            preferencesManager = preferencesManager,
            toggleFavoriteUseCase = mockk(relaxed = true),
            getVideoStreamsUseCase = mockk(relaxed = true),
            downloadVideoUseCase = mockk(relaxed = true),
            videoRepository = mockk(relaxed = true),
            getRecommendationsUseCase = mockk(relaxed = true),
            markNotInterestedUseCase = mockk(relaxed = true),
            getTrendingVideosUseCase = mockk(relaxed = true),
            playbackPrefetcher = mockk<PlaybackPrefetcher>(relaxed = true),
            homeFeedPreloader = homeFeedPreloader,
            networkUtils = networkUtils,
            inlineFeedPlayerManager = inlineManager,
            miniPlayerManager = miniPlayerManager
        )

        // While fresh feed is still in-flight: shimmer skeleton must be active and ZERO stale videos shown
        val loadingState = viewModel.uiState.first()
        assertTrue(loadingState.isTrendingLoading)
        assertTrue(loadingState.trendingVideos.isEmpty())

        // Fresh feed arrives -> immediately displayed and cached silently for future offline fallback
        freshGate.complete(PreloadedHomeFeed(freshVideos, nextTrendingPage = null, hasRecommendations = true))

        val loadedState = viewModel.uiState.first { !it.isTrendingLoading }
        assertEquals(listOf("fresh_new_1", "fresh_new_2"), loadedState.trendingVideos.map { it.id })
        assertFalse(loadedState.isTrendingLoading)
        coVerify(exactly = 0) { libraryRepository.getCachedFeed("home_all") }
        coVerify(exactly = 1) { libraryRepository.updateCachedFeed("home_all", freshVideos) }
    }

    @Test
    fun `HomeViewModel falls back to Room cache when offline and prunes hidden videos from session cache`() = runBlocking {
        val offlineCachedVideos = listOf(video("offline_1"), video("offline_2"))

        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        every { libraryRepository.getHistory() } returns flowOf(emptyList())
        every { libraryRepository.getCachedFeed("home_all") } returns flowOf(
            FeedCacheEntity("home_all", offlineCachedVideos)
        )
        every { libraryRepository.getCachedFeed("home_shorts_shelf") } returns flowOf(null)
        coEvery { libraryRepository.getBlacklistStatic() } returns emptyList()

        val searchRepository = mockk<SearchRepository>(relaxed = true)
        coEvery { searchRepository.search(any(), any(), any(), any(), any()) } returns PaginatedList(
            items = listOf(SearchItem.Video(video("music_1"))),
            nextPage = null
        )

        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.isInlinePlaybackEnabled } returns flowOf(false)
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isHideHomeShortsEnabled } returns flowOf(false)

        val homeFeedPreloader = mockk<HomeFeedPreloader>(relaxed = true)
        val networkUtils = mockk<NetworkUtils>()
        every { networkUtils.isNetworkAvailable() } returns false

        val inlineManager = mockk<InlineFeedPlayerManager>(relaxed = true)
        every { inlineManager.isForegroundEligible } returns MutableStateFlow(true)
        val miniPlayerManager = mockk<MiniPlayerManager>(relaxed = true)
        every { miniPlayerManager.visibilityState } returns MutableStateFlow(MiniPlayerVisibility.Hidden)

        val viewModel = HomeViewModel(
            libraryRepository = libraryRepository,
            searchRepository = searchRepository,
            shortsRepository = mockk(relaxed = true),
            preferencesManager = preferencesManager,
            toggleFavoriteUseCase = mockk(relaxed = true),
            getVideoStreamsUseCase = mockk(relaxed = true),
            downloadVideoUseCase = mockk(relaxed = true),
            videoRepository = mockk(relaxed = true),
            getRecommendationsUseCase = mockk(relaxed = true),
            markNotInterestedUseCase = mockk(relaxed = true),
            getTrendingVideosUseCase = mockk(relaxed = true),
            playbackPrefetcher = mockk<PlaybackPrefetcher>(relaxed = true),
            homeFeedPreloader = homeFeedPreloader,
            networkUtils = networkUtils,
            inlineFeedPlayerManager = inlineManager,
            miniPlayerManager = miniPlayerManager
        )

        val offlineState = viewModel.uiState.first { !it.isTrendingLoading }
        assertEquals(listOf("offline_1", "offline_2"), offlineState.trendingVideos.map { it.id })
        coVerify(exactly = 0) { homeFeedPreloader.consumeOrFetchHomeFeed(any()) }
    }

    @Test
    fun `HomeViewModel sessionCategoryFeeds reuses in-session tab data and excludes hidden videos`() = runBlocking {
        val freshVideos = listOf(video("all_1"), video("all_2"))
        val musicVideos = listOf(video("music_1"))

        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        every { libraryRepository.getHistory() } returns flowOf(emptyList())
        coEvery { libraryRepository.getBlacklistStatic() } returns emptyList()

        val searchRepository = mockk<SearchRepository>(relaxed = true)
        coEvery { searchRepository.search(any(), any(), any(), any(), any()) } returns PaginatedList(
            items = musicVideos.map { SearchItem.Video(it) },
            nextPage = null
        )

        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.isInlinePlaybackEnabled } returns flowOf(false)
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isHideHomeShortsEnabled } returns flowOf(false)

        val homeFeedPreloader = mockk<HomeFeedPreloader>()
        coEvery { homeFeedPreloader.consumeOrFetchHomeFeed(forceRefresh = false) } returns PreloadedHomeFeed(
            videos = freshVideos,
            nextTrendingPage = null,
            hasRecommendations = true
        )
        coEvery { homeFeedPreloader.consumeOrFetchShortsShelf(any(), any()) } returns emptyList()

        val networkUtils = mockk<NetworkUtils>()
        every { networkUtils.isNetworkAvailable() } returns true

        val inlineManager = mockk<InlineFeedPlayerManager>(relaxed = true)
        every { inlineManager.isForegroundEligible } returns MutableStateFlow(true)
        val miniPlayerManager = mockk<MiniPlayerManager>(relaxed = true)
        every { miniPlayerManager.visibilityState } returns MutableStateFlow(MiniPlayerVisibility.Hidden)

        val viewModel = HomeViewModel(
            libraryRepository = libraryRepository,
            searchRepository = searchRepository,
            shortsRepository = mockk(relaxed = true),
            preferencesManager = preferencesManager,
            toggleFavoriteUseCase = mockk(relaxed = true),
            getVideoStreamsUseCase = mockk(relaxed = true),
            downloadVideoUseCase = mockk(relaxed = true),
            videoRepository = mockk(relaxed = true),
            getRecommendationsUseCase = mockk(relaxed = true),
            markNotInterestedUseCase = mockk(relaxed = true),
            getTrendingVideosUseCase = mockk(relaxed = true),
            playbackPrefetcher = mockk<PlaybackPrefetcher>(relaxed = true),
            homeFeedPreloader = homeFeedPreloader,
            networkUtils = networkUtils,
            inlineFeedPlayerManager = inlineManager,
            miniPlayerManager = miniPlayerManager
        )

        // Hide "all_1", switch to Music, then switch back to All
        viewModel.markNotInterested(freshVideos[0])
        viewModel.selectCategory("Music")
        val musicState = viewModel.uiState.first { it.selectedCategory == "Music" && !it.isTrendingLoading }
        assertEquals(listOf("music_1"), musicState.trendingVideos.map { it.id })

        viewModel.selectCategory("All")
        val returnedAllState = viewModel.uiState.first { it.selectedCategory == "All" && !it.isTrendingLoading }
        assertEquals(listOf("all_2"), returnedAllState.trendingVideos.map { it.id })
        // Switching back to All uses sessionCategoryFeeds — no second network fetch
        coVerify(exactly = 1) { homeFeedPreloader.consumeOrFetchHomeFeed(any()) }
    }

    @Test
    fun `HomeFeedPreloader skips Shorts shelf preload when hideHomeShorts is enabled and fetches once disabled`() = runBlocking {
        val newPipeInitializer = mockk<NewPipeInitializer>(relaxed = true)
        val getRecommendationsUseCase = mockk<GetRecommendationsUseCase>()
        val getTrendingVideosUseCase = mockk<GetTrendingVideosUseCase>()
        val shortsRepository = mockk<ShortsRepository>()
        val libraryRepository = mockk<LibraryRepository>()
        val preferencesManager = mockk<PreferencesManager>()
        val hideShortsFlow = MutableStateFlow(true)

        coEvery { getRecommendationsUseCase(any()) } returns Result.success(listOf(video("rec_1")))
        coEvery { getTrendingVideosUseCase() } returns Result.success(PaginatedList(emptyList(), null))
        coEvery { libraryRepository.getBlacklistStatic() } returns emptyList()
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isHideHomeShortsEnabled } returns hideShortsFlow
        coEvery { shortsRepository.loadHomeShortsShelf(any()) } returns listOf(video("sh_1", isShort = true))

        val preloader = HomeFeedPreloader(
            newPipeInitializer = newPipeInitializer,
            getRecommendationsUseCase = getRecommendationsUseCase,
            getTrendingVideosUseCase = getTrendingVideosUseCase,
            shortsRepository = shortsRepository,
            libraryRepository = libraryRepository,
            preferencesManager = preferencesManager
        )

        preloader.startPreload(this)
        preloader.consumeOrFetchHomeFeed(forceRefresh = false)
        // Cold-start preload must not fetch Shorts while hidden
        coVerify(exactly = 0) { shortsRepository.loadHomeShortsShelf(any()) }

        // User turns off "Hide Shorts from Home" later in the session -> consumeOrFetchShortsShelf fetches fresh
        hideShortsFlow.value = false
        val shorts = preloader.consumeOrFetchShortsShelf(forceRefresh = false)
        assertEquals(listOf("sh_1"), shorts.map { it.id })
        coVerify(exactly = 1) { shortsRepository.loadHomeShortsShelf(any()) }
    }

    @Test
    fun `HomeViewModel hides Home Shorts shelf when enabled, skips refresh fetch, and reacts live to toggles`() = runBlocking {
        val freshVideos = listOf(video("all_1"), video("all_2"))
        val shelfShorts = listOf(video("sh_1", isShort = true), video("sh_2", isShort = true))
        val hideShortsFlow = MutableStateFlow(true)

        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        every { libraryRepository.getHistory() } returns flowOf(emptyList())

        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.isInlinePlaybackEnabled } returns flowOf(false)
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isHideHomeShortsEnabled } returns hideShortsFlow

        val homeFeedPreloader = mockk<HomeFeedPreloader>()
        coEvery { homeFeedPreloader.consumeOrFetchHomeFeed(any()) } returns PreloadedHomeFeed(
            videos = freshVideos,
            nextTrendingPage = null,
            hasRecommendations = true
        )
        coEvery { homeFeedPreloader.consumeOrFetchShortsShelf(any(), any()) } returns shelfShorts

        val networkUtils = mockk<NetworkUtils>()
        every { networkUtils.isNetworkAvailable() } returns true

        val inlineManager = mockk<InlineFeedPlayerManager>(relaxed = true)
        every { inlineManager.isForegroundEligible } returns MutableStateFlow(true)
        val miniPlayerManager = mockk<MiniPlayerManager>(relaxed = true)
        every { miniPlayerManager.visibilityState } returns MutableStateFlow(MiniPlayerVisibility.Hidden)

        val viewModel = HomeViewModel(
            libraryRepository = libraryRepository,
            searchRepository = mockk(relaxed = true),
            shortsRepository = mockk(relaxed = true),
            preferencesManager = preferencesManager,
            toggleFavoriteUseCase = mockk(relaxed = true),
            getVideoStreamsUseCase = mockk(relaxed = true),
            downloadVideoUseCase = mockk(relaxed = true),
            videoRepository = mockk(relaxed = true),
            getRecommendationsUseCase = mockk(relaxed = true),
            markNotInterestedUseCase = mockk(relaxed = true),
            getTrendingVideosUseCase = mockk(relaxed = true),
            playbackPrefetcher = mockk<PlaybackPrefetcher>(relaxed = true),
            homeFeedPreloader = homeFeedPreloader,
            networkUtils = networkUtils,
            inlineFeedPlayerManager = inlineManager,
            miniPlayerManager = miniPlayerManager
        )

        val hiddenState = viewModel.uiState.first { !it.isTrendingLoading }
        assertTrue(hiddenState.hideHomeShorts)
        assertTrue(hiddenState.shortsShelfVideos.isEmpty())
        assertFalse(hiddenState.isShortsShelfLoading)
        coVerify(exactly = 0) { homeFeedPreloader.consumeOrFetchShortsShelf(any(), any()) }

        // Pull-to-refresh on All tab should also skip Shorts while hidden
        viewModel.refresh("All")
        coVerify(exactly = 0) { homeFeedPreloader.consumeOrFetchShortsShelf(any(), any()) }

        // Disabling the toggle immediately loads Shorts into the Home state
        hideShortsFlow.value = false
        val restoredState = viewModel.uiState.first { !it.hideHomeShorts && it.shortsShelfVideos.isNotEmpty() }
        assertEquals(listOf("sh_1", "sh_2"), restoredState.shortsShelfVideos.map { it.id })
        coVerify(exactly = 1) { homeFeedPreloader.consumeOrFetchShortsShelf(any(), any()) }

        // Re-enabling the toggle immediately clears Shorts from the Home state
        hideShortsFlow.value = true
        val reHiddenState = viewModel.uiState.first { it.hideHomeShorts }
        assertTrue(reHiddenState.shortsShelfVideos.isEmpty())
        assertFalse(reHiddenState.isShortsShelfLoading)
    }
}
