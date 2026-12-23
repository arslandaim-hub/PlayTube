/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.VideoUtils
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks whether [BandwidthMeter] has observed enough real network media transfer bytes
 * to trust its bitrate estimate over cold-start heuristics.
 */
@OptIn(UnstableApi::class)
@Singleton
class BandwidthSampleTracker @Inject constructor(
    private val bandwidthMeter: BandwidthMeter
) {
    private val cumulativeBytes = AtomicLong(0L)
    private val measured = AtomicBoolean(false)

    private val listener = BandwidthMeter.EventListener { _, bytesTransferred, bitrateEstimate ->
        if (bytesTransferred > 0L && bitrateEstimate > 0L) {
            val total = cumulativeBytes.addAndGet(bytesTransferred)
            if (total >= AutoQualityPolicy.MIN_MEASURED_BYTES) {
                measured.set(true)
            }
        }
    }

    init {
        runCatching {
            bandwidthMeter.addEventListener(Handler(Looper.getMainLooper()), listener)
        }
    }

    val hasMeasuredBandwidth: Boolean
        get() = measured.get()

    val bitrateEstimate: Long
        get() = bandwidthMeter.bitrateEstimate
}

/**
 * Pure, deterministic policy for Auto video quality selection and mid-playback ABR decisions.
 *
 * Key guarantees:
 * - Never forces a low-quality startup tier (144p/240p/360p) when cold-starting or with 0ms buffer.
 * - Jumps directly to the highest sustainable resolution on upgrade instead of stepping rung-by-rung.
 * - Guards against false-positive downgrades during startup, immediately after seek, or near video end.
 */
object AutoQualityPolicy {
    const val AUTO_MAX_HEIGHT = 1080
    const val MIN_MEASURED_BYTES = 128 * 1024L
    const val UPGRADE_HYSTERESIS_FACTOR = 1.35
    const val HIGH_FPS_HEADROOM_FACTOR = 1.35
    const val MAX_AUTO_UPGRADES_PER_VIDEO = 2

    const val STARTUP_OR_SEEK_DOWNGRADE_GRACE_MS = 8_000L
    const val BUFFERING_WATCHDOG_GRACE_MS = 4_500L
    const val BUFFERING_WATCHDOG_STALL_MS = 3_500L
    const val DASH_BUFFERING_WATCHDOG_STALL_MS = 4_000L
    const val UPGRADE_COOLDOWN_MS = 15_000L
    const val POST_DOWNGRADE_UPGRADE_COOLDOWN_MS = 30_000L
    const val MIN_BUFFER_FOR_UPGRADE_MS = 15_000L
    const val MIN_REMAINING_FOR_UPGRADE_MS = 20_000L
    const val END_OF_VIDEO_GUARD_MS = 4_000L
    const val LOW_BUFFER_THRESHOLD_MS = 1_800L
    const val CRITICAL_BUFFER_THRESHOLD_MS = 700L
    const val REQUIRED_CONSECUTIVE_LOW_BUFFER_TICKS = 2

    fun requiredBitrateForHeight(height: Int): Long = when {
        height >= 2160 -> Constants.QualityThresholds.P2160
        height >= 1440 -> Constants.QualityThresholds.P1440
        height >= 1080 -> Constants.QualityThresholds.P1080
        height >= 720 -> Constants.QualityThresholds.P720
        height >= 480 -> Constants.QualityThresholds.P480
        height >= 360 -> Constants.QualityThresholds.P360
        height >= 240 -> 280_000L
        else -> Constants.QualityThresholds.P144
    }

    fun targetHeightForBandwidth(
        bandwidthEstimateBps: Long,
        maxHeight: Int = AUTO_MAX_HEIGHT
    ): Int {
        val raw = when {
            bandwidthEstimateBps >= Constants.QualityThresholds.P2160 -> 2160
            bandwidthEstimateBps >= Constants.QualityThresholds.P1440 -> 1440
            bandwidthEstimateBps >= Constants.QualityThresholds.P1080 -> 1080
            bandwidthEstimateBps >= Constants.QualityThresholds.P720 -> 720
            bandwidthEstimateBps >= Constants.QualityThresholds.P480 -> 480
            bandwidthEstimateBps >= Constants.QualityThresholds.P360 -> 360
            bandwidthEstimateBps >= 280_000L -> 240
            else -> 144
        }
        return raw.coerceAtMost(maxHeight)
    }

