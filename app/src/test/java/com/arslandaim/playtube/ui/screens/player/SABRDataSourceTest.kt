/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

@OptIn(UnstableApi::class)
class SABRDataSourceTest {

    private lateinit var mockUri: Uri
    private lateinit var bandwidthMeter: BandwidthMeter

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockUri = mockk(relaxed = true)
        every { mockUri.scheme } returns "https"
        every { mockUri.host } returns "rr1---sn.googlevideo.com"
        every { mockUri.toString() } returns "https://rr1---sn.googlevideo.com/videoplayback?id=1"

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockUri

        bandwidthMeter = mockk(relaxed = true)
        every { bandwidthMeter.bitrateEstimate } returns 4_000_000L
    }

    @After
    fun tearDown() {
        unmockkStatic(Uri::class)
        unmockkObject(PTLog)
    }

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

    @Test
    fun `subsequent chunk network failure rethrows IOException instead of returning END_OF_INPUT`() {
        val upstream = mockk<DataSource>(relaxed = true)
        var openCalls = 0
        every { upstream.open(any()) } answers {
            openCalls++
            if (openCalls == 1) {
                SABRDataSource.STARTUP_CHUNK_SIZE
            } else {
                throw UnknownHostException("Network lost mid-video")
            }
        }
        // First read exhausts chunk 1 (returns EOF for that chunk boundary)
        every { upstream.read(any(), any(), any()) } returns C.RESULT_END_OF_INPUT

        var online = true
        val dataSource = SABRDataSource(upstream, bandwidthMeter, isNetworkAvailable = { online })
        val spec = DataSpec.Builder().setUri(mockUri).setPosition(0L).setLength(C.LENGTH_UNSET.toLong()).build()

        dataSource.open(spec)
        // Simulate internet dropping before chunk 2 is requested
        online = false

        val buffer = ByteArray(1024)
        try {
            dataSource.read(buffer, 0, buffer.size)
            fail("Expected IOException when subsequent chunk fails due to network loss")
        } catch (e: IOException) {
            assertTrue(e is UnknownHostException || e.cause is UnknownHostException)
        }

        // Because device is offline, chunk 2 should fail immediately on first attempt (total opens = 2, not 4)
        assertEquals(2, openCalls)
    }

    @Test
    fun `HTTP 403 on chunk open aborts retries immediately so URL recovery can run`() {
        val upstream = mockk<DataSource>(relaxed = true)
        val spec = DataSpec.Builder().setUri(mockUri).setPosition(0L).setLength(C.LENGTH_UNSET.toLong()).build()
        val forbidden = HttpDataSource.InvalidResponseCodeException(
            403,
            "Forbidden",
            null,
            emptyMap(),
            spec,
            ByteArray(0)
        )
        every { upstream.open(any()) } throws forbidden

        val dataSource = SABRDataSource(upstream, bandwidthMeter, isNetworkAvailable = { true })
        try {
            dataSource.open(spec)
            fail("Expected InvalidResponseCodeException")
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            assertEquals(403, e.responseCode)
        }

        verify(exactly = 1) { upstream.open(any()) }
    }

    @Test
    fun `bounded DASH segment up to FAST_NET_CHUNK_SIZE opens directly without sub-chunking`() {
        val upstream = mockk<DataSource>(relaxed = true)
        val segmentLength = 1_200_000L // 1.2 MB typical DASH video segment
        val spec = DataSpec.Builder()
            .setUri(mockUri)
            .setPosition(1024L)
            .setLength(segmentLength)
            .build()
        every { upstream.open(spec) } returns segmentLength

        val dataSource = SABRDataSource(upstream, bandwidthMeter, isNetworkAvailable = { true })
        val openedLength = dataSource.open(spec)

        assertEquals(segmentLength, openedLength)
        verify(exactly = 1) { upstream.open(spec) }
    }

    @Test
    fun `open extracts total remaining length from Content-Range header for open-ended streams`() {
        val upstream = mockk<DataSource>(relaxed = true)
        every { upstream.open(any()) } returns SABRDataSource.STARTUP_CHUNK_SIZE
        every { upstream.responseHeaders } returns mapOf(
            "Content-Range" to listOf("bytes 1000-394215/10000000")
        )

        val dataSource = SABRDataSource(upstream, bandwidthMeter, isNetworkAvailable = { true })
        val spec = DataSpec.Builder()
            .setUri(mockUri)
            .setPosition(1000L)
            .setLength(C.LENGTH_UNSET.toLong())
            .build()

        val remaining = dataSource.open(spec)
        assertEquals(9_999_000L, remaining)
    }

    @Test
    fun `transient chunk open failure caps retries at MAX_RETRIES`() {
        val upstream = mockk<DataSource>(relaxed = true)
        every { upstream.open(any()) } throws IOException("Transient reset")

        val dataSource = SABRDataSource(upstream, bandwidthMeter, isNetworkAvailable = { true })
        val spec = DataSpec.Builder()
            .setUri(mockUri)
            .setPosition(0L)
            .setLength(C.LENGTH_UNSET.toLong())
            .build()

        try {
            dataSource.open(spec)
            fail("Expected IOException after exhausting retries")
        } catch (_: IOException) {
            // expected
        }

        verify(exactly = SABRDataSource.MAX_RETRIES + 1) { upstream.open(any()) }
    }
}
