/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.repository.UpdateInfo
import com.arslandaim.playtube.domain.repository.UpdateRepository
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.PlayTubeNotificationManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@HiltWorker
class UpdateCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val updateRepository: UpdateRepository,
    private val preferencesManager: PreferencesManager,
    private val notificationManager: PlayTubeNotificationManager
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        internal fun shouldNotifyForUpdate(
            isAutoUpdateEnabled: Boolean,
            updateInfo: UpdateInfo,
            lastNotifiedVersion: String?
        ): Boolean {
            return isAutoUpdateEnabled &&
                updateInfo.hasUpdate &&
                updateInfo.latestVersion.isNotBlank() &&
                updateInfo.latestVersion != lastNotifiedVersion
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val isAutoUpdateEnabled = preferencesManager.isAutoUpdateEnabled.first()
            if (!isAutoUpdateEnabled) {
                return@withContext Result.success()
            }

            val updateInfo = updateRepository.checkForUpdates()
            val lastNotified = preferencesManager.lastNotifiedUpdateVersion.first()

            if (shouldNotifyForUpdate(isAutoUpdateEnabled, updateInfo, lastNotified)) {
                notificationManager.showUpdateAvailableNotification(updateInfo)
                preferencesManager.setLastNotifiedUpdateVersion(updateInfo.latestVersion)
                PTLog.i("UpdateCheckWorker", "Posted update reminder for v${updateInfo.latestVersion}")
            }

            Result.success()
        } catch (e: Exception) {
            PTLog.e("UpdateCheckWorker", "Background update check failed", e)
            Result.retry()
        }
    }
}
