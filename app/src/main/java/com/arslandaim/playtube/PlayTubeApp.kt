/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.StrictMode
import androidx.work.Configuration
import com.arslandaim.playtube.BuildConfig
import com.arslandaim.playtube.data.network.YouTubeDownloader
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.PlayTubeDatabase
import androidx.hilt.work.HiltWorkerFactory
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.arslandaim.playtube.domain.repository.DownloadRepository
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import java.io.File

@HiltAndroidApp
class PlayTubeApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var okHttpClient: OkHttpClient
    @Inject lateinit var imageLoader: ImageLoader
    @Inject lateinit var downloadRepository: DownloadRepository
    @Inject lateinit var connectivityObserver: ConnectivityObserver
    @Inject lateinit var preferencesManager: PreferencesManager
    @Inject lateinit var database: PlayTubeDatabase
    @Inject lateinit var startupWarmups: com.arslandaim.playtube.data.network.StartupWarmups
    @Inject lateinit var notificationManager: com.arslandaim.playtube.utils.PlayTubeNotificationManager
    @Inject lateinit var notificationWorkScheduler: com.arslandaim.playtube.workers.NotificationWorkScheduler
    @Inject lateinit var inlineFeedPlayerManager: com.arslandaim.playtube.ui.screens.home.InlineFeedPlayerManager

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: Context): ImageLoader = imageLoader

    override fun onCreate() {
        super.onCreate()
        
        try {
            if (BuildConfig.DEBUG) {
                StrictMode.setThreadPolicy(
                    StrictMode.ThreadPolicy.Builder()
                        .detectDiskReads()
                        .detectDiskWrites()
                        .detectNetwork()
                        .penaltyLog()
                        .build()
                )
                StrictMode.setVmPolicy(
                    StrictMode.VmPolicy.Builder()
                        .detectLeakedSqlLiteObjects()
                        .detectLeakedClosableObjects()
                        .penaltyLog()
                        .build()
                )
            }

            notificationManager.createNotificationChannels()
            observeConnectivity()
            checkVersionAndCleanup()
            syncBackgroundNotifications()
            startupWarmups.initiate(applicationScope)
        } catch (e: Exception) {
            PTLog.e("PlayTubeApp", "Critical error during Application initialization", e)
        }
    }

    private fun checkVersionAndCleanup() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                val lastVersion = preferencesManager.lastAppVersion.first()
                val currentVersion = BuildConfig.VERSION_CODE
                
                if (lastVersion != currentVersion) {
                    PTLog.i("PlayTubeApp", "Detected update from $lastVersion to $currentVersion. Performing cache cleanup.")
                    performUpdateCleanup()
                    preferencesManager.setLastAppVersion(currentVersion)
                }
            } catch (e: Exception) {
                PTLog.e("PlayTubeApp", "Version check or cleanup failed", e)
            }
        }
    }

    private suspend fun performUpdateCleanup() {
        try {
            // 1. Clear Feed Cache (Crucial for avoiding VideoItem serialization crashes)
            database.feedCacheDao().clearAll()

            // 2. Evict active library caches via their safe public APIs instead of deleting open journal files
            runCatching { okHttpClient.cache?.evictAll() }
            runCatching { imageLoader.diskCache?.clear() }

            // 3. Remove any leftover temporary cache files while preserving download staging and live cache dirs
            val activeCacheDirs = setOf("http_cache", "image_cache", "video_cache", "music_audio_cache")
            val cacheDir = applicationContext.cacheDir
            cacheDir.listFiles()?.forEach { file ->
                if (file.name !in activeCacheDirs &&
                    !file.name.endsWith(".tmp") &&
                    !file.name.endsWith(".part") &&
                    !file.name.startsWith(".staging")
                ) {
                    deleteRecursively(file)
                }
            }
            
            PTLog.i("PlayTubeApp", "Update cleanup completed successfully")
        } catch (e: Exception) {
            PTLog.e("PlayTubeApp", "Error during update cleanup", e)
        }
    }

    private fun deleteRecursively(file: File) {
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        file.delete()
    }

    private fun observeConnectivity() {
        connectivityObserver.observe()
            .onEach { status ->
                try {
                    when (status) {
                        ConnectivityObserver.Status.Available -> {
                            downloadRepository.resumeAllPausedDownloads()
                        }
                        ConnectivityObserver.Status.Lost, ConnectivityObserver.Status.Unavailable -> {
                            downloadRepository.pauseAllActiveDownloads()
                        }
                        else -> {}
                    }
                } catch (e: Exception) {
                    PTLog.w("PlayTubeApp", "Connectivity state handler failed: ${e.message}")
                }
            }
            .launchIn(applicationScope)
    }

    private fun syncBackgroundNotifications() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                val autoUpdateEnabled = preferencesManager.isAutoUpdateEnabled.first()
                val subNotifEnabled = preferencesManager.isSubscriptionNotificationsEnabled.first()
                val checkInterval = preferencesManager.subscriptionCheckIntervalMinutes.first()
                notificationWorkScheduler.scheduleUpdateCheck(autoUpdateEnabled)
                notificationWorkScheduler.scheduleSubscriptionCheck(
                    enabled = subNotifEnabled,
                    intervalMinutes = checkInterval,
                    updateExisting = false
                )
            } catch (e: Exception) {
                PTLog.e("PlayTubeApp", "Failed to schedule background notification workers", e)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            applicationScope.launch(Dispatchers.Main.immediate) {
                inlineFeedPlayerManager.releasePlayer()
            }
        }
    }
}
