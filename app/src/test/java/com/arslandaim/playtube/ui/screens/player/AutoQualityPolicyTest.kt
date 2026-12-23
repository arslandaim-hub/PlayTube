/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import com.arslandaim.playtube.domain.model.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoQualityPolicyTest {

    private fun stream(quality: String, adaptive: Boolean = true) = StreamItem(
        url = "https://example.com/$quality.mp4",
        quality = quality,
        format = "mp4",
        isAdaptive = adaptive
    )

    private val standardLadder = listOf(
        stream("144p"),
        stream("240p"),
        stream("360p", adaptive = false),
        stream("480p"),
        stream("720p"),
        stream("720p60"),
        stream("1080p"),
        stream("1080p60"),
        stream("1440p"),
        stream("2160p")
    )

    @Test
    fun `selectInitialStream on cold-start Wi-Fi avoids low quality tiers despite pessimistic default estimate`() {
        val selectedLowDefault = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 450_000L,
            hasMeasuredBandwidth = false,
            isMobileData = false
        )
        assertEquals("720p", selectedLowDefault?.quality)

        val selectedZeroDefault = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 0L,
            hasMeasuredBandwidth = false,
            isMobileData = false
        )
        assertEquals("720p", selectedZeroDefault?.quality)

        val selectedHighDefault = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 8_000_000L,
            hasMeasuredBandwidth = false,
            isMobileData = false
        )
        // Cold start does not select 60fps before real bytes are measured
        assertEquals("1080p", selectedHighDefault?.quality)
    }

    @Test
    fun `selectInitialStream on cold-start mobile data uses 480p floor and 720p cap`() {
        val selectedLowDefault = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 400_000L,
            hasMeasuredBandwidth = false,
            isMobileData = true
        )
        assertEquals("480p", selectedLowDefault?.quality)

        val selectedHighDefault = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 12_000_000L,
            hasMeasuredBandwidth = false,
            isMobileData = true
        )
        assertEquals("720p", selectedHighDefault?.quality)
    }

    @Test
    fun `selectInitialStream with measured bandwidth selects sustainable resolution capped at 1080p`() {
        val slow = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 400_000L,
            hasMeasuredBandwidth = true,
            isMobileData = false
        )
        assertEquals("240p", slow?.quality)

        val moderate1080 = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 5_500_000L,
            hasMeasuredBandwidth = true,
            isMobileData = false
        )
        assertEquals("1080p", moderate1080?.quality)

        val fast = AutoQualityPolicy.selectInitialStream(
            streams = standardLadder,
            bandwidthEstimateBps = 20_000_000L,
            hasMeasuredBandwidth = true,
            isMobileData = false
        )
        assertEquals("1080p60", fast?.quality)
    }

    @Test
    fun `selectInitialStream handles live non-numeric quality streams`() {
        val liveStreams = listOf(stream("Auto (Live)", adaptive = false))
        val selected = AutoQualityPolicy.selectInitialStream(
            streams = liveStreams,
            bandwidthEstimateBps = 0L,
            hasMeasuredBandwidth = false,
            isMobileData = false
        )
        assertNotNull(selected)
        assertEquals("Auto (Live)", selected?.quality)
    }

    @Test
    fun `selectUpgradeStream jumps directly to highest sustainable quality without stepping rung-by-rung`() {
        val upgraded = AutoQualityPolicy.selectUpgradeStream(
            streams = standardLadder,
            currentHeight = 360,
            bandwidthEstimateBps = 10_000_000L,
            hasMeasuredBandwidth = true,
            bufferedAheadMs = 20_000L,
            remainingDurationMs = 120_000L,
            timeSinceLastSwitchMs = 20_000L,
            lastSwitchWasDowngrade = false,
            upgradesPerformedForVideo = 0
        )
        assertEquals("1080p60", upgraded?.quality)
    }

    @Test
    fun `selectUpgradeStream enforces unmeasured guard, cooldown, buffer, upgrade cap, and remaining duration`() {
        // Unmeasured bandwidth -> no upgrade
        assertNull(
            AutoQualityPolicy.selectUpgradeStream(
                streams = standardLadder,
                currentHeight = 480,
                bandwidthEstimateBps = 10_000_000L,
                hasMeasuredBandwidth = false,
                bufferedAheadMs = 20_000L,
                remainingDurationMs = 120_000L,
                timeSinceLastSwitchMs = 30_000L,
                lastSwitchWasDowngrade = false,
                upgradesPerformedForVideo = 0
            )
        )

        // Insufficient buffer (< 15s) -> no upgrade
        assertNull(
            AutoQualityPolicy.selectUpgradeStream(
                streams = standardLadder,
                currentHeight = 480,
                bandwidthEstimateBps = 10_000_000L,
                hasMeasuredBandwidth = true,
                bufferedAheadMs = 10_000L,
                remainingDurationMs = 120_000L,
                timeSinceLastSwitchMs = 30_000L,
                lastSwitchWasDowngrade = false,
                upgradesPerformedForVideo = 0
            )
        )

        // Post-downgrade cooldown (30s required, only 20s elapsed) -> no upgrade
        assertNull(
            AutoQualityPolicy.selectUpgradeStream(
                streams = standardLadder,
                currentHeight = 480,
                bandwidthEstimateBps = 10_000_000L,
                hasMeasuredBandwidth = true,
                bufferedAheadMs = 20_000L,
                remainingDurationMs = 120_000L,
                timeSinceLastSwitchMs = 20_000L,
                lastSwitchWasDowngrade = true,
                upgradesPerformedForVideo = 0
            )
        )

        // Upgrade cap reached -> no upgrade
        assertNull(
            AutoQualityPolicy.selectUpgradeStream(
                streams = standardLadder,
                currentHeight = 480,
                bandwidthEstimateBps = 10_000_000L,
                hasMeasuredBandwidth = true,
                bufferedAheadMs = 20_000L,
                remainingDurationMs = 120_000L,
                timeSinceLastSwitchMs = 40_000L,
                lastSwitchWasDowngrade = false,
                upgradesPerformedForVideo = AutoQualityPolicy.MAX_AUTO_UPGRADES_PER_VIDEO
            )
        )

        // Near end of video (< 20s left) -> no upgrade
        assertNull(
            AutoQualityPolicy.selectUpgradeStream(
                streams = standardLadder,
                currentHeight = 480,
                bandwidthEstimateBps = 10_000_000L,
                hasMeasuredBandwidth = true,
                bufferedAheadMs = 18_000L,
                remainingDurationMs = 15_000L,
                timeSinceLastSwitchMs = 40_000L,
                lastSwitchWasDowngrade = false,
                upgradesPerformedForVideo = 0
            )
        )
    }

    @Test
    fun `shouldDowngradeForLowBuffer guards startup, seek grace, end of video, and transient dips`() {
        // During startup/seek grace (< 8s) -> false
        assertFalse(
            AutoQualityPolicy.shouldDowngradeForLowBuffer(
                currentHeight = 720,
                currentPositionMs = 2_000L,
                bufferedPositionMs = 2_400L,
                durationMs = 180_000L,
                timeSinceLastDisruptionMs = 3_000L,
                consecutiveLowBufferTicks = 3,
                bandwidthEstimateBps = 500_000L,
                hasMeasuredBandwidth = true
            )
        )

        // Near end of video -> false
        assertFalse(
            AutoQualityPolicy.shouldDowngradeForLowBuffer(
                currentHeight = 720,
                currentPositionMs = 178_000L,
                bufferedPositionMs = 180_000L,
                durationMs = 180_000L,
                timeSinceLastDisruptionMs = 30_000L,
                consecutiveLowBufferTicks = 4,
                bandwidthEstimateBps = 500_000L,
                hasMeasuredBandwidth = true
            )
        )

        // Buffered all the way to end of video -> false
        assertFalse(
            AutoQualityPolicy.shouldDowngradeForLowBuffer(
                currentHeight = 720,
                currentPositionMs = 173_000L,
                bufferedPositionMs = 179_500L,
                durationMs = 180_000L,
                timeSinceLastDisruptionMs = 30_000L,
                consecutiveLowBufferTicks = 3,
                bandwidthEstimateBps = 500_000L,
                hasMeasuredBandwidth = true
            )
        )

        // Single low-buffer tick (transient) -> false
        assertFalse(
            AutoQualityPolicy.shouldDowngradeForLowBuffer(
                currentHeight = 720,
                currentPositionMs = 40_000L,
                bufferedPositionMs = 40_500L,
                durationMs = 180_000L,
                timeSinceLastDisruptionMs = 20_000L,
                consecutiveLowBufferTicks = 1,
                bandwidthEstimateBps = 500_000L,
                hasMeasuredBandwidth = true
            )
        )

        // Sustained underrun after grace period with insufficient bandwidth -> true
        assertTrue(
            AutoQualityPolicy.shouldDowngradeForLowBuffer(
                currentHeight = 720,
                currentPositionMs = 40_000L,
                bufferedPositionMs = 41_200L,
                durationMs = 180_000L,
                timeSinceLastDisruptionMs = 20_000L,
                consecutiveLowBufferTicks = 2,
                bandwidthEstimateBps = 900_000L,
                hasMeasuredBandwidth = true
            )
        )
    }

    @Test
    fun `selectDowngradeStream drops directly to sustainable lower resolution when measured`() {
        val downgradedMeasured = AutoQualityPolicy.selectDowngradeStream(
            streams = standardLadder,
            currentHeight = 1080,
            bandwidthEstimateBps = 1_100_000L,
            hasMeasuredBandwidth = true
        )
        assertEquals("480p", downgradedMeasured?.quality)

        val downgradedUnmeasured = AutoQualityPolicy.selectDowngradeStream(
            streams = standardLadder,
            currentHeight = 1080,
            bandwidthEstimateBps = 0L,
            hasMeasuredBandwidth = false
        )
        assertEquals("720p", downgradedUnmeasured?.quality)
    }

    @Test
    fun `selectInitialAutoDashMaxHeight caps cold start for fast first frame and honors measured bandwidth`() {
        assertEquals(
            720,
            AutoQualityPolicy.selectInitialAutoDashMaxHeight(
                bandwidthEstimateBps = 12_000_000L,
                hasMeasuredBandwidth = false,
                isMobileData = false
            )
        )
        assertEquals(
            480,
            AutoQualityPolicy.selectInitialAutoDashMaxHeight(
                bandwidthEstimateBps = 12_000_000L,
                hasMeasuredBandwidth = false,
                isMobileData = true
            )
        )
        assertEquals(
            1080,
            AutoQualityPolicy.selectInitialAutoDashMaxHeight(
                bandwidthEstimateBps = 10_000_000L,
                hasMeasuredBandwidth = true,
                isMobileData = false
            )
        )
        assertEquals(
            480,
            AutoQualityPolicy.selectInitialAutoDashMaxHeight(
                bandwidthEstimateBps = 1_200_000L,
                hasMeasuredBandwidth = true,
                isMobileData = false
            )
        )
    }

    @Test
    fun `selectNextLowerDashCap steps down cleanly and returns null at lowest rung`() {
        val heights = listOf(360, 480, 720, 1080)
        assertEquals(720, AutoQualityPolicy.selectNextLowerDashCap(1080, heights))
        assertEquals(480, AutoQualityPolicy.selectNextLowerDashCap(720, heights))
        assertEquals(360, AutoQualityPolicy.selectNextLowerDashCap(480, heights))
        assertNull(AutoQualityPolicy.selectNextLowerDashCap(360, heights))
    }
}
