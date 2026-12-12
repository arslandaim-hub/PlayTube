/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.sp
import com.arslandaim.playtube.utils.VideoUtils
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.DownloadSelectionSheet
import com.arslandaim.playtube.ui.components.VideoListSkeleton
import com.arslandaim.playtube.ui.components.VideoList
import com.arslandaim.playtube.ui.components.InlinePlaybackBinding
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.ui.components.EmptyState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import com.arslandaim.playtube.ui.theme.GlassAlpha
import com.arslandaim.playtube.R
import com.arslandaim.playtube.utils.PlayTubeError
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    libraryViewModel: com.arslandaim.playtube.ui.screens.library.LibraryViewModel,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (VideoItem) -> Unit,
    onSeeAllShortsClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onNavigateToDownloads: () -> Unit // New parameter
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val downloadedIds by libraryViewModel.downloadedVideoIds.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val savedVideoIds by libraryViewModel.savedVideoIds.collectAsStateWithLifecycle()
    
    // Optimized: Using remember(favorites) for ID mapping to avoid O(N) mapping on every recomposition
    val favoriteIds = remember(favorites) {
        favorites.map { it.videoId }.toSet()
    }
    
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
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

    HomeContent(
        state = state,
        isRefreshing = isRefreshing,
        downloadState = downloadState,
        downloadedIds = downloadedIds,
        favoriteIds = favoriteIds,
        savedVideoIds = savedVideoIds,
        inlinePlayback = inlinePlaybackBinding,
        snackbarMessage = viewModel.snackbarMessage,
        onRefresh = {
            viewModel.stopInlinePlayback()
            viewModel.refresh()
        },
        onLoadMore = viewModel::loadNextTrendingPage,
        onFavoriteClick = viewModel::toggleFavorite,
        onNotInterestedClick = viewModel::markNotInterested,
        onShortNotInterestedClick = viewModel::markShortNotInterested,
        onBlockChannelClick = viewModel::blockChannel,
        onDownloadClick = viewModel::prepareDownload,
        onDownloadConfirm = viewModel::download,
        onDismissDownload = viewModel::dismissDownloadDialog,
        onAddToPlaylistClick = onAddToPlaylistClick,
        onPersonalizedNotifyShown = viewModel::onPersonalizedNotifyShown,
        onCategorySelected = { category ->
            viewModel.stopInlinePlayback()
            viewModel.selectCategory(category)
        },
        onBarsVisibilityChange = onBarsVisibilityChange,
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
                .border(
                    width = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            com.arslandaim.playtube.ui.components.ThumbnailImage(
                videoId = video.id,
                thumbnailUrl = video.thumbnailUrl,
                modifier = Modifier.fillMaxSize()
            )

            // Soft Gradient Vignette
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

@Composable
private fun CategoryChipsBar(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(categories, key = { it }) { category ->
            val isSelected = category == selectedCategory
            val containerColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f)
                },
                animationSpec = tween(durationMillis = 200),
                label = "flatCategoryBg"
            )
            val contentColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(durationMillis = 200),
                label = "flatCategoryFg"
            )

            Surface(
                onClick = { onCategorySelected(category) },
                shape = RoundedCornerShape(2.dp),
                color = containerColor,
                contentColor = contentColor,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = null,
                modifier = Modifier.height(34.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    state: HomeState,
    isRefreshing: Boolean,
    downloadState: DownloadDialogState,
    downloadedIds: Set<String>,
    favoriteIds: Set<String>,
    savedVideoIds: Set<String>,
    inlinePlayback: InlinePlaybackBinding?,
    snackbarMessage: kotlinx.coroutines.flow.SharedFlow<String>,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onFavoriteClick: (VideoItem) -> Unit,
    onNotInterestedClick: (VideoItem) -> Unit,
    onShortNotInterestedClick: (VideoItem) -> Unit,
    onBlockChannelClick: (VideoItem) -> Unit,
    onDownloadClick: (VideoItem) -> Unit,
    onDownloadConfirm: (VideoItem, com.arslandaim.playtube.domain.model.StreamBundle, String?, String?, String?, Boolean, Boolean) -> Unit,
    onDismissDownload: () -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onPersonalizedNotifyShown: () -> Unit,
    onCategorySelected: (String) -> Unit,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (VideoItem) -> Unit,
    onSeeAllShortsClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    onNavigateToDownloads: () -> Unit // New parameter
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        snackbarMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                
                // Bottom Bar Hiding Logic (Binary Toggle for global Bars)
                if (delta < -15f) onBarsVisibilityChange(false)
                if (delta > 15f) onBarsVisibilityChange(true)

                return Offset.Zero
            }
        }
    }

    // Ensure Bars are initially visible
    LaunchedEffect(Unit) {
        onBarsVisibilityChange(true)
    }

    val pullToRefreshState = rememberPullToRefreshState()
    val haptic = LocalHapticFeedback.current
    val categories = remember { listOf("All", "Trending", "Music", "Gaming", "Tech", "News", "Learning") }

    // Floating Notification State
    var showPersonalizedNotify by remember { mutableStateOf(false) }
    
    LaunchedEffect(state.isPersonalized) {
        if (state.isPersonalized) {
            showPersonalizedNotify = true
            kotlinx.coroutines.delay(4000)
            showPersonalizedNotify = false
            onPersonalizedNotifyShown()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onRefresh()
            },
            state = pullToRefreshState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(connection)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                CategoryChipsBar(
                    categories = categories,
                    selectedCategory = state.selectedCategory,
                    onCategorySelected = { category ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCategorySelected(category)
                    }
                )

                AnimatedContent(
                    targetState = state.selectedCategory,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(250)) togetherWith fadeOut(animationSpec = tween(250))
                    },
                    label = "HomeCategoryTransition",
                    modifier = Modifier.weight(1f)
                ) { currentCategory ->
                    val videos = if (currentCategory == state.selectedCategory) state.trendingVideos else emptyList()
                    val isLoading = state.isTrendingLoading

                    if (isLoading && videos.isEmpty()) {
                        VideoListSkeleton()
                    } else if (state.error != null && videos.isEmpty()) {
                        val isOfflineError = state.error is PlayTubeError.Network
                        val isNetworkError = state.error.isNetworkRelated
                        
                        EmptyState(
                            icon = if (isNetworkError) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                            title = state.error.getTitle(),
                            description = if (isOfflineError) "Check your connection and try again, or watch your saved downloads." else state.error.getMessage(),
                            actionText = if (state.error.isRetryable) stringResource(R.string.retry) else null,
                            onActionClick = if (state.error.isRetryable) onRefresh else null,
                            secondaryActionText = if (isOfflineError) "Downloads" else null,
                            onSecondaryActionClick = if (isOfflineError) onNavigateToDownloads else null
                        )
                    } else if (!isLoading && videos.isEmpty() && state.error == null) {
                        EmptyState(
                            icon = Icons.Default.ErrorOutline,
                            title = stringResource(R.string.no_videos_found),
                            description = "Couldn't find any videos right now. Try refreshing later.",
                            actionText = stringResource(R.string.retry),
                            onActionClick = { onRefresh() }
                        )
                    } else {
                        val isAllTab = currentCategory.equals("All", ignoreCase = true)
                        val firstShelfShorts = remember(state.shortsShelfVideos) {
                            state.shortsShelfVideos.take(4)
                        }
                        val secondShelfShorts = remember(state.shortsShelfVideos) {
                            state.shortsShelfVideos.drop(4).take(4)
                        }

                        val shortsSlots: Map<Int, @Composable () -> Unit> = remember(
                            isAllTab,
                            firstShelfShorts,
                            secondShelfShorts,
                            state.isShortsShelfLoading,
                            videos.size >= 10,
                            savedVideoIds,
                            onShortClick,
                            onSeeAllShortsClick,
                            onShortNotInterestedClick,
                            onAddToPlaylistClick,
                            onChannelClick,
                            onBlockChannelClick
                        ) {
                            if (!isAllTab) {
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
                                    } else if (state.isShortsShelfLoading) {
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
                            isLoadingMore = state.isLoadingMore,
                            header = {
                                ContinuePlayingSection(
                                    videos = state.continuePlayingVideos,
                                    onVideoClick = onVideoClick
                                )
                            },
                            interleavedSlots = shortsSlots,
                            inlinePlayback = inlinePlayback,
                            contentPadding = PaddingValues(
                                top = 0.dp,
                                bottom = 100.dp
                            )
                        )
                    }
                }
            }
        }

        // Quick Action Dialogs
        when (val downloadDialogState = downloadState) {
            DownloadDialogState.Idle -> {}
            is DownloadDialogState.Loading -> {
                AlertDialog(
                    onDismissRequest = { onDismissDownload() },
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
                    onDismiss = { onDismissDownload() },
                    onDownload = { stream, downloadSubtitles ->
                        onDownloadConfirm(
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
                .padding(bottom = 100.dp), // Float above bottom bar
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
