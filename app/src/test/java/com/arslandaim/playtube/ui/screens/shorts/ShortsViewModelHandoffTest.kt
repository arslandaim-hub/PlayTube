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
import com.arslandaim.playtube.domain.model.CommentItem
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.VideoItem
import org.schabi.newpipe.extractor.Page
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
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
    private lateinit var clientGateTracker: com.arslandaim.playtube.data.network.ClientGateTracker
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
        clientGateTracker = com.arslandaim.playtube.data.network.ClientGateTracker()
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
            connectivityObserver = mockk<com.arslandaim.playtube.utils.ConnectivityObserver>(relaxed = true).apply {
                every { observe() } returns MutableStateFlow(com.arslandaim.playtube.utils.ConnectivityObserver.Status.Available)
                every { isConnectedNow() } returns true
            },
            clientGateTracker = clientGateTracker,
            externalScope = testScope,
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

        viewModel.initialize(null)
        delay(50)

        val result = viewModel.shorts.value
        assertEquals("Tapped Short must be at index 0 with full metadata", tapped.id, result.first().id)
        assertEquals(tapped.title, result.first().title)
        assertEquals("Duplicate tapped Short must not be appended twice", 4, result.size)
        assertEquals(result.size, result.map { it.id }.toSet().size)
        assertEquals(0, viewModel.activeIndex.value)
        assertFalse(viewModel.isInitialLoading.value)
        val request = viewModel.pendingScrollRequest.value
        assertEquals("Scroll request should target the tapped Short", tapped.id, request?.videoId)
        assertEquals("Scroll request should target page 0", 0, request?.page)
        verify { shortsRepository.markVideoSeen(tapped.id) }
    }

    @Test
    fun `opening staged Home short previously in loaded feed anchors it at index 0 with fresh unseen continuation`() = runBlocking {
        val initialFeed = listOf(shortItem(10), shortItem(11), shortItem(12), shortItem(13))
        val freshMore = listOf(shortItem(14), shortItem(15), shortItem(16))
        coEvery { shortsRepository.loadInitialShorts(null) } returns initialFeed
        coEvery { shortsRepository.loadMoreShorts() } returns freshMore

        viewModel.initialize(null)
        delay(50)
        assertEquals(0, viewModel.activeIndex.value)

        // User goes to Home and taps shortItem(12) which had appeared earlier in the session
        val target = initialFeed[2]
        every { shortsRepository.consumeStagedShort() } returnsMany listOf(target, null)

        viewModel.onScreenResumed()
        delay(50)

        val ids = viewModel.shorts.value.map { it.id }
        assertEquals("Active index must anchor at 0 for the tapped Short", 0, viewModel.activeIndex.value)
        assertEquals("Tapped Short must be at index 0", target.id, ids.first())
        assertEquals("Fresh unseen Shorts must immediately follow the tapped Short", freshMore.map { it.id }, ids.drop(1))
        assertFalse("Previously watched Short #1 must not replay", ids.contains(initialFeed[0].id))
        assertFalse("Previously watched Short #2 must not replay", ids.contains(initialFeed[1].id))
        assertFalse("Old Short #4 must not replay", ids.contains(initialFeed[3].id))
        val request = viewModel.pendingScrollRequest.value
        assertEquals("Pager scroll request must target the tapped Short", target.id, request?.videoId)
        assertEquals("Pager scroll request must target page 0", 0, request?.page)
        coVerify(exactly = 0) { shortsRepository.resetSession() }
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

    @Test
    fun `openPendingStagedShort before navigation replaces old feed with tapped short and fresh unseen shorts`() = runBlocking {
        val initialFeed = listOf(shortItem(80), shortItem(81), shortItem(82))
        val freshMore = listOf(shortItem(100), shortItem(101), shortItem(102))
        coEvery { shortsRepository.loadInitialShorts(null) } returns initialFeed
        coEvery { shortsRepository.loadMoreShorts() } returns freshMore

        viewModel.initialize(null)
        delay(50)
        // User was watching shortItem(81) before leaving the Shorts tab
        viewModel.onPageSettled(1)
        viewModel.onScreenPaused()

        val tapped = shortItem(99)
        every { shortsRepository.consumeStagedShort() } returnsMany listOf(tapped, null)

        // NavGraph opens the staged Short synchronously before the Shorts destination composes
        assertTrue(viewModel.openPendingStagedShort())
        delay(50)

        val ids = viewModel.shorts.value.map { it.id }
        assertEquals("Tapped Short must be at index 0", tapped.id, ids.first())
        assertEquals("Fresh unseen Shorts must follow immediately after tapped Short", freshMore.map { it.id }, ids.drop(1))
        assertTrue("Previously served Shorts must not replay after Home Short handoff", initialFeed.none { it.id in ids })
        assertEquals("Active index must point at the tapped Short, not the previously watched one", 0, viewModel.activeIndex.value)
        assertEquals(tapped.id, viewModel.pendingScrollRequest.value?.videoId)
        verify { playerPool.activate(tapped.id, any()) }

        // Shorts screen composes afterwards: lifecycle + initialize must not re-open or override the handoff
        viewModel.onScreenResumed()
        viewModel.initialize(null)
        delay(50)
        assertEquals(tapped.id, viewModel.shorts.value[viewModel.activeIndex.value].id)
        assertEquals(listOf(tapped.id) + freshMore.map { it.id }, viewModel.shorts.value.map { it.id })
    }

    @Test
    fun `tapping Home short after scrolling 20 shorts loads brand new unseen shorts without replaying old feed`() = runBlocking {
        val watchedFeed = (1..20).map { shortItem(it) }
        val freshBatch = (201..208).map { shortItem(it) }
        coEvery { shortsRepository.loadInitialShorts(null) } returns watchedFeed
        coEvery { shortsRepository.loadMoreShorts() } returns freshBatch

        viewModel.initialize(null)
        delay(50)
        // User scrolls down through ~20 Shorts, then navigates back to Home
        viewModel.onPageSettled(19)
        viewModel.onScreenPaused()

        // User taps a Short on the Home screen
        val homeTapped = shortItem(500)
        every { shortsRepository.consumeStagedShort() } returnsMany listOf(homeTapped, null)

        assertTrue(viewModel.openPendingStagedShort())
        viewModel.onScreenResumed()
        viewModel.initialize(null)
        delay(50)

        val resultIds = viewModel.shorts.value.map { it.id }
        assertEquals(0, viewModel.activeIndex.value)
        assertEquals(homeTapped.id, resultIds.first())
        assertEquals(
            "Swiping next after a Home Short must show fresh unseen Shorts, not the 20 previously watched ones",
            freshBatch.map { it.id },
            resultIds.drop(1)
        )
        assertTrue("None of the 20 previously watched Shorts should remain in the pager", watchedFeed.none { it.id in resultIds })
        verify { shortsRepository.markVideoSeen(homeTapped.id) }
        verify { shortsRepository.markVideoSeen(watchedFeed.first().id) }
        verify { shortsRepository.markVideoSeen(watchedFeed.last().id) }
        coVerify(exactly = 0) { shortsRepository.resetSession() }
    }

    @Test
    fun `opening specific short by videoId on warm feed anchors at index 0 with fresh unseen continuation`() = runBlocking {
        val oldFeed = (301..305).map { shortItem(it) }
        val freshBatch = (401..404).map { shortItem(it) }
        coEvery { shortsRepository.loadInitialShorts(null) } returns oldFeed
        coEvery { shortsRepository.loadMoreShorts() } returns freshBatch

        viewModel.initialize(null)
        delay(50)
        viewModel.onPageSettled(4)
        viewModel.onScreenPaused()

        // Navigate via specific 11-char Short ID (e.g., Search or deep link)
        val deepLinkId = "deepLnk0001"
        viewModel.initialize(deepLinkId)
        delay(50)

        val resultIds = viewModel.shorts.value.map { it.id }
        assertEquals(0, viewModel.activeIndex.value)
        assertEquals(deepLinkId, resultIds.first())
        assertEquals(freshBatch.map { it.id }, resultIds.drop(1))
        assertTrue("Old warm feed must not replay behind deep-linked Short", oldFeed.none { it.id in resultIds })
        coVerify(exactly = 0) { shortsRepository.resetSession() }
    }

    @Test
    fun `onScrollRequestHandled clears only the matching request token`() = runBlocking {
        val initialFeed = listOf(shortItem(60), shortItem(61), shortItem(62))
        coEvery { shortsRepository.loadInitialShorts(null) } returns initialFeed
        viewModel.initialize(null)
        delay(50)

        every { shortsRepository.consumeStagedShort() } returnsMany listOf(initialFeed[2], null)
        viewModel.onScreenResumed()
        val first = viewModel.pendingScrollRequest.value!!

        every { shortsRepository.consumeStagedShort() } returnsMany listOf(initialFeed[1], null)
        viewModel.onScreenResumed()
        val second = viewModel.pendingScrollRequest.value!!

        // Stale acknowledgement must not clear the newer request
        viewModel.onScrollRequestHandled(first.token)
        assertEquals(second, viewModel.pendingScrollRequest.value)

        viewModel.onScrollRequestHandled(second.token)
        assertEquals(null, viewModel.pendingScrollRequest.value)
    }

    @Test
    fun `openPendingStagedShort returns false and leaves feed untouched when nothing is staged`() = runBlocking {
        val initialFeed = listOf(shortItem(40), shortItem(41))
        coEvery { shortsRepository.loadInitialShorts(null) } returns initialFeed
        viewModel.initialize(null)
        delay(50)
        viewModel.onPageSettled(1)

        assertFalse(viewModel.openPendingStagedShort())
        assertEquals(initialFeed.map { it.id }, viewModel.shorts.value.map { it.id })
        assertEquals(1, viewModel.activeIndex.value)
        assertEquals(null, viewModel.pendingScrollRequest.value)
    }

    @Test
    fun `openChannelShort anchors tapped Short at index 0 followed by remaining channel Shorts then unseen global Shorts`() = runBlocking {
        val channelShorts = listOf(shortItem(501), shortItem(502), shortItem(503), shortItem(504))
        val globalContinuation = listOf(shortItem(601), shortItem(602))
        coEvery { shortsRepository.loadInitialShorts(null) } returns globalContinuation

        viewModel.openChannelShort(selectedShort = channelShorts[1], channelShorts = channelShorts)
        delay(50)

        assertEquals(0, viewModel.activeIndex.value)
        assertEquals(
            listOf(
                channelShorts[1].id,
                channelShorts[2].id,
                channelShorts[3].id,
                channelShorts[0].id,
                globalContinuation[0].id,
                globalContinuation[1].id
            ),
            viewModel.shorts.value.map { it.id }
        )
        assertEquals(channelShorts[1].id, viewModel.pendingScrollRequest.value?.videoId)
        assertEquals(0, viewModel.pendingScrollRequest.value?.page)
    }

    @Test
    fun `threaded replies expand, cache across collapse, paginate per comment, and reset on video switch`() = runBlocking {
        val parentA = CommentItem(
            authorName = "@AuthorA",
            authorThumbnailUrl = null,
            authorUrl = null,
            commentText = "Top A",
            publishedTime = "1h ago",
            replyCount = 3,
            commentId = "c_a"
        )
        val parentB = CommentItem(
            authorName = "@AuthorB",
            authorThumbnailUrl = null,
            authorUrl = null,
            commentText = "Top B",
            publishedTime = "2h ago",
            replyCount = 1,
            commentId = "c_b"
        )
        val replyA1 = CommentItem("@User1", null, null, "First reply", "50m ago", commentId = "r_a1")
        val replyA2 = CommentItem("@User2", null, null, "@User1 Nested reply", "30m ago", commentId = "r_a2")
        val replyB1 = CommentItem("@User3", null, null, "Reply to B", "10m ago", commentId = "r_b1")
        val page2 = Page("https://www.youtube.com/watch?v=shortVid001", "next_token_a")

        coEvery { videoRepository.getComments("shortVid001") } returns PaginatedList(listOf(parentA, parentB), null)
        coEvery { videoRepository.getCommentReplies("shortVid001", parentA) } returns PaginatedList(listOf(replyA1), page2)
        coEvery { videoRepository.fetchNextCommentRepliesPage("shortVid001", parentA.commentId, page2) } returns PaginatedList(listOf(replyA2), null)
        coEvery { videoRepository.getCommentReplies("shortVid001", parentB) } returns PaginatedList(listOf(replyB1), null)

        viewModel.openComments("shortVid001")
        delay(50)

        // Expand parentA and parentB independently
        viewModel.toggleCommentReplies(parentA)
        viewModel.toggleCommentReplies(parentB)
        delay(50)

        val stateAfterExpand = viewModel.commentsState.value
        assertTrue(stateAfterExpand.replyThreads[parentA.commentId]?.isExpanded == true)
        assertEquals(listOf("r_a1"), stateAfterExpand.replyThreads[parentA.commentId]?.replies?.map { it.commentId })
        assertTrue(stateAfterExpand.replyThreads[parentB.commentId]?.isExpanded == true)
        assertEquals(listOf("r_b1"), stateAfterExpand.replyThreads[parentB.commentId]?.replies?.map { it.commentId })

        // Paginate parentA without affecting parentB
        viewModel.loadMoreCommentReplies(parentA)
        delay(50)
        assertEquals(
            listOf("r_a1", "r_a2"),
            viewModel.commentsState.value.replyThreads[parentA.commentId]?.replies?.map { it.commentId }
        )

        // Collapse and re-expand parentA uses cache (no duplicate repository call)
        viewModel.toggleCommentReplies(parentA)
        assertFalse(viewModel.commentsState.value.replyThreads[parentA.commentId]?.isExpanded == true)
        viewModel.toggleCommentReplies(parentA)
        assertTrue(viewModel.commentsState.value.replyThreads[parentA.commentId]?.isExpanded == true)
        coVerify(exactly = 1) { videoRepository.getCommentReplies("shortVid001", parentA) }

        // Switching to another Short resets replyThreads
        coEvery { videoRepository.getComments("shortVid002") } returns PaginatedList(emptyList(), null)
        viewModel.openComments("shortVid002")
        delay(50)
        assertTrue(viewModel.commentsState.value.replyThreads.isEmpty())
    }
}
