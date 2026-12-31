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
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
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
import java.util.concurrent.ConcurrentHashMap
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

    @Volatile
    private var lastUnfilteredHomeTrackIds: Set<String> = emptySet()

    private val liveMoodParamsByKey = ConcurrentHashMap<String, String>()
    private val moodShelvesCache = ConcurrentHashMap<String, Pair<Long, List<MusicShelf>>>()

    fun invalidateCache() {
        cachedHomeShelves = null
        lastFetchAtMs = 0L
        moodShelvesCache.clear()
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
        val mostPlayedDeferred = async { repository.getMostPlayedHistory(40) }
        val likedDeferred = async { repository.getLikedTracks() }
        val dislikedDeferred = async { repository.getDislikedVideoIds() }
        val affinitiesDeferred = async { repository.getTopArtistAffinities(60) }
        val coPlayDeferred = async { repository.getRecentCoPlayEdges(240) }

        val history = historyDeferred.await()
        val mostPlayed = mostPlayedDeferred.await()
        val liked = likedDeferred.await()
        val dislikedIds = dislikedDeferred.await()
        val affinities = affinitiesDeferred.await()
        val coPlayEdges = coPlayDeferred.await()

        val affinityMap = buildAffinityMap(affinities)
        val historyById = history.associateBy { it.videoId }
        val likedIds = liked.map { it.videoId }.toSet()

        if (selectedMood != null) {
            val cachedMoodEntry = if (!forceRefresh) moodShelvesCache[selectedMood.id] else null
            if (cachedMoodEntry != null && (now - cachedMoodEntry.first) < HOME_CACHE_TTL_MS) {
                return@coroutineScope cachedMoodEntry.second
            }
            val moodShelves = buildMoodShelves(selectedMood, affinityMap, historyById, likedIds, dislikedIds, now)
            if (moodShelves.isNotEmpty()) {
                moodShelvesCache[selectedMood.id] = now to moodShelves
            }
            cachedHomeShelves = moodShelves
            cachedMoodId = moodId
            lastFetchAtMs = now
            return@coroutineScope moodShelves
        }

        // Fetch YTMusic Home (with live mood chip params) + live RDAMVM seeds in parallel
        val remoteHomeDeferred = async {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { repository.fetchHomeFeed() }.getOrNull()
            }
        }

        val seedIds = buildSeedVideoIds(history, liked, limit = 2)
        val mostPlayedSeedIds = buildMostPlayedSeedVideoIds(mostPlayed, dislikedIds, excludeIds = seedIds.toSet(), limit = 2)
        val allSeedIds = (seedIds + mostPlayedSeedIds).distinct()

        val radioSeedDeferreds = allSeedIds.map { seedId ->
            async {
                seedId to withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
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

        val homeFeed = remoteHomeDeferred.await()
        val remoteHomeShelves = homeFeed?.shelves.orEmpty()
        homeFeed?.moodChips.orEmpty().forEach { chip ->
            val p = chip.params?.takeIf { it.isNotBlank() } ?: return@forEach
            liveMoodParamsByKey[chip.id.lowercase(Locale.ROOT)] = p
            liveMoodParamsByKey[chip.label.trim().lowercase(Locale.ROOT)] = p
        }
        val unfilteredRemoteIds = remoteHomeShelves
            .flatMap { it.tracks }
            .mapTo(HashSet()) { it.videoId }
        if (unfilteredRemoteIds.isNotEmpty()) {
            lastUnfilteredHomeTrackIds = unfilteredRemoteIds
        }
        val radioBySeed = radioSeedDeferreds.awaitAll().toMap()
        val radioSeedTracks = radioBySeed.values.flatten()
        val mostPlayedSeedSet = (mostPlayed.take(5).map { it.videoId } + mostPlayedSeedIds).toSet()
        val mostPlayedRadioTracks = radioBySeed
            .filterKeys { it in mostPlayedSeedSet }
            .values
            .flatten()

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

        // 2. FOR YOU (Personalized recommendations anchored on user's most-played songs & artists)
        val forYouShelf = buildForYouShelf(
            mostPlayed = mostPlayed,
            affinities = affinities,
            coPlayEdges = coPlayEdges,
            mostPlayedRadioTracks = mostPlayedRadioTracks,
            candidatePool = (mostPlayedRadioTracks + radioSeedTracks + coPlayTracks + allRemoteTracks),
            excludeQuickPickIds = rankedQuickPicks.mapTo(HashSet()) { it.videoId },
            historyById = historyById,
            likedIds = likedIds,
            dislikedIds = dislikedIds,
            affinityMap = affinityMap,
            nowMs = now
        )
        if (forYouShelf != null) {
            resultShelves.add(forYouShelf)
        }

        // 3. LISTEN AGAIN (Recently played high-completion tracks)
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
    ): List<MusicShelf> = coroutineScope {
        // Resolve ONLY live params captured from FEmusic_home (or explicitly supplied on chip).
        val liveParams = mood.params?.takeIf { it.isNotBlank() }
            ?: liveMoodParamsByKey[mood.id.lowercase(Locale.ROOT)]
            ?: liveMoodParamsByKey[mood.label.trim().lowercase(Locale.ROOT)]

        // Execute live mood browse (when available) IN PARALLEL with targeted mood SONGS & PLAYLISTS queries
        val remoteMoodDeferred = async {
            if (liveParams.isNullOrBlank()) {
                emptyList()
            } else {
                withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                    runCatching { repository.fetchHomeShelves(moodParams = liveParams) }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }
        val moodSongsDeferred = async {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { repository.searchMusic(mood.query, MusicSearchFilter.SONGS) }.getOrNull()
            }
        }
        val moodPlaylistsDeferred = async {
            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                runCatching { repository.searchMusic(mood.playlistsQuery, MusicSearchFilter.PLAYLISTS) }.getOrNull()
            }
        }

        val rawRemoteShelves = remoteMoodDeferred.await()
        val songsResult = moodSongsDeferred.await()
        val playlistsResult = moodPlaylistsDeferred.await()

        // Guard: YouTube Music silently ignores stale/unsupported mood params and returns the
        // generic unfiltered Home feed. Reject remote browse shelves if they substantially overlap
        // with the unfiltered Home tracks.
        val validatedRemoteShelves = if (isGenuineMoodBrowseResponse(rawRemoteShelves, lastUnfilteredHomeTrackIds)) {
            rawRemoteShelves
        } else {
            emptyList()
        }

        val remoteMoodTracks = validatedRemoteShelves
            .flatMap { it.tracks }
            .filterNot { it.videoId in dislikedIds }
        val searchedMoodTracks = songsResult?.tracks.orEmpty()
            .filterNot { it.videoId in dislikedIds }

        // Put mood-verified search songs first when remote browse was empty/unverified,
        // and blend gently with taste affinity so the mood identity is NEVER lost.
        val combinedTracks = (searchedMoodTracks + remoteMoodTracks)
            .distinctBy { it.videoId }
            .map { it.copy(moodTag = mood.id) }

        val rankedMoodTracks = rankMoodTracksPreservingRelevance(
            candidates = combinedTracks,
            affinityMap = affinityMap,
            historyById = historyById,
            likedIds = likedIds,
            nowMs = nowMs
        )

        val primaryPicks = enforceArtistDiversity(rankedMoodTracks, maxPerArtist = 2, limit = 16)
        val primaryIds = primaryPicks.mapTo(HashSet()) { it.videoId }
        val secondaryTracks = enforceArtistDiversity(
            rankedMoodTracks.filterNot { it.videoId in primaryIds },
            maxPerArtist = 2,
            limit = 12
        )

        val moodPlaylists = (playlistsResult?.collections.orEmpty() +
            validatedRemoteShelves.flatMap { it.collections })
            .distinctBy { it.id }
            .take(12)

        val shelves = mutableListOf<MusicShelf>()

        if (primaryPicks.isNotEmpty()) {
            shelves.add(
                MusicShelf(
                    id = "mood_${mood.id}_picks",
                    title = "${mood.label} picks",
                    subtitle = mood.subtitle.ifBlank { "${mood.label.uppercase(Locale.ROOT)} RADIO" },
                    layout = MusicShelfLayout.QUICK_PICKS_GRID,
                    tracks = primaryPicks
                )
            )
        }

        if (moodPlaylists.isNotEmpty()) {
            shelves.add(
                MusicShelf(
                    id = "mood_${mood.id}_playlists",
                    title = "${mood.label} playlists & mixes",
                    layout = MusicShelfLayout.COLLECTION_CAROUSEL,
                    collections = moodPlaylists
                )
            )
        }

        if (secondaryTracks.size >= 3) {
            shelves.add(
                MusicShelf(
                    id = "mood_${mood.id}_more",
                    title = "More ${mood.label.lowercase(Locale.ROOT)} songs",
                    layout = MusicShelfLayout.TRACK_CAROUSEL,
                    tracks = secondaryTracks
                )
            )
        }

        // Append any additional validated mood-specific shelves (distinct from what we already built)
        val usedCollectionIds = moodPlaylists.mapTo(HashSet()) { it.id }
        val usedTrackIds = (primaryPicks + secondaryTracks).mapTo(HashSet()) { it.videoId }
        for (shelf in validatedRemoteShelves) {
            val freshTracks = shelf.tracks.filterNot { it.videoId in dislikedIds || it.videoId in usedTrackIds }
            val freshCollections = shelf.collections.filterNot { it.id in usedCollectionIds }
            if (freshTracks.isEmpty() && freshCollections.isEmpty()) continue
            shelves.add(
                shelf.copy(
                    tracks = freshTracks.map { it.copy(moodTag = mood.id) },
                    collections = freshCollections
                )
            )
        }

        shelves
    }

    /**
     * Validates that a mood-filtered Home browse response is genuinely mood-specific and NOT
     * YouTube Music silently falling back to the generic unfiltered Home feed.
     */
    internal fun isGenuineMoodBrowseResponse(
        remoteShelves: List<MusicShelf>,
        unfilteredHomeTrackIds: Set<String>
    ): Boolean {
        if (remoteShelves.isEmpty()) return false
        val remoteTrackIds = remoteShelves.flatMap { it.tracks }.map { it.videoId }.distinct()
        if (remoteTrackIds.isEmpty()) {
            return remoteShelves.any { it.collections.isNotEmpty() }
        }
        if (unfilteredHomeTrackIds.isEmpty()) return true
        val overlapCount = remoteTrackIds.count { it in unfilteredHomeTrackIds }
        val overlapRatio = overlapCount.toFloat() / remoteTrackIds.size.toFloat()
        return overlapRatio < MOOD_UNFILTERED_OVERLAP_REJECT_THRESHOLD
    }

    /**
     * Keeps mood search relevance order as the dominant factor (~75%) while applying a light
     * taste-graph nudge (~25%) so tapping Workout always delivers true Workout songs first.
     */
    internal fun rankMoodTracksPreservingRelevance(
        candidates: List<MusicTrack>,
        affinityMap: Map<String, Float>,
        historyById: Map<String, MusicHistoryEntity>,
        likedIds: Set<String>,
        nowMs: Long
    ): List<MusicTrack> {
        if (candidates.size <= 1) return candidates
        return candidates.mapIndexed { idx, track ->
            val relevanceRank = ((candidates.size - idx).toFloat() / candidates.size.toFloat()) * 0.75f
            val tasteNudge = scoreCandidate(track, affinityMap, emptyMap(), historyById, likedIds, nowMs) * 0.25f
            track to (relevanceRank + tasteNudge)
        }.sortedByDescending { it.second }.map { it.first }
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

    /**
     * Builds the personalized "For you" shelf driven by what the user listens to most:
     * - Anchors artist weighting on cumulative play counts & completion ratios from [mostPlayed].
     * - Boosts tracks adjacent to top most-played songs in both live radio seeds and the local co-play graph.
     * - Deduplicates against Quick Picks so Home offers genuinely distinct suggestions.
     */
    internal fun buildForYouShelf(
        mostPlayed: List<MusicHistoryEntity>,
        affinities: List<MusicArtistAffinityEntity>,
        coPlayEdges: List<MusicCoPlayEntity>,
        mostPlayedRadioTracks: List<MusicTrack>,
        candidatePool: List<MusicTrack>,
        excludeQuickPickIds: Set<String>,
        historyById: Map<String, MusicHistoryEntity>,
        likedIds: Set<String>,
        dislikedIds: Set<String>,
        affinityMap: Map<String, Float>,
        nowMs: Long,
        limit: Int = 16
    ): MusicShelf? {
        val cleanMostPlayed = mostPlayed.filterNot { it.videoId in dislikedIds }
        val topPlayedIds = cleanMostPlayed.take(10).mapTo(HashSet()) { it.videoId }

        // Weight each artist by how heavily the user replays their tracks
        val artistPlayWeight = HashMap<String, Float>()
        for (item in cleanMostPlayed) {
            val key = normalizeArtistKey(item.artistId, item.artist)
            if (key.isBlank()) continue
            val engagement = item.playCount.coerceAtLeast(1) * (0.4f + 0.6f * item.avgCompletionRatio.coerceIn(0f, 1f))
            artistPlayWeight[key] = (artistPlayWeight[key] ?: 0f) + engagement
        }
        val maxArtistPlayWeight = artistPlayWeight.values.maxOrNull()?.coerceAtLeast(1f) ?: 1f

        // Direct radio/co-play strength specifically from the user's most-played songs
        val mostPlayedCoPlayStrength = HashMap<String, Float>()
        for (edge in coPlayEdges) {
            if (edge.sourceVideoId in topPlayedIds) {
                mostPlayedCoPlayStrength[edge.candidateVideoId] =
                    (mostPlayedCoPlayStrength[edge.candidateVideoId] ?: 0f) + edge.weight
            }
        }
        val mostPlayedRadioIds = mostPlayedRadioTracks.mapTo(HashSet()) { it.videoId }

        val distinctCandidates = candidatePool
            .distinctBy { it.videoId }
            .filterNot { it.videoId in dislikedIds }
        if (distinctCandidates.isEmpty()) return null

        val scored = distinctCandidates.map { track ->
            val artistKey = normalizeArtistKey(track.artistId, track.artist)
            val mostPlayedArtistBoost = ((artistPlayWeight[artistKey] ?: 0f) / maxArtistPlayWeight) * 1.15f
            val radioNeighborBoost = if (track.videoId in mostPlayedRadioIds) 0.85f else 0f
            val coPlayBoost = ((mostPlayedCoPlayStrength[track.videoId] ?: 0f) / 2.5f).coerceIn(0f, 1.1f)
            val baseTaste = scoreCandidate(track, affinityMap, mostPlayedCoPlayStrength, historyById, likedIds, nowMs) * 0.55f
            // Slightly prefer fresh / similar tracks over songs already played 5+ times so "For you" suggests discoveries
            val replayAdjust = if (track.videoId in topPlayedIds) -0.25f else 0.15f

            track to (mostPlayedArtistBoost + radioNeighborBoost + coPlayBoost + baseTaste + replayAdjust)
        }.sortedByDescending { it.second }.map { it.first }

        val freshFromQuickPicks = scored.filterNot { it.videoId in excludeQuickPickIds }
        val primarySelection = enforceArtistDiversity(freshFromQuickPicks, maxPerArtist = 2, limit = limit)
        val finalTracks = if (primarySelection.size >= 4) {
            primarySelection
        } else {
            val selectedIds = primarySelection.mapTo(HashSet()) { it.videoId }
            val backfill = scored.filterNot { it.videoId in selectedIds }
            enforceArtistDiversity(primarySelection + backfill, maxPerArtist = 2, limit = limit)
        }
        if (finalTracks.isEmpty()) return null

        val topPlayedArtists = cleanMostPlayed
            .filter { it.artist.isNotBlank() }
            .groupBy { normalizeArtistKey(it.artistId, it.artist) }
            .entries
            .sortedByDescending { (_, items) -> items.sumOf { it.playCount } }
            .mapNotNull { (_, items) -> items.firstOrNull()?.artist?.takeIf { it.isNotBlank() } }
            .distinct()
            .take(2)

        val subtitle = when {
            topPlayedArtists.isNotEmpty() -> "BASED ON YOUR MOST PLAYED • ${topPlayedArtists.joinToString(", ")}"
            affinities.isNotEmpty() -> {
                val names = affinities.take(2).mapNotNull { it.artistName.takeIf { n -> n.isNotBlank() } }
                if (names.isNotEmpty()) "INSPIRED BY ${names.joinToString(", ")}" else "CURATED FOR YOUR TASTE"
            }
            else -> "CURATED FOR YOUR TASTE"
        }

        return MusicShelf(
            id = "personalized_for_you",
            title = "For you",
            subtitle = subtitle,
            layout = MusicShelfLayout.TRACK_CAROUSEL,
            tracks = finalTracks
        )
    }

    private fun buildMostPlayedSeedVideoIds(
        mostPlayed: List<MusicHistoryEntity>,
        dislikedIds: Set<String>,
        excludeIds: Set<String>,
        limit: Int
    ): List<String> {
        return mostPlayed
            .asSequence()
            .filterNot { it.videoId in dislikedIds || it.videoId in excludeIds }
            .filter { it.playCount >= 1 && it.avgCompletionRatio >= 0.35f }
            .map { it.videoId }
            .distinct()
            .take(limit)
            .toList()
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
        private const val MOOD_UNFILTERED_OVERLAP_REJECT_THRESHOLD = 0.60f

        internal fun normalizeArtistKey(artistId: String?, artistName: String): String {
            return artistId?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                ?: artistName.trim().lowercase(Locale.ROOT)
        }
    }
}
