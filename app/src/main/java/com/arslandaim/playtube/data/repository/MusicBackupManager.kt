/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.WorkManager
import com.arslandaim.playtube.data.local.PlayTubeDatabase
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicCoPlayEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistTrackEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity
import com.arslandaim.playtube.domain.music.MusicRecommendationEngine
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.workers.MusicDownloadWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class PlayTubeMusicBackup(
    @SerialName("format") val format: String = "",
    @SerialName("version") val version: Int = MusicBackupManager.CURRENT_BACKUP_VERSION,
    @SerialName("timestamp") val timestamp: Long = System.currentTimeMillis(),
    @SerialName("includesAudioFiles") val includesAudioFiles: Boolean = false,
    @SerialName("history") val history: List<MusicHistoryEntity> = emptyList(),
    @SerialName("likes") val likes: List<MusicLikeEntity> = emptyList(),
    @SerialName("artistAffinities") val artistAffinities: List<MusicArtistAffinityEntity> = emptyList(),
    @SerialName("coPlayGraph") val coPlayGraph: List<MusicCoPlayEntity> = emptyList(),
    @SerialName("playlists") val playlists: List<MusicPlaylistEntity> = emptyList(),
    @SerialName("playlistTracks") val playlistTracks: List<MusicPlaylistTrackEntity> = emptyList(),
    @SerialName("searchHistory") val searchHistory: List<MusicSearchHistoryEntity> = emptyList(),
    @SerialName("downloads") val downloads: List<MusicBackupDownloadEntry> = emptyList(),
    @SerialName("preferences") val preferences: PlayTubeMusicPreferences? = null
)

@Serializable
data class MusicBackupDownloadEntry(
    @SerialName("videoId") val videoId: String,
    @SerialName("title") val title: String,
    @SerialName("artist") val artist: String,
    @SerialName("artistId") val artistId: String? = null,
    @SerialName("album") val album: String? = null,
    @SerialName("albumId") val albumId: String? = null,
    @SerialName("thumbnailUrl") val thumbnailUrl: String,
    @SerialName("durationMs") val durationMs: Long = 0L,
    @SerialName("archiveFileName") val archiveFileName: String,
    @SerialName("mimeType") val mimeType: String = "audio/mp4",
    @SerialName("bitrateKbps") val bitrateKbps: Int = 128,
    @SerialName("totalBytes") val totalBytes: Long = 0L,
    @SerialName("downloadedAt") val downloadedAt: Long = System.currentTimeMillis()
)

@Serializable
data class PlayTubeMusicPreferences(
    @SerialName("streamingQuality") val streamingQuality: String? = null,
    @SerialName("downloadQuality") val downloadQuality: String? = null,
    @SerialName("wifiOnlyDownloads") val wifiOnlyDownloads: Boolean? = null,
    @SerialName("autoplayEnabled") val autoplayEnabled: Boolean? = null,
    @SerialName("skipSilenceEnabled") val skipSilenceEnabled: Boolean? = null,
    @SerialName("loudnessNormalizationEnabled") val loudnessNormalizationEnabled: Boolean? = null,
    @SerialName("musicHistoryPaused") val musicHistoryPaused: Boolean? = null,
    @SerialName("amoledDynamicColorEnabled") val amoledDynamicColorEnabled: Boolean? = null
)

data class MusicBackupSummary(
    val playlistCount: Int,
    val likedCount: Int,
    val historyCount: Int,
    val audioFileCount: Int,
    val totalAudioBytes: Long
)

sealed interface MusicBackupProgress {
    data class Running(
        val isRestore: Boolean,
        val status: String,
        val completedSteps: Int = 0,
        val totalSteps: Int = 0
    ) : MusicBackupProgress
}

/**
 * Dedicated backup creation and restoration manager for PlayTube Music.
 * Packages all PlayTube Music Room tables, preferences, and optionally offline downloaded
 * audio files into a portable `.zip` archive without touching PlayTube's video data.
 */
