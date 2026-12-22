/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.components
import android.content.Intent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.arslandaim.playtube.ui.theme.ButtonShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.PlaylistItem
import androidx.compose.ui.platform.LocalContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import com.arslandaim.playtube.utils.VideoUtils
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.ui.components.player.InlineVideoPlayerView
import android.content.res.Configuration
import androidx.annotation.OptIn
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import coil3.size.Precision
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

@Stable
class InlinePlaybackBinding(
    val isAllowed: StateFlow<Boolean>,
    val activeVideoId: StateFlow<String?>,
    val isFirstFrameRendered: StateFlow<Boolean>,
    val isPlaying: StateFlow<Boolean>,
    val isMuted: StateFlow<Boolean>,
    val hasSubtitles: StateFlow<Boolean>,
    val isSubtitlesEnabled: StateFlow<Boolean>,
    val activeSubtitleText: StateFlow<String?>,
    val progress: StateFlow<Float>,
    val bufferedProgress: StateFlow<Float>,
    val positionMs: StateFlow<Long>,
    val durationMs: StateFlow<Long>,
    val playerProvider: () -> Player?,
    val onCandidateChanged: (VideoItem?) -> Unit,
    val onToggleMute: () -> Unit,
    val onToggleSubtitles: () -> Unit,
    val onSeekToFraction: (Float) -> Unit,
    val onViewportVideoIdsChanged: ((List<String>) -> Unit)? = null
)

private data class InlineViewportSnapshot(
    val isScrolling: Boolean,
    val candidateId: String?,
    val isActiveStillVisible: Boolean,
    val hasLayout: Boolean
)

enum class ThumbnailQuality {
    Low, Medium, High, Ultra
}

@Composable
fun ThumbnailImage(
    videoId: String,
    thumbnailUrl: String,
    modifier: Modifier = Modifier,
    quality: ThumbnailQuality = ThumbnailQuality.Medium,
    contentScale: ContentScale = ContentScale.Crop,
    filterQuality: FilterQuality = FilterQuality.High
) {
    val context = LocalContext.current

    val effectiveId = remember(videoId, thumbnailUrl) {
        val extractedId = if (thumbnailUrl.contains("ytimg.com") || thumbnailUrl.contains("youtube.com")) {
            VideoUtils.extractVideoId(thumbnailUrl)
        } else null
        videoId.ifBlank { extractedId ?: "" }
    }

    // Structured fallback chain based on requested quality
    val sourceUrls = remember(videoId, thumbnailUrl, quality, effectiveId) {
        if (effectiveId.isBlank()) {
            listOf(thumbnailUrl)
        } else {
            when (quality) {
                ThumbnailQuality.Ultra -> listOf(
                    VideoUtils.getMaxResThumbnail(effectiveId),
                    VideoUtils.getHq720ThumbnailUrl(effectiveId),
                    VideoUtils.getSdResThumbnailUrl(effectiveId),
                    VideoUtils.getHighResThumbnail(effectiveId)
                )
                ThumbnailQuality.High -> listOf(
                    VideoUtils.getMaxResThumbnail(effectiveId),
                    VideoUtils.getHq720ThumbnailUrl(effectiveId),
                    VideoUtils.getSdResThumbnailUrl(effectiveId),
                    VideoUtils.getHighResThumbnail(effectiveId)
                )
                ThumbnailQuality.Medium -> listOf(
                    VideoUtils.getSdResThumbnailUrl(effectiveId),
                    VideoUtils.getHighResThumbnail(effectiveId),
                    VideoUtils.getMediumResThumbnail(effectiveId)
                )
                ThumbnailQuality.Low -> listOf(
                    VideoUtils.getMediumResThumbnail(effectiveId),
                    VideoUtils.getLowResThumbnail(effectiveId)
                )
            }
        }
    }
    
    var currentUrlIndex by remember(videoId, thumbnailUrl, quality) { mutableIntStateOf(0) }
    var isLoaded by remember(videoId, thumbnailUrl, quality) { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight

        if (!isLoaded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .shimmerEffect()
            )
        }

        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(sourceUrls.getOrNull(currentUrlIndex))
                .size(width, height)
                .precision(coil3.size.Precision.INEXACT)
                .allowHardware(true)
                .build(),
            onSuccess = {
                isLoaded = true
            },
            onError = {
                if (currentUrlIndex < sourceUrls.size - 1) {
                    currentUrlIndex++
                } else {
                    isLoaded = true
                }
            },
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = contentScale,
            filterQuality = filterQuality
        )
    }
}

