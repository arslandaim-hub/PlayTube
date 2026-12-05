/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

data class VisualMetricsConfig(
    val hideViewCounts: Boolean = false,
    val hideLikeCounts: Boolean = false,
    val hideSubscriberCounts: Boolean = false,
    val hideComments: Boolean = false
)

val LocalVisualMetrics = staticCompositionLocalOf { VisualMetricsConfig() }
