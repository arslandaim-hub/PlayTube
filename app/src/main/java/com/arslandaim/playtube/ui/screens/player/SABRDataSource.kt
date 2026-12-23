/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.utils.PTLog
import java.io.IOException

/**
 * High-performance Chunked Adaptive Streaming DataSource (SABR Proxy).
 * Intercepts requests and loads media in optimal bounded byte-range chunks.
 * Bypasses YouTube's CDN bandwidth throttling on video streams for instant playback.
 */
@UnstableApi
class SABRDataSource(
    private val upstream: DataSource,
    private val bandwidthMeter: BandwidthMeter,
    private val isNetworkAvailable: () -> Boolean = { true }
) : DataSource {

    companion object {
        internal const val STARTUP_CHUNK_SIZE = 384 * 1024L      // 384 KB fast-start initial chunk
        internal const val SLOW_NET_CHUNK_SIZE = 512 * 1024L     // 512 KB for < 1.5 Mbps
        internal const val MEDIUM_NET_CHUNK_SIZE = 1024 * 1024L  // 1 MB for 1.5 - 5 Mbps
        internal const val FAST_NET_CHUNK_SIZE = 2 * 1024 * 1024L // 2 MB for >= 5 Mbps
        private const val STARTUP_WINDOW_BYTES = 512 * 1024L
        internal const val MAX_RETRIES = 1
        private val CONTENT_RANGE_TOTAL_REGEX = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)

        internal fun selectChunkSizeBytes(position: Long, bitrateEstimateBps: Long): Long {
            if (position < STARTUP_WINDOW_BYTES) return STARTUP_CHUNK_SIZE
            return when {
                bitrateEstimateBps in 1 until 1_500_000L -> SLOW_NET_CHUNK_SIZE
                bitrateEstimateBps in 1_500_000L until 5_000_000L -> MEDIUM_NET_CHUNK_SIZE
                else -> FAST_NET_CHUNK_SIZE
            }
        }

        internal fun parseTotalLengthFromHeaders(headers: Map<String, List<String>>): Long {
            val headerValue = headers.entries
                .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?: return C.LENGTH_UNSET.toLong()
            return CONTENT_RANGE_TOTAL_REGEX.find(headerValue)
                ?.groupValues
                ?.getOrNull(1)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?: C.LENGTH_UNSET.toLong()
        }
    }

    private var originalDataSpec: DataSpec? = null
    private var isChunked = false
    private var currentPosition = 0L
    private var totalLength = C.LENGTH_UNSET.toLong()
    private var bytesRemainingInOriginal = C.LENGTH_UNSET.toLong()
    private var currentChunkRemaining = 0L
    private var reachedEof = false
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        originalDataSpec = dataSpec
        currentPosition = dataSpec.position
        totalLength = dataSpec.length
        bytesRemainingInOriginal = dataSpec.length
        reachedEof = false

        val scheme = dataSpec.uri.scheme
        val host = dataSpec.uri.host ?: ""
        val isNetworkStream = (scheme == "http" || scheme == "https") && host.contains("googlevideo.com")

        // Only chunk open-ended streams or very large bounded ranges (> FAST_NET_CHUNK_SIZE).
        // DashMediaSource already issues bounded per-segment byte-range requests (typically 300 KB - 2 MB);
        // sub-chunking them adds extra HTTP round-trips before first frame and skews bandwidth estimates.
        isChunked = isNetworkStream &&
            (dataSpec.length == C.LENGTH_UNSET.toLong() || dataSpec.length > FAST_NET_CHUNK_SIZE)

        opened = true

        return if (isChunked) {
            openNextChunkWithRetry()
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                val totalResourceLength = parseTotalLengthFromHeaders(upstream.responseHeaders)
                if (totalResourceLength != C.LENGTH_UNSET.toLong() && totalResourceLength >= dataSpec.position) {
                    val remaining = totalResourceLength - dataSpec.position
                    bytesRemainingInOriginal = remaining
                    remaining
                } else {
                    C.LENGTH_UNSET.toLong()
                }
            }
        } else {
            try {
                val bytes = upstream.open(dataSpec)
                PTLog.d("SABRDataSource", "Opened direct stream at ${dataSpec.position}, bytes=$bytes")
                bytes
            } catch (e: Exception) {
                PTLog.e("SABRDataSource", "Failed to open direct stream at ${dataSpec.position}", e)
                throw e
            }
        }
    }

    private fun openNextChunkWithRetry() {
        val original = originalDataSpec ?: return
        var attempts = 0
        var lastException: Exception? = null

        val targetChunkSize = selectChunkSizeBytes(currentPosition, bandwidthMeter.bitrateEstimate)
        val requestLength = if (bytesRemainingInOriginal != C.LENGTH_UNSET.toLong()) {
            targetChunkSize.coerceAtMost(bytesRemainingInOriginal)
        } else {
            targetChunkSize
        }

        val chunkSpec = original.buildUpon()
            .setPosition(currentPosition)
            .setLength(requestLength)
            .build()

        while (attempts <= MAX_RETRIES) {
            try {
                val chunkBytes = upstream.open(chunkSpec)
                currentChunkRemaining = if (chunkBytes != C.LENGTH_UNSET.toLong()) chunkBytes else requestLength
                if (chunkBytes != C.LENGTH_UNSET.toLong() && chunkBytes < requestLength) {
                    reachedEof = true
                }
                PTLog.d("SABRDataSource", "Opened chunk at pos=$currentPosition, chunkSize=$currentChunkRemaining, eof=$reachedEof")
                return
            } catch (e: Exception) {
                val invalidResp = (e as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
                    ?: (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
                val statusCode = invalidResp?.responseCode
                if (statusCode == 416) {
                    reachedEof = true
                    currentChunkRemaining = 0L
                    return
                }
                // Do not retry non-retryable HTTP errors (e.g. expired 403/410 URLs) or when offline
                if (statusCode in setOf(400, 401, 403, 404, 410) || !isNetworkAvailable()) {
                    try { upstream.close() } catch (_: Exception) {}
                    throw e
                }
                lastException = e
                attempts++
                if (attempts <= MAX_RETRIES) {
                    PTLog.w("SABRDataSource", "Retrying chunk open (attempt $attempts) at pos=$currentPosition")
                    try { upstream.close() } catch (_: Exception) {}
                }
            }
        }
        throw lastException ?: IOException("Failed to open chunk at pos=$currentPosition")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!opened) return C.RESULT_END_OF_INPUT
        if (length == 0) return 0

        if (!isChunked) {
            return upstream.read(buffer, offset, length)
        }

        if (bytesRemainingInOriginal == 0L || (reachedEof && currentChunkRemaining == 0L)) {
            return C.RESULT_END_OF_INPUT
        }

        val readLength = if (currentChunkRemaining > 0) {
            length.toLong().coerceAtMost(currentChunkRemaining).toInt()
        } else {
            length
        }

        var bytesRead = upstream.read(buffer, offset, readLength)

        if (bytesRead == C.RESULT_END_OF_INPUT || bytesRead == 0) {
            if (reachedEof) {
                return C.RESULT_END_OF_INPUT
            }
            // End of current chunk - attempt to open next chunk if more bytes are expected
            if (bytesRemainingInOriginal == C.LENGTH_UNSET.toLong() || bytesRemainingInOriginal > 0) {
                try {
                    upstream.close()
                } catch (_: Exception) {}

                try {
                    openNextChunkWithRetry()
                    if (reachedEof && currentChunkRemaining == 0L) {
                        return C.RESULT_END_OF_INPUT
                    }
                    bytesRead = upstream.read(buffer, offset, length)
                } catch (e: IOException) {
                    PTLog.e("SABRDataSource", "Failed to fetch subsequent chunk at pos=$currentPosition", e)
                    throw e
                } catch (e: Exception) {
                    PTLog.e("SABRDataSource", "Failed to fetch subsequent chunk at pos=$currentPosition", e)
                    throw IOException("Failed to fetch subsequent chunk at pos=$currentPosition", e)
                }
            } else {
                return C.RESULT_END_OF_INPUT
            }
        }

        if (bytesRead > 0) {
            currentPosition += bytesRead
            if (currentChunkRemaining != C.LENGTH_UNSET.toLong() && currentChunkRemaining > 0) {
                currentChunkRemaining -= bytesRead
            }
            if (bytesRemainingInOriginal != C.LENGTH_UNSET.toLong()) {
                bytesRemainingInOriginal = (bytesRemainingInOriginal - bytesRead).coerceAtLeast(0L)
            }
        }

        return bytesRead
    }

    override fun getUri(): Uri? = upstream.getUri() ?: originalDataSpec?.uri

    override fun close() {
        if (opened) {
            opened = false
            try {
                upstream.close()
            } catch (e: Exception) {
                PTLog.w("SABRDataSource", "Error closing upstream: ${e.message}")
            }
        }
    }
}

@UnstableApi
class SABRDataSourceFactory(
    private val baseFactory: DataSource.Factory,
    private val bandwidthMeter: BandwidthMeter,
    private val isNetworkAvailable: () -> Boolean = { true }
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        return SABRDataSource(baseFactory.createDataSource(), bandwidthMeter, isNetworkAvailable)
    }
}
