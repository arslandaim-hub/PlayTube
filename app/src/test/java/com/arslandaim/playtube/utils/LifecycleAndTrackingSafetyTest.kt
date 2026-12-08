/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import android.util.Log
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LifecycleAndTrackingSafetyTest {

    private var fakeClock = 10_000L

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0
        InstantPlaybackTracker.clearForTest()
        InstantPlaybackTracker.clockMs = { fakeClock }
    }

    @After
    fun tearDown() {
        InstantPlaybackTracker.clearForTest()
        unmockkStatic(Log::class)
    }

    @Test
    fun instantPlaybackTrackerEvictsStaleAndCapsActiveSessions() {
        // Simulate 120 abandoned video taps without first frame ever rendering
        for (i in 0 until 120) {
            fakeClock += 1_000L
            InstantPlaybackTracker.onVideoTapped("vid_$i")
        }

        assertTrue(
            "Expected active sessions <= 50, was ${InstantPlaybackTracker.activeSessionCount()}",
            InstantPlaybackTracker.activeSessionCount() <= 50
        )

        // Advance past 5-minute TTL and tap one new video -> all old sessions pruned
        fakeClock += 6 * 60 * 1_000L
        InstantPlaybackTracker.onVideoTapped("fresh_vid")
        assertEquals(1, InstantPlaybackTracker.activeSessionCount())

        // Completing first frame removes the session
        InstantPlaybackTracker.onFirstFrameRendered("fresh_vid")
        assertEquals(0, InstantPlaybackTracker.activeSessionCount())
    }

    @Test
    fun audioEnhancerManagerReleaseIsIdempotentWithoutSession() {
        val manager = AudioEnhancerManager()
        manager.release()
        manager.release()
        manager.setBoostLevel(VolumeBoostLevel.MEDIUM)
        manager.release()
    }
}
