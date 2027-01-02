/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.channel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.ChannelDetails
import com.arslandaim.playtube.domain.model.PlaylistItem
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.ChannelMetadataSkeleton
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.ui.components.DownloadSelectionSheet
import com.arslandaim.playtube.ui.components.EmptyState
import com.arslandaim.playtube.ui.components.GlassSurface
import com.arslandaim.playtube.ui.components.InfiniteScrollGridEffect
import com.arslandaim.playtube.ui.components.ThumbnailImage
import com.arslandaim.playtube.ui.components.ThumbnailQuality
import com.arslandaim.playtube.ui.components.VideoItemRow
import com.arslandaim.playtube.ui.screens.library.LibraryViewModel
import com.arslandaim.playtube.ui.theme.ButtonShape
import com.arslandaim.playtube.ui.theme.LocalVisualMetrics
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import com.arslandaim.playtube.utils.rememberScrollVisibilityConnection
import kotlinx.coroutines.flow.SharedFlow

@Composable
fun ChannelScreen(
    channelUrl: String,
    viewModel: ChannelViewModel,
    libraryViewModel: LibraryViewModel,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onNavigateToDownloads: () -> Unit,
    onBack: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (VideoItem, List<VideoItem>) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onPlaylistClick: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isSubscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()
    val isChannelNotificationsEnabled by viewModel.isChannelNotificationsEnabled.collectAsStateWithLifecycle()
    val downloadedIds by libraryViewModel.downloadedVideoIds.collectAsStateWithLifecycle()
    val savedVideoIds by libraryViewModel.savedVideoIds.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favorites.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    val favoriteIds = remember(favorites) {
        favorites.map { it.videoId }.toSet()
    }

    ChannelContent(
        channelUrl = channelUrl,
        uiState = uiState,
        isSubscribed = isSubscribed,
        isChannelNotificationsEnabled = isChannelNotificationsEnabled,
        downloadedIds = downloadedIds,
        savedVideoIds = savedVideoIds,
        favoriteIds = favoriteIds,
        downloadState = downloadState,
        snackbarMessage = viewModel.snackbarMessage,
        onLoadChannel = viewModel::loadChannel,
        onSelectTab = viewModel::selectTab,
        onRetryTab = viewModel::retryTab,
        onLoadMore = viewModel::loadNextPage,
        onToggleSubscription = viewModel::toggleSubscription,
        onToggleChannelNotifications = viewModel::toggleChannelNotifications,
        onFavoriteClick = viewModel::toggleFavorite,
        onDownloadClick = viewModel::prepareDownload,
        onDownloadConfirm = viewModel::download,
        onDismissDownload = viewModel::dismissDownloadDialog,
        onBarsVisibilityChange = onBarsVisibilityChange,
        onNavigateToDownloads = onNavigateToDownloads,
        onBack = onBack,
        onVideoClick = onVideoClick,
        onShortClick = onShortClick,
        onAddToPlaylistClick = onAddToPlaylistClick,
        onPlaylistClick = onPlaylistClick
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelTopBar(
    channelName: String,
    scrollProgress: Float,
    onBack: () -> Unit
) {
    GlassSurface(
        containerColor = MaterialTheme.colorScheme.surface.copy(
            alpha = (scrollProgress * 0.9f).coerceIn(0f, 0.9f)
        ),
        border = if (scrollProgress > 0.8f) null else BorderStroke(0.dp, Color.Transparent)
    ) {
        TopAppBar(
            title = {
                Text(
                    text = channelName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = (scrollProgress - 0.5f).coerceIn(0f, 1f) * 2f }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.background(
                        Color.Black.copy(alpha = (0.4f * (1f - scrollProgress)).coerceIn(0f, 0.4f)),
                        CircleShape
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = if (scrollProgress > 0.5f) MaterialTheme.colorScheme.onSurface else Color.White
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun ChannelHeader(
    details: ChannelDetails,
    isSubscribed: Boolean?,
    isChannelNotificationsEnabled: Boolean,
    onToggleSubscription: () -> Unit,
    onToggleChannelNotifications: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        MaterialTheme.colorScheme.background.copy(alpha = 0.95f),
                        MaterialTheme.colorScheme.background
                    ),
                    startY = -100f
                )
            )
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Avatar and Name Section
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                modifier = Modifier.size(90.dp),
                shape = CircleShape,
                border = BorderStroke(
                    3.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                ),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                AsyncImage(
                    model = details.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(modifier = Modifier.width(20.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = details.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.5).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Stats Row
                if (!LocalVisualMetrics.current.hideSubscriberCounts) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        details.subscriberCount?.let { count ->
                            Text(
                                text = if (count < 0) stringResource(R.string.subscribers_hidden)
                                else stringResource(R.string.subscribers_count, VideoUtils.formatNumber(count)),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Subscribe Button + Notifications Bell
        if (isSubscribed != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onToggleSubscription,
                    colors = if (isSubscribed) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface
                        )
                    },
                    shape = ButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(
                        text = if (isSubscribed) stringResource(R.string.subscribed) else stringResource(R.string.subscribe),
                        fontWeight = FontWeight.Black,
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                if (isSubscribed) {
                    FilledTonalIconButton(
                        onClick = onToggleChannelNotifications,
                        shape = ButtonShape,
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isChannelNotificationsEnabled) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (isChannelNotificationsEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    ) {
                        Icon(
                            imageVector = if (isChannelNotificationsEnabled) {
                                Icons.Default.NotificationsActive
                            } else {
                                Icons.Default.NotificationsOff
                            },
                            contentDescription = stringResource(
                                if (isChannelNotificationsEnabled) R.string.channel_notifications_on
                                else R.string.channel_notifications_off
                            )
                        )
                    }
                }
            }
        }

        details.description?.takeIf { it.isNotBlank() }?.let { desc ->
            Text(
                text = desc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                textAlign = TextAlign.Start,
                lineHeight = 20.sp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ChannelContent(
    channelUrl: String,
    uiState: ChannelUiState,
    isSubscribed: Boolean?,
    isChannelNotificationsEnabled: Boolean,
    downloadedIds: Set<String>,
    savedVideoIds: Set<String>,
    favoriteIds: Set<String>,
    downloadState: DownloadDialogState,
    snackbarMessage: SharedFlow<String>,
    onLoadChannel: (String) -> Unit,
    onSelectTab: (ChannelTab) -> Unit,
    onRetryTab: (ChannelTab) -> Unit,
    onLoadMore: () -> Unit,
    onToggleSubscription: () -> Unit,
    onToggleChannelNotifications: () -> Unit,
    onFavoriteClick: (VideoItem) -> Unit,
    onDownloadClick: (VideoItem) -> Unit,
    onDownloadConfirm: (VideoItem, StreamBundle, String?, String?, String?, Boolean, Boolean) -> Unit,
    onDismissDownload: () -> Unit,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onNavigateToDownloads: () -> Unit,
    onBack: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (VideoItem, List<VideoItem>) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onPlaylistClick: (String) -> Unit
) {
    val tabs = listOf(
        ChannelTab.VIDEOS to stringResource(R.string.videos),
        ChannelTab.SHORTS to stringResource(R.string.shorts),
        ChannelTab.PLAYLISTS to stringResource(R.string.playlists),
        ChannelTab.POSTS to stringResource(R.string.posts)
    )
    val snackbarHostState = remember { SnackbarHostState() }
    var lightboxImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }

    LaunchedEffect(channelUrl) {
        onLoadChannel(channelUrl)
    }

    LaunchedEffect(Unit) {
        snackbarMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val gridState = rememberLazyGridState()
    val scrollVisibilityConnection = rememberScrollVisibilityConnection(onBarsVisibilityChange)

    // Parallax & Fade Calculation
    val bannerHeight = 200.dp
    val bannerHeightPx = with(LocalDensity.current) { bannerHeight.toPx() }

    val scrollOffset by remember {
        derivedStateOf {
            if (gridState.firstVisibleItemIndex == 0) {
                gridState.firstVisibleItemScrollOffset.toFloat()
            } else {
                bannerHeightPx
            }
        }
    }

    val bannerProgress = (1f - (scrollOffset / bannerHeightPx)).coerceIn(0f, 1f)

    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp
    val selectedTab = (uiState as? ChannelUiState.Success)?.selectedTab ?: ChannelTab.VIDEOS
    val columns = when (selectedTab) {
        ChannelTab.VIDEOS, ChannelTab.PLAYLISTS -> Constants.calculateGridColumns(screenWidth)
        ChannelTab.SHORTS -> when {
            screenWidth >= 1200 -> 6
            screenWidth >= 900 -> 5
            screenWidth >= 600 -> 4
            else -> 3
        }
        ChannelTab.POSTS -> if (screenWidth >= 900) 2 else 1
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollVisibilityConnection),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (uiState is ChannelUiState.Success) {
                ChannelTopBar(
                    channelName = uiState.details.name,
                    scrollProgress = (scrollOffset / bannerHeightPx).coerceIn(0f, 1f),
                    onBack = onBack
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (uiState) {
                is ChannelUiState.Loading -> {
                    ChannelMetadataSkeleton()
                }
                is ChannelUiState.Success -> {
                    val details = uiState.details
                    val canLoadMoreActiveTab = when (uiState.selectedTab) {
                        ChannelTab.VIDEOS -> details.nextVideosPage != null && !uiState.isFetchingNextPage
                        ChannelTab.SHORTS -> uiState.shortsFeed.nextPage != null &&
                            !uiState.shortsFeed.isLoading && !uiState.shortsFeed.isLoadingMore
                        ChannelTab.PLAYLISTS -> uiState.playlistsFeed.nextPage != null &&
                            !uiState.playlistsFeed.isLoading && !uiState.playlistsFeed.isLoadingMore
                        ChannelTab.POSTS -> uiState.postsFeed.nextPage != null &&
                            !uiState.postsFeed.isLoading && !uiState.postsFeed.isLoadingMore
                    }

                    InfiniteScrollGridEffect(
                        gridState = gridState,
                        enabled = canLoadMoreActiveTab,
                        onLoadMore = onLoadMore
                    )

                    // Banner
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(bannerHeight)
                            .graphicsLayer {
                                translationY = -scrollOffset * 0.5f
                                alpha = bannerProgress
                            }
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(details.bannerUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        item(key = "banner_spacer", span = { GridItemSpan(maxLineSpan) }) {
                            Spacer(modifier = Modifier.height(bannerHeight - 30.dp))
                        }

                        item(key = "channel_header", span = { GridItemSpan(maxLineSpan) }) {
                            ChannelHeader(
                                details = details,
                                isSubscribed = isSubscribed,
                                isChannelNotificationsEnabled = isChannelNotificationsEnabled,
                                onToggleSubscription = onToggleSubscription,
                                onToggleChannelNotifications = onToggleChannelNotifications
                            )
                        }

                        item(key = "channel_tabs", span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                PrimaryScrollableTabRow(
                                    selectedTabIndex = uiState.selectedTab.ordinal,
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.primary,
                                    edgePadding = 16.dp,
                                    divider = {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                        )
                                    },
                                    indicator = {
                                        TabRowDefaults.PrimaryIndicator(
                                            modifier = Modifier.tabIndicatorOffset(uiState.selectedTab.ordinal),
                                            width = 32.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = CircleShape
                                        )
                                    }
                                ) {
                                    tabs.forEach { (tab, title) ->
                                        val isSelected = uiState.selectedTab == tab
                                        Tab(
                                            selected = isSelected,
                                            onClick = { onSelectTab(tab) },
                                            text = {
                                                Text(
                                                    text = title,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.onSurface
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                            }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }

                        when (uiState.selectedTab) {
                            ChannelTab.VIDEOS -> {
                                if (details.videos.isEmpty()) {
                                    item(key = "videos_empty", span = { GridItemSpan(maxLineSpan) }) {
                                        EmptyState(
                                            icon = Icons.Outlined.VideoLibrary,
                                            title = stringResource(R.string.no_channel_videos),
                                            description = stringResource(R.string.no_channel_videos_desc),
                                            modifier = Modifier.padding(vertical = 32.dp)
                                        )
                                    }
                                } else {
                                    items(details.videos, key = { "video_${it.id}" }) { video ->
                                        Box(modifier = Modifier.padding(bottom = 4.dp)) {
                                            VideoItemRow(
                                                video = video,
                                                isDownloaded = downloadedIds.contains(video.id),
                                                isFavorite = favoriteIds.contains(video.id),
                                                isSaved = savedVideoIds.contains(video.id),
                                                onFavoriteClick = { onFavoriteClick(video) },
                                                onDownloadClick = { onDownloadClick(video) },
                                                onAddToPlaylistClick = { onAddToPlaylistClick(video) },
                                                onClick = { onVideoClick(video) }
                                            )
                                        }
                                    }

                                    if (details.nextVideosPage != null) {
                                        item(key = "videos_loading_more", span = { GridItemSpan(maxLineSpan) }) {
                                            ChannelTabLoadingFooter()
                                        }
                                    }
                                }
                            }

                            ChannelTab.SHORTS -> {
                                val shortsFeed = uiState.shortsFeed
                                when {
                                    shortsFeed.isLoading && shortsFeed.items.isEmpty() -> {
                                        item(key = "shorts_loading", span = { GridItemSpan(maxLineSpan) }) {
                                            ChannelTabLoadingFooter()
                                        }
                                    }
                                    shortsFeed.error != null && shortsFeed.items.isEmpty() -> {
                                        item(key = "shorts_error", span = { GridItemSpan(maxLineSpan) }) {
                                            EmptyState(
                                                icon = if (shortsFeed.error.isNetworkRelated) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                                                title = shortsFeed.error.getTitle(),
                                                description = shortsFeed.error.getMessage(),
                                                actionText = stringResource(R.string.retry),
                                                onActionClick = { onRetryTab(ChannelTab.SHORTS) },
                                                modifier = Modifier.padding(vertical = 32.dp)
                                            )
                                        }
                                    }
                                    shortsFeed.items.isEmpty() -> {
                                        item(key = "shorts_empty", span = { GridItemSpan(maxLineSpan) }) {
                                            EmptyState(
                                                icon = Icons.Default.PlayCircleOutline,
                                                title = stringResource(R.string.no_channel_shorts),
                                                description = stringResource(R.string.no_channel_shorts_desc),
                                                modifier = Modifier.padding(vertical = 32.dp)
                                            )
                                        }
                                    }
                                    else -> {
                                        items(shortsFeed.items, key = { "short_${it.id}" }) { short ->
                                            Box(modifier = Modifier.padding(4.dp)) {
                                                ChannelShortGridCard(
                                                    short = short,
                                                    isSaved = savedVideoIds.contains(short.id),
                                                    onClick = { onShortClick(short, shortsFeed.items) },
                                                    onAddToPlaylistClick = { onAddToPlaylistClick(short) }
                                                )
                                            }
                                        }

                                        if (shortsFeed.nextPage != null || shortsFeed.isLoadingMore) {
                                            item(key = "shorts_loading_more", span = { GridItemSpan(maxLineSpan) }) {
                                                ChannelTabLoadingFooter()
                                            }
                                        }
                                    }
                                }
                            }

                            ChannelTab.PLAYLISTS -> {
                                val playlistsFeed = uiState.playlistsFeed
                                if (playlistsFeed.items.isEmpty()) {
                                    item(key = "playlists_empty", span = { GridItemSpan(maxLineSpan) }) {
                                        EmptyState(
                                            icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                                            title = stringResource(R.string.no_channel_playlists),
                                            description = stringResource(R.string.no_channel_playlists_desc),
                                            modifier = Modifier.padding(vertical = 32.dp)
                                        )
                                    }
                                } else {
                                    items(playlistsFeed.items, key = { "playlist_${it.id}" }) { playlist ->
                                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                            ModernPlaylistItem(
                                                playlist = playlist,
                                                onClick = { onPlaylistClick(playlist.id) }
                                            )
                                        }
                                    }

                                    if (playlistsFeed.nextPage != null || playlistsFeed.isLoadingMore) {
                                        item(key = "playlists_loading_more", span = { GridItemSpan(maxLineSpan) }) {
                                            ChannelTabLoadingFooter()
                                        }
                                    }
                                }
                            }

                            ChannelTab.POSTS -> {
                                val postsFeed = uiState.postsFeed
                                when {
                                    postsFeed.isLoading && postsFeed.items.isEmpty() -> {
                                        item(key = "posts_loading", span = { GridItemSpan(maxLineSpan) }) {
                                            ChannelTabLoadingFooter()
                                        }
                                    }
                                    postsFeed.error != null && postsFeed.items.isEmpty() -> {
                                        item(key = "posts_error", span = { GridItemSpan(maxLineSpan) }) {
                                            EmptyState(
                                                icon = if (postsFeed.error.isNetworkRelated) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                                                title = postsFeed.error.getTitle(),
                                                description = postsFeed.error.getMessage(),
                                                actionText = stringResource(R.string.retry),
                                                onActionClick = { onRetryTab(ChannelTab.POSTS) },
                                                modifier = Modifier.padding(vertical = 32.dp)
                                            )
                                        }
                                    }
                                    postsFeed.items.isEmpty() -> {
                                        item(key = "posts_empty", span = { GridItemSpan(maxLineSpan) }) {
                                            EmptyState(
                                                icon = Icons.Outlined.Forum,
                                                title = stringResource(R.string.no_channel_posts),
                                                description = stringResource(R.string.no_channel_posts_desc),
                                                modifier = Modifier.padding(vertical = 32.dp)
                                            )
                                        }
                                    }
                                    else -> {
                                        items(postsFeed.items, key = { "post_${it.id}" }) { post ->
                                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                                ChannelPostCard(
                                                    post = post,
                                                    onVideoClick = onVideoClick,
                                                    onShortClick = { short -> onShortClick(short, listOf(short)) },
                                                    onPlaylistClick = onPlaylistClick,
                                                    onImageClick = { urls, index ->
                                                        lightboxImages = urls to index
                                                    }
                                                )
                                            }
                                        }

                                        if (postsFeed.nextPage != null || postsFeed.isLoadingMore) {
                                            item(key = "posts_loading_more", span = { GridItemSpan(maxLineSpan) }) {
                                                ChannelTabLoadingFooter()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                is ChannelUiState.Error -> {
                    val isOfflineError = uiState.error is PlayTubeError.Network
                    val isNetworkError = uiState.error.isNetworkRelated
                    EmptyState(
                        icon = if (isNetworkError) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                        title = uiState.error.getTitle(),
                        description = if (isOfflineError) "Check your connection and try again, or watch your saved downloads." else uiState.error.getMessage(),
                        actionText = if (uiState.error.isRetryable) stringResource(R.string.retry) else null,
                        onActionClick = if (uiState.error.isRetryable) ({ onLoadChannel(channelUrl) }) else null,
                        secondaryActionText = if (isOfflineError) "Downloads" else null,
                        onSecondaryActionClick = if (isOfflineError) onNavigateToDownloads else null,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            // Fullscreen Post Image Dialog
            lightboxImages?.let { (urls, initialIndex) ->
                FullscreenPostImageDialog(
                    urls = urls,
                    initialIndex = initialIndex,
                    onDismiss = { lightboxImages = null }
                )
            }

            // Download Dialogs
            when (val currentDownloadState = downloadState) {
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
                        videoStreams = currentDownloadState.bundle.videoStreams,
                        audioStreams = currentDownloadState.bundle.audioStreams,
                        subtitles = currentDownloadState.bundle.subtitles,
                        onDismiss = { onDismissDownload() },
                        onDownload = { stream, downloadSubtitles ->
                            onDownloadConfirm(
                                currentDownloadState.video,
                                currentDownloadState.bundle,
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
        }
    }
}

@Composable
private fun ChannelTabLoadingFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            strokeWidth = 3.dp
        )
    }
}

@Composable
fun ModernPlaylistItem(
    playlist: PlaylistItem,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(140.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                ThumbnailImage(
                    videoId = "",
                    thumbnailUrl = playlist.thumbnailUrl,
                    quality = ThumbnailQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
                // Playlist Overlay
                Surface(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.35f)
                        .align(Alignment.CenterEnd),
                    color = Color.Black.copy(alpha = 0.7f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${playlist.streamCount} videos",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
