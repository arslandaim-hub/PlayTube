/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SABRDataSourceTest {

    @Test
    fun `selectChunkSizeBytes uses fast startup chunk for initial window regardless of bandwidth`() {
        assertEquals(
            SABRDataSource.STARTUP_CHUNK_SIZE,
            SABRDataSource.selectChunkSizeBytes(position = 0L, bitrateEstimateBps = 25_000_000L)
        )
        assertEquals(
            SABRDataSource.STARTUP_CHUNK_SIZE,
            SABRDataSource.selectChunkSizeBytes(position = 256 * 1024L, bitrateEstimateBps = 300_000L)
        )
    }

    @Test
    fun `selectChunkSizeBytes scales chunk size dynamically after startup window`() {
        val postStartupOffset = 1024 * 1024L // 1 MB into stream

        assertEquals(
            SABRDataSource.SLOW_NET_CHUNK_SIZE,
            SABRDataSource.selectChunkSizeBytes(position = postStartupOffset, bitrateEstimateBps = 450_000L)
        )
        assertEquals(
            SABRDataSource.MEDIUM_NET_CHUNK_SIZE,
            SABRDataSource.selectChunkSizeBytes(position = postStartupOffset, bitrateEstimateBps = 2_500_000L)
        )
        assertEquals(
            SABRDataSource.FAST_NET_CHUNK_SIZE,
            SABRDataSource.selectChunkSizeBytes(position = postStartupOffset, bitrateEstimateBps = 8_000_000L)
        )
    }
}
