/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.local.BlacklistType
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.ShortsHistoryDao
import com.arslandaim.playtube.data.local.ShortsHistoryEntity
import com.arslandaim.playtube.data.local.ShortsInterestDao
import com.arslandaim.playtube.data.local.ShortsInterestEntity
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.data.network.YouTubeShortsSearchHelper
import com.arslandaim.playtube.domain.model.DurationFilter
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.model.UploadDateFilter
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.recommendation.NeuroScoring
import com.arslandaim.playtube.domain.recommendation.NeuroTokenizer
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.AiContentDetector
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

/**
 * Multi-source, strictly non-repeating Shorts discovery & smooth isolated learning engine.
 *
 * Isolation, Smoothness & Anti-Loop Guarantees:
 * 1. Dedicated `shorts_history` and `shorts_interests` Room tables: Shorts watch history and
 *    Shorts learning NEVER write to normal video `history` or `user_interests`, ensuring normal
 *    video recommendations are completely unaffected by Shorts activity.
 * 2. Respects `isShortsHistoryPaused` (pauses Shorts history persistence & watch-based learning
 *    while preserving in-session anti-loop deduplication).
 * 3. Smooth YouTube-style personalization: likes, completions, and rewatches nudge `shorts_interests`
 *    gradually with diminishing returns, time decay, and weighted sampling — never hijacking the
 *    entire feed into a narrow rabbit hole.
 * 4. Permanent session `seenVideoIds` ledger + advancing per-source pagination cursors +
 *    creator cap & topic-spacing diversity guard prevent repeat loops and monotonous runs.
 */
