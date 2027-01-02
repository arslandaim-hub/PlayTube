/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.repository

import com.arslandaim.playtube.domain.model.ChannelDetails
import com.arslandaim.playtube.domain.model.ChannelInfoBasic
import com.arslandaim.playtube.domain.model.ChannelPostItem
import com.arslandaim.playtube.domain.model.CommentItem
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.PlaylistDetails
import com.arslandaim.playtube.domain.model.PlaylistItem
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.VideoItem
import org.schabi.newpipe.extractor.Page

data class ChannelSubscriptionEnrichment(
    val durations: Map<String, Long> = emptyMap(),
    val shortVideoIds: Set<String> = emptySet()
)

interface VideoRepository {
    suspend fun getStreamBundle(videoId: String, forceRefresh: Boolean = false): StreamBundle
    suspend fun getFastPlayableStreamBundle(videoId: String, forceRefresh: Boolean = false): StreamBundle =
        getStreamBundle(videoId, forceRefresh)
    suspend fun cacheEnrichedStreamBundle(videoId: String, bundle: StreamBundle) {}
    suspend fun getCachedStreamBundle(videoId: String): StreamBundle?
    suspend fun preloadStreamBundle(videoId: String)
    suspend fun fetchNextRelatedPage(videoId: String, page: Page): PaginatedList<VideoItem>
    suspend fun getChannelDetails(channelUrl: String): ChannelDetails
    suspend fun getChannelInfo(channelUrl: String): ChannelInfoBasic
    suspend fun getChannelVideoDurations(channelId: String): Map<String, Long> = emptyMap()
    suspend fun getChannelSubscriptionEnrichment(channelId: String): ChannelSubscriptionEnrichment =
        ChannelSubscriptionEnrichment(durations = getChannelVideoDurations(channelId))
    suspend fun getChannelLongFormVideos(channelId: String, limit: Int = 10): List<VideoItem> = emptyList()
    fun getCachedVideoDuration(videoId: String): Long? = null
    fun isKnownShort(videoId: String): Boolean = false
    suspend fun fetchNextChannelVideosPage(channelUrl: String, page: Page): PaginatedList<VideoItem>
    suspend fun getChannelShorts(
        channelUrl: String,
        fallbackAvatarUrl: String? = null
    ): PaginatedList<VideoItem> = PaginatedList(emptyList(), null)
    suspend fun fetchNextChannelShortsPage(
        channelUrl: String,
        page: Page,
        fallbackAvatarUrl: String? = null
    ): PaginatedList<VideoItem> = PaginatedList(emptyList(), null)
    suspend fun fetchNextChannelPlaylistsPage(
        channelUrl: String,
        page: Page
    ): PaginatedList<PlaylistItem> = PaginatedList(emptyList(), null)
    suspend fun getChannelPosts(
        channelId: String,
        fallbackChannelName: String? = null,
        fallbackAvatarUrl: String? = null
    ): PaginatedList<ChannelPostItem> = PaginatedList(emptyList(), null)
    suspend fun fetchNextChannelPostsPage(
        channelId: String,
        page: Page,
        fallbackChannelName: String? = null,
        fallbackAvatarUrl: String? = null
    ): PaginatedList<ChannelPostItem> = PaginatedList(emptyList(), null)
    suspend fun getTrendingVideos(): PaginatedList<VideoItem>
    suspend fun fetchNextTrendingPage(page: Page): PaginatedList<VideoItem>
    suspend fun getPlaylistDetails(playlistUrl: String): PlaylistDetails
    suspend fun getComments(videoId: String): PaginatedList<CommentItem>
    suspend fun fetchNextCommentsPage(videoId: String, page: Page): PaginatedList<CommentItem>
    suspend fun getCommentReplies(videoId: String, comment: CommentItem): PaginatedList<CommentItem>
    suspend fun fetchNextCommentRepliesPage(videoId: String, commentId: String, page: Page): PaginatedList<CommentItem>
}
