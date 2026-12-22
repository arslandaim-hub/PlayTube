/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class ShortsPlayerPoolTest {

    @Test
    fun `parseStreamHeight extracts vertical resolution without concatenating framerate digits`() {
        assertEquals(1080, ShortsPlayerPool.parseStreamHeight("1080p"))
        assertEquals(1080, ShortsPlayerPool.parseStreamHeight("1080p60"))
        assertEquals(720, ShortsPlayerPool.parseStreamHeight("720p60"))
        assertEquals(720, ShortsPlayerPool.parseStreamHeight("720p60 HDR"))
        assertEquals(480, ShortsPlayerPool.parseStreamHeight("480p"))
        assertEquals(360, ShortsPlayerPool.parseStreamHeight("360p"))
        assertEquals(0, ShortsPlayerPool.parseStreamHeight("Auto (Live)"))
    }

    @Test
    fun `isHighFrameRate identifies 60fps stream labels`() {
        assertTrue(ShortsPlayerPool.isHighFrameRate("1080p60"))
        assertTrue(ShortsPlayerPool.isHighFrameRate("720p60 HDR"))
        assertTrue(ShortsPlayerPool.isHighFrameRate("1080p 60fps"))
        assertFalse(ShortsPlayerPool.isHighFrameRate("1080p"))
        assertFalse(ShortsPlayerPool.isHighFrameRate("720p"))
    }

    @Test
    fun `pool remains unallocated on construction and safely handles lifecycle calls before Shorts open`() {
        val audioManager = io.mockk.mockk<android.media.AudioManager>(relaxed = true)
        val context = io.mockk.mockk<android.content.Context>(relaxed = true) {
            io.mockk.every { getSystemService(android.content.Context.AUDIO_SERVICE) } returns audioManager
        }
        val pool = ShortsPlayerPool(
            context = context,
            dataSourceFactory = io.mockk.mockk(relaxed = true),
            httpDataSourceFactory = io.mockk.mockk(relaxed = true),
            bandwidthMeter = io.mockk.mockk(relaxed = true)
        )

        assertFalse(pool.isPoolAllocated)
        assertEquals(null, pool.getPlayerForVideo("abc12345678"))
        pool.pauseAll()
        pool.reset()
        pool.release()
        assertFalse(pool.isPoolAllocated)
    }
}
