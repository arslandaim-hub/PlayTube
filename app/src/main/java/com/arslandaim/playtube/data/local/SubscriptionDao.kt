/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions")
    fun getAllSubscriptions(): Flow<List<SubscriptionEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE channelId = :channelId OR channelId LIKE '%' || :channelId || '%')")
    fun isSubscribed(channelId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubscription(subscription: SubscriptionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(subscriptions: List<SubscriptionEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertAllIgnoreSync(subscriptions: List<SubscriptionEntity>)

    @Query("SELECT * FROM subscriptions")
    suspend fun getAllSubscriptionsStatic(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE notificationsEnabled = 1")
    suspend fun getNotificationEnabledSubscriptionsStatic(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE channelId = :channelId OR channelId LIKE '%' || :channelId || '%' LIMIT 1")
    fun observeSubscription(channelId: String): Flow<SubscriptionEntity?>

    @Query("UPDATE subscriptions SET notificationsEnabled = :enabled WHERE channelId = :channelId OR channelId LIKE '%' || :channelId || '%'")
    suspend fun setNotificationsEnabled(channelId: String, enabled: Boolean)

    @Query("UPDATE subscriptions SET notificationsEnabled = :enabled")
    suspend fun setAllNotificationsEnabled(enabled: Boolean)

    @Query("UPDATE subscriptions SET name = :name, thumbnailUrl = :thumbnailUrl, subscriberCount = :subscriberCount WHERE channelId = :channelId")
    suspend fun updateMetadata(channelId: String, name: String, thumbnailUrl: String?, subscriberCount: Long?)

    @Transaction
    suspend fun updateMetadataBatch(updates: List<SubscriptionMetadataUpdate>) {
        for (update in updates) {
            updateMetadata(
                channelId = update.channelId,
                name = update.name,
                thumbnailUrl = update.thumbnailUrl,
                subscriberCount = update.subscriberCount
            )
        }
    }

    @Query("UPDATE subscriptions SET name = :name WHERE channelId = :channelId")
    fun updateNameSync(channelId: String, name: String)

    @Query("DELETE FROM subscriptions")
    fun clearSubscriptions()

    @Query("DELETE FROM subscriptions WHERE channelId = :channelId OR channelId LIKE '%' || :channelId || '%'")
    suspend fun deleteSubscriptionByIdFuzzy(channelId: String)

    @Delete
    suspend fun deleteSubscription(subscription: SubscriptionEntity)
}

data class SubscriptionMetadataUpdate(
    val channelId: String,
    val name: String,
    val thumbnailUrl: String?,
    val subscriberCount: Long?
)
