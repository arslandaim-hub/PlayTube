/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.shimmerEffect
import com.arslandaim.playtube.utils.VideoUtils

/**
 * YouTube-style Home screen Shorts shelf showing 4 vertical 9:16 cards at once
 * (2x2 grid on phones, 1x4 row on tablets/wide screens).
 */
@Composable
fun HomeShortsShelf(
    shorts: List<VideoItem>,
    savedVideoIds: Set<String>,
    onShortClick: (VideoItem) -> Unit,
    onSeeAllClick: () -> Unit,
    onNotInterestedClick: (VideoItem) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    onBlockChannelClick: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleShorts = remember(shorts) { shorts.take(4) }
    if (visibleShorts.isEmpty()) return

    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600
    val columnsPerRow = if (isWideScreen) 4 else 2
    val rows = remember(visibleShorts, columnsPerRow) { visibleShorts.chunked(columnsPerRow) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp)
    ) {
        // Shelf Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onSeeAllClick)
                    .padding(vertical = 2.dp, horizontal = 2.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_shorts_filled),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.shorts),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.2).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .clickable(onClick = onSeeAllClick)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.see_all),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // 2x2 Grid (phones) or 1x4 Row (tablets) — 4 vertical cards visible at once
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { short ->
                        key(short.id) {
                            HomeShortCard(
                                video = short,
                                isSaved = short.id in savedVideoIds,
                                onClick = { onShortClick(short) },
                                onNotInterestedClick = { onNotInterestedClick(short) },
                                onAddToPlaylistClick = { onAddToPlaylistClick(short) },
                                onChannelClick = short.uploaderUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                    { onChannelClick(url) }
                                },
                                onBlockChannelClick = { onBlockChannelClick(short) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    // Keep card widths locked to proper column proportions if fewer than columnsPerRow remain
                    repeat(columnsPerRow - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun HomeShortCard(
    video: VideoItem,
    isSaved: Boolean,
    onClick: () -> Unit,
    onNotInterestedClick: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onChannelClick: (() -> Unit)?,
    onBlockChannelClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        label = "ShortCardScale"
    )

    Box(
        modifier = modifier
            .aspectRatio(9f / 16f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF141414))
            .border(
                border = BorderStroke(
                    width = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                ),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
    ) {
        ShortVerticalThumbnail(
            videoId = video.id,
            thumbnailUrl = video.thumbnailUrl,
            modifier = Modifier.fillMaxSize()
        )

        // Subtle top scrim so the overflow menu stays legible over bright backgrounds
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                    )
                )
        )

        // Bottom gradient scrim for title & view count contrast
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.48f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.55f),
                            Color.Black.copy(alpha = 0.88f)
                        )
                    )
                )
        )

        // Top-right overflow menu
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
        ) {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.more),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.share)) },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Share, contentDescription = null)
                    },
                    onClick = {
                        showMenu = false
                        val url = "https://www.youtube.com/shorts/${video.id}"
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            putExtra(Intent.EXTRA_TEXT, "${video.title}\n\n$url")
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, null))
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (isSaved) stringResource(R.string.saved) else "Add to Local Playlist") },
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
                if (onChannelClick != null) {
                    DropdownMenuItem(
                        text = { Text("Go to Channel") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.Person, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            onChannelClick()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.not_interested)) },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Block, contentDescription = null)
                    },
                    onClick = {
                        showMenu = false
                        onNotInterestedClick()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Block Channel") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.PersonOff, contentDescription = null)
                    },
                    onClick = {
                        showMenu = false
                        onBlockChannelClick()
                    }
                )
            }
        }

        // Bottom title & views overlay
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.75f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 4f
                    )
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val hideViewCounts = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideViewCounts
            val subtitleText = remember(video.viewCount, video.uploaderName, hideViewCounts) {
                when {
                    !hideViewCounts && video.viewCount > 0L -> "${VideoUtils.formatViewCount(video.viewCount)} views"
                    video.uploaderName.isNotBlank() -> video.uploaderName
                    else -> ""
                }
            }
            if (subtitleText.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.75f),
                            offset = Offset(0f, 1f),
                            blurRadius = 3f
                        )
                    ),
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Vertical 9:16 thumbnail loader for Shorts cards.
 * Prefers native vertical YouTube Shorts cover art (`oardefault.jpg` / `oar2` / `frame0`)
 * before falling back to cropped 16:9 endpoints, preventing letterbox black bars.
 */
@Composable
private fun ShortVerticalThumbnail(
    videoId: String,
    thumbnailUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val sourceUrls = remember(videoId, thumbnailUrl) {
        val trimmedUrl = thumbnailUrl.trim()
        val isNativeVertical = trimmedUrl.contains("oar", ignoreCase = true) ||
            trimmedUrl.contains("frame0", ignoreCase = true) ||
            trimmedUrl.contains("hq2", ignoreCase = true)

        buildList {
            if (isNativeVertical && trimmedUrl.isNotBlank()) {
                add(trimmedUrl)
            }
            if (videoId.length == 11) {
                add(VideoUtils.getShortVerticalThumbnailUrl(videoId))
            }
            if (!isNativeVertical && trimmedUrl.isNotBlank()) {
                add(trimmedUrl)
            }
            if (videoId.length == 11) {
                add(VideoUtils.getHq720ThumbnailUrl(videoId))
                add(VideoUtils.getHighResThumbnail(videoId))
            }
        }.distinct()
    }

    var currentUrlIndex by remember(videoId, thumbnailUrl) { mutableIntStateOf(0) }
    var isLoaded by remember(videoId, thumbnailUrl) { mutableStateOf(false) }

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

        val currentUrl = sourceUrls.getOrNull(currentUrlIndex)
        if (currentUrl != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(currentUrl)
                    .size(width, height)
                    .precision(Precision.INEXACT)
                    .allowHardware(true)
                    .build(),
                onSuccess = { isLoaded = true },
                onError = {
                    if (currentUrlIndex < sourceUrls.lastIndex) {
                        currentUrlIndex++
                    } else {
                        isLoaded = true
                    }
                },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High
            )
        }
    }
}

/**
 * Shimmer skeleton matching the exact 4-card HomeShortsShelf layout during initial load.
 */
@Composable
fun HomeShortsShelfSkeleton(
    modifier: Modifier = Modifier
) {
    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600
    val columnsPerRow = if (isWideScreen) 4 else 2
    val rowCount = if (isWideScreen) 1 else 2

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .shimmerEffect()
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .shimmerEffect()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            repeat(rowCount) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    repeat(columnsPerRow) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(9f / 16f)
                                .clip(RoundedCornerShape(14.dp))
                                .shimmerEffect()
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
    }
}
