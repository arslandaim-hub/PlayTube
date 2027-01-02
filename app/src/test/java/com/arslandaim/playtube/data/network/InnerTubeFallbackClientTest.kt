/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InnerTubeFallbackClientTest {

    private lateinit var client: InnerTubeFallbackClient

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit
        client = InnerTubeFallbackClient(mockk<OkHttpClient>(relaxed = true))
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    @Test
    fun `parsePlayerResponse extracts video, DASH, and audio streams from OK response`() {
        val sampleJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "abc123XYZ01",
                "title": "Kids Song",
                "author": "Kids Channel",
                "channelId": "UC12345",
                "lengthSeconds": "180",
                "viewCount": "123456",
                "shortDescription": "Fun video"
              },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=18&c=IOS_PRODUCER",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "bitrate": 500000,
                    "width": 640,
                    "height": 360,
                    "fps": 30,
                    "qualityLabel": "360p",
                    "approxDurationMs": "180500"
                  }
                ],
                "adaptiveFormats": [
                  {
                    "itag": 136,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=136&c=IOS_PRODUCER",
                    "mimeType": "video/mp4; codecs=\"avc1.64001f\"",
                    "bitrate": 2200000,
                    "averageBitrate": 1800000,
                    "width": 1280,
                    "height": 720,
                    "fps": 30,
                    "qualityLabel": "720p",
                    "approxDurationMs": "180500",
                    "initRange": { "start": "0", "end": "740" },
                    "indexRange": { "start": "741", "end": "1400" }
                  },
                  {
                    "itag": 140,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=140&c=IOS_PRODUCER",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 130000,
                    "averageBitrate": 128000,
                    "initRange": { "start": "0", "end": "630" },
                    "indexRange": { "start": "631", "end": "1100" }
                  }
                ]
              }
            }
        """.trimIndent()

        val bundle = client.parsePlayerResponse("abc123XYZ01", sampleJson)
        assertNotNull(bundle)
        assertEquals("Kids Song", bundle!!.title)
        assertEquals("Kids Channel", bundle.uploaderName)
        assertEquals(180_500L, bundle.durationMs)
        assertEquals(2, bundle.videoStreams.size)
        assertEquals("720p", bundle.videoStreams.first().quality)
        assertEquals(1, bundle.dashVideoStreams.size)
        assertTrue(bundle.dashVideoStreams.first().hasDashByteRanges)
        assertEquals(1, bundle.audioStreams.size)
        assertEquals(Constants.IOS_PRODUCER_USER_AGENT, bundle.clientUserAgent)
        assertEquals(false, bundle.isMetadataEnriched)
        assertEquals(
            Constants.IOS_PRODUCER_USER_AGENT,
            Constants.resolveStreamUserAgent(bundle.videoStreams.first().url)
        )
    }

    @Test
    fun `parsePlayerResponse rejects non-OK status and mismatched videoId`() {
        val unplayable = """{"playabilityStatus": {"status": "UNPLAYABLE"}}"""
        assertNull(client.parsePlayerResponse("abc123XYZ01", unplayable))

        val mismatched = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": { "videoId": "differentId" },
              "streamingData": { "formats": [] }
            }
        """.trimIndent()
        assertNull(client.parsePlayerResponse("abc123XYZ01", mismatched))
    }
}
