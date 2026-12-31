/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.theme

import android.view.Display
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayCapabilityUtilsTest {

    @Test
    fun `evaluateAmoledCapability returns false for standard non-wide-gamut or non-HDR LCD displays`() {
        assertFalse(
            DisplayCapabilityUtils.evaluateAmoledCapability(
                isWideColorGamut = false,
                supportedHdrTypes = intArrayOf(Display.HdrCapabilities.HDR_TYPE_HDR10),
                desiredMinLuminance = 0.0f
            )
        )
        assertFalse(
            DisplayCapabilityUtils.evaluateAmoledCapability(
                isWideColorGamut = true,
                supportedHdrTypes = intArrayOf(),
                desiredMinLuminance = 0.0f
            )
        )
        // Backlit HDR LCD panel reports high black-level floor luminance (> 0.15 nits)
        assertFalse(
            DisplayCapabilityUtils.evaluateAmoledCapability(
                isWideColorGamut = true,
                supportedHdrTypes = intArrayOf(Display.HdrCapabilities.HDR_TYPE_HDR10),
                desiredMinLuminance = 0.45f
            )
        )
    }

    @Test
    fun `evaluateAmoledCapability returns true for wide-gamut HDR10 or HDR10+ AMOLED panels`() {
        assertTrue(
            DisplayCapabilityUtils.evaluateAmoledCapability(
                isWideColorGamut = true,
                supportedHdrTypes = intArrayOf(Display.HdrCapabilities.HDR_TYPE_HDR10),
                desiredMinLuminance = 0.005f
            )
        )
        assertTrue(
            DisplayCapabilityUtils.evaluateAmoledCapability(
                isWideColorGamut = true,
                supportedHdrTypes = intArrayOf(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION),
                desiredMinLuminance = 0.0f
            )
        )
    }

    @Test
    fun `buildMusicPlayerPalette stays pure black in dark mode and pure white in light mode on non-AMOLED displays`() {
        val vibrantCover = Color(0xFFE53935)
        val accent = Color(0xFF1E88E5)

        val darkNonAmoled = DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = true,
            supportsAmoledDynamicColor = false,
            artworkColor = vibrantCover,
            accentColor = accent
        )
        assertFalse(darkNonAmoled.usesDynamicArtworkTint)
        assertEquals(Color(0xFF000000), darkNonAmoled.backgroundTop)
        assertEquals(Color(0xFF000000), darkNonAmoled.backgroundMid)
        assertEquals(Color(0xFF000000), darkNonAmoled.backgroundBottom)
        assertEquals(Color(0xFFFFFFFF), darkNonAmoled.primaryText)

        val lightNonAmoled = DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = false,
            supportsAmoledDynamicColor = false,
            artworkColor = vibrantCover,
            accentColor = accent
        )
        assertFalse(lightNonAmoled.usesDynamicArtworkTint)
        assertEquals(Color(0xFFFFFFFF), lightNonAmoled.backgroundTop)
        assertEquals(Color(0xFFFFFFFF), lightNonAmoled.backgroundMid)
        assertEquals(Color(0xFFFFFFFF), lightNonAmoled.backgroundBottom)
        assertEquals(Color(0xFF0E0E11), lightNonAmoled.primaryText)
    }

    @Test
    fun `buildMusicPlayerPalette reflects artwork color on AMOLED displays while melting to pure black or white`() {
        val vibrantCover = Color(0xFF1E88E5)
        val accent = Color(0xFFE53935)

        val darkAmoled = DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = true,
            supportsAmoledDynamicColor = true,
            artworkColor = vibrantCover,
            accentColor = accent
        )
        assertTrue(darkAmoled.usesDynamicArtworkTint)
        assertNotEquals(Color(0xFF000000), darkAmoled.backgroundTop)
        assertEquals(Color(0xFF000000), darkAmoled.backgroundBottom)

        val lightAmoled = DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = false,
            supportsAmoledDynamicColor = true,
            artworkColor = vibrantCover,
            accentColor = accent
        )
        assertTrue(lightAmoled.usesDynamicArtworkTint)
        assertNotEquals(Color(0xFFFFFFFF), lightAmoled.backgroundTop)
        assertEquals(Color(0xFFFFFFFF), lightAmoled.backgroundBottom)
    }

    @Test
    fun `resolveAmbientHeaderColor disables header wash on non-AMOLED displays`() {
        val white = Color(0xFFFFFFFF)
        val black = Color(0xFF000000)
        val tint = Color(0xFFB71C1C)

        assertEquals(
            white,
            DisplayCapabilityUtils.resolveAmbientHeaderColor(
                baseBackground = white,
                tintColor = tint,
                isDarkTheme = false,
                supportsAmoledDynamicColor = false
            )
        )
        assertEquals(
            black,
            DisplayCapabilityUtils.resolveAmbientHeaderColor(
                baseBackground = black,
                tintColor = tint,
                isDarkTheme = true,
                supportsAmoledDynamicColor = false
            )
        )
        assertNotEquals(
            black,
            DisplayCapabilityUtils.resolveAmbientHeaderColor(
                baseBackground = black,
                tintColor = tint,
                isDarkTheme = true,
                supportsAmoledDynamicColor = true
            )
        )
    }
}
