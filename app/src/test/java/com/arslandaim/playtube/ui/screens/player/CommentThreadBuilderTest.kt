/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import com.arslandaim.playtube.domain.model.CommentItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentThreadBuilderTest {

    private fun comment(
        id: String,
        author: String,
        text: String
    ) = CommentItem(
        authorName = author,
        authorThumbnailUrl = null,
        authorUrl = null,
        commentText = text,
        publishedTime = "1h ago",
        likeCount = 5,
        replyCount = 0,
        commentId = id
    )

    @Test
    fun `empty replies returns empty list`() {
        val parent = comment("p1", "@Creator", "Top comment")
        assertTrue(CommentThreadBuilder.buildThreadedReplies(parent, emptyList()).isEmpty())
    }

    @Test
    fun `direct replies without mentions stay at depth 1 with exact sibling flags`() {
        val parent = comment("p1", "@Creator", "Top comment")
        val replies = listOf(
            comment("r1", "@Alice", "First reply"),
            comment("r2", "@Bob", "Second reply"),
            comment("r3", "@Cara", "Third reply")
        )

        val nodes = CommentThreadBuilder.buildThreadedReplies(parent, replies)

        assertEquals(3, nodes.size)
        assertEquals(listOf("r1", "r2", "r3"), nodes.map { it.comment.commentId })
        assertTrue(nodes.all { it.depth == 1 })
        assertTrue(nodes.all { it.parentReplyId == null })
        assertTrue(nodes.all { it.ancestorHasMoreSiblings.isEmpty() })
        assertTrue(nodes.none { it.hasVisibleChildren })
        assertEquals(listOf(false, false, true), nodes.map { it.isLastSibling })
    }

    @Test
    fun `replies mentioning earlier reply author nest as sub-threads with exact ancestor rails`() {
        val parent = comment("p1", "@Creator", "Main comment")
        val replies = listOf(
            comment("r1", "@Alice", "Great point!"),
            comment("r2", "@Bob", "@alice Totally agree with you"),
            comment("r3", "@Cara", "@Bob Same here!"),
            comment("r4", "@Dave", "Independent reply to creator")
        )

        val nodes = CommentThreadBuilder.buildThreadedReplies(parent, replies)

        assertEquals(listOf("r1", "r2", "r3", "r4"), nodes.map { it.comment.commentId })

        val r1 = nodes[0]
        assertEquals(1, r1.depth)
        assertNull(r1.parentReplyId)
        assertFalse(r1.isLastSibling) // r4 follows at depth 1
        assertTrue(r1.hasVisibleChildren)
        assertEquals(emptyList<Boolean>(), r1.ancestorHasMoreSiblings)

        val r2 = nodes[1]
        assertEquals(2, r2.depth)
        assertEquals("r1", r2.parentReplyId)
        assertEquals("@alice", r2.repliedToHandle)
        assertTrue(r2.isLastSibling)
        assertTrue(r2.hasVisibleChildren)
        assertEquals(listOf(true), r2.ancestorHasMoreSiblings) // rail 0 continues for r4

        val r3 = nodes[2]
        assertEquals(3, r3.depth)
        assertEquals("r2", r3.parentReplyId)
        assertEquals("@Bob", r3.repliedToHandle)
        assertTrue(r3.isLastSibling)
        assertFalse(r3.hasVisibleChildren)
        assertEquals(listOf(true, false), r3.ancestorHasMoreSiblings) // rail 0 continues for r4, rail 1 stopped at r2

        val r4 = nodes[3]
        assertEquals(1, r4.depth)
        assertNull(r4.parentReplyId)
        assertTrue(r4.isLastSibling)
        assertFalse(r4.hasVisibleChildren)
        assertEquals(emptyList<Boolean>(), r4.ancestorHasMoreSiblings)
    }

    @Test
    fun `replies mentioning top-level parent stay at depth 1`() {
        val parent = comment("p1", "@TechChannel", "What do you think?")
        val replies = listOf(
            comment("r1", "@Alice", "@TechChannel Loved this video!"),
            comment("r2", "@Bob", "@techchannel Agree 100%")
        )

        val nodes = CommentThreadBuilder.buildThreadedReplies(parent, replies)

        assertEquals(2, nodes.size)
        assertTrue(nodes.all { it.depth == 1 })
        assertTrue(nodes.all { it.parentReplyId == null })
        assertEquals("@TechChannel", nodes[0].repliedToHandle)
        assertEquals("@techchannel", nodes[1].repliedToHandle)
    }

    @Test
    fun `visual depth caps at maxVisualDepth while keeping deeper replies grouped and rails continuous`() {
        val parent = comment("p1", "@Creator", "Root")
        val replies = listOf(
            comment("r1", "@User1", "Level 1"),
            comment("r2", "@User2", "@User1 Level 2"),
            comment("r3", "@User3", "@User2 Level 3"),
            comment("r4", "@User4", "@User3 Level 4 deeper"),
            comment("r5", "@User5", "@User4 Level 5 deepest")
        )

        val nodes = CommentThreadBuilder.buildThreadedReplies(parent, replies, maxVisualDepth = 3)

        assertEquals(listOf("r1", "r2", "r3", "r4", "r5"), nodes.map { it.comment.commentId })
        assertEquals(listOf(1, 2, 3, 3, 3), nodes.map { it.depth })
        // At depth 3 cap, r3, r4, r5 share rail 2 continuously with only r5 being last
        assertEquals(listOf(false, false, true), nodes.subList(2, 5).map { it.isLastSibling })
        assertTrue(nodes.subList(2, 5).none { it.hasVisibleChildren })
    }

    @Test
    fun `interleaved chronological replies regroup under their replied-to sub-threads`() {
        val parent = comment("p1", "@Creator", "Root")
        val replies = listOf(
            comment("r1", "@Alice", "First topic"),
            comment("r2", "@Bob", "Second topic"),
            comment("r3", "@Cara", "@Alice Following up on first topic"),
            comment("r4", "@Dave", "@Bob Following up on second topic")
        )

        val nodes = CommentThreadBuilder.buildThreadedReplies(parent, replies)

        assertEquals(listOf("r1", "r3", "r2", "r4"), nodes.map { it.comment.commentId })
        assertEquals(listOf(1, 2, 1, 2), nodes.map { it.depth })
        assertEquals("r1", nodes[1].parentReplyId)
        assertEquals("r2", nodes[3].parentReplyId)
    }

    @Test
    fun `duplicate reply IDs are deduplicated preserving first occurrence`() {
        val parent = comment("p1", "@Creator", "Root")
        val replies = listOf(
            comment("r1", "@Alice", "Hello"),
            comment("r1", "@Alice", "Duplicate"),
            comment("r2", "@Bob", "World")
        )

        val nodes = CommentThreadBuilder.buildThreadedReplies(parent, replies)

        assertEquals(listOf("r1", "r2"), nodes.map { it.comment.commentId })
        assertEquals("Hello", nodes.first().comment.commentText)
    }
}
