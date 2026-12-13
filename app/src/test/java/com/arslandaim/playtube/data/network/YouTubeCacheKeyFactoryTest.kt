/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeCacheKeyFactoryTest {

    @Test
    fun `same video and itag across different CDN hosts and ephemeral params produce identical cache keys`() {
        val urlA = "https://rr3---sn-aigl6ned.googlevideo.com/videoplayback?expire=1734000000&ei=abc123&ip=1.2.3.4&id=o-AFxyz987&itag=137&lmt=1700000000000&n=tokenA&sig=sigA&pot=potA"
        val urlB = "https://rr5---sn-q4fl6n7s.googlevideo.com/videoplayback?expire=1734099999&ei=zzz999&ip=5.6.7.8&id=o-AFxyz987&itag=137&lmt=1700000000000&n=tokenB&sig=sigB&pot=potB"

        val keyA = YouTubeCacheKeyFactory.buildCanonicalKey(urlA)
        val keyB = YouTubeCacheKeyFactory.buildCanonicalKey(urlB)

        assertEquals("yt:o-AFxyz987:137:lmt=1700000000000", keyA)
        assertEquals(keyA, keyB)
    }

    @Test
    fun `different itags or ranges produce distinct cache keys`() {
        val video1080 = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=o-AFxyz&itag=137&lmt=100"
        val video720 = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=o-AFxyz&itag=136&lmt=100"
        val rangedA = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=o-AFxyz&itag=137&lmt=100&range=0-1023"
        val rangedB = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=o-AFxyz&itag=137&lmt=100&range=1024-2047"

        assertNotEquals(
            YouTubeCacheKeyFactory.buildCanonicalKey(video1080),
            YouTubeCacheKeyFactory.buildCanonicalKey(video720)
        )
        assertNotEquals(
            YouTubeCacheKeyFactory.buildCanonicalKey(rangedA),
            YouTubeCacheKeyFactory.buildCanonicalKey(rangedB)
        )
    }

    @Test
    fun `live sequence segments remain distinct`() {
        val seg1 = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=live123&itag=248&sq=101"
        val seg2 = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=live123&itag=248&sq=102"

        assertNotEquals(
            YouTubeCacheKeyFactory.buildCanonicalKey(seg1),
            YouTubeCacheKeyFactory.buildCanonicalKey(seg2)
        )
    }

    @Test
    fun `non-googlevideo or manifest urls return null for raw fallback`() {
        assertNull(YouTubeCacheKeyFactory.buildCanonicalKey("https://manifest.googlevideo.com/api/manifest/hls_variant/file.m3u8"))
        assertNull(YouTubeCacheKeyFactory.buildCanonicalKey("https://example.com/video.mp4"))
        assertNull(YouTubeCacheKeyFactory.buildCanonicalKey("file:///storage/emulated/0/video.mp4"))
    }
}
