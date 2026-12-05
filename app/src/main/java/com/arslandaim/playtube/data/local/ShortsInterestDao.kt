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
interface ShortsInterestDao {
    @Query("SELECT * FROM shorts_interests ORDER BY weight DESC LIMIT :limit")
    suspend fun getTopInterests(limit: Int): List<ShortsInterestEntity>

    @Query("SELECT * FROM shorts_interests ORDER BY weight DESC")
    fun getAllInterestsFlow(): Flow<List<ShortsInterestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(interest: ShortsInterestEntity)

    @Query("SELECT * FROM shorts_interests WHERE keyword = :keyword")
    suspend fun getInterest(keyword: String): ShortsInterestEntity?

    @Query("UPDATE shorts_interests SET weight = weight * :decayFactor")
    suspend fun applyDecay(decayFactor: Float)

    @Query("DELETE FROM shorts_interests WHERE weight < :threshold")
    suspend fun purgeLowInterests(threshold: Float = 0.1f)

    @Query("DELETE FROM shorts_interests")
    suspend fun clearInterests()
}
