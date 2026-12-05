/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ShortsViewModelHandoffTest {

    private lateinit var testScope: CoroutineScope
    private lateinit var shortsRepository: ShortsRepository
    private lateinit var videoRepository: VideoRepository
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var playerPool: ShortsPlayerPool
    private lateinit var viewModel: ShortsViewModel

    private fun shortItem(index: Int): VideoItem {
        val id = "shrt${index.toString().padStart(7, '0')}"
        return VideoItem(
            id = id,
            title = "Short Title #$index #shorts",
            thumbnailUrl = "https://i.ytimg.com/vi/$id/oardefault.jpg",
            uploaderName = "Creator$index",
            uploaderUrl = "https://www.youtube.com/@Creator$index",
            viewCount = 10_000L + index,
            uploadDate = "1 day ago",
            duration = 25L,
            isShort = true
        )
    }

    @Before
    fun setup() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic("androidx.lifecycle.ViewModelKt")
        every { any<ViewModel>().viewModelScope } returns testScope

        shortsRepository = mockk(relaxed = true)
        videoRepository = mockk(relaxed = true)
        libraryRepository = mockk(relaxed = true)
        playerPool = mockk(relaxed = true)

        every { libraryRepository.getFavorites() } returns flowOf(emptyList())
        every { libraryRepository.getSubscriptions() } returns flowOf(emptyList())
        every { playerPool.playbackErrors } returns MutableSharedFlow()
        every { playerPool.isPlaying } returns MutableStateFlow(false)
        every { playerPool.durationMs } returns MutableStateFlow(0L)
        every { shortsRepository.isSessionStale() } returns false
        every { shortsRepository.consumeStagedShort() } returns null
        coEvery { videoRepository.getStreamBundle(any(), any()) } throws RuntimeException("offline-stub")

        viewModel = ShortsViewModel(
            context = mockk<Context>(relaxed = true),
            shortsRepository = shortsRepository,
            videoRepository = videoRepository,
            libraryRepository = libraryRepository,
            toggleFavoriteUseCase = mockk<ToggleFavoriteUseCase>(relaxed = true),
            toggleSubscriptionUseCase = mockk<ToggleSubscriptionUseCase>(relaxed = true),
            getVideoStreamsUseCase = mockk<GetVideoStreamsUseCase>(relaxed = true),
            downloadVideoUseCase = mockk<DownloadVideoUseCase>(relaxed = true),
            imageLoader = mockk<ImageLoader>(relaxed = true),
            playerPool = playerPool
        )
    }

    @After
    fun tearDown() {
        testScope.cancel()
        unmockkStatic("androidx.lifecycle.ViewModelKt")
        unmockkObject(PTLog)
    }

    @Test
    fun `opening staged Home short on cold feed places tapped short at index 0 and appends fresh feed without duplicates`() = runBlocking {
        val tapped = shortItem(1)
        val freshFeed = listOf(tapped, shortItem(2), shortItem(3), shortItem(4))

        every { shortsRepository.consumeStagedShort() } returnsMany listOf(tapped, null)
        coEvery { shortsRepository.loadInitialShorts(null) } returns freshFeed

        val scrollEvents = mutableListOf<Int>()
        val collectJob = launch(Dispatchers.Unconfined) {
            viewModel.scrollToPageEvent.collect { scrollEvents.add(it) }
        }

        viewModel.initialize(null)
        delay(50)

        val result = viewModel.shorts.value
        assertEquals("Tapped Short must be at index 0 with full metadata", tapped.id, result.first().id)
        assertEquals(tapped.title, result.first().title)
        assertEquals("Duplicate tapped Short must not be appended twice", 4, result.size)
        assertEquals(result.size, result.map { it.id }.toSet().size)
        assertEquals(0, viewModel.activeIndex.value)
        assertFalse(viewModel.isInitialLoading.value)
        assertTrue("Scroll event should target page 0", scrollEvents.contains(0))
        verify { shortsRepository.markVideoSeen(tapped.id) }

        collectJob.cancel()
    }

    @Test
    fun `opening staged Home short already present in loaded feed jumps pager directly to existing index`() = runBlocking {
        val initialFeed = listOf(shortItem(10), shortItem(11), shortItem(12), shortItem(13))
        coEvery { shortsRepository.loadInitialShorts(null) } returns initialFeed

        viewModel.initialize(null)
        delay(50)
        assertEquals(0, viewModel.activeIndex.value)

        val scrollEvents = mutableListOf<Int>()
        val collectJob = launch(Dispatchers.Unconfined) {
            viewModel.scrollToPageEvent.collect { scrollEvents.add(it) }
        }

        // User goes to Home and taps shortItem(12) which is at index 2
        val target = initialFeed[2]
        every { shortsRepository.consumeStagedShort() } returnsMany listOf(target, null)

        viewModel.onScreenResumed()
        delay(50)

        assertEquals("Active index must jump to existing item's index", 2, viewModel.activeIndex.value)
        assertTrue("Pager scroll event must jump to index 2", scrollEvents.contains(2))
        assertEquals("Existing feed size should remain unchanged", 4, viewModel.shorts.value.size)

        collectJob.cancel()
    }

    @Test
    fun `opening staged Home short when session is stale resets feed while keeping tapped short at index 0`() = runBlocking {
        val oldFeed = listOf(shortItem(20), shortItem(21))
        val newFeed = listOf(shortItem(30), shortItem(31), shortItem(32))
        coEvery { shortsRepository.loadInitialShorts(null) } returnsMany listOf(oldFeed, newFeed)

        viewModel.initialize(null)
        delay(50)
        assertEquals(oldFeed.map { it.id }, viewModel.shorts.value.map { it.id })

        // App was closed & reopened -> sessionStale = true, user taps shortItem(99) on Home
        val tapped = shortItem(99)
        every { shortsRepository.isSessionStale() } returns true
        every { shortsRepository.consumeStagedShort() } returnsMany listOf(tapped, null)

        viewModel.onScreenResumed()
        delay(50)

        val ids = viewModel.shorts.value.map { it.id }
        assertEquals(tapped.id, ids.first())
        assertFalse("Old stale feed items should be replaced", ids.contains(oldFeed[0].id))
        assertTrue("Fresh post-reopen items should follow tapped Short", ids.containsAll(newFeed.map { it.id }))
    }

    @Test
    fun `onScreenResumed followed immediately by initialize on cold stale session does not trigger duplicate refresh that wipes staged short`() = runBlocking {
        val tapped = shortItem(55)
        val stagedFollowUpFeed = listOf(shortItem(56), shortItem(57), shortItem(58))
        val unwantedRefreshFeed = listOf(shortItem(90), shortItem(91))

        every { shortsRepository.isSessionStale() } returns true
        every { shortsRepository.consumeStagedShort() } returnsMany listOf(tapped, null, null)
        coEvery { shortsRepository.loadInitialShorts(null) } returnsMany listOf(stagedFollowUpFeed, unwantedRefreshFeed)

        // Exact Compose lifecycle sequence on cold navigation from Home Shorts shelf:
        // 1. DisposableEffect synchronously dispatches ON_RESUME -> onScreenResumed()
        // 2. LaunchedEffect immediately dispatches initialize(null)
        viewModel.onScreenResumed()
        viewModel.initialize(null)
        delay(50)

        val ids = viewModel.shorts.value.map { it.id }
        assertEquals("Tapped Home Short must remain at index 0 and never be wiped by initialize()", tapped.id, ids.first())
        assertTrue("Staged follow-up feed should remain intact", ids.containsAll(stagedFollowUpFeed.map { it.id }))
        assertFalse("Unwanted second refreshFeed() must not have executed", ids.any { it in unwantedRefreshFeed.map { u -> u.id } })
    }

    @Test
    fun `tab switch pause and resume preserves loaded shorts feed without refreshing when session is not stale`() = runBlocking {
        val initialFeed = listOf(shortItem(71), shortItem(72), shortItem(73))
        coEvery { shortsRepository.loadInitialShorts(null) } returns initialFeed

        viewModel.initialize(null)
        delay(50)
        viewModel.onPageSettled(1)
        assertEquals(1, viewModel.activeIndex.value)

        // Simulate switching away to Home tab and coming back to Shorts tab
        viewModel.onScreenPaused()
        viewModel.onScreenResumed()
        viewModel.initialize(null)
        delay(50)

        assertEquals("Feed must stay intact across tab switches", initialFeed.map { it.id }, viewModel.shorts.value.map { it.id })
        assertEquals("Active page index must be preserved across tab switches", 1, viewModel.activeIndex.value)
    }
}
