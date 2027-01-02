/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.channel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.model.ChannelDetails
import com.arslandaim.playtube.domain.model.ChannelPostItem
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.PlaylistItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetChannelDetailsUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.Page

class ChannelViewModelTest {

    private lateinit var testScope: CoroutineScope
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var videoRepository: VideoRepository
    private lateinit var getChannelDetailsUseCase: GetChannelDetailsUseCase
    private lateinit var viewModel: ChannelViewModel

    private val channelId = "UC_x5XG1OV2P6uZZ5FSM9Ttw"
    private val canonicalUrl = Constants.YouTube.CHANNEL_URL_PREFIX + channelId

    private fun makeVideo(id: String, isShort: Boolean = false) = VideoItem(
        id = id,
        title = "Title $id",
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        uploaderName = "Google Developers",
        uploaderUrl = canonicalUrl,
        viewCount = 5_000L,
        uploadDate = "1 day ago",
        duration = if (isShort) 30L else 600L,
        isShort = isShort
    )

    private fun makePlaylist(id: String) = PlaylistItem(
        id = id,
        title = "Playlist $id",
        thumbnailUrl = "https://img/$id.jpg",
        uploaderName = "Google Developers",
        uploaderUrl = canonicalUrl,
        streamCount = 12L
    )

    private fun makePost(id: String) = ChannelPostItem(
        id = id,
        authorName = "Google Developers",
        authorAvatarUrl = "https://img/avatar.jpg",
        authorChannelId = channelId,
        publishedTime = "2 days ago",
        contentText = "Post content $id"
    )

    @Before
    fun setUp() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic("androidx.lifecycle.ViewModelKt")
        every { any<ViewModel>().viewModelScope } returns testScope

        libraryRepository = mockk(relaxed = true)
        videoRepository = mockk(relaxed = true)
        getChannelDetailsUseCase = mockk()

        every { libraryRepository.getHistory() } returns flowOf(emptyList())
        every { libraryRepository.observeSubscription(any()) } returns flowOf(null)

