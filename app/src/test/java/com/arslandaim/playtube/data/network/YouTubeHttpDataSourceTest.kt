/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verifyOrder
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

@OptIn(UnstableApi::class)
class YouTubeHttpDataSourceTest {

    private lateinit var okHttpClient: OkHttpClient
    private lateinit var clientGateTracker: ClientGateTracker
    private lateinit var mockUri: Uri

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        okHttpClient = mockk()
        clientGateTracker = mockk(relaxed = true)

        mockUri = mockk(relaxed = true)
        every { mockUri.toString() } returns "https://example.com/stream.mp4"
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    private fun stubResponse(
        code: Int,
        bodyBytes: ByteArray,
        capturedRequest: io.mockk.CapturingSlot<Request> = slot()
    ): Call {
        val call = mockk<Call>()
        every { okHttpClient.newCall(capture(capturedRequest)) } returns call
        every { call.execute() } answers {
            val req = capturedRequest.captured
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Partial Content")
                .body(bodyBytes.toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }
        return call
    }

    @Test
    fun `open propagates requestProperties and DataSpec headers with DataSpec precedence`() {
        val capturedRequest = slot<Request>()
        stubResponse(200, "hello".toByteArray(), capturedRequest)

        val dataSource = YouTubeHttpDataSource(
            client = okHttpClient,
            userAgent = "DefaultUA",
            clientGateTracker = clientGateTracker
        )
        dataSource.setRequestProperty("X-Custom-Prop", "from-prop")
        dataSource.setRequestProperty("X-Override", "from-prop")

        val dataSpec = DataSpec.Builder()
            .setUri(mockUri)
            .setHttpRequestHeaders(
                mapOf(
                    "X-Override" to "from-dataspec",
                    "X-DataSpec-Only" to "spec-value"
                )
            )
            .build()

        dataSource.open(dataSpec)
        dataSource.close()

        val request = capturedRequest.captured
        assertEquals("DefaultUA", request.header("User-Agent"))
        assertEquals("from-prop", request.header("X-Custom-Prop"))
        assertEquals("from-dataspec", request.header("X-Override"))
        assertEquals("spec-value", request.header("X-DataSpec-Only"))
    }

    @Test
    fun `open invokes transferInitializing before transferStarted on TransferListener`() {
        stubResponse(200, "abcdef".toByteArray())
        val listener = mockk<TransferListener>(relaxed = true)

        val dataSource = YouTubeHttpDataSource(
            client = okHttpClient,
            userAgent = "DefaultUA",
            clientGateTracker = clientGateTracker
        )
        dataSource.addTransferListener(listener)

        val dataSpec = DataSpec.Builder().setUri(mockUri).build()
        dataSource.open(dataSpec)
        dataSource.close()

        verifyOrder {
            listener.onTransferInitializing(dataSource, dataSpec, true)
            listener.onTransferStart(dataSource, dataSpec, true)
            listener.onTransferEnd(dataSource, dataSpec, true)
        }
    }

    @Test
    fun `open skips position bytes when server responds 200 OK instead of 206`() {
        val payload = "0123456789ABCDEF".toByteArray()
        stubResponse(200, payload)

        val dataSource = YouTubeHttpDataSource(
            client = okHttpClient,
            userAgent = "DefaultUA",
            clientGateTracker = clientGateTracker
        )

        val dataSpec = DataSpec.Builder()
            .setUri(mockUri)
            .setPosition(10L)
            .setLength(C.LENGTH_UNSET.toLong())
            .build()

        val remaining = dataSource.open(dataSpec)
        assertEquals(6L, remaining)

        val buffer = ByteArray(16)
        val bytesRead = dataSource.read(buffer, 0, buffer.size)
        assertEquals(6, bytesRead)
        assertArrayEquals("ABCDEF".toByteArray(), buffer.copyOf(bytesRead))
        assertEquals(C.RESULT_END_OF_INPUT, dataSource.read(buffer, 0, buffer.size))
        dataSource.close()
    }

    @Test
    fun `open clamps bytesRemaining to DataSpec length on 200 OK with position and length`() {
        val payload = "0123456789ABCDEF".toByteArray()
        stubResponse(200, payload)

        val dataSource = YouTubeHttpDataSource(
            client = okHttpClient,
            userAgent = "DefaultUA",
            clientGateTracker = clientGateTracker
        )

        val dataSpec = DataSpec.Builder()
            .setUri(mockUri)
            .setPosition(4L)
            .setLength(4L)
            .build()

        val remaining = dataSource.open(dataSpec)
        assertEquals(4L, remaining)

        val buffer = ByteArray(8)
        val bytesRead = dataSource.read(buffer, 0, buffer.size)
        assertEquals(4, bytesRead)
        assertArrayEquals("4567".toByteArray(), buffer.copyOf(bytesRead))
        assertEquals(C.RESULT_END_OF_INPUT, dataSource.read(buffer, 0, buffer.size))
        dataSource.close()
    }

    @Test
    fun `open throws read position out of range when 200 OK body is shorter than DataSpec position`() {
        val payload = "short".toByteArray()
        stubResponse(200, payload)

        val dataSource = YouTubeHttpDataSource(
            client = okHttpClient,
            userAgent = "DefaultUA",
            clientGateTracker = clientGateTracker
        )

        val dataSpec = DataSpec.Builder()
            .setUri(mockUri)
            .setPosition(20L)
            .build()

        try {
            dataSource.open(dataSpec)
            fail("Expected HttpDataSourceException for out-of-range position")
        } catch (e: HttpDataSource.HttpDataSourceException) {
            assertEquals(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, e.reason)
        }
    }
}