    fun selectInitialStream(
        streams: List<StreamItem>,
        bandwidthEstimateBps: Long,
        hasMeasuredBandwidth: Boolean,
        isMobileData: Boolean
    ): StreamItem? {
        if (streams.isEmpty()) return null

        val targetMaxHeight = if (hasMeasuredBandwidth && bandwidthEstimateBps > 0L) {
            targetHeightForBandwidth(bandwidthEstimateBps, AUTO_MAX_HEIGHT)
        } else {
            val coldStartFloor = if (isMobileData) 480 else 720
            val coldStartCap = if (isMobileData) 720 else AUTO_MAX_HEIGHT
            if (bandwidthEstimateBps > 0L) {
                targetHeightForBandwidth(bandwidthEstimateBps, coldStartCap)
                    .coerceAtLeast(coldStartFloor)
            } else {
                coldStartFloor
            }
        }

        val allowHighFps = hasMeasuredBandwidth &&
            targetMaxHeight >= 720 &&
            bandwidthEstimateBps >= (requiredBitrateForHeight(targetMaxHeight) * HIGH_FPS_HEADROOM_FACTOR).toLong()

        return pickBestStreamWithinHeight(
            streams = streams,
            maxHeight = targetMaxHeight,
            allowHighFps = allowHighFps
        )
    }

    /**
     * Selects a fast-start maximum height cap for initial Auto DASH playback so Segment 0
     * downloads rapidly before first frame instead of stalling on an optimistic 1080p60 chunk.
     * Once playback reaches STATE_READY / first frame, the cap is lifted to [AUTO_MAX_HEIGHT]
     * so Media3's AdaptiveTrackSelection scales smoothly based on real measured throughput.
     */
    fun selectInitialAutoDashMaxHeight(
        bandwidthEstimateBps: Long,
        hasMeasuredBandwidth: Boolean,
        isMobileData: Boolean
    ): Int {
        if (hasMeasuredBandwidth && bandwidthEstimateBps > 0L) {
            return targetHeightForBandwidth(bandwidthEstimateBps, AUTO_MAX_HEIGHT)
                .coerceAtLeast(360)
        }
        return if (isMobileData) 480 else 720
    }

    /**
     * Steps down the active Auto DASH max-height cap in-place during a buffering stall.
     * Returns null when already at or below the lowest available rung.
     */
    fun selectNextLowerDashCap(
        currentCapHeight: Int,
        availableHeights: List<Int>
    ): Int? {
        val sortedUnique = availableHeights
            .filter { it > 0 }
            .distinct()
            .sorted()
        val candidatePool = sortedUnique.ifEmpty { listOf(144, 240, 360, 480, 720, 1080) }
        return candidatePool.lastOrNull { it < currentCapHeight }
    }

    fun selectUpgradeStream(
        streams: List<StreamItem>,
        currentHeight: Int,
        bandwidthEstimateBps: Long,
        hasMeasuredBandwidth: Boolean,
        bufferedAheadMs: Long,
        remainingDurationMs: Long,
        timeSinceLastSwitchMs: Long,
        lastSwitchWasDowngrade: Boolean,
        upgradesPerformedForVideo: Int
    ): StreamItem? {
        if (streams.isEmpty()) return null
        if (!hasMeasuredBandwidth || bandwidthEstimateBps <= 0L) return null
        if (currentHeight <= 0 || currentHeight >= AUTO_MAX_HEIGHT) return null
        if (upgradesPerformedForVideo >= MAX_AUTO_UPGRADES_PER_VIDEO) return null
        if (bufferedAheadMs < MIN_BUFFER_FOR_UPGRADE_MS) return null
        if (remainingDurationMs in 1 until MIN_REMAINING_FOR_UPGRADE_MS) return null

        val requiredCooldown = if (lastSwitchWasDowngrade) {
            POST_DOWNGRADE_UPGRADE_COOLDOWN_MS
        } else {
            UPGRADE_COOLDOWN_MS
        }
        if (timeSinceLastSwitchMs < requiredCooldown) return null

        // Jump directly to the highest sustainable resolution (<= AUTO_MAX_HEIGHT) in a single switch.
        val sustainableTargetHeight = streams
            .map { VideoUtils.parseResolutionHeight(it.quality) }
            .filter { it in (currentHeight + 1)..AUTO_MAX_HEIGHT }
            .distinct()
            .filter { height ->
                val upgradeThreshold = (requiredBitrateForHeight(height) * UPGRADE_HYSTERESIS_FACTOR).toLong()
                bandwidthEstimateBps >= upgradeThreshold
            }
            .maxOrNull() ?: return null

        val allowHighFps = sustainableTargetHeight >= 720 &&
            bandwidthEstimateBps >= (requiredBitrateForHeight(sustainableTargetHeight) * UPGRADE_HYSTERESIS_FACTOR * 1.15).toLong()

        return pickStreamAtExactHeight(streams, sustainableTargetHeight, allowHighFps)
    }