        viewModel = ChannelViewModel(
            getChannelDetailsUseCase = getChannelDetailsUseCase,
            toggleSubscriptionUseCase = mockk<ToggleSubscriptionUseCase>(relaxed = true),
            libraryRepository = libraryRepository,
            videoRepository = videoRepository,
            toggleFavoriteUseCase = mockk<ToggleFavoriteUseCase>(relaxed = true),
            getVideoStreamsUseCase = mockk<GetVideoStreamsUseCase>(relaxed = true),
            downloadVideoUseCase = mockk<DownloadVideoUseCase>(relaxed = true),
            preferencesManager = mockk<PreferencesManager>(relaxed = true),
            notificationWorkScheduler = mockk<NotificationWorkScheduler>(relaxed = true)
        )
    }

    @After
    fun tearDown() {
        testScope.cancel()
        unmockkStatic("androidx.lifecycle.ViewModelKt")
        unmockkObject(PTLog)
    }

    @Test
    fun `loadChannel prefetches Shorts and Posts and paginates each selected tab independently`() = runBlocking {
        val nextVideosToken = Page("https://youtube.com/videos?p=2")
        val nextShortsToken = Page("https://youtube.com/shorts?p=2")
        val nextPlaylistsToken = Page("https://youtube.com/playlists?p=2")
        val nextPostsToken = Page("https://youtube.com/youtubei/v1/browse", "POSTS_PAGE_2")

        val details = ChannelDetails(
            id = channelId,
            name = "Google Developers",
            description = "Official channel",
            bannerUrl = "https://img/banner.jpg",
            avatarUrl = "https://img/avatar.jpg",
            subscriberCount = 2_400_000L,
            videos = listOf(makeVideo("vid1")),
            nextVideosPage = nextVideosToken,
            playlists = listOf(makePlaylist("PL1")),
            nextPlaylistsPage = nextPlaylistsToken
        )

        coEvery { getChannelDetailsUseCase(canonicalUrl) } returns Result.success(details)
        coEvery { videoRepository.getChannelShorts(canonicalUrl, "https://img/avatar.jpg") } returns PaginatedList(
            items = listOf(makeVideo("short1", isShort = true)),
            nextPage = nextShortsToken
        )
        coEvery { videoRepository.getChannelPosts(channelId, "Google Developers", "https://img/avatar.jpg") } returns PaginatedList(
            items = listOf(makePost("post1")),
            nextPage = nextPostsToken
        )

        coEvery { videoRepository.fetchNextChannelVideosPage(canonicalUrl, nextVideosToken) } returns PaginatedList(
            items = listOf(makeVideo("vid2")),
            nextPage = null
        )
        coEvery { videoRepository.fetchNextChannelShortsPage(canonicalUrl, nextShortsToken, "https://img/avatar.jpg") } returns PaginatedList(
            items = listOf(makeVideo("short2", isShort = true)),
            nextPage = null
        )
        coEvery { videoRepository.fetchNextChannelPlaylistsPage(canonicalUrl, nextPlaylistsToken) } returns PaginatedList(
            items = listOf(makePlaylist("PL2")),
            nextPage = null
        )
        coEvery { videoRepository.fetchNextChannelPostsPage(channelId, nextPostsToken, "Google Developers", "https://img/avatar.jpg") } returns PaginatedList(
            items = listOf(makePost("post2")),
            nextPage = null
        )

        viewModel.loadChannel(canonicalUrl)

        val initialSuccess = withTimeout(5_000L) {
            viewModel.uiState.first {
                it is ChannelUiState.Success && it.shortsFeed.hasLoaded && it.postsFeed.hasLoaded
            } as ChannelUiState.Success
        }

        assertEquals(ChannelTab.VIDEOS, initialSuccess.selectedTab)
        assertEquals(listOf("vid1"), initialSuccess.details.videos.map { it.id })
        assertEquals(listOf("short1"), initialSuccess.shortsFeed.items.map { it.id })
        assertEquals(listOf("PL1"), initialSuccess.playlistsFeed.items.map { it.id })
        assertEquals(listOf("post1"), initialSuccess.postsFeed.items.map { it.id })

        // Paginate Videos tab
        viewModel.loadNextPage()
        val afterVideosPage = viewModel.uiState.first {
            it is ChannelUiState.Success && it.details.videos.size == 2
        } as ChannelUiState.Success
        assertEquals(listOf("vid1", "vid2"), afterVideosPage.details.videos.map { it.id })

        // Switch to Shorts & paginate
        viewModel.selectTab(ChannelTab.SHORTS)
        viewModel.loadNextPage()
        val afterShortsPage = viewModel.uiState.first {
            it is ChannelUiState.Success && it.shortsFeed.items.size == 2
        } as ChannelUiState.Success
        assertEquals(ChannelTab.SHORTS, afterShortsPage.selectedTab)
        assertEquals(listOf("short1", "short2"), afterShortsPage.shortsFeed.items.map { it.id })

        // Switch to Playlists & paginate
        viewModel.selectTab(ChannelTab.PLAYLISTS)
        viewModel.loadNextPage()
        val afterPlaylistsPage = viewModel.uiState.first {
            it is ChannelUiState.Success && it.playlistsFeed.items.size == 2
        } as ChannelUiState.Success
        assertEquals(listOf("PL1", "PL2"), afterPlaylistsPage.playlistsFeed.items.map { it.id })

        // Switch to Posts & paginate
        viewModel.selectTab(ChannelTab.POSTS)
        viewModel.loadNextPage()
        val afterPostsPage = viewModel.uiState.first {
            it is ChannelUiState.Success && it.postsFeed.items.size == 2
        } as ChannelUiState.Success
        assertEquals(listOf("post1", "post2"), afterPostsPage.postsFeed.items.map { it.id })
    }

    @Test
    fun `retryTab reloads Posts after an initial Posts fetch failure`() = runBlocking {
        val details = ChannelDetails(
            id = channelId,
            name = "Google Developers",
            description = null,
            bannerUrl = null,
            avatarUrl = null,
            subscriberCount = null,
            videos = listOf(makeVideo("vid1"))
        )
        coEvery { getChannelDetailsUseCase(canonicalUrl) } returns Result.success(details)
        coEvery { videoRepository.getChannelShorts(canonicalUrl, null) } returns PaginatedList(emptyList(), null)
        coEvery { videoRepository.getChannelPosts(channelId, "Google Developers", null) } throws
            RuntimeException("Temporary error") andThen PaginatedList(listOf(makePost("recovered_post")), null)

        viewModel.loadChannel(canonicalUrl)

        val erroredState = withTimeout(5_000L) {
            viewModel.uiState.first {
                it is ChannelUiState.Success && !it.postsFeed.isLoading && it.postsFeed.error != null
            } as ChannelUiState.Success
        }
        assertNotNull(erroredState.postsFeed.error)
        assertFalse(erroredState.postsFeed.hasLoaded)

        viewModel.selectTab(ChannelTab.POSTS)
        val recoveredState = withTimeout(5_000L) {
            viewModel.uiState.first {
                it is ChannelUiState.Success && it.postsFeed.hasLoaded && it.postsFeed.items.size == 1
            } as ChannelUiState.Success
        }
        assertNull(recoveredState.postsFeed.error)
        assertTrue(recoveredState.postsFeed.hasLoaded)
        assertEquals(listOf("recovered_post"), recoveredState.postsFeed.items.map { it.id })
        coVerify(exactly = 2) { videoRepository.getChannelPosts(channelId, "Google Developers", null) }
    }
}
