/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.repository

import com.arslandaim.playtube.domain.model.VideoItem

/**
 * Stateful, anti-loop Shorts feed repository with an isolated Shorts learning engine.
 *
 * Guarantees:
 * 1. The same video ID is never emitted twice in a session.
 * 2. Shorts interest learning is stored in a dedicated table (`shorts_interests`)
 *    and NEVER influences normal video recommendations or watch history.
 * 3. Liking a Short immediately updates Shorts interests and prioritizes related Shorts.
 */
interface ShortsRepository {
    suspend fun loadInitialShorts(initialVideoId: String? = null): List<VideoItem>
    suspend fun loadMoreShorts(): List<VideoItem>
    suspend fun loadHomeShortsShelf(count: Int = 8): List<VideoItem>
    fun stageShortForPlayback(video: VideoItem)
    fun consumeStagedShort(): VideoItem?
    fun markVideoSeen(videoId: String)
    fun ingestRelatedShorts(candidates: List<VideoItem>)
    suspend fun onShortLiked(video: VideoItem, relatedVideos: List<VideoItem>, isLiked: Boolean)
    suspend fun onShortWatched(video: VideoItem, watchTimeMs: Long, durationMs: Long)
    suspend fun onShortDisliked(video: VideoItem)
    fun markSkippedOrDisliked(videoId: String)
    suspend fun resetSession()
    fun markSessionStale()
    fun isSessionStale(): Boolean
}
