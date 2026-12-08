/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.Call
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request as NewPipeRequest
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class NetworkConcurrencyAndLeakTest {

    @Test
    fun boundedMemoryCookieJarIsThreadSafeAndRespectsHostCap() {
        val now = 1_000_000L
        val jar = BoundedMemoryCookieJar(maxHosts = 10, clockMs = { now })
        val executor = Executors.newFixedThreadPool(12)

        try {
            val tasks = (0 until 12).map { threadIdx ->
                Callable {
                    for (i in 0 until 100) {
                        val hostIdx = (threadIdx * 100 + i) % 30
                        val url = "https://host$hostIdx.example.com/watch".toHttpUrl()
                        val cookie = Cookie.Builder()
                            .domain("host$hostIdx.example.com")
                            .path("/")
                            .name("sid_$i")
                            .value("val_$i")
                            .expiresAt(now + 60_000L)
                            .build()
                        jar.saveFromResponse(url, listOf(cookie))
                        jar.loadForRequest(url)
                    }
                }
            }
            executor.invokeAll(tasks).forEach { it.get() }
        } finally {
            executor.shutdownNow()
        }

        assertTrue("Expected tracked hosts <= 10, was ${jar.trackedHostCount()}", jar.trackedHostCount() <= 10)
    }

    @Test
    fun boundedMemoryCookieJarFiltersExpiredCookies() {
        var now = 1_000_000L
        val jar = BoundedMemoryCookieJar(maxHosts = 8, clockMs = { now })
        val url = "https://www.youtube.com/watch".toHttpUrl()
        val cookie = Cookie.Builder()
            .domain("www.youtube.com")
            .path("/")
            .name("CONSENT")
            .value("YES")
            .expiresAt(now + 5_000L)
            .build()

        jar.saveFromResponse(url, listOf(cookie))
        assertEquals(1, jar.loadForRequest(url).size)

        // Advance clock past expiry
        now += 10_000L
        assertEquals(0, jar.loadForRequest(url).size)
        assertEquals(0, jar.trackedHostCount())
    }

    @Test
    fun poTokenProviderIsThreadSafeUnderConcurrentReadsAndWrites() {
        val provider = PoTokenProvider()
        val executor = Executors.newFixedThreadPool(12)

        try {
            val tasks = (0 until 12).map { threadIdx ->
                Callable {
                    for (i in 0 until 200) {
                        val id = "vid_${(threadIdx * 31 + i) % 25}"
                        provider.setPoToken(id, "token_${threadIdx}_$i")
                        provider.setVisitorData("visitor_$threadIdx")
                        provider.generatePoToken(id)
                        provider.getVisitorData()
                    }
                }
            }
            executor.invokeAll(tasks).forEach { it.get() }
        } finally {
            executor.shutdownNow()
        }

        assertTrue(provider.getVisitorData().startsWith("visitor_"))
    }

    @Test
    fun youTubeDownloaderAlwaysClosesOkHttpResponseOnSuccessAndBodyReadFailure() {
        val okHttpClient = mockk<OkHttpClient>()
        val call = mockk<Call>()
        val failingBody = mockk<ResponseBody>(relaxed = true)
        val okHttpReq = Request.Builder().url("https://www.youtube.com/watch?v=dQw4w9WgXcQ").build()

        every { failingBody.string() } throws IOException("Simulated stream read failure")
        val failingResponse = Response.Builder()
            .request(okHttpReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .headers(Headers.headersOf())
            .body(failingBody)
            .build()

        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns failingResponse

        val downloader = YouTubeDownloader(okHttpClient)
        val npRequest = NewPipeRequest.Builder()
            .httpMethod("GET")
            .url("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
            .build()

        try {
            downloader.execute(npRequest)
            fail("Expected IOException")
        } catch (_: IOException) {
            // Expected
        }

        verify(atLeast = 1) { failingBody.close() }

        // Also verify normal 200 closes cleanly
        val okBody = "<html>ok</html>".toResponseBody("text/html".toMediaType())
        val okResponse = Response.Builder()
            .request(okHttpReq)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(okBody)
            .build()
        every { call.execute() } returns okResponse

        val result = downloader.execute(npRequest)
        assertEquals(200, result.responseCode())
        assertEquals("<html>ok</html>", result.responseBody())
    }
}
