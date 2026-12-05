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
import kotlinx.coroutines.flow.Flow

@Dao
interface ShortsHistoryDao {
    @Query("SELECT * FROM shorts_history ORDER BY timestamp DESC")
    fun getAllShortsHistory(): Flow<List<ShortsHistoryEntity>>

    @Query("SELECT * FROM shorts_history ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentShortsHistory(limit: Int): List<ShortsHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShortsHistory(entry: ShortsHistoryEntity)

    @Query("DELETE FROM shorts_history WHERE videoId = :videoId")
    suspend fun deleteShortsHistory(videoId: String)

    @Query("DELETE FROM shorts_history")
    suspend fun clearShortsHistory()
}
