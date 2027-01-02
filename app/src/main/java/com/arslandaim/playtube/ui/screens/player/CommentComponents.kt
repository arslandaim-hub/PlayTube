/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.CommentItem
import com.arslandaim.playtube.ui.components.InfiniteScrollEffect
import com.arslandaim.playtube.utils.VideoUtils

private val BASE_START_PADDING = 14.dp
private val TOP_LEVEL_AVATAR_SIZE = 32.dp
private val REPLY_AVATAR_SIZE = 24.dp
private val RAIL_STEP_WIDTH = 26.dp
private val ELBOW_HORIZONTAL_GAP = 14.dp
private val THREAD_LINE_STROKE_WIDTH = 1.5.dp
private val THREAD_ELBOW_CORNER_RADIUS = 9.dp

private fun threadRailCenterX(level: Int): Dp =
    BASE_START_PADDING + (TOP_LEVEL_AVATAR_SIZE / 2) + (RAIL_STEP_WIDTH * level)

private fun replyRowStartPadding(depth: Int): Dp =
    threadRailCenterX((depth - 1).coerceAtLeast(0)) + ELBOW_HORIZONTAL_GAP

@Composable
fun CommentItemRow(
    comment: CommentItem,
    onRepliesClick: (() -> Unit)? = null,
    isRepliesExpanded: Boolean = false,
    hasVisibleChildThread: Boolean = false,
    modifier: Modifier = Modifier
) {
    val threadLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val rowTopPadding = if (comment.isPinned) 2.dp else 10.dp

    Column(modifier = modifier.fillMaxWidth()) {
        if (comment.isPinned) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = BASE_START_PADDING, end = 14.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.pinned_comment),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (hasVisibleChildThread) {
                        val railX = threadRailCenterX(0).toPx()
                        val startY = (rowTopPadding + TOP_LEVEL_AVATAR_SIZE + 4.dp).toPx()
                        if (size.height > startY) {
                            drawLine(
                                color = threadLineColor,
                                start = Offset(railX, startY),
                                end = Offset(railX, size.height),
                                strokeWidth = THREAD_LINE_STROKE_WIDTH.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
                .padding(
                    start = BASE_START_PADDING,
                    end = 14.dp,
                    top = rowTopPadding,
                    bottom = if (hasVisibleChildThread) 6.dp else 10.dp
                ),
            verticalAlignment = Alignment.Top
        ) {
            CommentAvatar(
                thumbnailUrl = comment.authorThumbnailUrl,
                size = TOP_LEVEL_AVATAR_SIZE
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                CommentHeaderRow(comment = comment)

                Spacer(modifier = Modifier.height(3.dp))

                CommentBodyText(
                    text = comment.commentText,
                    leadingMention = null
                )

                Spacer(modifier = Modifier.height(6.dp))

                CommentActionsRow(
                    comment = comment,
                    isRepliesExpanded = isRepliesExpanded,
                    onRepliesClick = onRepliesClick
                )
            }
        }
    }
}

@Composable
private fun ThreadedReplyItemRow(
    node: ThreadedReplyNode,
    parentHasRailZeroFooter: Boolean,
    modifier: Modifier = Modifier
) {
    val threadLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val startPadding = replyRowStartPadding(node.depth)
    val topPadding = 6.dp
    val bottomPadding = 8.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val strokePx = THREAD_LINE_STROKE_WIDTH.toPx()
                val cornerRadiusPx = THREAD_ELBOW_CORNER_RADIUS.toPx()
                val strokeStyle = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )

                // 1. Continuous ancestor rails (levels 0 .. depth - 2)
                for (level in 0 until (node.depth - 1)) {
                    val continuesFromAncestors = node.ancestorHasMoreSiblings.getOrElse(level) { false }
                    val continuesForFooter = level == 0 && parentHasRailZeroFooter
                    if (continuesFromAncestors || continuesForFooter) {
                        val railX = threadRailCenterX(level).toPx()
                        drawLine(
                            color = threadLineColor,
                            start = Offset(railX, 0f),
                            end = Offset(railX, size.height),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Butt
                        )
                    }
                }

                // 2. Immediate parent rail (depth - 1): vertical trunk + curved L-elbow to this avatar
                val parentLevel = (node.depth - 1).coerceAtLeast(0)
                val parentRailX = threadRailCenterX(parentLevel).toPx()
                val avatarCenterY = (topPadding + (REPLY_AVATAR_SIZE / 2)).toPx()
                val elbowEndX = (startPadding - 3.dp).toPx()
                val radius = cornerRadiusPx.coerceAtMost((elbowEndX - parentRailX).coerceAtLeast(0f))

                val parentContinuesDown = !node.isLastSibling || (parentLevel == 0 && parentHasRailZeroFooter)
                if (parentContinuesDown) {
                    drawLine(
                        color = threadLineColor,
                        start = Offset(parentRailX, 0f),
                        end = Offset(parentRailX, size.height),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Butt
                    )
                    val branchPath = Path().apply {
                        moveTo(parentRailX, (avatarCenterY - radius).coerceAtLeast(0f))
                        quadraticTo(
                            parentRailX,
                            avatarCenterY,
                            parentRailX + radius,
                            avatarCenterY
                        )
                        lineTo(elbowEndX, avatarCenterY)
                    }
                    drawPath(
                        path = branchPath,
                        color = threadLineColor,
                        style = strokeStyle
                    )
                } else {
                    val elbowPath = Path().apply {
                        moveTo(parentRailX, 0f)
                        lineTo(parentRailX, (avatarCenterY - radius).coerceAtLeast(0f))
                        quadraticTo(
                            parentRailX,
                            avatarCenterY,
                            parentRailX + radius,
                            avatarCenterY
                        )
                        lineTo(elbowEndX, avatarCenterY)
                    }
                    drawPath(
                        path = elbowPath,
                        color = threadLineColor,
                        style = strokeStyle
                    )
                }

                // 3. Outgoing vertical trunk below this reply's avatar if it has nested sub-replies
                if (node.hasVisibleChildren) {
                    val ownRailX = threadRailCenterX(node.depth).toPx()
                    val trunkStartY = (topPadding + REPLY_AVATAR_SIZE + 4.dp).toPx()
                    if (size.height > trunkStartY) {
                        drawLine(
                            color = threadLineColor,
                            start = Offset(ownRailX, trunkStartY),
                            end = Offset(ownRailX, size.height),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
            .padding(
                start = startPadding,
                end = 14.dp,
                top = topPadding,
                bottom = bottomPadding
            ),
        verticalAlignment = Alignment.Top
    ) {
        CommentAvatar(
            thumbnailUrl = node.comment.authorThumbnailUrl,
            size = REPLY_AVATAR_SIZE
        )

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            CommentHeaderRow(comment = node.comment)

            Spacer(modifier = Modifier.height(2.dp))

            CommentBodyText(
                text = node.comment.commentText,
                leadingMention = node.repliedToHandle
            )

            Spacer(modifier = Modifier.height(4.dp))

            CommentActionsRow(
                comment = node.comment,
                isRepliesExpanded = false,
                onRepliesClick = null
            )
        }
    }
}

@Composable
private fun ThreadFooterRow(
    thread: CommentRepliesThreadState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onHideReplies: () -> Unit
) {
    val threadLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val startPadding = replyRowStartPadding(1)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val strokePx = THREAD_LINE_STROKE_WIDTH.toPx()
                val parentRailX = threadRailCenterX(0).toPx()
                val elbowEndX = (startPadding - 4.dp).toPx()
                val centerY = size.height / 2f
                val radius = THREAD_ELBOW_CORNER_RADIUS.toPx()
                    .coerceAtMost((elbowEndX - parentRailX).coerceAtLeast(0f))
                    .coerceAtMost(centerY)

                val elbowPath = Path().apply {
                    moveTo(parentRailX, 0f)
                    lineTo(parentRailX, (centerY - radius).coerceAtLeast(0f))
                    quadraticTo(
                        parentRailX,
                        centerY,
                        parentRailX + radius,
                        centerY
                    )
                    lineTo(elbowEndX, centerY)
                }
                drawPath(
                    path = elbowPath,
                    color = threadLineColor,
                    style = Stroke(
                        width = strokePx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
            .padding(
                start = startPadding,
                end = 14.dp,
                top = 4.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when {
            thread.isLoading -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
            }

            thread.error != null && thread.replies.isEmpty() -> {
                Text(
                    text = stringResource(R.string.failed_to_load_replies),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.retry),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }

            else -> {
                if (thread.nextPage != null) {
                    Text(
                        text = stringResource(R.string.show_more_replies),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onLoadMore)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onHideReplies)
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = stringResource(R.string.hide_replies),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentAvatar(
    thumbnailUrl: String?,
    size: Dp
) {
    AsyncImage(
        model = thumbnailUrl,
        contentDescription = null,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentScale = ContentScale.Crop
    )
}

@Composable
private fun CommentHeaderRow(comment: CommentItem) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (comment.isChannelOwner) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = comment.authorName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (comment.isUploaderVerified) {
                        Spacer(modifier = Modifier.width(3.dp))
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            Text(
                text = comment.authorName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (comment.isUploaderVerified) {
                Spacer(modifier = Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        comment.publishedTime?.takeIf { it.isNotBlank() }?.let { published ->
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = published,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                maxLines = 1
            )
        }

        if (comment.isEdited) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.comment_edited),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CommentBodyText(
    text: String,
    leadingMention: String?
) {
    val mentionColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, leadingMention, mentionColor) {
        if (!leadingMention.isNullOrBlank()) {
            val idx = text.indexOf(leadingMention)
            if (idx >= 0) {
                buildAnnotatedString {
                    if (idx > 0) append(text.substring(0, idx))
                    withStyle(
                        SpanStyle(
                            color = mentionColor,
                            fontWeight = FontWeight.Medium
                        )
                    ) {
                        append(leadingMention)
                    }
                    append(text.substring(idx + leadingMention.length))
                }
            } else {
                buildAnnotatedString { append(text) }
            }
        } else {
            buildAnnotatedString { append(text) }
        }
    }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium.copy(
            lineHeight = 19.sp,
            letterSpacing = 0.15.sp
        ),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun CommentActionsRow(
    comment: CommentItem,
    isRepliesExpanded: Boolean,
    onRepliesClick: (() -> Unit)?
) {
    val hideLikes = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideLikeCounts

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.ThumbUp,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
            if (!hideLikes && comment.likeCount > 0) {
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = VideoUtils.formatNumber(comment.likeCount.toLong()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (comment.isHeartedByUploader) {
                Spacer(modifier = Modifier.width(14.dp))
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = "Hearted by uploader",
                    modifier = Modifier.size(13.dp),
                    tint = Color(0xFFFF3B5C)
                )
            }
        }

        if (comment.replyCount > 0 && onRepliesClick != null) {
            Spacer(modifier = Modifier.height(6.dp))
            val replyLabel = if (comment.replyCount == 1) {
                stringResource(R.string.comment_reply_singular)
            } else {
                stringResource(
                    R.string.comment_replies_count,
                    VideoUtils.formatNumber(comment.replyCount.toLong())
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onRepliesClick)
                    .padding(vertical = 3.dp, horizontal = 2.dp)
            ) {
                Icon(
                    imageVector = if (isRepliesExpanded) {
                        Icons.Rounded.KeyboardArrowUp
                    } else {
                        Icons.Rounded.KeyboardArrowDown
                    },
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = replyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private val COMMENT_PREVIEW_WHITESPACE_REGEX = Regex("\\s+")

internal fun formatSingleLineCommentPreview(rawText: String): String {
    return rawText.replace(COMMENT_PREVIEW_WHITESPACE_REGEX, " ").trim()
}

@Composable
fun CommentsPreviewCard(
    comments: List<CommentItem>,
    totalCount: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.comments),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val displayedCount = totalCount?.takeIf { it > 0 } ?: comments.size.takeIf { it > 0 }
                if (displayedCount != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = VideoUtils.formatNumber(displayedCount.toLong()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (comments.isNotEmpty()) {
                val previewText = remember(comments.first().commentText) {
                    formatSingleLineCommentPreview(comments.first().commentText)
                }
                Text(
                    text = previewText.ifEmpty { "Tap to view comments" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = "Tap to view comments",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    comments: List<CommentItem>,
    isFetching: Boolean,
    onLoadMore: () -> Unit,
    onDismiss: () -> Unit,
    replyThreads: Map<String, CommentRepliesThreadState> = emptyMap(),
    onToggleReplies: (CommentItem) -> Unit = {},
    onLoadMoreReplies: (CommentItem) -> Unit = {},
    onRetryReplies: (CommentItem) -> Unit = {}
) {
    val listState = rememberLazyListState()

    val threadedNodesByCommentId = remember(comments, replyThreads) {
        buildMap<String, List<ThreadedReplyNode>> {
            for (comment in comments) {
                val thread = replyThreads[comment.commentId]
                if (thread != null && thread.isExpanded && thread.replies.isNotEmpty()) {
                    put(
                        comment.commentId,
                        CommentThreadBuilder.buildThreadedReplies(
                            parent = comment,
                            replies = thread.replies
                        )
                    )
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxHeight(0.68f)) {
        // Clean Sheet Header
        Surface(
            tonalElevation = 0.dp,
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.comments),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.4).sp,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(34.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), CircleShape)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        )

        Box(modifier = Modifier.weight(1f)) {
            if (comments.isEmpty() && isFetching) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 3.dp)
                }
            } else if (comments.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No comments found.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)
                ) {
                    comments.forEachIndexed { commentIndex, comment ->
                        val thread = replyThreads[comment.commentId]
                        val isExpanded = thread?.isExpanded == true
                        val threadedReplies = threadedNodesByCommentId[comment.commentId].orEmpty()
                        val showFooter = isExpanded && (
                            thread.isLoading ||
                                thread.error != null ||
                                threadedReplies.isNotEmpty() ||
                                thread.nextPage != null
                            )
                        val commentKey = comment.commentId.ifBlank { "comment_$commentIndex" }

                        item(
                            key = "comment_$commentKey",
                            contentType = "comment"
                        ) {
                            CommentItemRow(
                                comment = comment,
                                isRepliesExpanded = isExpanded,
                                hasVisibleChildThread = showFooter,
                                onRepliesClick = if (comment.replyCount > 0) {
                                    { onToggleReplies(comment) }
                                } else {
                                    null
                                }
                            )
                        }

                        if (isExpanded && threadedReplies.isNotEmpty()) {
                            items(
                                items = threadedReplies,
                                key = { node ->
                                    "reply_${commentKey}_${node.comment.commentId.ifBlank { node.comment.hashCode() }}"
                                },
                                contentType = { "reply" }
                            ) { node ->
                                ThreadedReplyItemRow(
                                    node = node,
                                    parentHasRailZeroFooter = showFooter
                                )
                            }
                        }

                        if (showFooter) {
                            item(
                                key = "thread_footer_$commentKey",
                                contentType = "thread_footer"
                            ) {
                                ThreadFooterRow(
                                    thread = thread,
                                    onLoadMore = { onLoadMoreReplies(comment) },
                                    onRetry = { onRetryReplies(comment) },
                                    onHideReplies = { onToggleReplies(comment) }
                                )
                            }
                        }
                    }

                    if (isFetching) {
                        item(key = "comments_loading_more", contentType = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                            }
                        }
                    }
                }

                InfiniteScrollEffect(listState = listState, buffer = 5) {
                    onLoadMore()
                }
            }
        }
    }
}
