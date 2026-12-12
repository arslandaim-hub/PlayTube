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
 * Tracks behavioral affinity for creators based on watch completion ratio, favorites,
 * subscriptions, and "Not Interested" dismissals.
 */
@Entity(
    tableName = "channel_affinity",
    indices = [Index(value = ["affinityScore"])]
)
data class ChannelAffinityEntity(
    @PrimaryKey val channelKey: String,
    val channelId: String? = null,
    val channelName: String,
    val thumbnailUrl: String? = null,
    val affinityScore: Float = 0f,
    val watchCount: Int = 0,
    val avgCompletionRatio: Float = 0f,
    val dominantTopic: String? = null,
    val dismissCount: Int = 0,
    val lastWatchedAt: Long = System.currentTimeMillis()
)
