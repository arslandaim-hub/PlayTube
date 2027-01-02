/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.sp
import com.arslandaim.playtube.utils.VideoUtils
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.DownloadSelectionSheet
import com.arslandaim.playtube.ui.components.HomeFeedSkeleton
import com.arslandaim.playtube.ui.components.VideoList
import com.arslandaim.playtube.ui.components.InlinePlaybackBinding
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.ui.components.EmptyState
import com.arslandaim.playtube.ui.components.main.ACTION_TAB_HOME_INDEX
import com.arslandaim.playtube.ui.components.main.ACTION_TAB_MORE_INDEX
import com.arslandaim.playtube.ui.components.main.ACTION_TAB_SUBS_INDEX
import com.arslandaim.playtube.ui.components.main.ActionTabItem
import com.arslandaim.playtube.ui.components.main.MoreTabOptionsPage
import com.arslandaim.playtube.ui.components.main.OverflowCategories
import com.arslandaim.playtube.ui.components.main.PrimaryActionTabs
import com.arslandaim.playtube.ui.screens.subscriptions.SubscriptionFeedScreen
import com.arslandaim.playtube.ui.screens.subscriptions.SubscriptionsFeedViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.arslandaim.playtube.utils.rememberScrollVisibilityConnection
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Color
import com.arslandaim.playtube.ui.theme.LocalTopChromeHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import com.arslandaim.playtube.ui.theme.GlassAlpha
import com.arslandaim.playtube.R
import com.arslandaim.playtube.utils.PlayTubeError

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    subscriptionsViewModel: SubscriptionsFeedViewModel,
    libraryViewModel: com.arslandaim.playtube.ui.screens.library.LibraryViewModel,
    pagerState: PagerState,
    activeOverflowCategory: String?,
    showMoreCategoryFeed: Boolean,
    onOverflowCategorySelected: (String) -> Unit,
    onShowMoreOptions: () -> Unit,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (VideoItem) -> Unit,
    onSeeAllShortsClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onNavigateToDownloads: () -> Unit,
    onNavigateToSubscriptionsList: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val downloadedIds by libraryViewModel.downloadedVideoIds.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val savedVideoIds by libraryViewModel.savedVideoIds.collectAsStateWithLifecycle()

    val favoriteIds = remember(favorites) {
        favorites.map { it.videoId }.toSet()
    }

    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setInlineHostResumed(true)
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> viewModel.setInlineHostResumed(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.setInlineHostResumed(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setInlineHostResumed(false)
        }
    }

    // Stop inline playback whenever swiping or settling on Subs / More options page
    LaunchedEffect(pagerState.isScrollInProgress, pagerState.settledPage, showMoreCategoryFeed) {
        val isSubsPage = pagerState.settledPage == ACTION_TAB_SUBS_INDEX
        val isMoreOptionsPage = pagerState.settledPage == ACTION_TAB_MORE_INDEX && !showMoreCategoryFeed
        if (pagerState.isScrollInProgress || isSubsPage || isMoreOptionsPage) {
            viewModel.stopInlinePlayback()
        }
    }

    // Lazily load category feeds when a category page becomes settled
    LaunchedEffect(pagerState.settledPage, activeOverflowCategory, showMoreCategoryFeed) {
        val categoryKey = when (val tab = PrimaryActionTabs.getOrNull(pagerState.settledPage)) {
            ActionTabItem.Home -> "All"
            is ActionTabItem.Category -> tab.key
            ActionTabItem.More -> if (showMoreCategoryFeed) activeOverflowCategory else null
            ActionTabItem.Subs, null -> null
        }
        if (!categoryKey.isNullOrBlank()) {
            viewModel.ensureCategoryLoaded(categoryKey)
        }
    }

    val inlinePlaybackBinding = remember(viewModel) {
        val manager = viewModel.inlineFeedPlayerManager
        InlinePlaybackBinding(
            isAllowed = viewModel.isInlinePlaybackAllowed,
            activeVideoId = manager.activeVideoId,
            isFirstFrameRendered = manager.isFirstFrameRendered,
            isPlaying = manager.isPlaying,
            isMuted = manager.isMuted,
            hasSubtitles = manager.hasSubtitles,
            isSubtitlesEnabled = manager.isSubtitlesEnabled,
            activeSubtitleText = manager.activeSubtitleText,
            progress = manager.progress,
            bufferedProgress = manager.bufferedProgress,
            positionMs = manager.positionMs,
            durationMs = manager.durationMs,
            playerProvider = { manager.getPlayerForActivePlayback() },
            onCandidateChanged = viewModel::onInlineCandidateChanged,
            onToggleMute = viewModel::toggleInlineMute,
            onToggleSubtitles = viewModel::toggleInlineSubtitles,
            onSeekToFraction = viewModel::seekInlineToFraction,
            onViewportVideoIdsChanged = viewModel::onViewportVideosVisible
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        onBarsVisibilityChange(true)
    }

    // Floating Notification State
    var showPersonalizedNotify by remember { mutableStateOf(false) }

    LaunchedEffect(state.isPersonalized) {
        if (state.isPersonalized) {
            showPersonalizedNotify = true
            kotlinx.coroutines.delay(4000)
            showPersonalizedNotify = false
            viewModel.onPersonalizedNotifyShown()
        }
    }

    val barsConnection = rememberScrollVisibilityConnection(onBarsVisibilityChange)

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val isPageActive = !pagerState.isScrollInProgress && pagerState.settledPage == page

            when (val tab = PrimaryActionTabs.getOrNull(page)) {
                ActionTabItem.Subs -> {
                    SubscriptionFeedScreen(
                        viewModel = subscriptionsViewModel,
                        libraryViewModel = libraryViewModel,
                        onBarsVisibilityChange = onBarsVisibilityChange,
                        onVideoClick = { video ->
                            viewModel.stopInlinePlayback()
                            onVideoClick(video)
                        },
                        onChannelClick = { url ->
                            viewModel.stopInlinePlayback()
                            onChannelClick(url)
                        },
                        onAddToPlaylistClick = onAddToPlaylistClick,
                        onNavigateToDownloads = {
                            viewModel.stopInlinePlayback()
                            onNavigateToDownloads()
                        },
                        onNavigateToSubscriptionsList = {
                            viewModel.stopInlinePlayback()
                            onNavigateToSubscriptionsList()
                        }
                    )
                }

                ActionTabItem.More -> {
                    if (showMoreCategoryFeed && !activeOverflowCategory.isNullOrBlank()) {
                        val overflowMeta = remember(activeOverflowCategory) {
                            OverflowCategories.find { it.key.equals(activeOverflowCategory, ignoreCase = true) }
                        }
                        val feedState = state.categoryFeeds[activeOverflowCategory.lowercase()]
                            ?: CategoryFeedState(isLoading = true)

                        CategoryFeedPage(
                            feedState = feedState,
                            homeState = state,
                            isAllTab = false,
                            downloadedIds = downloadedIds,
                            favoriteIds = favoriteIds,
                            savedVideoIds = savedVideoIds,
                            inlinePlayback = if (isPageActive) inlinePlaybackBinding else null,
                            barsConnection = barsConnection,
                            onRefresh = {
                                viewModel.stopInlinePlayback()
                                viewModel.refresh(activeOverflowCategory)
                            },
                            onLoadMore = { viewModel.loadNextTrendingPage(activeOverflowCategory) },
                            onFavoriteClick = viewModel::toggleFavorite,
                            onNotInterestedClick = viewModel::markNotInterested,
                            onShortNotInterestedClick = viewModel::markShortNotInterested,
                            onBlockChannelClick = viewModel::blockChannel,
                            onDownloadClick = viewModel::prepareDownload,
                            onAddToPlaylistClick = onAddToPlaylistClick,
                            onVideoClick = onVideoClick,
                            onShortClick = { short ->
                                viewModel.stopInlinePlayback()
                                viewModel.stageShortForPlayback(short)
                                onShortClick(short)
                            },
                            onSeeAllShortsClick = {
                                viewModel.stopInlinePlayback()
                                onSeeAllShortsClick()
                            },
                            onChannelClick = { url ->
                                viewModel.stopInlinePlayback()
                                onChannelClick(url)
                            },
                            onNavigateToDownloads = {
                                viewModel.stopInlinePlayback()
                                onNavigateToDownloads()
                            },
                            topBanner = {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (overflowMeta != null) {
                                            Icon(
                                                imageVector = overflowMeta.icon,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = overflowMeta?.let { stringResource(it.labelRes) }
                                                ?: activeOverflowCategory,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                viewModel.stopInlinePlayback()
                                                onShowMoreOptions()
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Tune,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.more),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        MoreTabOptionsPage(
                            activeCategoryKey = activeOverflowCategory,
                            onCategorySelected = { category ->
                                viewModel.stopInlinePlayback()
                                onOverflowCategorySelected(category)
                            },
                            modifier = Modifier.nestedScroll(barsConnection)
                        )
                    }
                }

                ActionTabItem.Home, is ActionTabItem.Category, null -> {
                    val categoryKey = when (tab) {
                        is ActionTabItem.Category -> tab.key
                        else -> "All"
                    }
                    val isAllTab = page == ACTION_TAB_HOME_INDEX
                    val feedState = state.categoryFeeds[categoryKey.lowercase()]
                        ?: if (isAllTab) {
                            CategoryFeedState(
                                videos = state.trendingVideos,
                                nextPage = state.nextTrendingPage,
                                isLoading = state.isTrendingLoading,
                                isLoadingMore = state.isLoadingMore,
                                error = state.error
                            )
                        } else {
                            CategoryFeedState(isLoading = true)
                        }

                    CategoryFeedPage(
                        feedState = feedState,
                        homeState = state,
                        isAllTab = isAllTab,
                        downloadedIds = downloadedIds,
                        favoriteIds = favoriteIds,
                        savedVideoIds = savedVideoIds,
                        inlinePlayback = if (isPageActive) inlinePlaybackBinding else null,
                        barsConnection = barsConnection,
                        onRefresh = {
                            viewModel.stopInlinePlayback()
                            viewModel.refresh(categoryKey)
                        },
                        onLoadMore = { viewModel.loadNextTrendingPage(categoryKey) },
                        onFavoriteClick = viewModel::toggleFavorite,
                        onNotInterestedClick = viewModel::markNotInterested,
                        onShortNotInterestedClick = viewModel::markShortNotInterested,
                        onBlockChannelClick = viewModel::blockChannel,
                        onDownloadClick = viewModel::prepareDownload,
                        onAddToPlaylistClick = onAddToPlaylistClick,
                        onVideoClick = onVideoClick,
                        onShortClick = { short ->
                            viewModel.stopInlinePlayback()
                            viewModel.stageShortForPlayback(short)
                            onShortClick(short)
                        },
                        onSeeAllShortsClick = {
                            viewModel.stopInlinePlayback()
                            onSeeAllShortsClick()
                        },
                        onChannelClick = { url ->
                            viewModel.stopInlinePlayback()
                            onChannelClick(url)
                        },
                        onNavigateToDownloads = {
                            viewModel.stopInlinePlayback()
                            onNavigateToDownloads()
                        }
                    )
                }
            }
        }

        // Quick Action Dialogs
        when (val downloadDialogState = downloadState) {
            DownloadDialogState.Idle -> {}
            is DownloadDialogState.Loading -> {
                AlertDialog(
                    onDismissRequest = { viewModel.dismissDownloadDialog() },
                    confirmButton = {},
                    title = { Text(stringResource(R.string.loading)) },
                    text = {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                )
            }
            is DownloadDialogState.ShowDialog -> {
                DownloadSelectionSheet(
                    videoStreams = downloadDialogState.bundle.videoStreams,
                    audioStreams = downloadDialogState.bundle.audioStreams,
                    subtitles = downloadDialogState.bundle.subtitles,
                    onDismiss = { viewModel.dismissDownloadDialog() },
                    onDownload = { stream, downloadSubtitles ->
                        viewModel.download(
                            downloadDialogState.video,
                            downloadDialogState.bundle,
                            stream.url,
                            stream.quality,
                            stream.format,
                            stream.isAdaptive,
                            downloadSubtitles
                        )
                    }
                )
            }
        }

        state.error?.let { error ->
            LaunchedEffect(error) {
                snackbarHostState.showSnackbar(error.getMessage())
            }
        }

        // Floating Personalized Notification
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 100.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = showPersonalizedNotify,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = GlassAlpha),
                    shape = CircleShape,
                    tonalElevation = 8.dp,
                    shadowElevation = 12.dp,
                    border = androidx.compose.foundation.BorderStroke(
                        width = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    ),
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.personalized_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.personalized_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        }

        // Snackbar overlay
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryFeedPage(
    feedState: CategoryFeedState,
    homeState: HomeState,
    isAllTab: Boolean,
    downloadedIds: Set<String>,
    favoriteIds: Set<String>,
    savedVideoIds: Set<String>,
    inlinePlayback: InlinePlaybackBinding?,
    barsConnection: NestedScrollConnection,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onFavoriteClick: (VideoItem) -> Unit,
    onNotInterestedClick: (VideoItem) -> Unit,
    onShortNotInterestedClick: (VideoItem) -> Unit,
    onBlockChannelClick: (VideoItem) -> Unit,
    onDownloadClick: (VideoItem) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (VideoItem) -> Unit,
    onSeeAllShortsClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    onNavigateToDownloads: () -> Unit,
    topBanner: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val pullToRefreshState = rememberPullToRefreshState()
    val haptic = LocalHapticFeedback.current
    val topChromeHeight = LocalTopChromeHeight.current

    PullToRefreshBox(
        isRefreshing = feedState.isRefreshing,
        onRefresh = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onRefresh()
        },
        state = pullToRefreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullToRefreshState,
                isRefreshing = feedState.isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topChromeHeight)
            )
        },
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(barsConnection)
    ) {
        val videos = feedState.videos
        val isLoading = feedState.isLoading

        if (isLoading && videos.isEmpty()) {
            if (topBanner != null) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Spacer(modifier = Modifier.height(topChromeHeight))
                    topBanner()
                    HomeFeedSkeleton(showContinuePlaying = isAllTab)
                }
            } else {
                HomeFeedSkeleton(
                    showContinuePlaying = isAllTab,
                    topPadding = topChromeHeight
                )
            }
        } else if (feedState.error != null && videos.isEmpty()) {
            val isOfflineError = feedState.error is PlayTubeError.Network
            val isNetworkError = feedState.error.isNetworkRelated

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topChromeHeight)
            ) {
                topBanner?.invoke()
                EmptyState(
                    icon = if (isNetworkError) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                    title = feedState.error.getTitle(),
                    description = if (isOfflineError) "Check your connection and try again, or watch your saved downloads." else feedState.error.getMessage(),
                    actionText = if (feedState.error.isRetryable) stringResource(R.string.retry) else null,
                    onActionClick = if (feedState.error.isRetryable) onRefresh else null,
                    secondaryActionText = if (isOfflineError) "Downloads" else null,
                    onSecondaryActionClick = if (isOfflineError) onNavigateToDownloads else null
                )
            }
        } else if (!isLoading && videos.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topChromeHeight)
            ) {
                topBanner?.invoke()
                EmptyState(
                    icon = Icons.Default.ErrorOutline,
                    title = stringResource(R.string.no_videos_found),
                    description = "Couldn't find any videos right now. Try refreshing later.",
                    actionText = stringResource(R.string.retry),
                    onActionClick = onRefresh
                )
            }
        } else {
            val firstShelfShorts = remember(homeState.shortsShelfVideos) {
                homeState.shortsShelfVideos.take(4)
            }
            val secondShelfShorts = remember(homeState.shortsShelfVideos) {
                homeState.shortsShelfVideos.drop(4).take(4)
            }

            val shortsSlots: Map<Int, @Composable () -> Unit> = remember(
                isAllTab,
                homeState.hideHomeShorts,
                firstShelfShorts,
                secondShelfShorts,
                homeState.isShortsShelfLoading,
                videos.size >= 10,
                savedVideoIds,
                onShortClick,
                onSeeAllShortsClick,
                onShortNotInterestedClick,
                onAddToPlaylistClick,
                onChannelClick,
                onBlockChannelClick
            ) {
                if (!isAllTab || homeState.hideHomeShorts) {
                    emptyMap()
                } else {
                    buildMap {
                        if (firstShelfShorts.isNotEmpty()) {
                            put(2) {
                                HomeShortsShelf(
                                    shorts = firstShelfShorts,
                                    savedVideoIds = savedVideoIds,
                                    onShortClick = onShortClick,
                                    onSeeAllClick = onSeeAllShortsClick,
                                    onNotInterestedClick = onShortNotInterestedClick,
                                    onAddToPlaylistClick = onAddToPlaylistClick,
                                    onChannelClick = onChannelClick,
                                    onBlockChannelClick = onBlockChannelClick
                                )
                            }
                            if (secondShelfShorts.isNotEmpty() && videos.size >= 10) {
                                put(10) {
                                    HomeShortsShelf(
                                        shorts = secondShelfShorts,
                                        savedVideoIds = savedVideoIds,
                                        onShortClick = onShortClick,
                                        onSeeAllClick = onSeeAllShortsClick,
                                        onNotInterestedClick = onShortNotInterestedClick,
                                        onAddToPlaylistClick = onAddToPlaylistClick,
                                        onChannelClick = onChannelClick,
                                        onBlockChannelClick = onBlockChannelClick
                                    )
                                }
                            }
                        } else if (homeState.isShortsShelfLoading) {
                            put(2) {
                                HomeShortsShelfSkeleton()
                            }
                        }
                    }
                }
            }

            VideoList(
                videos = videos,
                downloadedIds = downloadedIds,
                favoriteIds = favoriteIds,
                savedVideoIds = savedVideoIds,
                onVideoClick = onVideoClick,
                onChannelClick = onChannelClick,
                onFavoriteClick = onFavoriteClick,
                onNotInterestedClick = onNotInterestedClick,
                onBlockChannelClick = onBlockChannelClick,
                onDownloadClick = onDownloadClick,
                onAddToPlaylistClick = onAddToPlaylistClick,
                onLoadMore = onLoadMore,
                isLoadingMore = feedState.isLoadingMore,
                header = {
                    topBanner?.invoke()
                    if (isAllTab) {
                        ContinuePlayingSection(
                            videos = homeState.continuePlayingVideos,
                            onVideoClick = onVideoClick
                        )
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                },
                interleavedSlots = shortsSlots,
                inlinePlayback = inlinePlayback,
                contentPadding = PaddingValues(
                    top = topChromeHeight,
                    bottom = 100.dp
                )
            )
        }
    }
}

@Composable
private fun ContinuePlayingSection(
    videos: List<VideoItem>,
    onVideoClick: (VideoItem) -> Unit
) {
    if (videos.isEmpty()) return

    Column(modifier = Modifier.padding(vertical = 16.dp)) {
        Text(
            text = stringResource(R.string.continue_playing),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = videos,
                key = { it.id }
            ) { video ->
                ContinueWatchingCard(video = video, onClick = { onVideoClick(video) })
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    video: VideoItem,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(200.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            com.arslandaim.playtube.ui.components.ThumbnailImage(
                videoId = video.id,
                thumbnailUrl = video.thumbnailUrl,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                            startY = 80f
                        )
                    )
            )

            if (video.duration > 0) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(4.dp),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                ) {
                    Text(
                        text = VideoUtils.formatDuration(video.duration),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            video.watchProgress?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.White.copy(alpha = 0.3f)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = video.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = video.uploaderName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
