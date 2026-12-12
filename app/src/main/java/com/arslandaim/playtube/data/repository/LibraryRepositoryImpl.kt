/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.local.*
import com.arslandaim.playtube.domain.recommendation.CanonicalTopic
import com.arslandaim.playtube.domain.recommendation.TopicClassifier
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.flow.Flow
import java.util.Locale
import javax.inject.Inject

class LibraryRepositoryImpl @Inject constructor(
    private val historyDao: HistoryDao,
    private val favoriteDao: FavoriteDao,
    private val playlistFavoriteDao: PlaylistFavoriteDao,
    private val subscriptionDao: SubscriptionDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val userInterestDao: UserInterestDao,
    private val blacklistDao: BlacklistDao,
    private val localPlaylistDao: LocalPlaylistDao,
    private val feedCacheDao: FeedCacheDao,
    private val notificationStateDao: NotificationStateDao,
    private val relatedGraphDao: RelatedGraphDao,
    private val channelAffinityDao: ChannelAffinityDao
) : LibraryRepository {

    override fun getHistory(): Flow<List<HistoryEntity>> = historyDao.getAllHistory()

    override suspend fun getHistoryItem(videoId: String): HistoryEntity? =
        historyDao.getHistoryById(videoId)

    override suspend fun getRecentHistory(limit: Int): List<HistoryEntity> = 
        historyDao.getRecentHistory(limit)

    override suspend fun addToHistory(history: HistoryEntity) {
        val existing = historyDao.getHistoryById(history.videoId)
        if (existing != null) {
            val progress = if (history.progressMs > 0) history.progressMs else existing.progressMs
            val duration = if (history.durationMs > 0) history.durationMs else existing.durationMs
            historyDao.insertHistory(
                history.copy(
                    progressMs = progress,
                    durationMs = duration,
                    timestamp = System.currentTimeMillis()
                )
            )
        } else {
            historyDao.insertHistory(history)
        }
    }

    override suspend fun updateWatchProgress(videoId: String, progressMs: Long, durationMs: Long) {
        historyDao.updateProgress(videoId, progressMs, durationMs, System.currentTimeMillis())
    }

    override suspend fun removeFromHistory(videoId: String) {
        historyDao.deleteHistory(videoId)
    }

    override suspend fun clearHistory() {
        historyDao.clearHistory()
    }

    override suspend fun getWatchProgressForVideos(videoIds: List<String>): Map<String, Float?> {
        if (videoIds.isEmpty()) return emptyMap()
        return historyDao.getWatchProgressForVideos(videoIds).associate { 
            it.videoId to if (it.durationMs > 0) it.progressMs.toFloat() / it.durationMs else null 
        }
    }

    override fun getFavorites(): Flow<List<FavoriteEntity>> = favoriteDao.getAllFavorites()

    override fun isFavorite(videoId: String): Flow<Boolean> = favoriteDao.isFavorite(videoId)

    override suspend fun addToFavorites(favorite: FavoriteEntity) {
        favoriteDao.insertFavorite(favorite)
    }

    override suspend fun removeFromFavorites(favorite: FavoriteEntity) {
        favoriteDao.deleteFavorite(favorite)
    }

    override suspend fun updateFavoriteMetadata(
        videoId: String,
        duration: Long,
        viewCount: Long,
        uploadDate: String?
    ) {
        favoriteDao.updateMetadata(videoId, duration, viewCount, uploadDate)
    }

    override fun getPlaylistFavorites(): Flow<List<PlaylistFavoriteEntity>> = 
        playlistFavoriteDao.getAllPlaylistFavorites()

    override fun isPlaylistFavorite(playlistId: String): Flow<Boolean> = 
        playlistFavoriteDao.isPlaylistFavorite(playlistId)

    override suspend fun addToPlaylistFavorites(favorite: PlaylistFavoriteEntity) {
        playlistFavoriteDao.insertPlaylistFavorite(favorite)
    }

    override suspend fun removeFromPlaylistFavorites(favorite: PlaylistFavoriteEntity) {
        playlistFavoriteDao.deletePlaylistFavorite(favorite)
    }

    override fun getSubscriptions(): Flow<List<SubscriptionEntity>> = subscriptionDao.getAllSubscriptions()

    override fun isSubscribed(channelId: String): Flow<Boolean> = subscriptionDao.isSubscribed(channelId)

    override fun observeSubscription(channelId: String): Flow<SubscriptionEntity?> =
        subscriptionDao.observeSubscription(channelId)

    override suspend fun subscribe(subscription: SubscriptionEntity) {
        subscriptionDao.insertSubscription(subscription)
    }

    override suspend fun unsubscribe(subscription: SubscriptionEntity) {
        subscriptionDao.deleteSubscription(subscription)
        notificationStateDao.deleteChannelState(subscription.channelId)
    }

    override suspend fun unsubscribeByIdFuzzy(channelId: String) {
        subscriptionDao.deleteSubscriptionByIdFuzzy(channelId)
        notificationStateDao.deleteChannelState(channelId)
    }

    override suspend fun setChannelNotificationsEnabled(channelId: String, enabled: Boolean) {
        subscriptionDao.setNotificationsEnabled(channelId, enabled)
    }

    override suspend fun setAllChannelNotificationsEnabled(enabled: Boolean) {
        subscriptionDao.setAllNotificationsEnabled(enabled)
    }

    override suspend fun updateSubscriptionMetadata(
        channelId: String,
        name: String,
        thumbnailUrl: String?,
        subscriberCount: Long?
    ) {
        subscriptionDao.updateMetadata(channelId, name, thumbnailUrl, subscriberCount)
    }

    override suspend fun updateSubscriptionMetadataBatch(updates: List<SubscriptionMetadataUpdate>) {
        if (updates.isEmpty()) return
        subscriptionDao.updateMetadataBatch(updates)
    }

    override fun getSearchHistory(): Flow<List<SearchHistoryEntity>> = searchHistoryDao.getAllSearchHistory()

    override suspend fun addSearchQuery(query: String) {
        searchHistoryDao.insertSearchQuery(SearchHistoryEntity(query))
    }

    override suspend fun deleteSearchQuery(query: String) {
        searchHistoryDao.deleteSearchQuery(query)
    }

    override suspend fun clearSearchHistory() {
        searchHistoryDao.clearAllSearchHistory()
    }

    override fun getInterestsFlow(): Flow<List<UserInterestEntity>> = userInterestDao.getAllInterestsFlow()

    override suspend fun getTopInterests(limit: Int): List<UserInterestEntity> = 
        userInterestDao.getTopInterests(limit)

    override suspend fun updateInterest(keyword: String, weightDelta: Float) {
        val canonical = CanonicalTopic.fromDisplayName(keyword)?.displayName ?: return
        val existing = userInterestDao.getInterest(canonical)
        val newWeight = ((existing?.weight ?: 0f) + weightDelta).coerceIn(0f, 50f)
        if (newWeight < 0.05f) {
            userInterestDao.deleteInterest(canonical)
        } else {
            userInterestDao.insertOrUpdate(UserInterestEntity(canonical, newWeight))
        }
    }

    override suspend fun setInterestWeight(keyword: String, weight: Float) {
        val canonical = CanonicalTopic.fromDisplayName(keyword)?.displayName ?: return
        val clamped = weight.coerceIn(0f, 50f)
        if (clamped < 0.05f) {
            userInterestDao.deleteInterest(canonical)
        } else {
            userInterestDao.insertOrUpdate(UserInterestEntity(canonical, clamped))
        }
    }

    override suspend fun removeInterest(keyword: String) {
        userInterestDao.deleteInterest(keyword)
    }

    override suspend fun normalizeLegacyInterestsIfNeeded() {
        val existing = userInterestDao.getAllInterestsStatic()
        if (existing.isEmpty()) return
        val hasDirtyEntries = existing.any { !TopicClassifier.isCanonicalTopicName(it.keyword) }
        if (!hasDirtyEntries) return

        val normalized = TopicClassifier.normalizeLegacyInterests(existing)
        userInterestDao.replaceAllInterests(normalized)
    }

    override suspend fun applyInterestDecay(decayFactor: Float) {
        userInterestDao.applyDecay(decayFactor)
        userInterestDao.purgeLowInterests()
        channelAffinityDao.applyDecay(decayFactor)
    }

    override suspend fun clearAllInterests() {
        userInterestDao.clearInterests()
        channelAffinityDao.clearAll()
        relatedGraphDao.clearAll()
    }

    override suspend fun hasInterests(): Boolean = userInterestDao.getInterestsCount() > 0

    // Co-Watch Related Graph
    override suspend fun saveRelatedGraphEdges(edges: List<RelatedGraphEntity>) {
        if (edges.isEmpty()) return
        relatedGraphDao.insertEdges(edges)
        relatedGraphDao.pruneToLimit(320)
    }

    override suspend fun getRecentRelatedGraphEdges(limit: Int): List<RelatedGraphEntity> =
        relatedGraphDao.getRecentEdges(limit)

    override fun getRelatedGraphCandidateCountFlow(): Flow<Int> =
        relatedGraphDao.getDistinctCandidateCountFlow()

    override suspend fun removeRelatedEdgesForVideo(videoId: String) {
        relatedGraphDao.deleteByVideoId(videoId)
    }

    override suspend fun removeRelatedEdgesForChannel(uploaderName: String, uploaderUrl: String?) {
        relatedGraphDao.deleteByUploader(uploaderName, uploaderUrl)
    }

    // Behavioral Channel Affinity
    override fun getChannelAffinitiesFlow(): Flow<List<ChannelAffinityEntity>> =
        channelAffinityDao.getAllPositiveChannelsFlow()

    override suspend fun getTopChannelAffinities(limit: Int): List<ChannelAffinityEntity> =
        channelAffinityDao.getTopChannels(limit)

    override suspend fun getAllChannelAffinitiesStatic(): List<ChannelAffinityEntity> =
        channelAffinityDao.getAllStatic()

    override suspend fun recordChannelEngagement(
        channelId: String?,
        channelName: String,
        thumbnailUrl: String?,
        affinityDelta: Float,
        completionRatio: Float?,
        dominantTopic: String?
    ) {
        val cleanName = channelName.trim()
        if (cleanName.isBlank()) return
        val normalizedId = extractNormalizedChannelId(channelId)
        val key = normalizedId ?: "name:${cleanName.lowercase(Locale.ROOT)}"
        val existing = channelAffinityDao.getByKey(key) ?: channelAffinityDao.getByName(cleanName)

        val now = System.currentTimeMillis()
        val prevScore = existing?.affinityScore ?: 0f
        val newScore = (prevScore + affinityDelta).coerceIn(-10f, 60f)
        val newWatchCount = if (completionRatio != null) (existing?.watchCount ?: 0) + 1 else (existing?.watchCount ?: 0)
        val newAvgCompletion = if (completionRatio != null) {
            val prevCount = existing?.watchCount ?: 0
            val prevAvg = existing?.avgCompletionRatio ?: completionRatio
            ((prevAvg * prevCount) + completionRatio.coerceIn(0f, 1f)) / (prevCount + 1)
        } else {
            existing?.avgCompletionRatio ?: 0.5f
        }

        val resolvedChannelId = normalizedId ?: existing?.channelId
        val targetKey = resolvedChannelId ?: existing?.channelKey ?: key
        if (existing != null && existing.channelKey != targetKey) {
            channelAffinityDao.deleteByKey(existing.channelKey)
        }
        channelAffinityDao.upsert(
            ChannelAffinityEntity(
                channelKey = targetKey,
                channelId = resolvedChannelId,
                channelName = cleanName,
                thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() } ?: existing?.thumbnailUrl,
                affinityScore = newScore,
                watchCount = newWatchCount,
                avgCompletionRatio = newAvgCompletion,
                dominantTopic = dominantTopic ?: existing?.dominantTopic,
                dismissCount = existing?.dismissCount ?: 0,
                lastWatchedAt = now
            )
        )
    }

    override suspend fun recordChannelDismissal(channelId: String?, channelName: String, penalty: Float) {
        val cleanName = channelName.trim()
        if (cleanName.isBlank()) return
        val normalizedId = extractNormalizedChannelId(channelId)
        val key = normalizedId ?: "name:${cleanName.lowercase(Locale.ROOT)}"
        val existing = channelAffinityDao.getByKey(key) ?: channelAffinityDao.getByName(cleanName)
        val resolvedId = normalizedId ?: existing?.channelId
        val targetKey = resolvedId ?: existing?.channelKey ?: key
        if (existing != null && existing.channelKey != targetKey) {
            channelAffinityDao.deleteByKey(existing.channelKey)
        }

        channelAffinityDao.upsert(
            ChannelAffinityEntity(
                channelKey = targetKey,
                channelId = resolvedId,
                channelName = existing?.channelName ?: cleanName,
                thumbnailUrl = existing?.thumbnailUrl,
                affinityScore = ((existing?.affinityScore ?: 0f) - penalty).coerceAtLeast(-15f),
                watchCount = existing?.watchCount ?: 0,
                avgCompletionRatio = existing?.avgCompletionRatio ?: 0f,
                dominantTopic = existing?.dominantTopic,
                dismissCount = (existing?.dismissCount ?: 0) + 1,
                lastWatchedAt = existing?.lastWatchedAt ?: System.currentTimeMillis()
            )
        )
    }

    private fun extractNormalizedChannelId(rawChannelIdOrUrl: String?): String? {
        if (rawChannelIdOrUrl.isNullOrBlank()) return null
        val trimmed = rawChannelIdOrUrl.trim()
        if (trimmed.startsWith("UC") && !trimmed.contains("/")) return trimmed
        return VideoUtils.extractChannelId(trimmed)?.takeIf { it.startsWith("UC") }
    }

    override fun getBlacklist(): Flow<List<BlacklistEntity>> = blacklistDao.getAllBlacklisted()

    override suspend fun getBlacklistStatic(): List<BlacklistEntity> = blacklistDao.getAllBlacklistedStatic()

    override suspend fun addToBlacklist(id: String, type: BlacklistType) {
        blacklistDao.insert(BlacklistEntity(id, type))
    }

    override suspend fun removeFromBlacklist(id: String) {
        blacklistDao.deleteById(id)
    }

    override suspend fun isBlacklisted(id: String): Boolean = blacklistDao.isBlacklisted(id)

    // Local Playlists
    override fun getLocalPlaylists(): Flow<List<LocalPlaylistEntity>> = localPlaylistDao.getAllPlaylists()

    override suspend fun createLocalPlaylist(name: String, description: String?): Long {
        return localPlaylistDao.createPlaylist(LocalPlaylistEntity(name = name, description = description))
    }

    override suspend fun deleteLocalPlaylist(playlist: LocalPlaylistEntity) {
        localPlaylistDao.deletePlaylist(playlist)
    }

    override fun getVideosForLocalPlaylist(playlistId: Int): Flow<List<LocalPlaylistVideoEntity>> = 
        localPlaylistDao.getVideosForPlaylist(playlistId)

    override suspend fun addVideoToLocalPlaylist(playlistId: Int, video: com.arslandaim.playtube.domain.model.VideoItem) {
        localPlaylistDao.addVideoToPlaylist(
            LocalPlaylistVideoEntity(
                playlistId = playlistId,
                videoId = video.id,
                title = video.title,
                thumbnailUrl = video.thumbnailUrl,
                uploaderName = video.uploaderName,
                duration = video.duration
            )
        )
        localPlaylistDao.updatePlaylistThumbnail(playlistId, video.thumbnailUrl)
    }

    override suspend fun removeVideoFromLocalPlaylist(playlistId: Int, videoId: String) {
        localPlaylistDao.removeVideoFromPlaylist(playlistId, videoId)
        val nextThumbnail = localPlaylistDao.getLastVideoThumbnail(playlistId)
        localPlaylistDao.updatePlaylistThumbnail(playlistId, nextThumbnail)
    }

    override suspend fun isVideoInLocalPlaylist(playlistId: Int, videoId: String): Boolean = 
        localPlaylistDao.isVideoInPlaylist(playlistId, videoId)

    override fun isVideoInAnyLocalPlaylist(videoId: String): Flow<Boolean> = 
        localPlaylistDao.isVideoInAnyPlaylist(videoId)

    override fun getAllSavedVideoIds(): Flow<List<String>> = 
        localPlaylistDao.getAllSavedVideoIds()

    override fun getPlaylistsContainingVideo(videoId: String): Flow<List<Int>> = 
        localPlaylistDao.getPlaylistsContainingVideo(videoId)

    override fun getCachedFeed(key: String): Flow<FeedCacheEntity?> = feedCacheDao.getFeed(key)

    override suspend fun updateCachedFeed(key: String, videos: List<com.arslandaim.playtube.domain.model.VideoItem>) {
        feedCacheDao.insertFeed(FeedCacheEntity(key, videos))
    }
}
