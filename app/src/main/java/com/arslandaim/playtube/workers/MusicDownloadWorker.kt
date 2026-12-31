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
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Isolated WorkManager worker for offline audio-only downloads in PlayTube Music.
 * Never touches PlayTube's video DownloadService or ExoPlayer download cache.
 */
@HiltWorker
class MusicDownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val musicRepository: MusicRepository,
    @MediaHttpClient private val baseMediaClient: OkHttpClient
) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "MusicDownloadWorker"
        private const val NOTIFICATION_ID = 3
        private const val BUFFER_SIZE = 32 * 1024
        private const val PROGRESS_UPDATE_INTERVAL_MS = 350L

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

            val resolved = musicRepository.resolveAudioStream(
                videoId = videoId,
                quality = quality,
                forceRefresh = true
            )
            if (resolved == null || resolved.uri.isBlank()) {
                markFailed(videoId, title, artist, artistId, album, albumId, thumbnailUrl, durationMs)
                return@withContext if (runAttemptCount < 2) Result.retry() else Result.failure()
            }

            if (resolved.isLocalFile && File(resolved.uri).exists()) {
                return@withContext Result.success()
            }

            val mimeType = resolved.mimeType ?: "audio/mp4"
            val ext = when {
                mimeType.contains("webm", ignoreCase = true) ||
                    mimeType.contains("opus", ignoreCase = true) -> "webm"
                else -> "m4a"
            }
            val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val targetDir = musicDownloadsDir(context)
            val finalFile = File(targetDir, "$safeId.$ext")
            partFile = File(targetDir, "$safeId.$ext.part")
            if (partFile.exists()) partFile.delete()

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
                    totalBytes = 0L,
                    downloadedBytes = 0L,
                    status = MusicDownloadStatus.DOWNLOADING,
                    downloadedAt = System.currentTimeMillis()
                )
            )

            val downloadClient = baseMediaClient.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url(resolved.uri)
                .header("User-Agent", resolved.userAgent ?: Constants.DEFAULT_USER_AGENT)
                .header("Accept-Encoding", "identity")
                .build()

            var downloadedBytes = 0L
            var totalBytes: Long

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("HTTP ${response.code} downloading music stream")
                }
                val body = response.body
                totalBytes = body.contentLength().coerceAtLeast(0L)

                var lastReportTime = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            ensureActive()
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
                                setProgress(workDataOf("progress" to pct, KEY_VIDEO_ID to videoId))
                                promoteForeground(title, pct, indeterminate = totalBytes <= 0L)
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (downloadedBytes <= 0L || !partFile.exists()) {
                throw IllegalStateException("Downloaded audio file is empty")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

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

    private suspend fun promoteForeground(title: String, progress: Int, indeterminate: Boolean) {
        runCatching {
            val notification = NotificationCompat.Builder(context, Constants.DOWNLOAD_CHANNEL_ID)
                .setContentTitle(context.getString(R.string.music_downloading_title))
                .setContentText(title)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress, indeterminate)
                .build()

            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                ForegroundInfo(NOTIFICATION_ID, notification)
            }
            setForeground(info)
        }.onFailure { e ->
            PTLog.w(TAG, "Could not promote music download to foreground: ${e.message}")
        }
    }
}
