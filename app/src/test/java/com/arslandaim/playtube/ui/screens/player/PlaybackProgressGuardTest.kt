package com.arslandaim.playtube.ui.screens.player

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProgressGuardTest {

    @Test
    fun `canSaveProgressForMedia allows saving when loaded media matches target video`() {
        assertTrue(
            canSaveProgressForMedia(
                targetVideoId = "video_A",
                loadedMediaId = "video_A",
                durationMs = 240_000L,
                isLive = false
            )
        )
    }

    @Test
    fun `canSaveProgressForMedia blocks cross-video contamination when switching to a new video`() {
        assertFalse(
            canSaveProgressForMedia(
                targetVideoId = "video_B",
                loadedMediaId = "video_A",
                durationMs = 240_000L,
                isLive = false
            )
        )
    }

    @Test
    fun `canSaveProgressForMedia blocks saving after player stop clears media items`() {
        assertFalse(
            canSaveProgressForMedia(
                targetVideoId = "video_B",
                loadedMediaId = null,
                durationMs = 240_000L,
                isLive = false
            )
        )
    }

    @Test
    fun `canSaveProgressForMedia blocks live streams and invalid durations`() {
        assertFalse(
            canSaveProgressForMedia(
                targetVideoId = "live_1",
                loadedMediaId = "live_1",
                durationMs = 240_000L,
                isLive = true
            )
        )
        assertFalse(
            canSaveProgressForMedia(
                targetVideoId = "video_A",
                loadedMediaId = "video_A",
                durationMs = 0L,
                isLive = false
            )
        )
        assertFalse(
            canSaveProgressForMedia(
                targetVideoId = "video_A",
                loadedMediaId = "video_A",
                durationMs = C.TIME_UNSET,
                isLive = false
            )
        )
    }
}
