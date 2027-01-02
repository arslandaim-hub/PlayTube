/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.arslandaim.playtube.data.local.*
import com.arslandaim.playtube.domain.repository.DataManagerRepository
import com.arslandaim.playtube.domain.repository.ImportProgress
import com.arslandaim.playtube.domain.usecase.GetRecommendationsUseCase
import com.arslandaim.playtube.workers.ImportWorker
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DataManagerRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: PlayTubeDatabase,
    private val preferencesManager: PreferencesManager,
    private val getRecommendationsUseCase: GetRecommendationsUseCase,
    private val json: Json
) : DataManagerRepository {

    override fun importTakeoutHistory(uri: Uri): Flow<ImportProgress> =
        enqueueImportWork(
            uri = uri,
            type = ImportWorker.TYPE_HISTORY,
            logLabel = "History"
        )

    override fun importTakeoutSubscriptions(uri: Uri): Flow<ImportProgress> =
        enqueueImportWork(
            uri = uri,
            type = ImportWorker.TYPE_SUBSCRIPTIONS,
            logLabel = "Subscriptions"
        )

    override fun importNewPipeSubscriptions(uri: Uri): Flow<ImportProgress> =
        enqueueImportWork(
            uri = uri,
            type = ImportWorker.TYPE_NEWPIPE_SUBSCRIPTIONS,
            logLabel = "NewPipe subscriptions"
        )

    private fun enqueueImportWork(
        uri: Uri,
        type: String,
        logLabel: String
    ): Flow<ImportProgress> = flow {
        emit(ImportProgress.Loading(0f, "Queuing background import..."))

        val workRequest = OneTimeWorkRequestBuilder<ImportWorker>()
            .setInputData(
                workDataOf(
                    ImportWorker.KEY_URI to uri.toString(),
                    ImportWorker.KEY_TYPE to type
                )
            )
            .build()

        val workManager = WorkManager.getInstance(context)
        workManager.enqueue(workRequest)

        val workInfoFlow = workManager.getWorkInfoByIdFlow(workRequest.id)

        workInfoFlow.collect { workInfo ->
            if (workInfo == null) return@collect

            val progress = workInfo.progress.getFloat(ImportWorker.PROGRESS_KEY, 0f)
            val status = workInfo.progress.getString(ImportWorker.STATUS_KEY) ?: "Importing..."

            when (workInfo.state) {
                androidx.work.WorkInfo.State.RUNNING -> {
                    emit(ImportProgress.Loading(progress, status))
                }
                androidx.work.WorkInfo.State.SUCCEEDED -> {
                    val count = workInfo.outputData.getInt(ImportWorker.COUNT_KEY, 0)
                    emit(ImportProgress.Success(count))
                    currentCoroutineContext().cancel()
                }
                androidx.work.WorkInfo.State.FAILED -> {
                    val error = workInfo.outputData.getString("error") ?: "Background import failed"
                    emit(ImportProgress.Error(error))
                    currentCoroutineContext().cancel()
                }
                androidx.work.WorkInfo.State.CANCELLED -> {
                    emit(ImportProgress.Error("Background import cancelled"))
                    currentCoroutineContext().cancel()
                }
                else -> {}
            }
        }
    }.catch { e ->
        if (e !is CancellationException) {
            PTLog.w("DataManager", "$logLabel import flow failed: ${e.message}")
            emit(ImportProgress.Error(com.arslandaim.playtube.utils.PlayTubeError.fromThrowable(e).getMessage()))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun createBackup(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val history = database.historyDao().getAllHistoryStatic()
            val favorites = database.favoriteDao().getAllFavoritesStatic()
            val playlistFavorites = database.playlistFavoriteDao().getAllPlaylistFavoritesStatic()
            val subscriptions = database.subscriptionDao().getAllSubscriptionsStatic()
            val searchHistory = database.searchHistoryDao().getAllSearchHistoryStatic()
            val userInterests = database.userInterestDao().getAllInterestsStatic()
            val blacklist = database.blacklistDao().getAllBlacklistedStatic()
            val localPlaylists = database.localPlaylistDao().getAllLocalPlaylistsStatic()
            val localPlaylistVideos = database.localPlaylistDao().getAllLocalPlaylistVideosStatic()
            val musicHistory = database.musicDao().getAllHistoryStatic()
            val musicLikes = database.musicDao().getAllLikesStatic()
            val musicPlaylists = database.musicDao().getAllPlaylistsStatic()
            val musicPlaylistTracks = database.musicDao().getAllPlaylistTracksStatic()
            
            val prefs = PlayTubePreferences(
                isHistoryEnabled = preferencesManager.isHistoryEnabled.first(),
                isSearchHistoryPaused = preferencesManager.isSearchHistoryPaused.first(),
                isPipEnabled = preferencesManager.isPipEnabled.first(),
                isBackgroundPlayEnabled = preferencesManager.isBackgroundPlayEnabled.first(),
                isSubtitlesEnabled = preferencesManager.isSubtitlesEnabled.first(),
                isOnboardingCompleted = preferencesManager.isOnboardingCompleted.first(),
                isSearchGridView = preferencesManager.isSearchGridView.first(),
                isAutoUpdateEnabled = preferencesManager.isAutoUpdateEnabled.first(),
                isRecommendationsPaused = preferencesManager.isRecommendationsPaused.first(),
                isPlayerGesturesEnabled = preferencesManager.isPlayerGesturesEnabled.first(),
                isDynamicColorEnabled = preferencesManager.isDynamicColorEnabled.first(),
                isBlockAiContentEnabled = preferencesManager.isBlockAiContentEnabled.first(),
                isHideViewCountsEnabled = preferencesManager.isHideViewCountsEnabled.first(),
                isHideLikeCountsEnabled = preferencesManager.isHideLikeCountsEnabled.first(),
                isHideSubscriberCountsEnabled = preferencesManager.isHideSubscriberCountsEnabled.first(),
                isHideCommentsEnabled = preferencesManager.isHideCommentsEnabled.first(),
                isHideHomeShortsEnabled = preferencesManager.isHideHomeShortsEnabled.first(),
                appThemeColor = preferencesManager.appThemeColor.first(),
                appThemeMode = preferencesManager.appThemeMode.first(),
                isAutoplayEnabled = preferencesManager.isAutoplayEnabled.first(),
                preferredSubtitleLanguage = preferencesManager.preferredSubtitleLanguage.first(),
                preferredQuality = preferencesManager.preferredQuality.first(),
                subtitleFontSize = preferencesManager.subtitleFontSize.first(),
                subtitleBackgroundOpacity = preferencesManager.subtitleBackgroundOpacity.first(),
                repeatMode = preferencesManager.repeatMode.first(),
                isSubscriptionNotificationsEnabled = preferencesManager.isSubscriptionNotificationsEnabled.first(),
                subscriptionCheckIntervalMinutes = preferencesManager.subscriptionCheckIntervalMinutes.first(),
                isSponsorBlockSkipEnabled = preferencesManager.isSponsorBlockSkipEnabled.first(),
                isSponsorBlockFlagOnlyEnabled = preferencesManager.isSponsorBlockFlagOnlyEnabled.first(),
                isSponsorBlockFlagPillVisible = preferencesManager.isSponsorBlockFlagPillVisible.first()
            )

            val backup = PlayTubeBackup(
                version = 4,
                timestamp = System.currentTimeMillis(),
                history = history,
                favorites = favorites,
                playlistFavorites = playlistFavorites,
                subscriptions = subscriptions,
                searchHistory = searchHistory,
                userInterests = userInterests,
                blacklist = blacklist,
                localPlaylists = localPlaylists,
                localPlaylistVideos = localPlaylistVideos,
                musicHistory = musicHistory,
                musicLikes = musicLikes,
                musicPlaylists = musicPlaylists,
                musicPlaylistTracks = musicPlaylistTracks,
                preferences = prefs
            )

            val backupJson = json.encodeToString(backup)
            
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                ZipOutputStream(outputStream).use { zos ->
                    val entry = ZipEntry("backup.json")
                    zos.putNextEntry(entry)
                    val writer = OutputStreamWriter(zos)
                    writer.write(backupJson)
                    writer.flush()
                    zos.closeEntry()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            PTLog.e("DataManager", "Failed to create backup", e)
            Result.failure(e)
        }
    }

    override suspend fun restoreBackup(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            var backup: PlayTubeBackup? = null

            // 1. Try reading as ZIP file first
            try {
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    ZipInputStream(inputStream).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name
                            if (!entry.isDirectory && (name.endsWith("backup.json", ignoreCase = true) || name.endsWith(".json", ignoreCase = true)) && !name.contains("__MACOSX")) {
                                val text = InputStreamReader(zis, Charsets.UTF_8).readText()
                                backup = json.decodeFromString<PlayTubeBackup>(text)
                                break
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
            } catch (e: Exception) {
                PTLog.w("DataManager", "Failed to open backup as ZIP, falling back to plain JSON: ${e.message}")
            }

            // 2. Fallback: Try reading as plain JSON file directly if ZIP didn't produce backup
            if (backup == null) {
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    val text = InputStreamReader(inputStream, Charsets.UTF_8).readText()
                    backup = json.decodeFromString<PlayTubeBackup>(text)
                }
            }

            val parsedBackup = backup ?: return@withContext Result.failure(Exception("Could not parse backup file or missing backup data"))

            // Perform Room database restore inside a transaction
            database.runInTransaction {
                database.historyDao().clearHistorySync()
                database.favoriteDao().clearFavorites()
                database.playlistFavoriteDao().clearPlaylistFavorites()
                database.subscriptionDao().clearSubscriptions()
                database.searchHistoryDao().clearAllSearchHistorySync()
                database.userInterestDao().clearInterestsSync()
                database.relatedGraphDao().clearAllSync()
                database.channelAffinityDao().clearAllSync()
                database.localPlaylistDao().clearLocalPlaylistVideosSync()
                database.localPlaylistDao().clearLocalPlaylistsSync()
                database.blacklistDao().getAllBlacklistedStaticSync().forEach { 
                    database.blacklistDao().deleteSync(it) 
                }

                database.historyDao().insertAllIgnoreSync(parsedBackup.history ?: emptyList())
                database.favoriteDao().insertAllIgnoreSync(parsedBackup.favorites ?: emptyList())
                database.playlistFavoriteDao().insertAllIgnoreSync(parsedBackup.playlistFavorites ?: emptyList())
                val restoredSubscriptions = (parsedBackup.subscriptions ?: emptyList()).map { sub ->
                    if (parsedBackup.version < 3) sub.copy(notificationsEnabled = true) else sub
                }
                database.subscriptionDao().insertAllIgnoreSync(restoredSubscriptions)
                database.searchHistoryDao().insertAllIgnoreSync(parsedBackup.searchHistory ?: emptyList())
                val restoredInterests = com.arslandaim.playtube.domain.recommendation.TopicClassifier
                    .normalizeLegacyInterests(parsedBackup.userInterests ?: emptyList())
                database.userInterestDao().insertAllIgnoreSync(restoredInterests)
                
                parsedBackup.blacklist?.let { list ->
                    list.forEach { database.blacklistDao().insertSync(it) }
                }

                parsedBackup.localPlaylists?.let { playlists ->
                    if (playlists.isNotEmpty()) {
                        database.localPlaylistDao().insertLocalPlaylistsSync(playlists)
                    }
                }

                parsedBackup.localPlaylistVideos?.let { videos ->
                    if (videos.isNotEmpty()) {
                        database.localPlaylistDao().insertLocalPlaylistVideosSync(videos)
                    }
                }

                if (parsedBackup.musicHistory != null || parsedBackup.musicLikes != null || parsedBackup.musicPlaylists != null) {
                    database.musicDao().clearHistorySync()
                    database.musicDao().clearLikesSync()
                    database.musicDao().clearPlaylistTracksSync()
                    database.musicDao().clearPlaylistsSync()
                    database.musicDao().insertHistoryIgnoreSync(parsedBackup.musicHistory ?: emptyList())
                    database.musicDao().insertLikesIgnoreSync(parsedBackup.musicLikes ?: emptyList())
                    database.musicDao().insertPlaylistsIgnoreSync(parsedBackup.musicPlaylists ?: emptyList())
                    database.musicDao().insertPlaylistTracksIgnoreSync(parsedBackup.musicPlaylistTracks ?: emptyList())
                }
            }

            // Restore preferences if present in backup
            parsedBackup.preferences?.let { prefs ->
                coroutineScope {
                    launch { preferencesManager.setHistoryEnabled(prefs.isHistoryEnabled) }
                    launch { preferencesManager.setSearchHistoryPaused(prefs.isSearchHistoryPaused) }
                    launch { preferencesManager.setPipEnabled(prefs.isPipEnabled) }
                    launch { preferencesManager.setBackgroundPlayEnabled(prefs.isBackgroundPlayEnabled) }
                    launch { preferencesManager.setSubtitlesEnabled(prefs.isSubtitlesEnabled) }
                    launch { preferencesManager.setOnboardingCompleted(prefs.isOnboardingCompleted) }
                    launch { preferencesManager.setSearchGridView(prefs.isSearchGridView) }
                    launch { preferencesManager.setAutoUpdateEnabled(prefs.isAutoUpdateEnabled) }
                    launch { preferencesManager.setRecommendationsPaused(prefs.isRecommendationsPaused) }
                    prefs.isPlayerGesturesEnabled?.let { gestures ->
                        launch { preferencesManager.setPlayerGesturesEnabled(gestures) }
                    }
                    if (prefs.isSponsorBlockFlagOnlyEnabled == true) {
                        launch { preferencesManager.setSponsorBlockFlagOnlyEnabled(true) }
                    } else if (prefs.isSponsorBlockSkipEnabled != null) {
                        launch { preferencesManager.setSponsorBlockSkipEnabled(prefs.isSponsorBlockSkipEnabled) }
                        if (prefs.isSponsorBlockFlagOnlyEnabled == false) {
                            launch { preferencesManager.setSponsorBlockFlagOnlyEnabled(false) }
                        }
                    }
                    prefs.isSponsorBlockFlagPillVisible?.let { showPill ->
                        launch { preferencesManager.setSponsorBlockFlagPillVisible(showPill) }
                    }
                    prefs.isDynamicColorEnabled?.let { dynamicColor ->
                        launch { preferencesManager.setDynamicColorEnabled(dynamicColor) }
                    }
                    prefs.isBlockAiContentEnabled?.let { blockAi ->
                        launch { preferencesManager.setBlockAiContentEnabled(blockAi) }
                    }
                    prefs.isHideViewCountsEnabled?.let { hideViews ->
                        launch { preferencesManager.setHideViewCountsEnabled(hideViews) }
                    }
                    prefs.isHideLikeCountsEnabled?.let { hideLikes ->
                        launch { preferencesManager.setHideLikeCountsEnabled(hideLikes) }
                    }
                    prefs.isHideSubscriberCountsEnabled?.let { hideSubs ->
                        launch { preferencesManager.setHideSubscriberCountsEnabled(hideSubs) }
                    }
                    prefs.isHideCommentsEnabled?.let { hideComments ->
                        launch { preferencesManager.setHideCommentsEnabled(hideComments) }
                    }
                    prefs.isHideHomeShortsEnabled?.let { hideHomeShorts ->
                        launch { preferencesManager.setHideHomeShortsEnabled(hideHomeShorts) }
                    }
                    prefs.appThemeColor?.let { themeColor ->
                        launch { preferencesManager.setAppThemeColor(themeColor) }
                    }
                    prefs.appThemeMode?.let { themeMode ->
                        launch { preferencesManager.setAppThemeMode(themeMode) }
                    }
                    prefs.isAutoplayEnabled?.let { autoplay ->
                        launch { preferencesManager.setAutoplayEnabled(autoplay) }
                    }
                    if (prefs.preferredSubtitleLanguage != null) {
                        launch { preferencesManager.setPreferredSubtitleLanguage(prefs.preferredSubtitleLanguage) }
                    }
                    prefs.preferredQuality?.let { quality ->
                        launch { preferencesManager.setPreferredQuality(quality) }
                    }
                    prefs.subtitleFontSize?.let { fontSize ->
                        launch { preferencesManager.setSubtitleFontSize(fontSize) }
                    }
                    prefs.subtitleBackgroundOpacity?.let { opacity ->
                        launch { preferencesManager.setSubtitleBackgroundOpacity(opacity) }
                    }
                    prefs.repeatMode?.let { mode ->
                        launch { preferencesManager.setRepeatMode(mode) }
                    }
                    prefs.isSubscriptionNotificationsEnabled?.let { enabled ->
                        launch { preferencesManager.setSubscriptionNotificationsEnabled(enabled) }
                    }
                    prefs.subscriptionCheckIntervalMinutes?.let { minutes ->
                        launch { preferencesManager.setSubscriptionCheckIntervalMinutes(minutes) }
                    }
                }
            }

            getRecommendationsUseCase.invalidateCache()
            Result.success(Unit)
        } catch (e: Exception) {
            PTLog.e("DataManager", "Failed to restore backup", e)
            Result.failure(e)
        }
    }
}

@Serializable
data class TakeoutHistoryItem(
    @SerialName("title") val title: String? = null,
    @SerialName("titleUrl") val titleUrl: String? = null,
    @SerialName("subtitles") val subtitles: List<TakeoutSubtitle>? = null,
    @SerialName("time") val time: String? = null
)

@Serializable
data class TakeoutSubtitle(
    @SerialName("name") val name: String? = null
)

@Serializable
data class PlayTubeBackup(
    @SerialName("version") val version: Int = 2,
    @SerialName("timestamp") val timestamp: Long = System.currentTimeMillis(),
    @SerialName("history") val history: List<HistoryEntity>? = emptyList(),
    @SerialName("favorites") val favorites: List<FavoriteEntity>? = emptyList(),
    @SerialName("playlistFavorites") val playlistFavorites: List<PlaylistFavoriteEntity>? = emptyList(),
    @SerialName("subscriptions") val subscriptions: List<SubscriptionEntity>? = emptyList(),
    @SerialName("searchHistory") val searchHistory: List<SearchHistoryEntity>? = emptyList(),
    @SerialName("userInterests") val userInterests: List<UserInterestEntity>? = emptyList(),
    @SerialName("blacklist") val blacklist: List<BlacklistEntity>? = emptyList(),
    @SerialName("localPlaylists") val localPlaylists: List<LocalPlaylistEntity>? = emptyList(),
    @SerialName("localPlaylistVideos") val localPlaylistVideos: List<LocalPlaylistVideoEntity>? = emptyList(),
    @SerialName("musicHistory") val musicHistory: List<com.arslandaim.playtube.data.local.music.MusicHistoryEntity>? = null,
    @SerialName("musicLikes") val musicLikes: List<com.arslandaim.playtube.data.local.music.MusicLikeEntity>? = null,
    @SerialName("musicPlaylists") val musicPlaylists: List<com.arslandaim.playtube.data.local.music.MusicPlaylistEntity>? = null,
    @SerialName("musicPlaylistTracks") val musicPlaylistTracks: List<com.arslandaim.playtube.data.local.music.MusicPlaylistTrackEntity>? = null,
    @SerialName("preferences") val preferences: PlayTubePreferences? = null
)

@Serializable
data class PlayTubePreferences(
    @SerialName("isHistoryEnabled") val isHistoryEnabled: Boolean = true,
    @SerialName("isSearchHistoryPaused") val isSearchHistoryPaused: Boolean = false,
    @SerialName("isPipEnabled") val isPipEnabled: Boolean = false,
    @SerialName("isBackgroundPlayEnabled") val isBackgroundPlayEnabled: Boolean = false,
    @SerialName("isSubtitlesEnabled") val isSubtitlesEnabled: Boolean = false,
    @SerialName("isOnboardingCompleted") val isOnboardingCompleted: Boolean = false,
    @SerialName("isSearchGridView") val isSearchGridView: Boolean = false,
    @SerialName("isAutoUpdateEnabled") val isAutoUpdateEnabled: Boolean = false,
    @SerialName("isRecommendationsPaused") val isRecommendationsPaused: Boolean = false,
    @SerialName("isPlayerGesturesEnabled") val isPlayerGesturesEnabled: Boolean? = true,
    @SerialName("isDynamicColorEnabled") val isDynamicColorEnabled: Boolean? = null,
    @SerialName("isBlockAiContentEnabled") val isBlockAiContentEnabled: Boolean? = null,
    @SerialName("isHideViewCountsEnabled") val isHideViewCountsEnabled: Boolean? = null,
    @SerialName("isHideLikeCountsEnabled") val isHideLikeCountsEnabled: Boolean? = null,
    @SerialName("isHideSubscriberCountsEnabled") val isHideSubscriberCountsEnabled: Boolean? = null,
    @SerialName("isHideCommentsEnabled") val isHideCommentsEnabled: Boolean? = null,
    @SerialName("isHideHomeShortsEnabled") val isHideHomeShortsEnabled: Boolean? = null,
    @SerialName("appThemeColor") val appThemeColor: String? = null,
    @SerialName("appThemeMode") val appThemeMode: String? = null,
    @SerialName("isAutoplayEnabled") val isAutoplayEnabled: Boolean? = null,
    @SerialName("preferredSubtitleLanguage") val preferredSubtitleLanguage: String? = null,
    @SerialName("preferredQuality") val preferredQuality: String? = null,
    @SerialName("subtitleFontSize") val subtitleFontSize: Float? = null,
    @SerialName("subtitleBackgroundOpacity") val subtitleBackgroundOpacity: Float? = null,
    @SerialName("repeatMode") val repeatMode: String? = null,
    @SerialName("isSubscriptionNotificationsEnabled") val isSubscriptionNotificationsEnabled: Boolean? = null,
    @SerialName("subscriptionCheckIntervalMinutes") val subscriptionCheckIntervalMinutes: Int? = null,
    @SerialName("isSponsorBlockSkipEnabled") val isSponsorBlockSkipEnabled: Boolean? = null,
    @SerialName("isSponsorBlockFlagOnlyEnabled") val isSponsorBlockFlagOnlyEnabled: Boolean? = null,
    @SerialName("isSponsorBlockFlagPillVisible") val isSponsorBlockFlagPillVisible: Boolean? = null
)