@Composable
fun PremiumChannelCard(
    channel: SearchItem.Channel,
    onToggleSubscription: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = channel.thumbnailUrl,
            contentDescription = null,
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape),
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Medium
        )
        
        Spacer(modifier = Modifier.width(16.dp))
        
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            
            val hideSubscribers = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideSubscriberCounts
            if (!hideSubscribers && channel.subscriberCount != null && channel.subscriberCount >= 0) {
                Text(
                    text = stringResource(R.string.subscribers_count, VideoUtils.formatNumber(channel.subscriberCount)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            channel.description?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        
        if (channel.isSubscribed) {
            FilledTonalButton(
                onClick = onToggleSubscription,
                shape = ButtonShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp)
            ) {
                Text(
                    text = stringResource(R.string.subscribed),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        } else {
            Button(
                onClick = onToggleSubscription,
                shape = ButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp)
            ) {
                Text(
                    text = stringResource(R.string.subscribe),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun PremiumPlaylistCard(
    playlist: PlaylistItem,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(bottom = 12.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            // Stack Effect Layer 1 (Bottom)
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .fillMaxHeight(0.85f)
                    .align(Alignment.TopCenter)
                    .offset(y = 8.dp)
                    .graphicsLayer { alpha = 0.4f },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 2.dp
            ) {}

            // Stack Effect Layer 2 (Middle)
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.92f)
                    .align(Alignment.TopCenter)
                    .offset(y = 4.dp)
                    .graphicsLayer { alpha = 0.7f },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 4.dp
            ) {}

        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp)),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            ThumbnailImage(
                videoId = "",
                thumbnailUrl = playlist.thumbnailUrl,
                quality = ThumbnailQuality.High,
                modifier = Modifier.fillMaxSize()
            )
            
            // Right Side Overlay (Playlist Info)
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(100.dp)
                    .align(Alignment.CenterEnd),
                color = Color.Black.copy(alpha = 0.7f)
            ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlaylistPlay,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = playlist.streamCount.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.videos).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Playlist Icon Placeholder
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.LibraryMusic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            
            Spacer(modifier = Modifier.width(12.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 22.sp
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                
                Spacer(modifier = Modifier.height(4.dp))
                
                Text(
                    text = "${playlist.uploaderName} • Playlist",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun VideoList(
    videos: List<VideoItem>,
    downloadedIds: Set<String> = emptySet(),
    favoriteIds: Set<String> = emptySet(),
    savedVideoIds: Set<String> = emptySet(),
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: ((String) -> Unit)? = null,
    onFavoriteClick: ((VideoItem) -> Unit)? = null,
    onNotInterestedClick: ((VideoItem) -> Unit)? = null,
    onBlockChannelClick: ((VideoItem) -> Unit)? = null,
    onDownloadClick: ((VideoItem) -> Unit)? = null,
    onAddToPlaylistClick: ((VideoItem) -> Unit)? = null,
    onRemoveFromPlaylistClick: ((VideoItem) -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
    isLoadingMore: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    interleavedSlots: Map<Int, @Composable () -> Unit> = emptyMap(),
    inlinePlayback: InlinePlaybackBinding? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = 100.dp)
) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp
    val columns = Constants.calculateGridColumns(screenWidth)

    val activeInlineVideoId = if (inlinePlayback != null) {
        inlinePlayback.activeVideoId.collectAsStateWithLifecycle().value
    } else null
    val isInlineAllowed = if (inlinePlayback != null) {
        inlinePlayback.isAllowed.collectAsStateWithLifecycle().value
    } else false

    val videoById = remember(videos) { videos.associateBy { it.id } }
    val latestVideoById by rememberUpdatedState(videoById)

    // Align interleaved full-width slots to row boundaries on multi-column grids to avoid orphan gaps
    val alignedSlots = remember(interleavedSlots, columns, videos.size) {
        if (interleavedSlots.isEmpty()) {
            emptyList()
        } else {
            val grouped = linkedMapOf<Int, MutableList<Pair<Int, @Composable () -> Unit>>>()
            interleavedSlots.entries.sortedBy { it.key }.forEach { (rawPos, slotContent) ->
                val clamped = rawPos.coerceIn(0, videos.size)
                val boundary = if (clamped == 0 || clamped == videos.size || columns <= 1) {
                    clamped
                } else {
                    val rem = clamped % columns
                    if (rem == 0) clamped else (clamped + (columns - rem)).coerceAtMost(videos.size)
                }
                grouped.getOrPut(boundary) { mutableListOf() }.add(rawPos to slotContent)
            }
            grouped.entries.sortedBy { it.key }.map { it.key to it.value }
        }
    }

    if (columns > 1) {
        val gridState = rememberLazyGridState()
        InfiniteScrollGridEffect(
            gridState = gridState,
            enabled = onLoadMore != null && videos.isNotEmpty() && !isLoadingMore,
            onLoadMore = { onLoadMore?.invoke() }
        )
        InlineScrollGridObserver(
            gridState = gridState,
            videos = videos,
            videoByIdProvider = { latestVideoById },
            isInlineAllowed = isInlineAllowed,
            inlinePlayback = inlinePlayback
        )

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (header != null) {
                item(span = { GridItemSpan(columns) }) {
                    header()
                }
            }

            var cursor = 0
            alignedSlots.forEach { (boundary, slotsAtBoundary) ->
                if (boundary > cursor) {
                    val segment = videos.subList(cursor, boundary)
                    items(
                        items = segment,
                        key = { video -> video.id },
                        contentType = { "video" }
                    ) { video ->
                        VideoListItemWrapper(
                            video = video,
                            downloadedIds = downloadedIds,
                            favoriteIds = favoriteIds,
                            savedVideoIds = savedVideoIds,
                            inlinePlayback = if (activeInlineVideoId == video.id) inlinePlayback else null,
                            onVideoClick = onVideoClick,
                            onChannelClick = onChannelClick,
                            onFavoriteClick = onFavoriteClick,
                            onNotInterestedClick = onNotInterestedClick,
                            onBlockChannelClick = onBlockChannelClick,
                            onDownloadClick = onDownloadClick,
                            onAddToPlaylistClick = onAddToPlaylistClick,
                            onRemoveFromPlaylistClick = onRemoveFromPlaylistClick
                        )
                    }
                    cursor = boundary
                }
                slotsAtBoundary.forEach { (rawPos, slotContent) ->
                    item(
                        key = "interleaved_slot_$rawPos",
                        contentType = "interleaved_slot",
                        span = { GridItemSpan(columns) }
                    ) {
                        slotContent()
                    }
                }
            }

            if (cursor < videos.size) {
                val remaining = videos.subList(cursor, videos.size)
                items(
                    items = remaining,
                    key = { video -> video.id },
                    contentType = { "video" }
                ) { video ->
                    VideoListItemWrapper(
                        video = video,
                        downloadedIds = downloadedIds,
                        favoriteIds = favoriteIds,
                        savedVideoIds = savedVideoIds,
                        inlinePlayback = if (activeInlineVideoId == video.id) inlinePlayback else null,
                        onVideoClick = onVideoClick,
                        onChannelClick = onChannelClick,
                        onFavoriteClick = onFavoriteClick,
                        onNotInterestedClick = onNotInterestedClick,
                        onBlockChannelClick = onBlockChannelClick,
                        onDownloadClick = onDownloadClick,
                        onAddToPlaylistClick = onAddToPlaylistClick,
                        onRemoveFromPlaylistClick = onRemoveFromPlaylistClick
                    )
                }
            }
            
            if (isLoadingMore) {
                item(span = { GridItemSpan(columns) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    }
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        InfiniteScrollEffect(
            listState = listState,
            enabled = onLoadMore != null && videos.isNotEmpty() && !isLoadingMore,
            onLoadMore = { onLoadMore?.invoke() }
        )
        InlineScrollListObserver(
            listState = listState,
            videos = videos,
            videoByIdProvider = { latestVideoById },
            isInlineAllowed = isInlineAllowed,
            inlinePlayback = inlinePlayback
        )

        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (header != null) {
                item {
                    header()
                }
            }

            var cursor = 0
            alignedSlots.forEach { (boundary, slotsAtBoundary) ->
                if (boundary > cursor) {
                    val segment = videos.subList(cursor, boundary)
                    items(
                        items = segment,
                        key = { video -> video.id },
                        contentType = { "video" }
                    ) { video ->
                        VideoListItemWrapper(
                            video = video,
                            downloadedIds = downloadedIds,
                            favoriteIds = favoriteIds,
                            savedVideoIds = savedVideoIds,
                            inlinePlayback = if (activeInlineVideoId == video.id) inlinePlayback else null,
                            onVideoClick = onVideoClick,
                            onChannelClick = onChannelClick,
                            onFavoriteClick = onFavoriteClick,
                            onNotInterestedClick = onNotInterestedClick,
                            onBlockChannelClick = onBlockChannelClick,
                            onDownloadClick = onDownloadClick,
                            onAddToPlaylistClick = onAddToPlaylistClick,
                            onRemoveFromPlaylistClick = onRemoveFromPlaylistClick
                        )
                    }
                    cursor = boundary
                }
                slotsAtBoundary.forEach { (rawPos, slotContent) ->
                    item(
                        key = "interleaved_slot_$rawPos",
                        contentType = "interleaved_slot"
                    ) {
                        slotContent()
                    }
                }
            }

            if (cursor < videos.size) {
                val remaining = videos.subList(cursor, videos.size)
                items(
                    items = remaining,
                    key = { video -> video.id },
                    contentType = { "video" }
                ) { video ->
                    VideoListItemWrapper(
                        video = video,
                        downloadedIds = downloadedIds,
                        favoriteIds = favoriteIds,
                        savedVideoIds = savedVideoIds,
                        inlinePlayback = if (activeInlineVideoId == video.id) inlinePlayback else null,
                        onVideoClick = onVideoClick,
                        onChannelClick = onChannelClick,
                        onFavoriteClick = onFavoriteClick,
                        onNotInterestedClick = onNotInterestedClick,
                        onBlockChannelClick = onBlockChannelClick,
                        onDownloadClick = onDownloadClick,
                        onAddToPlaylistClick = onAddToPlaylistClick,
                        onRemoveFromPlaylistClick = onRemoveFromPlaylistClick
                    )
                }
            }

            if (isLoadingMore) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineScrollListObserver(
    listState: androidx.compose.foundation.lazy.LazyListState,
    videos: List<VideoItem>,
    videoByIdProvider: () -> Map<String, VideoItem>,
    isInlineAllowed: Boolean,
    inlinePlayback: InlinePlaybackBinding?
) {
    if (inlinePlayback == null) return
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(listState, videos, inlinePlayback) {
        if (videos.isEmpty() || inlinePlayback.onViewportVideoIdsChanged == null) return@LaunchedEffect
        snapshotFlow {
            val map = videoByIdProvider()
            listState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> (info.key as? String)?.takeIf { map.containsKey(it) } }
                .take(3)
        }
            .distinctUntilChanged()
            .collect { visibleIds ->
                if (visibleIds.isNotEmpty()) {
                    inlinePlayback.onViewportVideoIdsChanged.invoke(visibleIds)
                }
            }
    }

    LaunchedEffect(listState, videos, isInlineAllowed, inlinePlayback, lifecycleOwner) {
        if (!isInlineAllowed || videos.isEmpty()) {
            inlinePlayback.onCandidateChanged(null)
            return@LaunchedEffect
        }

        snapshotFlow {
            val map = videoByIdProvider()
            val currentActiveId = inlinePlayback.activeVideoId.value
            val layoutInfo = listState.layoutInfo
            val viewportStart = layoutInfo.viewportStartOffset
            val viewportEnd = layoutInfo.viewportEndOffset
            val viewportHeight = (viewportEnd - viewportStart).coerceAtLeast(1)
            val focusLine = viewportStart + viewportHeight * 0.42f

            var bestId: String? = null
            var bestDistance = Float.MAX_VALUE
            var activeStillVisible = false

            for (item in layoutInfo.visibleItemsInfo) {
                val id = item.key as? String ?: continue
                if (!map.containsKey(id)) continue
                val itemStart = item.offset
                val itemEnd = item.offset + item.size
                val visibleStart = maxOf(itemStart, viewportStart)
                val visibleEnd = minOf(itemEnd, viewportEnd)
                val visiblePx = (visibleEnd - visibleStart).coerceAtLeast(0)
                val visibleFraction = if (item.size > 0) visiblePx.toFloat() / item.size.toFloat() else 0f

                if (id == currentActiveId && visibleFraction >= 0.50f) {
                    activeStillVisible = true
                }

                if (visibleFraction >= 0.70f) {
                    val thumbCenter = itemStart + item.size * 0.38f
                    val dist = abs(thumbCenter - focusLine)
                    if (dist < bestDistance) {
                        bestDistance = dist
                        bestId = id
                    }
                }
            }

            InlineViewportSnapshot(
                isScrolling = listState.isScrollInProgress,
                candidateId = bestId,
                isActiveStillVisible = activeStillVisible,
                hasLayout = layoutInfo.visibleItemsInfo.isNotEmpty()
            )
        }
            .distinctUntilChanged()
            .collectLatest { snap ->
                if (!snap.hasLayout) return@collectLatest
                if (inlinePlayback.activeVideoId.value != null && !snap.isActiveStillVisible) {
                    inlinePlayback.onCandidateChanged(null)
                }
                if (!snap.isScrolling) {
                    val candidateId = snap.candidateId
                    if (candidateId == null) {
                        inlinePlayback.onCandidateChanged(null)
                    } else if (candidateId != inlinePlayback.activeVideoId.value) {
                        delay(420L)
                        if (
                            inlinePlayback.isAllowed.value &&
                            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        ) {
                            inlinePlayback.onCandidateChanged(videoByIdProvider()[candidateId])
                        }
                    }
                }
            }
    }
}

@Composable
private fun InlineScrollGridObserver(
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    videos: List<VideoItem>,
    videoByIdProvider: () -> Map<String, VideoItem>,
    isInlineAllowed: Boolean,
    inlinePlayback: InlinePlaybackBinding?
) {
    if (inlinePlayback == null) return
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(gridState, videos, inlinePlayback) {
        if (videos.isEmpty() || inlinePlayback.onViewportVideoIdsChanged == null) return@LaunchedEffect
        snapshotFlow {
            val map = videoByIdProvider()
            gridState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> (info.key as? String)?.takeIf { map.containsKey(it) } }
                .take(4)
        }
            .distinctUntilChanged()
            .collect { visibleIds ->
                if (visibleIds.isNotEmpty()) {
                    inlinePlayback.onViewportVideoIdsChanged.invoke(visibleIds)
                }
            }
    }

    LaunchedEffect(gridState, videos, isInlineAllowed, inlinePlayback, lifecycleOwner) {
        if (!isInlineAllowed || videos.isEmpty()) {
            inlinePlayback.onCandidateChanged(null)
            return@LaunchedEffect
        }

        snapshotFlow {
            val map = videoByIdProvider()
            val currentActiveId = inlinePlayback.activeVideoId.value
            val layoutInfo = gridState.layoutInfo
            val viewportStart = layoutInfo.viewportStartOffset
            val viewportEnd = layoutInfo.viewportEndOffset
            val viewportHeight = (viewportEnd - viewportStart).coerceAtLeast(1)
            val focusLine = viewportStart + viewportHeight * 0.42f

            var bestId: String? = null
            var bestDistance = Float.MAX_VALUE
            var activeStillVisible = false

            for (item in layoutInfo.visibleItemsInfo) {
                val id = item.key as? String ?: continue
                if (!map.containsKey(id)) continue
                val itemStart = item.offset.y
                val itemHeight = item.size.height
                val itemEnd = itemStart + itemHeight
                val visibleStart = maxOf(itemStart, viewportStart)
                val visibleEnd = minOf(itemEnd, viewportEnd)
                val visiblePx = (visibleEnd - visibleStart).coerceAtLeast(0)
                val visibleFraction = if (itemHeight > 0) visiblePx.toFloat() / itemHeight.toFloat() else 0f

                if (id == currentActiveId && visibleFraction >= 0.50f) {
                    activeStillVisible = true
                }

                if (visibleFraction >= 0.70f) {
                    val thumbCenter = itemStart + itemHeight * 0.38f
                    val dist = abs(thumbCenter - focusLine)
                    if (dist < bestDistance) {
                        bestDistance = dist
                        bestId = id
                    }
                }
            }

            InlineViewportSnapshot(
                isScrolling = gridState.isScrollInProgress,
                candidateId = bestId,
                isActiveStillVisible = activeStillVisible,
                hasLayout = layoutInfo.visibleItemsInfo.isNotEmpty()
            )
        }
            .distinctUntilChanged()
            .collectLatest { snap ->
                if (!snap.hasLayout) return@collectLatest
                if (inlinePlayback.activeVideoId.value != null && !snap.isActiveStillVisible) {
                    inlinePlayback.onCandidateChanged(null)
                }
                if (!snap.isScrolling) {
                    val candidateId = snap.candidateId
                    if (candidateId == null) {
                        inlinePlayback.onCandidateChanged(null)
                    } else if (candidateId != inlinePlayback.activeVideoId.value) {
                        delay(420L)
                        if (
                            inlinePlayback.isAllowed.value &&
                            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        ) {
                            inlinePlayback.onCandidateChanged(videoByIdProvider()[candidateId])
                        }
                    }
                }
            }
    }
}

@Composable
private fun VideoListItemWrapper(
    video: VideoItem,
    downloadedIds: Set<String>,
    favoriteIds: Set<String>,
    savedVideoIds: Set<String>,
    inlinePlayback: InlinePlaybackBinding?,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: ((String) -> Unit)?,
    onFavoriteClick: ((VideoItem) -> Unit)?,
    onNotInterestedClick: ((VideoItem) -> Unit)?,
    onBlockChannelClick: ((VideoItem) -> Unit)?,
    onDownloadClick: ((VideoItem) -> Unit)?,
    onAddToPlaylistClick: ((VideoItem) -> Unit)?,
    onRemoveFromPlaylistClick: ((VideoItem) -> Unit)?
) {
    val currentOnFavoriteClick = remember(video, onFavoriteClick) {
        if (onFavoriteClick != null) { { onFavoriteClick(video) } } else null
    }
    val currentOnNotInterestedClick = remember(video, onNotInterestedClick) {
        if (onNotInterestedClick != null) { { onNotInterestedClick(video) } } else null
    }
    val currentOnBlockChannelClick = remember(video, onBlockChannelClick) {
        if (onBlockChannelClick != null) { { onBlockChannelClick(video) } } else null
    }
    val currentOnDownloadClick = remember(video, onDownloadClick) {
        if (onDownloadClick != null) { { onDownloadClick(video) } } else null
    }
    val currentOnAddToPlaylistClick = remember(video, onAddToPlaylistClick) {
        if (onAddToPlaylistClick != null) { { onAddToPlaylistClick(video) } } else null
    }
    val currentOnRemoveFromPlaylistClick = remember(video, onRemoveFromPlaylistClick) {
        if (onRemoveFromPlaylistClick != null) { { onRemoveFromPlaylistClick(video) } } else null
    }
    val currentOnChannelClick = remember(video, onChannelClick) {
        if (onChannelClick != null && video.uploaderUrl != null) { { onChannelClick(video.uploaderUrl) } } else null
    }
    val currentOnClick = remember(video, onVideoClick) {
        { onVideoClick(video) }
    }

    VideoItemRow(
        video = video,
        isDownloaded = downloadedIds.contains(video.id),
        isFavorite = favoriteIds.contains(video.id),
        isSaved = savedVideoIds.contains(video.id),
        inlinePlayback = inlinePlayback,
        onFavoriteClick = currentOnFavoriteClick,
        onNotInterestedClick = currentOnNotInterestedClick,
        onBlockChannelClick = currentOnBlockChannelClick,
        onDownloadClick = currentOnDownloadClick,
        onAddToPlaylistClick = currentOnAddToPlaylistClick,
        onRemoveFromPlaylistClick = currentOnRemoveFromPlaylistClick,
        onChannelClick = currentOnChannelClick,
        onClick = currentOnClick
    )
}

@OptIn(UnstableApi::class)
@Composable
fun VideoItemRow(
    video: VideoItem,
    isDownloaded: Boolean = false,
    isFavorite: Boolean = false,
    isSaved: Boolean = false,
    inlinePlayback: InlinePlaybackBinding? = null,
    onFavoriteClick: (() -> Unit)? = null,
    onNotInterestedClick: (() -> Unit)? = null,
    onBlockChannelClick: (() -> Unit)? = null,
    onDownloadClick: (() -> Unit)? = null,
    onAddToPlaylistClick: (() -> Unit)? = null,
    onRemoveFromPlaylistClick: (() -> Unit)? = null,
    onChannelClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.98f else 1f, label = "VideoScale")

    val isInlineActive = inlinePlayback != null
    val isFirstFrameRendered = if (inlinePlayback != null) {
        inlinePlayback.isFirstFrameRendered.collectAsStateWithLifecycle().value
    } else false
    val isInlinePlaying = if (inlinePlayback != null) {
        inlinePlayback.isPlaying.collectAsStateWithLifecycle().value
    } else false
    val isInlineMuted = if (inlinePlayback != null) {
        inlinePlayback.isMuted.collectAsStateWithLifecycle().value
    } else true
    val hasInlineSubtitles = if (inlinePlayback != null) {
        inlinePlayback.hasSubtitles.collectAsStateWithLifecycle().value
    } else false
    val isInlineSubtitlesEnabled = if (inlinePlayback != null) {
        inlinePlayback.isSubtitlesEnabled.collectAsStateWithLifecycle().value
    } else false
    val inlineSubtitleText = if (inlinePlayback != null) {
        inlinePlayback.activeSubtitleText.collectAsStateWithLifecycle().value
    } else null
    val inlineProgress = if (inlinePlayback != null) {
        inlinePlayback.progress.collectAsStateWithLifecycle().value
    } else 0f
    val inlineBufferedProgress = if (inlinePlayback != null) {
        inlinePlayback.bufferedProgress.collectAsStateWithLifecycle().value
    } else 0f
    val inlinePositionMs = if (inlinePlayback != null) {
        inlinePlayback.positionMs.collectAsStateWithLifecycle().value
    } else 0L
    val inlineDurationMs = if (inlinePlayback != null) {
        inlinePlayback.durationMs.collectAsStateWithLifecycle().value
    } else 0L

    val inlineVideoAlpha by animateFloatAsState(
        targetValue = if (isInlineActive && isFirstFrameRendered) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "InlineVideoAlpha"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .border(
                    width = 0.5.dp, 
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), 
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            ThumbnailImage(
                videoId = video.id,
                thumbnailUrl = video.thumbnailUrl,
                quality = ThumbnailQuality.High,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            )

            if (isInlineActive) {
                val activePlayer = inlinePlayback.playerProvider()
                if (activePlayer != null) {
                    InlineVideoPlayerView(
                        player = activePlayer,
                        keepScreenOn = isInlinePlaying,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = inlineVideoAlpha }
                            .background(if (inlineVideoAlpha > 0.01f) Color.Black else Color.Transparent)
                    )
                }
            }

            // Soft Gradient Vignette for high contrast
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                            startY = 120f
                        )
                    )
            )

            // Inline Subtitle Caption Overlay (positioned cleanly near the progress bar)
            androidx.compose.animation.AnimatedVisibility(
                visible = isInlineActive && isFirstFrameRendered && isInlineSubtitlesEnabled && !inlineSubtitleText.isNullOrBlank(),
                enter = fadeIn(animationSpec = tween(120)),
                exit = fadeOut(animationSpec = tween(120)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 12.dp, end = 12.dp, bottom = 22.dp)
            ) {
                val caption = inlineSubtitleText
                if (!caption.isNullOrBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Text(
                            text = caption,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // When subtitles are enabled, place the live timestamp at TopStart so captions
            // can sit snugly above the progress bar without overlapping the timestamp pill.
            if (isInlineActive && isFirstFrameRendered && isInlineSubtitlesEnabled) {
                val effectiveDurationMs = if (inlineDurationMs > 0L) {
                    inlineDurationMs
                } else {
                    video.duration.coerceAtLeast(0L) * 1_000L
                }
                val totalDurationSec = effectiveDurationMs / 1_000L
                if (totalDurationSec > 0L) {
                    val displayPositionSec = inlinePositionMs.coerceAtLeast(0L) / 1_000L
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(4.dp),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 10.dp, start = 10.dp)
                    ) {
                        Text(
                            text = "${VideoUtils.formatDuration(displayPositionSec)} / ${VideoUtils.formatDuration(totalDurationSec)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Flat Subtitles & Mute Action Buttons during active inline playback
            if (isInlineActive && isFirstFrameRendered) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = if (isDownloaded) 44.dp else 10.dp)
                ) {
                    if (hasInlineSubtitles) {
                        Surface(
                            onClick = { inlinePlayback.onToggleSubtitles() },
                            color = if (isInlineSubtitlesEnabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                            } else {
                                Color.Black.copy(alpha = 0.68f)
                            },
                            contentColor = if (isInlineSubtitlesEnabled) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                Color.White
                            },
                            shape = RoundedCornerShape(4.dp),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isInlineSubtitlesEnabled) {
                                        Icons.Default.ClosedCaption
                                    } else {
                                        Icons.Default.ClosedCaptionDisabled
                                    },
                                    contentDescription = if (isInlineSubtitlesEnabled) {
                                        "Disable subtitles"
                                    } else {
                                        "Enable subtitles"
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = { inlinePlayback.onToggleMute() },
                        color = Color.Black.copy(alpha = 0.68f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(4.dp),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isInlineMuted) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                contentDescription = if (isInlineMuted) "Unmute video" else "Mute video",
                                modifier = Modifier.size(18.dp),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
            
            // Static Duration Badge (hidden while interactive inline seek bar + timestamp is active)
            if (!(isInlineActive && isFirstFrameRendered) && video.duration > 0) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(4.dp),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        text = VideoUtils.formatDuration(video.duration),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }

            // Downloaded Tag
            if (isDownloaded) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(bottomStart = 10.dp, topEnd = 14.dp),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Downloaded",
                        modifier = Modifier.padding(8.dp).size(16.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }

            // Interactive Timestamp & Seek Bar during inline playback, or static watch progress bar otherwise
            if (isInlineActive && isFirstFrameRendered) {
                InlineInteractiveSeekBar(
                    videoId = video.id,
                    progress = inlineProgress,
                    bufferedProgress = inlineBufferedProgress,
                    positionMs = inlinePositionMs,
                    durationMs = inlineDurationMs,
                    fallbackDurationSec = video.duration,
                    showBottomTimestamp = !isInlineSubtitlesEnabled,
                    onSeekToFraction = inlinePlayback.onSeekToFraction,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            } else {
                val staticProgress = video.watchProgress ?: 0f
                if (staticProgress > 0.001f) {
                    WatchProgressBar(
                        progress = staticProgress,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Channel Avatar
            Surface(
                modifier = Modifier
                    .size(40.dp)
                    .clickable(
                        enabled = onChannelClick != null,
                        onClick = { onChannelClick?.invoke() }
                    ),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
            ) {
                AsyncImage(
                    model = video.uploaderThumbnailUrl,
                    contentDescription = "Channel Avatar",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    error = null,
                    fallback = null
                )
                
                if (video.uploaderThumbnailUrl == null) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = video.uploaderName.take(1).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.width(14.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Black,
                            lineHeight = 22.sp,
                            letterSpacing = (-0.2).sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    
                    if (onFavoriteClick != null || onDownloadClick != null || onNotInterestedClick != null || onAddToPlaylistClick != null || onRemoveFromPlaylistClick != null) {
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier
                                    .size(24.dp)
                                    .offset(x = 8.dp, y = (-4).dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.share))},
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        val url = "https://www.youtube.com/watch?v=${video.id}"
                                        val sendIntent = Intent().apply {
                                            action = Intent.ACTION_SEND
                                            putExtra(Intent.EXTRA_TEXT, "${video.title}\n\n$url")
                                            type = "text/palin"
                                        }
                                        context.startActivity(Intent.createChooser(sendIntent,null).apply {

                                        })
                                    }

                                )
                                if (onDownloadClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(if (isDownloaded) stringResource(R.string.downloaded) else stringResource(R.string.download)) },
                                        leadingIcon = { 
                                            Icon(
                                                imageVector = if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download, 
                                                contentDescription = null,
                                                tint = if (isDownloaded) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                            ) 
                                        },
                                        onClick = {
                                            showMenu = false
                                            if (!isDownloaded) onDownloadClick()
                                        },
                                        enabled = !isDownloaded
                                    )
                                }
                                if (onFavoriteClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(if (isFavorite) stringResource(R.string.remove_from_favorites) else stringResource(R.string.add_to_favorites)) },
                            leadingIcon = { 
                                Icon(
                                    imageVector = if (isFavorite) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt, 
                                    contentDescription = null,
                                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                ) 
                            },
                                        onClick = {
                                            showMenu = false
                                            onFavoriteClick()
                                        }
                                    )
                                }
                                if (onAddToPlaylistClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(if (isSaved) "Saved" else "Add to Local Playlist") },
                                        leadingIcon = { 
                                            Icon(
                                                imageVector = if (isSaved) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.PlaylistAdd, 
                                                contentDescription = null,
                                                tint = if (isSaved) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                            ) 
                                        },
                                        onClick = {
                                            showMenu = false
                                            onAddToPlaylistClick()
                                        }
                                    )
                                }
                                if (onRemoveFromPlaylistClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("Remove from Playlist") },
                                        leadingIcon = { 
                                            Icon(
                                                imageVector = Icons.Default.PlaylistRemove, 
                                                contentDescription = null
                                            ) 
                                        },
                                        onClick = {
                                            showMenu = false
                                            onRemoveFromPlaylistClick()
                                        }
                                    )
                                }
                                if (onNotInterestedClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("Block Video") },
                                        leadingIcon = { 
                                            Icon(
                                                imageVector = Icons.Default.Block, 
                                                contentDescription = null
                                            ) 
                                        },
                                        onClick = {
                                            showMenu = false
                                            onNotInterestedClick()
                                        }
                                    )
                                }
                                if (onBlockChannelClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("Block Channel") },
                                        leadingIcon = { 
                                            Icon(
                                                imageVector = Icons.Default.PersonOff, 
                                                contentDescription = null
                                            ) 
                                        },
                                        onClick = {
                                            showMenu = false
                                            onBlockChannelClick()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(2.dp))
                
                VideoMetadata(
                    uploaderName = video.uploaderName,
                    viewCount = video.viewCount,
                    uploadDate = video.uploadDate,
                    onChannelClick = if (onChannelClick != null) { { onChannelClick() } } else null
                )
            }
        }
    }
}

