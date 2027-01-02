/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerUiHelpersTest {

    @Test
    fun formatDisplayQualityLabel_preservesFpsInAutoModeWhenStatsMatch() {
        val label = formatDisplayQualityLabel(
            preferredQuality = "Auto",
            currentQuality = "1080p60",
            activeStreamQuality = "1080p60",
            statsResolution = "1920x1080"
        )
        assertEquals("1080p60 · Auto", label)
    }

    @Test
    fun formatDisplayQualityLabel_usesActualStatsHeightWhenAbrSwitches() {
        val label = formatDisplayQualityLabel(
            preferredQuality = "Auto",
            currentQuality = "1080p60",
            activeStreamQuality = "1080p60",
            statsResolution = "1280x720"
        )
        assertEquals("720p · Auto", label)
    }

    @Test
    fun formatDisplayQualityLabel_fallsBackToActiveQualityBeforeStatsArrive() {
        val label = formatDisplayQualityLabel(
            preferredQuality = "Auto",
            currentQuality = "720p",
            activeStreamQuality = null,
            statsResolution = ""
        )
        assertEquals("720p · Auto", label)
    }

    @Test
    fun formatDisplayQualityLabel_returnsAutoWhenNoResolutionKnown() {
        val label = formatDisplayQualityLabel(
            preferredQuality = "Auto",
            currentQuality = null,
            activeStreamQuality = null,
            statsResolution = ""
        )
        assertEquals("Auto", label)
    }

    @Test
    fun formatDisplayQualityLabel_returnsManualSelectionDirectly() {
        val label = formatDisplayQualityLabel(
            preferredQuality = "1440p60",
            currentQuality = "1440p60",
            activeStreamQuality = "1440p60",
            statsResolution = "2560x1440"
        )
        assertEquals("1440p60", label)
    }

    @Test
    fun formatDisplayQualityLabel_formatsLocalDownloadsCleanly() {
        assertEquals(
            "Local · 1080p",
            formatDisplayQualityLabel(
                preferredQuality = "Auto",
                currentQuality = "Local (1080p)",
                activeStreamQuality = null,
                statsResolution = "1920x1080"
            )
        )
        assertEquals(
            "Local",
            formatDisplayQualityLabel(
                preferredQuality = "Auto",
                currentQuality = "Local",
                activeStreamQuality = null,
                statsResolution = ""
            )
        )
    }

    @Test
    fun extractVideoHashtags_prioritizesDescriptionAndDeduplicates() {
        val result = extractVideoHashtags(
            tags = listOf("android", "media3", "kotlin", "multi word tag"),
            description = "Check this out! #Android #media3 #ANDROID #compose",
            maxCount = 2
        )
        assertEquals(listOf("#Android", "#media3"), result)
    }

    @Test
    fun extractVideoHashtags_fallsBackToCleanTagsAndFiltersNoisyValues() {
        val result = extractVideoHashtags(
            tags = listOf("a", "multi word tag", "#kotlin", "jetpack_compose", "has-dash", "veryverylongtagnameexceedinglimit"),
            description = "Plain description without hashtags.",
            maxCount = 3
        )
        assertEquals(listOf("#kotlin", "#jetpack_compose"), result)
    }

    @Test
    fun extractVideoHashtags_handlesEmptyAndNullInputs() {
        assertEquals(emptyList<String>(), extractVideoHashtags(emptyList(), null))
        assertEquals(emptyList<String>(), extractVideoHashtags(listOf("   "), "", maxCount = 2))
    }

    @Test
    fun formatSingleLineCommentPreview_collapsesNewlinesAndExtraWhitespace() {
        assertEquals(
            "First line second line third line",
            formatSingleLineCommentPreview("\n  First line\n\nsecond\tline   third line  \n")
        )
        assertEquals("", formatSingleLineCommentPreview("   \n\t  "))
    }

    @Test
    fun resolveVerticalDragZone_usesFullWidthForFullscreenWhenSideGesturesDisabled() {
        assertEquals(
            VerticalDragZone.FULLSCREEN,
            resolveVerticalDragZone(dragStartX = 10f, screenWidth = 1000, areVolumeBrightnessGesturesEnabled = false)
        )
        assertEquals(
            VerticalDragZone.FULLSCREEN,
            resolveVerticalDragZone(dragStartX = 500f, screenWidth = 1000, areVolumeBrightnessGesturesEnabled = false)
        )
        assertEquals(
            VerticalDragZone.FULLSCREEN,
            resolveVerticalDragZone(dragStartX = 990f, screenWidth = 1000, areVolumeBrightnessGesturesEnabled = false)
        )
    }

    @Test
    fun resolveVerticalDragZone_partitionsLeftCenterRightWhenSideGesturesEnabled() {
        assertEquals(
            VerticalDragZone.BRIGHTNESS,
            resolveVerticalDragZone(dragStartX = 100f, screenWidth = 1000, areVolumeBrightnessGesturesEnabled = true)
        )
        assertEquals(
            VerticalDragZone.FULLSCREEN,
            resolveVerticalDragZone(dragStartX = 500f, screenWidth = 1000, areVolumeBrightnessGesturesEnabled = true)
        )
        assertEquals(
            VerticalDragZone.VOLUME,
            resolveVerticalDragZone(dragStartX = 900f, screenWidth = 1000, areVolumeBrightnessGesturesEnabled = true)
        )
    }

    @Test
    fun resolveInitialBrightnessLevel_normalizesSystemAndClampsOemRanges() {
        assertEquals(0.75f, resolveInitialBrightnessLevel(windowBrightness = 0.75f, systemBrightness = 100), 0.0001f)
        assertEquals(0.5f, resolveInitialBrightnessLevel(windowBrightness = -1f, systemBrightness = 128), 0.01f)
        assertEquals(1.0f, resolveInitialBrightnessLevel(windowBrightness = -1f, systemBrightness = 4095), 0.0001f)
        assertEquals(MIN_GESTURE_BRIGHTNESS, resolveInitialBrightnessLevel(windowBrightness = -1f, systemBrightness = 0), 0.0001f)
        assertEquals(0.5f, resolveInitialBrightnessLevel(windowBrightness = -1f, systemBrightness = null), 0.0001f)
        assertEquals(MIN_GESTURE_BRIGHTNESS, clampGestureBrightness(-0.5f), 0.0001f)
        assertEquals(1.0f, clampGestureBrightness(1.5f), 0.0001f)
    }

    @Test
    fun resolveSponsorBlockMode_mapsSkipFlagOnlyAndDisabledCleanly() {
        assertEquals(
            com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP,
            com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(skipEnabled = true, flagOnlyEnabled = false)
        )
        assertEquals(
            com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY,
            com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(skipEnabled = false, flagOnlyEnabled = true)
        )
        assertEquals(
            com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED,
            com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(skipEnabled = false, flagOnlyEnabled = false)
        )
        assertEquals(
            "Sponsored",
            com.arslandaim.playtube.domain.model.SponsorSegment("sponsor", listOf(0f, 5f), "u1").displayLabel()
        )
        assertEquals(
            "Self-Promo",
            com.arslandaim.playtube.domain.model.SponsorSegment("selfpromo", listOf(0f, 5f), "u2").displayLabel()
        )
    }
}
