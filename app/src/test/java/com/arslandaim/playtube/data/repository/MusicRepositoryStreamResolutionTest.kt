/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.network.music.YouTubeMusicClient
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class MusicRepositoryStreamResolutionTest {

    private fun audioStream(
        itag: Int,
        kbps: Int,
        format: String,
        mimeType: String,
        codec: String,
        url: String = "https://cdn.googlevideo.com/videoplayback?itag=$itag",
        trackType: String = "ORIGINAL"
    ) = StreamItem(
        url = url,
        quality = "${kbps}kbps",
        format = format,
        size = 3_500_000L,
        isAdaptive = true,
        trackType = trackType,
        bitrate = kbps * 1000,
        codec = codec,
        mimeType = mimeType,
        itag = itag
    )

    @Test
    fun `selectPreferredAudioStream prioritizes WebM Opus over M4A across LOW MEDIUM and HIGH tiers`() {
        val streams = listOf(
            audioStream(itag = 139, kbps = 48, format = "M4A", mimeType = "audio/mp4", codec = "mp4a.40.5"),
            audioStream(itag = 249, kbps = 52, format = "WEBMA", mimeType = "audio/webm", codec = "opus"),
            audioStream(itag = 250, kbps = 72, format = "WEBMA", mimeType = "audio/webm", codec = "opus"),
            audioStream(itag = 140, kbps = 129, format = "M4A", mimeType = "audio/mp4", codec = "mp4a.40.2"),
            audioStream(itag = 251, kbps = 156, format = "WEBMA", mimeType = "audio/webm", codec = "opus")
        )

        val low = MusicRepositoryImpl.selectPreferredAudioStream(streams, MusicAudioQuality.LOW)
        assertNotNull(low)
        assertEquals(249, low!!.itag)

        val medium = MusicRepositoryImpl.selectPreferredAudioStream(streams, MusicAudioQuality.MEDIUM)
        assertNotNull(medium)
        assertEquals(250, medium!!.itag)

        val high = MusicRepositoryImpl.selectPreferredAudioStream(streams, MusicAudioQuality.HIGH)
        assertNotNull(high)
        assertEquals(251, high!!.itag)
    }

    @Test
    fun `selectPreferredAudioStream filters yt_otf and prefers ORIGINAL over DUBBED audio tracks`() {
        val streams = listOf(
            audioStream(
                itag = 251,
                kbps = 165,
                format = "WEBMA",
                mimeType = "audio/webm",
                codec = "opus",
                url = "https://cdn.googlevideo.com/videoplayback?itag=251&source=yt_otf",
                trackType = "ORIGINAL"
            ),
            audioStream(
                itag = 251,
                kbps = 162,
                format = "WEBMA",
                mimeType = "audio/webm",
                codec = "opus",
                url = "https://cdn.googlevideo.com/videoplayback?itag=251&lang=es",
                trackType = "DUBBED"
            ),
            audioStream(
                itag = 251,
                kbps = 152,
                format = "WEBMA",
                mimeType = "audio/webm",
                codec = "opus",
                url = "https://cdn.googlevideo.com/videoplayback?itag=251&lang=en",
                trackType = "ORIGINAL"
            )
        )

        val chosen = MusicRepositoryImpl.selectPreferredAudioStream(streams, MusicAudioQuality.HIGH)
        assertNotNull(chosen)
        assertEquals("https://cdn.googlevideo.com/videoplayback?itag=251&lang=en", chosen!!.url)
    }

    @Test
    fun `fetchDirectAudioHedged does not fire secondary profile when primary succeeds before hedge delay`() {
        runBlocking {
            val secondaryInvoked = AtomicBoolean(false)
            val expected = YouTubeMusicClient.DirectAudioResult(
                streams = listOf(audioStream(251, 160, "WEBMA", "audio/webm", "opus")),
                durationMs = 180_000L,
                userAgent = "VR"
            )

            val result = MusicRepositoryImpl.fetchDirectAudioHedged(
                profiles = listOf("PRIMARY", "SECONDARY"),
                hedgeDelayMs = 250L
            ) { profile ->
                if (profile == "PRIMARY") {
                    expected
                } else {
                    secondaryInvoked.set(true)
                    null
                }
            }

            assertEquals(expected, result)
            assertFalse(secondaryInvoked.get())
        }
    }

    @Test
    fun `fetchDirectAudioHedged fires secondary immediately on early primary failure and cancels slow primary on hedge win`() {
        runBlocking {
            val fallback = YouTubeMusicClient.DirectAudioResult(
                streams = listOf(audioStream(251, 158, "WEBMA", "audio/webm", "opus")),
                durationMs = 200_000L,
                userAgent = "IOS"
            )

            // Case 1: Primary fails immediately -> secondary rescues without waiting full 5_000ms hedgeDelayMs
            val fastFailStart = System.nanoTime()
            val fastFailResult = MusicRepositoryImpl.fetchDirectAudioHedged(
                profiles = listOf("PRIMARY", "SECONDARY"),
                hedgeDelayMs = 5_000L
            ) { profile ->
                if (profile == "PRIMARY") null else fallback
            }
            val fastFailElapsedMs = (System.nanoTime() - fastFailStart) / 1_000_000L
            assertEquals(fallback, fastFailResult)
            assertTrue("Expected immediate fallback <500ms, got ${fastFailElapsedMs}ms", fastFailElapsedMs < 500L)

            // Case 2: Primary stalls -> secondary launches after short hedgeDelayMs and cancels primary
            val primaryCancelled = AtomicBoolean(false)
            val stallGate = CompletableDeferred<Unit>()
            val hedgedResult = MusicRepositoryImpl.fetchDirectAudioHedged(
                profiles = listOf("SLOW_PRIMARY", "FAST_SECONDARY"),
                hedgeDelayMs = 30L
            ) { profile ->
                if (profile == "SLOW_PRIMARY") {
                    try {
                        stallGate.await()
                        null
                    } finally {
                        primaryCancelled.set(true)
                    }
                } else {
                    fallback
                }
            }
            assertEquals(fallback, hedgedResult)
            assertTrue(primaryCancelled.get())

            // Case 3: Both fail -> returns null cleanly
            val bothNull = MusicRepositoryImpl.fetchDirectAudioHedged(
                profiles = listOf("P1", "P2"),
                hedgeDelayMs = 20L
            ) {
                delay(5L)
                null
            }
            assertNull(bothNull)
        }
    }
}
