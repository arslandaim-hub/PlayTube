/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.music

import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicCoPlayEntity
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.domain.model.music.MusicCollectionItem
import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicMoodChip
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicShelfLayout
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp
import kotlin.math.ln

/**
 * Dedicated, isolated Music Recommendation Engine for PlayTube Music.
 *
 * Replicates YouTube Music's hybrid recommendation pipeline:
 * 1. Real-time behavioral taste graph (artist affinity with exponential time decay,
 *    completion ratio, early-skip penalty, like boost, dislike exclusion, co-play graph).
 * 2. Live YouTube Music `/next` (`RDAMVM`) Radio seeding from user's top recent & liked songs.
 * 3. Personalized Home shelves (Quick Picks 4-row grid, Listen Again, Forgotten Favorites,
 *    Personalized Supermix/Discover Mix, Mood-filtered shelves, and YTMusic curated carousels).
 * 4. Smart Endless Autoplay Radio with artist-spacing diversity and session deduplication.
 *
 * Never reads or mutates PlayTube's video recommendation tables.
 */
@Singleton
class MusicRecommendationEngine @Inject constructor(
    private val repository: MusicRepository
) {
    @Volatile
    private var cachedHomeShelves: List<MusicShelf>? = null

    @Volatile
    private var cachedMoodId: String? = null

    @Volatile
    private var lastFetchAtMs: Long = 0L

    fun invalidateCache() {
        cachedHomeShelves = null
        lastFetchAtMs = 0L
    }

    // --- Behavioral Signal Recording ---

    suspend fun recordPlaybackSignal(
        track: MusicTrack,
        completionRatio: Float,
        isIncognito: Boolean
    ) {
        if (isIncognito || track.videoId.isBlank()) return
        val clamped = completionRatio.coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        val isEarlySkip = clamped < EARLY_SKIP_THRESHOLD
        val isMeaningfulListen = clamped >= MEANINGFUL_LISTEN_THRESHOLD

        val existing = repository.getHistoryItem(track.videoId)
        val newPlayCount = (existing?.playCount ?: 0) + if (isMeaningfulListen || existing == null) 1 else 0
        val newSkipCount = (existing?.skipCount ?: 0) + if (isEarlySkip) 1 else 0
        val totalSamples = (existing?.playCount ?: 0) + (existing?.skipCount ?: 0) + 1
        val prevAvg = existing?.avgCompletionRatio ?: clamped
        val newAvg = ((prevAvg * (totalSamples - 1)) + clamped) / totalSamples

        repository.upsertHistory(
            MusicHistoryEntity(
                videoId = track.videoId,
                title = track.title,
                artist = track.artist,
                artistId = track.artistId ?: existing?.artistId,
                album = track.album ?: existing?.album,
                albumId = track.albumId ?: existing?.albumId,
                thumbnailUrl = track.thumbnailUrl.ifBlank { existing?.thumbnailUrl.orEmpty() },
                durationMs = track.durationMs.takeIf { it > 0L } ?: (existing?.durationMs ?: 0L),
                playCount = newPlayCount.coerceAtLeast(1),
                skipCount = newSkipCount,
                avgCompletionRatio = newAvg,
                moodTag = track.moodTag ?: existing?.moodTag,
                lastPlayedAt = now
            )
        )

        val delta = when {
            clamped >= FULL_LISTEN_THRESHOLD -> WEIGHT_FULL_LISTEN
            clamped >= MEANINGFUL_LISTEN_THRESHOLD -> WEIGHT_PARTIAL_LISTEN
            isEarlySkip -> WEIGHT_EARLY_SKIP
            else -> 0.1f
        }
        applyArtistAffinityDelta(
            track = track,
            delta = delta,
            incrementPlay = isMeaningfulListen,
            incrementSkip = isEarlySkip,
            incrementLike = false,
            nowMs = now
        )
        invalidateCache()
    }

    suspend fun recordLikeChange(track: MusicTrack, status: MusicLikeStatus, isIncognito: Boolean = false) {
        repository.setLikeStatus(track, status)
        if (!isIncognito) {
            val delta = when (status) {
                MusicLikeStatus.LIKED -> WEIGHT_LIKE
                MusicLikeStatus.DISLIKED -> WEIGHT_DISLIKE
                MusicLikeStatus.NONE -> 0f
            }
            if (delta != 0f) {
                applyArtistAffinityDelta(
                    track = track,
                    delta = delta,
                    incrementPlay = false,
                    incrementSkip = false,
                    incrementLike = status == MusicLikeStatus.LIKED,
                    nowMs = System.currentTimeMillis()
                )
            }
        }
        invalidateCache()
    }

    suspend fun recordSaveOrDownloadSignal(track: MusicTrack, isIncognito: Boolean = false) {
        if (isIncognito) return
        applyArtistAffinityDelta(
            track = track,
            delta = WEIGHT_SAVE_OR_DOWNLOAD,
            incrementPlay = false,
            incrementSkip = false,
            incrementLike = false,
            nowMs = System.currentTimeMillis()
        )
    }

    suspend fun recordCoPlaySuggestions(sourceVideoId: String, suggestions: List<MusicTrack>) {
        if (sourceVideoId.isBlank() || suggestions.isEmpty()) return
        val now = System.currentTimeMillis()
        val edges = suggestions
            .filter { it.videoId != sourceVideoId && it.videoId.isNotBlank() }
            .take(18)
            .mapIndexed { idx, candidate ->
                val rankWeight = (1.5f - idx * 0.06f).coerceAtLeast(0.4f)
                MusicCoPlayEntity(
                    edgeKey = "$sourceVideoId->${candidate.videoId}",
                    sourceVideoId = sourceVideoId,
                    candidateVideoId = candidate.videoId,
                    title = candidate.title,
                    artist = candidate.artist,
                    artistId = candidate.artistId,
                    album = candidate.album,
                    albumId = candidate.albumId,
                    thumbnailUrl = candidate.thumbnailUrl,
                    durationMs = candidate.durationMs,
                    weight = rankWeight,
                    updatedAt = now
                )
            }
        if (edges.isNotEmpty()) {
            repository.upsertCoPlayEdges(edges)
            repository.pruneOldCoPlayEdges(now - CO_PLAY_TTL_MS)
        }
    }

    private suspend fun applyArtistAffinityDelta(
        track: MusicTrack,
        delta: Float,
        incrementPlay: Boolean,
        incrementSkip: Boolean,
        incrementLike: Boolean,
        nowMs: Long
    ) {
        val key = normalizeArtistKey(track.artistId, track.artist)
        if (key.isBlank()) return
        val existing = repository.getArtistAffinity(key)
        val updatedScore = computeDecayedAffinity(
            previousScore = existing?.affinityScore ?: 0f,
            lastUpdatedMs = existing?.lastListenedAt ?: nowMs,
            delta = delta,
            nowMs = nowMs
        )
        repository.upsertArtistAffinity(
            MusicArtistAffinityEntity(
                artistKey = key,
                artistId = track.artistId ?: existing?.artistId,
                artistName = track.artist.ifBlank { existing?.artistName ?: "Unknown Artist" },
                thumbnailUrl = existing?.thumbnailUrl ?: track.thumbnailUrl.takeIf { it.isNotBlank() },
                affinityScore = updatedScore,
                playCount = (existing?.playCount ?: 0) + if (incrementPlay) 1 else 0,
                skipCount = (existing?.skipCount ?: 0) + if (incrementSkip) 1 else 0,
                likeCount = (existing?.likeCount ?: 0) + if (incrementLike) 1 else 0,
                dominantMood = track.moodTag ?: existing?.dominantMood,
                lastListenedAt = nowMs
            )
        )
    }

    // --- Personalized Home Feed Generation ---

    suspend fun buildHomeShelves(
        selectedMood: MusicMoodChip? = null,
        forceRefresh: Boolean = false
    ): List<MusicShelf> = coroutineScope {
        val now = System.currentTimeMillis()
        val moodId = selectedMood?.id
        val cached = cachedHomeShelves
        if (
            !forceRefresh &&
            cached != null &&
            cachedMoodId == moodId &&
            (now - lastFetchAtMs) < HOME_CACHE_TTL_MS
        ) {
            return@coroutineScope cached
        }

        // Load local taste graph in parallel
        val historyDeferred = async { repository.getRecentHistory(120) }
        val likedDeferred = async { repository.getLikedTracks() }
        val dislikedDeferred = async { repository.getDislikedVideoIds() }
        val affinitiesDeferred = async { repository.getTopArtistAffinities(60) }
        val coPlayDeferred = async { repository.getRecentCoPlayEdges(240) }

        val history = historyDeferred.await()
        val liked = likedDeferred.await()
        val dislikedIds = dislikedDeferred.await()
        val affinities = affinitiesDeferred.await()
        val coPlayEdges = coPlayDeferred.await()

        val affinityMap = buildAffinityMap(affinities)
        val historyById = history.associateBy { it.videoId }
        val likedIds = liked.map { it.videoId }.toSet()

        if (selectedMood != null) {
            val moodShelves = buildMoodShelves(selectedMood, affinityMap, historyById, likedIds, dislikedIds, now)
            cachedHomeShelves = moodShelves
            cachedMoodId = moodId
            lastFetchAtMs = now
            return@coroutineScope moodShelves
        }

        // Fetch YTMusic Home + live RDAMVM seeds from user's top recent/liked songs in parallel
        val remoteHomeDeferred = async {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { repository.fetchHomeShelves() }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val seedIds = buildSeedVideoIds(history, liked, limit = 2)
        val radioSeedDeferreds = seedIds.map { seedId ->
            async {
                withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                    runCatching {
                        val next = repository.fetchNext(seedId)
                        if (next.radioTracks.isNotEmpty()) {
                            recordCoPlaySuggestions(seedId, next.radioTracks)
                        }
                        next.radioTracks
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        val remoteHomeShelves = remoteHomeDeferred.await()
        val radioSeedTracks = radioSeedDeferreds.awaitAll().flatten()

        val resultShelves = mutableListOf<MusicShelf>()

        // 1. QUICK PICKS (Signature YouTube Music 4-row paged horizontal grid)
        val remoteQuickPicks = remoteHomeShelves
            .filter { it.layout == MusicShelfLayout.QUICK_PICKS_GRID || it.title.contains("quick pick", ignoreCase = true) }
            .flatMap { it.tracks }
        val allRemoteTracks = remoteHomeShelves.flatMap { it.tracks }
        val coPlayTracks = coPlayEdges.map { it.toMusicTrack() }
        val coPlayStrengthById = coPlayEdges.groupBy { it.candidateVideoId }
            .mapValues { (_, edges) -> edges.sumOf { it.weight.toDouble() }.toFloat() }

        val quickPickCandidates = (radioSeedTracks + coPlayTracks + remoteQuickPicks + allRemoteTracks)
            .distinctBy { it.videoId }
            .filterNot { it.videoId in dislikedIds }

        val rankedQuickPicks = rankCandidates(
            candidates = quickPickCandidates,
            affinityMap = affinityMap,
            coPlayStrength = coPlayStrengthById,
            historyById = historyById,
            likedIds = likedIds,
            nowMs = now
        ).let { enforceArtistDiversity(it, maxPerArtist = 2, limit = 16) }

        if (rankedQuickPicks.isNotEmpty()) {
            resultShelves.add(
                MusicShelf(
                    id = "personalized_quick_picks",
                    title = "Quick picks",
                    subtitle = if (seedIds.isNotEmpty()) "START RADIO FROM A SONG" else "POPULAR RIGHT NOW",
                    layout = MusicShelfLayout.QUICK_PICKS_GRID,
                    tracks = rankedQuickPicks
                )
            )
        }

        // 2. LISTEN AGAIN (Recently played high-completion tracks)
        val listenAgain = buildListenAgain(history, dislikedIds, now, limit = 12)
        if (listenAgain.size >= 2) {
            resultShelves.add(
                MusicShelf(
                    id = "personalized_listen_again",
                    title = "Listen again",
                    layout = MusicShelfLayout.LISTEN_AGAIN_GRID,
                    tracks = listenAgain
                )
            )
        }

        // 3. PERSONALIZED MIXES (Supermix & Discover Mix)
        val mixes = buildPersonalizedMixes(
            history = history,
            liked = liked,
            radioTracks = radioSeedTracks,
            coPlayTracks = coPlayTracks,
            dislikedIds = dislikedIds
        )
        if (mixes.isNotEmpty()) {
            resultShelves.add(
                MusicShelf(
                    id = "personalized_mixes",
                    title = "Mixed for you",
                    layout = MusicShelfLayout.COLLECTION_CAROUSEL,
                    collections = mixes
                )
            )
        }

        // 4. FORGOTTEN FAVORITES
        val forgotten = buildForgottenFavorites(history, liked, dislikedIds, now, limit = 12)
        if (forgotten.size >= 2) {
            resultShelves.add(
                MusicShelf(
                    id = "personalized_forgotten_favorites",
                    title = "Forgotten favorites",
                    layout = MusicShelfLayout.TRACK_CAROUSEL,
                    tracks = forgotten
                )
            )
        }

        // 5. YOUTUBE MUSIC CURATED SHELVES (Albums, Playlists, Charts, Moods)
        for (shelf in remoteHomeShelves) {
            if (shelf.title.contains("quick pick", ignoreCase = true) && rankedQuickPicks.isNotEmpty()) {
                continue
            }
            val filteredTracks = shelf.tracks.filterNot { it.videoId in dislikedIds }
            if (filteredTracks.isEmpty() && shelf.collections.isEmpty()) continue
            resultShelves.add(shelf.copy(tracks = filteredTracks))
        }

        // 6. Cold-start fallback if remote home returned empty (e.g. regional throttle)
        if (resultShelves.isEmpty()) {
            val fallbackSearch = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { repository.searchMusic("top hits official audio") }.getOrNull()
            }
            val fallbackTracks = fallbackSearch?.tracks.orEmpty().filterNot { it.videoId in dislikedIds }
            if (fallbackTracks.isNotEmpty()) {
                resultShelves.add(
                    MusicShelf(
                        id = "fallback_quick_picks",
                        title = "Quick picks",
                        subtitle = "TRENDING MUSIC",
                        layout = MusicShelfLayout.QUICK_PICKS_GRID,
                        tracks = fallbackTracks.take(16)
                    )
                )
            }
        }

        cachedHomeShelves = resultShelves
        cachedMoodId = null
        lastFetchAtMs = now
        resultShelves
    }

    private suspend fun buildMoodShelves(
        mood: MusicMoodChip,
        affinityMap: Map<String, Float>,
        historyById: Map<String, MusicHistoryEntity>,
        likedIds: Set<String>,
        dislikedIds: Set<String>,
        nowMs: Long
    ): List<MusicShelf> {
        val remote = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            runCatching { repository.fetchHomeShelves(moodParams = mood.params) }.getOrDefault(emptyList())
        }.orEmpty()

        val filteredRemote = remote.mapNotNull { shelf ->
            val tracks = rankCandidates(
                candidates = shelf.tracks.filterNot { it.videoId in dislikedIds },
                affinityMap = affinityMap,
                coPlayStrength = emptyMap(),
                historyById = historyById,
                likedIds = likedIds,
                nowMs = nowMs
            )
            if (tracks.isEmpty() && shelf.collections.isEmpty()) null
            else shelf.copy(tracks = tracks)
        }
        if (filteredRemote.isNotEmpty()) return filteredRemote

        // Graceful fallback to mood-targeted search when browse params differ by region
        val search = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            runCatching { repository.searchMusic(mood.query) }.getOrNull()
        }
        val tracks = rankCandidates(
            candidates = search?.tracks.orEmpty().filterNot { it.videoId in dislikedIds },
            affinityMap = affinityMap,
            coPlayStrength = emptyMap(),
            historyById = historyById,
            likedIds = likedIds,
            nowMs = nowMs
        ).map { it.copy(moodTag = mood.id) }

        val shelves = mutableListOf<MusicShelf>()
        if (tracks.isNotEmpty()) {
            shelves.add(
                MusicShelf(
                    id = "mood_${mood.id}_picks",
                    title = "${mood.label} picks",
                    layout = MusicShelfLayout.QUICK_PICKS_GRID,
                    tracks = enforceArtistDiversity(tracks, maxPerArtist = 2, limit = 16)
                )
            )
        }
        val collections = search?.collections.orEmpty()
        if (collections.isNotEmpty()) {
            shelves.add(
                MusicShelf(
                    id = "mood_${mood.id}_playlists",
                    title = "${mood.label} playlists & albums",
                    layout = MusicShelfLayout.COLLECTION_CAROUSEL,
                    collections = collections
                )
            )
        }
        return shelves
    }

    // --- Smart Endless Radio / Autoplay ---

    suspend fun getAutoplaySuggestions(
        seedTrack: MusicTrack,
        excludeVideoIds: Set<String>,
        limit: Int = 15
    ): List<MusicTrack> {
        val dislikedIds = repository.getDislikedVideoIds()
        val blocked = excludeVideoIds + dislikedIds + seedTrack.videoId
        val affinities = repository.getTopArtistAffinities(60)
        val affinityMap = buildAffinityMap(affinities)
        val historyById = repository.getRecentHistory(100).associateBy { it.videoId }
        val likedIds = repository.getLikedTracks().map { it.videoId }.toSet()

        val nextResult = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            try {
                repository.fetchNext(seedTrack.videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Autoplay next fetch failed for ${seedTrack.videoId}: ${e.message}")
                null
            }
        }

        val remoteTracks = nextResult?.radioTracks.orEmpty()
        if (remoteTracks.isNotEmpty()) {
            recordCoPlaySuggestions(seedTrack.videoId, remoteTracks)
        }

        val localCoPlay = repository.getCoPlayEdgesForSource(seedTrack.videoId, 25).map { it.toMusicTrack() }
        val candidates = (remoteTracks + localCoPlay)
            .distinctBy { it.videoId }
            .filterNot { it.videoId in blocked }

        if (candidates.isEmpty()) {
            // Fallback search based on seed artist
            val artistSearch = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { repository.searchMusic("${seedTrack.artist} songs") }.getOrNull()
            }
            val fallback = artistSearch?.tracks.orEmpty().filterNot { it.videoId in blocked }
            return enforceArtistDiversity(fallback, maxPerArtist = 3, limit = limit)
        }

        return rankAutoplayQueue(
            candidates = candidates,
            seedTrack = seedTrack,
            affinityMap = affinityMap,
            historyById = historyById,
            likedIds = likedIds,
            limit = limit
        )
    }

    // --- Pure Scoring & Ranking Functions (internal for deterministic unit testing) ---

    internal fun computeDecayedAffinity(
        previousScore: Float,
        lastUpdatedMs: Long,
        delta: Float,
        nowMs: Long
    ): Float {
        val elapsedDays = ((nowMs - lastUpdatedMs).coerceAtLeast(0L)).toDouble() / DAY_MS
        val decayFactor = exp(-ln(2.0) * elapsedDays / AFFINITY_HALF_LIFE_DAYS).toFloat()
        return (previousScore * decayFactor + delta).coerceIn(-15f, 50f)
    }

    internal fun buildAffinityMap(affinities: List<MusicArtistAffinityEntity>): Map<String, Float> {
        val map = HashMap<String, Float>(affinities.size * 2)
        for (entity in affinities) {
            map[entity.artistKey] = entity.affinityScore
            entity.artistId?.takeIf { it.isNotBlank() }?.let { map[it.lowercase(Locale.ROOT)] = entity.affinityScore }
            val lowerName = entity.artistName.trim().lowercase(Locale.ROOT)
            if (lowerName.isNotEmpty()) map[lowerName] = entity.affinityScore
        }
        return map
    }

    internal fun rankCandidates(
        candidates: List<MusicTrack>,
        affinityMap: Map<String, Float>,
        coPlayStrength: Map<String, Float>,
        historyById: Map<String, MusicHistoryEntity>,
        likedIds: Set<String>,
        nowMs: Long
    ): List<MusicTrack> {
        return candidates.sortedByDescending { track ->
            scoreCandidate(track, affinityMap, coPlayStrength, historyById, likedIds, nowMs)
        }
    }

    internal fun scoreCandidate(
        track: MusicTrack,
        affinityMap: Map<String, Float>,
        coPlayStrength: Map<String, Float>,
        historyById: Map<String, MusicHistoryEntity>,
        likedIds: Set<String>,
        nowMs: Long
    ): Float {
        val artistAffinity = lookupArtistAffinity(track, affinityMap)
        val normalizedAffinity = (artistAffinity / 15f).coerceIn(-1f, 2f)
        val coPlay = ((coPlayStrength[track.videoId] ?: 0f) / 3f).coerceIn(0f, 1.5f)
        val history = historyById[track.videoId]
        val likeBoost = if (track.videoId in likedIds) 0.45f else 0f

        // Mild freshness bonus for songs not played in the last 6 hours; penalty for heavily skipped tracks
        val noveltyBonus = when {
            history == null -> 0.35f
            (nowMs - history.lastPlayedAt) > 6 * HOUR_MS -> 0.25f
            else -> -0.35f
        }
        val completionBonus = history?.let { (it.avgCompletionRatio - 0.5f) * 0.5f } ?: 0f
        val skipPenalty = history?.let { (it.skipCount * 0.3f).coerceAtMost(1.5f) } ?: 0f

        return (normalizedAffinity * 0.40f) +
            (coPlay * 0.30f) +
            likeBoost +
            noveltyBonus +
            completionBonus -
            skipPenalty
    }

    internal fun rankAutoplayQueue(
        candidates: List<MusicTrack>,
        seedTrack: MusicTrack,
        affinityMap: Map<String, Float>,
        historyById: Map<String, MusicHistoryEntity>,
        likedIds: Set<String>,
        limit: Int
    ): List<MusicTrack> {
        val now = System.currentTimeMillis()
        val scored = candidates.mapIndexed { originalIdx, track ->
            // Preserve YTMusic's radio order signal while re-ranking with user's taste graph
            val ytmRankScore = ((candidates.size - originalIdx).toFloat() / candidates.size.coerceAtLeast(1)) * 0.65f
            val tasteScore = scoreCandidate(track, affinityMap, emptyMap(), historyById, likedIds, now) * 0.55f
            val sameArtistAdjust = if (normalizeArtistKey(track.artistId, track.artist) == normalizeArtistKey(seedTrack.artistId, seedTrack.artist)) {
                -0.15f // Encourage variety right after the seed track
            } else {
                0f
            }
            track to (ytmRankScore + tasteScore + sameArtistAdjust)
        }.sortedByDescending { it.second }.map { it.first }

        return enforceArtistDiversity(scored, maxPerArtist = 2, limit = limit)
    }

    internal fun enforceArtistDiversity(
        tracks: List<MusicTrack>,
        maxPerArtist: Int,
        limit: Int
    ): List<MusicTrack> {
        if (tracks.isEmpty()) return emptyList()
        val result = ArrayList<MusicTrack>(limit.coerceAtMost(tracks.size))
        val artistCounts = HashMap<String, Int>()
        val deferred = ArrayList<MusicTrack>()

        for (track in tracks) {
            if (result.size >= limit) break
            val key = normalizeArtistKey(track.artistId, track.artist)
            val count = artistCounts[key] ?: 0
            val prevKey = result.lastOrNull()?.let { normalizeArtistKey(it.artistId, it.artist) }
            if (count >= maxPerArtist) continue
            if (key.isNotEmpty() && key == prevKey) {
                deferred.add(track)
                continue
            }
            result.add(track)
            artistCounts[key] = count + 1
        }

        // Fill remaining slots with deferred tracks if needed
        for (track in deferred) {
            if (result.size >= limit) break
            val key = normalizeArtistKey(track.artistId, track.artist)
            val count = artistCounts[key] ?: 0
            if (count < maxPerArtist) {
                result.add(track)
                artistCounts[key] = count + 1
            }
        }
        return result
    }

    internal fun buildListenAgain(
        history: List<MusicHistoryEntity>,
        dislikedIds: Set<String>,
        nowMs: Long,
        limit: Int = 12
    ): List<MusicTrack> {
        return history
            .asSequence()
            .filterNot { it.videoId in dislikedIds }
            .filter { it.avgCompletionRatio >= 0.35f || it.playCount >= 2 }
            .sortedByDescending { item ->
                val ageDays = ((nowMs - item.lastPlayedAt).coerceAtLeast(0L)).toDouble() / DAY_MS
                val recency = exp(-ageDays / 10.0).toFloat()
                (item.playCount * 0.55f + item.avgCompletionRatio * 0.45f) * recency
            }
            .take(limit)
            .map { it.toMusicTrack() }
            .toList()
    }

    internal fun buildForgottenFavorites(
        history: List<MusicHistoryEntity>,
        liked: List<MusicLikeEntity>,
        dislikedIds: Set<String>,
        nowMs: Long,
        limit: Int = 12
    ): List<MusicTrack> {
        val recentTopIds = history.take(10).map { it.videoId }.toSet()
        val historyById = history.associateBy { it.videoId }

        val fromHistory = history
            .asSequence()
            .filterNot { it.videoId in dislikedIds || it.videoId in recentTopIds }
            .filter {
                (it.playCount >= 2 || it.avgCompletionRatio >= 0.75f) &&
                    (nowMs - it.lastPlayedAt) >= FORGOTTEN_MIN_AGE_MS
            }
            .sortedByDescending { it.playCount * it.avgCompletionRatio }
            .map { it.toMusicTrack() }
            .toList()

        val fromOldLikes = liked
            .asSequence()
            .filterNot { it.videoId in dislikedIds || it.videoId in recentTopIds }
            .filter { like ->
                val lastPlayed = historyById[like.videoId]?.lastPlayedAt ?: like.updatedAt
                (nowMs - lastPlayed) >= FORGOTTEN_MIN_AGE_MS
            }
            .map { it.toMusicTrack() }
            .toList()

        return (fromHistory + fromOldLikes)
            .distinctBy { it.videoId }
            .take(limit)
    }

    private fun buildPersonalizedMixes(
        history: List<MusicHistoryEntity>,
        liked: List<MusicLikeEntity>,
        radioTracks: List<MusicTrack>,
        coPlayTracks: List<MusicTrack>,
        dislikedIds: Set<String>
    ): List<MusicCollectionItem> {
        val mixes = mutableListOf<MusicCollectionItem>()

        val supermixTracks = (liked.take(10).map { it.toMusicTrack() } +
            history.take(10).map { it.toMusicTrack() } +
            radioTracks.take(12))
            .distinctBy { it.videoId }
            .filterNot { it.videoId in dislikedIds }
            .let { enforceArtistDiversity(it, maxPerArtist = 2, limit = 25) }

        if (supermixTracks.size >= 4) {
            val topArtists = supermixTracks.map { it.artist }.distinct().take(3).joinToString(", ")
            mixes.add(
                MusicCollectionItem(
                    id = "local_supermix",
                    title = "My Supermix",
                    subtitle = topArtists,
                    thumbnailUrl = supermixTracks.first().thumbnailUrl,
                    type = MusicCollectionType.MIX,
                    tracks = supermixTracks
                )
            )
        }

        val knownIds = history.map { it.videoId }.toSet() + liked.map { it.videoId }.toSet()
        val discoverTracks = (radioTracks + coPlayTracks)
            .distinctBy { it.videoId }
            .filterNot { it.videoId in knownIds || it.videoId in dislikedIds }
            .let { enforceArtistDiversity(it, maxPerArtist = 2, limit = 20) }

        if (discoverTracks.size >= 4) {
            val artists = discoverTracks.map { it.artist }.distinct().take(3).joinToString(", ")
            mixes.add(
                MusicCollectionItem(
                    id = "local_discover_mix",
                    title = "Discover Mix",
                    subtitle = "New picks • $artists",
                    thumbnailUrl = discoverTracks.first().thumbnailUrl,
                    type = MusicCollectionType.MIX,
                    tracks = discoverTracks
                )
            )
        }

        return mixes
    }

    private fun buildSeedVideoIds(
        history: List<MusicHistoryEntity>,
        liked: List<MusicLikeEntity>,
        limit: Int
    ): List<String> {
        val seeds = LinkedHashSet<String>()
        liked.firstOrNull()?.let { seeds.add(it.videoId) }
        history.filter { it.avgCompletionRatio >= 0.5f }.forEach {
            if (seeds.size < limit) seeds.add(it.videoId)
        }
        history.forEach {
            if (seeds.size < limit) seeds.add(it.videoId)
        }
        return seeds.toList().take(limit)
    }

    private fun lookupArtistAffinity(track: MusicTrack, affinityMap: Map<String, Float>): Float {
        track.artistId?.lowercase(Locale.ROOT)?.let { id ->
            affinityMap[id]?.let { return it }
        }
        val lowerArtist = track.artist.trim().lowercase(Locale.ROOT)
        return affinityMap[lowerArtist] ?: 0f
    }

    companion object {
        private const val TAG = "MusicRecommendation"
        private const val HOME_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val SOURCE_TIMEOUT_MS = 6_500L
        private const val HOUR_MS = 60L * 60L * 1000L
        private const val DAY_MS = 24L * HOUR_MS
        private const val CO_PLAY_TTL_MS = 30L * DAY_MS
        private const val FORGOTTEN_MIN_AGE_MS = 7L * DAY_MS
        private const val AFFINITY_HALF_LIFE_DAYS = 21.0

        private const val FULL_LISTEN_THRESHOLD = 0.80f
        private const val MEANINGFUL_LISTEN_THRESHOLD = 0.30f
        private const val EARLY_SKIP_THRESHOLD = 0.20f

        private const val WEIGHT_FULL_LISTEN = 2.0f
        private const val WEIGHT_PARTIAL_LISTEN = 0.6f
        private const val WEIGHT_EARLY_SKIP = -1.5f
        private const val WEIGHT_LIKE = 3.0f
        private const val WEIGHT_DISLIKE = -3.5f
        private const val WEIGHT_SAVE_OR_DOWNLOAD = 1.2f

        internal fun normalizeArtistKey(artistId: String?, artistName: String): String {
            return artistId?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                ?: artistName.trim().lowercase(Locale.ROOT)
        }
    }
}