@Composable
private fun InlineInteractiveSeekBar(
    videoId: String,
    progress: Float,
    bufferedProgress: Float,
    positionMs: Long,
    durationMs: Long,
    fallbackDurationSec: Long,
    showBottomTimestamp: Boolean = true,
    onSeekToFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentOnSeek by rememberUpdatedState(onSeekToFraction)

    var isScrubbing by remember(videoId) { mutableStateOf(false) }
    var scrubFraction by remember(videoId) { mutableFloatStateOf(0f) }
    var lastLiveSeekMs by remember(videoId) { mutableLongStateOf(0L) }

    val displayFraction = if (isScrubbing) {
        scrubFraction.coerceIn(0f, 1f)
    } else {
        progress.coerceIn(0f, 1f)
    }

    val effectiveDurationMs = if (durationMs > 0L) {
        durationMs
    } else {
        fallbackDurationSec.coerceAtLeast(0L) * 1_000L
    }
    val displayPositionSec = if (isScrubbing && effectiveDurationMs > 0L) {
        ((effectiveDurationMs * displayFraction).toLong()) / 1_000L
    } else {
        (positionMs.coerceAtLeast(0L)) / 1_000L
    }
    val totalDurationSec = effectiveDurationMs / 1_000L

    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) 5.dp else 3.dp,
        animationSpec = tween(durationMillis = 120),
        label = "InlineSeekTrackHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isScrubbing) 6.dp else 4.dp,
        animationSpec = tween(durationMillis = 120),
        label = "InlineSeekThumbRadius"
    )

    val primaryColor = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        if (totalDurationSec > 0L && (showBottomTimestamp || isScrubbing)) {
            Surface(
                color = Color.Black.copy(alpha = if (isScrubbing) 0.84f else 0.68f),
                shape = RoundedCornerShape(4.dp),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.padding(start = 10.dp)
            ) {
                Text(
                    text = "${VideoUtils.formatDuration(displayPositionSec)} / ${VideoUtils.formatDuration(totalDurationSec)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = if (isScrubbing) FontWeight.Bold else FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .padding(horizontal = 10.dp)
                .pointerInput(videoId) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat()
                        if (w > 0f) {
                            val target = (offset.x / w).coerceIn(0f, 1f)
                            scrubFraction = target
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnSeek(target)
                        }
                    }
                }
                .pointerInput(videoId) {
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            val w = size.width.toFloat()
                            if (w > 0f) {
                                isScrubbing = true
                                val initial = (startOffset.x / w).coerceIn(0f, 1f)
                                scrubFraction = initial
                                lastLiveSeekMs = System.currentTimeMillis()
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            val w = size.width.toFloat()
                            if (w > 0f) {
                                change.consume()
                                val next = (change.position.x / w).coerceIn(0f, 1f)
                                scrubFraction = next
                                val now = System.currentTimeMillis()
                                if (now - lastLiveSeekMs >= 90L) {
                                    lastLiveSeekMs = now
                                    currentOnSeek(next)
                                }
                            }
                        },
                        onDragEnd = {
                            if (isScrubbing) {
                                val finalTarget = scrubFraction.coerceIn(0f, 1f)
                                isScrubbing = false
                                currentOnSeek(finalTarget)
                            }
                        },
                        onDragCancel = {
                            isScrubbing = false
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackH = trackHeight.toPx()
                val thumbR = thumbRadius.toPx()
                val centerY = size.height - 9.dp.toPx()
                val topY = centerY - trackH / 2f
                val corner = CornerRadius(trackH / 2f, trackH / 2f)

                // Base unplayed track
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.28f),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width, trackH),
                    cornerRadius = corner
                )

                // Buffered track
                val bufWidth = (size.width * bufferedProgress.coerceIn(0f, 1f)).coerceAtLeast(0f)
                if (bufWidth > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.52f),
                        topLeft = Offset(0f, topY),
                        size = Size(bufWidth, trackH),
                        cornerRadius = corner
                    )
                }

                // Played / active scrub track
                val activeWidth = (size.width * displayFraction).coerceAtLeast(0f)
                if (activeWidth > 0f) {
                    drawRoundRect(
                        color = primaryColor,
                        topLeft = Offset(0f, topY),
                        size = Size(activeWidth, trackH),
                        cornerRadius = corner
                    )
                }

                // Scrubber thumb
                val thumbX = (size.width * displayFraction)
                    .coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR))
                drawCircle(
                    color = primaryColor,
                    radius = thumbR,
                    center = Offset(thumbX, centerY)
                )
            }
        }
    }
}

@Composable
fun WatchProgressBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "WatchProgressAnimation"
    )

    Box(
        modifier = modifier
            .height(3.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedProgress)
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}
