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
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

class YouTubeDownloader(
    private val client: OkHttpClient,
    private val clientGateTracker: ClientGateTracker? = null
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val url = request.url()
        val method = request.httpMethod()
        val headers = request.headers()
        val data = request.dataToSend()

        val okHttpRequestBuilder = OkHttpRequest.Builder()
            .url(url)
            .method(method, data?.toRequestBody())

        val mergedHeaders = headers.toMutableMap()
        val isInnerTubeApi = url.contains("/youtubei/")

        // Do not inject desktop Accept-Language onto InnerTube API calls (especially VISIONOS
        // /visitor_id and /player); NewPipeExtractor supplies its own Localization headers when needed.
        if (!isInnerTubeApi && mergedHeaders.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            mergedHeaders["Accept-Language"] = listOf("en-US,en;q=0.9")
        }

        if (mergedHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            mergedHeaders["User-Agent"] = listOf(Constants.DESKTOP_USER_AGENT)
        }

        val isYouTubeHost = url.contains("youtube.com") || url.contains("youtubei.googleapis.com")
        val isStatelessPlayerCall = url.contains("/youtubei/v1/player") || url.contains("/youtubei/v1/visitor_id")
        val needsConsentCookie = isYouTubeHost && !isStatelessPlayerCall && (
            !isInnerTubeApi ||
                url.contains("/youtubei/v1/search") ||
                url.contains("/youtubei/v1/browse")
            )

        // Collect all Cookie header values (case-insensitive), normalize rejected EU consent
        // cookie SOCS=CAE= -> SOCS=CAISAiAD, and merge into a single RFC 6265 Cookie header.
        val cookieHeaderKeys = mergedHeaders.keys.filter { it.equals("Cookie", ignoreCase = true) }
        val cookieParts = mutableListOf<String>()
        cookieHeaderKeys.forEach { key ->
            mergedHeaders.remove(key)?.forEach { raw ->
                raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
                    val normalized = if (isYouTubeHost && part.equals("SOCS=CAE=", ignoreCase = true)) {
                        Constants.YouTube.CONSENT_COOKIE
                    } else {
                        part
                    }
                    if (normalized !in cookieParts) {
                        cookieParts.add(normalized)
                    }
                }
            }
        }

        if (needsConsentCookie && cookieParts.none { it.startsWith("SOCS=", ignoreCase = true) }) {
            cookieParts.add(Constants.YouTube.CONSENT_COOKIE)
        }

        if (cookieParts.isNotEmpty()) {
            okHttpRequestBuilder.header("Cookie", cookieParts.joinToString("; "))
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
            if (res.code == 429) {
                clientGateTracker?.recordBotCheck()
                runCatching { client.connectionPool.evictAll() }
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }
            val responseBody = res.body?.string()
            val responseCode = res.code
            val responseMessage = res.message
            val responseHeaders = res.headers.toMultimap()
            val latestUrl = res.request.url.toString()
            Response(responseCode, responseMessage, responseHeaders, responseBody, latestUrl)
        }
    }
}
