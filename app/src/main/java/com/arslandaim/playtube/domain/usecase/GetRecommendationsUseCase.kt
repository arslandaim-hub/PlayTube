/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.ChannelAffinityEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.RelatedGraphEntity
import com.arslandaim.playtube.data.network.ChannelRssParser
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.recommendation.CanonicalTopic
import com.arslandaim.playtube.domain.recommendation.NeuroDiscovery
import com.arslandaim.playtube.domain.recommendation.NeuroScoring
import com.arslandaim.playtube.domain.recommendation.TopicClassifier
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.AiContentDetector
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GetRecommendationsUseCase @Inject constructor(
    private val searchRepository: SearchRepository,
    private val videoRepository: VideoRepository,
    private val libraryRepository: LibraryRepository,
    private val preferencesManager: PreferencesManager,
    private val channelRssParser: ChannelRssParser
) {
    companion object {
        private const val CACHE_DURATION_MS = 5 * 60 * 1000L // 5 minutes
        private const val MAX_RSS_CHANNELS = 6
        private const val MAX_LIVE_RELATED_SEEDS = 2
        private const val MIN_LOCAL_GRAPH_CANDIDATES = 18
        private const val MAX_CREATOR_IN_TOP_24 = 2
        private const val MAX_CREATOR_OVERALL = 3
        private const val FINAL_FEED_LIMIT = 60
        internal const val SOURCE_TIMEOUT_MS = 2_500L
    }

    private enum class CandidateSource {
        CO_WATCH_GRAPH,
        CREATOR_UPLOAD,
        TOPIC_DISCOVERY,
        TRENDING_FALLBACK
    }

    private data class CandidateBundle(
        val video: VideoItem,
        val source: CandidateSource,
        val graphSeedCount: Int = 0,
        val graphTotalWeight: Float = 0f,
        val graphLatestTimestamp: Long = 0L,
        val inferredTopic: String? = null,
        val isDiscovery: Boolean = false
    )

    @Volatile
    private var cachedRecommendations: List<VideoItem>? = null

    @Volatile
    private var lastFetchTime = 0L

    fun invalidateCache() {
        cachedRecommendations = null
        lastFetchTime = 0L
    }

    suspend operator fun invoke(forceRefresh: Boolean = false): Result<List<VideoItem>> = coroutineScope {
        val cached = cachedRecommendations
        if (!forceRefresh && cached != null && (System.currentTimeMillis() - lastFetchTime < CACHE_DURATION_MS)) {
            return@coroutineScope Result.success(cached)
        }

        try {
            // Ensure legacy keyword-based profiles are migrated cleanly into CanonicalTopic entries
            libraryRepository.normalizeLegacyInterestsIfNeeded()

            // 1. Load all local behavioral signals concurrently
            val topInterestsDeferred = async { libraryRepository.getTopInterests(26) }
            val subscriptionsDeferred = async { libraryRepository.getSubscriptions().first() }
            val watchHistoryDeferred = async { libraryRepository.getRecentHistory(100) }
            val favoritesDeferred = async { libraryRepository.getFavorites().first() }
            val graphEdgesDeferred = async { libraryRepository.getRecentRelatedGraphEdges(300) }
            val channelAffinitiesDeferred = async { libraryRepository.getAllChannelAffinitiesStatic() }
            val blacklistDeferred = async { libraryRepository.getBlacklistStatic() }
            val blockAiDeferred = async { preferencesManager.isBlockAiContentEnabled.first() }

            val topInterests = topInterestsDeferred.await()
            val subscriptions = subscriptionsDeferred.await()
            val watchHistory = watchHistoryDeferred.await()
            val favorites = favoritesDeferred.await()
            val localGraphEdges = graphEdgesDeferred.await()
            val channelAffinities = channelAffinitiesDeferred.await()
            val blacklistedIds = blacklistDeferred.await().map { it.id }.toSet()
            val isBlockAiEnabled = blockAiDeferred.await()

            val watchedIds = watchHistory.map { it.videoId }.toSet()

            // Index channel affinities by both normalized UC channelId and lowercase channel name
            val affinityById = mutableMapOf<String, ChannelAffinityEntity>()
            val affinityByName = mutableMapOf<String, ChannelAffinityEntity>()
            for (entity in channelAffinities) {
                entity.channelId?.let { affinityById[it] = entity }
                affinityByName[entity.channelName.lowercase(Locale.ROOT)] = entity
            }
            val suppressedChannelNames = channelAffinities
                .filter { it.dismissCount >= 3 && it.affinityScore <= -4f }
                .map { it.channelName.lowercase(Locale.ROOT) }
                .toSet()

            fun isAllowed(video: VideoItem): Boolean {
                if (video.id.isBlank()) return false
                if (video.id in watchedIds) return false
                if (video.id in blacklistedIds) return false
                if (video.uploaderName in blacklistedIds) return false
                if (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds) return false
                if (video.uploaderName.lowercase(Locale.ROOT) in suppressedChannelNames) return false
                if (isBlockAiEnabled && AiContentDetector.isAiContent(video)) return false
                if (VideoUtils.isShort(video)) return false
                return true
            }

            // 2. Source A: Aggregate local co-watch collaborative-filtering graph (zero network latency)
            val localGraphCandidates = aggregateLocalGraphCandidates(localGraphEdges, ::isAllowed)

            // 3. Source B: Select real channel IDs for RSS upload fetching (top affinity creators + subscriptions)
            val affinityChannelIds = channelAffinities
                .asSequence()
                .filter { it.affinityScore > 0f && !it.channelId.isNullOrBlank() }
                .sortedByDescending { it.affinityScore }
                .mapNotNull { extractUcChannelId(it.channelId) }
                .take(3)
                .toList()

            val subChannelIds = subscriptions
                .asSequence()
                .mapNotNull { extractUcChannelId(it.channelId) }
                .filterNot { it in affinityChannelIds }
                .toList()
                .shuffled()
                .take((MAX_RSS_CHANNELS - affinityChannelIds.size).coerceAtLeast(0))

            val rssTargetChannelIds = (affinityChannelIds + subChannelIds).distinct().take(MAX_RSS_CHANNELS)

            // 4. Live Related-Graph Backfill (only when local graph is sparse and user has watch/favorite seeds)
            val liveRelatedSeeds = if (localGraphCandidates.size < MIN_LOCAL_GRAPH_CANDIDATES) {
                val recentFavoriteIds = favorites.sortedByDescending { it.timestamp }.take(2).map { it.videoId }
                val recentHistoryIds = watchHistory.take(3).map { it.videoId }
                (recentFavoriteIds + recentHistoryIds).distinct().take(MAX_LIVE_RELATED_SEEDS)
            } else {
                emptyList()
            }

            // 5. Source C: Curated Canonical-Topic Discovery (never searches scraped title keywords!)
            //    Used for cold-start users or bounded serendipity exploration.
            val canonicalTopInterests = topInterests.mapNotNull { entry ->
                CanonicalTopic.fromDisplayName(entry.keyword)?.let { it to entry.weight }
            }
            val canonicalNames = canonicalTopInterests.map { it.first.displayName }
            val isColdStart = localGraphCandidates.size < 10 && rssTargetChannelIds.isEmpty()
            val shouldExplore = NeuroDiscovery.shouldExplore()

            val discoveryTargets: List<Pair<CanonicalTopic, Boolean>> = when {
                isColdStart && canonicalTopInterests.isNotEmpty() -> {
                    // Cold-start with onboarding or explicitly added canonical topics
                    canonicalTopInterests.take(3).map { it.first to false }
                }
                isColdStart -> {
                    // Brand-new user with zero signals
                    listOf(
                        CanonicalTopic.AI_TECH,
                        CanonicalTopic.SCIENCE_SPACE,
                        CanonicalTopic.GAMING,
                        CanonicalTopic.MUSIC,
                        CanonicalTopic.HISTORY_DOCS
                    ).shuffled().take(2).map { it to true }
                }
                shouldExplore && canonicalNames.isNotEmpty() -> {
                    // 1 serendipitous adjacent canonical topic
                    NeuroDiscovery.getDiscoverySeeds(canonicalNames)
                        .mapNotNull { CanonicalTopic.fromDisplayName(it) }
                        .take(1)
                        .map { it to true }
                }
                localGraphCandidates.size < 8 && canonicalTopInterests.isNotEmpty() -> {
                    // Supplement thin graph using the user's top canonical topic
                    canonicalTopInterests.take(1).map { it.first to false }
                }
                else -> emptyList()
            }

            // 6. Execute ALL network fetches concurrently in ONE parallel wave with strict timeouts
            val rssDeferreds = rssTargetChannelIds.map { channelId ->
                async {
                    withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                        try {
                            channelRssParser.fetchChannelFeed(channelId)
                                .take(5)
                                .map { video ->
                                    CandidateBundle(
                                        video = video,
                                        source = CandidateSource.CREATOR_UPLOAD
                                    )
                                }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }.orEmpty()
                }
            }

            val liveRelatedDeferreds = liveRelatedSeeds.map { seedVideoId ->
                async {
                    withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                        try {
                            val bundle = videoRepository.getStreamBundle(seedVideoId)
                            val seedTopic = TopicClassifier.classifyVideo(
                                category = bundle.category,
                                tags = bundle.tags,
                                title = bundle.title,
                                maxTopics = 1
                            ).firstOrNull()?.first?.displayName
                            val now = System.currentTimeMillis()

                            // Persist discovered related edges into local graph for instant future startups
                            val edgesToCache = bundle.relatedVideos
                                .asSequence()
                                .filter { it.id.isNotBlank() && it.id != seedVideoId && !VideoUtils.isShort(it) }
                                .distinctBy { it.id }
                                .take(12)
                                .map { rel ->
                                    RelatedGraphEntity(
                                        edgeKey = "${seedVideoId}_${rel.id}",
                                        sourceVideoId = seedVideoId,
                                        candidateVideoId = rel.id,
                                        title = rel.title,
                                        thumbnailUrl = rel.thumbnailUrl,
                                        uploaderName = rel.uploaderName,
                                        uploaderUrl = rel.uploaderUrl,
                                        uploaderThumbnailUrl = rel.uploaderThumbnailUrl,
                                        viewCount = rel.viewCount,
                                        uploadDate = rel.uploadDate,
                                        duration = rel.duration,
                                        inferredTopic = seedTopic,
                                        edgeWeight = 1.15f,
                                        timestamp = now
                                    )
                                }
                                .toList()
                            if (edgesToCache.isNotEmpty()) {
                                runCatching { libraryRepository.saveRelatedGraphEdges(edgesToCache) }
                            }

                            bundle.relatedVideos.map { rel ->
                                CandidateBundle(
                                    video = rel,
                                    source = CandidateSource.CO_WATCH_GRAPH,
                                    graphSeedCount = 1,
                                    graphTotalWeight = 1.15f,
                                    graphLatestTimestamp = now,
                                    inferredTopic = seedTopic
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }.orEmpty()
                }
            }

            val discoveryDeferreds = discoveryTargets.map { (topic, isSerendipity) ->
                async {
                    val query = topic.discoveryQueries.randomOrNull() ?: topic.displayName
                    withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                        try {
                            searchRepository.search(query).items
                                .filterIsInstance<SearchItem.Video>()
                                .take(10)
                                .map { item ->
                                    CandidateBundle(
                                        video = item.video,
                                        source = CandidateSource.TOPIC_DISCOVERY,
                                        inferredTopic = topic.displayName,
                                        isDiscovery = isSerendipity
                                    )
                                }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }.orEmpty()
                }
            }

            val networkBundles = (rssDeferreds + liveRelatedDeferreds + discoveryDeferreds).awaitAll().flatten()

            // 7. Merge & Deduplicate Candidates (preserving strongest graph consensus + richest metadata)
            val mergedById = LinkedHashMap<String, CandidateBundle>()
            fun mergeBundle(bundle: CandidateBundle) {
                if (!isAllowed(bundle.video)) return
                val existing = mergedById[bundle.video.id]
                if (existing == null) {
                    mergedById[bundle.video.id] = bundle
                } else {
                    val preferredVideo = pickRicherVideoItem(existing.video, bundle.video)
                    val combinedSeedCount = existing.graphSeedCount + bundle.graphSeedCount
                    val combinedGraphWeight = existing.graphTotalWeight + bundle.graphTotalWeight
                    val latestTs = maxOf(existing.graphLatestTimestamp, bundle.graphLatestTimestamp)
                    val primarySource = if (combinedSeedCount > 0) CandidateSource.CO_WATCH_GRAPH else existing.source
                    mergedById[bundle.video.id] = existing.copy(
                        video = preferredVideo,
                        source = primarySource,
                        graphSeedCount = combinedSeedCount,
                        graphTotalWeight = combinedGraphWeight,
                        graphLatestTimestamp = latestTs,
                        inferredTopic = existing.inferredTopic ?: bundle.inferredTopic,
                        isDiscovery = existing.isDiscovery && bundle.isDiscovery
                    )
                }
            }

            localGraphCandidates.forEach(::mergeBundle)
            networkBundles.forEach(::mergeBundle)

            // 8. Source D: Trending fallback if pool is thin
            if (mergedById.size < 12) {
                val trendingFallback = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                    try {
                        videoRepository.getTrendingVideos().items
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }.orEmpty()
                trendingFallback.forEach { video ->
                    mergeBundle(
                        CandidateBundle(
                            video = video,
                            source = CandidateSource.TRENDING_FALLBACK
                        )
                    )
                }
            }

            if (mergedById.isEmpty()) {
                return@coroutineScope Result.success(emptyList())
            }

            // 9. Behavioral Multi-Signal Ranking (zero keyword-vector cosine matching)
            val maxTopicWeight = (canonicalTopInterests.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(1f)
            val normalizedTopicProfile: Map<String, Float> = canonicalTopInterests.associate { (topic, w) ->
                topic.displayName to (w / maxTopicWeight).coerceIn(0f, 1f)
            }
            val recentChannelCounts = watchHistory.groupingBy { it.uploaderName.lowercase(Locale.ROOT) }.eachCount()
            val subscribedIds = subscriptions.mapNotNull { extractUcChannelId(it.channelId) }.toSet()
            val subscribedNames = subscriptions.map { it.name.lowercase(Locale.ROOT) }.toSet()

            val watchedDurationsSec = watchHistory
                .map { it.durationMs / 1000L }
                .filter { it > 60L }
                .sorted()
            val preferredDurationSec = watchedDurationsSec.takeIf { it.isNotEmpty() }?.let {
                it[it.size / 2]
            }

            val nowMs = System.currentTimeMillis()
            val scored = mergedById.values.map { candidate ->
                val video = candidate.video
                val channelId = extractUcChannelId(video.uploaderUrl)
                val uploaderLower = video.uploaderName.lowercase(Locale.ROOT)
                val affinityEntity = (channelId?.let { affinityById[it] }) ?: affinityByName[uploaderLower]

                val isSub = (channelId != null && channelId in subscribedIds) || uploaderLower in subscribedNames
                val topicName = candidate.inferredTopic
                    ?: affinityEntity?.dominantTopic
                    ?: TopicClassifier.classifyVideo(title = video.title, maxTopics = 1).firstOrNull()?.first?.displayName
                val topicAffinity = topicName?.let { normalizedTopicProfile[it] } ?: 0f

                val uploadTs = video.rawUploadDate ?: parseUploadDate(video.uploadDate)
                var score = NeuroScoring.calculateBehavioralScore(
                    graphSeedCount = candidate.graphSeedCount,
                    graphTotalWeight = candidate.graphTotalWeight,
                    graphLatestTimestamp = candidate.graphLatestTimestamp,
                    channelAffinityScore = affinityEntity?.affinityScore ?: 0f,
                    channelDismissCount = affinityEntity?.dismissCount ?: 0,
                    isSubscription = isSub,
                    canonicalTopicAffinity = topicAffinity,
                    uploadTimestamp = uploadTs,
                    candidateDurationSec = video.duration,
                    preferredDurationSec = preferredDurationSec,
                    recentChannelWatchCount = recentChannelCounts[uploaderLower] ?: 0,
                    nowMs = nowMs
                )

                if (candidate.isDiscovery) {
                    score = NeuroDiscovery.applySerendipityBoost(score, true)
                }

                candidate to score
            }.sortedByDescending { it.second }

            // 10. Diversity-Aware Reranking (creator caps + no back-to-back same channel)
            val finalRecommendations = diversifyRecommendations(scored)

            if (finalRecommendations.isNotEmpty()) {
                cachedRecommendations = finalRecommendations
                lastFetchTime = System.currentTimeMillis()
            }
            Result.success(finalRecommendations)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun aggregateLocalGraphCandidates(
        edges: List<RelatedGraphEntity>,
        isAllowed: (VideoItem) -> Boolean
    ): List<CandidateBundle> {
        if (edges.isEmpty()) return emptyList()

        return edges
            .groupBy { it.candidateVideoId }
            .values
            .mapNotNull { group ->
                val latest = group.maxByOrNull { it.timestamp } ?: return@mapNotNull null
                val video = latest.toVideoItem()
                if (!isAllowed(video)) return@mapNotNull null

                val distinctSeeds = group.map { it.sourceVideoId }.distinct().size
                val totalWeight = group.sumOf { it.edgeWeight.toDouble() }.toFloat()
                val topic = group.firstNotNullOfOrNull { it.inferredTopic }

                CandidateBundle(
                    video = video,
                    source = CandidateSource.CO_WATCH_GRAPH,
                    graphSeedCount = distinctSeeds,
                    graphTotalWeight = totalWeight,
                    graphLatestTimestamp = latest.timestamp,
                    inferredTopic = topic
                )
            }
    }

    private fun diversifyRecommendations(
        scored: List<Pair<CandidateBundle, Float>>
    ): List<VideoItem> {
        if (scored.isEmpty()) return emptyList()

        // Slight intra-tier shuffling within small quality bands so refreshes feel dynamic
        // without demoting strong co-watch consensus or top creator picks.
        val pool = mutableListOf<CandidateBundle>()
        val topTier = scored.take(12).map { it.first }
        val midTier = scored.drop(12).take(24).map { it.first }.shuffled()
        val tailTier = scored.drop(36).take(60).map { it.first }.shuffled()
        pool.addAll(topTier)
        pool.addAll(midTier)
        pool.addAll(tailTier)

        val result = mutableListOf<VideoItem>()
        val creatorCounts = mutableMapOf<String, Int>()
        val deferred = mutableListOf<CandidateBundle>()
        var lastCreatorKey: String? = null

        fun creatorKey(video: VideoItem): String =
            extractUcChannelId(video.uploaderUrl) ?: video.uploaderName.trim().lowercase(Locale.ROOT)

        for (candidate in pool) {
            if (result.size >= FINAL_FEED_LIMIT) break
            val key = creatorKey(candidate.video)
            val count = creatorCounts[key] ?: 0
            val cap = if (result.size < 24) MAX_CREATOR_IN_TOP_24 else MAX_CREATOR_OVERALL

            if (count >= cap) continue
            if (key.isNotBlank() && key == lastCreatorKey) {
                deferred.add(candidate)
                continue
            }

            result.add(candidate.video)
            creatorCounts[key] = count + 1
            lastCreatorKey = key

            // Try to re-insert a previously deferred item once creator changes
            val nextDeferred = deferred.firstOrNull { d ->
                val dk = creatorKey(d.video)
                dk != lastCreatorKey && (creatorCounts[dk] ?: 0) < cap
            }
            if (nextDeferred != null && result.size < FINAL_FEED_LIMIT) {
                deferred.remove(nextDeferred)
                val dk = creatorKey(nextDeferred.video)
                result.add(nextDeferred.video)
                creatorCounts[dk] = (creatorCounts[dk] ?: 0) + 1
                lastCreatorKey = dk
            }
        }

        // Fill any remaining slots from deferred candidates
        for (candidate in deferred) {
            if (result.size >= FINAL_FEED_LIMIT) break
            val key = creatorKey(candidate.video)
            if ((creatorCounts[key] ?: 0) < MAX_CREATOR_OVERALL) {
                result.add(candidate.video)
                creatorCounts[key] = (creatorCounts[key] ?: 0) + 1
            }
        }

        return result
    }

    private fun pickRicherVideoItem(a: VideoItem, b: VideoItem): VideoItem {
        val aScore = (if (a.duration > 0L) 2 else 0) +
            (if (!a.uploaderThumbnailUrl.isNullOrBlank()) 1 else 0) +
            (if (a.viewCount > 0L) 1 else 0)
        val bScore = (if (b.duration > 0L) 2 else 0) +
            (if (!b.uploaderThumbnailUrl.isNullOrBlank()) 1 else 0) +
            (if (b.viewCount > 0L) 1 else 0)
        return if (bScore > aScore) b else a
    }

    private fun extractUcChannelId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("UC") && !trimmed.contains("/")) return trimmed
        return VideoUtils.extractChannelId(trimmed)?.takeIf { it.startsWith("UC") }
    }

    private fun parseUploadDate(dateStr: String?): Long {
        if (dateStr == null) return System.currentTimeMillis()
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60 * 60 * 1000
        return try {
            when {
                dateStr.contains("hour", ignoreCase = true) -> now - (dayMs / 24)
                dateStr.contains("day", ignoreCase = true) -> {
                    val days = dateStr.filter { it.isDigit() }.toIntOrNull() ?: 1
                    now - (days * dayMs)
                }
                dateStr.contains("week", ignoreCase = true) -> {
                    val weeks = dateStr.filter { it.isDigit() }.toIntOrNull() ?: 1
                    now - (weeks * 7 * dayMs)
                }
                dateStr.contains("month", ignoreCase = true) -> {
                    val months = dateStr.filter { it.isDigit() }.toIntOrNull() ?: 1
                    now - (months * 30 * dayMs)
                }
                dateStr.contains("year", ignoreCase = true) -> {
                    val years = dateStr.filter { it.isDigit() }.toIntOrNull() ?: 1
                    now - (years * 365 * dayMs)
                }
                else -> now
            }
        } catch (_: Exception) {
            now
        }
    }
}
