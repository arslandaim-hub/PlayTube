/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.music

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAudioCoordinatorTest {

    @Test
    fun `music and video playback mutually pause each other and honor unregister`() {
        val coordinator = MediaAudioCoordinator()
        var videoPauseCount = 0
        var musicPauseCount = 0

        val unregisterVideo = coordinator.registerVideoPauser { videoPauseCount++ }
        val unregisterMusic = coordinator.registerMusicPauser { musicPauseCount++ }

        coordinator.onMusicPlaybackStarted()
        assertEquals(1, videoPauseCount)
        assertEquals(0, musicPauseCount)

        coordinator.onVideoPlaybackStarted()
        assertEquals(1, videoPauseCount)
        assertEquals(1, musicPauseCount)

        unregisterVideo()
        unregisterMusic()

        coordinator.onMusicPlaybackStarted()
        coordinator.onVideoPlaybackStarted()
        assertEquals(1, videoPauseCount)
        assertEquals(1, musicPauseCount)
    }
}
