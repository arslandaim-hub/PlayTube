/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.theme

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Hardware display capability and theme-aware surface color policy for PlayTube.
 *
 * Ensures:
 * 1. Dynamic artwork-derived background tinting is strictly enabled ONLY on devices
 *    with AMOLED/OLED display hardware (wide color gamut + HDR10/HDR10+/Dolby Vision
 *    with low black-level minimum luminance), and remains completely OFF on standard
 *    LCD / non-AMOLED displays.
 * 2. Both Light Mode (pure white) and Dark Mode (pure black) maintain flagship contrast
 *    and strict adherence to the active app theme.
 */
object DisplayCapabilityUtils {

    private const val MAX_OLED_MIN_LUMINANCE_NITS = 0.15f
    private const val HDR_TYPE_HDR10_PLUS_COMPAT = 4 // Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS (API 29+)

    /**
     * Detects whether the device's primary display hardware has AMOLED/OLED capabilities.
     */
    fun isAmoledDisplay(context: Context): Boolean {
        return runCatching {
            val display = resolvePrimaryDisplay(context) ?: return false
            val isWideColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                display.isWideColorGamut
            } else {
                false
            }
            val hdrCapabilities = display.hdrCapabilities
            val supportedHdrTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                display.mode.supportedHdrTypes
            } else {
                @Suppress("DEPRECATION")
                hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
            }
            val desiredMinLuminance = hdrCapabilities?.desiredMinLuminance ?: 0f

