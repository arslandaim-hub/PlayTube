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
interface ChannelAffinityDao {
    @Query("SELECT * FROM channel_affinity WHERE affinityScore > 0 ORDER BY affinityScore DESC LIMIT :limit")
    suspend fun getTopChannels(limit: Int = 25): List<ChannelAffinityEntity>

    @Query("SELECT * FROM channel_affinity WHERE affinityScore > 0 ORDER BY affinityScore DESC")
    fun getAllPositiveChannelsFlow(): Flow<List<ChannelAffinityEntity>>

    @Query("SELECT * FROM channel_affinity")
    suspend fun getAllStatic(): List<ChannelAffinityEntity>

    @Query("SELECT * FROM channel_affinity WHERE channelKey = :channelKey")
    suspend fun getByKey(channelKey: String): ChannelAffinityEntity?

    @Query("SELECT * FROM channel_affinity WHERE LOWER(channelName) = LOWER(:channelName) LIMIT 1")
    suspend fun getByName(channelName: String): ChannelAffinityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChannelAffinityEntity)

    @Query("DELETE FROM channel_affinity WHERE channelKey = :channelKey")
    suspend fun deleteByKey(channelKey: String)

    @Query("UPDATE channel_affinity SET affinityScore = affinityScore * :decayFactor WHERE affinityScore > 0")
    suspend fun applyDecay(decayFactor: Float)

    @Query("DELETE FROM channel_affinity")
    suspend fun clearAll()

    @Query("DELETE FROM channel_affinity")
    fun clearAllSync()
}
