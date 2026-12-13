/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

import com.arslandaim.playtube.domain.model.VideoItem
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "favorites",
    indices = [Index(value = ["timestamp"])]
)
data class FavoriteEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val thumbnailUrl: String,
    val uploaderName: String,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val duration: Long = 0L,
    @ColumnInfo(defaultValue = "0") val viewCount: Long = 0L,
    val uploadDate: String? = null
) {
    fun toVideoItem() = VideoItem(
        id = videoId,
        title = title,
        thumbnailUrl = thumbnailUrl,
        uploaderName = uploaderName,
        uploaderUrl = null,
        viewCount = viewCount,
        uploadDate = uploadDate,
        rawUploadDate = null,
        duration = duration,
        isShort = false
    )
}
