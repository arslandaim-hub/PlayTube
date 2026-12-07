/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import android.app.Activity
import android.content.Intent
import android.view.LayoutInflater
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.arslandaim.playtube.MainActivity
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.ShortMetadata
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.ui.components.DownloadSelectionSheet
import com.arslandaim.playtube.ui.screens.player.CommentsSheet
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortsScreen(
    initialVideoId: String? = null,
    viewModel: ShortsViewModel,
    onChannelClick: (String) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onOpenInFullPlayer: (VideoItem) -> Unit,
    onSearchClick: () -> Unit
) {
    val shorts by viewModel.shorts.collectAsStateWithLifecycle()
    val metadataMap by viewModel.metadataMap.collectAsStateWithLifecycle()
    val isInitialLoading by viewModel.isInitialLoading.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isLoadingMore by viewModel.isLoadingMore.collectAsStateWithLifecycle()
    val paginationError by viewModel.paginationError.collectAsStateWithLifecycle()
    val feedError by viewModel.feedError.collectAsStateWithLifecycle()
    val activeIndex by viewModel.activeIndex.collectAsStateWithLifecycle()
    val likedVideoIds by viewModel.likedVideoIds.collectAsStateWithLifecycle()
    val subscribedKeys by viewModel.subscribedKeys.collectAsStateWithLifecycle()
    val sessionLikeDelta by viewModel.sessionLikeDelta.collectAsStateWithLifecycle()
    val dislikedVideoIds by viewModel.dislikedVideoIds.collectAsStateWithLifecycle()
    val commentsState by viewModel.commentsState.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    val isPlaying by viewModel.playerPool.isPlaying.collectAsStateWithLifecycle()
    val isBuffering by viewModel.playerPool.isBuffering.collectAsStateWithLifecycle()
    val firstFrameIds by viewModel.playerPool.firstFrameRenderedIds.collectAsStateWithLifecycle()
    val aspectRatios by viewModel.playerPool.videoAspectRatios.collectAsStateWithLifecycle()
    val bindingVersion by viewModel.playerPool.bindingVersion.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var moreMenuVideo by remember { mutableStateOf<VideoItem?>(null) }
    var descriptionVideo by remember { mutableStateOf<Pair<VideoItem, ShortMetadata?>?>(null) }

    LaunchedEffect(initialVideoId) {
        viewModel.initialize(initialVideoId)
    }

    // Lifecycle awareness: pause playback & flush active watch engagement cleanly
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.playerPool.setScreenVisible(true)
                    viewModel.onScreenResumed()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.onScreenPaused()
                    viewModel.playerPool.setScreenVisible(false)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.playerPool.setScreenVisible(true)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenPaused()
            viewModel.playerPool.setScreenVisible(false)
        }
    }

    // Keep screen awake while a Short is actively playing
    DisposableEffect(isPlaying) {
        val window = (context as? Activity)?.window
        if (isPlaying) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collectLatest { message ->
            snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        when {
            isInitialLoading && shorts.isEmpty() -> {
                ShortsLoadingPlaceholder()
            }
            feedError != null && shorts.isEmpty() -> {
                ShortsErrorState(
                    message = feedError ?: stringResource(R.string.no_shorts_found),
                    onRetry = { viewModel.loadInitialFeed(initialVideoId) }
                )
            }
            shorts.isNotEmpty() -> {
                // The activity-scoped ShortsViewModel is the single source of truth for the active page.
                // A saveable rememberPagerState would restore the stale page from the saved Shorts tab state
                // (navigation uses saveState/restoreState), which overrode the Short tapped on Home.
                val pagerState = remember {
                    PagerState(
                        currentPage = activeIndex.coerceIn(0, (shorts.size - 1).coerceAtLeast(0)),
                        pageCount = { shorts.size }
                    )
                }

                var isProgrammaticScrolling by remember { mutableStateOf(false) }

                // Notify ViewModel cleanly once user settles on a page
                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.settledPage }
                        .collectLatest { settledPage ->
                            // Ignore settles while a programmatic jump is pending, otherwise the stale
                            // (pre-jump) page would be activated and hijack playback.
                            if (!isProgrammaticScrolling &&
                                viewModel.pendingScrollRequest.value == null &&
                                settledPage in shorts.indices
                            ) {
                                viewModel.onPageSettled(settledPage)
                            }
                        }
                }

                // Auto-advance when user dislikes a Short
                LaunchedEffect(pagerState) {
                    viewModel.advanceToNextEvent.collectLatest { nextPage ->
                        if (nextPage in 0 until pagerState.pageCount) {
                            pagerState.animateScrollToPage(nextPage)
                        }
                    }
                }

                // Jump cleanly to target Short on refresh, Home card tap, or deep-linked Short.
                // pendingScrollRequest is a StateFlow, so a request issued before this effect started
                // collecting (e.g. from ON_RESUME) is still delivered instead of being dropped.
                LaunchedEffect(pagerState) {
                    viewModel.pendingScrollRequest
                        .filterNotNull()
                        .collectLatest { request ->
                            isProgrammaticScrolling = true
                            var scrolled = false
                            try {
                                // Wait (briefly) until the composed list contains the target so the index
                                // we scroll to matches what the pager is actually laying out.
                                val target = withTimeoutOrNull(1_000L) {
                                    snapshotFlow { shorts.indexOfFirst { it.id == request.videoId } }
                                        .first { it >= 0 }
                                } ?: request.page
                                if (target in 0 until pagerState.pageCount) {
                                    // Always scroll (even if currentPage == target): scrollToPage drops the
                                    // pager's last-known-key anchor, so a prepended item can't shift us back
                                    // to the previously watched Short.
                                    pagerState.scrollToPage(target)
                                    scrolled = true
                                }
                            } finally {
                                isProgrammaticScrolling = false
                                viewModel.onScrollRequestHandled(request.token)
                            }
                            if (scrolled) {
                                val vmIndex = viewModel.shorts.value.indexOfFirst { it.id == request.videoId }
                                if (vmIndex >= 0) {
                                    viewModel.onPageSettled(vmIndex)
                                }
                            }
                        }
                }

                val flingBehavior = PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapPositionalThreshold = 0.35f
                )

                // Reserve space for the bottom navigation bar so the Shorts metadata & scrub bar sit cleanly above it
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(bottom = MainActivity.BOTTOM_BAR_HEIGHT)
                ) {
                    VerticalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        flingBehavior = flingBehavior,
                        key = { index -> shorts[index].id },
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val video = shorts[page]
                        val isCurrentPage = pagerState.currentPage == page
                        val metadata = metadataMap[video.id]
                        val isLiked = video.id in likedVideoIds
                        val isDisliked = video.id in dislikedVideoIds
                        val isSubscribed = remember(subscribedKeys, metadata, video) {
                            viewModel.isSubscribed(video)
                        }
                        val likeDelta = sessionLikeDelta[video.id] ?: 0
                        val hasFirstFrame = video.id in firstFrameIds
                        val aspectRatio = aspectRatios[video.id]

                        ShortVideoPage(
                            video = video,
                            metadata = metadata,
                            isCurrentPage = isCurrentPage,
                            isPlaying = isCurrentPage && isPlaying,
                            isBuffering = isCurrentPage && isBuffering,
                            hasFirstFrame = hasFirstFrame,
                            videoAspectRatio = aspectRatio,
                            bindingVersion = bindingVersion,
                            playerPool = viewModel.playerPool,
                            isLiked = isLiked,
                            likeDelta = likeDelta,
                            isDisliked = isDisliked,
                            isSubscribed = isSubscribed,
                            onTogglePlayPause = { viewModel.playerPool.togglePlayPause() },
                            onSpeedHoldChange = { isFast ->
                                viewModel.playerPool.setPlaybackSpeed(if (isFast) 2.0f else 1.0f)
                            },
                            onLikeClick = { forceLike ->
                                viewModel.toggleLike(video, forceLikeOnly = forceLike)
                            },
                            onDislikeClick = {
                                viewModel.dislikeAndAdvance(video, page)
                            },
                            onCommentsClick = {
                                viewModel.openComments(video.id)
                            },
                            onShareClick = {
                                shareShort(context, video, metadata)
                            },
                            onSubscribeClick = {
                                viewModel.toggleSubscribe(video)
                            },
                            onChannelClick = {
                                val url = metadata?.uploaderUrl?.takeIf { it.isNotBlank() }
                                    ?: video.uploaderUrl?.takeIf { it.isNotBlank() }
                                if (url != null) {
                                    viewModel.playerPool.pauseAll()
                                    onChannelClick(url)
                                }
                            },
                            onMoreClick = {
                                moreMenuVideo = video
                            },
                            onRetryClick = {
                                viewModel.retryShort(video)
                            },
                            onSwipeNextClick = {
                                if (page + 1 < pagerState.pageCount) {
                                    coroutineScope.launch { pagerState.animateScrollToPage(page + 1) }
                                }
                            }
                        )
                    }

                    // Subtle end-of-feed loading/retry pill if user outruns pagination on slow network
                    val atLastPage = pagerState.currentPage == shorts.lastIndex
                    AnimatedVisibility(
                        visible = atLastPage && (isLoadingMore || paginationError),
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(150)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(16.dp),
                            onClick = { if (paginationError) viewModel.retryLoadMore() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.loading_shorts),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.retry),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Isolated leaf progress bar at the very bottom edge (never recomposes the VerticalPager!)
                    ShortsProgressBar(
                        playerPool = viewModel.playerPool,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    )
                }
            }
        }

        // Top Floating Header (Shorts title + Refresh + Search)
        ShortsTopOverlayBar(
            isRefreshing = isRefreshing,
            onRefreshClick = { viewModel.refreshFeed() },
            onSearchClick = {
                viewModel.playerPool.pauseAll()
                onSearchClick()
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = MainActivity.BOTTOM_BAR_HEIGHT + 16.dp)
        )
    }

    // Comments Modal Bottom Sheet (reuses PlayTube's battle-tested CommentsSheet!)
    val hideComments = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideComments
    if (commentsState.isVisible && !hideComments) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissComments() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            dragHandle = null
        ) {
            CommentsSheet(
                comments = commentsState.comments,
                isFetching = commentsState.isFetching,
                onLoadMore = { viewModel.loadMoreComments() },
                onDismiss = { viewModel.dismissComments() },
                activeReplyParent = commentsState.activeReplyParent,
                replies = commentsState.replies,
                isFetchingReplies = commentsState.isFetchingReplies,
                onRepliesClick = { comment -> viewModel.openCommentReplies(comment) },
                onLoadMoreReplies = { viewModel.loadMoreReplies() },
                onCloseReplies = { viewModel.closeCommentReplies() }
            )
        }
    }

    // More Options Bottom Sheet (Save to Playlist, Download, Open in Full Player, Description)
    moreMenuVideo?.let { video ->
        val meta = metadataMap[video.id]
        ModalBottomSheet(
            onDismissRequest = { moreMenuVideo = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                ShortsMoreOptionRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = stringResource(R.string.save),
                    onClick = {
                        moreMenuVideo = null
                        onAddToPlaylistClick(video)
                    }
                )
                ShortsMoreOptionRow(
                    icon = Icons.Default.Download,
                    label = stringResource(R.string.download),
                    onClick = {
                        moreMenuVideo = null
                        viewModel.prepareDownload(video)
                    }
                )
                ShortsMoreOptionRow(
                    icon = Icons.Default.OpenInFull,
                    label = stringResource(R.string.open_in_full_player),
                    onClick = {
                        moreMenuVideo = null
                        viewModel.playerPool.pauseAll()
                        onOpenInFullPlayer(video)
                    }
                )
                ShortsMoreOptionRow(
                    icon = Icons.Default.Info,
                    label = stringResource(R.string.description),
                    onClick = {
                        moreMenuVideo = null
                        descriptionVideo = video to meta
                    }
                )
            }
        }
    }

    // Description Modal Bottom Sheet
    descriptionVideo?.let { (video, meta) ->
        ModalBottomSheet(
            onDismissRequest = { descriptionVideo = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = meta?.title?.takeIf { it.isNotBlank() } ?: video.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val hideViewCounts = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideViewCounts
                    val views = meta?.viewCount?.takeIf { it >= 0 } ?: video.viewCount
                    if (!hideViewCounts && views > 0) {
                        Text(
                            text = "${VideoUtils.formatNumber(views)} views",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val uploadDate = meta?.uploadDate?.takeIf { it.isNotBlank() } ?: video.uploadDate
                    if (!uploadDate.isNullOrBlank()) {
                        Text(
                            text = VideoUtils.formatUploadDate(uploadDate),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(thickness = 0.5.dp)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = meta?.description?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.no_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    // Download Selection Sheet
    when (val state = downloadState) {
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
                videoStreams = state.bundle.videoStreams,
                audioStreams = state.bundle.audioStreams,
                subtitles = state.bundle.subtitles,
                onDismiss = { viewModel.dismissDownloadDialog() },
                onDownload = { stream, downloadSubs ->
                    viewModel.confirmDownload(state.video, state.bundle, stream, downloadSubs)
                }
            )
        }
        DownloadDialogState.Idle -> {}
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ShortVideoPage(
    video: VideoItem,
    metadata: ShortMetadata?,
    isCurrentPage: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    hasFirstFrame: Boolean,
    videoAspectRatio: Float?,
    bindingVersion: Long,
    playerPool: ShortsPlayerPool,
    isLiked: Boolean,
    likeDelta: Int,
    isDisliked: Boolean,
    isSubscribed: Boolean,
    onTogglePlayPause: () -> Boolean,
    onSpeedHoldChange: (Boolean) -> Unit,
    onLikeClick: (forceLikeOnly: Boolean) -> Unit,
    onDislikeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onShareClick: () -> Unit,
    onSubscribeClick: () -> Unit,
    onChannelClick: () -> Unit,
    onMoreClick: () -> Unit,
    onRetryClick: () -> Unit,
    onSwipeNextClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var showPlayPauseBadge by remember(video.id) { mutableStateOf(false) }
    var playPauseBadgeIsPlaying by remember(video.id) { mutableStateOf(true) }
    var isHolding2x by remember(video.id) { mutableStateOf(false) }
    var suppressNextTap by remember(video.id) { mutableStateOf(false) }
    var titleExpanded by remember(video.id) { mutableStateOf(false) }
    val latestIsPlaying by rememberUpdatedState(isPlaying)

    // Double-tap heart burst state
    var heartBurstOffset by remember(video.id) { mutableStateOf<Offset?>(null) }
    val heartScale = remember(video.id) { Animatable(0f) }
    val heartAlpha = remember(video.id) { Animatable(0f) }

    // Smart resize mode: vertical/square Shorts fill edge-to-edge (ZOOM), landscape videos stay FIT
    val resizeMode = remember(videoAspectRatio) {
        if (videoAspectRatio != null && videoAspectRatio > 1.15f) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }
    }

    val boundPlayer = remember(video.id, bindingVersion) {
        playerPool.getPlayerForVideo(video.id)
    }

    val thumbnailAlpha by animateFloatAsState(
        targetValue = if (hasFirstFrame && boundPlayer != null) 0f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "ThumbnailFade"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(video.id, isCurrentPage) {
                if (!isCurrentPage) return@pointerInput
                detectTapGestures(
                    onTap = {
                        if (suppressNextTap) {
                            suppressNextTap = false
                            return@detectTapGestures
                        }
                        val nowPlaying = onTogglePlayPause()
                        playPauseBadgeIsPlaying = nowPlaying
                        showPlayPauseBadge = true
                        coroutineScope.launch {
                            delay(650L)
                            showPlayPauseBadge = false
                        }
                    },
                    onDoubleTap = { offset ->
                        suppressNextTap = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLikeClick(true)
                        heartBurstOffset = offset
                        coroutineScope.launch {
                            heartScale.snapTo(0.4f)
                            heartAlpha.snapTo(1f)
                            launch {
                                heartScale.animateTo(
                                    targetValue = 1.35f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                            delay(420L)
                            heartAlpha.animateTo(0f, animationSpec = tween(220))
                            heartBurstOffset = null
                        }
                    },
                    onPress = {
                        val holdJob = coroutineScope.launch {
                            delay(320L)
                            if (latestIsPlaying) {
                                isHolding2x = true
                                suppressNextTap = true
                                onSpeedHoldChange(true)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            holdJob.cancel()
                            if (isHolding2x) {
                                isHolding2x = false
                                onSpeedHoldChange(false)
                            }
                        }
                    }
                )
            }
    ) {
        // 1. TextureView-backed PlayerView (zero SurfaceView punch-through / tearing in VerticalPager)
        if (boundPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(
                        R.layout.view_shorts_player,
                        android.widget.FrameLayout(ctx),
                        false
                    ) as PlayerView).apply {
                        this.player = boundPlayer
                        this.resizeMode = resizeMode
                        this.keepScreenOn = true
                        subtitleView?.visibility = android.view.View.GONE
                    }
                },
                update = { view ->
                    if (view.player != boundPlayer) {
                        view.player = boundPlayer
                    }
                    if (view.resizeMode != resizeMode) {
                        view.resizeMode = resizeMode
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. High-res thumbnail backdrop until the first video frame renders (eliminates black flicker)
        if (thumbnailAlpha > 0.01f) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                    ContentScale.Crop
                } else {
                    ContentScale.Fit
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = thumbnailAlpha }
            )
        }

        // 3. Subtle top & bottom gradient scrims for crisp white text legibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(if (titleExpanded) 0.50f else 0.42f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = if (titleExpanded) 0.90f else 0.82f)
                        )
                    )
                )
        )

        // 4. Subtle buffering indicator (only when active and waiting on network)
        if (isCurrentPage && isBuffering && metadata?.errorMessage == null && !hasFirstFrame) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.85f),
                strokeWidth = 2.5.dp,
                modifier = Modifier
                    .size(40.dp)
                    .align(Alignment.Center)
            )
        }

        // 5. Inline error overlay (with Retry & Skip so user is never stuck!)
        val errorMsg = metadata?.errorMessage
        if (isCurrentPage && errorMsg != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(20.dp)
                ) {
                    Text(
                        text = stringResource(R.string.short_load_error),
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = onRetryClick,
                            shape = RoundedCornerShape(2.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                        Button(
                            onClick = onSwipeNextClick,
                            shape = RoundedCornerShape(2.dp)
                        ) {
                            Text(stringResource(R.string.next_short))
                        }
                    }
                }
            }
        }

        // 6. 2x Speed Pill Indicator
        AnimatedVisibility(
            visible = isHolding2x,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.speed_2x),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // 7. Animated Center Play / Pause Feedback Badge
        AnimatedVisibility(
            visible = showPlayPauseBadge || (isCurrentPage && !isPlaying && !isBuffering && hasFirstFrame && errorMsg == null),
            enter = scaleIn(tween(140)) + fadeIn(tween(120)),
            exit = scaleOut(tween(180)) + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (showPlayPauseBadge && playPauseBadgeIsPlaying) {
                        Icons.Default.PlayArrow
                    } else if (!isPlaying) {
                        Icons.Default.PlayArrow
                    } else {
                        Icons.Default.Pause
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        // 8. Double-Tap Floating Heart Animation
        heartBurstOffset?.let { offset ->
            val iconSizePx = with(LocalDensity.current) { 88.dp.toPx() }
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = Color(0xFFFF2E55),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (offset.x - iconSizePx / 2f).roundToInt(),
                            y = (offset.y - iconSizePx / 2f).roundToInt()
                        )
                    }
                    .size(88.dp)
                    .graphicsLayer {
                        scaleX = heartScale.value
                        scaleY = heartScale.value
                        alpha = heartAlpha.value
                    }
            )
        }

        // 9. Bottom-Left Creator & Title Metadata Overlay
        val displayTitle = metadata?.title?.takeIf { it.isNotBlank() } ?: video.title
        val displayChannel = metadata?.uploaderName?.takeIf { it.isNotBlank() } ?: video.uploaderName
        val displayAvatar = metadata?.uploaderThumbnailUrl?.takeIf { it.isNotBlank() } ?: video.uploaderThumbnailUrl
        val hasChannelUrl = !(metadata?.uploaderUrl ?: video.uploaderUrl).isNullOrBlank()

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.78f)
                .padding(start = 14.dp, bottom = 22.dp, end = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(enabled = hasChannelUrl, onClick = onChannelClick)
                        .padding(vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!displayAvatar.isNullOrBlank()) {
                            AsyncImage(
                                model = displayAvatar,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (displayChannel.isNotBlank()) {
                            Text(
                                text = displayChannel.trim().first().uppercase(),
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (displayChannel.isNotBlank()) "@${displayChannel.replace(" ", "")}" else "",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 1.5f), 4f)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (hasChannelUrl) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Surface(
                        onClick = onSubscribeClick,
                        shape = RoundedCornerShape(2.dp),
                        color = if (isSubscribed) Color.White.copy(alpha = 0.22f) else Color.White,
                        contentColor = if (isSubscribed) Color.White else Color.Black
                    ) {
                        Text(
                            text = stringResource(if (isSubscribed) R.string.subscribed else R.string.subscribe),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (displayTitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = displayTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 19.sp,
                        shadow = Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 1.5f), 4f)
                    ),
                    maxLines = if (titleExpanded) 6 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { titleExpanded = !titleExpanded }
                )
            }
        }

        // 10. Right-Side YouTube Shorts Vertical Action Rail
        val visualMetrics = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current
        val rawLikes = metadata?.likeCount ?: -1L
        val displayLikeLabel = remember(rawLikes, likeDelta, isLiked, visualMetrics.hideLikeCounts) {
            if (visualMetrics.hideLikeCounts) {
                ""
            } else if (rawLikes >= 0L) {
                VideoUtils.formatNumber((rawLikes + likeDelta).coerceAtLeast(0L))
            } else if (isLiked) {
                "1"
            } else {
                ""
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 24.dp)
        ) {
            ShortsActionButton(
                icon = if (isLiked) Icons.Default.ThumbUp else Icons.Outlined.ThumbUp,
                label = displayLikeLabel.ifEmpty { stringResource(R.string.like) },
                iconTint = if (isLiked) MaterialTheme.colorScheme.primary else Color.White,
                isActive = isLiked,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onLikeClick(false)
                }
            )

            ShortsActionButton(
                icon = if (isDisliked) Icons.Default.ThumbDown else Icons.Outlined.ThumbDown,
                label = stringResource(R.string.dislike),
                iconTint = if (isDisliked) MaterialTheme.colorScheme.error else Color.White,
                isActive = isDisliked,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDislikeClick()
                }
            )

            if (!visualMetrics.hideComments) {
                ShortsActionButton(
                    icon = Icons.AutoMirrored.Filled.Comment,
                    label = stringResource(R.string.comments),
                    onClick = onCommentsClick
                )
            }

            ShortsActionButton(
                icon = Icons.Default.Share,
                label = stringResource(R.string.share),
                onClick = onShareClick
            )

            ShortsActionButton(
                icon = Icons.Default.MoreVert,
                label = "",
                onClick = onMoreClick
            )
        }
    }
}

