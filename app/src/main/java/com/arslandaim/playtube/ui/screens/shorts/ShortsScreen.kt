/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import coil3.compose.AsyncImage
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.player.VideoPlayerView
import com.arslandaim.playtube.ui.screens.player.PlayerViewModel
import com.arslandaim.playtube.ui.theme.LocalVisualMetrics
import com.arslandaim.playtube.utils.VideoUtils

@OptIn(UnstableApi::class)
@Composable
fun ShortsScreen(
    initialVideoId: String,
    viewModel: ShortsViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    onChannelClick: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val shorts by viewModel.shorts.collectAsStateWithLifecycle()
    val isPlaying by playerViewModel.isPlaying.collectAsStateWithLifecycle()
    val isFavorite by playerViewModel.isFavorite.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val visualMetrics = LocalVisualMetrics.current

    LaunchedEffect(initialVideoId) {
        viewModel.initShorts(initialVideoId)
    }

    // Automatically loop Shorts continuously and clean up on exit
    DisposableEffect(Unit) {
        val originalRepeatMode = playerViewModel.player.repeatMode
        playerViewModel.player.repeatMode = Player.REPEAT_MODE_ONE
        onDispose {
            playerViewModel.player.repeatMode = originalRepeatMode
            playerViewModel.stopPlayback()
            playerViewModel.miniPlayerManager.close()
        }
    }

    if (shorts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { shorts.size }
    )

    // Trigger video playback on page change
    LaunchedEffect(pagerState.currentPage, shorts) {
        if (shorts.isNotEmpty() && pagerState.currentPage in shorts.indices) {
            val target = shorts[pagerState.currentPage]
            playerViewModel.loadVideo(target)

            if (pagerState.currentPage >= shorts.size - 2) {
                viewModel.loadMoreRelated(target.id)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val shortItem = shorts.getOrNull(page)
            if (shortItem != null) {
                ShortPageItem(
                    video = shortItem,
                    isCurrentPage = pagerState.currentPage == page,
                    isPlaying = isPlaying,
                    isFavorite = isFavorite,
                    hideLikes = visualMetrics.hideLikeCounts,
                    player = playerViewModel.player,
                    onTogglePlay = {
                        if (playerViewModel.player.isPlaying) {
                            playerViewModel.player.pause()
                        } else {
                            playerViewModel.player.play()
                        }
                    },
                    onToggleFavorite = { playerViewModel.toggleFavorite() },
                    onShareClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "https://youtube.com/shorts/${shortItem.id}")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Short"))
                    },
                    onChannelClick = {
                        if (!shortItem.uploaderUrl.isNullOrBlank()) {
                            onChannelClick(shortItem.uploaderUrl)
                        }
                    }
                )
            }
        }

        // Top Back Button
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .align(Alignment.TopStart)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = Color.White
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ShortPageItem(
    video: VideoItem,
    isCurrentPage: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    hideLikes: Boolean,
    player: Player,
    onTogglePlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShareClick: () -> Unit,
    onChannelClick: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        if (isCurrentPage) {
            VideoPlayerView(
                player = player,
                modifier = Modifier.fillMaxSize(),
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            )
        } else {
            // Thumbnail preview for non-active pages
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Tap gesture overlay for play/pause without blocking vertical swipes
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onTogglePlay() }
                    )
                }
        )

        // Gradient overlay for contrast
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.3f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.75f)
                        )
                    )
                )
        )

        // Paused Indicator Animation
        AnimatedVisibility(
            visible = isCurrentPage && !isPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.5f),
                shape = CircleShape,
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.size(44.dp)
                    )
                }
            }
        }

        // Bottom Left Info: Channel & Title
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 80.dp, bottom = 90.dp)
        ) {
            if (video.uploaderName.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(onClick = onChannelClick)
                ) {
                    if (!video.uploaderThumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = video.uploaderThumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = video.uploaderName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Text(
                text = video.title,
                color = Color.White.copy(alpha = 0.95f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Bottom Right Actions: Like & Share
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 90.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Like Button
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (isFavorite) Color.Red else Color.White
                    )
                }
                if (!hideLikes && video.viewCount > 0) {
                    Text(
                        text = VideoUtils.formatNumber(video.viewCount),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Share Button
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onShareClick,
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Share",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
