/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import androidx.compose.runtime.Immutable
import com.arslandaim.playtube.domain.model.CommentItem
import org.schabi.newpipe.extractor.Page

@Immutable
data class CommentRepliesThreadState(
    val isExpanded: Boolean = false,
    val replies: List<CommentItem> = emptyList(),
    val nextPage: Page? = null,
    val isLoading: Boolean = false,
    val error: String? = null
)

@Immutable
data class ThreadedReplyNode(
    val comment: CommentItem,
    val depth: Int,
    val parentReplyId: String?,
    val ancestorHasMoreSiblings: List<Boolean>,
    val isLastSibling: Boolean,
    val hasVisibleChildren: Boolean,
    val repliedToHandle: String?
)

object CommentThreadBuilder {
    const val DEFAULT_MAX_VISUAL_DEPTH = 3

    private val LEADING_MENTION_REGEX = Regex("^\\s*(@[\\p{L}\\p{N}._-]{1,60})(?:\\s+|$)")

    fun extractLeadingMention(commentText: String): String? {
        return LEADING_MENTION_REGEX.find(commentText)?.groupValues?.getOrNull(1)
    }

    fun normalizeHandle(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim().removePrefix("@").trim().lowercase()
    }

    private class MutableTreeNode(
        val comment: CommentItem,
        val repliedToHandle: String?,
        val parentReplyId: String?,
        val children: MutableList<MutableTreeNode> = mutableListOf()
    )

    /**
     * Converts YouTube's chronologically ordered reply list for a top-level [parent] comment
     * into a pre-order flattened threaded tree with exact connector topology for each row.
     *
     * Rules matching YouTube's threaded replies:
     * - Duplicate [CommentItem.commentId] entries are ignored while preserving first-seen order.
     * - Replies that start with `@handle` matching an earlier reply's author in the same thread
     *   (and not matching the top-level parent's handle) attach under the most recent matching
     *   reply from that author.
     * - Visual indentation [ThreadedReplyNode.depth] is capped at [maxVisualDepth] so narrow
     *   screens stay readable while keeping replies grouped within their sub-thread.
     */
    fun buildThreadedReplies(
        parent: CommentItem,
        replies: List<CommentItem>,
        maxVisualDepth: Int = DEFAULT_MAX_VISUAL_DEPTH
    ): List<ThreadedReplyNode> {
        if (replies.isEmpty()) return emptyList()
        val effectiveMaxDepth = maxVisualDepth.coerceAtLeast(1)

        val seenIds = HashSet<String>(replies.size)
        val uniqueReplies = replies.filter { reply ->
            val id = reply.commentId
            if (id.isBlank()) true else seenIds.add(id)
        }
        if (uniqueReplies.isEmpty()) return emptyList()

        val parentHandle = normalizeHandle(parent.authorName)
        val roots = mutableListOf<MutableTreeNode>()
        val latestNodeByHandle = HashMap<String, MutableTreeNode>()

        for (reply in uniqueReplies) {
            val leadingMention = extractLeadingMention(reply.commentText)
            val mentionHandle = normalizeHandle(leadingMention)

            val targetParentNode = if (
                mentionHandle.isNotEmpty() &&
                mentionHandle != parentHandle
            ) {
                latestNodeByHandle[mentionHandle]
            } else {
                null
            }

            val node = MutableTreeNode(
                comment = reply,
                repliedToHandle = leadingMention,
                parentReplyId = targetParentNode?.comment?.commentId
            )

            if (targetParentNode != null) {
                targetParentNode.children.add(node)
            } else {
                roots.add(node)
            }

            val authorHandle = normalizeHandle(reply.authorName)
            if (authorHandle.isNotEmpty()) {
                latestNodeByHandle[authorHandle] = node
            }
        }

        val flattened = ArrayList<ThreadedReplyNode>(uniqueReplies.size)

        fun collectSubtreePreOrder(
            nodes: List<MutableTreeNode>,
            out: MutableList<MutableTreeNode>
        ) {
            for (node in nodes) {
                out.add(node)
                if (node.children.isNotEmpty()) {
                    collectSubtreePreOrder(node.children, out)
                }
            }
        }

        fun flatten(
            nodes: List<MutableTreeNode>,
            logicalDepth: Int,
            ancestorRails: List<Boolean>
        ) {
            if (logicalDepth >= effectiveMaxDepth) {
                // At the visual depth cap, keep deeper sub-threads grouped directly after their
                // parent while sharing the same visual rail so connector lines stay continuous.
                val cappedFlatNodes = ArrayList<MutableTreeNode>()
                collectSubtreePreOrder(nodes, cappedFlatNodes)
                val railsForCapped = ancestorRails.take(effectiveMaxDepth - 1)
                cappedFlatNodes.forEachIndexed { index, node ->
                    flattened.add(
                        ThreadedReplyNode(
                            comment = node.comment,
                            depth = effectiveMaxDepth,
                            parentReplyId = node.parentReplyId,
                            ancestorHasMoreSiblings = railsForCapped,
                            isLastSibling = index == cappedFlatNodes.lastIndex,
                            hasVisibleChildren = false,
                            repliedToHandle = node.repliedToHandle
                        )
                    )
                }
                return
            }

            nodes.forEachIndexed { index, node ->
                val isLastSibling = index == nodes.lastIndex
                val hasVisibleChildren = node.children.isNotEmpty()
                val railsForNode = ancestorRails.take(logicalDepth - 1)

                flattened.add(
                    ThreadedReplyNode(
                        comment = node.comment,
                        depth = logicalDepth,
                        parentReplyId = node.parentReplyId,
                        ancestorHasMoreSiblings = railsForNode,
                        isLastSibling = isLastSibling,
                        hasVisibleChildren = hasVisibleChildren,
                        repliedToHandle = node.repliedToHandle
                    )
                )

                if (hasVisibleChildren) {
                    flatten(
                        nodes = node.children,
                        logicalDepth = logicalDepth + 1,
                        ancestorRails = ancestorRails + (!isLastSibling)
                    )
                }
            }
        }

        flatten(
            nodes = roots,
            logicalDepth = 1,
            ancestorRails = emptyList()
        )

        return flattened
    }
}
