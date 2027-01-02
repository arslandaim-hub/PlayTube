/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTransitionMetricsTest {

    @Test
    fun `computeOpenTransform starts subtly lowered and scaled at 0 and settles at identity at 1`() {
        val hidden = PlayerTransitionMetrics.computeOpenTransform(openProgress = 0f, screenHeightPx = 2400f)
        assertEquals(2400f * 0.14f, hidden.translationY, 0.01f)
        assertEquals(0.94f, hidden.scale, 0.001f)
        assertEquals(0f, hidden.alpha, 0.001f)
        assertEquals(0f, hidden.scrimAlpha, 0.001f)
        assertEquals(PlayerTransitionMetrics.OPEN_CORNER_RADIUS_DP, hidden.cornerRadiusDp, 0.01f)

        val opened = PlayerTransitionMetrics.computeOpenTransform(openProgress = 1f, screenHeightPx = 2400f)
        assertEquals(0f, opened.translationY, 0.01f)
        assertEquals(1f, opened.scale, 0.001f)
        assertEquals(1f, opened.alpha, 0.001f)
        assertEquals(0.45f, opened.scrimAlpha, 0.001f)
        assertEquals(0f, opened.cornerRadiusDp, 0.01f)
    }

    @Test
    fun `computeExpandTransform matches full-screen identity at 1 and exact mini-player rect at 0`() {
        val screenWidth = 1080f
        val statusBar = 96f
        val miniLeft = 400f
        val miniTop = 1800f
        val miniWidth = 640f
        val miniHeight = 360f
        val metadataSlide = 288f

        val expanded = PlayerTransitionMetrics.computeExpandTransform(
            expandProgress = 1f,
            screenWidthPx = screenWidth,
            statusBarHeightPx = statusBar,
            miniVideoLeftPx = miniLeft,
            miniVideoTopPx = miniTop,
            miniVideoWidthPx = miniWidth,
            miniVideoHeightPx = miniHeight,
            metadataSlideDistancePx = metadataSlide
        )
        assertEquals(0f, expanded.videoTranslationX, 0.01f)
        assertEquals(0f, expanded.videoTranslationY, 0.01f)
        assertEquals(1f, expanded.videoScaleX, 0.001f)
        assertEquals(1f, expanded.videoScaleY, 0.001f)
        assertEquals(0f, expanded.videoCornerRadiusDp, 0.01f)
        assertEquals(1f, expanded.backgroundAlpha, 0.001f)
        assertEquals(1f, expanded.metadataAlpha, 0.001f)
        assertEquals(0f, expanded.metadataTranslationY, 0.01f)
        assertEquals(1f, expanded.controlsAlpha, 0.001f)

        val minimized = PlayerTransitionMetrics.computeExpandTransform(
            expandProgress = 0f,
            screenWidthPx = screenWidth,
            statusBarHeightPx = statusBar,
            miniVideoLeftPx = miniLeft,
            miniVideoTopPx = miniTop,
            miniVideoWidthPx = miniWidth,
            miniVideoHeightPx = miniHeight,
            metadataSlideDistancePx = metadataSlide
        )
        assertEquals(miniLeft, minimized.videoTranslationX, 0.01f)
        assertEquals(miniTop - statusBar, minimized.videoTranslationY, 0.01f)
        assertEquals(miniWidth / screenWidth, minimized.videoScaleX, 0.001f)
        assertEquals(miniHeight / (screenWidth * 9f / 16f), minimized.videoScaleY, 0.001f)
        // Visual corner radius after scaleX should land exactly on MINI_PLAYER_CORNER_RADIUS_DP
        assertEquals(
            PlayerTransitionMetrics.MINI_PLAYER_CORNER_RADIUS_DP,
            minimized.videoCornerRadiusDp * minOf(minimized.videoScaleX, minimized.videoScaleY),
            0.05f
        )
        assertEquals(0f, minimized.backgroundAlpha, 0.001f)
        assertEquals(0f, minimized.metadataAlpha, 0.001f)
        assertEquals(metadataSlide, minimized.metadataTranslationY, 0.01f)
        assertEquals(0f, minimized.controlsAlpha, 0.001f)
    }

    @Test
    fun `computeExpandTransform fades controls before metadata and background during minimize`() {
        val mid = PlayerTransitionMetrics.computeExpandTransform(
            expandProgress = 0.55f,
            screenWidthPx = 1080f,
            statusBarHeightPx = 80f,
            miniVideoLeftPx = 420f,
            miniVideoTopPx = 1750f,
            miniVideoWidthPx = 620f,
            miniVideoHeightPx = 348.75f,
            metadataSlideDistancePx = 240f
        )
        assertEquals(0f, mid.controlsAlpha, 0.001f)
        assertTrue(mid.metadataAlpha in 0.25f..0.4f)
        assertTrue(mid.backgroundAlpha > mid.metadataAlpha)
    }

    @Test
    fun `computeInteractiveExpandProgress tracks downward drag and clamps cleanly`() {
        assertEquals(1f, PlayerTransitionMetrics.computeInteractiveExpandProgress(1f, 0f, 1000f), 0.001f)
        assertEquals(1f, PlayerTransitionMetrics.computeInteractiveExpandProgress(1f, -50f, 1000f), 0.001f)
        assertEquals(0.75f, PlayerTransitionMetrics.computeInteractiveExpandProgress(1f, 250f, 1000f), 0.001f)
        assertEquals(0f, PlayerTransitionMetrics.computeInteractiveExpandProgress(1f, 1500f, 1000f), 0.001f)
    }
}
