/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.recommendation

import com.arslandaim.playtube.data.local.UserInterestEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicClassifierTest {

    @Test
    fun `classifies YouTube category and creator tags into specific canonical sub-topic`() {
        val result = TopicClassifier.classifyVideo(
            category = "Science & Technology",
            tags = listOf("kotlin", "jetpack compose", "android dev"),
            title = "I Built Something Wild Today!"
        )

        assertTrue("Expected at least one canonical topic", result.isNotEmpty())
        assertEquals(CanonicalTopic.PROGRAMMING_DEV, result.first().first)
    }

    @Test
    fun `maps direct YouTube category cleanly even with vague clickbait title`() {
        val result = TopicClassifier.classifyVideo(
            category = "Autos & Vehicles",
            tags = emptyList(),
            title = "You Won't Believe What Happened Next!!"
        )

        assertEquals(1, result.size)
        assertEquals(CanonicalTopic.AUTOMOTIVE, result.first().first)
    }

    @Test
    fun `returns empty list for vague clickbait title with no category or tags`() {
        val result = TopicClassifier.classifyVideo(
            category = null,
            tags = emptyList(),
            title = "I Tried Surviving 100 Days Until Everything Changed"
        )

        assertTrue("Vague clickbait title must not pollute topics", result.isEmpty())
    }

    @Test
    fun `normalizeLegacyInterests folds old title keywords into canonical topics and prunes noise`() {
        val legacy = listOf(
            UserInterestEntity("Programming & Dev", 12.0f),
            UserInterestEntity("Kotlin", 6.0f),
            UserInterestEntity("Days Later", 15.0f),
            UserInterestEntity("Tried", 9.0f),
            UserInterestEntity("RandomCreatorName", 8.0f),
            UserInterestEntity("Gaming", 7.0f),
            UserInterestEntity("Formula 1", 5.0f)
        )

        val cleaned = TopicClassifier.normalizeLegacyInterests(legacy)
        val names = cleaned.map { it.keyword }.toSet()

        assertTrue("Every remaining entry must be a valid canonical topic", cleaned.all { TopicClassifier.isCanonicalTopicName(it.keyword) })
        assertTrue("Programming & Dev" in names)
        assertTrue("Gaming" in names)
        assertTrue("Automotive" in names)
        assertFalse("Days Later" in names)
        assertFalse("Tried" in names)
        assertFalse("RandomCreatorName" in names)

        // Direct canonical entry + folded Kotlin contribution should exceed original 12f
        val devWeight = cleaned.first { it.keyword == "Programming & Dev" }.weight
        assertTrue("Expected folded Kotlin weight to add to Programming & Dev, was $devWeight", devWeight > 12.0f)
    }
}