@Composable
private fun ShortsActionButton(
    icon: ImageVector,
    label: String,
    iconTint: Color = Color.White,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.12f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "ActionScale"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.34f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label.ifBlank { null },
                tint = iconTint,
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
            )
        }
        if (label.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 1f), 4f)
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ShortsTopOverlayBar(
    isRefreshing: Boolean,
    onRefreshClick: () -> Unit,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.60f),
                        Color.Black.copy(alpha = 0.22f),
                        Color.Transparent
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = stringResource(R.string.shorts),
            color = Color.White,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 1.5f), 4f)
            ),
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onRefreshClick,
            enabled = !isRefreshing
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.refresh_shorts),
                    tint = Color.White
                )
            }
        }
        IconButton(onClick = onSearchClick) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = stringResource(R.string.search),
                tint = Color.White
            )
        }
    }
}

/**
 * Isolated leaf composable for the bottom playback progress & scrub bar.
 * Reads `playerPool.progress` and `durationMs` locally so 80ms updates NEVER recompose `VerticalPager`.
 * Supports both tap-to-seek and horizontal drag scrubbing with a live time preview pill.
 */
@OptIn(UnstableApi::class)
@Composable
private fun ShortsProgressBar(
    playerPool: ShortsPlayerPool,
    modifier: Modifier = Modifier
) {
    val liveProgress by playerPool.progress.collectAsStateWithLifecycle()
    val durationMs by playerPool.durationMs.collectAsStateWithLifecycle()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    val displayProgress = (if (isScrubbing) scrubFraction else liveProgress).coerceIn(0f, 1f)
    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) 6.dp else 2.5.dp,
        animationSpec = tween(120),
        label = "ScrubTrackHeight"
    )
    val trackBottomPadding by animateDpAsState(
        targetValue = if (isScrubbing) 4.dp else 0.dp,
        animationSpec = tween(120),
        label = "ScrubTrackBottomPadding"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isScrubbing) 14.dp else 0.dp,
        animationSpec = tween(120),
        label = "ScrubThumbSize"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(
            visible = isScrubbing && durationMs > 0L,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(120))
        ) {
            val previewSec = ((durationMs * displayProgress).toLong() / 1000L).coerceAtLeast(0L)
            val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = "${VideoUtils.formatDuration(previewSec)} / ${VideoUtils.formatDuration(totalSec)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        playerPool.seekToFraction(frac)
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isScrubbing = true
                            playerPool.setScrubbing(true)
                            scrubFraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            playerPool.seekToFraction(scrubFraction)
                            playerPool.setScrubbing(false)
                            isScrubbing = false
                        },
                        onDragCancel = {
                            playerPool.setScrubbing(false)
                            isScrubbing = false
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            scrubFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        }
                    )
                },
            contentAlignment = Alignment.BottomStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = trackBottomPadding)
                    .height(trackHeight)
                    .background(Color.White.copy(alpha = 0.28f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayProgress)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            if (thumbSize > 0.dp) {
                val thumbOffsetX = (maxWidth * displayProgress - thumbSize / 2)
                    .coerceIn(0.dp, (maxWidth - thumbSize).coerceAtLeast(0.dp))
                Box(
                    modifier = Modifier
                        .offset(x = thumbOffsetX)
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, Color.White, CircleShape)
                )
            }
        }
    }
}