@Singleton
class MusicBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: PlayTubeDatabase,
    private val preferencesManager: PreferencesManager,
    private val recommendationEngine: MusicRecommendationEngine
) {
    private val _progress = MutableStateFlow<MusicBackupProgress?>(null)
    val progress: StateFlow<MusicBackupProgress?> = _progress.asStateFlow()

    suspend fun createBackup(
        uri: Uri,
        includeAudioFiles: Boolean
    ): Result<MusicBackupSummary> = withContext(Dispatchers.IO) {
        try {
            _progress.value = MusicBackupProgress.Running(
                isRestore = false,
                status = "Collecting PlayTube Music library..."
            )

            val musicDao = database.musicDao()
            val history = musicDao.getAllHistoryStatic()
            val likes = musicDao.getAllLikesStatic()
            val artistAffinities = musicDao.getAllArtistAffinitiesStatic()
            val coPlayGraph = musicDao.getAllCoPlayEdgesStatic()
            val playlists = musicDao.getAllPlaylistsStatic()
            val playlistTracks = musicDao.getAllPlaylistTracksStatic()
            val searchHistory = musicDao.getAllSearchHistoryStatic()
            val completedDownloads = musicDao.getCompletedDownloadsStatic()

            val audioFilesToPack = mutableListOf<Pair<String, File>>()
            val downloadEntries = mutableListOf<MusicBackupDownloadEntry>()
            val usedArchiveNames = HashSet<String>()

            for (download in completedDownloads) {
                val sourceFile = download.filePath.takeIf { it.isNotBlank() }?.let { File(it) }
                val rawName = sourceFile?.name?.takeIf { it.isNotBlank() }
                    ?: defaultAudioFileName(download.videoId, download.mimeType)
                val safeName = sanitizeAudioFileName(rawName)
                    ?: defaultAudioFileName(download.videoId, download.mimeType)

                val uniqueName = if (usedArchiveNames.add(safeName)) {
                    safeName
                } else {
                    val fallback = defaultAudioFileName(download.videoId, download.mimeType)
                    usedArchiveNames.add(fallback)
                    fallback
                }

                val existsOnDisk = sourceFile != null && sourceFile.isFile && sourceFile.length() > 0L
                if (includeAudioFiles && existsOnDisk) {
                    audioFilesToPack.add(uniqueName to sourceFile)
                }

                if (existsOnDisk || !includeAudioFiles) {
                    downloadEntries.add(
                        MusicBackupDownloadEntry(
                            videoId = download.videoId,
                            title = download.title,
                            artist = download.artist,
                            artistId = download.artistId,
                            album = download.album,
                            albumId = download.albumId,
                            thumbnailUrl = download.thumbnailUrl,
                            durationMs = download.durationMs,
                            archiveFileName = uniqueName,
                            mimeType = download.mimeType,
                            bitrateKbps = download.bitrateKbps,
                            totalBytes = if (existsOnDisk) sourceFile.length() else download.totalBytes,
                            downloadedAt = download.downloadedAt
                        )
                    )
                }
            }

            val prefs = PlayTubeMusicPreferences(
                streamingQuality = preferencesManager.musicStreamingQuality.first(),
                downloadQuality = preferencesManager.musicDownloadQuality.first(),
                wifiOnlyDownloads = preferencesManager.isMusicWifiOnlyDownloads.first(),
                autoplayEnabled = preferencesManager.isMusicAutoplayEnabled.first(),
                skipSilenceEnabled = preferencesManager.isMusicSkipSilenceEnabled.first(),
                loudnessNormalizationEnabled = preferencesManager.isMusicLoudnessNormalizationEnabled.first(),
                musicHistoryPaused = preferencesManager.isMusicHistoryPaused.first(),
                amoledDynamicColorEnabled = preferencesManager.isMusicAmoledDynamicColorEnabled.first()
            )

            val backup = PlayTubeMusicBackup(
                format = FORMAT_IDENTIFIER,
                version = CURRENT_BACKUP_VERSION,
                timestamp = System.currentTimeMillis(),
                includesAudioFiles = includeAudioFiles && audioFilesToPack.isNotEmpty(),
                history = history,
                likes = likes,
                artistAffinities = artistAffinities,
                coPlayGraph = coPlayGraph,
                playlists = playlists,
                playlistTracks = playlistTracks,
                searchHistory = searchHistory,
                downloads = downloadEntries,
                preferences = prefs
            )

            val outputStream = context.contentResolver.openOutputStream(uri)
                ?: return@withContext Result.failure(IOException("Could not open destination file for writing"))

            outputStream.use { rawOut ->
                writeBackupArchive(
                    outputStream = rawOut,
                    backup = backup,
                    audioFiles = audioFilesToPack
                ) { completed, total, statusText ->
                    _progress.value = MusicBackupProgress.Running(
                        isRestore = false,
                        status = statusText,
                        completedSteps = completed,
                        totalSteps = total
                    )
                }
            }

            val summary = MusicBackupSummary(
                playlistCount = playlists.size,
                likedCount = likes.count { it.isLiked },
                historyCount = history.size,
                audioFileCount = audioFilesToPack.size,
                totalAudioBytes = audioFilesToPack.sumOf { it.second.length() }
            )
            Result.success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PTLog.e(TAG, "Failed to create PlayTube Music backup", e)
            Result.failure(e)
        } finally {
            _progress.value = null
        }
    }

    suspend fun restoreBackup(uri: Uri): Result<MusicBackupSummary> = withContext(Dispatchers.IO) {
        val downloadsDir = MusicDownloadWorker.musicDownloadsDir(context)
        val stagingDir = File(downloadsDir, ".restore_staging_${System.currentTimeMillis()}")
        try {
            _progress.value = MusicBackupProgress.Running(
                isRestore = true,
                status = "Reading backup archive..."
            )

            val extracted = readBackupArchive(
                openStream = { context.contentResolver.openInputStream(uri) },
                stagingDir = stagingDir
            ) { extractedCount, statusText ->
                _progress.value = MusicBackupProgress.Running(
                    isRestore = true,
                    status = statusText,
                    completedSteps = extractedCount,
                    totalSteps = 0
                )
            }

            val parsed = extracted.backup

            // Stop any active music download workers before updating files and download rows
            runCatching {
                WorkManager.getInstance(context).cancelAllWorkByTag("playtube_music_download")
            }

            _progress.value = MusicBackupProgress.Running(
                isRestore = true,
                status = "Restoring music files & library..."
            )

            val restoredDownloads = resolveRestoredDownloads(
                entries = parsed.downloads,
                targetDownloadsDir = downloadsDir,
                extractedAudioFiles = extracted.extractedAudioFiles,
                pruneUnlistedAudioFiles = parsed.includesAudioFiles
            )

            // Atomically replace ONLY PlayTube Music tables — never touch PlayTube video tables
            database.runInTransaction {
                val musicDao = database.musicDao()
                musicDao.clearHistorySync()
                musicDao.clearLikesSync()
                musicDao.clearArtistAffinitiesSync()
                musicDao.clearCoPlayEdgesSync()
                musicDao.clearPlaylistTracksSync()
                musicDao.clearPlaylistsSync()
                musicDao.clearDownloadsSync()
                musicDao.clearSearchHistorySync()

                musicDao.insertHistoryIgnoreSync(parsed.history)
                musicDao.insertLikesIgnoreSync(parsed.likes)
                musicDao.insertArtistAffinitiesIgnoreSync(parsed.artistAffinities)
                musicDao.insertCoPlayEdgesIgnoreSync(parsed.coPlayGraph)
                musicDao.insertPlaylistsIgnoreSync(parsed.playlists)
                musicDao.insertPlaylistTracksIgnoreSync(parsed.playlistTracks)
                if (restoredDownloads.isNotEmpty()) {
                    musicDao.insertDownloadsReplaceSync(restoredDownloads)
                }
                musicDao.insertSearchHistoryIgnoreSync(parsed.searchHistory)
            }

            // Restore isolated PlayTube Music preferences
            parsed.preferences?.let { prefs ->
                coroutineScope {
                    prefs.streamingQuality?.let { launch { preferencesManager.setMusicStreamingQuality(it) } }
                    prefs.downloadQuality?.let { launch { preferencesManager.setMusicDownloadQuality(it) } }
                    prefs.wifiOnlyDownloads?.let { launch { preferencesManager.setMusicWifiOnlyDownloads(it) } }
                    prefs.autoplayEnabled?.let { launch { preferencesManager.setMusicAutoplayEnabled(it) } }
                    prefs.skipSilenceEnabled?.let { launch { preferencesManager.setMusicSkipSilenceEnabled(it) } }
                    prefs.loudnessNormalizationEnabled?.let { launch { preferencesManager.setMusicLoudnessNormalizationEnabled(it) } }
                    prefs.musicHistoryPaused?.let { launch { preferencesManager.setMusicHistoryPaused(it) } }
                    prefs.amoledDynamicColorEnabled?.let { launch { preferencesManager.setMusicAmoledDynamicColorEnabled(it) } }
                }
            }

            recommendationEngine.invalidateCache()

            val summary = MusicBackupSummary(
                playlistCount = parsed.playlists.size,
                likedCount = parsed.likes.count { it.isLiked },
                historyCount = parsed.history.size,
                audioFileCount = restoredDownloads.size,
                totalAudioBytes = restoredDownloads.sumOf { it.totalBytes }
            )
            Result.success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PTLog.e(TAG, "Failed to restore PlayTube Music backup", e)
            Result.failure(e)
        } finally {
            runCatching { stagingDir.deleteRecursively() }
            _progress.value = null
        }
    }

    internal data class ExtractedMusicBackup(
        val backup: PlayTubeMusicBackup,
        val extractedAudioFiles: Map<String, File>
    )

    companion object {
        private const val TAG = "MusicBackupManager"
        private const val BUFFER_SIZE = 64 * 1024
        const val CURRENT_BACKUP_VERSION = 1
        const val FORMAT_IDENTIFIER = "playtube_music_backup"
        const val MANIFEST_ENTRY_NAME = "music_backup.json"
        const val AUDIO_DIR_PREFIX = "audio/"

        private val ALLOWED_AUDIO_EXTENSIONS = setOf(
            "m4a", "webm", "opus", "mp3", "ogg", "aac", "mp4", "flac", "wav"
        )

        private val backupJson = Json {
            ignoreUnknownKeys = true
            prettyPrint = false
            encodeDefaults = true
        }

        internal fun defaultAudioFileName(videoId: String, mimeType: String): String {
            val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "track" }
            val ext = if (mimeType.contains("webm", ignoreCase = true) || mimeType.contains("opus", ignoreCase = true)) {
                "webm"
            } else {
                "m4a"
            }
            return "$safeId.$ext"
        }

        /**
         * Strictly sanitizes a ZIP audio entry filename to block Zip Slip path traversal
         * and reject unexpected or hidden files.
         */
        internal fun sanitizeAudioFileName(rawName: String): String? {
            if (rawName.isBlank() || rawName.contains("..") || rawName.contains('\\') || rawName.contains('/')) {
                return null
            }
            if (rawName.startsWith(".")) return null
            val ext = rawName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
            if (ext !in ALLOWED_AUDIO_EXTENSIONS) return null
            val base = rawName.substringBeforeLast('.')
            if (base.isBlank() || !base.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
                return null
            }
            return "$base.$ext"
        }

        internal fun writeBackupArchive(
            outputStream: OutputStream,
            backup: PlayTubeMusicBackup,
            audioFiles: List<Pair<String, File>>,
            onProgress: (completed: Int, total: Int, status: String) -> Unit = { _, _, _ -> }
        ) {
            val totalSteps = 1 + audioFiles.size
            val buffer = ByteArray(BUFFER_SIZE)
            ZipOutputStream(BufferedOutputStream(outputStream, BUFFER_SIZE)).use { zos ->
                // 1. Write compressed manifest JSON
                onProgress(0, totalSteps, "Writing PlayTube Music metadata...")
                zos.setLevel(Deflater.DEFAULT_COMPRESSION)
                zos.putNextEntry(ZipEntry(MANIFEST_ENTRY_NAME))
                val manifestBytes = backupJson.encodeToString(backup).toByteArray(Charsets.UTF_8)
                zos.write(manifestBytes)
                zos.closeEntry()

                // 2. Stream already-compressed audio files with NO_COMPRESSION for speed & low RAM
                if (audioFiles.isNotEmpty()) {
                    zos.setLevel(Deflater.NO_COMPRESSION)
                }
                audioFiles.forEachIndexed { index, (archiveFileName, file) ->
                    val safeName = sanitizeAudioFileName(archiveFileName) ?: return@forEachIndexed
                    if (!file.isFile || !file.canRead()) return@forEachIndexed
                    onProgress(
                        index + 1,
                        totalSteps,
                        "Packing audio file ${index + 1} of ${audioFiles.size}..."
                    )
                    zos.putNextEntry(ZipEntry("$AUDIO_DIR_PREFIX$safeName"))
                    BufferedInputStream(FileInputStream(file), BUFFER_SIZE).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()
                }
                onProgress(totalSteps, totalSteps, "Finalizing backup archive...")
            }
        }

        internal fun readBackupArchive(
            openStream: () -> InputStream?,
            stagingDir: File,
            onProgress: (extractedAudioCount: Int, status: String) -> Unit = { _, _ -> }
        ): ExtractedMusicBackup {
            var parsedBackup: PlayTubeMusicBackup? = null
            val extractedAudio = LinkedHashMap<String, File>()
            val buffer = ByteArray(BUFFER_SIZE)

            // 1. Try reading as ZIP archive first
            var zipReadSucceeded = false
            runCatching {
                openStream()?.use { rawIn ->
                    ZipInputStream(BufferedInputStream(rawIn, BUFFER_SIZE)).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            zipReadSucceeded = true
                            val entryName = entry.name
                            if (!entry.isDirectory && !entryName.contains("__MACOSX")) {
                                when {
                                    entryName.equals(MANIFEST_ENTRY_NAME, ignoreCase = true) ||
                                        (parsedBackup == null && entryName.endsWith(".json", ignoreCase = true) && !entryName.contains('/')) -> {
                                        onProgress(extractedAudio.size, "Reading backup metadata...")
                                        val jsonText = InputStreamReader(zis, Charsets.UTF_8).readText()
                                        decodeMusicBackupJson(jsonText)?.let { parsedBackup = it }
                                    }

                                    entryName.startsWith(AUDIO_DIR_PREFIX, ignoreCase = true) -> {
                                        val rawFileName = entryName.substring(AUDIO_DIR_PREFIX.length)
                                        val safeName = sanitizeAudioFileName(rawFileName)
                                        if (safeName != null) {
                                            if (!stagingDir.exists()) stagingDir.mkdirs()
                                            val canonicalRoot = stagingDir.canonicalPath + File.separator
                                            val targetFile = File(stagingDir, safeName)
                                            if (targetFile.canonicalPath.startsWith(canonicalRoot)) {
                                                BufferedOutputStream(FileOutputStream(targetFile), BUFFER_SIZE).use { out ->
                                                    while (true) {
                                                        val read = zis.read(buffer)
                                                        if (read <= 0) break
                                                        out.write(buffer, 0, read)
                                                    }
                                                }
                                                if (targetFile.length() > 0L) {
                                                    extractedAudio[safeName] = targetFile
                                                    onProgress(
                                                        extractedAudio.size,
                                                        "Extracting audio file ${extractedAudio.size}..."
                                                    )
                                                } else {
                                                    targetFile.delete()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
            }.onFailure { e ->
                PTLog.w(TAG, "Failed to read backup as ZIP, trying plain JSON fallback: ${e.message}")
            }

            // 2. Fallback: plain JSON file (e.g. extracted music_backup.json or legacy backup.json)
            if (parsedBackup == null && !zipReadSucceeded) {
                openStream()?.use { rawIn ->
                    val jsonText = InputStreamReader(rawIn, Charsets.UTF_8).readText()
                    parsedBackup = decodeMusicBackupJson(jsonText)
                }
            }

            val finalBackup = parsedBackup
                ?: throw IOException("Not a valid PlayTube Music backup file")

            return ExtractedMusicBackup(
                backup = finalBackup,
                extractedAudioFiles = extractedAudio
            )
        }

        private fun decodeMusicBackupJson(text: String): PlayTubeMusicBackup? {
            // Primary format: dedicated PlayTubeMusicBackup with explicit format marker
            val primary = runCatching {
                backupJson.decodeFromString<PlayTubeMusicBackup>(text)
            }.getOrNull()
            if (primary != null && primary.format == FORMAT_IDENTIFIER) {
                return primary
            }

            // Fallback compatibility: legacy full PlayTubeBackup containing music tables
            val legacy = runCatching {
                backupJson.decodeFromString<PlayTubeBackup>(text)
            }.getOrNull()
            if (legacy != null && (legacy.musicHistory != null || legacy.musicLikes != null || legacy.musicPlaylists != null)) {
                return PlayTubeMusicBackup(
                    format = FORMAT_IDENTIFIER,
                    version = CURRENT_BACKUP_VERSION,
                    timestamp = legacy.timestamp,
                    includesAudioFiles = false,
                    history = legacy.musicHistory.orEmpty(),
                    likes = legacy.musicLikes.orEmpty(),
                    playlists = legacy.musicPlaylists.orEmpty(),
                    playlistTracks = legacy.musicPlaylistTracks.orEmpty()
                )
            }
            return null
        }

        internal fun resolveRestoredDownloads(
            entries: List<MusicBackupDownloadEntry>,
            targetDownloadsDir: File,
            extractedAudioFiles: Map<String, File>,
            pruneUnlistedAudioFiles: Boolean
        ): List<MusicDownloadEntity> {
            if (!targetDownloadsDir.exists()) targetDownloadsDir.mkdirs()

            val restored = mutableListOf<MusicDownloadEntity>()
            val activeFileNames = HashSet<String>()

            for (entry in entries) {
                val safeName = sanitizeAudioFileName(entry.archiveFileName) ?: continue
                val destFile = File(targetDownloadsDir, safeName)
                val stagedFile = extractedAudioFiles[safeName]

                val fileReady = if (stagedFile != null && stagedFile.isFile && stagedFile.length() > 0L) {
                    moveOrCopyFile(stagedFile, destFile)
                } else {
                    destFile.isFile && destFile.length() > 0L
                }

                if (fileReady && destFile.isFile && destFile.length() > 0L) {
                    activeFileNames.add(safeName)
                    val fileSize = destFile.length()
                    restored.add(
                        MusicDownloadEntity(
                            videoId = entry.videoId,
                            title = entry.title,
                            artist = entry.artist,
                            artistId = entry.artistId,
                            album = entry.album,
                            albumId = entry.albumId,
                            thumbnailUrl = entry.thumbnailUrl,
                            durationMs = entry.durationMs,
                            filePath = destFile.absolutePath,
                            mimeType = entry.mimeType,
                            bitrateKbps = entry.bitrateKbps,
                            totalBytes = fileSize,
                            downloadedBytes = fileSize,
                            status = MusicDownloadStatus.COMPLETED,
                            downloadedAt = entry.downloadedAt
                        )
                    )
                }
            }

            if (pruneUnlistedAudioFiles) {
                targetDownloadsDir.listFiles()?.forEach { existing ->
                    if (existing.isFile &&
                        !existing.name.startsWith(".") &&
                        existing.name !in activeFileNames
                    ) {
                        runCatching { existing.delete() }
                    }
                }
            }

            return restored
        }

        private fun moveOrCopyFile(source: File, destination: File): Boolean {
            if (destination.exists()) {
                destination.delete()
            }
            if (source.renameTo(destination)) {
                return true
            }
            return runCatching {
                source.inputStream().use { input ->
                    destination.outputStream().use { output ->
                        input.copyTo(output, BUFFER_SIZE)
                    }
                }
                source.delete()
                true
            }.getOrDefault(false)
        }
    }
}
