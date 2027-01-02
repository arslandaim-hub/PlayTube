/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

data class VisualMetricsConfig(
    val hideViewCounts: Boolean = false,
    val hideLikeCounts: Boolean = false,
    val hideSubscriberCounts: Boolean = false,
    val hideComments: Boolean = false
)

val LocalVisualMetrics = staticCompositionLocalOf { VisualMetricsConfig() }

/**
 * Static full height of the top app bar chrome (excluding system status bar) on routes where
 * top chrome overlays the scrollable content so hiding/showing bars never shifts content layout.
 */
val LocalTopChromeHeight = compositionLocalOf { 0.dp }
