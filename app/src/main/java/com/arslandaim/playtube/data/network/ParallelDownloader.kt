/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.data.local.DownloadChunkEntity
import com.arslandaim.playtube.data.local.MissionDao
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class ParallelDownloader(
    private val client: OkHttpClient,
    private val missionDao: MissionDao
) {
    private val semaphore = Semaphore(4) // Max 4 parallel chunks
    private val requestCounter = AtomicInteger(1)

    companion object {
        internal const val VIDEO_CHUNK_SIZE = 4L * 1024 * 1024 // 4MB for video streams
        internal const val AUDIO_MIN_CHUNK_SIZE = 256L * 1024 // 256KB floor for audio chunks
        internal const val AUDIO_MAX_CHUNK_SIZE = 1024L * 1024 // 1MB ceiling to avoid YouTube CDN throttling
        private const val AUDIO_TARGET_CHUNKS = 4L

        /**
         * Video streams keep 4 MB chunks to preserve resumable chunk cadence on large files.
         * Audio streams (typically 2-6 MB) are split into 4 concurrent 256 KB-1 MB chunks so
         * YouTube's googlevideo.com CDN does not throttle them to single-stream playback pacing.
         */
        internal fun computeChunkSize(
            totalSize: Long,
            type: com.arslandaim.playtube.data.local.ChunkType
        ): Long {
            if (type != com.arslandaim.playtube.data.local.ChunkType.AUDIO) {
                return VIDEO_CHUNK_SIZE
            }
            if (totalSize <= 0L) return AUDIO_MIN_CHUNK_SIZE
            return ((totalSize + AUDIO_TARGET_CHUNKS - 1L) / AUDIO_TARGET_CHUNKS)
                .coerceIn(AUDIO_MIN_CHUNK_SIZE, AUDIO_MAX_CHUNK_SIZE)
        }

        /**
         * Appends an incrementing `rn` (request number) query param to googlevideo.com URLs
         * when not already present, matching official player range-request behavior.
         */
        internal fun decorateRangeUrl(url: String, requestNumber: Int): String {
            if (!url.contains("googlevideo.com", ignoreCase = true)) return url
            if (url.contains("&rn=") || url.contains("?rn=")) return url
            val separator = if (url.contains('?')) '&' else '?'
            return "$url${separator}rn=$requestNumber"
        }
    }

    suspend fun download(
        url: String,
        outputFile: File,
        missionId: Long,
        type: com.arslandaim.playtube.data.local.ChunkType,
        onProgress: (Long) -> Unit
    ): Long = withContext(Dispatchers.IO) {
        val totalSize = getFileSize(url)
        if (totalSize == -403L) throw Exception("403")
        if (totalSize <= 0) throw java.io.IOException("Failed to get file size")

        outputFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
            val usableSpace = parent.usableSpace
            if (usableSpace in 1 until totalSize) {
                throw java.io.IOException("Insufficient storage space (${usableSpace / (1024 * 1024)} MB available, ${totalSize / (1024 * 1024)} MB required)")
            }
        }

        // Pre-allocate file
        RandomAccessFile(outputFile, "rw").use { raf ->
            if (raf.length() != totalSize) {
                raf.setLength(totalSize)
            }
        }

        val existingChunks = missionDao.getChunksForMission(missionId).filter { it.type == type }
        val expectedEndByte = totalSize - 1
        val chunks = if (existingChunks.isEmpty() || existingChunks.maxOf { it.endByte } != expectedEndByte) {
            if (existingChunks.isNotEmpty()) {
                missionDao.deleteChunksForMissionAndType(missionId, type)
            }
            createChunks(missionId, totalSize, type)
        } else {
            existingChunks
        }

        val downloadedBytes = AtomicLong(chunks.sumOf { it.bytesDownloaded })
        
        val deferreds = chunks.filter { !it.isCompleted }.map { chunk ->
            async {
                downloadChunkWithRetry(url, outputFile, chunk, downloadedBytes, onProgress)
            }
        }

        deferreds.awaitAll()
        totalSize
    }

    private suspend fun createChunks(
        missionId: Long,
        totalSize: Long,
        type: com.arslandaim.playtube.data.local.ChunkType
    ): List<DownloadChunkEntity> {
        val chunkSize = computeChunkSize(totalSize, type)
        val chunks = mutableListOf<DownloadChunkEntity>()
        var start = 0L
        var index = 0
        while (start < totalSize) {
            val end = (start + chunkSize - 1).coerceAtMost(totalSize - 1)
            val chunk = DownloadChunkEntity(
                missionId = missionId,
                chunkIndex = index++,
                startByte = start,
                endByte = end,
                type = type
            )
            val id = missionDao.insertChunk(chunk)
            chunks.add(chunk.copy(id = id))
            start = end + 1
        }
        return chunks
    }

    private suspend fun downloadChunkWithRetry(
        url: String,
        outputFile: File,
        chunk: DownloadChunkEntity,
        downloadedBytes: AtomicLong,
        onProgress: (Long) -> Unit
    ) {
        var attempt = 0
        val maxRetries = 5
        while (attempt < maxRetries) {
            try {
                val freshChunk = missionDao.getChunkById(chunk.id) ?: chunk
                downloadChunk(url, outputFile, freshChunk, downloadedBytes, onProgress)
                return
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (e.message?.contains("403") == true || e.message?.contains("Forbidden") == true) throw e
                
                attempt++
                if (attempt >= maxRetries) throw e
                val delayTime = (1000L * attempt * attempt).coerceAtMost(15000L)
                PTLog.w("ParallelDownloader", "Retrying chunk ${chunk.chunkIndex} (attempt $attempt/$maxRetries): ${e.message}")
                delay(delayTime)
            }
        }
    }

    private suspend fun downloadChunk(
        url: String,
        outputFile: File,
        chunk: DownloadChunkEntity,
        downloadedBytes: AtomicLong,
        onProgress: (Long) -> Unit
    ) {
        semaphore.acquire()
        var currentChunkProgress = chunk.bytesDownloaded
        var completed = false
        try {
            val start = chunk.startByte + currentChunkProgress
            if (start > chunk.endByte) {
                completed = true
                missionDao.updateChunkProgress(chunk.id, currentChunkProgress, true)
                return
            }

            val requestUrl = decorateRangeUrl(url, requestCounter.getAndIncrement())
            val request = Request.Builder()
                .url(requestUrl)
                .header("User-Agent", Constants.resolveStreamUserAgent(url))
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=$start-${chunk.endByte}")
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 403) throw java.io.IOException("403 Forbidden")
                if (!response.isSuccessful) throw java.io.IOException("Chunk download failed: ${response.code}")
                val body = response.body ?: throw java.io.IOException("Empty body")
                
                RandomAccessFile(outputFile, "rw").use { raf ->
                    raf.seek(start)
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    var bytesSinceLastDbSync = 0L
                    
                    body.byteStream().use { input ->
                        while (input.read(buffer).also { read = it } != -1) {
                            currentCoroutineContext().ensureActive()
                            raf.write(buffer, 0, read)
                            currentChunkProgress += read
                            bytesSinceLastDbSync += read
                            downloadedBytes.addAndGet(read.toLong())
                            onProgress(downloadedBytes.get())
                            
                            // Periodically update DB to avoid excessive writes
                            if (bytesSinceLastDbSync >= 512 * 1024) {
                                bytesSinceLastDbSync = 0L
                                missionDao.updateChunkProgress(chunk.id, currentChunkProgress, false)
                            }
                        }
                    }
                    completed = true
                    missionDao.updateChunkProgress(chunk.id, currentChunkProgress, true)
                }
            }
        } finally {
            if (!completed && currentChunkProgress > chunk.bytesDownloaded) {
                withContext(NonCancellable) {
                    missionDao.updateChunkProgress(chunk.id, currentChunkProgress, false)
                }
            }
            semaphore.release()
        }
    }

    suspend fun getFileSize(url: String): Long = withContext(Dispatchers.IO) {
        var attempt = 0
        val maxRetries = 5
        val streamUserAgent = Constants.resolveStreamUserAgent(url)
        while (attempt < maxRetries) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", streamUserAgent)
                    .header("Accept-Encoding", "identity")
                    .head()
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.code == 403) return@withContext -403L
                    if (response.isSuccessful) {
                        val len = response.header("Content-Length")?.toLongOrNull() ?: response.body?.contentLength() ?: 0L
                        if (len > 0L) return@withContext len
                    }
                    
                    // Fallback: Try GET with Range 0-0 if HEAD fails or returned 0
                    val probeUrl = decorateRangeUrl(url, requestCounter.getAndIncrement())
                    val getRequest = Request.Builder()
                        .url(probeUrl)
                        .header("User-Agent", streamUserAgent)
                        .header("Accept-Encoding", "identity")
                        .header("Range", "bytes=0-0")
                        .build()

                    client.newCall(getRequest).execute().use { getResponse ->
                        if (getResponse.code == 403) return@withContext -403L
                        val contentRange = getResponse.header("Content-Range")
                        val total = contentRange?.substringAfterLast("/")?.toLongOrNull() ?: 0L
                        if (total > 0L) return@withContext total
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                PTLog.w("ParallelDownloader", "Failed to probe file size (attempt ${attempt + 1}/$maxRetries): ${e.message}")
            }
            attempt++
            if (attempt < maxRetries) {
                delay(1000L * attempt)
            }
        }
        0L
    }
}
