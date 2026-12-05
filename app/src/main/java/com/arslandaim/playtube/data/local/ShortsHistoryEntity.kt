/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Isolated watch history for Shorts.
 * Stored separately from [HistoryEntity] so Shorts viewing never influences
 * normal Home video recommendations, Continue Watching, or video watch stats.
 */
@Entity(
    tableName = "shorts_history",
    indices = [Index(value = ["timestamp"])]
)
data class ShortsHistoryEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val thumbnailUrl: String,
    val uploaderName: String,
    val uploaderUrl: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val durationMs: Long = 0L,
    val watchTimeMs: Long = 0L,
    val completed: Boolean = false
)