@Singleton
open class ShortsRepositoryImpl @Inject constructor(
    private val initializer: NewPipeInitializer,
    private val shortsSearchHelper: YouTubeShortsSearchHelper,
    private val searchRepository: SearchRepository,
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val shortsHistoryDao: ShortsHistoryDao,
    private val shortsInterestDao: ShortsInterestDao,
    private val preferencesManager: PreferencesManager
) : ShortsRepository {

    companion object {
        private const val TAG = "ShortsRepository"
        private const val TARGET_BATCH_SIZE = 12
        private const val INITIAL_FAST_EMIT_MIN = 6
        private const val MAX_WAVES_PER_LOAD = 4
        private const val MAX_RELATED_QUEUE_SIZE = 200
        private const val MAX_PRIORITY_QUEUE_SIZE = 24
        private const val MAX_HOME_SHELF_SEEN_IDS = 240
        private const val MAX_PRIORITY_LIKED_PER_BATCH = 2
        private const val MAX_LIKED_RELATED_PER_LIKE = 3
        private const val MAX_CREATOR_PER_BATCH = 2
        private const val MAX_SHORT_DURATION_SECONDS = 180L
        private const val MAX_INTEREST_WEIGHT = 20f
        private const val INTEREST_HALF_LIFE_DAYS = 14f
        private const val SESSION_DECAY_FACTOR = 0.95f
        private const val MIN_HISTORY_WATCH_MS = 1500L

        private val SHORTS_NOISE_TOKENS = setOf(
            "shorts", "short", "ytshorts", "youtubeshorts", "fyp", "foryou", "foryoupage",
            "viral", "trending", "reels", "tiktok", "explore", "subscribe", "like",
            "follow", "shortvideo", "shortsvideo", "funnyvideos", "viralshorts", "trendingshorts"
        )

        private val CURATED_SHORTS_TOPICS = listOf(
            "viral #shorts",
            "funny #shorts",
            "amazing facts #shorts",
            "science experiment #shorts",
            "tech gadgets #shorts",
            "satisfying #shorts",
            "cooking recipe #shorts",
            "wildlife nature #shorts",
            "sports highlights #shorts",
            "gaming clips #shorts",
            "music performance #shorts",
            "space astronomy #shorts",
            "diy craft #shorts",
            "supercars #shorts",
            "cute animals #shorts",
            "history facts #shorts",
            "comedy skit #shorts",
            "photography tips #shorts",
            "fitness workout #shorts",
            "street food #shorts",
            "art drawing #shorts",
            "travel places #shorts",
            "magic trick #shorts",
            "life hacks #shorts",
            "coding programming #shorts",
            "basketball #shorts",
            "football skills #shorts",
            "movie facts #shorts",
            "anime edit #shorts",
            "psychology facts #shorts",
            "guitar solo #shorts",
            "piano cover #shorts",
            "ocean deep sea #shorts",
            "architecture design #shorts",
            "robotics engineering #shorts",
            "optical illusion #shorts",
            "woodworking #shorts",
            "mind blowing #shorts",
            "geography facts #shorts",
            "aviation planes #shorts"
        )
    }

    private data class QueryCursor(
        val query: String,
        val sort: SearchSort = SearchSort.RELEVANCE,
        val isPersonalized: Boolean = false,
        var hasStarted: Boolean = false,
        var nextPage: Page? = null,
        var exhausted: Boolean = false,
        var pagesFetched: Int = 0
    )

    private data class ChannelCursor(
        val channelUrl: String,
        val channelName: String,
        val avatarUrl: String?,
        var hasStarted: Boolean = false,
        var nextPage: Page? = null,
        var exhausted: Boolean = false
    )

    private val feedMutex = Mutex()

    // Permanent session deduplication ledger: once an ID is emitted or skipped, it never re-enters.
    private val seenVideoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val recentShortsHistoryIds = HashSet<String>()
    private val sessionCreatorCounts = mutableMapOf<String, Int>()
    private val sessionDislikedCreators = HashSet<String>()

    // Bounded FIFO queue for a small number of Shorts related to items liked this session.
    private val priorityLikedQueue = ConcurrentLinkedDeque<VideoItem>()
    private val priorityLikedIds = HashSet<String>()

    // General BFS queue for related Shorts harvested from resolved StreamBundles.
    private val relatedShortsQueue = ConcurrentLinkedDeque<VideoItem>()
    private val queuedRelatedIds = HashSet<String>()

    private val queryCursors = mutableListOf<QueryCursor>()
    private val channelCursors = mutableListOf<ChannelCursor>()
    private var nextQueryIndex = 0
    private var nextChannelIndex = 0
    private var lastEmittedUploaderKey: String? = null
    private var isInitializedForSession = false
    private var dynamicExpansionCounter = 0

    // Isolated Home Shorts shelf state (never mutates Shorts tab sessionStale or seenVideoIds)
    private val homeShelfLock = Any()
    private val seenHomeShelfIds = LinkedHashSet<String>()
    private val usedHomeShelfTopics = HashSet<String>()
    private val usedHomeShelfSubIds = HashSet<String>()
    private var homeShelfRefreshCount = 0

    @Volatile
    private var sessionStale = false

    private val stagedShortRef = AtomicReference<VideoItem?>(null)

    override fun stageShortForPlayback(video: VideoItem) {
        if (video.id.length == 11) {
            stagedShortRef.set(video.copy(isShort = true))
        }
    }

    override fun consumeStagedShort(): VideoItem? = stagedShortRef.getAndSet(null)

    override fun markVideoSeen(videoId: String) {
        if (videoId.isBlank()) return
        seenVideoIds.add(videoId)
    }

    override fun markSessionStale() {
        sessionStale = true
    }

    override fun isSessionStale(): Boolean = sessionStale

    override suspend fun loadInitialShorts(initialVideoId: String?): List<VideoItem> {
        return withContext(Dispatchers.IO) {
            feedMutex.withLock {
                if (sessionStale) {
                    resetSessionLocked(preserveHistoryAvoidance = true)
                } else if (!isInitializedForSession) {
                    initializeSessionLocked(preserveHistoryAvoidance = true)
                }

                val result = mutableListOf<VideoItem>()

                // Handle deep-linked Short ID first if provided
                val cleanInitialId = initialVideoId?.trim()?.takeIf { it.length == 11 }
                if (cleanInitialId != null && seenVideoIds.add(cleanInitialId)) {
                    val initialItem = resolveInitialShortItem(cleanInitialId)
                    result.add(initialItem)
                    lastEmittedUploaderKey = uploaderKey(initialItem)
                }

                val batch = fetchFreshBatchLocked(
                    targetCount = TARGET_BATCH_SIZE,
                    minFastEmitCount = INITIAL_FAST_EMIT_MIN
                )
                result.addAll(batch)
                result
            }
        }
    }

    override suspend fun loadMoreShorts(): List<VideoItem> {
        return withContext(Dispatchers.IO) {
            feedMutex.withLock {
                if (sessionStale) {
                    resetSessionLocked(preserveHistoryAvoidance = true)
                } else if (!isInitializedForSession) {
                    initializeSessionLocked(preserveHistoryAvoidance = true)
                }
                fetchFreshBatchLocked(
                    targetCount = TARGET_BATCH_SIZE,
                    minFastEmitCount = TARGET_BATCH_SIZE
                )
            }
        }
    }

    /**
     * Fetches a fresh, diverse batch of vertical Shorts for the Home screen shelf.
     *
     * Isolation guarantees:
     * - Does NOT mutate [sessionStale] (preserves close-and-reopen auto-refresh on the Shorts tab).
     * - Does NOT mutate [seenVideoIds] or Shorts tab session cursors.
     * - Uses isolated `shorts_history` and `shorts_interests` signals without writing back to
     *   normal video recommendation tables.
     */
    override suspend fun loadHomeShortsShelf(count: Int): List<VideoItem> {
        if (count <= 0) return emptyList()
        return withContext(Dispatchers.IO) {
            val blacklistedIds = try {
                libraryRepository.getBlacklistStatic().map { it.id }.toSet()
            } catch (_: Exception) {
                emptySet()
            }
            val isBlockAiEnabled = try {
                preferencesManager.isBlockAiContentEnabled.first()
            } catch (_: Exception) {
                false
            }
            val recentWatchedIds = try {
                shortsHistoryDao.getRecentShortsHistory(120).mapTo(HashSet()) { it.videoId }
            } catch (_: Exception) {
                emptySet()
            }
            val shortsProfile = loadShortsInterestProfile()
            val subscriptions = try {
                libraryRepository.getSubscriptions().first()
            } catch (_: Exception) {
                emptyList()
            }
            val subscribedChannelSet = subscriptions
                .flatMap { listOfNotNull(it.channelId.lowercase(), it.name.lowercase().takeIf { n -> n.isNotBlank() }) }
                .toSet()
            val dislikedCreatorsSnapshot = synchronized(sessionDislikedCreators) {
                sessionDislikedCreators.toSet()
            }

            val (seenShelfSnapshot, refreshIndex, pickedSubscription) = synchronized(homeShelfLock) {
                val iter = homeShelfRefreshCount++
                val unseenSubs = subscriptions.filter { it.channelId !in usedHomeShelfSubIds }
                val subPool = if (unseenSubs.isNotEmpty()) unseenSubs else {
                    usedHomeShelfSubIds.clear()
                    subscriptions
                }
                val chosenSub = subPool.shuffled().firstOrNull()
                if (chosenSub != null) {
                    usedHomeShelfSubIds.add(chosenSub.channelId)
                }
                Triple(seenHomeShelfIds.toSet(), iter, chosenSub)
            }

            // Pick 1 personalized query (from isolated Shorts interests, read-only cold-start fallback)
            // + 1-2 fresh curated topics rotated across refreshes so pull-to-refresh always yields new Shorts.
            val queries = mutableListOf<String>()
            try {
                val now = System.currentTimeMillis()
                val weightedInterests = shortsInterestDao.getTopInterests(20).mapNotNull { entry ->
                    val kw = entry.keyword.trim()
                    if (kw.length < 2 || kw.lowercase() in SHORTS_NOISE_TOKENS) return@mapNotNull null
                    val decayed = timeDecayedWeight(entry.weight, entry.lastUpdated, now)
                    if (decayed < 0.35f) return@mapNotNull null
                    kw to ln(1f + decayed).coerceAtLeast(0.1f)
                }
                weightedSampleWithoutReplacement(weightedInterests, maxCount = 1).firstOrNull()?.let { kw ->
                    queries.add("$kw #shorts")
                }
                if (queries.isEmpty()) {
                    libraryRepository.getTopInterests(6)
                        .shuffled()
                        .firstOrNull { it.keyword.trim().length >= 2 && it.keyword.trim().lowercase() !in SHORTS_NOISE_TOKENS }
                        ?.let { queries.add("${it.keyword.trim()} #shorts") }
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to sample Home Shorts shelf interest query: ${e.message}")
            }

            val curatedPool = synchronized(homeShelfLock) {
                val unused = CURATED_SHORTS_TOPICS.filter { it.lowercase() !in usedHomeShelfTopics }
                val basePool = if (unused.size >= 4) unused else {
                    usedHomeShelfTopics.clear()
                    CURATED_SHORTS_TOPICS
                }
                basePool.shuffled()
                    .filterNot { curated -> queries.any { it.equals(curated, ignoreCase = true) } }
            }
            val targetSearchQueries = if (subscriptions.isNotEmpty()) 2 else 3
            var curatedIdx = 0
            while (queries.size < targetSearchQueries && curatedIdx < curatedPool.size) {
                val chosenTopic = curatedPool[curatedIdx++]
                queries.add(chosenTopic)
                synchronized(homeShelfLock) {
                    usedHomeShelfTopics.add(chosenTopic.lowercase())
                }
            }

            val freshStrict = mutableListOf<VideoItem>()
            val collectedIds = HashSet<String>()
            val shortDurationFallback = mutableListOf<VideoItem>()
            val previouslyShownFallback = mutableListOf<VideoItem>()
            val watchedFallback = mutableListOf<VideoItem>()

            fun acceptShelfCandidates(candidates: List<VideoItem>, strictShortCheck: Boolean) {
                for (raw in candidates) {
                    val id = raw.id
                    if (id.isBlank() || id in collectedIds) continue
                    if (isBlacklisted(raw, blacklistedIds)) continue
                    if (uploaderKey(raw) in dislikedCreatorsSnapshot) continue
                    if (isBlockAiEnabled && AiContentDetector.isAiContent(raw)) continue

                    if (!isValidShortCandidate(raw, strict = strictShortCheck)) {
                        if (strictShortCheck && isShortDurationFallback(raw)) {
                            val normalized = raw.copy(isShort = true)
                            if (id !in recentWatchedIds &&
                                id !in seenShelfSnapshot &&
                                shortDurationFallback.size < count &&
                                shortDurationFallback.none { it.id == id }
                            ) {
                                shortDurationFallback.add(normalized)
                            }
                        }
                        continue
                    }

                    val normalized = raw.copy(isShort = true)
                    if (id in recentWatchedIds) {
                        if (watchedFallback.size < count && watchedFallback.none { it.id == id }) {
                            watchedFallback.add(normalized)
                        }
                        continue
                    }
                    if (id in seenShelfSnapshot) {
                        if (previouslyShownFallback.size < count && previouslyShownFallback.none { it.id == id }) {
                            previouslyShownFallback.add(normalized)
                        }
                        continue
                    }

                    collectedIds.add(id)
                    freshStrict.add(normalized)
                }
            }

            // Wave 1: Parallel fetch from optional subscription /shorts tab + search queries
            val wave1 = coroutineScope {
                val tasks = mutableListOf<kotlinx.coroutines.Deferred<Pair<List<VideoItem>, Boolean>>>()
                if (pickedSubscription != null) {
                    val channelUrl = if (pickedSubscription.channelId.startsWith("http")) {
                        pickedSubscription.channelId
                    } else {
                        Constants.YouTube.CHANNEL_URL_PREFIX + pickedSubscription.channelId
                    }
                    tasks.add(
                        async {
                            try {
                                fetchChannelShortsTab(channelUrl, null, pickedSubscription.thumbnailUrl).items to false
                            } catch (e: Exception) {
                                PTLog.w(TAG, "Home shelf channel /shorts unavailable: ${e.message}")
                                emptyList<VideoItem>() to false
                            }
                        }
                    )
                }
                queries.forEachIndexed { qIdx, query ->
                    tasks.add(
                        async {
                            try {
                                val useRecentVariant = refreshIndex > 0 && qIdx == queries.lastIndex
                                val sort = if (useRecentVariant && refreshIndex % 2 == 1) {
                                    SearchSort.UPLOAD_DATE
                                } else {
                                    SearchSort.RELEVANCE
                                }
                                val uploadDate = if (useRecentVariant && refreshIndex % 2 == 0) {
                                    UploadDateFilter.THIS_WEEK
                                } else {
                                    UploadDateFilter.ALL
                                }
                                val res = searchShortsCandidates(
                                    query = query,
                                    sort = sort,
                                    uploadDate = uploadDate,
                                    page = null
                                )
                                res.items to true
                            } catch (e: Exception) {
                                PTLog.w(TAG, "Home shelf query '$query' failed: ${e.message}")
                                emptyList<VideoItem>() to true
                            }
                        }
                    )
                }
                tasks.awaitAll()
            }

            // Interleave results across sources before filtering so all sources get fair representation
            val nonEmptyWave1 = wave1.filter { it.first.isNotEmpty() }
            val maxLen = nonEmptyWave1.maxOfOrNull { it.first.size } ?: 0
            for (i in 0 until maxLen) {
                for ((list, strict) in nonEmptyWave1) {
                    if (i < list.size) {
                        acceptShelfCandidates(listOf(list[i]), strictShortCheck = strict)
                    }
                }
            }

            // Backup wave if wave 1 yielded fewer than `count` unseen Shorts
            while (freshStrict.size < count && curatedIdx < minOf(curatedPool.size, targetSearchQueries + 2)) {
                val backupQuery = curatedPool[curatedIdx++]
                synchronized(homeShelfLock) {
                    usedHomeShelfTopics.add(backupQuery.lowercase())
                }
                try {
                    val res = searchShortsCandidates(
                        query = backupQuery,
                        sort = SearchSort.RELEVANCE,
                        uploadDate = UploadDateFilter.ALL,
                        page = null
                    )
                    acceptShelfCandidates(res.items, strictShortCheck = true)
                } catch (e: Exception) {
                    PTLog.w(TAG, "Home shelf backup query '$backupQuery' failed: ${e.message}")
                }
            }

            // Fill any remaining deficit from fallbacks
            if (freshStrict.size < count && shortDurationFallback.isNotEmpty()) {
                for (item in shortDurationFallback) {
                    if (freshStrict.size >= count) break
                    if (collectedIds.add(item.id)) freshStrict.add(item)
                }
            }
            if (freshStrict.size < count && previouslyShownFallback.isNotEmpty()) {
                for (item in previouslyShownFallback) {
                    if (freshStrict.size >= count) break
                    if (collectedIds.add(item.id)) freshStrict.add(item)
                }
            }
            if (freshStrict.size < count && watchedFallback.isNotEmpty()) {
                for (item in watchedFallback) {
                    if (freshStrict.size >= count) break
                    if (collectedIds.add(item.id)) freshStrict.add(item)
                }
            }

            val ranked = rankCandidatesForShorts(
                priorityCandidates = emptyList(),
                generalCandidates = freshStrict,
                shortsProfile = shortsProfile,
                subscribedChannels = subscribedChannelSet,
                targetCount = count
            )
            val finalShelf = diversifyByCreator(ranked, previousUploaderKey = null).take(count)
            synchronized(homeShelfLock) {
                finalShelf.forEach { item ->
                    seenHomeShelfIds.remove(item.id)
                    seenHomeShelfIds.add(item.id)
                }
                while (seenHomeShelfIds.size > MAX_HOME_SHELF_SEEN_IDS) {
                    val oldest = seenHomeShelfIds.firstOrNull() ?: break
                    seenHomeShelfIds.remove(oldest)
                }
            }
            finalShelf
        }
    }

    override fun ingestRelatedShorts(candidates: List<VideoItem>) {
        if (candidates.isEmpty()) return
        synchronized(queuedRelatedIds) {
            for (video in candidates) {
                if (video.id.isBlank()) continue
                if (!isValidShortCandidate(video, strict = true)) continue
                if (video.id in seenVideoIds || video.id in queuedRelatedIds) continue
                if (relatedShortsQueue.size >= MAX_RELATED_QUEUE_SIZE) break
                queuedRelatedIds.add(video.id)
                relatedShortsQueue.addLast(video.copy(isShort = true))
            }
        }
    }

    override suspend fun onShortLiked(
        video: VideoItem,
        relatedVideos: List<VideoItem>,
        isLiked: Boolean
    ) {
        withContext(Dispatchers.IO) {
            val isIncognito = runCatching { preferencesManager.isIncognitoMode.first() }.getOrDefault(false)
            val isRecsPaused = runCatching { preferencesManager.isRecommendationsPaused.first() }.getOrDefault(false)

            if (!isIncognito && !isRecsPaused) {
                // Smooth, gentle signal so one Like nudges recommendations without hijacking the feed
                val titleWeight = if (isLiked) 1.2f else -1.0f
                val creatorWeight = if (isLiked) 1.5f else -1.2f
                applyShortsInterestUpdate(video.title, titleWeight)
                if (video.uploaderName.isNotBlank()) {
                    updateSingleShortsInterest(video.uploaderName.trim(), creatorWeight)
                }
                if (!isLiked) {
                    shortsInterestDao.purgeLowInterests()
                }
            }

            if (isLiked) {
                // 1. Gently enqueue a few unseen related Shorts (woven organically into future batches)
                enqueuePriorityLikedRelated(relatedVideos)

                // 2. Subtly schedule at most 1 topic cursor slightly ahead so shifts feel natural
                feedMutex.withLock {
                    injectLikedShortCursorLocked(video)
                }
            }
        }
    }

    override suspend fun onShortWatched(video: VideoItem, watchTimeMs: Long, durationMs: Long) {
        if (video.id.isBlank()) return
        withContext(Dispatchers.IO) {
            val isIncognito = runCatching { preferencesManager.isIncognitoMode.first() }.getOrDefault(false)
            val isShortsHistoryPaused = runCatching { preferencesManager.isShortsHistoryPaused.first() }.getOrDefault(false)
            if (isIncognito || isShortsHistoryPaused) return@withContext

            val safeDurationMs = durationMs.coerceAtLeast(0L)
            val safeWatchMs = watchTimeMs.coerceAtLeast(0L)
            val completed = safeDurationMs > 0L && safeWatchMs >= (safeDurationMs * 0.75).toLong()

            // Only persist to shorts_history once the user actually watched briefly (avoids 0.2s accidental swipes)
            if (safeWatchMs >= MIN_HISTORY_WATCH_MS || completed) {
                try {
                    shortsHistoryDao.insertShortsHistory(
                        ShortsHistoryEntity(
                            videoId = video.id,
                            title = video.title,
                            thumbnailUrl = video.thumbnailUrl,
                            uploaderName = video.uploaderName,
                            uploaderUrl = video.uploaderUrl,
                            timestamp = System.currentTimeMillis(),
                            durationMs = safeDurationMs,
                            watchTimeMs = safeWatchMs,
                            completed = completed
                        )
                    )
                    recentShortsHistoryIds.add(video.id)
                } catch (e: Exception) {
                    PTLog.w(TAG, "Failed to save Shorts history: ${e.message}")
                }
            }

            // Only apply watch-duration learning when we have an actual playback dwell measurement
            if (safeWatchMs <= 0L) return@withContext
            val isRecsPaused = runCatching { preferencesManager.isRecommendationsPaused.first() }.getOrDefault(false)
            if (isRecsPaused) return@withContext

            val effectiveDuration = if (safeDurationMs > 0L) safeDurationMs else 30_000L
            val watchRatio = (safeWatchMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 2.0f)

            when {
                watchRatio >= 1.3f -> {
                    // User looped/rewatched the Short: strongest organic signal on YouTube Shorts
                    applyShortsInterestUpdate(video.title, 0.70f)
                    if (video.uploaderName.isNotBlank()) {
                        updateSingleShortsInterest(video.uploaderName.trim(), 0.85f)
                    }
                }
                watchRatio >= 0.75f -> {
                    // Watched most/all of the Short: gentle positive reinforcement
                    applyShortsInterestUpdate(video.title, 0.35f)
                    if (video.uploaderName.isNotBlank()) {
                        updateSingleShortsInterest(video.uploaderName.trim(), 0.45f)
                    }
                }
                safeWatchMs < 2000L && watchRatio < 0.15f -> {
                    // Rapid swipe-away: subtle negative nudge so uninteresting topics fade gently
                    applyShortsInterestUpdate(video.title, -0.15f)
                    shortsInterestDao.purgeLowInterests()
                }
            }
        }
    }

    override suspend fun onShortDisliked(video: VideoItem) {
        if (video.id.isBlank()) return
        markSkippedOrDisliked(video.id)
        val creatorKey = uploaderKey(video)
        if (creatorKey.isNotBlank()) {
            synchronized(sessionDislikedCreators) {
                sessionDislikedCreators.add(creatorKey)
            }
        }
        withContext(Dispatchers.IO) {
            try {
                libraryRepository.addToBlacklist(video.id, BlacklistType.VIDEO)
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to blacklist disliked Short: ${e.message}")
            }

            val isIncognito = runCatching { preferencesManager.isIncognitoMode.first() }.getOrDefault(false)
            val isRecsPaused = runCatching { preferencesManager.isRecommendationsPaused.first() }.getOrDefault(false)
            if (!isIncognito && !isRecsPaused) {
                // Moderate nudge so one dislike never nukes an entire broad interest category
                applyShortsInterestUpdate(video.title, -1.2f)
                if (video.uploaderName.isNotBlank()) {
                    updateSingleShortsInterest(video.uploaderName.trim(), -2.0f)
                }
                shortsInterestDao.purgeLowInterests()
            }
        }
    }

    override fun markSkippedOrDisliked(videoId: String) {
        if (videoId.isBlank()) return
        synchronized(queuedRelatedIds) {
            seenVideoIds.add(videoId)
            queuedRelatedIds.add(videoId)
            priorityLikedIds.add(videoId)
        }
    }

    override suspend fun resetSession(preserveHistoryAvoidance: Boolean) {
        withContext(Dispatchers.IO) {
            feedMutex.withLock {
                resetSessionLocked(preserveHistoryAvoidance)
            }
        }
    }

    private suspend fun resetSessionLocked(preserveHistoryAvoidance: Boolean) {
        sessionStale = false
        seenVideoIds.clear()
        sessionCreatorCounts.clear()
        synchronized(sessionDislikedCreators) {
            sessionDislikedCreators.clear()
        }
        synchronized(queuedRelatedIds) {
            relatedShortsQueue.clear()
            queuedRelatedIds.clear()
            priorityLikedQueue.clear()
            priorityLikedIds.clear()
        }
        queryCursors.clear()
        channelCursors.clear()
        nextQueryIndex = 0
        nextChannelIndex = 0
        lastEmittedUploaderKey = null
        dynamicExpansionCounter = 0
        isInitializedForSession = false
        initializeSessionLocked(preserveHistoryAvoidance)
    }

    internal fun sanitizeTextForShortsTopics(text: String): String {
        if (text.isBlank()) return ""
        return text
            .replace(Regex("#([a-zA-Z0-9_]+)")) { match ->
                val tag = match.groupValues[1].lowercase()
                if (tag in SHORTS_NOISE_TOKENS) " " else " ${match.groupValues[1]} "
            }
            .split(Regex("\\s+"))
            .filter { token ->
                val cleaned = token.lowercase().replace(Regex("[^a-z0-9]"), "")
                cleaned.isNotBlank() && cleaned !in SHORTS_NOISE_TOKENS
            }
            .joinToString(" ")
    }

    private suspend fun applyShortsInterestUpdate(text: String, baseWeight: Float) {
        val cleaned = sanitizeTextForShortsTopics(text)
        if (cleaned.isBlank()) return
        val topics = NeuroTokenizer.tokenizeTopics(cleaned)
        topics.forEach { (keyword, freq) ->
            val lower = keyword.lowercase().trim()
            if (lower !in SHORTS_NOISE_TOKENS) {
                updateSingleShortsInterest(keyword, baseWeight * freq)
            }
        }
    }

    private suspend fun updateSingleShortsInterest(keyword: String, delta: Float) {
        val trimmed = keyword.trim()
        if (trimmed.length < 2 || trimmed.lowercase() in SHORTS_NOISE_TOKENS) return
        val existing = shortsInterestDao.getInterest(trimmed)
        val currentWeight = existing?.weight ?: 0f
        // Diminishing returns for positive updates prevent single-topic weight snowballs
        val effectiveDelta = if (delta > 0f) {
            delta / (1f + currentWeight * 0.15f)
        } else {
            delta
        }
        val newWeight = (currentWeight + effectiveDelta).coerceIn(0f, MAX_INTEREST_WEIGHT)
        shortsInterestDao.insertOrUpdate(
            ShortsInterestEntity(
                keyword = trimmed,
                weight = newWeight,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }

    private fun enqueuePriorityLikedRelated(candidates: List<VideoItem>) {
        if (candidates.isEmpty()) return
        synchronized(queuedRelatedIds) {
            var added = 0
            for (video in candidates) {
                if (added >= MAX_LIKED_RELATED_PER_LIKE) break
                if (video.id.isBlank()) continue
                if (!isValidShortCandidate(video, strict = true)) continue
                if (video.id in seenVideoIds || video.id in priorityLikedIds) continue
                if (priorityLikedQueue.size >= MAX_PRIORITY_QUEUE_SIZE) {
                    priorityLikedQueue.pollFirst()
                }
                priorityLikedIds.add(video.id)
                queuedRelatedIds.add(video.id)
                priorityLikedQueue.addLast(video.copy(isShort = true))
                added++
            }
        }
    }

    private fun injectLikedShortCursorLocked(video: VideoItem) {
        val cleanedTitle = sanitizeTextForShortsTopics(video.title)
        val topTopic = NeuroTokenizer.tokenizeTopics(cleanedTitle)
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .firstOrNull { it.lowercase() !in SHORTS_NOISE_TOKENS }

        val targetQuery = when {
            !topTopic.isNullOrBlank() -> "$topTopic #shorts"
            video.uploaderName.isNotBlank() -> "${video.uploaderName.trim()} #shorts"
            else -> null
        } ?: return

        val existingLower = queryCursors.mapTo(HashSet()) { it.query.lowercase() }
        if (existingLower.add(targetQuery.lowercase())) {
            // Insert a couple slots ahead so the transition feels smooth rather than abrupt
            val insertAt = (nextQueryIndex + 2).coerceIn(0, queryCursors.size)
            queryCursors.add(
                insertAt,
                QueryCursor(query = targetQuery, sort = SearchSort.RELEVANCE, isPersonalized = true)
            )
        }
    }

    private suspend fun initializeSessionLocked(preserveHistoryAvoidance: Boolean) {
        recentShortsHistoryIds.clear()
        if (preserveHistoryAvoidance) {
            try {
                // Strictly read from isolated shorts_history (never normal video history)
                val history = shortsHistoryDao.getRecentShortsHistory(300)
                history.forEach { recentShortsHistoryIds.add(it.videoId) }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to read Shorts history for repeat avoidance: ${e.message}")
            }
        }

        // Apply gentle session-start decay so older spikes fade naturally over time
        try {
            val isIncognito = runCatching { preferencesManager.isIncognitoMode.first() }.getOrDefault(false)
            val isRecsPaused = runCatching { preferencesManager.isRecommendationsPaused.first() }.getOrDefault(false)
            if (!isIncognito && !isRecsPaused) {
                shortsInterestDao.applyDecay(SESSION_DECAY_FACTOR)
                shortsInterestDao.purgeLowInterests(0.1f)
            }
        } catch (e: Exception) {
            PTLog.w(TAG, "Failed to apply session decay to Shorts interests: ${e.message}")
        }

        // 1. Seed channel /shorts tabs from user subscriptions (shuffled for fresh openers)
        channelCursors.clear()
        try {
            val subscriptions = libraryRepository.getSubscriptions().first().shuffled()
            subscriptions.take(15).forEach { sub ->
                val url = if (sub.channelId.startsWith("http")) {
                    sub.channelId
                } else {
                    Constants.YouTube.CHANNEL_URL_PREFIX + sub.channelId
                }
                channelCursors.add(
                    ChannelCursor(
                        channelUrl = url,
                        channelName = sub.name,
                        avatarUrl = sub.thumbnailUrl
                    )
                )
            }
        } catch (e: Exception) {
            PTLog.w(TAG, "Failed to seed subscription Shorts cursors: ${e.message}")
        }

        // 2. Seed Shorts-learned interest queries with weighted sampling (varied every app open)
        queryCursors.clear()
        val personalizedQueries = mutableListOf<String>()
        try {
            val now = System.currentTimeMillis()
            val shortsInterests = shortsInterestDao.getTopInterests(24)
                .mapNotNull { entry ->
                    val kw = entry.keyword.trim()
                    if (kw.length < 2 || kw.lowercase() in SHORTS_NOISE_TOKENS) return@mapNotNull null
                    val decayed = timeDecayedWeight(entry.weight, entry.lastUpdated, now)
                    if (decayed < 0.35f) return@mapNotNull null
                    kw to ln(1f + decayed).coerceAtLeast(0.1f)
                }

            val sampledInterests = weightedSampleWithoutReplacement(shortsInterests, maxCount = 10)
            sampledInterests.forEach { kw ->
                personalizedQueries.add("$kw #shorts")
            }

            // Cold-start fallback ONLY when user has fewer than 3 Shorts-specific interests yet
            // (read-only bootstrap; Shorts NEVER writes back to normal user_interests)
            if (personalizedQueries.size < 3) {
                val generalInterests = libraryRepository.getTopInterests(8)
                generalInterests.shuffled().take(4).forEach { interest ->
                    val kw = interest.keyword.trim()
                    if (kw.length >= 2 && kw.lowercase() !in SHORTS_NOISE_TOKENS) {
                        personalizedQueries.add("$kw #shorts")
                    }
                }
            }
        } catch (e: Exception) {
            PTLog.w(TAG, "Failed to read Shorts interests for seeding: ${e.message}")
        }

        val personalizedDistinct = personalizedQueries.distinctBy { it.lowercase() }
        val curatedShuffled = CURATED_SHORTS_TOPICS.shuffled()
            .filterNot { curated -> personalizedDistinct.any { it.equals(curated, ignoreCase = true) } }

        // Smooth 2:1 blend (2 personalized : 1 fresh discovery) for YouTube-like variety
        var pIdx = 0
        var cIdx = 0
        while (pIdx < personalizedDistinct.size || cIdx < curatedShuffled.size) {
            repeat(2) {
                if (pIdx < personalizedDistinct.size) {
                    queryCursors.add(
                        QueryCursor(
                            query = personalizedDistinct[pIdx++],
                            sort = SearchSort.RELEVANCE,
                            isPersonalized = true
                        )
                    )
                }
            }
            if (cIdx < curatedShuffled.size) {
                queryCursors.add(
                    QueryCursor(
                        query = curatedShuffled[cIdx++],
                        sort = SearchSort.RELEVANCE,
                        isPersonalized = false
                    )
                )
            }
        }

        nextQueryIndex = 0
        nextChannelIndex = 0
        isInitializedForSession = true
    }

    private fun timeDecayedWeight(weight: Float, lastUpdatedMs: Long, nowMs: Long): Float {
        if (weight <= 0f) return 0f
        val ageDays = ((nowMs - lastUpdatedMs).coerceAtLeast(0L)).toFloat() / (1000f * 60f * 60f * 24f)
        val decay = 0.5f.pow(ageDays / INTEREST_HALF_LIFE_DAYS).coerceIn(0.15f, 1f)
        return weight * decay
    }

    private fun weightedSampleWithoutReplacement(
        weightedItems: List<Pair<String, Float>>,
        maxCount: Int = 10
    ): List<String> {
        if (weightedItems.isEmpty() || maxCount <= 0) return emptyList()
        val pool = weightedItems.toMutableList()
        val chosen = ArrayList<String>(minOf(maxCount, pool.size))
        while (chosen.size < maxCount && pool.isNotEmpty()) {
            val totalWeight = pool.sumOf { it.second.toDouble().coerceAtLeast(0.01) }
            var roll = Random.nextDouble(totalWeight)
            var pickedIndex = pool.lastIndex
            for (i in pool.indices) {
                roll -= pool[i].second.toDouble().coerceAtLeast(0.01)
                if (roll <= 0.0) {
                    pickedIndex = i
                    break
                }
            }
            chosen.add(pool.removeAt(pickedIndex).first)
        }
        return chosen
    }

    private suspend fun resolveInitialShortItem(videoId: String): VideoItem {
        return try {
            val bundle = videoRepository.getStreamBundle(videoId, forceRefresh = false)
            ingestRelatedShorts(bundle.relatedVideos)
            VideoItem(
                id = videoId,
                title = bundle.title,
                thumbnailUrl = bundle.thumbnailUrl ?: VideoUtils.getHighResThumbnail(videoId),
                uploaderName = bundle.uploaderName,
                uploaderUrl = bundle.uploaderUrl,
                uploaderThumbnailUrl = bundle.uploaderThumbnailUrl,
                viewCount = bundle.viewCount,
                subscriberCount = bundle.uploaderSubscriberCount,
                uploadDate = bundle.uploadDate,
                duration = 0L,
                isShort = true
            )
        } catch (e: Exception) {
            PTLog.w(TAG, "Could not pre-resolve initial Short $videoId: ${e.message}")
            VideoItem(
                id = videoId,
                title = "Loading...",
                thumbnailUrl = VideoUtils.getHighResThumbnail(videoId),
                uploaderName = "",
                uploaderUrl = null,
                viewCount = 0L,
                uploadDate = null,
                duration = 0L,
                isShort = true
            )
        }
    }

    private suspend fun fetchFreshBatchLocked(
        targetCount: Int,
        minFastEmitCount: Int = targetCount
    ): List<VideoItem> {
        val blacklistedIds = try {
            libraryRepository.getBlacklistStatic().map { it.id }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        val isBlockAiEnabled = try {
            preferencesManager.isBlockAiContentEnabled.first()
        } catch (_: Exception) {
            false
        }
        val shortsProfile = loadShortsInterestProfile()
        val subscribedChannelSet = try {
            libraryRepository.getSubscriptions().first()
                .flatMap { listOfNotNull(it.channelId.lowercase(), it.name.lowercase().takeIf { n -> n.isNotBlank() }) }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
        val dislikedCreatorsSnapshot = synchronized(sessionDislikedCreators) {
            sessionDislikedCreators.toSet()
        }

        val priorityFresh = mutableListOf<VideoItem>()
        val collectedFresh = mutableListOf<VideoItem>()
        val collectedIds = HashSet<String>()
        val softFallbackShortDuration = mutableListOf<VideoItem>()
        val softFallbackWatched = mutableListOf<VideoItem>()

        fun acceptCandidates(
            candidates: List<VideoItem>,
            strictShortCheck: Boolean,
            fromLikedPriority: Boolean = false
        ) {
            for (raw in candidates) {
                val id = raw.id
                if (id.isBlank() || id in seenVideoIds || id in collectedIds) continue
                if (isBlacklisted(raw, blacklistedIds)) continue
                if (uploaderKey(raw) in dislikedCreatorsSnapshot) continue
                if (isBlockAiEnabled && AiContentDetector.isAiContent(raw)) continue

                val isStrictValid = isValidShortCandidate(raw, strict = strictShortCheck)
                if (!isStrictValid) {
                    // Keep short-duration (<= 65s) non-tagged clips only as a sparse-supply fallback
                    if (strictShortCheck && isShortDurationFallback(raw)) {
                        val normalized = raw.copy(isShort = true)
                        if (id !in recentShortsHistoryIds &&
                            softFallbackShortDuration.size < targetCount &&
                            softFallbackShortDuration.none { it.id == id }
                        ) {
                            softFallbackShortDuration.add(normalized)
                        }
                    }
                    continue
                }

                val normalized = raw.copy(isShort = true)
                if (id in recentShortsHistoryIds) {
                    if (softFallbackWatched.size < targetCount && softFallbackWatched.none { it.id == id }) {
                        softFallbackWatched.add(normalized)
                    }
                    continue
                }

                collectedIds.add(id)
                if (fromLikedPriority) {
                    priorityFresh.add(normalized)
                } else {
                    collectedFresh.add(normalized)
                }
            }
        }

        // Wave loop: smoothly blend bounded liked-related, organic related, subscriptions, and queries.
        var wave = 0
        while (wave < MAX_WAVES_PER_LOAD && (priorityFresh.size + collectedFresh.size) < targetCount) {
            wave++

            // A1. Drain at most 2 items related to liked Shorts (never hijacks the batch)
            if (priorityFresh.size < MAX_PRIORITY_LIKED_PER_BATCH) {
                val fromLikedPriority = drainPriorityLikedQueue(MAX_PRIORITY_LIKED_PER_BATCH - priorityFresh.size)
                if (fromLikedPriority.isNotEmpty()) {
                    acceptCandidates(fromLikedPriority, strictShortCheck = true, fromLikedPriority = true)
                }
            }

            // A2. Drain up to 4 items from the general organic related-Shorts queue
            val fromRelated = drainRelatedQueue()
            if (fromRelated.isNotEmpty()) {
                acceptCandidates(fromRelated, strictShortCheck = true)
            }
            if ((priorityFresh.size + collectedFresh.size) >= targetCount) break

            // B. Pull in parallel from 1 channel /shorts tab + 2 topic queries
            val waveResults = coroutineScope {
                val tasks = mutableListOf<kotlinx.coroutines.Deferred<Pair<List<VideoItem>, Boolean>>>()

                val channelCursor = nextActiveChannelCursor()
                if (channelCursor != null) {
                    tasks.add(
                        async {
                            val items = fetchFromChannelCursor(channelCursor)
                            items to false // Channel /shorts tab items are guaranteed Shorts
                        }
                    )
                }

                repeat(2) {
                    val qCursor = nextActiveQueryCursor()
                    if (qCursor != null) {
                        tasks.add(
                            async {
                                val items = fetchFromQueryCursor(qCursor)
                                items to true
                            }
                        )
                    }
                }

                tasks.awaitAll()
            }

            val nonEmptyLists = waveResults.filter { it.first.isNotEmpty() }
            val maxSize = nonEmptyLists.maxOfOrNull { it.first.size } ?: 0
            for (i in 0 until maxSize) {
                for ((list, strict) in nonEmptyLists) {
                    if (i < list.size) {
                        acceptCandidates(listOf(list[i]), strictShortCheck = strict)
                    }
                }
            }

            // Fast first-Short startup: emit as soon as wave 1+ produces enough valid Shorts
            if ((priorityFresh.size + collectedFresh.size) >= minFastEmitCount) {
                break
            }

            if ((priorityFresh.size + collectedFresh.size) < targetCount && queryCursors.all { it.exhausted }) {
                expandDynamicTopicCursorsLocked(shortsProfile)
            }
        }

        // Sparse-supply fallbacks (still strictly NOT in seenVideoIds)
        if ((priorityFresh.size + collectedFresh.size) < minFastEmitCount && softFallbackShortDuration.isNotEmpty()) {
            for (item in softFallbackShortDuration) {
                if ((priorityFresh.size + collectedFresh.size) >= targetCount) break
                if (item.id !in seenVideoIds && item.id !in collectedIds) {
                    collectedIds.add(item.id)
                    collectedFresh.add(item)
                }
            }
        }
        if ((priorityFresh.size + collectedFresh.size) < 4 && softFallbackWatched.isNotEmpty()) {
            for (item in softFallbackWatched) {
                if (item.id !in seenVideoIds && item.id !in collectedIds) {
                    collectedIds.add(item.id)
                    collectedFresh.add(item)
                }
            }
        }

        // Smoothly rank and interleave personalized, organic, discovery, and liked-related candidates
        val rankedPool = rankCandidatesForShorts(
            priorityCandidates = priorityFresh,
            generalCandidates = collectedFresh,
            shortsProfile = shortsProfile,
            subscribedChannels = subscribedChannelSet,
            targetCount = targetCount
        )

        val diversified = diversifyByCreator(rankedPool, lastEmittedUploaderKey)
            .take(targetCount)

        // Commit emitted IDs permanently to the session ledger & update session creator saturation
        diversified.forEach { item ->
            seenVideoIds.add(item.id)
            val key = uploaderKey(item)
            if (key.isNotBlank()) {
                sessionCreatorCounts[key] = (sessionCreatorCounts[key] ?: 0) + 1
            }
        }
        if (diversified.isNotEmpty()) {
            lastEmittedUploaderKey = uploaderKey(diversified.last())
        }

        // Re-enqueue surplus unseen candidates so zero fetched work is wasted
        val allFresh = priorityFresh + collectedFresh
        if (allFresh.size > diversified.size) {
            val emittedSet = diversified.mapTo(HashSet()) { it.id }
            val surplus = allFresh.filter { it.id !in emittedSet }
            ingestRelatedShorts(surplus)
        }

        PTLog.d(
            TAG,
            "Emitted ${diversified.size} Shorts (priorityLiked=${priorityFresh.size}, profileSize=${shortsProfile.size}, seen=${seenVideoIds.size})"
        )
        return diversified
    }

    private suspend fun loadShortsInterestProfile(): Map<String, Float> {
        return try {
            val learned = shortsInterestDao.getTopInterests(30)
            if (learned.isEmpty()) return emptyMap()
            val now = System.currentTimeMillis()
            val profile = HashMap<String, Float>()
            for (entry in learned) {
                val decayed = timeDecayedWeight(entry.weight, entry.lastUpdated, now)
                if (decayed <= 0.1f) continue
                // Log-compress weights so no single topic can dominate cosine similarity
                val compressed = ln(1f + decayed)
                val lower = entry.keyword.lowercase().trim()
                if (lower.isNotBlank() && lower !in SHORTS_NOISE_TOKENS) {
                    profile[lower] = maxOf(profile[lower] ?: 0f, compressed)
                }
                val tokens = NeuroTokenizer.tokenize(sanitizeTextForShortsTopics(entry.keyword))
                tokens.forEach { (tok, tf) ->
                    if (tok !in SHORTS_NOISE_TOKENS) {
                        val contribution = compressed * tf
                        profile[tok] = maxOf(profile[tok] ?: 0f, contribution)
                    }
                }
            }
            profile
        } catch (e: Exception) {
            PTLog.w(TAG, "Failed to load Shorts interest profile: ${e.message}")
            emptyMap()
        }
    }

    private fun rankCandidatesForShorts(
        priorityCandidates: List<VideoItem>,
        generalCandidates: List<VideoItem>,
        shortsProfile: Map<String, Float>,
        subscribedChannels: Set<String>,
        targetCount: Int
    ): List<VideoItem> {
        val cappedPriority = priorityCandidates.take(MAX_PRIORITY_LIKED_PER_BATCH)
        if (generalCandidates.isEmpty()) return cappedPriority

        val blendedGeneral = if (shortsProfile.isEmpty() || generalCandidates.size <= 2) {
            generalCandidates.shuffled()
        } else {
            val calendar = Calendar.getInstance()
            val hourOfDay = calendar.get(Calendar.HOUR_OF_DAY)
            val isWeekend = calendar.get(Calendar.DAY_OF_WEEK).let {
                it == Calendar.SATURDAY || it == Calendar.SUNDAY
            }

            val scoredGeneral = generalCandidates.map { video ->
                val cleanText = sanitizeTextForShortsTopics("${video.title} ${video.uploaderName}")
                val candidateVector = NeuroTokenizer.tokenize(cleanText)
                val uploadTs = video.rawUploadDate ?: System.currentTimeMillis()
                val key = uploaderKey(video)
                val isSub = (video.uploaderUrl?.lowercase() in subscribedChannels) ||
                    (video.uploaderName.lowercase() in subscribedChannels)

                val score = NeuroScoring.calculateScore(
                    candidateVector = candidateVector,
                    userProfile = shortsProfile,
                    uploadTimestamp = uploadTs,
                    channelId = key,
                    recentChannelCounts = sessionCreatorCounts,
                    isSubscription = isSub,
                    hourOfDay = hourOfDay,
                    isWeekend = isWeekend
                )
                // Add slight jitter so similarly-scored videos rotate organically across sessions
                val jitter = (Random.nextFloat() - 0.5f) * 0.12f
                video to (score + jitter)
            }.sortedByDescending { it.second }.map { it.first }

            // Smooth YouTube-style blend: ~50% personalized, ~25% mid-tier/related, ~25% fresh discovery,
            // evenly interleaved rather than dumping all personalized first and discovery last.
            val total = scoredGeneral.size
            val topCutoff = ((total * 0.50f).toInt()).coerceAtLeast(1)
            val midCutoff = ((total * 0.75f).toInt()).coerceAtLeast(topCutoff)

            val topTier = ArrayDeque(scoredGeneral.subList(0, topCutoff))
            val midTier = ArrayDeque(scoredGeneral.subList(topCutoff, midCutoff).shuffled())
            val discoveryTier = ArrayDeque(scoredGeneral.subList(midCutoff, total).shuffled())

            val interleaved = ArrayList<VideoItem>(total)
            // Pattern: P, M, P, D, P, M, P, D ...
            var step = 0
            while (topTier.isNotEmpty() || midTier.isNotEmpty() || discoveryTier.isNotEmpty()) {
                val next = when (step % 4) {
                    0, 2 -> topTier.removeFirstOrNull()
                        ?: midTier.removeFirstOrNull()
                        ?: discoveryTier.removeFirstOrNull()
                    1 -> midTier.removeFirstOrNull()
                        ?: discoveryTier.removeFirstOrNull()
                        ?: topTier.removeFirstOrNull()
                    else -> discoveryTier.removeFirstOrNull()
                        ?: midTier.removeFirstOrNull()
                        ?: topTier.removeFirstOrNull()
                }
                if (next != null) interleaved.add(next)
                step++
            }
            interleaved
        }

        // Weave the 1-2 liked-priority Shorts organically into middle slots instead of slots 0..1
        if (cappedPriority.isEmpty()) return blendedGeneral
        val result = blendedGeneral.toMutableList()
        val insertPositions = listOf(2, 7)
        cappedPriority.forEachIndexed { idx, item ->
            val pos = insertPositions.getOrElse(idx) { result.size }.coerceIn(0, result.size)
            result.add(pos, item)
        }
        return result.take(maxOf(targetCount, result.size))
    }

    private fun drainPriorityLikedQueue(maxItems: Int = MAX_PRIORITY_LIKED_PER_BATCH): List<VideoItem> {
        val out = mutableListOf<VideoItem>()
        synchronized(queuedRelatedIds) {
            while (out.size < maxItems) {
                val item = priorityLikedQueue.pollFirst() ?: break
                if (item.id !in seenVideoIds) {
                    out.add(item)
                }
            }
        }
        return out
    }

    private fun drainRelatedQueue(): List<VideoItem> {
        val out = mutableListOf<VideoItem>()
        synchronized(queuedRelatedIds) {
            while (out.size < 4) {
                val item = relatedShortsQueue.pollFirst() ?: break
                if (item.id !in seenVideoIds) {
                    out.add(item)
                }
            }
        }
        return out
    }

    private fun nextActiveChannelCursor(): ChannelCursor? {
        if (channelCursors.isEmpty()) return null
        val total = channelCursors.size
        for (i in 0 until total) {
            val idx = (nextChannelIndex + i) % total
            val cursor = channelCursors[idx]
            if (!cursor.exhausted) {
                nextChannelIndex = (idx + 1) % total
                return cursor
            }
        }
        return null
    }

    private fun nextActiveQueryCursor(): QueryCursor? {
        if (queryCursors.isEmpty()) return null
        val total = queryCursors.size
        for (i in 0 until total) {
            val idx = (nextQueryIndex + i) % total
            val cursor = queryCursors[idx]
            if (!cursor.exhausted) {
                nextQueryIndex = (idx + 1) % total
                return cursor
            }
        }
        return null
    }

    private suspend fun fetchFromChannelCursor(cursor: ChannelCursor): List<VideoItem> {
        return try {
            val pageResult = if (!cursor.hasStarted) {
                cursor.hasStarted = true
                fetchChannelShortsTab(cursor.channelUrl, null, cursor.avatarUrl)
            } else {
                val page = cursor.nextPage
                if (page == null) {
                    cursor.exhausted = true
                    return emptyList()
                }
                fetchChannelShortsTab(cursor.channelUrl, page, cursor.avatarUrl)
            }

            cursor.nextPage = pageResult.nextPage
            if (pageResult.nextPage == null || pageResult.items.isEmpty()) {
                cursor.exhausted = true
            }
            pageResult.items
        } catch (e: Exception) {
            PTLog.w(TAG, "Channel Shorts tab unavailable for ${cursor.channelName}: ${e.message}")
            cursor.exhausted = true
            emptyList()
        }
    }

    private suspend fun fetchFromQueryCursor(cursor: QueryCursor): List<VideoItem> {
        return try {
            val pageResult = if (!cursor.hasStarted) {
                cursor.hasStarted = true
                searchShortsCandidates(
                    query = cursor.query,
                    sort = cursor.sort,
                    uploadDate = UploadDateFilter.ALL,
                    page = null
                )
            } else {
                val page = cursor.nextPage
                if (page == null || cursor.pagesFetched >= 4) {
                    cursor.exhausted = true
                    return emptyList()
                }
                searchShortsCandidates(
                    query = cursor.query,
                    sort = cursor.sort,
                    uploadDate = UploadDateFilter.ALL,
                    page = page
                )
            }

            cursor.pagesFetched++
            cursor.nextPage = pageResult.nextPage
            if (pageResult.nextPage == null || pageResult.items.isEmpty() || cursor.pagesFetched >= 4) {
                cursor.exhausted = true
            }

            pageResult.items
        } catch (e: Exception) {
            PTLog.w(TAG, "Search Shorts failed for '${cursor.query}': ${e.message}")
            cursor.exhausted = true
            emptyList()
        }
    }

    /**
     * Searches for Shorts candidates via dedicated InnerTube `/youtubei/v1/search` shelf & filter
     * parsing first, falling back gracefully to [SearchRepository] if needed.
     */
    protected open suspend fun searchShortsCandidates(
        query: String,
        sort: SearchSort = SearchSort.RELEVANCE,
        uploadDate: UploadDateFilter = UploadDateFilter.ALL,
        page: Page? = null
    ): PaginatedList<VideoItem> {
        val canUseInnerTube = page == null || page.url.contains("youtubei/v1/search")
        if (canUseInnerTube) {
            try {
                val direct = shortsSearchHelper.searchShorts(
                    query = query,
                    sort = sort,
                    uploadDate = uploadDate,
                    page = page
                )
                if (direct.items.isNotEmpty()) {
                    return direct
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Direct InnerTube Shorts search fallback for '$query': ${e.message}")
            }
        }

        if (page != null && page.url.contains("youtubei/v1/search")) {
            return PaginatedList(emptyList(), null)
        }
        val fallback = if (page == null) {
            searchRepository.search(
                query = query,
                sort = sort,
                uploadDate = uploadDate,
                duration = DurationFilter.SHORT
            )
        } else {
            searchRepository.fetchNextPage(
                query = query,
                sort = sort,
                uploadDate = uploadDate,
                duration = DurationFilter.SHORT,
                page = page
            )
        }
        return PaginatedList(
            items = fallback.items.filterIsInstance<SearchItem.Video>().map { it.video },
            nextPage = fallback.nextPage
        )
    }

    private fun expandDynamicTopicCursorsLocked(shortsProfile: Map<String, Float>) {
        dynamicExpansionCounter++
        val suffixes = listOf("2026 #shorts", "today #shorts", "best #shorts", "new #shorts", "moments #shorts")
        val suffix = suffixes[(dynamicExpansionCounter - 1) % suffixes.size]
        val learnedSeedWords = shortsProfile.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .filter { it.length >= 3 && it !in SHORTS_NOISE_TOKENS }
            .take(5)
        val fallbackWords = listOf(
            "funny", "tech", "science", "nature", "sports", "food",
            "music", "gaming", "travel", "animals", "art", "facts"
        ).shuffled()
        val combinedWords = (learnedSeedWords + fallbackWords).distinct().take(12)
        val sort = if (dynamicExpansionCounter % 2 == 1) SearchSort.UPLOAD_DATE else SearchSort.VIEW_COUNT
        combinedWords.forEach { word ->
            queryCursors.add(
                QueryCursor(
                    query = "$word $suffix",
                    sort = sort,
                    isPersonalized = word in learnedSeedWords
                )
            )
        }
    }

    /**
     * Fetches a channel's dedicated `/shorts` tab using NewPipeExtractor.
     * Protected open so unit tests can override without hitting live YouTube endpoints.
     */
    protected open suspend fun fetchChannelShortsTab(
        channelUrl: String,
        page: Page?,
        fallbackAvatarUrl: String?
    ): PaginatedList<VideoItem> {
        initializer.ensureInitialized()
        return withContext(Dispatchers.IO) {
            val cleanBase = channelUrl.trimEnd('/')
            val shortsUrl = if (cleanBase.endsWith("/shorts")) cleanBase else "$cleanBase/shorts"
            val handler = ServiceList.YouTube.channelTabLHFactory.fromUrl(shortsUrl)
            val extractor = ServiceList.YouTube.getChannelTabExtractor(handler)
            val infoPage = if (page == null) {
                extractor.fetchPage()
                extractor.initialPage
            } else {
                extractor.getPage(page)
            }
            val items = infoPage.items
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { item ->
                    val vId = VideoUtils.extractVideoId(item.url)
                    if (vId.isBlank()) return@mapNotNull null
                    val streamType = item.streamType
                    val isLive = streamType == StreamType.LIVE_STREAM ||
                        streamType == StreamType.AUDIO_LIVE_STREAM ||
                        streamType?.name == "LIVE"
                    if (isLive) return@mapNotNull null
                    VideoItem(
                        id = vId,
                        title = item.name ?: "Short",
                        thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url?.takeIf { it.isNotBlank() }
                            ?: VideoUtils.getShortVerticalThumbnailUrl(vId),
                        uploaderName = item.uploaderName ?: "",
                        uploaderUrl = item.uploaderUrl ?: cleanBase,
                        uploaderThumbnailUrl = item.uploaderAvatars.firstOrNull()?.url ?: fallbackAvatarUrl,
                        viewCount = item.viewCount,
                        subscriberCount = null,
                        uploadDate = item.textualUploadDate
                            ?: item.uploadDate?.offsetDateTime()?.toLocalDate()?.toString()
                            ?: "",
                        rawUploadDate = item.uploadDate?.instant?.toEpochMilli(),
                        duration = item.duration,
                        isShort = true,
                        isLive = false
                    )
                }
            PaginatedList(items, if (infoPage.hasNextPage()) infoPage.nextPage else null)
        }
    }

    internal fun isValidShortCandidate(video: VideoItem, strict: Boolean): Boolean {
        if (video.id.length != 11) return false
        if (video.isLive) return false
        if (video.duration > MAX_SHORT_DURATION_SECONDS) return false
        if (video.duration == 0L) return false
        if (video.duration < 0L) {
            // YouTube `shortsLockupViewModel` / `reelItemRenderer` items omit duration (-1L)
            // while setting `isShort = true` (or come from a channel's dedicated `/shorts` tab where `strict = false`).
            return !strict || VideoUtils.isShort(video)
        }
        if (!strict) return true

        // Strict Short check: genuine Short metadata, /shorts/ URL, or explicit #shorts tag
        return VideoUtils.isShort(video)
    }

    private fun isShortDurationFallback(video: VideoItem): Boolean {
        if (video.id.length != 11 || video.isLive) return false
        return video.duration in 1L..65L
    }

    private fun isBlacklisted(video: VideoItem, blacklistedIds: Set<String>): Boolean {
        if (blacklistedIds.isEmpty()) return false
        if (video.id in blacklistedIds) return true
        if (video.uploaderName in blacklistedIds) return true
        if (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds) return true
        return false
    }

    private fun uploaderKey(video: VideoItem): String {
        return (video.uploaderUrl?.takeIf { it.isNotBlank() } ?: video.uploaderName).lowercase()
    }

    private fun titleTopicTokens(video: VideoItem): Set<String> {
        return NeuroTokenizer.tokenize(sanitizeTextForShortsTopics(video.title)).keys
    }

    private fun hasHighTopicOverlap(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val intersection = a.count { it in b }
        val minSize = minOf(a.size, b.size)
        return intersection.toFloat() / minSize.toFloat() >= 0.5f
    }

    /**
     * Reorders candidates to enforce smooth pacing:
     * 1. Avoids consecutive Shorts from the same known creator.
     * 2. Caps any single known creator to at most [MAX_CREATOR_PER_BATCH] appearances when alternatives exist.
     * 3. Softly spaces out consecutive Shorts with high topic overlap (including anonymous shelf items).
     */
    internal fun diversifyByCreator(
        candidates: List<VideoItem>,
        previousUploaderKey: String?
    ): List<VideoItem> {
        if (candidates.size <= 1) return candidates
        val remaining = candidates.toMutableList()
        val tokenCache = candidates.associate { it.id to titleTopicTokens(it) }
        val batchCreatorCounts = HashMap<String, Int>()
        val ordered = ArrayList<VideoItem>(candidates.size)
        var lastKey = previousUploaderKey
        var lastTokens: Set<String> = emptySet()

        while (remaining.isNotEmpty()) {
            // Tier 1: different creator (or blank shelf uploader) + under batch creator cap + distinct topic
            val tier1Idx = remaining.indexOfFirst { item ->
                val key = uploaderKey(item)
                val sameKnownCreator = key.isNotBlank() && key == lastKey
                !sameKnownCreator &&
                    (key.isBlank() || (batchCreatorCounts[key] ?: 0) < MAX_CREATOR_PER_BATCH) &&
                    !hasHighTopicOverlap(lastTokens, tokenCache[item.id].orEmpty())
            }
            // Tier 2: different creator + under batch creator cap
            val tier2Idx = if (tier1Idx != -1) tier1Idx else remaining.indexOfFirst { item ->
                val key = uploaderKey(item)
                val sameKnownCreator = key.isNotBlank() && key == lastKey
                !sameKnownCreator &&
                    (key.isBlank() || (batchCreatorCounts[key] ?: 0) < MAX_CREATOR_PER_BATCH)
            }
            // Tier 3: different creator (relax cap when candidate pool is small)
            val tier3Idx = if (tier2Idx != -1) tier2Idx else remaining.indexOfFirst { item ->
                val key = uploaderKey(item)
                key.isBlank() || key != lastKey
            }
            val nextIdx = if (tier3Idx != -1) tier3Idx else 0

            val chosen = remaining.removeAt(nextIdx)
            ordered.add(chosen)
            val chosenKey = uploaderKey(chosen)
            if (chosenKey.isNotBlank()) {
                batchCreatorCounts[chosenKey] = (batchCreatorCounts[chosenKey] ?: 0) + 1
            }
            lastKey = chosenKey
            lastTokens = tokenCache[chosen.id].orEmpty()
        }
        return ordered
    }
}
