/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.utils.Constants
import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException

class YouTubeDownloader(
    private val client: OkHttpClient,
    private val clientGateTracker: ClientGateTracker? = null
) : Downloader() {

    @Throws(IOException::class)
    override fun execute(request: Request): Response {
        val url = request.url()
        val method = request.httpMethod()
        val headers = request.headers()
        val data = request.dataToSend()

        val okHttpRequestBuilder = OkHttpRequest.Builder()
            .url(url)
            .method(method, data?.toRequestBody())

        val mergedHeaders = headers.toMutableMap()

        if (mergedHeaders.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            mergedHeaders["Accept-Language"] = listOf("en-US,en;q=0.9")
        }

        if (mergedHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            mergedHeaders["User-Agent"] = listOf(Constants.DEFAULT_USER_AGENT)
        }

        // Only attach the consent cookie to YouTube HTML pages (not googlevideo CDN streams or /youtubei/ JSON APIs)
        val isYouTubeHtmlPage = url.contains("youtube.com") && !url.contains("/youtubei/")
        if (isYouTubeHtmlPage) {
            val existingCookies = mergedHeaders["Cookie"] ?: emptyList()
            if (existingCookies.none { it.contains("CONSENT=YES") || it.contains("SOCS=") }) {
                val newCookies = existingCookies.toMutableList().apply {
                    add(Constants.YouTube.CONSENT_COOKIE)
                }
                mergedHeaders["Cookie"] = newCookies
            }
        }

        mergedHeaders.forEach { (key, values) ->
            values.forEach { value ->
                okHttpRequestBuilder.addHeader(key, value)
            }
        }

        val maxRetries = 1
        var attempt = 0
        var lastResponse: okhttp3.Response? = null
        var lastException: IOException? = null

        while (attempt <= maxRetries) {
            try {
                val okHttpResponse = client.newCall(okHttpRequestBuilder.build()).execute()

                // Never hammer YouTube with tight retries on 403/429; let NewPipe/UI handle the status cleanly
                if (okHttpResponse.code == 429) {
                    clientGateTracker?.recordBotCheck()
                }
                lastResponse = okHttpResponse
                break
            } catch (e: IOException) {
                lastException = e
                attempt++
                if (attempt <= maxRetries) {
                    Thread.sleep(300L * attempt)
                }
            }
        }

        val response = lastResponse ?: throw lastException ?: IOException("Request failed after $maxRetries retries")

        return response.use { res ->
            val responseBody = res.body?.string()
            val responseCode = res.code
            val responseMessage = res.message
            val responseHeaders = res.headers.toMultimap()
            Response(responseCode, responseMessage, responseHeaders, responseBody, url)
        }
    }
}
