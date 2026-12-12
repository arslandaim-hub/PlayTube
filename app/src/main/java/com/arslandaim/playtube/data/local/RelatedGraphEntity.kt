/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.arslandaim.playtube.domain.model.VideoItem

/**
 * Local co-watch graph edge captured from YouTube's collaborative-filtering `relatedItems`
 * whenever the user meaningfully watches or favorites a video.
 */
@Entity(
    tableName = "related_graph_edges",
    indices = [
        Index(value = ["candidateVideoId"]),
        Index(value = ["timestamp"])
    ]
)
data class RelatedGraphEntity(
    @PrimaryKey val edgeKey: String,
    val sourceVideoId: String,
    val candidateVideoId: String,
    val title: String,
    val thumbnailUrl: String,
    val uploaderName: String,
    val uploaderUrl: String? = null,
    val uploaderThumbnailUrl: String? = null,
    val viewCount: Long = 0L,
    val uploadDate: String? = null,
    val duration: Long = 0L,
    val inferredTopic: String? = null,
    val edgeWeight: Float = 1.0f,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toVideoItem(): VideoItem = VideoItem(
        id = candidateVideoId,
        title = title,
        thumbnailUrl = thumbnailUrl,
        uploaderName = uploaderName,
        uploaderUrl = uploaderUrl,
        uploaderThumbnailUrl = uploaderThumbnailUrl,
        viewCount = viewCount,
        uploadDate = uploadDate,
        duration = duration,
        isShort = false
    )
}
