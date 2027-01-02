/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import androidx.compose.runtime.Immutable

/**
 * Pure geometry transforms for opening/closing the full player overlay (`openProgress` in 0f..1f).
 */
@Immutable
data class PlayerOpenTransform(
    val translationY: Float,
    val scale: Float,
    val alpha: Float,
    val scrimAlpha: Float,
    val cornerRadiusDp: Float
)

/**
 * Pure geometry transforms for morphing the expanded player into the floating mini-player
 * (`expandProgress`: 1f = fully expanded, 0f = landed on mini-player corner rectangle).
 */
@Immutable
data class PlayerExpandTransform(
    val videoTranslationX: Float,
    val videoTranslationY: Float,
    val videoScaleX: Float,
    val videoScaleY: Float,
    val videoCornerRadiusDp: Float,
    val backgroundAlpha: Float,
    val metadataAlpha: Float,
    val metadataTranslationY: Float,
    val controlsAlpha: Float
)

/**
 * Pure, deterministic transition math shared by [PlayerOverlay] and [PlayerScreen]
 * so open, interactive drag-to-minimize, programmatic minimize, maximize, and close
 * animations stay pixel-aligned and unit-testable.
 */
object PlayerTransitionMetrics {
    const val OPEN_DURATION_MS = 300
    const val CLOSE_DURATION_MS = 200
    const val MINIMIZE_DURATION_MS = 280
    const val MAXIMIZE_DURATION_MS = 300
    const val MINI_PLAYER_CORNER_RADIUS_DP = 10f
    const val OPEN_CORNER_RADIUS_DP = 24f

    fun computeOpenTransform(
        openProgress: Float,
        screenHeightPx: Float
    ): PlayerOpenTransform {
        val p = openProgress.coerceIn(0f, 1f)
        val safeHeight = screenHeightPx.coerceAtLeast(1f)
        return PlayerOpenTransform(
            translationY = lerp(safeHeight * 0.14f, 0f, p),
            scale = lerp(0.94f, 1f, p),
            alpha = (p * 1.6f).coerceIn(0f, 1f),
            scrimAlpha = 0.45f * p,
            cornerRadiusDp = lerp(OPEN_CORNER_RADIUS_DP, 0f, p)
        )
    }

    fun computeExpandTransform(
        expandProgress: Float,
        screenWidthPx: Float,
        statusBarHeightPx: Float,
        miniVideoLeftPx: Float,
        miniVideoTopPx: Float,
        miniVideoWidthPx: Float,
        miniVideoHeightPx: Float,
        metadataSlideDistancePx: Float
    ): PlayerExpandTransform {
        val p = expandProgress.coerceIn(0f, 1f)
        val safeScreenWidth = screenWidthPx.coerceAtLeast(1f)
        val fullVideoHeightPx = (safeScreenWidth * 9f / 16f).coerceAtLeast(1f)

        val minScaleX = (miniVideoWidthPx / safeScreenWidth).coerceIn(0.15f, 1f)
        val minScaleY = (miniVideoHeightPx / fullVideoHeightPx).coerceIn(0.15f, 1f)

        val scaleX = lerp(minScaleX, 1f, p)
        val scaleY = lerp(minScaleY, 1f, p)

        // Video box layout origin is (0, statusBarHeightPx); translate directly onto mini-player video rect.
        val translationX = lerp(miniVideoLeftPx, 0f, p)
        val translationY = lerp(miniVideoTopPx - statusBarHeightPx, 0f, p)

        // Compensate corner radius for current scale so visual radius lands cleanly at MINI_PLAYER_CORNER_RADIUS_DP.
        val effectiveScale = minOf(scaleX, scaleY).coerceAtLeast(0.25f)
        val cornerRadiusDp = (MINI_PLAYER_CORNER_RADIUS_DP / effectiveScale) * (1f - p)

        val backgroundAlpha = ((p - 0.15f) / 0.85f).coerceIn(0f, 1f)
        val metadataAlpha = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val metadataTranslationY = (1f - p) * metadataSlideDistancePx.coerceAtLeast(0f)
        val controlsAlpha = ((p - 0.60f) / 0.40f).coerceIn(0f, 1f)

        return PlayerExpandTransform(
            videoTranslationX = translationX,
            videoTranslationY = translationY,
            videoScaleX = scaleX,
            videoScaleY = scaleY,
            videoCornerRadiusDp = cornerRadiusDp,
            backgroundAlpha = backgroundAlpha,
            metadataAlpha = metadataAlpha,
            metadataTranslationY = metadataTranslationY,
            controlsAlpha = controlsAlpha
        )
    }

    fun computeInteractiveExpandProgress(
        baseExpandProgress: Float,
        dragOffsetYPx: Float,
        dragRangePx: Float
    ): Float {
        if (dragRangePx <= 0f || dragOffsetYPx <= 0f) {
            return baseExpandProgress.coerceIn(0f, 1f)
        }
        val delta = (dragOffsetYPx / dragRangePx).coerceIn(0f, 1f)
        return (baseExpandProgress - delta).coerceIn(0f, 1f)
    }

    private fun lerp(start: Float, stop: Float, fraction: Float): Float {
        return start + (stop - start) * fraction
    }
}
