/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewStream
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.media3.common.util.UnstableApi
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.CommentItem
import com.arslandaim.playtube.domain.model.PlaylistDetails
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.ui.components.ThumbnailImage
import com.arslandaim.playtube.ui.components.ThumbnailQuality
import com.arslandaim.playtube.ui.theme.ButtonShape
import com.arslandaim.playtube.ui.theme.ChipShape
import com.arslandaim.playtube.ui.components.VideoItemRow
import com.arslandaim.playtube.ui.components.WatchProgressBar
import com.arslandaim.playtube.utils.VideoUtils

private val DESCRIPTION_HASHTAG_REGEX = Regex("#([A-Za-z0-9_]{2,24})")
private val QUALITY_RESOLUTION_TOKEN_REGEX = Regex("""(\d{3,4}p(?:60|50|48)?)""", RegexOption.IGNORE_CASE)

/**
 * Formats the player quality pill text (e.g., "1080p60 · Auto", "720p · Auto", "1080p", "Local · 1080p").
 */
internal fun formatDisplayQualityLabel(
    preferredQuality: String,
    currentQuality: String?,
    activeStreamQuality: String?,
    statsResolution: String
): String {
    val currentTrimmed = currentQuality?.trim().orEmpty()
    if (currentTrimmed.startsWith("Local", ignoreCase = true)) {
        val inner = currentTrimmed
            .substringAfter("(", "")
            .substringBefore(")")
            .trim()
        return if (inner.isNotEmpty()) "Local · $inner" else "Local"
    }

    if (preferredQuality.equals("Auto", ignoreCase = true)) {
        val heightFromStats = statsResolution.substringAfter('x', "").trim().toIntOrNull()?.takeIf { it > 0 }
        val activeCandidate = (activeStreamQuality ?: currentQuality)?.trim().orEmpty()
        val tokenFromActive = QUALITY_RESOLUTION_TOKEN_REGEX.find(activeCandidate)?.groupValues?.getOrNull(1)
        val activeHeight = VideoUtils.parseResolutionHeight(tokenFromActive ?: activeCandidate).takeIf { it > 0 }

        val resolvedRes = when {
            heightFromStats != null && activeHeight == heightFromStats && !tokenFromActive.isNullOrBlank() -> tokenFromActive
            heightFromStats != null -> "${heightFromStats}p"
            !tokenFromActive.isNullOrBlank() -> tokenFromActive
            activeHeight != null -> "${activeHeight}p"
            else -> ""
        }
        return if (resolvedRes.isNotEmpty()) "$resolvedRes · Auto" else "Auto"
    }

    return preferredQuality.trim().ifEmpty { "Auto" }
}

/**
 * Extracts concise hashtag tokens (e.g., "#android", "#media3") from video tags or description text.
 */
internal fun extractVideoHashtags(
    tags: List<String>,
    description: String?,
    maxCount: Int = 3
): List<String> {
    if (maxCount <= 0) return emptyList()
    val seen = LinkedHashSet<String>()
    val result = mutableListOf<String>()

    fun tryAdd(raw: String) {
        if (result.size >= maxCount) return
        val cleaned = raw.trim().removePrefix("#")
        if (cleaned.length !in 2..20) return
        if (cleaned.any { it.isWhitespace() || (!it.isLetterOrDigit() && it != '_') }) return
        val key = cleaned.lowercase()
        if (seen.add(key)) {
            result.add("#$cleaned")
        }
    }

    if (!description.isNullOrBlank()) {
        DESCRIPTION_HASHTAG_REGEX.findAll(description).forEach { match ->
            tryAdd(match.groupValues[1])
            if (result.size >= maxCount) return result
        }
    }

    for (tag in tags) {
        tryAdd(tag)
        if (result.size >= maxCount) break
    }

    return result
}

