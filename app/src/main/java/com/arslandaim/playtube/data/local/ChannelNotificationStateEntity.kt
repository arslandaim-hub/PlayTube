/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channel_notification_state")
data class ChannelNotificationStateEntity(
    @PrimaryKey val channelId: String,
    val lastSeenPublishedAt: Long,
    val lastSeenVideoId: String? = null,
    val lastCheckedAt: Long = System.currentTimeMillis()
)
