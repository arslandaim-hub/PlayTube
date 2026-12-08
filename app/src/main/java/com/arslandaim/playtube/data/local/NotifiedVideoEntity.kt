/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "notified_videos",
    indices = [Index(value = ["notifiedAt"])]
)
data class NotifiedVideoEntity(
    @PrimaryKey val videoId: String,
    val channelId: String,
    val notifiedAt: Long = System.currentTimeMillis()
)
