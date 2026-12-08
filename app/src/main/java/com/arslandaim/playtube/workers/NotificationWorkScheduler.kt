/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationWorkScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val UPDATE_CHECK_WORK_NAME = "playtube_periodic_update_check"
        const val SUBSCRIPTION_CHECK_WORK_NAME = "playtube_periodic_subscription_check"
        private const val UPDATE_CHECK_INTERVAL_HOURS = 12L
    }

    private fun networkConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun scheduleUpdateCheck(enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(UPDATE_CHECK_WORK_NAME)
            PTLog.d("WorkScheduler", "Cancelled periodic update check")
            return
        }

        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            UPDATE_CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UPDATE_CHECK_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
        PTLog.d("WorkScheduler", "Scheduled periodic update check every ${UPDATE_CHECK_INTERVAL_HOURS}h")
    }

    fun scheduleSubscriptionCheck(
        enabled: Boolean,
        intervalMinutes: Int,
        updateExisting: Boolean = false
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(SUBSCRIPTION_CHECK_WORK_NAME)
            PTLog.d("WorkScheduler", "Cancelled periodic subscription check")
            return
        }

        val safeMinutes = intervalMinutes.coerceAtLeast(15).toLong()
        val request = PeriodicWorkRequestBuilder<SubscriptionNotificationWorker>(
            safeMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(networkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        val policy = if (updateExisting) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }

        workManager.enqueueUniquePeriodicWork(
            SUBSCRIPTION_CHECK_WORK_NAME,
            policy,
            request
        )
        PTLog.d("WorkScheduler", "Scheduled periodic subscription check every ${safeMinutes}m (updateExisting=$updateExisting)")
    }
}
