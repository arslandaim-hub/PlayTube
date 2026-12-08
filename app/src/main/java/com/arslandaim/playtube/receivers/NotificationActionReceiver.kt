/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.receivers

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_MUTE_CHANNEL = "com.arslandaim.playtube.ACTION_MUTE_CHANNEL"
        const val EXTRA_CHANNEL_ID = "extra_channel_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    @Inject lateinit var libraryRepository: LibraryRepository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MUTE_CHANNEL) return

        val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID) ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        if (notificationId != -1) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(notificationId)
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                libraryRepository.setChannelNotificationsEnabled(channelId, false)
                PTLog.i("NotificationAction", "Muted notifications for channel $channelId")
            } catch (e: Exception) {
                PTLog.e("NotificationAction", "Failed to mute channel $channelId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
