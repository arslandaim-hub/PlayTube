/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.arslandaim.playtube.MainActivity
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.UpdateInfo
import com.arslandaim.playtube.receivers.NotificationActionReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlayTubeNotificationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageLoader: ImageLoader
) {
    companion object {
        private const val UPDATE_NOTIFICATION_ID = 9001
        private const val SUBSCRIPTION_SUMMARY_NOTIFICATION_ID = 9100
        private const val SUBSCRIPTION_VIDEO_ID_BASE = 10_000
        private const val GROUP_KEY_SUBSCRIPTIONS = "com.arslandaim.playtube.SUBSCRIPTION_VIDEOS"
        private const val IMAGE_LOAD_TIMEOUT_MS = 6_000L
    }

    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val downloadChannel = NotificationChannel(
            Constants.DOWNLOAD_CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows download progress"
        }

        val updateChannel = NotificationChannel(
            Constants.UPDATE_CHANNEL_ID,
            context.getString(R.string.notification_channel_updates),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_updates_desc)
        }

        val subscriptionsChannel = NotificationChannel(
            Constants.SUBSCRIPTION_NOTIFICATION_CHANNEL_ID,
            context.getString(R.string.notification_channel_subscriptions),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_subscriptions_desc)
        }

        notificationManager.createNotificationChannels(
            listOf(downloadChannel, updateChannel, subscriptionsChannel)
        )
    }

    fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showUpdateAvailableNotification(updateInfo: UpdateInfo) {
        if (!canPostNotifications()) return
        if (!updateInfo.hasUpdate || updateInfo.latestVersion.isBlank()) return

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(Constants.EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = context.getString(R.string.update_notification_title, updateInfo.latestVersion)
        val fallbackBody = context.getString(R.string.update_notification_text)
        val expandedBody = updateInfo.releaseNotes.trim().ifBlank { fallbackBody }

        val builder = NotificationCompat.Builder(context, Constants.UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_playtube)
            .setContentTitle(title)
            .setContentText(fallbackBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        if (updateInfo.updateUrl.isNotBlank()) {
            val downloadIntent = Intent(Intent.ACTION_VIEW, updateInfo.updateUrl.toUri()).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val downloadPendingIntent = PendingIntent.getActivity(
                context,
                UPDATE_NOTIFICATION_ID + 1,
                downloadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                0,
                context.getString(R.string.update_dialog_download),
                downloadPendingIntent
            )
        }

        try {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, builder.build())
        } catch (e: SecurityException) {
            PTLog.w("PlayTubeNotification", "Missing POST_NOTIFICATIONS permission: ${e.message}")
        }
    }

    suspend fun showNewVideoNotification(
        subscription: SubscriptionEntity,
        video: VideoItem
    ) {
        if (!canPostNotifications()) return

        val notificationId = SUBSCRIPTION_VIDEO_ID_BASE + (video.id.hashCode() and 0x7FFFFFFF) % 50_000

        val openVideoIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(Constants.EXTRA_NOTIFICATION_VIDEO_ID, video.id)
            putExtra(Constants.EXTRA_NOTIFICATION_VIDEO_TITLE, video.title)
            putExtra(Constants.EXTRA_NOTIFICATION_VIDEO_THUMBNAIL, video.thumbnailUrl)
            putExtra(Constants.EXTRA_NOTIFICATION_VIDEO_UPLOADER, subscription.name.ifBlank { video.uploaderName })
            putExtra(Constants.EXTRA_NOTIFICATION_VIDEO_UPLOADER_URL, video.uploaderUrl ?: (Constants.YouTube.CHANNEL_URL_PREFIX + subscription.channelId))
            putExtra(Constants.EXTRA_NOTIFICATION_IS_SHORT, video.isShort)
        }

        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openVideoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MUTE_CHANNEL
            putExtra(NotificationActionReceiver.EXTRA_CHANNEL_ID, subscription.channelId)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val mutePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 1,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelName = subscription.name.ifBlank { video.uploaderName }
        val avatarBitmap = subscription.thumbnailUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { loadBitmap(it, 192, 192) }
            ?.let { cropCircle(it) }
        val thumbnailBitmap = video.thumbnailUrl
            .takeIf { it.isNotBlank() }
            ?.let { loadBitmap(it, 640, 360) }

        val contentText = if (video.isShort) {
            context.getString(R.string.notification_uploaded_short, channelName)
        } else {
            context.getString(R.string.notification_uploaded_video, channelName)
        }

        val builder = NotificationCompat.Builder(context, Constants.SUBSCRIPTION_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_playtube)
            .setContentTitle(video.title)
            .setContentText(contentText)
            .setSubText(channelName)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setWhen(video.rawUploadDate?.takeIf { it > 0L } ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setGroup(GROUP_KEY_SUBSCRIPTIONS)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                context.getString(R.string.notification_mute_channel),
                mutePendingIntent
            )

        val largeIcon = avatarBitmap ?: thumbnailBitmap
        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        if (thumbnailBitmap != null) {
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(thumbnailBitmap)
                    .bigLargeIcon(avatarBitmap)
                    .setSummaryText(channelName)
            )
        } else {
            builder.setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(video.title)
                    .setSummaryText(channelName)
            )
        }

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (e: SecurityException) {
            PTLog.w("PlayTubeNotification", "Missing POST_NOTIFICATIONS permission: ${e.message}")
        }
    }

    fun showNewVideosSummaryNotification(newVideos: List<Pair<SubscriptionEntity, VideoItem>>) {
        if (!canPostNotifications() || newVideos.size < 2) return

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val summaryPendingIntent = PendingIntent.getActivity(
            context,
            SUBSCRIPTION_SUMMARY_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = context.getString(R.string.notification_new_videos_summary_title, newVideos.size)
        val inboxStyle = NotificationCompat.InboxStyle().setBigContentTitle(title)
        newVideos.take(5).forEach { (sub, video) ->
            inboxStyle.addLine("${sub.name}: ${video.title}")
        }

        val summaryNotification = NotificationCompat.Builder(context, Constants.SUBSCRIPTION_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_playtube)
            .setContentTitle(title)
            .setContentText(newVideos.first().second.title)
            .setStyle(inboxStyle)
            .setGroup(GROUP_KEY_SUBSCRIPTIONS)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(summaryPendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(SUBSCRIPTION_SUMMARY_NOTIFICATION_ID, summaryNotification)
        } catch (e: SecurityException) {
            PTLog.w("PlayTubeNotification", "Missing POST_NOTIFICATIONS permission: ${e.message}")
        }
    }

    private suspend fun loadBitmap(url: String, width: Int, height: Int): Bitmap? {
        return withTimeoutOrNull(IMAGE_LOAD_TIMEOUT_MS) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(width, height)
                    .allowHardware(false)
                    .build()
                val result = imageLoader.execute(request)
                if (result is SuccessResult) {
                    result.image.toBitmap()
                } else {
                    null
                }
            } catch (e: Exception) {
                PTLog.w("PlayTubeNotification", "Failed to load notification bitmap: ${e.message}")
                null
            }
        }
    }

    private fun cropCircle(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height).coerceAtLeast(1)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = size / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val left = (source.width - size) / 2
        val top = (source.height - size) / 2
        val srcRect = Rect(left, top, left + size, top + size)
        val dstRect = Rect(0, 0, size, size)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return output
    }
}
