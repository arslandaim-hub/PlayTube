/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Isolated topic & creator interest profile for the Shorts learning algorithm.
 * Kept separate from [UserInterestEntity] so Shorts preferences never pollute
 * normal long-form video recommendations.
 */
@Entity(tableName = "shorts_interests")
data class ShortsInterestEntity(
    @PrimaryKey val keyword: String,
    val weight: Float,
    val lastUpdated: Long = System.currentTimeMillis()
)