@Composable
private fun ShortsMoreOptionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ShortsLoadingPlaceholder() {
    val infiniteTransition = rememberInfiniteTransition(label = "ShortsSkeleton")
    val shimmerAlpha by infiniteTransition.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ShortsSkeletonAlpha"
    )
    val skeletonColor = Color.White.copy(alpha = shimmerAlpha)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .navigationBarsPadding()
            .padding(bottom = MainActivity.BOTTOM_BAR_HEIGHT)
    ) {
        // Bottom-left creator & title skeleton
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.72f)
                .padding(start = 14.dp, bottom = 26.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(skeletonColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(110.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(skeletonColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(skeletonColor)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(13.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(skeletonColor)
            )
            Spacer(modifier = Modifier.height(7.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .height(13.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(skeletonColor)
            )
        }

        // Right-side vertical action rail skeleton
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 28.dp)
        ) {
            repeat(5) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(skeletonColor)
                )
            }
        }
    }
}

@Composable
private fun ShortsErrorState(
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(2.dp)
            ) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

private fun shareShort(context: android.content.Context, video: VideoItem, metadata: ShortMetadata?) {
    val title = metadata?.title?.takeIf { it.isNotBlank() } ?: video.title
    val shareUrl = "https://www.youtube.com/shorts/${video.id}"
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, "$title\n$shareUrl")
    }
    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share)))
}
