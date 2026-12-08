/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface NotificationStateDao {
    @Query("SELECT * FROM channel_notification_state WHERE channelId = :channelId")
    suspend fun getChannelState(channelId: String): ChannelNotificationStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannelState(state: ChannelNotificationStateEntity)

    @Query("DELETE FROM channel_notification_state WHERE channelId = :channelId OR channelId LIKE '%' || :channelId || '%'")
    suspend fun deleteChannelState(channelId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM notified_videos WHERE videoId = :videoId)")
    suspend fun isVideoNotified(videoId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNotifiedVideos(videos: List<NotifiedVideoEntity>)

    @Query("DELETE FROM notified_videos WHERE notifiedAt < :olderThanMs")
    suspend fun pruneOldNotifiedVideos(olderThanMs: Long)
}
