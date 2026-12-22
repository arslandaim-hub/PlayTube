/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollUtilsTest {

    @Test
    fun ignoresNonUserInputFlingAndBounce() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertNull(tracker.onPostScroll(consumedY = -200f, availableY = 0f, isUserInput = false))
        assertNull(tracker.onPostScroll(consumedY = 200f, availableY = 0f, isUserInput = false))
    }

    @Test
    fun hidesAfterCrossingDownwardConsumedThreshold() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertNull(tracker.onPostScroll(consumedY = -20f, availableY = 0f, isUserInput = true))
        assertNull(tracker.onPostScroll(consumedY = -20f, availableY = 0f, isUserInput = true))
        assertEquals(false, tracker.onPostScroll(consumedY = -10f, availableY = 0f, isUserInput = true))
    }

    @Test
    fun doesNotHideOnUnconsumedDownwardScrollOnShortContent() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertNull(tracker.onPostScroll(consumedY = 0f, availableY = -100f, isUserInput = true))
        assertNull(tracker.onPostScroll(consumedY = 0f, availableY = -100f, isUserInput = true))
    }

    @Test
    fun showsAfterCrossingUpwardConsumedThreshold() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertNull(tracker.onPostScroll(consumedY = 15f, availableY = 0f, isUserInput = true))
        assertEquals(true, tracker.onPostScroll(consumedY = 20f, availableY = 0f, isUserInput = true))
    }

    @Test
    fun showsWhenPullingDownAtTopOfList() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertNull(tracker.onPostScroll(consumedY = 0f, availableY = 16f, isUserInput = true))
        assertEquals(true, tracker.onPostScroll(consumedY = 0f, availableY = 20f, isUserInput = true))
    }

    @Test
    fun resetsAccumulatorOnDirectionReversal() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertNull(tracker.onPostScroll(consumedY = -40f, availableY = 0f, isUserInput = true))
        // Reversing direction clears the -40f buildup instead of adding onto it
        assertNull(tracker.onPostScroll(consumedY = 10f, availableY = 0f, isUserInput = true))
        // Now -20f downward starts fresh and should NOT trigger hide yet
        assertNull(tracker.onPostScroll(consumedY = -20f, availableY = 0f, isUserInput = true))
        assertEquals(false, tracker.onPostScroll(consumedY = -30f, availableY = 0f, isUserInput = true))
    }

    @Test
    fun hidesAgainAfterExternalVisibilityResetWithoutStaleState() {
        val tracker = ScrollVisibilityTracker(hideThresholdPx = 48f, showThresholdPx = 32f)

        assertEquals(false, tracker.onPostScroll(consumedY = -60f, availableY = 0f, isUserInput = true))
        // Simulate external reset (e.g., tab switch brings bars back without scrolling up)
        // Scrolling down again must still emit false
        assertEquals(false, tracker.onPostScroll(consumedY = -60f, availableY = 0f, isUserInput = true))
    }
}
