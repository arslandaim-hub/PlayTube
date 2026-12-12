/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.repository

import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.data.local.HistoryEntity
import com.arslandaim.playtube.data.local.PlaylistFavoriteEntity
import com.arslandaim.playtube.data.local.SearchHistoryEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.local.UserInterestEntity
import com.arslandaim.playtube.domain.model.VideoItem
import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    // History
    fun getHistory(): Flow<List<HistoryEntity>>
    suspend fun getHistoryItem(videoId: String): HistoryEntity? = null
    suspend fun getRecentHistory(limit: Int): List<HistoryEntity>
    suspend fun addToHistory(history: HistoryEntity)
    suspend fun updateWatchProgress(videoId: String, progressMs: Long, durationMs: Long)
    suspend fun removeFromHistory(videoId: String)
    suspend fun clearHistory()
    suspend fun getWatchProgressForVideos(videoIds: List<String>): Map<String, Float?>

    // Favorites
    fun getFavorites(): Flow<List<FavoriteEntity>>
    fun isFavorite(videoId: String): Flow<Boolean>
    suspend fun addToFavorites(favorite: FavoriteEntity)
    suspend fun removeFromFavorites(favorite: FavoriteEntity)
    suspend fun updateFavoriteMetadata(videoId: String, duration: Long, viewCount: Long, uploadDate: String?) {}

    // Playlist Favorites
    fun getPlaylistFavorites(): Flow<List<PlaylistFavoriteEntity>>
    fun isPlaylistFavorite(playlistId: String): Flow<Boolean>
    suspend fun addToPlaylistFavorites(favorite: PlaylistFavoriteEntity)
    suspend fun removeFromPlaylistFavorites(favorite: PlaylistFavoriteEntity)

    // Subscriptions
    fun getSubscriptions(): Flow<List<SubscriptionEntity>>
    fun isSubscribed(channelId: String): Flow<Boolean>
    fun observeSubscription(channelId: String): Flow<SubscriptionEntity?> = kotlinx.coroutines.flow.flowOf(null)
    suspend fun subscribe(subscription: SubscriptionEntity)
    suspend fun unsubscribe(subscription: SubscriptionEntity)
    suspend fun unsubscribeByIdFuzzy(channelId: String)
    suspend fun setChannelNotificationsEnabled(channelId: String, enabled: Boolean) {}
    suspend fun setAllChannelNotificationsEnabled(enabled: Boolean) {}
    suspend fun updateSubscriptionMetadata(channelId: String, name: String, thumbnailUrl: String?, subscriberCount: Long?) {}
    suspend fun updateSubscriptionMetadataBatch(updates: List<com.arslandaim.playtube.data.local.SubscriptionMetadataUpdate>) {
        for (update in updates) {
            updateSubscriptionMetadata(update.channelId, update.name, update.thumbnailUrl, update.subscriberCount)
        }
    }

    // Search History
    fun getSearchHistory(): Flow<List<SearchHistoryEntity>>
    suspend fun addSearchQuery(query: String)
    suspend fun deleteSearchQuery(query: String)
    suspend fun clearSearchHistory()

    // User Interests (Canonical Topics)
    fun getInterestsFlow(): Flow<List<UserInterestEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
    suspend fun getTopInterests(limit: Int): List<UserInterestEntity>
    suspend fun updateInterest(keyword: String, weightDelta: Float)
    suspend fun setInterestWeight(keyword: String, weight: Float) {}
    suspend fun removeInterest(keyword: String) {}
    suspend fun normalizeLegacyInterestsIfNeeded() {}
    suspend fun applyInterestDecay(decayFactor: Float)
    suspend fun clearAllInterests()
    suspend fun hasInterests(): Boolean

    // Co-Watch Related Graph
    suspend fun saveRelatedGraphEdges(edges: List<com.arslandaim.playtube.data.local.RelatedGraphEntity>) {}
    suspend fun getRecentRelatedGraphEdges(limit: Int = 300): List<com.arslandaim.playtube.data.local.RelatedGraphEntity> = emptyList()
    fun getRelatedGraphCandidateCountFlow(): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)
    suspend fun removeRelatedEdgesForVideo(videoId: String) {}
    suspend fun removeRelatedEdgesForChannel(uploaderName: String, uploaderUrl: String?) {}

    // Behavioral Channel Affinity
    fun getChannelAffinitiesFlow(): Flow<List<com.arslandaim.playtube.data.local.ChannelAffinityEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
    suspend fun getTopChannelAffinities(limit: Int = 25): List<com.arslandaim.playtube.data.local.ChannelAffinityEntity> = emptyList()
    suspend fun getAllChannelAffinitiesStatic(): List<com.arslandaim.playtube.data.local.ChannelAffinityEntity> = emptyList()
    suspend fun recordChannelEngagement(
        channelId: String?,
        channelName: String,
        thumbnailUrl: String? = null,
        affinityDelta: Float,
        completionRatio: Float? = null,
        dominantTopic: String? = null
    ) {}
    suspend fun recordChannelDismissal(channelId: String?, channelName: String, penalty: Float = 2.0f) {}

    // Blacklist
    fun getBlacklist(): Flow<List<com.arslandaim.playtube.data.local.BlacklistEntity>>
    suspend fun getBlacklistStatic(): List<com.arslandaim.playtube.data.local.BlacklistEntity>
    suspend fun addToBlacklist(id: String, type: com.arslandaim.playtube.data.local.BlacklistType)
    suspend fun removeFromBlacklist(id: String)
    suspend fun isBlacklisted(id: String): Boolean

    // Local Playlists
    fun getLocalPlaylists(): Flow<List<com.arslandaim.playtube.data.local.LocalPlaylistEntity>>
    suspend fun createLocalPlaylist(name: String, description: String? = null): Long
    suspend fun deleteLocalPlaylist(playlist: com.arslandaim.playtube.data.local.LocalPlaylistEntity)
    fun getVideosForLocalPlaylist(playlistId: Int): Flow<List<com.arslandaim.playtube.data.local.LocalPlaylistVideoEntity>>
    suspend fun addVideoToLocalPlaylist(playlistId: Int, video: VideoItem)
    suspend fun removeVideoFromLocalPlaylist(playlistId: Int, videoId: String)
    suspend fun isVideoInLocalPlaylist(playlistId: Int, videoId: String): Boolean
    fun isVideoInAnyLocalPlaylist(videoId: String): Flow<Boolean>
    fun getAllSavedVideoIds(): Flow<List<String>>
    fun getPlaylistsContainingVideo(videoId: String): Flow<List<Int>>

    // Feed Cache
    fun getCachedFeed(key: String): Flow<com.arslandaim.playtube.data.local.FeedCacheEntity?>
    suspend fun updateCachedFeed(key: String, videos: List<VideoItem>)
}
