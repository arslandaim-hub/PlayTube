/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.usecase.GetRecommendationsUseCase
import com.arslandaim.playtube.domain.usecase.GetTrendingVideosUseCase
import com.arslandaim.playtube.utils.AiContentDetector
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject
import javax.inject.Singleton

data class PreloadedHomeFeed(
    val videos: List<VideoItem>,
    val nextTrendingPage: Page?,
    val hasRecommendations: Boolean,
    val error: Throwable? = null
)

/**
 * Starts fetching the fresh Home feed and Home Shorts shelf during Application cold start
 * (overlapping with SplashScreen, Activity creation, and Compose composition) so [HomeViewModel]
 * can join the already-in-flight network request instead of starting from scratch or flashing
 * stale Room-cached videos.
 */
@Singleton
class HomeFeedPreloader @Inject constructor(
    private val newPipeInitializer: NewPipeInitializer,
    private val getRecommendationsUseCase: GetRecommendationsUseCase,
    private val getTrendingVideosUseCase: GetTrendingVideosUseCase,
    private val shortsRepository: ShortsRepository,
    private val libraryRepository: LibraryRepository,
    private val preferencesManager: PreferencesManager
) {
    companion object {
        private const val TAG = "HomeFeedPreloader"
        const val DEFAULT_SHORTS_SHELF_COUNT = 8
    }

    private val lock = Any()
    private var homeFeedDeferred: Deferred<PreloadedHomeFeed>? = null
    private var shortsShelfDeferred: Deferred<List<VideoItem>>? = null

    /**
     * Launches cold-start parallel preloading of the fresh Home feed and Shorts shelf.
     * Safe to call multiple times; subsequent calls are no-ops if a preload is already active.
     */
    fun startPreload(scope: CoroutineScope, shortsCount: Int = DEFAULT_SHORTS_SHELF_COUNT) {
        synchronized(lock) {
            if (homeFeedDeferred == null) {
                homeFeedDeferred = scope.async(Dispatchers.IO) {
                    newPipeInitializer.ensureInitialized()
                    fetchFreshHomeFeed(forceRefresh = true)
                }
            }
            if (shortsShelfDeferred == null) {
                shortsShelfDeferred = scope.async(Dispatchers.IO) {
                    if (preferencesManager.isHideHomeShortsEnabled.first()) {
                        PTLog.d(TAG, "Skipping Home Shorts shelf preload (hidden in settings)")
                        emptyList()
                    } else {
                        newPipeInitializer.ensureInitialized()
                        fetchFreshShortsShelf(shortsCount)
                    }
                }
            }
        }
        PTLog.d(TAG, "Started cold-start preload for fresh Home feed & Shorts shelf")
    }

    /**
     * Joins the in-flight cold-start preload (consume-once) when [forceRefresh] is false,
     * or executes a fresh parallel fetch directly.
     */
    suspend fun consumeOrFetchHomeFeed(forceRefresh: Boolean = false): PreloadedHomeFeed {
        val pending = synchronized(lock) {
            val current = homeFeedDeferred
            homeFeedDeferred = null
            current
        }

        if (!forceRefresh && pending != null) {
            try {
                val result = pending.await()
                if (result.videos.isNotEmpty()) {
                    PTLog.d(TAG, "Consumed preloaded fresh Home feed (${result.videos.size} videos)")
                    return result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Preloaded Home feed failed (${e.message}), retrying directly")
            }
        } else if (forceRefresh && pending != null && pending.isActive) {
            pending.cancel()
        }

        return fetchFreshHomeFeed(forceRefresh = forceRefresh)
    }

    /**
     * Joins the in-flight cold-start Shorts shelf preload (consume-once) when [forceRefresh] is false,
     * or fetches fresh Shorts directly.
     */
    suspend fun consumeOrFetchShortsShelf(
        count: Int = DEFAULT_SHORTS_SHELF_COUNT,
        forceRefresh: Boolean = false
    ): List<VideoItem> {
        val pending = synchronized(lock) {
            val current = shortsShelfDeferred
            shortsShelfDeferred = null
            current
        }

        if (!forceRefresh && pending != null) {
            try {
                val result = pending.await()
                if (result.isNotEmpty()) {
                    PTLog.d(TAG, "Consumed preloaded Home Shorts shelf (${result.size} shorts)")
                    return result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Preloaded Home Shorts shelf failed (${e.message}), retrying directly")
            }
        } else if (forceRefresh && pending != null && pending.isActive) {
            pending.cancel()
        }

        return fetchFreshShortsShelf(count)
    }

    /**
     * Fetches personalized recommendations and trending videos concurrently in parallel,
     * merges/deduplicates them, and applies blacklist/AI/Shorts filters.
     */
    suspend fun fetchFreshHomeFeed(forceRefresh: Boolean): PreloadedHomeFeed = coroutineScope {
        val recommendationsDeferred = async(Dispatchers.IO) {
            getRecommendationsUseCase(forceRefresh = forceRefresh)
        }
        val trendingDeferred = async(Dispatchers.IO) {
            getTrendingVideosUseCase()
        }
        val blacklistDeferred = async(Dispatchers.IO) {
            libraryRepository.getBlacklistStatic().map { it.id }.toSet()
        }
        val blockAiDeferred = async(Dispatchers.IO) {
            preferencesManager.isBlockAiContentEnabled.first()
        }

        val recommendationsResult = recommendationsDeferred.await()
        val trendingResult = trendingDeferred.await()
        val recommendations = recommendationsResult.getOrDefault(emptyList())
        val trendingPage = trendingResult.getOrNull()
        val trendingVideos = trendingPage?.items ?: emptyList()

        val filteredTrending = trendingVideos.filter { tv -> recommendations.none { it.id == tv.id } }
        val combinedVideos = if (recommendations.isNotEmpty()) {
            (recommendations + filteredTrending).distinctBy { it.id }
        } else {
            trendingVideos
        }

        val blacklistedIds = blacklistDeferred.await()
        val isBlockAiEnabled = blockAiDeferred.await()

        val cleanVideos = combinedVideos.filter { video ->
            val isBlacklisted = video.id in blacklistedIds ||
                video.uploaderName in blacklistedIds ||
                (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds)
            val isAi = isBlockAiEnabled && AiContentDetector.isAiContent(video)
            val isShort = VideoUtils.isShort(video)
            !isBlacklisted && !isAi && !isShort
        }

        val feedError = if (cleanVideos.isEmpty()) {
            trendingResult.exceptionOrNull() ?: recommendationsResult.exceptionOrNull()
        } else {
            null
        }

        PreloadedHomeFeed(
            videos = cleanVideos,
            nextTrendingPage = trendingPage?.nextPage,
            hasRecommendations = recommendations.isNotEmpty(),
            error = feedError
        )
    }

    private suspend fun fetchFreshShortsShelf(count: Int): List<VideoItem> {
        return try {
            shortsRepository.loadHomeShortsShelf(count).distinctBy { it.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PTLog.w(TAG, "Fresh Home Shorts shelf fetch failed: ${e.message}")
            emptyList()
        }
    }
}
