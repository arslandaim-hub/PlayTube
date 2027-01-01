/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.di.MediaHttpClient
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.domain.repository.ResolvedMusicStream
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * High-speed, isolated WorkManager worker for offline audio-only downloads in PlayTube Music.
 *
 * Speed optimizations:
 * 1. Reuses cached audio stream URLs first (zero cold extraction RTT when playing/prefetched),
 *    automatically refreshing once on HTTP 403/410.
 * 2. Splits audio into adaptive 256 KB–1 MB byte-range chunks with `&rn=` sequence numbers
 *    to bypass YouTube CDN single-stream bandwidth throttling.
 * 3. Downloads up to 4 chunks concurrently into a pre-allocated `.part` file via thread-safe
 *    positional [FileChannel.write] with a 64 KB buffer and per-chunk resume retries.
 * 4. Decouples Room + Notification progress reporting from the hot socket read path.
 *
 * Never touches PlayTube's video DownloadService or ExoPlayer download cache.
 */
@HiltWorker
class MusicDownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val musicRepository: MusicRepository,
    @MediaHttpClient private val baseMediaClient: OkHttpClient
) : CoroutineWorker(context, params) {

    private class ExpiredStreamUrlException(code: Int) : IOException("Expired stream URL (HTTP $code)")
    private class RangeNotSupportedException : IOException("Server ignored byte-range request")

    companion object {
        private const val TAG = "MusicDownloadWorker"
        private const val NOTIFICATION_ID = 3
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_UPDATE_INTERVAL_MS = 400L
        private const val MAX_CONCURRENT_CHUNKS = 4
        private const val MIN_CHUNK_BYTES = 256L * 1024L      // 256 KB
        private const val MAX_CHUNK_BYTES = 1024L * 1024L     // 1 MB (keeps every range under CDN throttle cap)
        private const val MAX_CHUNK_RETRIES = 3

        const val KEY_VIDEO_ID = "video_id"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ARTIST_ID = "artist_id"
        const val KEY_ALBUM = "album"
        const val KEY_ALBUM_ID = "album_id"
        const val KEY_THUMBNAIL_URL = "thumbnail_url"
        const val KEY_DURATION_MS = "duration_ms"
        const val KEY_QUALITY = "quality"

        fun musicDownloadsDir(context: Context): File {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(context.filesDir, "music")
            return File(base, "playtube_music").apply { mkdirs() }
        }

        /**
         * Partitions [totalBytes] into non-overlapping inclusive byte ranges tuned for
         * fast parallel audio downloading without tripping YouTube CDN per-range throttling.
         */
        internal fun computeAudioByteRanges(
            totalBytes: Long,
            minChunkBytes: Long = MIN_CHUNK_BYTES,
            maxChunkBytes: Long = MAX_CHUNK_BYTES,
            targetConcurrency: Int = MAX_CONCURRENT_CHUNKS
        ): List<LongRange> {
            if (totalBytes <= 0L) return emptyList()
            if (totalBytes <= minChunkBytes) return listOf(0L until totalBytes)
            val safeConcurrency = targetConcurrency.coerceAtLeast(1)
            val adaptiveSize = ((totalBytes + safeConcurrency - 1L) / safeConcurrency)
                .coerceIn(minChunkBytes, maxChunkBytes)
            val ranges = ArrayList<LongRange>(((totalBytes + adaptiveSize - 1L) / adaptiveSize).toInt())
            var start = 0L
            while (start < totalBytes) {
                val end = (start + adaptiveSize - 1L).coerceAtMost(totalBytes - 1L)
                ranges.add(start..end)
                start = end + 1L
            }
            return ranges
        }

        /**
         * Appends YouTube CDN request sequence parameter (`&rn=`) for googlevideo URLs
         * so ranged chunk fetches match native client cadence and avoid CDN pacing.
         */
        internal fun decorateStreamUrl(url: String, requestNumber: Int): String {
            if (!url.contains("googlevideo.com", ignoreCase = true)) return url
            if (url.contains("&rn=", ignoreCase = true) || url.contains("?rn=", ignoreCase = true)) {
                return url
            }
            return if (url.contains("?")) "$url&rn=$requestNumber" else "$url?rn=$requestNumber"
        }

        /**
         * Parses the total byte length from an HTTP `Content-Range` header (e.g. `bytes 0-0/3842190`).
         */
        internal fun parseTotalLengthFromContentRange(contentRange: String?): Long {
            if (contentRange.isNullOrBlank()) return -1L
            return contentRange.substringAfterLast('/', "").trim().toLongOrNull()?.takeIf { it > 0L } ?: -1L
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val title = inputData.getString(KEY_TITLE).orEmpty()
            .ifBlank { inputData.getString(KEY_VIDEO_ID).orEmpty() }
        return buildForegroundInfo(title, progress = 0, indeterminate = true)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val videoId = inputData.getString(KEY_VIDEO_ID)?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure()
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { videoId }
        val artist = inputData.getString(KEY_ARTIST).orEmpty()
        val artistId = inputData.getString(KEY_ARTIST_ID)
        val album = inputData.getString(KEY_ALBUM)
        val albumId = inputData.getString(KEY_ALBUM_ID)
        val thumbnailUrl = inputData.getString(KEY_THUMBNAIL_URL).orEmpty()
        val durationMs = inputData.getLong(KEY_DURATION_MS, 0L)
        val quality = runCatching {
            MusicAudioQuality.valueOf(inputData.getString(KEY_QUALITY) ?: MusicAudioQuality.HIGH.name)
        }.getOrDefault(MusicAudioQuality.HIGH)

        var partFile: File? = null
        try {
            // Check if already downloaded on disk
            val existing = musicRepository.getDownload(videoId)
            if (existing?.status == MusicDownloadStatus.COMPLETED && File(existing.filePath).exists()) {
                return@withContext Result.success()
            }

            promoteForeground(title, 0, indeterminate = true)

            val downloadClient = baseMediaClient.newBuilder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .build()

            var resolved = musicRepository.resolveAudioStream(
                videoId = videoId,
                quality = quality,
                forceRefresh = false
            )
            if (resolved == null || resolved.uri.isBlank()) {
                markFailed(videoId, title, artist, artistId, album, albumId, thumbnailUrl, durationMs)
                return@withContext if (runAttemptCount < 2) Result.retry() else Result.failure()
            }

            if (resolved.isLocalFile && File(resolved.uri).exists()) {
                return@withContext Result.success()
            }

            var targetFilePair = prepareTargetFiles(videoId, resolved)
            var finalFile = targetFilePair.first
            partFile = targetFilePair.second

            val downloadedBytes = try {
                executeDownload(
                    client = downloadClient,
                    resolved = resolved,
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    artistId = artistId,
                    album = album,
                    albumId = albumId,
                    thumbnailUrl = thumbnailUrl,
                    durationMs = durationMs,
                    finalFile = finalFile,
                    partFile = partFile
                )
            } catch (_: ExpiredStreamUrlException) {
                // Cached URL expired (HTTP 403/410) -> force fresh resolution once and retry cleanly
                partFile.delete()
                PTLog.i(TAG, "Cached audio URL expired for $videoId, refreshing stream URL")
                resolved = musicRepository.resolveAudioStream(
                    videoId = videoId,
                    quality = quality,
                    forceRefresh = true
                ) ?: throw IOException("Failed to refresh expired audio stream for $videoId")

                targetFilePair = prepareTargetFiles(videoId, resolved)
                finalFile = targetFilePair.first
                partFile = targetFilePair.second

                executeDownload(
                    client = downloadClient,
                    resolved = resolved,
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    artistId = artistId,
                    album = album,
                    albumId = albumId,
                    thumbnailUrl = thumbnailUrl,
                    durationMs = durationMs,
                    finalFile = finalFile,
                    partFile = partFile
                )
            }

            if (downloadedBytes <= 0L || !partFile.exists()) {
                throw IllegalStateException("Downloaded audio file is empty")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val mimeType = resolved.mimeType ?: "audio/mp4"
            val finalSize = finalFile.length().coerceAtLeast(downloadedBytes)
            musicRepository.upsertDownload(
                MusicDownloadEntity(
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    artistId = artistId,
                    album = album,
                    albumId = albumId,
                    thumbnailUrl = thumbnailUrl,
                    durationMs = durationMs.takeIf { it > 0L } ?: resolved.durationMs,
                    filePath = finalFile.absolutePath,
                    mimeType = mimeType,
                    bitrateKbps = resolved.bitrateKbps,
                    totalBytes = finalSize,
                    downloadedBytes = finalSize,
                    status = MusicDownloadStatus.COMPLETED,
                    downloadedAt = System.currentTimeMillis()
                )
            )
            Result.success()
        } catch (e: CancellationException) {
            partFile?.delete()
            throw e
        } catch (e: Exception) {
            partFile?.delete()
            PTLog.e(TAG, "Audio download failed for $videoId", e)
            markFailed(videoId, title, artist, artistId, album, albumId, thumbnailUrl, durationMs)
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private fun prepareTargetFiles(videoId: String, resolved: ResolvedMusicStream): Pair<File, File> {
        val mimeType = resolved.mimeType ?: "audio/mp4"
        val ext = when {
            mimeType.contains("webm", ignoreCase = true) ||
                mimeType.contains("opus", ignoreCase = true) -> "webm"
            else -> "m4a"
        }
        val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val targetDir = musicDownloadsDir(context)
        val finalFile = File(targetDir, "$safeId.$ext")
        val partFile = File(targetDir, "$safeId.$ext.part")
        if (partFile.exists()) partFile.delete()
        return finalFile to partFile
    }

    private suspend fun executeDownload(
        client: OkHttpClient,
        resolved: ResolvedMusicStream,
        videoId: String,
        title: String,
        artist: String,
        artistId: String?,
        album: String?,
        albumId: String?,
        thumbnailUrl: String,
        durationMs: Long,
        finalFile: File,
        partFile: File
    ): Long {
        val streamUrl = resolved.uri
        val userAgent = Constants.resolveStreamUserAgent(
            url = streamUrl,
            fallback = resolved.userAgent ?: Constants.DEFAULT_USER_AGENT
        )
        val requestCounter = AtomicInteger(1)

        // Skip extra network RTT when contentLength is already known from InnerTube /player metadata
        val knownTotalBytes = if (resolved.contentLength > 0L) {
            resolved.contentLength
        } else {
            probeContentLength(client, streamUrl, userAgent, requestCounter)
        }

        val mimeType = resolved.mimeType ?: "audio/mp4"
        musicRepository.upsertDownload(
            MusicDownloadEntity(
                videoId = videoId,
                title = title,
                artist = artist,
                artistId = artistId,
                album = album,
                albumId = albumId,
                thumbnailUrl = thumbnailUrl,
                durationMs = durationMs.takeIf { it > 0L } ?: resolved.durationMs,
                filePath = finalFile.absolutePath,
                mimeType = mimeType,
                bitrateKbps = resolved.bitrateKbps,
                totalBytes = knownTotalBytes.coerceAtLeast(0L),
                downloadedBytes = 0L,
                status = MusicDownloadStatus.DOWNLOADING,
                downloadedAt = System.currentTimeMillis()
            )
        )

        val ranges = computeAudioByteRanges(knownTotalBytes)
        if (ranges.isNotEmpty()) {
            try {
                return downloadParallelChunks(
                    client = client,
                    streamUrl = streamUrl,
                    userAgent = userAgent,
                    totalBytes = knownTotalBytes,
                    ranges = ranges,
                    partFile = partFile,
                    videoId = videoId,
                    title = title,
                    requestCounter = requestCounter
                )
            } catch (_: RangeNotSupportedException) {
                PTLog.w(TAG, "Range requests ignored for $videoId, falling back to single stream")
                partFile.delete()
            }
        }

        return downloadSingleStream(
            client = client,
            streamUrl = streamUrl,
            userAgent = userAgent,
            partFile = partFile,
            videoId = videoId,
            title = title,
            requestCounter = requestCounter
        )
    }

    private fun probeContentLength(
        client: OkHttpClient,
        streamUrl: String,
        userAgent: String,
        requestCounter: AtomicInteger
    ): Long {
        val probeUrl = decorateStreamUrl(streamUrl, requestCounter.getAndIncrement())
        val probeReq = Request.Builder()
            .url(probeUrl)
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-0")
            .build()

        return runCatching {
            client.newCall(probeReq).execute().use { response ->
                if (response.code == 403 || response.code == 410) {
                    throw ExpiredStreamUrlException(response.code)
                }
                val fromRange = parseTotalLengthFromContentRange(response.header("Content-Range"))
                if (fromRange > 0L) return@use fromRange
                if (response.code == 200) {
                    val len = response.header("Content-Length")?.toLongOrNull()
                        ?: response.body.contentLength()
                    if (len > 0L) return@use len
                }
                -1L
            }
        }.onFailure { e ->
            if (e is ExpiredStreamUrlException) throw e
            PTLog.w(TAG, "Content-Length probe failed: ${e.message}")
        }.getOrDefault(-1L)
    }

    private suspend fun downloadParallelChunks(
        client: OkHttpClient,
        streamUrl: String,
        userAgent: String,
        totalBytes: Long,
        ranges: List<LongRange>,
        partFile: File,
        videoId: String,
        title: String,
        requestCounter: AtomicInteger
    ): Long = coroutineScope {
        val downloadedBytes = AtomicLong(0L)
        val semaphore = Semaphore(MAX_CONCURRENT_CHUNKS)

        // Decoupled progress reporter keeps socket read loops completely free of DB & IPC stalls
        val progressJob = launch {
            var lastReportedBytes = -1L
            var lastReportedPct = -1
            while (isActive) {
                delay(PROGRESS_UPDATE_INTERVAL_MS)
                val current = downloadedBytes.get()
                if (current != lastReportedBytes) {
                    lastReportedBytes = current
                    musicRepository.updateDownloadProgress(
                        videoId = videoId,
                        downloadedBytes = current,
                        totalBytes = totalBytes,
                        status = MusicDownloadStatus.DOWNLOADING
                    )
                    val pct = ((current * 100L) / totalBytes).toInt().coerceIn(0, 100)
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        setProgress(workDataOf("progress" to pct, KEY_VIDEO_ID to videoId))
                        promoteForeground(title, pct, indeterminate = false)
                    }
                }
            }
        }

        try {
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(totalBytes)
                val channel = raf.channel
                val jobs = ranges.map { range ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            downloadRangeWithRetry(
                                client = client,
                                streamUrl = streamUrl,
                                userAgent = userAgent,
                                range = range,
                                channel = channel,
                                downloadedBytes = downloadedBytes,
                                requestCounter = requestCounter
                            )
                        }
                    }
                }
                jobs.awaitAll()
            }
        } finally {
            progressJob.cancel()
        }

        downloadedBytes.get()
    }

    private suspend fun downloadRangeWithRetry(
        client: OkHttpClient,
        streamUrl: String,
        userAgent: String,
        range: LongRange,
        channel: FileChannel,
        downloadedBytes: AtomicLong,
        requestCounter: AtomicInteger
    ) {
        val expectedLength = (range.last - range.first) + 1L
        var writtenForChunk = 0L
        var attempt = 0

        while (writtenForChunk < expectedLength) {
            currentCoroutineContext().ensureActive()
            val reqStart = range.first + writtenForChunk
            val reqEnd = range.last
            try {
                val url = decorateStreamUrl(streamUrl, requestCounter.getAndIncrement())
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=$reqStart-$reqEnd")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.code == 403 || response.code == 410) {
                        throw ExpiredStreamUrlException(response.code)
                    }
                    if (response.code == 200 && reqStart > 0L) {
                        throw RangeNotSupportedException()
                    }
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} for range $reqStart-$reqEnd")
                    }

                    val body = response.body
                    val buffer = ByteArray(BUFFER_SIZE)
                    body.byteStream().use { input ->
                        while (writtenForChunk < expectedLength) {
                            currentCoroutineContext().ensureActive()
                            val remaining = (expectedLength - writtenForChunk).coerceAtMost(buffer.size.toLong()).toInt()
                            val read = input.read(buffer, 0, remaining)
                            if (read == -1) break
                            writeFullyAt(channel, buffer, read, range.first + writtenForChunk)
                            writtenForChunk += read
                            downloadedBytes.addAndGet(read.toLong())
                        }
                    }
                }

                if (writtenForChunk < expectedLength) {
                    throw IOException("Truncated chunk ($writtenForChunk/$expectedLength bytes)")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExpiredStreamUrlException) {
                throw e
            } catch (e: RangeNotSupportedException) {
                throw e
            } catch (e: Exception) {
                attempt++
                if (attempt > MAX_CHUNK_RETRIES) throw e
                PTLog.w(TAG, "Chunk $reqStart-$reqEnd retry $attempt/$MAX_CHUNK_RETRIES: ${e.message}")
                delay(300L * attempt)
            }
        }
    }

    private fun writeFullyAt(channel: FileChannel, bytes: ByteArray, length: Int, startPosition: Long) {
        val byteBuffer = ByteBuffer.wrap(bytes, 0, length)
        var pos = startPosition
        while (byteBuffer.hasRemaining()) {
            val written = channel.write(byteBuffer, pos)
            if (written <= 0) {
                throw IOException("FileChannel wrote 0 bytes at offset $pos")
            }
            pos += written
        }
    }

    private suspend fun downloadSingleStream(
        client: OkHttpClient,
        streamUrl: String,
        userAgent: String,
        partFile: File,
        videoId: String,
        title: String,
        requestCounter: AtomicInteger
    ): Long {
        val url = decorateStreamUrl(streamUrl, requestCounter.getAndIncrement())
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "identity")
            .build()

        var downloadedBytes = 0L
        client.newCall(request).execute().use { response ->
            if (response.code == 403 || response.code == 410) {
                throw ExpiredStreamUrlException(response.code)
            }
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} downloading music stream")
            }
            val body = response.body
            val totalBytes = body.contentLength().coerceAtLeast(0L)

            var lastReportTime = 0L
            var lastReportedPct = -1
            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val now = System.currentTimeMillis()
                        if (now - lastReportTime >= PROGRESS_UPDATE_INTERVAL_MS) {
                            lastReportTime = now
                            musicRepository.updateDownloadProgress(
                                videoId = videoId,
                                downloadedBytes = downloadedBytes,
                                totalBytes = totalBytes,
                                status = MusicDownloadStatus.DOWNLOADING
                            )
                            val pct = if (totalBytes > 0L) {
                                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                setProgress(workDataOf("progress" to pct, KEY_VIDEO_ID to videoId))
                                promoteForeground(title, pct, indeterminate = totalBytes <= 0L)
                            }
                        }
                    }
                    output.flush()
                }
            }
        }
        return downloadedBytes
    }

    private suspend fun markFailed(
        videoId: String,
        title: String,
        artist: String,
        artistId: String?,
        album: String?,
        albumId: String?,
        thumbnailUrl: String,
        durationMs: Long
    ) {
        val existing = musicRepository.getDownload(videoId)
        musicRepository.upsertDownload(
            (existing ?: MusicDownloadEntity(
                videoId = videoId,
                title = title,
                artist = artist,
                artistId = artistId,
                album = album,
                albumId = albumId,
                thumbnailUrl = thumbnailUrl,
                durationMs = durationMs,
                filePath = ""
            )).copy(status = MusicDownloadStatus.FAILED)
        )
    }

    private fun buildForegroundInfo(title: String, progress: Int, indeterminate: Boolean): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, Constants.DOWNLOAD_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.music_downloading_title))
            .setContentText(title)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun promoteForeground(title: String, progress: Int, indeterminate: Boolean) {
        runCatching {
            setForeground(buildForegroundInfo(title, progress, indeterminate))
        }.onFailure { e ->
            PTLog.w(TAG, "Could not promote music download to foreground: ${e.message}")
        }
    }
}