            evaluateAmoledCapability(
                isWideColorGamut = isWideColor,
                supportedHdrTypes = supportedHdrTypes,
                desiredMinLuminance = desiredMinLuminance
            )
        }.getOrDefault(false)
    }

    private fun resolvePrimaryDisplay(context: Context): Display? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.display }.getOrNull()?.let { return it }
        }
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return dm?.getDisplay(Display.DEFAULT_DISPLAY)
    }

    /**
     * Pure deterministic hardware evaluator (internal for unit testing).
     *
     * True AMOLED/OLED panels report Wide Color Gamut (DCI-P3) alongside high-contrast
     * HDR10 / HDR10+ / Dolby Vision support, and self-emissive black levels
     * (`desiredMinLuminance` near 0 nits or unset/0f; backlit LCD panels with HDR report
     * elevated floor luminance > 0.15 nits).
     */
    internal fun evaluateAmoledCapability(
        isWideColorGamut: Boolean,
        supportedHdrTypes: IntArray,
        desiredMinLuminance: Float
    ): Boolean {
        if (!isWideColorGamut) return false
        val hasHighContrastHdr = supportedHdrTypes.any { type ->
            type == Display.HdrCapabilities.HDR_TYPE_HDR10 ||
                type == HDR_TYPE_HDR10_PLUS_COMPAT ||
                type == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION
        }
        if (!hasHighContrastHdr) return false
        if (desiredMinLuminance.isFinite() && desiredMinLuminance > MAX_OLED_MIN_LUMINANCE_NITS) {
            return false
        }
        return true
    }

    /**
     * Builds a cohesive, contrast-verified surface palette for Music Player & Audio surfaces.
     *
     * - When [supportsAmoledDynamicColor] is false (non-AMOLED display):
     *   - Dark theme -> pure black (`#000000`) background, crisp neutral elevated surfaces.
     *   - Light theme -> pure white (`#FFFFFF`) background, crisp neutral light surfaces.
     *   - Zero artwork color tinting.
     * - When [supportsAmoledDynamicColor] is true (AMOLED display) and [artworkColor] is available:
     *   - Dark theme -> tasteful HSV-refined artwork glow at top melting seamlessly into true `#000000` black.
     *   - Light theme -> refined high-luminance tonal tint at top melting cleanly into pure `#FFFFFF` white.
     */
    fun buildMusicPlayerPalette(
        isDarkTheme: Boolean,
        supportsAmoledDynamicColor: Boolean,
        artworkColor: Color?,
        accentColor: Color
    ): MusicPlayerSurfacePalette {
        val dynamicArtwork = if (supportsAmoledDynamicColor) artworkColor else null
        val useDynamicArtwork = dynamicArtwork != null

        return if (isDarkTheme) {
            val baseBg = Color(0xFF000000)
            val refined = dynamicArtwork?.let { refineArtworkColorForDarkAmoled(it) }
            val topBg = if (refined != null) blendColors(refined, baseBg, 0.34f) else baseBg
            val midBg = if (refined != null) blendColors(refined, baseBg, 0.78f) else baseBg
            val sheetBg = if (refined != null) blendColors(refined, Color(0xFF0B0B0D), 0.84f) else Color(0xFF0F0F12)
            val miniBarBg = if (refined != null) blendColors(refined, Color(0xFF101014), 0.82f) else Color(0xFF121215)

            MusicPlayerSurfacePalette(
                isDark = true,
                usesDynamicArtworkTint = useDynamicArtwork,
                backgroundTop = topBg,
                backgroundMid = midBg,
                backgroundBottom = baseBg,
                miniPlayerBackground = miniBarBg,
                miniPlayerDivider = Color.White.copy(alpha = 0.08f),
                sheetBackground = sheetBg,
                surfacePill = Color.White.copy(alpha = 0.09f),
                surfacePillSelected = Color.White.copy(alpha = 0.18f),
                primaryText = Color(0xFFFFFFFF),
                secondaryText = Color(0xFFB3B3BC),
                tertiaryText = Color(0xFF82828E),
                iconTint = Color(0xFFF5F5F8),
                playButtonContainer = Color(0xFFFFFFFF),
                playButtonContent = Color(0xFF000000),
                progressTrack = Color.White.copy(alpha = 0.18f),
                progressBuffered = Color.White.copy(alpha = 0.32f),
                progressActive = Color(0xFFFFFFFF),
                accent = accentColor
            )
        } else {
            val baseBg = Color(0xFFFFFFFF)
            val refined = dynamicArtwork?.let { refineArtworkColorForLightAmoled(it) }
            val topBg = if (refined != null) blendColors(refined, baseBg, 0.76f) else baseBg
            val midBg = if (refined != null) blendColors(refined, baseBg, 0.91f) else baseBg
            val sheetBg = if (refined != null) blendColors(refined, Color(0xFFF7F7FA), 0.92f) else Color(0xFFF8F8FA)
            val miniBarBg = if (refined != null) blendColors(refined, Color(0xFFFFFFFF), 0.90f) else Color(0xFFFFFFFF)

            MusicPlayerSurfacePalette(
                isDark = false,
                usesDynamicArtworkTint = useDynamicArtwork,
                backgroundTop = topBg,
                backgroundMid = midBg,
                backgroundBottom = baseBg,
                miniPlayerBackground = miniBarBg,
                miniPlayerDivider = Color.Black.copy(alpha = 0.08f),
                sheetBackground = sheetBg,
                surfacePill = Color.Black.copy(alpha = 0.055f),
                surfacePillSelected = Color.Black.copy(alpha = 0.12f),
                primaryText = Color(0xFF0E0E11),
                secondaryText = Color(0xFF5A5C66),
                tertiaryText = Color(0xFF838694),
                iconTint = Color(0xFF141418),
                playButtonContainer = Color(0xFF0E0E11),
                playButtonContent = Color(0xFFFFFFFF),
                progressTrack = Color.Black.copy(alpha = 0.12f),
                progressBuffered = Color.Black.copy(alpha = 0.22f),
                progressActive = Color(0xFF0E0E11),
                accent = accentColor
            )
        }
    }

    /**
     * Resolves a screen-level top ambient wash color strictly gated by AMOLED display hardware.
     *
     * On non-AMOLED panels, returns [baseBackground] unchanged so surfaces remain crisp
     * pure white in Light Mode and pure black / dark theme in Dark Mode without tinted washes.
     */
    fun resolveAmbientHeaderColor(
        baseBackground: Color,
        tintColor: Color?,
        isDarkTheme: Boolean,
        supportsAmoledDynamicColor: Boolean
    ): Color {
        if (!supportsAmoledDynamicColor || tintColor == null) return baseBackground
        return if (isDarkTheme) {
            val refined = refineArtworkColorForDarkAmoled(tintColor)
            blendColors(refined, baseBackground, 0.62f)
        } else {
            val refined = refineArtworkColorForLightAmoled(tintColor)
            blendColors(refined, baseBackground, 0.86f)
        }
    }

    /**
     * Clamps extracted artwork color into a rich, tasteful dark-mode range so bright neon
     * covers never wash out text and muddy browns stay refined.
     */
    internal fun refineArtworkColorForDarkAmoled(color: Color): Color {
        val (h, s, v) = rgbToHsv(color.red, color.green, color.blue)
        return hsvToColor(
            h = h,
            s = s.coerceIn(0.24f, 0.62f),
            v = v.coerceIn(0.18f, 0.34f)
        )
    }

    /**
     * Clamps extracted artwork color into a clean, crisp light-mode tint that preserves
     * high contrast against dark typography.
     */
    internal fun refineArtworkColorForLightAmoled(color: Color): Color {
        val (h, s, v) = rgbToHsv(color.red, color.green, color.blue)
        return hsvToColor(
            h = h,
            s = s.coerceIn(0.16f, 0.42f),
            v = v.coerceIn(0.76f, 0.92f)
        )
    }

    private fun rgbToHsv(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val delta = maxC - minC
        val h = when {
            delta <= 0.0001f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val s = if (maxC <= 0.0001f) 0f else delta / maxC
        return Triple(h, s, maxC)
    }

    private fun hsvToColor(h: Float, s: Float, v: Float): Color {
        val c = v * s
        val x = c * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    internal fun blendColors(from: Color, to: Color, ratio: Float): Color {
        val t = ratio.coerceIn(0f, 1f)
        return Color(
            red = from.red * (1f - t) + to.red * t,
            green = from.green * (1f - t) + to.green * t,
            blue = from.blue * (1f - t) + to.blue * t,
            alpha = 1f
        )
    }
}

@Immutable
data class MusicPlayerSurfacePalette(
    val isDark: Boolean,
    val usesDynamicArtworkTint: Boolean,
    val backgroundTop: Color,
    val backgroundMid: Color,
    val backgroundBottom: Color,
    val miniPlayerBackground: Color,
    val miniPlayerDivider: Color,
    val sheetBackground: Color,
    val surfacePill: Color,
    val surfacePillSelected: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color,
    val iconTint: Color,
    val playButtonContainer: Color,
    val playButtonContent: Color,
    val progressTrack: Color,
    val progressBuffered: Color,
    val progressActive: Color,
    val accent: Color
)

/**
 * True when the current device hardware supports AMOLED/OLED dynamic artwork tinting.
 * Provided app-wide by [PlayTubeTheme].
 */
val LocalIsAmoledDisplay = staticCompositionLocalOf { false }

/**
 * True when PlayTube is currently rendering in a dark theme (Dark or OLED).
 * Provided app-wide by [PlayTubeTheme].
 */
val LocalIsDarkTheme = staticCompositionLocalOf { false }