@UnstableApi
@Composable
fun UnifiedMetadataHub(
    title: String,
    viewCount: Long,
    uploadDate: String?,
    description: String?,
    tags: List<String> = emptyList(),
    uploaderName: String,
    uploaderThumbnailUrl: String?,
    uploaderUrl: String?,
    subscriberCount: Long?,
    isSubscribed: Boolean,
    isFavorite: Boolean,
    likeCount: Long = -1L,
    isSaved: Boolean,
    isDownloaded: Boolean,
    repeatMode: RepeatMode = RepeatMode.OFF,
    comments: List<CommentItem>,
    commentCount: Int?,
    onToggleSubscription: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onRepeatClick: () -> Unit = {},
    onShareClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    onDescriptionClick: () -> Unit = {},
    showMoreButton: Boolean = true,
    onCommentsClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
    ) {
        // 1. Single-line ellipsized Title & Metadata subtitle with "...more" button
        VideoHeaderSection(
            title = title,
            viewCount = viewCount,
            uploadDate = uploadDate,
            showMoreButton = showMoreButton,
            onMoreClick = onDescriptionClick
        )

        Spacer(modifier = Modifier.height(12.dp))

        // 2. Flat Channel Row with Pill Subscribe Button
        ChannelInfoSection(
            uploaderName = uploaderName,
            uploaderThumbnailUrl = uploaderThumbnailUrl,
            uploaderUrl = uploaderUrl,
            subscriberCount = subscriberCount,
            isSubscribed = isSubscribed,
            onToggleSubscription = onToggleSubscription,
            onChannelClick = onChannelClick
        )

        Spacer(modifier = Modifier.height(12.dp))

        // 3. Action Pill Bar (Like, Save, Download, Repeat, Share)
        PlayerActionRow(
            isFavorite = isFavorite,
            likeCount = likeCount,
            isSaved = isSaved,
            isDownloaded = isDownloaded,
            repeatMode = repeatMode,
            onToggleFavorite = onToggleFavorite,
            onSaveClick = onSaveClick,
            onDownloadClick = onDownloadClick,
            onRepeatClick = onRepeatClick,
            onShareClick = onShareClick
        )

        // 4. Compact Comments Teaser Card
        if (!com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideComments) {
            Spacer(modifier = Modifier.height(12.dp))
            CommentsPreviewCard(
                comments = comments,
                totalCount = commentCount,
                onClick = onCommentsClick
            )
        }
    }
}

@UnstableApi
@Composable
fun VerticalGestureHUD(
    visible: Boolean,
    progress: Float,
    icon: ImageVector,
    isRightSide: Boolean,
    modifier: Modifier = Modifier
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.8f, animationSpec = tween(200)),
        exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.8f, animationSpec = tween(200)),
        modifier = modifier
            .fillMaxHeight(0.32f)
            .width(48.dp)
            .padding(horizontal = 10.dp)
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f)),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .width(4.dp)
                        .padding(vertical = 12.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(progress.coerceIn(0f, 1f))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White,
                                        Color.White.copy(alpha = 0.9f)
                                    )
                                )
                            )
                    )
                }
            }
        }
    }
}

