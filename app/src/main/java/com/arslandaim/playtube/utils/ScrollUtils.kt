/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Pure scroll hysteresis tracker for hiding/showing app bars during user-driven scrolling.
 *
 * - Ignores non-user input (fling momentum / overscroll bounce) to prevent flicker.
 * - Only hides bars when the scrollable container actually consumes downward scroll (`consumedY < 0`).
 * - Shows bars both when scrolling upward (`consumedY > 0`) and when pulling down at the top (`availableY > 0`).
 * - Does not cache an internal visibility boolean so external resets (e.g. tab switches) never desync it.
 */
internal class ScrollVisibilityTracker(
    private val hideThresholdPx: Float,
    private val showThresholdPx: Float
) {
    private var accumulatedDelta = 0f

    fun onPostScroll(
        consumedY: Float,
        availableY: Float,
        isUserInput: Boolean
    ): Boolean? {
        if (!isUserInput) return null

        val effectiveDelta = when {
            consumedY < 0f -> consumedY
            consumedY > 0f -> consumedY
            availableY > 0f -> availableY
            else -> return null
        }

        if ((effectiveDelta > 0f && accumulatedDelta < 0f) || (effectiveDelta < 0f && accumulatedDelta > 0f)) {
            accumulatedDelta = 0f
        }

        accumulatedDelta += effectiveDelta

        return when {
            accumulatedDelta <= -hideThresholdPx -> {
                accumulatedDelta = 0f
                false
            }
            accumulatedDelta >= showThresholdPx -> {
                accumulatedDelta = 0f
                true
            }
            else -> null
        }
    }

    fun reset() {
        accumulatedDelta = 0f
    }
}

@Composable
fun rememberScrollVisibilityConnection(
    onVisibilityChange: (Boolean) -> Unit
): NestedScrollConnection {
    val latestOnVisibilityChange by rememberUpdatedState(onVisibilityChange)
    val density = LocalDensity.current
    val hideThresholdPx = remember(density) { with(density) { 24.dp.toPx() } }
    val showThresholdPx = remember(density) { with(density) { 16.dp.toPx() } }

    return remember(hideThresholdPx, showThresholdPx) {
        val tracker = ScrollVisibilityTracker(
            hideThresholdPx = hideThresholdPx,
            showThresholdPx = showThresholdPx
        )

        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                tracker.onPostScroll(
                    consumedY = consumed.y,
                    availableY = available.y,
                    isUserInput = source == NestedScrollSource.UserInput
                )?.let { visible ->
                    latestOnVisibilityChange(visible)
                }
                return Offset.Zero
            }
        }
    }
}
