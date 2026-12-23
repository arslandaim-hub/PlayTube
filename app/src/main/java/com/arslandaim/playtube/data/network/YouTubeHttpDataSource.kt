/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.arslandaim.playtube.utils.PTLog
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException

/**
 * Adaptive Chunk-Recovery DataSource for High-Resilience Streaming.
 * Implements byte-range splitting, connection reuse, request sequence numbering (&rn=),
 * and gate tracker failure recording for YouTube CDN streams.
 */
@UnstableApi
class YouTubeHttpDataSource(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val clientGateTracker: ClientGateTracker
) : BaseDataSource(true), HttpDataSource {

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var inputStream: InputStream? = null
    private var opened = false
    private var bytesRemaining = 0L
    private val requestCounter = AtomicInteger(1)

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        var targetUrl = dataSpec.uri.toString()

        // Append request sequence number (&rn=) for googlevideo CDN stream requests to avoid throttling
        if (targetUrl.contains("googlevideo.com") && !targetUrl.contains("&rn=")) {
            val count = requestCounter.getAndIncrement()
            targetUrl = if (targetUrl.contains("?")) "$targetUrl&rn=$count" else "$targetUrl?rn=$count"
        }

        PTLog.d("YouTubeHttpDataSource", "Opening stream: $targetUrl")

        val effectiveUserAgent = if (targetUrl.contains("googlevideo.com")) {
            com.arslandaim.playtube.utils.Constants.resolveStreamUserAgent(targetUrl, fallback = userAgent)
        } else {
            userAgent
        }
        val clientProfile = resolveClientProfile(targetUrl)

        val requestBuilder = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", effectiveUserAgent)

        // Native iOS/visionOS AVPlayer requests to googlevideo.com do not send desktop browser
        // Accept-Language headers; keep Accept-Language only for non-Apple / web requests.
        if (clientProfile != "VISIONOS" && clientProfile != "IOS_PRODUCER") {
            requestBuilder.header("Accept-Language", "en-US,en;q=0.9")
        }

        // Apply configured request properties and per-DataSpec headers (DataSpec overrides defaults)
        for ((name, value) in requestProperties.snapshot) {
            requestBuilder.header(name, value)
        }
        for ((name, value) in dataSpec.httpRequestHeaders) {
            requestBuilder.header(name, value)
        }

        // Handle Range Requests
        val rangeHeader = buildRangeHeader(dataSpec.position, dataSpec.length)
        if (rangeHeader != null) {
            requestBuilder.header("Range", rangeHeader)
        }

        val request = requestBuilder.build()
        transferInitializing(dataSpec)
        try {
            val callResponse = client.newCall(request).execute()
            this.response = callResponse

            if (!callResponse.isSuccessful) {
                clientGateTracker.recordFailure(clientProfile, callResponse.code)
                val code = callResponse.code
                val message = callResponse.message
                val responseHeaders = callResponse.headers.toMultimap()
                val errorBytes = runCatching { callResponse.body.bytes() }.getOrDefault(ByteArray(0))
                closeConnectionQuietly()
                throw HttpDataSource.InvalidResponseCodeException(
                    code,
                    message,
                    null,
                    responseHeaders,
                    dataSpec,
                    errorBytes
                )
            }

            clientGateTracker.recordSuccess(clientProfile)
            val body = callResponse.body
            val stream = body.byteStream()
            inputStream = stream

            val contentLength = body.contentLength()
            val bytesToSkip = if (callResponse.code == 200 && dataSpec.position > 0L) {
                dataSpec.position
            } else {
                0L
            }

            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                if (contentLength != -1L) {
                    (contentLength - bytesToSkip).coerceAtLeast(0L).coerceAtMost(dataSpec.length)
                } else {
                    dataSpec.length
                }
            } else if (contentLength != -1L) {
                (contentLength - bytesToSkip).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }

            if (bytesToSkip > 0L) {
                skipBytes(stream, bytesToSkip, dataSpec)
            }

            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (e: Exception) {
            closeConnectionQuietly()
            if (e is HttpDataSource.HttpDataSourceException) throw e
            throw HttpDataSource.HttpDataSourceException(
                e.message ?: "Open failed",
                e as? IOException ?: IOException(e),
                dataSpec,
                classifyIoErrorCode(e),
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
    }

    private fun skipBytes(stream: InputStream, bytesToSkip: Long, dataSpec: DataSpec) {
        var remaining = bytesToSkip
        val skipBuffer = ByteArray(4096)
        while (remaining > 0L) {
            val toRead = remaining.coerceAtMost(skipBuffer.size.toLong()).toInt()
            val read = stream.read(skipBuffer, 0, toRead)
            if (read == -1) {
                throw HttpDataSource.HttpDataSourceException(
                    "Unexpected EOF while skipping $bytesToSkip bytes",
                    IOException("Unexpected EOF while skipping to position ${dataSpec.position}"),
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
            remaining -= read
        }
    }

    private fun closeConnectionQuietly() {
        runCatching { inputStream?.close() }
        runCatching { response?.close() }
        inputStream = null
        response = null
    }

    private fun classifyIoErrorCode(e: Throwable): Int {
        var current: Throwable? = e
        while (current != null) {
            when (current) {
                is SocketTimeoutException -> return PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                is InterruptedIOException -> {
                    if (current.message?.contains("timeout", ignoreCase = true) == true) {
                        return PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                    }
                }
                is UnknownHostException,
                is ConnectException,
                is NoRouteToHostException,
                is SocketException,
                is SSLException -> return PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            }
            current = current.cause
        }
        return PlaybackException.ERROR_CODE_IO_UNSPECIFIED
    }

    private fun buildRangeHeader(position: Long, length: Long): String? {
        if (position == 0L && length == C.LENGTH_UNSET.toLong()) return null
        val end = if (length != C.LENGTH_UNSET.toLong()) (position + length - 1) else ""
        return "bytes=$position-$end"
    }

    private fun resolveClientProfile(url: String): String {
        val lower = url.lowercase()
        return when {
            lower.contains("c=ios_producer") -> "IOS_PRODUCER"
            lower.contains("c=visionos") || lower.contains("c=ios") -> "VISIONOS"
            lower.contains("c=web") || lower.contains("c=mweb") -> "WEB"
            lower.contains("c=android") -> "ANDROID"
            else -> "CDN"
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val bytesToRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length.toLong()
        } else {
            length.toLong().coerceAtMost(bytesRemaining)
        }.toInt()

        try {
            val read = inputStream?.read(buffer, offset, bytesToRead) ?: -1
            if (read == -1) {
                if (bytesRemaining != C.LENGTH_UNSET.toLong() && bytesRemaining != 0L) {
                    throw IOException("Unexpected end of stream")
                }
                return C.RESULT_END_OF_INPUT
            }

            if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                bytesRemaining -= read
            }
            bytesTransferred(read)
            return read
        } catch (e: Exception) {
            if (e is HttpDataSource.HttpDataSourceException) throw e
            val spec = dataSpec ?: DataSpec(Uri.EMPTY)
            throw HttpDataSource.HttpDataSourceException(
                e.message ?: "Read failed",
                e as? IOException ?: IOException(e),
                spec,
                classifyIoErrorCode(e),
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
    }

    override fun close() {
        try {
            runCatching { inputStream?.close() }
            runCatching { response?.close() }
        } finally {
            inputStream = null
            response = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    override fun getUri(): Uri? = dataSpec?.uri

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> {
        return response?.headers?.toMultimap() ?: emptyMap()
    }
}