@UnstableApi
@Composable
fun VideoHeaderSection(
    title: String,
    viewCount: Long,
    uploadDate: String?,
    showMoreButton: Boolean = true,
    onMoreClick: () -> Unit = {}
) {
    val hideViewCounts = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideViewCounts

    val metadataText = remember(viewCount, uploadDate, hideViewCounts) {
        buildList {
            if (!hideViewCounts && viewCount >= 0L) {
                add("${VideoUtils.formatViewCount(viewCount)} views")
            }
            val formattedDate = VideoUtils.formatUploadDate(uploadDate).trim()
            if (formattedDate.isNotEmpty()) {
                add(formattedDate)
            }
        }.joinToString(" · ")
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (metadataText.isNotEmpty() || showMoreButton) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (metadataText.isNotEmpty()) {
                    Text(
                        text = metadataText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (showMoreButton) {
                    if (metadataText.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = "...more",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(role = Role.Button, onClick = onMoreClick)
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@UnstableApi
@Composable
fun ChannelInfoSection(
    uploaderName: String,
    uploaderThumbnailUrl: String?,
    uploaderUrl: String?,
    subscriberCount: Long?,
    isSubscribed: Boolean,
    onToggleSubscription: () -> Unit,
    onChannelClick: (String) -> Unit
) {
    val hideSubscribers = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideSubscriberCounts

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !uploaderUrl.isNullOrBlank()) {
                uploaderUrl?.let(onChannelClick)
            }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = uploaderName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            if (!uploaderThumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = uploaderThumbnailUrl,
                    contentDescription = uploaderName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = uploaderName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!hideSubscribers && subscriberCount != null && subscriberCount > 0L) {
                Text(
                    text = "${VideoUtils.formatNumber(subscriberCount)} subscribers",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Button(
            onClick = onToggleSubscription,
            colors = if (isSubscribed) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface
                )
            },
            shape = ButtonShape,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
            modifier = Modifier.height(36.dp)
        ) {
            Text(
                text = if (isSubscribed) stringResource(R.string.subscribed) else stringResource(R.string.subscribe),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@UnstableApi
@Composable
fun PlayerActionRow(
    isFavorite: Boolean,
    likeCount: Long = -1L,
    isSaved: Boolean,
    isDownloaded: Boolean,
    repeatMode: RepeatMode = RepeatMode.OFF,
    onToggleFavorite: () -> Unit,
    onSaveClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onRepeatClick: () -> Unit = {},
    onShareClick: () -> Unit
) {
    val hideLikes = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideLikeCounts
    val defaultLikeText = if (isFavorite) stringResource(R.string.liked) else stringResource(R.string.like)
    val likeLabel = if (!hideLikes && likeCount > 0L) VideoUtils.formatNumber(likeCount) else defaultLikeText
    val repeatLabel = when (repeatMode) {
        RepeatMode.OFF -> stringResource(R.string.repeat_off)
        RepeatMode.REPEAT_ONE -> stringResource(R.string.repeat_one)
        RepeatMode.PLAY_NEXT -> stringResource(R.string.repeat_play_next)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlayerActionPill(
            icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            label = likeLabel,
            active = isFavorite,
            onClick = onToggleFavorite
        )

        PlayerActionPill(
            icon = if (isSaved) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.PlaylistAdd,
            label = if (isSaved) stringResource(R.string.saved) else stringResource(R.string.save),
            active = isSaved,
            onClick = onSaveClick
        )

        PlayerActionPill(
            icon = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
            label = if (isDownloaded) stringResource(R.string.downloaded) else stringResource(R.string.download),
            active = isDownloaded,
            onClick = onDownloadClick
        )

        PlayerActionPill(
            icon = if (repeatMode == RepeatMode.REPEAT_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
            label = repeatLabel,
            active = repeatMode != RepeatMode.OFF,
            onClick = onRepeatClick
        )

        PlayerActionPill(
            icon = Icons.Default.Share,
            label = stringResource(R.string.share),
            active = false,
            onClick = onShareClick
        )
    }
}

@UnstableApi
@Composable
fun PlayerActionPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    val backgroundColor by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "PillBackground"
    )

    val contentColor by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.onPrimary
        else MaterialTheme.colorScheme.onSurface,
        label = "PillContent"
    )

    val iconScale by animateFloatAsState(
        targetValue = if (active) 1.18f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "PillIconScale"
    )

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        shape = ChipShape,
        color = backgroundColor,
        modifier = modifier.height(36.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier
                    .size(16.dp)
                    .scale(iconScale),
                tint = contentColor
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@UnstableApi
fun LazyListScope.relatedVideosSection(
    relatedVideos: List<VideoItem>,
    isCompactLayout: Boolean,
    isLoadingRelated: Boolean = false,
    onToggleLayout: () -> Unit,
    downloadedIds: Set<String>,
    favoriteIds: Set<String>,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    onFavoriteClick: (VideoItem) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onDownloadClick: (VideoItem) -> Unit,
) {
    val uniqueRelatedVideos = relatedVideos.distinctBy { it.id }

    item(key = "up_next_header") {
        val haptic = LocalHapticFeedback.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.up_next),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleLayout()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isCompactLayout) Icons.Rounded.ViewStream else Icons.Rounded.GridView,
                            contentDescription = if (isCompactLayout) {
                                "Switch to full-width layout"
                            } else {
                                "Switch to compact card layout"
                            },
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    if (isLoadingRelated && uniqueRelatedVideos.isEmpty()) {
        items(count = 3, key = { "related_placeholder_$it" }, contentType = { "related_placeholder" }) {
            RelatedVideoLoadingPlaceholder(isCompactLayout = isCompactLayout)
        }
        return
    }

    items(
        items = uniqueRelatedVideos,
        key = { it.id },
        contentType = { if (isCompactLayout) "related_compact" else "related_full" }
    ) { relatedVideo ->
        if (isCompactLayout) {
            RelatedVideoCompactCard(
                video = relatedVideo,
                isDownloaded = downloadedIds.contains(relatedVideo.id),
                isFavorite = favoriteIds.contains(relatedVideo.id),
                onFavoriteClick = { onFavoriteClick(relatedVideo) },
                onAddToPlaylistClick = { onAddToPlaylistClick(relatedVideo) },
                onDownloadClick = { onDownloadClick(relatedVideo) },
                onChannelClick = {
                    relatedVideo.uploaderUrl?.takeIf { it.isNotBlank() }?.let(onChannelClick)
                },
                onClick = { onVideoClick(relatedVideo) }
            )
        } else {
            VideoItemRow(
                video = relatedVideo,
                isDownloaded = downloadedIds.contains(relatedVideo.id),
                isFavorite = favoriteIds.contains(relatedVideo.id),
                onFavoriteClick = { onFavoriteClick(relatedVideo) },
                onAddToPlaylistClick = { onAddToPlaylistClick(relatedVideo) },
                onDownloadClick = { onDownloadClick(relatedVideo) },
                onChannelClick = { onChannelClick(relatedVideo.uploaderUrl ?: "") },
                onClick = { onVideoClick(relatedVideo) }
            )
        }
    }
}

@Composable
private fun RelatedVideoLoadingPlaceholder(isCompactLayout: Boolean) {
    val placeholderColor = MaterialTheme.colorScheme.surfaceContainerHigh
    if (isCompactLayout) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(152.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(placeholderColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(placeholderColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.68f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(placeholderColor.copy(alpha = 0.7f))
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(placeholderColor)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .height(15.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(placeholderColor)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.48f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(placeholderColor.copy(alpha = 0.7f))
            )
        }
    }
}

@Composable
fun RelatedVideoCompactCard(
    video: VideoItem,
    isDownloaded: Boolean,
    isFavorite: Boolean,
    onFavoriteClick: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onChannelClick: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val hideViewCounts = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideViewCounts
    val subtitleText = remember(video.uploaderName, video.viewCount, video.uploadDate, hideViewCounts) {
        buildList {
            if (video.uploaderName.isNotBlank()) add(video.uploaderName)
            if (!hideViewCounts && video.viewCount > 0L) {
                add("${VideoUtils.formatViewCount(video.viewCount)} views")
            } else {
                val date = VideoUtils.formatUploadDate(video.uploadDate).trim()
                if (date.isNotEmpty()) add(date)
            }
        }.joinToString(" · ")
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(134.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                ThumbnailImage(
                    videoId = video.id,
                    thumbnailUrl = video.thumbnailUrl,
                    quality = ThumbnailQuality.Medium,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium
                )

                if (isDownloaded) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .size(20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.DownloadDone,
                                contentDescription = stringResource(R.string.downloaded),
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                if (video.isLive) {
                    Surface(
                        color = Color(0xFFD32F2F),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(5.dp)
                    ) {
                        Text(
                            text = "LIVE",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                } else if (video.duration > 0L) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(5.dp)
                    ) {
                        Text(
                            text = VideoUtils.formatDuration(video.duration),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }

                val watchProg = video.watchProgress
                if (watchProg != null && watchProg > 0.02f) {
                    WatchProgressBar(
                        progress = watchProg,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        lineHeight = 19.sp
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (subtitleText.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(modifier = Modifier.align(Alignment.Top)) {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) stringResource(R.string.liked) else stringResource(R.string.like)) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            showMenu = false
                            onFavoriteClick()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.save)) },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            onAddToPlaylistClick()
                        }
                    )
                    if (!isDownloaded) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.download)) },
                            leadingIcon = {
                                Icon(Icons.Default.Download, contentDescription = null)
                            },
                            onClick = {
                                showMenu = false
                                onDownloadClick()
                            }
                        )
                    }
                    if (!video.uploaderUrl.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text(video.uploaderName.ifBlank { "Channel" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(Icons.Default.Person, contentDescription = null)
                            },
                            onClick = {
                                showMenu = false
                                onChannelClick()
                            }
                        )
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
fun PlaylistStack(
    playlist: PlaylistDetails,
    currentIndex: Int,
    onVideoClick: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Visual Stack Effect (Overlapping backgrounds)
        Box(modifier = Modifier.fillMaxWidth()) {
            // Background layers for stack effect
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .height(40.dp)
                    .align(Alignment.BottomCenter)
                    .offset(y = 8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.1f))
            ) {}
            
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .height(40.dp)
                    .align(Alignment.BottomCenter)
                    .offset(y = 4.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.15f))
            ) {}

            // Main Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isExpanded = !isExpanded }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        
                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = playlist.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${playlist.uploaderName} • ${currentIndex + 1} / ${playlist.videos.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        
                        IconButton(onClick = { isExpanded = !isExpanded }) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (isExpanded) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
                        )
                        val playlistListState = androidx.compose.foundation.lazy.rememberLazyListState()
                        LaunchedEffect(currentIndex) {
                            if (currentIndex in playlist.videos.indices) {
                                playlistListState.animateScrollToItem(currentIndex)
                            }
                        }

                        androidx.compose.foundation.lazy.LazyColumn(
                            state = playlistListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            contentPadding = PaddingValues(bottom = 8.dp)
                        ) {
                            items(
                                count = playlist.videos.size,
                                key = { index -> "${playlist.videos[index].id}_$index" }
                            ) { index ->
                                val video = playlist.videos[index]
                                PlaylistVideoRow(
                                    video = video,
                                    isPlaying = index == currentIndex,
                                    index = index + 1,
                                    onClick = { onVideoClick(video) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
fun PlaylistVideoRow(
    video: VideoItem,
    isPlaying: Boolean,
    index: Int,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = if (isPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else Color.Transparent
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(24.dp)
            )
            
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier
                    .size(width = 80.dp, height = 45.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
            
            Spacer(modifier = Modifier.width(12.dp))
            
            Column {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = video.uploaderName,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
