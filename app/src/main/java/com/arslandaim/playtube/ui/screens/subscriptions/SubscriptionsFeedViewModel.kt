/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.data.local.HistoryEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.ChannelSubscriptionEnrichment
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import com.arslandaim.playtube.utils.HistoryUtils.applyHistory
import com.arslandaim.playtube.data.network.ChannelRssParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import org.schabi.newpipe.extractor.Page

@HiltViewModel
class SubscriptionsFeedViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val videoRepository: VideoRepository,
    private val channelRssParser: ChannelRssParser,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val getVideoStreamsUseCase: GetVideoStreamsUseCase,
    private val downloadVideoUseCase: DownloadVideoUseCase,
    private val preferencesManager: PreferencesManager,
    private val notificationWorkScheduler: com.arslandaim.playtube.workers.NotificationWorkScheduler
) : ViewModel() {

    companion object {
        private var lastSyncTimeMs: Long = 0L
        private var lastSyncedChannelIds: Set<String> = emptySet()
        private const val SYNC_TTL_MS = 15 * 60 * 1000L // 15 minutes
        private const val PER_CHANNEL_SYNC_TIMEOUT_MS = 4_000L
        private const val DURATION_ENRICHMENT_WAVE_SIZE = 6
        private const val DURATION_ENRICHMENT_MAX_CHANNELS = 60
        private const val DURATION_ENRICHMENT_CHANNEL_TIMEOUT_MS = 6_000L
        private const val MAX_SHORT_ONLY_PAGE_SKIPS = 2

        internal fun resetSyncStateForTests() {
            lastSyncTimeMs = 0L
            lastSyncedChannelIds = emptySet()
        }
    }

    // Isolated States
    private val _subscriptions = MutableStateFlow<List<SubscriptionEntity>>(emptyList())
    private val _selectedChannelId = MutableStateFlow<String?>(null)
    
    private val _allFeedState = MutableStateFlow(FeedState())
    private val _channelFeedsCache = ConcurrentHashMap<String, MutableStateFlow<FeedState>>()
    
    private val _isThoroughSearching = MutableStateFlow(false)
    private val _thoroughSearchProgress = MutableStateFlow(0f)

    // Current displayed feed state based on selection
    @OptIn(ExperimentalCoroutinesApi::class)
    private val _activeFeedState = _selectedChannelId.flatMapLatest { id ->
        if (id == null) _allFeedState else {
            _channelFeedsCache.getOrPut(id) { MutableStateFlow(FeedState()) }
        }
    }

    val uiState: StateFlow<SubscriptionsFeedUIState> = combine(
        _selectedChannelId,
        _subscriptions,
        _activeFeedState,
        _isThoroughSearching,
        _thoroughSearchProgress,
        libraryRepository.getHistory()
    ) { args: Array<Any?> ->
        val selectedId = args[0] as String?
        val subs = args[1] as List<SubscriptionEntity>
        val activeFeed = args[2] as FeedState
        val isSearching = args[3] as Boolean
        val progress = args[4] as Float
        val history = args[5] as List<HistoryEntity>

        val avatarByChannelId = HashMap<String, String>(subs.size)
        for (sub in subs) {
            val thumb = sub.thumbnailUrl
            if (!thumb.isNullOrBlank()) {
                avatarByChannelId[sub.channelId] = thumb
            }
        }
        val hydratedVideos = activeFeed.videos
            .filter(::isSubscriptionEligibleVideo)
            .distinctBy { it.id }
            .map { video ->
                if (video.uploaderThumbnailUrl.isNullOrBlank()) {
                    val cid = extractChannelIdFromVideo(video)
                    val subAvatar = cid?.let { avatarByChannelId[it] }
                    if (subAvatar != null) video.copy(uploaderThumbnailUrl = subAvatar) else video
                } else {
                    video
                }
            }
            .applyHistory(history)

        SubscriptionsFeedUIState(
            selectedChannelId = selectedId,
            subscriptions = subs,
            activeFeed = activeFeed.copy(
                videos = hydratedVideos
            ),
            isThoroughSearching = isSearching,
            thoroughSearchProgress = progress
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SubscriptionsFeedUIState()
    )

    val isSubscriptionNotificationsEnabled: StateFlow<Boolean> =
        preferencesManager.isSubscriptionNotificationsEnabled
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _downloadState = MutableStateFlow<DownloadDialogState>(DownloadDialogState.Idle)
    val downloadState: StateFlow<DownloadDialogState> = _downloadState.asStateFlow()

    // Independent Job Management
    private var thoroughSearchJob: Job? = null
    private var inFlightChannelIds: Set<String>? = null
    private var durationEnrichmentJob: Job? = null
    private var channelFetchJob: Job? = null
    private var fetchedChannelsIndex = 0
    private val CHUNK_SIZE = 10

    private fun isSyncNeeded(channelIds: Set<String>): Boolean {
        if (channelIds.isEmpty()) return false
        if (channelIds != lastSyncedChannelIds) return true
        return System.currentTimeMillis() - lastSyncTimeMs > SYNC_TTL_MS
    }

    private fun isSubscriptionEligibleVideo(video: VideoItem): Boolean {
        if (video.isLive) return true
        return !VideoUtils.isShort(video) && !videoRepository.isKnownShort(video.id)
    }

    init {
        viewModelScope.launch {
            libraryRepository.getSubscriptions().collect { subs ->
                _subscriptions.value = subs

                val currentIds = subs.mapTo(HashSet(subs.size)) { it.channelId }
                if (currentIds.isEmpty() || _selectedChannelId.value != null) return@collect

                // Ignore metadata-only Room emissions (avatars, names, subscriber counts, notifications)
                // when a single sync pass for this exact channel set is already running.
                if (thoroughSearchJob?.isActive == true && inFlightChannelIds == currentIds) {
                    return@collect
                }
                if (isSyncNeeded(currentIds)) {
                    runThoroughSearch(subs)
                }
            }
        }

        // Phase 1: Load cached "All" feed immediately (sanitizing any legacy cached Shorts)
        viewModelScope.launch {
            libraryRepository.getCachedFeed("subs_all").collect { cache ->
                if (cache != null && _allFeedState.value.videos.isEmpty()) {
                    val eligibleCached = cache.videos.filter(::isSubscriptionEligibleVideo)
                    val hydrated = eligibleCached.map { video ->
                        if (video.duration <= 0L && !video.isLive) {
                            val cachedDur = videoRepository.getCachedVideoDuration(video.id)
                            if (cachedDur != null && cachedDur > 0L) video.copy(duration = cachedDur) else video
                        } else {
                            video
                        }
                    }.filter(::isSubscriptionEligibleVideo)

                    if (hydrated.size != cache.videos.size) {
                        libraryRepository.updateCachedFeed("subs_all", hydrated)
                    }

                    _allFeedState.update { it.copy(videos = hydrated) }
                    if (hydrated.any { it.duration <= 0L && !it.isLive }) {
                        enrichMissingDurations(hydrated)
                    }
                }
            }
        }
    }

    fun onChannelSelected(channelId: String?) {
        if (_selectedChannelId.value == channelId) return
        
        // Cancel only the specific channel fetch, NOT the global thorough search
        channelFetchJob?.cancel()
        _selectedChannelId.value = channelId

        if (channelId != null) {
            // Check cache or initiate fetch
            if (!_channelFeedsCache.containsKey(channelId) && _channelFeedsCache.size >= 20) {
                // Remove oldest/first entry to bound memory
                _channelFeedsCache.keys().asSequence().firstOrNull()?.let { 
                    _channelFeedsCache.remove(it) 
                }
            }
            val cachedState = _channelFeedsCache.getOrPut(channelId) { MutableStateFlow(FeedState()) }
            
            // Phase 1: Load channel cache immediately (sanitizing any legacy cached Shorts)
            viewModelScope.launch {
                libraryRepository.getCachedFeed("subs_channel_$channelId").firstOrNull()?.let { cache ->
                    val eligibleCached = cache.videos.filter(::isSubscriptionEligibleVideo)
                    if (eligibleCached.size != cache.videos.size) {
                        libraryRepository.updateCachedFeed("subs_channel_$channelId", eligibleCached)
                    }
                    if (cachedState.value.videos.isEmpty() && eligibleCached.isNotEmpty()) {
                        cachedState.update { it.copy(videos = eligibleCached) }
                    }
                }
            }

            if (cachedState.value.videos.isEmpty()) {
                loadSubscriptionsFeed()
            }
        } else {
            // Returning to "All" - the thorough search might still be running or finished.
            // We don't clear anything, just let uiState observe _allFeedState.
            if (_allFeedState.value.videos.isEmpty()) {
                loadSubscriptionsFeed()
            }
        }
    }

    fun refresh() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            
            val currentSubs = _subscriptions.value
            val selectedId = _selectedChannelId.value

            if (selectedId == null && currentSubs.isNotEmpty()) {
                durationEnrichmentJob?.cancel()
                runThoroughSearch(currentSubs, force = true)
            } else {
                fetchSubscriptionsFeed(isRefresh = true)
            }
            
            _isRefreshing.value = false
        }
    }

    fun loadSubscriptionsFeed() {
        val selectedId = _selectedChannelId.value
        
        if (selectedId == null) {
            // Handle All Feed
            if (_isThoroughSearching.value && thoroughSearchJob?.isActive == true) return
            
            val subs = _subscriptions.value
            val currentIds = subs.mapTo(HashSet(subs.size)) { it.channelId }
            if (isSyncNeeded(currentIds)) {
                runThoroughSearch(subs)
            } else if (_allFeedState.value.videos.isEmpty() && subs.isNotEmpty()) {
                runThoroughSearch(subs, force = true)
            }
        } else {
            // Handle Specific Channel Feed
            val currentFeedState = _channelFeedsCache.getOrPut(selectedId) { MutableStateFlow(FeedState()) }
            if (currentFeedState.value.isLoading) return

            channelFetchJob?.cancel()
            channelFetchJob = viewModelScope.launch {
                currentFeedState.update { it.copy(isLoading = true, error = null) }
                fetchSubscriptionsFeed(isRefresh = true)
                currentFeedState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun runThoroughSearch(allSubscriptions: List<SubscriptionEntity>, force: Boolean = false) {
        if (allSubscriptions.isEmpty()) return
        val targetIds = allSubscriptions.mapTo(HashSet(allSubscriptions.size)) { it.channelId }

        if (!force && thoroughSearchJob?.isActive == true && inFlightChannelIds == targetIds) return
        if (!force && !isSyncNeeded(targetIds) && _allFeedState.value.videos.isNotEmpty()) return

        thoroughSearchJob?.cancel()
        inFlightChannelIds = targetIds
        thoroughSearchJob = viewModelScope.launch {
            _isThoroughSearching.value = true
            _thoroughSearchProgress.value = 0f

            try {
                val limit = allSubscriptions.take(1000)
                val semaphore = Semaphore(12)
                val completedCount = AtomicInteger(0)

                val allVideos = coroutineScope {
                    limit.map { sub ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                try {
                                    withTimeoutOrNull(PER_CHANNEL_SYNC_TIMEOUT_MS) {
                                        val rssVideos = channelRssParser.fetchChannelFeed(sub.channelId)
                                        val eligibleRss = rssVideos.filter(::isSubscriptionEligibleVideo)
                                        val rawCandidates = if (eligibleRss.isNotEmpty()) {
                                            eligibleRss.take(10)
                                        } else {
                                            // Either RSS failed OR all 15 recent RSS items were Shorts:
                                            // fetch long-form channel videos directly so active channels don't vanish.
                                            val longForm = videoRepository.getChannelLongFormVideos(sub.channelId, limit = 10)
                                                .filter(::isSubscriptionEligibleVideo)
                                            if (longForm.isNotEmpty()) {
                                                longForm.take(10)
                                            } else if (rssVideos.isEmpty()) {
                                                videoRepository.getChannelDetails(sub.channelId).videos
                                                    .filter(::isSubscriptionEligibleVideo)
                                                    .take(10)
                                            } else {
                                                emptyList()
                                            }
                                        }

                                        rawCandidates.mapNotNull { video ->
                                            val cachedDur = if (video.duration <= 0L && !video.isLive) {
                                                videoRepository.getCachedVideoDuration(video.id)
                                            } else null
                                            val hydrated = video.copy(
                                                duration = if (cachedDur != null && cachedDur > 0L) cachedDur else video.duration,
                                                uploaderThumbnailUrl = video.uploaderThumbnailUrl?.takeIf { it.isNotBlank() }
                                                    ?: sub.thumbnailUrl
                                            )
                                            hydrated.takeIf(::isSubscriptionEligibleVideo)
                                        }
                                    }.orEmpty()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    emptyList()
                                } finally {
                                    val current = completedCount.incrementAndGet()
                                    _thoroughSearchProgress.value = (current.toFloat() / limit.size).coerceAtMost(1f)
                                }
                            }
                        }
                    }.awaitAll().flatten()
                }

                _allFeedState.update { state ->
                    val existingById = state.videos.associateBy { it.id }
                    val mergedFresh = allVideos
                        .filter(::isSubscriptionEligibleVideo)
                        .map { fresh ->
                            val existing = existingById[fresh.id]
                            if (existing != null) {
                                fresh.copy(
                                    duration = if (fresh.duration > 0L) fresh.duration else existing.duration,
                                    uploaderThumbnailUrl = fresh.uploaderThumbnailUrl ?: existing.uploaderThumbnailUrl
                                )
                            } else {
                                fresh
                            }
                        }
                        .filter(::isSubscriptionEligibleVideo)

                    val retainedExisting = state.videos.filter { existing ->
                        if (!isSubscriptionEligibleVideo(existing)) return@filter false
                        val cid = extractChannelIdFromVideo(existing)
                        cid == null || cid in targetIds
                    }
                    val updated = (mergedFresh + retainedExisting)
                        .distinctBy { it.id }
                        .sortedByDescending { it.rawUploadDate ?: 0L }

                    state.copy(videos = updated.take(1000), error = null)
                }

                libraryRepository.updateCachedFeed("subs_all", _allFeedState.value.videos)
                lastSyncTimeMs = System.currentTimeMillis()
                lastSyncedChannelIds = targetIds
                _isThoroughSearching.value = false
                fetchedChannelsIndex = limit.size
                enrichMissingDurations(_allFeedState.value.videos)
            } catch (e: CancellationException) {
                _isThoroughSearching.value = false
                throw e
            } catch (e: Exception) {
                _isThoroughSearching.value = false
                _snackbarMessage.emit("Failed to sync subscriptions: ${PlayTubeError.fromThrowable(e).getMessage()}")
                _allFeedState.update { it.copy(error = PlayTubeError.fromThrowable(e)) }
            } finally {
                if (inFlightChannelIds == targetIds) {
                    inFlightChannelIds = null
                }
            }
        }
    }

    private fun extractChannelIdFromVideo(video: VideoItem): String? {
        val url = video.uploaderUrl
        if (url.isNullOrBlank()) return null
        VideoUtils.extractChannelId(url)?.let { return it }
        if (url.contains("/channel/")) {
            val candidate = url.substringAfter("/channel/")
                .substringBefore("/")
                .substringBefore("?")
                .trim()
            if (candidate.isNotBlank()) return candidate
        }
        return null
    }

    private fun enrichMissingDurations(videos: List<VideoItem>) {
        val channelsNeedingDurations = linkedSetOf<String>()
        for (video in videos) {
            if (video.duration <= 0L && !video.isLive) {
                val cid = extractChannelIdFromVideo(video)
                if (!cid.isNullOrBlank()) {
                    channelsNeedingDurations.add(cid)
                    if (channelsNeedingDurations.size >= DURATION_ENRICHMENT_MAX_CHANNELS) break
                }
            }
        }
        if (channelsNeedingDurations.isEmpty()) return

        durationEnrichmentJob?.cancel()
        durationEnrichmentJob = viewModelScope.launch {
            try {
                var anyUpdated = false
                for (wave in channelsNeedingDurations.chunked(DURATION_ENRICHMENT_WAVE_SIZE)) {
                    val waveResults = coroutineScope {
                        wave.map { channelId ->
                            async(Dispatchers.IO) {
                                withTimeoutOrNull(DURATION_ENRICHMENT_CHANNEL_TIMEOUT_MS) {
                                    try {
                                        val enrichment = videoRepository.getChannelSubscriptionEnrichment(channelId)
                                        if (enrichment.durations.isEmpty() && enrichment.shortVideoIds.isEmpty()) {
                                            ChannelSubscriptionEnrichment(
                                                durations = videoRepository.getChannelVideoDurations(channelId)
                                            )
                                        } else {
                                            enrichment
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        ChannelSubscriptionEnrichment()
                                    }
                                } ?: ChannelSubscriptionEnrichment()
                            }
                        }.awaitAll()
                    }

                    val waveDurations = HashMap<String, Long>()
                    val waveShortIds = HashSet<String>()
                    for (result in waveResults) {
                        waveDurations.putAll(result.durations)
                        waveShortIds.addAll(result.shortVideoIds)
                    }

                    if (waveDurations.isNotEmpty() || waveShortIds.isNotEmpty()) {
                        var waveChanged = false
                        _allFeedState.update { state ->
                            var changedInAttempt = false
                            val updatedVideos = buildList(state.videos.size) {
                                for (video in state.videos) {
                                    if (!video.isLive && (video.id in waveShortIds || !isSubscriptionEligibleVideo(video))) {
                                        changedInAttempt = true
                                        continue
                                    }
                                    val updatedVideo = if (video.duration <= 0L && !video.isLive) {
                                        val dur = waveDurations[video.id]
                                        if (dur != null && dur > 0L) {
                                            changedInAttempt = true
                                            video.copy(duration = dur)
                                        } else {
                                            video
                                        }
                                    } else {
                                        video
                                    }
                                    if (!isSubscriptionEligibleVideo(updatedVideo)) {
                                        changedInAttempt = true
                                        continue
                                    }
                                    add(updatedVideo)
                                }
                            }
                            waveChanged = changedInAttempt
                            if (changedInAttempt) state.copy(videos = updatedVideos) else state
                        }
                        if (waveChanged) {
                            anyUpdated = true
                        }
                    }
                }

                if (anyUpdated) {
                    libraryRepository.updateCachedFeed("subs_all", _allFeedState.value.videos)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort background enrichment; never surface errors to the feed
            }
        }
    }

    fun loadMore() {
        val selectedId = _selectedChannelId.value
        val totalSubs = _subscriptions.value.size
        
        if (selectedId == null) {
            if (fetchedChannelsIndex >= totalSubs || _isThoroughSearching.value) return
        } else {
            val feedState = _channelFeedsCache[selectedId]?.value ?: return
            if (feedState.isLoadingMore || feedState.nextPage == null) return
        }

        channelFetchJob?.cancel()
        channelFetchJob = viewModelScope.launch {
            val stateFlow = if (selectedId == null) _allFeedState else _channelFeedsCache[selectedId]!!
            stateFlow.update { it.copy(isLoadingMore = true) }
            fetchSubscriptionsFeed(isRefresh = false)
            stateFlow.update { it.copy(isLoadingMore = false) }
        }
    }

    private suspend fun fetchSubscriptionsFeed(isRefresh: Boolean) {
        val selectedId = _selectedChannelId.value
        val stateFlow = if (selectedId == null) _allFeedState else _channelFeedsCache.getOrPut(selectedId) { MutableStateFlow(FeedState()) }
        
        try {
            val allSubscriptions = _subscriptions.value
            if (allSubscriptions.isEmpty()) {
                stateFlow.update { it.copy(videos = emptyList()) }
                return
            }

            val newVideos = mutableListOf<VideoItem>()
            var updatedNextPage: Page? = null
            
            if (selectedId != null) {
                val currentNextPage = if (isRefresh) null else stateFlow.value.nextPage
                
                if (isRefresh || currentNextPage != null) {
                    if (isRefresh) {
                        val details = videoRepository.getChannelDetails(selectedId)
                        updatedNextPage = details.nextVideosPage
                        newVideos.addAll(details.videos.filter(::isSubscriptionEligibleVideo))

                        var skips = 0
                        var pageCursor = updatedNextPage
                        while (newVideos.isEmpty() && pageCursor != null && skips < MAX_SHORT_ONLY_PAGE_SKIPS) {
                            val nextResult = videoRepository.fetchNextChannelVideosPage(selectedId, pageCursor)
                            pageCursor = nextResult.nextPage
                            updatedNextPage = pageCursor
                            newVideos.addAll(nextResult.items.filter(::isSubscriptionEligibleVideo))
                            skips++
                        }

                        if (newVideos.isEmpty()) {
                            val longFormFallback = videoRepository.getChannelLongFormVideos(selectedId, limit = 30)
                                .filter(::isSubscriptionEligibleVideo)
                            newVideos.addAll(longFormFallback)
                        }
                    } else {
                        var pageToFetch = currentNextPage
                        var attempts = 0
                        while (newVideos.isEmpty() && pageToFetch != null && attempts <= MAX_SHORT_ONLY_PAGE_SKIPS) {
                            val result = videoRepository.fetchNextChannelVideosPage(selectedId, pageToFetch)
                            pageToFetch = result.nextPage
                            updatedNextPage = pageToFetch
                            newVideos.addAll(result.items.filter(::isSubscriptionEligibleVideo))
                            attempts++
                        }
                    }
                }
            } else {
                val channelsToFetch = if (isRefresh) {
                    allSubscriptions.take(CHUNK_SIZE.coerceAtMost(50))
                } else {
                    val chunk = allSubscriptions.drop(fetchedChannelsIndex).take(CHUNK_SIZE)
                    if (chunk.isEmpty()) return
                    fetchedChannelsIndex += CHUNK_SIZE
                    chunk
                }

                coroutineScope {
                    val deferredVideos = channelsToFetch.map { sub ->
                        async(Dispatchers.IO) {
                            try {
                                val longForm = videoRepository.getChannelLongFormVideos(sub.channelId, limit = 10)
                                    .filter(::isSubscriptionEligibleVideo)
                                if (longForm.isNotEmpty()) {
                                    longForm.take(10)
                                } else {
                                    videoRepository.getChannelDetails(sub.channelId).videos
                                        .filter(::isSubscriptionEligibleVideo)
                                        .take(10)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                    }
                    newVideos.addAll(deferredVideos.awaitAll().flatten())
                }
            }

            stateFlow.update { state ->
                val cleanExisting = state.videos.filter(::isSubscriptionEligibleVideo)
                val cleanNew = newVideos.filter(::isSubscriptionEligibleVideo)
                val updatedVideos = if (isRefresh) {
                    if (selectedId != null) cleanNew else {
                        (cleanExisting + cleanNew).distinctBy { it.id }.sortedByDescending { it.rawUploadDate ?: 0L }
                    }
                } else {
                    val sortedNew = cleanNew
                        .filter { nv -> cleanExisting.none { it.id == nv.id } }
                        .sortedByDescending { it.rawUploadDate ?: 0L }
                    cleanExisting + sortedNew
                }
                
                state.copy(
                    videos = updatedVideos.take(1000),
                    nextPage = if (selectedId != null) updatedNextPage else state.nextPage
                )
            }

            // Phase 1: Silent Cache Update for specific channel or All
            val cacheKey = if (selectedId != null) "subs_channel_$selectedId" else "subs_all"
            libraryRepository.updateCachedFeed(cacheKey, stateFlow.value.videos)
            
        } catch (e: Exception) {
            stateFlow.update { it.copy(error = PlayTubeError.fromThrowable(e)) }
        }
    }

    fun toggleFavorite(video: VideoItem) {
        viewModelScope.launch {
            val isFavorite = libraryRepository.isFavorite(video.id).first()
            toggleFavoriteUseCase(
                favorite = FavoriteEntity(
                    videoId = video.id,
                    title = video.title,
                    thumbnailUrl = video.thumbnailUrl,
                    uploaderName = video.uploaderName,
                    duration = video.duration,
                    viewCount = video.viewCount,
                    uploadDate = video.uploadDate
                ),
                uploaderUrl = video.uploaderUrl
            )
            _snackbarMessage.emit(if (isFavorite) "Removed from Liked Videos" else "Added to Liked Videos")
        }
    }

    fun prepareDownload(video: VideoItem) {
        viewModelScope.launch {
            // Optimistic Cache Check
            val cachedBundle = videoRepository.getCachedStreamBundle(video.id)
            if (cachedBundle != null && !cachedBundle.videoStreams.isEmpty()) {
                _downloadState.value = DownloadDialogState.ShowDialog(video, cachedBundle)
                return@launch
            }

            _downloadState.value = DownloadDialogState.Loading(video)
            getVideoStreamsUseCase(video.id)
                .onSuccess { bundle ->
                    _downloadState.value = DownloadDialogState.ShowDialog(video, bundle)
                }
                .onFailure {
                    _downloadState.value = DownloadDialogState.Idle
                }
        }
    }

    private fun selectSubtitleTrack(subtitles: List<com.arslandaim.playtube.domain.model.SubtitleItem>, preferredLang: String?): com.arslandaim.playtube.domain.model.SubtitleItem? {
        if (subtitles.isEmpty()) return null
        if (!preferredLang.isNullOrBlank()) {
            val match = subtitles.find { 
                it.languageTag.equals(preferredLang, ignoreCase = true) || 
                it.languageTag.startsWith(preferredLang, ignoreCase = true) 
            }
            if (match != null) return match
        }
        return subtitles.find { it.languageTag.startsWith("en", ignoreCase = true) }
            ?: subtitles.find { !it.isAutoGenerated }
            ?: subtitles.first()
    }

    fun download(video: VideoItem, bundle: StreamBundle, url: String?, quality: String?, format: String?, isAdaptive: Boolean, downloadSubtitles: Boolean = false) {
        viewModelScope.launch {
            val audioUrl = if (isAdaptive) {
                val isWebm = format?.contains("webm", ignoreCase = true) == true
                val compatibleStreams = bundle.audioStreams.filter { audio ->
                    if (isWebm) {
                        audio.format.contains("webm", ignoreCase = true) || 
                        audio.format.contains("opus", ignoreCase = true)
                    } else {
                        audio.format.contains("m4a", ignoreCase = true) || 
                        audio.format.contains("aac", ignoreCase = true)
                    }
                }

                compatibleStreams.filter { it.trackType == "ORIGINAL" }
                    .maxByOrNull { it.quality.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
                    ?.url ?: compatibleStreams.maxByOrNull { it.quality.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }?.url
            } else null

            // Fallback to standalone progressive stream if adaptive audio pairing fails
            val finalUrl = if (isAdaptive && audioUrl == null) {
                bundle.videoStreams.find { !it.isAdaptive }?.url ?: url
            } else url

            val finalIsAdaptive = isAdaptive && audioUrl != null
            val preferredLang = preferencesManager.preferredSubtitleLanguage.first()
            val selectedSubtitle = if (downloadSubtitles) selectSubtitleTrack(bundle.subtitles, preferredLang) else null

            downloadVideoUseCase(
                videoId = video.id,
                url = finalUrl,
                title = video.title,
                thumbnailUrl = video.thumbnailUrl,
                uploaderName = video.uploaderName,
                quality = quality,
                format = format,
                audioUrl = if (finalIsAdaptive) audioUrl else null,
                subtitleUrl = selectedSubtitle?.url,
                subtitleLanguage = selectedSubtitle?.languageTag
            )
            _snackbarMessage.emit("Downloading started")
            _downloadState.value = DownloadDialogState.Idle
        }
    }

    fun dismissDownloadDialog() {
        _downloadState.value = DownloadDialogState.Idle
    }

    fun setSubscriptionNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSubscriptionNotificationsEnabled(enabled)
            val interval = preferencesManager.subscriptionCheckIntervalMinutes.first()
            notificationWorkScheduler.scheduleSubscriptionCheck(
                enabled = enabled,
                intervalMinutes = interval,
                updateExisting = false
            )
        }
    }

    fun toggleChannelNotifications(subscription: SubscriptionEntity) {
        viewModelScope.launch {
            val newEnabled = !subscription.notificationsEnabled
            libraryRepository.setChannelNotificationsEnabled(subscription.channelId, newEnabled)
            if (newEnabled) {
                val globalEnabled = preferencesManager.isSubscriptionNotificationsEnabled.first()
                if (!globalEnabled) {
                    preferencesManager.setSubscriptionNotificationsEnabled(true)
                }
                val interval = preferencesManager.subscriptionCheckIntervalMinutes.first()
                notificationWorkScheduler.scheduleSubscriptionCheck(
                    enabled = true,
                    intervalMinutes = interval,
                    updateExisting = false
                )
            }
            _snackbarMessage.emit(
                if (newEnabled) "Notifications enabled for ${subscription.name}"
                else "Notifications muted for ${subscription.name}"
            )
        }
    }
}

@androidx.compose.runtime.Immutable
data class FeedState(
    val videos: List<VideoItem> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: PlayTubeError? = null,
    val nextPage: Page? = null
)

@androidx.compose.runtime.Immutable
data class SubscriptionsFeedUIState(
    val selectedChannelId: String? = null,
    val subscriptions: List<SubscriptionEntity> = emptyList(),
    val activeFeed: FeedState = FeedState(),
    val isThoroughSearching: Boolean = false,
    val thoroughSearchProgress: Float = 0f
)
