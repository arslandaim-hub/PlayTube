/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.music.MusicRecommendationEngine
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.workers.MusicDownloadWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates offline audio downloads for PlayTube Music.
 * Completely isolated from PlayTube's video download manager/service.
 */
@Singleton
class MusicDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val recommendationEngine: MusicRecommendationEngine,
    private val preferencesManager: PreferencesManager
) {
    private fun workName(videoId: String): String = "playtube_music_download_$videoId"

    fun observeDownloads(): Flow<List<MusicDownloadEntity>> = musicRepository.observeDownloads()

    fun observeCompletedDownloads(): Flow<List<MusicDownloadEntity>> =
        musicRepository.observeCompletedDownloads()

    fun observeDownload(videoId: String): Flow<MusicDownloadEntity?> =
        musicRepository.observeDownload(videoId)

    suspend fun downloadTrack(
        track: MusicTrack,
        quality: MusicAudioQuality? = null
    ) {
        if (track.videoId.isBlank()) return
        val existing = musicRepository.getDownload(track.videoId)
        if (existing?.status == MusicDownloadStatus.COMPLETED && File(existing.filePath).exists()) {
            return
        }

        val resolvedQuality = quality ?: runCatching {
            val saved = preferencesManager.musicDownloadQuality.first()
            MusicAudioQuality.entries.firstOrNull { it.name.equals(saved, ignoreCase = true) }
                ?: MusicAudioQuality.HIGH
        }.getOrDefault(MusicAudioQuality.HIGH)

        val wifiOnly = runCatching {
            preferencesManager.isMusicWifiOnlyDownloads.first()
        }.getOrDefault(false)

        musicRepository.upsertDownload(
            MusicDownloadEntity(
                videoId = track.videoId,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId,
                album = track.album,
                albumId = track.albumId,
                thumbnailUrl = track.thumbnailUrl,
                durationMs = track.durationMs,
                filePath = existing?.filePath.orEmpty(),
                status = MusicDownloadStatus.QUEUED,
                downloadedAt = System.currentTimeMillis()
            )
        )

        val request = OneTimeWorkRequestBuilder<MusicDownloadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    MusicDownloadWorker.KEY_VIDEO_ID to track.videoId,
                    MusicDownloadWorker.KEY_TITLE to track.title,
                    MusicDownloadWorker.KEY_ARTIST to track.artist,
                    MusicDownloadWorker.KEY_ARTIST_ID to track.artistId,
                    MusicDownloadWorker.KEY_ALBUM to track.album,
                    MusicDownloadWorker.KEY_ALBUM_ID to track.albumId,
                    MusicDownloadWorker.KEY_THUMBNAIL_URL to track.thumbnailUrl,
                    MusicDownloadWorker.KEY_DURATION_MS to track.durationMs,
                    MusicDownloadWorker.KEY_QUALITY to resolvedQuality.name
                )
            )
            .addTag("playtube_music_download")
            .build()

        val policy = if (existing?.status == MusicDownloadStatus.FAILED) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        WorkManager.getInstance(context)
            .enqueueUniqueWork(workName(track.videoId), policy, request)

        val isIncognito = runCatching {
            !preferencesManager.isHistoryEnabled.first() || preferencesManager.isMusicHistoryPaused.first()
        }.getOrDefault(false)
        recommendationEngine.recordSaveOrDownloadSignal(track, isIncognito = isIncognito)
    }

    suspend fun downloadTracks(
        tracks: List<MusicTrack>,
        quality: MusicAudioQuality? = null
    ) {
        tracks.distinctBy { it.videoId }.forEach { track ->
            downloadTrack(track, quality)
        }
    }

    suspend fun getTotalDownloadedBytes(): Long = withContext(Dispatchers.IO) {
        val dir = MusicDownloadWorker.musicDownloadsDir(context)
        if (!dir.exists()) return@withContext 0L
        dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    suspend fun cancelOrDeleteDownload(videoId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(videoId))
        val existing = musicRepository.getDownload(videoId)
        withContext(Dispatchers.IO) {
            existing?.filePath?.takeIf { it.isNotBlank() }?.let { path ->
                runCatching { File(path).delete() }
                runCatching { File("$path.part").delete() }
            }
            val dir = MusicDownloadWorker.musicDownloadsDir(context)
            val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            listOf("$safeId.m4a", "$safeId.m4a.part", "$safeId.webm", "$safeId.webm.part").forEach { name ->
                runCatching { File(dir, name).delete() }
            }
        }
        musicRepository.deleteDownloadRecord(videoId)
    }
}
