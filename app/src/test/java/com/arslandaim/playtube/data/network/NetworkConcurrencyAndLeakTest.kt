/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request as NewPipeRequest
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import okhttp3.ConnectionPool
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

    @Test
    fun boundedMemoryCookieJarClearsOnlyMatchingDomainAndSubdomains() {
        val now = 1_000_000L
        val jar = BoundedMemoryCookieJar(maxHosts = 16, clockMs = { now })

        fun addCookie(host: String, name: String) {
            val url = "https://$host/".toHttpUrl()
            val cookie = Cookie.Builder()
                .domain(host)
                .path("/")
                .name(name)
                .value("v")
                .expiresAt(now + 60_000L)
                .build()
            jar.saveFromResponse(url, listOf(cookie))
        }

        addCookie("youtube.com", "a")
        addCookie("www.youtube.com", "b")
        addCookie("m.youtube.com", "c")
        addCookie("example.com", "d")

        jar.clearCookiesForDomain("youtube.com")

        assertEquals(0, jar.loadForRequest("https://youtube.com/".toHttpUrl()).size)
        assertEquals(0, jar.loadForRequest("https://www.youtube.com/".toHttpUrl()).size)
        assertEquals(0, jar.loadForRequest("https://m.youtube.com/".toHttpUrl()).size)
        assertEquals(1, jar.loadForRequest("https://example.com/".toHttpUrl()).size)
    }

    @Test
    fun clientGateTrackerEnforcesAndExpiresBotCheckCooldown() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>(), any()) } returns 0
        try {
            var now = 10_000L
            val tracker = ClientGateTracker().apply { clockMs = { now } }

            assertFalse(tracker.isBotCheckCooldownActive())
            tracker.recordBotCheck(durationMs = 5_000L)
            assertTrue(tracker.isBotCheckCooldownActive())

            now += 4_999L
            assertTrue(tracker.isBotCheckCooldownActive())

            now += 1L
            assertFalse(tracker.isBotCheckCooldownActive())

            tracker.recordBotCheck(durationMs = 60_000L)
            assertTrue(tracker.isBotCheckCooldownActive())
            tracker.clearBotCheckCooldown()
            assertFalse(tracker.isBotCheckCooldownActive())
        } finally {
            unmockkStatic(Log::class)
        }
    }

    @Test
    fun youTubeDownloaderDoesNotRetry429AndRecordsBotCheckCooldown() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>(), any()) } returns 0
        try {
            val okHttpClient = mockk<OkHttpClient>()
            val connectionPool = mockk<ConnectionPool>(relaxed = true)
            val call = mockk<Call>()
            val tracker = ClientGateTracker()
            val req = Request.Builder().url("https://www.youtube.com/youtubei/v1/player").build()
            val resp429 = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .body("".toResponseBody("application/json".toMediaType()))
                .build()

            every { okHttpClient.connectionPool } returns connectionPool
            every { okHttpClient.newCall(any()) } returns call
            every { call.execute() } returns resp429

            val downloader = YouTubeDownloader(okHttpClient, tracker)
            val npRequest = NewPipeRequest.Builder()
                .httpMethod("POST")
                .url("https://www.youtube.com/youtubei/v1/player")
                .dataToSend("{}".toByteArray())
                .build()

            try {
                downloader.execute(npRequest)
                fail("Expected ReCaptchaException on HTTP 429")
            } catch (_: ReCaptchaException) {
                // Expected to match official NewPipe DownloaderImpl
            }
            assertTrue(tracker.isBotCheckCooldownActive())
            verify(exactly = 1) { call.execute() }
            verify(exactly = 1) { connectionPool.evictAll() }
        } finally {
            unmockkStatic(Log::class)
        }
    }

    @Test
    fun youTubeDownloaderAttachesSocsCookieOnlyOnHtmlPages() {
        val okHttpClient = mockk<OkHttpClient>()
        val call = mockk<Call>()
        val captured = mutableListOf<Request>()

        every { okHttpClient.newCall(capture(captured)) } returns call
        every { call.execute() } answers {
            val req = captured.last()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("ok".toResponseBody("text/plain".toMediaType()))
                .build()
        }

        val downloader = YouTubeDownloader(okHttpClient)

        downloader.execute(
            NewPipeRequest.Builder()
                .httpMethod("GET")
                .url("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
                .build()
        )
        downloader.execute(
            NewPipeRequest.Builder()
                .httpMethod("POST")
                .url("https://www.youtube.com/youtubei/v1/player")
                .dataToSend("{}".toByteArray())
                .build()
        )
        downloader.execute(
            NewPipeRequest.Builder()
                .httpMethod("POST")
                .url("https://www.youtube.com/youtubei/v1/visitor_id")
                .dataToSend("{}".toByteArray())
                .build()
        )
        downloader.execute(
            NewPipeRequest.Builder()
                .httpMethod("GET")
                .url("https://rr1.googlevideo.com/videoplayback?id=abc")
                .build()
        )

        val htmlCookie = captured[0].header("Cookie")
        assertNotNull(htmlCookie)
        assertTrue(htmlCookie!!.contains("SOCS=CAISAiAD"))
        assertFalse(htmlCookie.contains("CONSENT=YES"))

        assertNull(captured[1].header("Cookie"))
        assertNull(captured[1].header("Accept-Language"))
        assertNull(captured[2].header("Cookie"))
        assertNull(captured[2].header("Accept-Language"))
        assertNull(captured[3].header("Cookie"))
    }

    @Test
    fun youTubeDownloaderNormalizesRejectedConsentAndMergesCookiesOnSearchAndBrowse() {
        val okHttpClient = mockk<OkHttpClient>()
        val call = mockk<Call>()
        val captured = mutableListOf<Request>()

        every { okHttpClient.newCall(capture(captured)) } returns call
        every { call.execute() } answers {
            val req = captured.last()
            Response.Builder()
                .request(req.newBuilder().url("https://www.youtube.com/final-redirected").build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("ok".toResponseBody("text/plain".toMediaType()))
                .build()
        }

        val downloader = YouTubeDownloader(okHttpClient)

        val resp = downloader.execute(
            NewPipeRequest.Builder()
                .httpMethod("POST")
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .headers(mapOf("Cookie" to listOf("SOCS=CAE=", "PREF=hl=en")))
                .dataToSend("{}".toByteArray())
                .build()
        )

        val cookieHeaders = captured[0].headers("Cookie")
        assertEquals(1, cookieHeaders.size)
        val mergedCookie = cookieHeaders.single()
        assertTrue(mergedCookie.contains("SOCS=CAISAiAD"))
        assertFalse(mergedCookie.contains("SOCS=CAE="))
        assertTrue(mergedCookie.contains("PREF=hl=en"))
        assertEquals("https://www.youtube.com/final-redirected", resp.latestUrl())
    }

    @Test
    fun boundedMemoryCookieJarSharesAcrossSubdomainsAndClearsAllYouTubeCookies() {
        val jar = BoundedMemoryCookieJar()
        val rootUrl = "https://www.youtube.com/watch?v=abc".toHttpUrl()
        val mobileUrl = "https://m.youtube.com/watch?v=abc".toHttpUrl()
        val otherUrl = "https://example.com/test".toHttpUrl()

        val ytCookie = Cookie.Builder()
            .name("YSC")
            .value("token123")
            .domain("youtube.com")
            .path("/")
            .build()
        val otherCookie = Cookie.Builder()
            .name("OTHER")
            .value("keepme")
            .domain("example.com")
            .path("/")
            .build()

        jar.saveFromResponse(rootUrl, listOf(ytCookie))
        jar.saveFromResponse(otherUrl, listOf(otherCookie))

        assertTrue(jar.loadForRequest(mobileUrl).any { it.name == "YSC" })
        jar.clearAllYouTubeCookies()

        assertTrue(jar.loadForRequest(rootUrl).isEmpty())
        assertTrue(jar.loadForRequest(mobileUrl).isEmpty())
        assertEquals(1, jar.loadForRequest(otherUrl).size)
    }
}