    fun selectDowngradeStream(
        streams: List<StreamItem>,
        currentHeight: Int,
        bandwidthEstimateBps: Long,
        hasMeasuredBandwidth: Boolean
    ): StreamItem? {
        if (streams.isEmpty() || currentHeight <= 144) return null

        val lowerStreams = streams.filter {
            VideoUtils.parseResolutionHeight(it.quality) in 1 until currentHeight
        }
        if (lowerStreams.isEmpty()) return null

        val targetHeight = if (hasMeasuredBandwidth && bandwidthEstimateBps > 0L) {
            val sustainable = targetHeightForBandwidth(bandwidthEstimateBps, currentHeight - 1)
            lowerStreams
                .map { VideoUtils.parseResolutionHeight(it.quality) }
                .filter { it <= sustainable }
                .maxOrNull()
                ?: lowerStreams.maxOf { VideoUtils.parseResolutionHeight(it.quality) }
        } else {
            lowerStreams.maxOf { VideoUtils.parseResolutionHeight(it.quality) }
        }

        return pickStreamAtExactHeight(lowerStreams, targetHeight, allowHighFps = false)
    }

    fun isNearEndOfVideo(
        currentPositionMs: Long,
        bufferedPositionMs: Long,
        durationMs: Long
    ): Boolean {
        if (durationMs <= 0L) return false
        val remainingMs = (durationMs - currentPositionMs).coerceAtLeast(0L)
        if (remainingMs <= END_OF_VIDEO_GUARD_MS) return true
        return bufferedPositionMs >= durationMs - 1_000L
    }

    fun shouldDowngradeForLowBuffer(
        currentHeight: Int,
        currentPositionMs: Long,
        bufferedPositionMs: Long,
        durationMs: Long,
        timeSinceLastDisruptionMs: Long,
        consecutiveLowBufferTicks: Int,
        bandwidthEstimateBps: Long,
        hasMeasuredBandwidth: Boolean
    ): Boolean {
        if (currentHeight <= 144) return false
        if (timeSinceLastDisruptionMs < STARTUP_OR_SEEK_DOWNGRADE_GRACE_MS) return false
        if (isNearEndOfVideo(currentPositionMs, bufferedPositionMs, durationMs)) return false
        if (consecutiveLowBufferTicks < REQUIRED_CONSECUTIVE_LOW_BUFFER_TICKS) return false

        val bufferedAheadMs = (bufferedPositionMs - currentPositionMs).coerceAtLeast(0L)
        if (bufferedAheadMs >= LOW_BUFFER_THRESHOLD_MS) return false

        val requiredBw = requiredBitrateForHeight(currentHeight)
        return bufferedAheadMs < CRITICAL_BUFFER_THRESHOLD_MS ||
            (hasMeasuredBandwidth && bandwidthEstimateBps in 1 until requiredBw)
    }

    private fun pickBestStreamWithinHeight(
        streams: List<StreamItem>,
        maxHeight: Int,
        allowHighFps: Boolean
    ): StreamItem? {
        val sortedStreams = streams.sortedWith(
            compareBy<StreamItem> { VideoUtils.parseResolutionHeight(it.quality) }
                .thenBy { if (VideoUtils.isHighFrameRate(it.quality)) 1 else 0 }
        )

        val matchingWithinCap = sortedStreams.filter {
            VideoUtils.parseResolutionHeight(it.quality) in 1..maxHeight
        }
        if (matchingWithinCap.isNotEmpty()) {
            val bestHeight = VideoUtils.parseResolutionHeight(matchingWithinCap.last().quality)
            return pickStreamAtExactHeight(matchingWithinCap, bestHeight, allowHighFps && bestHeight >= 720)
        }

        val withValidHeight = sortedStreams.filter { VideoUtils.parseResolutionHeight(it.quality) > 0 }
        if (withValidHeight.isNotEmpty()) {
            val lowestHeight = VideoUtils.parseResolutionHeight(withValidHeight.first().quality)
            return pickStreamAtExactHeight(withValidHeight, lowestHeight, allowHighFps = false)
        }

        return streams.firstOrNull()
    }

    private fun pickStreamAtExactHeight(
        streams: List<StreamItem>,
        targetHeight: Int,
        allowHighFps: Boolean
    ): StreamItem? {
        val candidates = streams
            .filter { VideoUtils.parseResolutionHeight(it.quality) == targetHeight }
            .sortedBy { if (VideoUtils.isHighFrameRate(it.quality)) 1 else 0 }
        if (candidates.isEmpty()) return null
        return if (allowHighFps) candidates.lastOrNull() else candidates.firstOrNull()
    }
}
