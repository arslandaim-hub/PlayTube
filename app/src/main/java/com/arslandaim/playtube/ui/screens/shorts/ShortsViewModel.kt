/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.network.ClientGateTracker
import com.arslandaim.playtube.di.ApplicationScope
import com.arslandaim.playtube.domain.model.CommentItem
import com.arslandaim.playtube.ui.screens.player.CommentRepliesThreadState
import com.arslandaim.playtube.domain.model.ShortMetadata
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject

@UnstableApi
@HiltViewModel
class ShortsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shortsRepository: ShortsRepository,
    private val videoRepository: VideoRepository,
    libraryRepository: LibraryRepository,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val toggleSubscriptionUseCase: ToggleSubscriptionUseCase,
    private val getVideoStreamsUseCase: GetVideoStreamsUseCase,
    private val downloadVideoUseCase: DownloadVideoUseCase,
    private val imageLoader: ImageLoader,
    private val connectivityObserver: ConnectivityObserver,
    private val clientGateTracker: ClientGateTracker,
    @ApplicationScope private val externalScope: CoroutineScope,
    val playerPool: ShortsPlayerPool
) : ViewModel() {

    companion object {
        private const val TAG = "ShortsViewModel"
        private const val PAGINATION_THRESHOLD = 6
        private const val STREAM_PREFETCH_WINDOW = 1
        private const val MAX_RECOVERY_ATTEMPTS = 2
        private const val CACHE_PRUNE_RADIUS = 15
    }

    private val _shorts = MutableStateFlow<List<VideoItem>>(emptyList())
    val shorts: StateFlow<List<VideoItem>> = _shorts.asStateFlow()

    private val _metadataMap = MutableStateFlow<Map<String, ShortMetadata>>(emptyMap())
    val metadataMap: StateFlow<Map<String, ShortMetadata>> = _metadataMap.asStateFlow()

    private val _isInitialLoading = MutableStateFlow(true)
    val isInitialLoading: StateFlow<Boolean> = _isInitialLoading.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _paginationError = MutableStateFlow(false)
    val paginationError: StateFlow<Boolean> = _paginationError.asStateFlow()

    private val _feedError = MutableStateFlow<String?>(null)
    val feedError: StateFlow<String?> = _feedError.asStateFlow()

    private val _activeIndex = MutableStateFlow(0)
    val activeIndex: StateFlow<Int> = _activeIndex.asStateFlow()

    // Live Room-backed Likes (Favorites) and Subscriptions
    val likedVideoIds: StateFlow<Set<String>> = libraryRepository.getFavorites()
        .map { list -> list.mapTo(HashSet()) { it.videoId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val subscribedKeys: StateFlow<Set<String>> = libraryRepository.getSubscriptions()
        .map { list ->
            buildSet {
                list.forEach { sub ->
                    add(sub.channelId)
                    VideoUtils.extractChannelId(sub.channelId)?.let { add(it) }
                    if (sub.name.isNotBlank()) add(sub.name.lowercase())
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // Tracks optimistic +1 / -1 like count adjustment for Shorts toggled during this session
    private val _sessionLikeDelta = MutableStateFlow<Map<String, Int>>(emptyMap())
    val sessionLikeDelta: StateFlow<Map<String, Int>> = _sessionLikeDelta.asStateFlow()

    private val _dislikedVideoIds = MutableStateFlow<Set<String>>(emptySet())
    val dislikedVideoIds: StateFlow<Set<String>> = _dislikedVideoIds.asStateFlow()

    // Comments Sheet State
    private val _commentsState = MutableStateFlow(ShortsCommentsState())
    val commentsState: StateFlow<ShortsCommentsState> = _commentsState.asStateFlow()

    // Download Dialog State
    private val _downloadState = MutableStateFlow<DownloadDialogState>(DownloadDialogState.Idle)
    val downloadState: StateFlow<DownloadDialogState> = _downloadState.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _advanceToNextEvent = MutableSharedFlow<Int>(extraBufferCapacity = 2)
    val advanceToNextEvent: SharedFlow<Int> = _advanceToNextEvent.asSharedFlow()

    /**
     * Pending programmatic pager jump (Home shelf tap, deep link, refresh).
     *
     * Modeled as state (not a one-shot SharedFlow event) so the request survives until the pager is
     * composed and actually collecting. Previously the jump was emitted from the ON_RESUME lifecycle
     * callback before the pager's LaunchedEffect started collecting, so it was silently dropped and the
     * restored pager page (the Short the user left watching) took over playback.
     */
    private val _pendingScrollRequest = MutableStateFlow<ShortsScrollRequest?>(null)
    val pendingScrollRequest: StateFlow<ShortsScrollRequest?> = _pendingScrollRequest.asStateFlow()
    private var scrollRequestToken = 0L

    private val loadMoreMutex = Mutex()
    private val prefetchSemaphore = Semaphore(1)
    private val resolvedBundles = mutableMapOf<String, StreamBundle>()
    private val inFlightResolutions = HashSet<String>()
    private val recoveryCounts = mutableMapOf<String, Int>()
    private var activeTrackedVideo: VideoItem? = null
    private var lastActivatedVideoId: String? = null
    private var activePlaySegmentStartMs: Long = 0L
    private var activePlayAccumulatedMs: Long = 0L
    private var activeTrackedDurationMs: Long = 0L
    private var lastHandledInitialVideoId: String? = null
    private var initialLoadJob: Job? = null
    private var refreshJob: Job? = null
    private var stagedFeedFillJob: Job? = null
    private var loadMoreJob: Job? = null
    private var handledStaleSinceResume: Boolean = false
    private var commentsJob: Job? = null
    private val replyJobs = mutableMapOf<String, Job>()
    private var stalledShortVideoId: String? = null
    private var feedStalledOffline: Boolean = false

    init {
        observePlayerErrors()
        observeActivePlaybackTime()
        observeConnectivity()
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            connectivityObserver.observe().collect { status ->
                if (status != ConnectivityObserver.Status.Available) return@collect

                if (feedStalledOffline && _shorts.value.isEmpty() && initialLoadJob?.isActive != true) {
                    feedStalledOffline = false
                    loadInitialFeed(lastHandledInitialVideoId)
                    return@collect
                }

                val pendingVideoId = stalledShortVideoId ?: return@collect
                stalledShortVideoId = null
                val activeShort = _shorts.value.getOrNull(_activeIndex.value)
                val targetVideo = if (activeShort?.id == pendingVideoId) {
                    activeShort
                } else {
                    _shorts.value.firstOrNull { it.id == pendingVideoId }
                } ?: return@collect

                recoveryCounts[targetVideo.id] = 0
                val isActive = activeShort?.id == targetVideo.id
                resolveAndPrepareShort(targetVideo, isActive = isActive, forceRefresh = true)
            }
        }
    }

    private fun observeActivePlaybackTime() {
        viewModelScope.launch {
            playerPool.isPlaying.collect { playing ->
                if (activeTrackedVideo == null) {
                    activePlaySegmentStartMs = 0L
                    return@collect
                }
                if (playing) {
                    if (activePlaySegmentStartMs == 0L) {
                        activePlaySegmentStartMs = System.currentTimeMillis()
                    }
                } else {
                    if (activePlaySegmentStartMs > 0L) {
                        activePlayAccumulatedMs += (System.currentTimeMillis() - activePlaySegmentStartMs).coerceAtLeast(0L)
                        activePlaySegmentStartMs = 0L
                    }
                }
            }
        }
        viewModelScope.launch {
            playerPool.durationMs.collect { dur ->
                if (dur > 0L && activeTrackedVideo != null) {
                    activeTrackedDurationMs = dur
                }
            }
        }
    }

    private fun isSessionRefreshInFlight(): Boolean {
        return stagedFeedFillJob?.isActive == true ||
            initialLoadJob?.isActive == true ||
            refreshJob?.isActive == true
    }

    fun initialize(initialVideoId: String? = null) {
        if (consumeAndOpenStagedShort()) return
        val cleanInitialId = initialVideoId?.trim()?.takeIf { it.length == 11 }
        if (_shorts.value.isNotEmpty()) {
            if (cleanInitialId != null && cleanInitialId != lastHandledInitialVideoId) {
                openSpecificShort(cleanInitialId)
            } else if (shortsRepository.isSessionStale() && !handledStaleSinceResume && !isSessionRefreshInFlight()) {
                handledStaleSinceResume = true
                refreshFeed()
            }
            return
        }
        if (initialLoadJob?.isActive == true && cleanInitialId == lastHandledInitialVideoId) {
            return
        }
        lastHandledInitialVideoId = cleanInitialId
        if (shortsRepository.isSessionStale()) {
            handledStaleSinceResume = true
        }
        loadInitialFeed(cleanInitialId)
    }

    fun onScreenResumed() {
        if (consumeAndOpenStagedShort()) return
        if (_shorts.value.isNotEmpty() &&
            shortsRepository.isSessionStale() &&
            !handledStaleSinceResume &&
            !isSessionRefreshInFlight()
        ) {
            handledStaleSinceResume = true
            refreshFeed()
            return
        }
        val current = _shorts.value.getOrNull(_activeIndex.value)
        if (current != null && activeTrackedVideo?.id != current.id) {
            beginTrackingVideo(current)
        }
    }

    fun onScreenPaused() {
        handledStaleSinceResume = false
        flushActiveWatchEngagement()
    }

    /**
     * Opens a Short staged from the Home shelf (if any) immediately, so the Shorts pager is composed
     * directly on the tapped page instead of briefly restoring the previously watched one.
     * Safe to call when nothing is staged (returns false).
     */
    fun openPendingStagedShort(): Boolean = consumeAndOpenStagedShort()

    /**
     * Called by the UI once it has processed [pendingScrollRequest] with the given [token].
     */
    fun onScrollRequestHandled(token: Long) {
        _pendingScrollRequest.update { current -> if (current?.token == token) null else current }
    }

    private fun requestScrollTo(index: Int) {
        val videoId = _shorts.value.getOrNull(index)?.id ?: return
        scrollRequestToken += 1
        _pendingScrollRequest.value = ShortsScrollRequest(
            videoId = videoId,
            page = index,
            token = scrollRequestToken
        )
    }

    private fun consumeAndOpenStagedShort(): Boolean {
        val staged = shortsRepository.consumeStagedShort() ?: return false
        openStagedShort(staged)
        return true
    }

    /**
     * Immediately opens a [VideoItem] tapped from the Home screen Shorts shelf with full metadata
     * (zero "Loading..." placeholder), anchoring it at index 0 of a fresh unseen feed so swiping
     * down continues into new Shorts instead of replaying previously watched Shorts.
     */
    fun openStagedShort(video: VideoItem) {
        val normalized = video.copy(isShort = true)
        lastHandledInitialVideoId = normalized.id
        openAnchoredShortFeed(normalized)
    }

    /**
     * Opens a Short tapped from a Channel's Shorts tab, anchoring [selectedShort] at index 0 and
     * queueing the remaining Shorts from that channel right behind it before seamlessly continuing
     * into the global unseen Shorts feed.
     */
    fun openChannelShort(selectedShort: VideoItem, channelShorts: List<VideoItem>) {
        val anchor = selectedShort.copy(isShort = true)
        lastHandledInitialVideoId = anchor.id

        val orderedQueue = buildList {
            add(anchor)
            val anchorIdx = channelShorts.indexOfFirst { it.id == anchor.id }
            val orderedPeers = if (anchorIdx >= 0) {
                channelShorts.drop(anchorIdx + 1) + channelShorts.take(anchorIdx)
            } else {
                channelShorts
            }
            val seen = hashSetOf(anchor.id)
            for (peer in orderedPeers) {
                if (size >= 30) break
                if (peer.id.isNotBlank() && seen.add(peer.id)) {
                    add(peer.copy(isShort = true))
                }
            }
        }

        openAnchoredShortFeed(anchor = anchor, trailingQueue = orderedQueue.drop(1))
    }

    /**
     * Anchors the Shorts pager at index 0 on [anchor] (optionally followed immediately by
     * [trailingQueue], e.g. from a channel's Shorts tab) and populates a fresh, unseen continuation
     * batch right behind it.
     *
     * - On a warm, non-stale session (e.g., after scrolling ~20 Shorts, returning to Home, and
     *   tapping a Home Short), previously served Shorts are discarded from the pager while
     *   preserving [ShortsRepository]'s session `seenVideoIds` and active cursors, then
     *   [ShortsRepository.loadMoreShorts] fills subsequent indices with strictly unseen Shorts.
     * - On a stale session (post close-and-reopen) or cold/refreshing feed, the session is reset
     *   if stale and [ShortsRepository.loadInitialShorts] populates the continuation feed.
     */
    private fun openAnchoredShortFeed(
        anchor: VideoItem,
        trailingQueue: List<VideoItem> = emptyList()
    ) {
        val currentList = _shorts.value
        val wasSessionStale = shortsRepository.isSessionStale()
        val shouldResetStaleSession = wasSessionStale && !handledStaleSinceResume
        val wasColdOrRefreshing = currentList.isEmpty() || refreshJob?.isActive == true

        // Preserve any already-resolved stream/metadata for the tapped Short for instant playback.
        val cachedAnchorBundle = resolvedBundles[anchor.id]
        val cachedAnchorMetadata = _metadataMap.value[anchor.id]

        val initialBatch = buildList(1 + trailingQueue.size) {
            add(anchor)
            val seen = hashSetOf(anchor.id)
            for (item in trailingQueue) {
                if (item.id.isNotBlank() && seen.add(item.id)) {
                    add(item)
                }
            }
        }

        // Mark the tapped Short, queued channel Shorts, and previously served Shorts as seen so the
        // follow-up batch never replays videos the user already scrolled through or queued.
        initialBatch.forEach { shortsRepository.markVideoSeen(it.id) }
        currentList.forEach { shortsRepository.markVideoSeen(it.id) }

        if (shouldResetStaleSession) {
            handledStaleSinceResume = true
        }

        stagedFeedFillJob?.cancel()
        initialLoadJob?.cancel()
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        _isRefreshing.value = false
        flushActiveWatchEngagement()
        playerPool.reset()
        lastActivatedVideoId = null
        resolvedBundles.clear()
        if (cachedAnchorBundle != null) {
            resolvedBundles[anchor.id] = cachedAnchorBundle
        }
        recoveryCounts.clear()
        _metadataMap.value = if (cachedAnchorMetadata != null) {
            mapOf(anchor.id to cachedAnchorMetadata)
        } else {
            emptyMap()
        }
        _feedError.value = null
        _paginationError.value = false
        _isInitialLoading.value = false

        _shorts.value = initialBatch
        _activeIndex.value = 0
        requestScrollTo(0)
        // Start playback immediately without triggering an extra loadMoreShorts() before
        // stagedFeedFillJob populates the continuation batch.
        settlePage(0, allowPagination = false)
        if (initialBatch.size > 1) {
            prefetchUpcomingWindow(0)
        }

        stagedFeedFillJob = viewModelScope.launch {
            loadMoreMutex.withLock {
                _isLoadingMore.value = true
                _paginationError.value = false
                try {
                    val fresh = when {
                        shouldResetStaleSession -> {
                            shortsRepository.resetSession()
                            initialBatch.forEach { shortsRepository.markVideoSeen(it.id) }
                            shortsRepository.loadInitialShorts(null)
                        }
                        wasColdOrRefreshing -> {
                            initialBatch.forEach { shortsRepository.markVideoSeen(it.id) }
                            shortsRepository.loadInitialShorts(null)
                        }
                        else -> {
                            val more = shortsRepository.loadMoreShorts()
                            if (more.isNotEmpty()) more else shortsRepository.loadInitialShorts(null)
                        }
                    }
                    var added: List<VideoItem> = emptyList()
                    if (fresh.isNotEmpty()) {
                        _shorts.update { existing ->
                            val existingIds = existing.mapTo(HashSet()) { it.id }
                            added = fresh.filter { it.id !in existingIds }
                            existing + added
                        }
                    }
                    if (added.isNotEmpty()) {
                        prefetchUpcomingWindow(_activeIndex.value)
                    } else {
                        _paginationError.value = true
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PTLog.w(TAG, "Failed to populate Shorts feed after anchored Short: ${e.message}")
                    _paginationError.value = true
                } finally {
                    _isLoadingMore.value = false
                }
            }
        }
    }

    private fun beginTrackingVideo(video: VideoItem) {
        activeTrackedVideo = video
        activePlayAccumulatedMs = 0L
        activeTrackedDurationMs = if (video.duration > 0L) video.duration * 1000L else 0L
        activePlaySegmentStartMs = if (playerPool.isPlaying.value) System.currentTimeMillis() else 0L
    }

    private fun openSpecificShort(videoId: String) {
        lastHandledInitialVideoId = videoId
        val anchor = _shorts.value.firstOrNull { it.id == videoId } ?: VideoItem(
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
        openAnchoredShortFeed(anchor)
    }

    fun loadInitialFeed(initialVideoId: String? = null) {
        stagedFeedFillJob?.cancel()
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        initialLoadJob?.cancel()
        initialLoadJob = viewModelScope.launch {
            _isInitialLoading.value = true
            _feedError.value = null
            lastActivatedVideoId = null
            try {
                val initial = shortsRepository.loadInitialShorts(initialVideoId)
                if (initial.isEmpty()) {
                    _feedError.value = "No Shorts available right now. Check your connection and retry."
                } else {
                    _shorts.value = initial
                    _activeIndex.value = 0
                    prefetchThumbnails(initial.take(4))
                    onPageSettled(0)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e(TAG, "Failed to load initial Shorts feed", e)
                val mapped = PlayTubeError.fromThrowable(e)
                if (mapped.isNetworkRelated || !connectivityObserver.isConnectedNow()) {
                    feedStalledOffline = true
                }
                _feedError.value = mapped.getMessage()
            } finally {
                _isInitialLoading.value = false
            }
        }
    }

    fun refreshFeed() {
        if (refreshJob?.isActive == true) return
        stagedFeedFillJob?.cancel()
        loadMoreJob?.cancel()
        initialLoadJob?.cancel()
        handledStaleSinceResume = true
        refreshJob = viewModelScope.launch {
            val hadExistingFeed = _shorts.value.isNotEmpty()
            flushActiveWatchEngagement()
            playerPool.pauseAll()
            _isRefreshing.value = true
            if (!hadExistingFeed) {
                _isInitialLoading.value = true
            }
            _feedError.value = null
            _paginationError.value = false
            try {
                shortsRepository.resetSession()
                val fresh = shortsRepository.loadInitialShorts(null)
                if (fresh.isEmpty()) {
                    if (hadExistingFeed) {
                        _snackbarMessage.tryEmit("Could not load fresh Shorts right now")
                    } else {
                        _feedError.value = "Could not load fresh Shorts. Please retry."
                    }
                } else {
                    playerPool.reset()
                    lastActivatedVideoId = null
                    resolvedBundles.clear()
                    recoveryCounts.clear()
                    _metadataMap.value = emptyMap()
                    _shorts.value = fresh
                    _activeIndex.value = 0
                    requestScrollTo(0)
                    prefetchThumbnails(fresh.take(4))
                    onPageSettled(0)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.e(TAG, "Failed to refresh Shorts feed", e)
                val mapped = PlayTubeError.fromThrowable(e)
                if (hadExistingFeed) {
                    _snackbarMessage.tryEmit(mapped.getMessage())
                } else {
                    if (mapped.isNetworkRelated || !connectivityObserver.isConnectedNow()) {
                        feedStalledOffline = true
                    }
                    _feedError.value = mapped.getMessage()
                }
            } finally {
                _isRefreshing.value = false
                _isInitialLoading.value = false
            }
        }
    }

    /**
     * Called when the VerticalPager settles on [index].
     * Coordinates immediate playback handoff, standby `n+1` preloading,
     * sliding-window StreamBundle prefetching (`n+1..n+4`), cache pruning, and proactive pagination.
     */
    fun onPageSettled(index: Int) {
        settlePage(index, allowPagination = true)
    }

    private fun settlePage(index: Int, allowPagination: Boolean) {
        val list = _shorts.value
        if (index !in list.indices) return
        val current = list[index]
        val alreadyActive = (lastActivatedVideoId == current.id && _activeIndex.value == index)

        if (activeTrackedVideo?.id != current.id) {
            flushActiveWatchEngagement()
            beginTrackingVideo(current)
        }
        _activeIndex.value = index

        if (!alreadyActive) {
            lastActivatedVideoId = current.id
            val cachedBundle = resolvedBundles[current.id]

            // 1. Immediate player activation (instant promotion if preloaded in standby slot!)
            playerPool.activate(current.id, cachedBundle)

            // 2. If active Short's StreamBundle isn't resolved yet, resolve it at top priority
            if (cachedBundle == null) {
                resolveAndPrepareShort(current, isActive = true)
            } else {
                publishMetadataFromBundle(current.id, cachedBundle)
            }
        }

        // 3 & 4. Preload standby (n+1), prefetch n+1..n+4 bundles & thumbnails
        prefetchUpcomingWindow(index)

        // 5. Bound memory caches to a sliding window around the current page
        pruneCachesAround(index, list)

        // 6. Proactively paginate well before the user reaches the end
        val remaining = list.lastIndex - index
        if (allowPagination && remaining <= PAGINATION_THRESHOLD && stagedFeedFillJob?.isActive != true) {
            loadMoreShorts()
        }
    }

    private fun prefetchUpcomingWindow(index: Int) {
        val list = _shorts.value
        if (index !in list.indices) return
        val prefetchEnd = (index + STREAM_PREFETCH_WINDOW).coerceAtMost(list.lastIndex)
        for (i in (index + 1)..prefetchEnd) {
            val upcoming = list[i]
            val isImmediateNext = (i == index + 1)
            val existing = resolvedBundles[upcoming.id]
            if (existing != null) {
                if (isImmediateNext) {
                    playerPool.preloadNext(upcoming.id, existing)
                }
            } else {
                prefetchShortStream(upcoming, preloadIntoStandby = isImmediateNext)
            }
        }

        val upcomingThumbs = list.subList((index + 1).coerceAtMost(list.size), (index + 4).coerceAtMost(list.size))
        if (upcomingThumbs.isNotEmpty()) {
            prefetchThumbnails(upcomingThumbs)
        }
    }

    private fun pruneCachesAround(activeIdx: Int, list: List<VideoItem>) {
        if (list.size <= CACHE_PRUNE_RADIUS * 2 + 2) return
        val start = (activeIdx - CACHE_PRUNE_RADIUS).coerceAtLeast(0)
        val end = (activeIdx + CACHE_PRUNE_RADIUS).coerceAtMost(list.lastIndex)
        val retainIds = HashSet<String>(end - start + 2)
        for (i in start..end) {
            retainIds.add(list[i].id)
        }
        resolvedBundles.keys.retainAll(retainIds)
        recoveryCounts.keys.retainAll(retainIds)
        _metadataMap.update { map ->
            if (map.size > retainIds.size + 4) map.filterKeys { it in retainIds } else map
        }
        playerPool.pruneTrackingCaches(retainIds)
    }

    fun retryLoadMore() {
        loadMoreShorts()
    }

    private fun loadMoreShorts() {
        loadMoreJob = viewModelScope.launch {
            if (!loadMoreMutex.tryLock()) return@launch
            try {
                _isLoadingMore.value = true
                _paginationError.value = false
                val more = shortsRepository.loadMoreShorts()
                if (more.isNotEmpty()) {
                    _shorts.update { existing ->
                        val existingIds = existing.mapTo(HashSet()) { it.id }
                        val trulyNew = more.filter { it.id !in existingIds }
                        existing + trulyNew
                    }
                    // Immediately prefetch stream for the newly appended immediate-next item if user was near end
                    val currentIdx = _activeIndex.value
                    val updatedList = _shorts.value
                    val nextIdx = currentIdx + 1
                    if (nextIdx in updatedList.indices) {
                        val nextItem = updatedList[nextIdx]
                        val existingBundle = resolvedBundles[nextItem.id]
                        if (existingBundle != null) {
                            playerPool.preloadNext(nextItem.id, existingBundle)
                        } else {
                            prefetchShortStream(nextItem, preloadIntoStandby = true)
                        }
                    }
                    prefetchThumbnails(more.take(3))
                } else {
                    _paginationError.value = true
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Pagination failed: ${e.message}")
                _paginationError.value = true
            } finally {
                _isLoadingMore.value = false
                loadMoreMutex.unlock()
            }
        }
    }

    private fun resolveAndPrepareShort(video: VideoItem, isActive: Boolean, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _metadataMap.update { map ->
                val prev = map[video.id] ?: ShortMetadata(videoId = video.id)
                map + (video.id to prev.copy(isLoading = true, errorMessage = null))
            }
            try {
                val bundle = withContext(Dispatchers.IO) {
                    videoRepository.getStreamBundle(video.id, forceRefresh = forceRefresh)
                }
                resolvedBundles[video.id] = bundle
                shortsRepository.ingestRelatedShorts(bundle.relatedVideos)
                publishMetadataFromBundle(video.id, bundle)

                // If still active, start playback immediately
                val currentShortId = _shorts.value.getOrNull(_activeIndex.value)?.id
                if (isActive && currentShortId == video.id) {
                    playerPool.onStreamResolved(video.id, bundle, forceReload = forceRefresh)
                } else {
                    val nextShortId = _shorts.value.getOrNull(_activeIndex.value + 1)?.id
                    if (nextShortId == video.id) {
                        playerPool.preloadNext(video.id, bundle)
                    }
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to resolve Short ${video.id}: ${e.message}")
                val mapped = PlayTubeError.fromThrowable(e)
                val waitingForInternet = mapped.isNetworkRelated && !connectivityObserver.isConnectedNow()
                if (waitingForInternet && isActive) {
                    stalledShortVideoId = video.id
                }
                _metadataMap.update { map ->
                    val prev = map[video.id] ?: ShortMetadata(videoId = video.id)
                    map + (video.id to prev.copy(
                        isLoading = false,
                        isStreamReady = false,
                        errorMessage = if (waitingForInternet) "Waiting for internet connection…" else mapped.getMessage()
                    ))
                }
            }
        }
    }

    private fun prefetchShortStream(video: VideoItem, preloadIntoStandby: Boolean) {
        if (resolvedBundles.containsKey(video.id)) return
        if (clientGateTracker.isBotCheckCooldownActive()) {
            PTLog.d(TAG, "Skipping Short prefetch for ${video.id} (bot-check cooldown active)")
            return
        }
        synchronized(inFlightResolutions) {
            if (!inFlightResolutions.add(video.id)) return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                prefetchSemaphore.withPermit {
                    val cached = videoRepository.getCachedStreamBundle(video.id)
                    if (cached == null && clientGateTracker.isBotCheckCooldownActive()) {
                        return@withPermit
                    }
                    val bundle = cached ?: videoRepository.getStreamBundle(video.id, forceRefresh = false)
                    withContext(Dispatchers.Main.immediate) {
                        resolvedBundles[video.id] = bundle
                        shortsRepository.ingestRelatedShorts(bundle.relatedVideos)
                        publishMetadataFromBundle(video.id, bundle)

                        val curIdx = _activeIndex.value
                        val list = _shorts.value
                        if (list.getOrNull(curIdx)?.id == video.id) {
                            playerPool.onStreamResolved(video.id, bundle)
                        } else if (preloadIntoStandby && list.getOrNull(curIdx + 1)?.id == video.id) {
                            playerPool.preloadNext(video.id, bundle)
                        }
                    }
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Prefetch failed for Short ${video.id}: ${e.message}")
            } finally {
                synchronized(inFlightResolutions) {
                    inFlightResolutions.remove(video.id)
                }
            }
        }
    }

    fun retryShort(video: VideoItem) {
        recoveryCounts[video.id] = 0
        resolvedBundles.remove(video.id)
        resolveAndPrepareShort(video, isActive = true, forceRefresh = true)
    }

    private fun observePlayerErrors() {
        viewModelScope.launch {
            playerPool.playbackErrors.collect { (videoId, error) ->
                val attempts = recoveryCounts.getOrDefault(videoId, 0)
                val video = _shorts.value.firstOrNull { it.id == videoId } ?: return@collect

                val isRecoverable = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED

                if (isRecoverable && !connectivityObserver.isConnectedNow()) {
                    stalledShortVideoId = videoId
                    _metadataMap.update { map ->
                        val prev = map[videoId] ?: ShortMetadata(videoId = videoId)
                        map + (videoId to prev.copy(
                            isLoading = false,
                            isStreamReady = false,
                            errorMessage = "Waiting for internet connection…"
                        ))
                    }
                } else if (isRecoverable && attempts < MAX_RECOVERY_ATTEMPTS) {
                    recoveryCounts[videoId] = attempts + 1
                    PTLog.d(TAG, "Hot-swap recovery attempt ${attempts + 1} for Short $videoId")
                    resolvedBundles.remove(videoId)
                    resolveAndPrepareShort(video, isActive = true, forceRefresh = true)
                } else {
                    val mapped = PlayTubeError.fromThrowable(error)
                    _metadataMap.update { map ->
                        val prev = map[videoId] ?: ShortMetadata(videoId = videoId)
                        map + (videoId to prev.copy(
                            isLoading = false,
                            isStreamReady = false,
                            errorMessage = mapped.getMessage()
                        ))
                    }
                }
            }
        }
    }

    private fun publishMetadataFromBundle(videoId: String, bundle: StreamBundle) {
        _metadataMap.update { map ->
            map + (videoId to ShortMetadata(
                videoId = videoId,
                title = bundle.title,
                uploaderName = bundle.uploaderName,
                uploaderUrl = bundle.uploaderUrl,
                uploaderThumbnailUrl = bundle.uploaderThumbnailUrl,
                uploaderSubscriberCount = bundle.uploaderSubscriberCount,
                description = bundle.description,
                viewCount = bundle.viewCount,
                likeCount = bundle.likeCount,
                uploadDate = bundle.uploadDate,
                isStreamReady = bundle.videoStreams.isNotEmpty(),
                isLoading = false,
                errorMessage = if (bundle.videoStreams.isEmpty()) "No playable stream found" else null
            ))
        }
    }

    private fun enrichVideoWithMetadata(video: VideoItem, bundle: StreamBundle? = resolvedBundles[video.id]): VideoItem {
        val meta = _metadataMap.value[video.id]
        return video.copy(
            title = bundle?.title?.takeIf { it.isNotBlank() }
                ?: meta?.title?.takeIf { it.isNotBlank() }
                ?: video.title,
            thumbnailUrl = bundle?.thumbnailUrl?.takeIf { it.isNotBlank() } ?: video.thumbnailUrl,
            uploaderName = bundle?.uploaderName?.takeIf { it.isNotBlank() }
                ?: meta?.uploaderName?.takeIf { it.isNotBlank() }
                ?: video.uploaderName,
            uploaderUrl = bundle?.uploaderUrl?.takeIf { it.isNotBlank() }
                ?: meta?.uploaderUrl?.takeIf { it.isNotBlank() }
                ?: video.uploaderUrl,
            uploaderThumbnailUrl = bundle?.uploaderThumbnailUrl
                ?: meta?.uploaderThumbnailUrl
                ?: video.uploaderThumbnailUrl
        )
    }

    private fun flushActiveWatchEngagement(useDetachedScope: Boolean = false) {
        val previous = activeTrackedVideo ?: return
        var totalPlayedMs = activePlayAccumulatedMs
        if (activePlaySegmentStartMs > 0L) {
            totalPlayedMs += (System.currentTimeMillis() - activePlaySegmentStartMs).coerceAtLeast(0L)
        }
        val recordedDurationMs = activeTrackedDurationMs

        activeTrackedVideo = null
        activePlaySegmentStartMs = 0L
        activePlayAccumulatedMs = 0L
        activeTrackedDurationMs = 0L

        if (totalPlayedMs < 350L) return

        val enriched = enrichVideoWithMetadata(previous)
        val durationMs = when {
            recordedDurationMs > 0L -> recordedDurationMs
            previous.duration > 0L -> previous.duration * 1000L
            else -> 30_000L
        }

        val scope = if (useDetachedScope) externalScope else viewModelScope
        scope.launch(Dispatchers.IO) {
            try {
                shortsRepository.onShortWatched(
                    video = enriched,
                    watchTimeMs = totalPlayedMs,
                    durationMs = durationMs
                )
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to flush Short watch engagement: ${e.message}")
            }
        }
    }

    private fun prefetchThumbnails(videos: List<VideoItem>) {
        videos.forEach { video ->
            val request = ImageRequest.Builder(context)
                .data(video.thumbnailUrl)
                .build()
            imageLoader.enqueue(request)
            video.uploaderThumbnailUrl?.takeIf { it.isNotBlank() }?.let { avatar ->
                imageLoader.enqueue(ImageRequest.Builder(context).data(avatar).build())
            }
        }
    }

    // --- User Actions ---

    fun toggleLike(video: VideoItem, forceLikeOnly: Boolean = false) {
        val currentlyLiked = video.id in likedVideoIds.value
        if (forceLikeOnly && currentlyLiked) return

        val willBeLiked = !currentlyLiked
        val enriched = enrichVideoWithMetadata(video)
        val relatedVideos = resolvedBundles[video.id]?.relatedVideos.orEmpty()

        // Clear dislike if liking
        if (willBeLiked) {
            _dislikedVideoIds.update { it - video.id }
        }
        _sessionLikeDelta.update { map ->
            val curDelta = map[video.id] ?: 0
            val nextDelta = if (currentlyLiked) (curDelta - 1).coerceAtLeast(-1) else (curDelta + 1).coerceAtMost(1)
            map + (video.id to nextDelta)
        }

        viewModelScope.launch(Dispatchers.IO) {
            toggleFavoriteUseCase(
                favorite = FavoriteEntity(
                    videoId = video.id,
                    title = enriched.title,
                    thumbnailUrl = enriched.thumbnailUrl,
                    uploaderName = enriched.uploaderName,
                    duration = enriched.duration,
                    viewCount = enriched.viewCount,
                    uploadDate = enriched.uploadDate
                ),
                recordForRecommendations = false
            )
            // Feed the Shorts-isolated learning algorithm & immediately queue related Shorts
            shortsRepository.onShortLiked(
                video = enriched,
                relatedVideos = relatedVideos,
                isLiked = willBeLiked
            )
        }
    }

    fun dislikeAndAdvance(video: VideoItem, currentPageIndex: Int) {
        val alreadyDisliked = video.id in _dislikedVideoIds.value
        if (alreadyDisliked) {
            _dislikedVideoIds.update { it - video.id }
            return
        }

        _dislikedVideoIds.update { it + video.id }
        val enriched = enrichVideoWithMetadata(video)

        // If previously liked, remove like
        if (video.id in likedVideoIds.value) {
            toggleLike(video)
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                shortsRepository.onShortDisliked(enriched)
            } catch (e: Exception) {
                PTLog.w(TAG, "Mark Short disliked failed: ${e.message}")
            }
        }

        _snackbarMessage.tryEmit("We'll show fewer Shorts like this")
        if (currentPageIndex + 1 < _shorts.value.size) {
            _advanceToNextEvent.tryEmit(currentPageIndex + 1)
        }
    }

    fun toggleSubscribe(video: VideoItem) {
        val meta = _metadataMap.value[video.id]
        val uploaderUrl = meta?.uploaderUrl?.takeIf { it.isNotBlank() }
            ?: video.uploaderUrl?.takeIf { it.isNotBlank() }
            ?: return
        val channelId = VideoUtils.extractChannelId(uploaderUrl) ?: uploaderUrl
        val channelName = meta?.uploaderName?.takeIf { it.isNotBlank() } ?: video.uploaderName
        val avatarUrl = meta?.uploaderThumbnailUrl ?: video.uploaderThumbnailUrl
        val subCount = meta?.uploaderSubscriberCount ?: video.subscriberCount

        viewModelScope.launch(Dispatchers.IO) {
            toggleSubscriptionUseCase(
                SubscriptionEntity(
                    channelId = channelId,
                    name = channelName,
                    thumbnailUrl = avatarUrl,
                    subscriberCount = subCount
                )
            )
        }
    }

    fun isSubscribed(video: VideoItem): Boolean {
        val keys = subscribedKeys.value
        val meta = _metadataMap.value[video.id]
        val url = meta?.uploaderUrl ?: video.uploaderUrl
        val extracted = VideoUtils.extractChannelId(url)
        val name = (meta?.uploaderName?.takeIf { it.isNotBlank() } ?: video.uploaderName).lowercase()
        return (extracted != null && extracted in keys) ||
            (url != null && url in keys) ||
            (name.isNotBlank() && name in keys)
    }

    // --- Comments Sheet ---

    fun openComments(videoId: String) {
        val current = _commentsState.value
        if (current.videoId == videoId && current.comments.isNotEmpty()) {
            _commentsState.update { it.copy(isVisible = true) }
            return
        }

        commentsJob?.cancel()
        replyJobs.values.forEach { it.cancel() }
        replyJobs.clear()
        _commentsState.value = ShortsCommentsState(
            isVisible = true,
            videoId = videoId,
            isFetching = true
        )
        commentsJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { videoRepository.getComments(videoId) }
                _commentsState.update {
                    if (it.videoId != videoId) it
                    else it.copy(
                        comments = result.items,
                        nextPage = result.nextPage,
                        isFetching = false
                    )
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to load comments for Short $videoId: ${e.message}")
                _commentsState.update {
                    if (it.videoId != videoId) it
                    else it.copy(isFetching = false)
                }
            }
        }
    }

    fun loadMoreComments() {
        val state = _commentsState.value
        val page = state.nextPage ?: return
        val videoId = state.videoId ?: return
        if (state.isFetching) return

        _commentsState.update { it.copy(isFetching = true) }
        commentsJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { videoRepository.fetchNextCommentsPage(videoId, page) }
                _commentsState.update { cur ->
                    if (cur.videoId != videoId) cur
                    else {
                        val existingIds = cur.comments.mapTo(HashSet()) { it.commentId }
                        cur.copy(
                            comments = cur.comments + result.items.filter { it.commentId !in existingIds },
                            nextPage = result.nextPage,
                            isFetching = false
                        )
                    }
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to load more comments: ${e.message}")
                _commentsState.update { it.copy(isFetching = false) }
            }
        }
    }

    fun toggleCommentReplies(parent: CommentItem) {
        val commentId = parent.commentId
        if (commentId.isBlank()) return
        val existing = _commentsState.value.replyThreads[commentId]
        if (existing != null) {
            if (existing.isExpanded) {
                _commentsState.update { state ->
                    val current = state.replyThreads[commentId] ?: return@update state
                    state.copy(replyThreads = state.replyThreads + (commentId to current.copy(isExpanded = false)))
                }
                return
            }
            if (existing.replies.isNotEmpty() && existing.error == null) {
                _commentsState.update { state ->
                    val current = state.replyThreads[commentId] ?: return@update state
                    state.copy(replyThreads = state.replyThreads + (commentId to current.copy(isExpanded = true)))
                }
                return
            }
        }
        fetchInitialCommentReplies(parent)
    }

    fun retryCommentReplies(parent: CommentItem) {
        fetchInitialCommentReplies(parent)
    }

    private fun fetchInitialCommentReplies(parent: CommentItem) {
        val videoId = _commentsState.value.videoId ?: return
        val commentId = parent.commentId
        if (commentId.isBlank()) return
        if (_commentsState.value.replyThreads[commentId]?.isLoading == true) return

        replyJobs[commentId]?.cancel()
        _commentsState.update { state ->
            state.copy(
                replyThreads = state.replyThreads + (
                    commentId to CommentRepliesThreadState(
                        isExpanded = true,
                        replies = emptyList(),
                        nextPage = null,
                        isLoading = true,
                        error = null
                    )
                )
            )
        }
        replyJobs[commentId] = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { videoRepository.getCommentReplies(videoId, parent) }
                _commentsState.update { state ->
                    if (state.videoId != videoId) return@update state
                    val current = state.replyThreads[commentId] ?: CommentRepliesThreadState(isExpanded = true)
                    state.copy(
                        replyThreads = state.replyThreads + (
                            commentId to current.copy(
                                replies = result.items,
                                nextPage = result.nextPage,
                                isLoading = false,
                                error = null
                            )
                        )
                    )
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to load replies: ${e.message}")
                _commentsState.update { state ->
                    if (state.videoId != videoId) return@update state
                    val current = state.replyThreads[commentId] ?: CommentRepliesThreadState(isExpanded = true)
                    state.copy(
                        replyThreads = state.replyThreads + (
                            commentId to current.copy(
                                isLoading = false,
                                error = e.message ?: "Failed to load replies"
                            )
                        )
                    )
                }
            } finally {
                replyJobs.remove(commentId)
            }
        }
    }

    fun loadMoreCommentReplies(parent: CommentItem) {
        val state = _commentsState.value
        val videoId = state.videoId ?: return
        val commentId = parent.commentId
        val thread = state.replyThreads[commentId] ?: return
        val page = thread.nextPage ?: return
        if (thread.isLoading) return

        _commentsState.update { cur ->
            val current = cur.replyThreads[commentId] ?: return@update cur
            cur.copy(replyThreads = cur.replyThreads + (commentId to current.copy(isLoading = true, error = null)))
        }
        replyJobs[commentId] = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    videoRepository.fetchNextCommentRepliesPage(videoId, commentId, page)
                }
                _commentsState.update { cur ->
                    if (cur.videoId != videoId) return@update cur
                    val current = cur.replyThreads[commentId] ?: return@update cur
                    val existingIds = current.replies.mapTo(HashSet()) { it.commentId }
                    val appended = result.items.filter { it.commentId.isBlank() || it.commentId !in existingIds }
                    cur.copy(
                        replyThreads = cur.replyThreads + (
                            commentId to current.copy(
                                replies = current.replies + appended,
                                nextPage = result.nextPage,
                                isLoading = false,
                                error = null
                            )
                        )
                    )
                }
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to load more replies: ${e.message}")
                _commentsState.update { cur ->
                    if (cur.videoId != videoId) return@update cur
                    val current = cur.replyThreads[commentId] ?: return@update cur
                    cur.copy(
                        replyThreads = cur.replyThreads + (
                            commentId to current.copy(
                                isLoading = false,
                                error = e.message ?: "Failed to load replies"
                            )
                        )
                    )
                }
            } finally {
                replyJobs.remove(commentId)
            }
        }
    }

    fun dismissComments() {
        _commentsState.update { it.copy(isVisible = false) }
    }

    // --- Download Support ---

    fun prepareDownload(video: VideoItem) {
        viewModelScope.launch {
            val cached = resolvedBundles[video.id]
            if (cached != null) {
                _downloadState.value = DownloadDialogState.ShowDialog(video, cached)
                return@launch
            }
            _downloadState.value = DownloadDialogState.Loading(video)
            getVideoStreamsUseCase(video.id)
                .onSuccess { bundle ->
                    resolvedBundles[video.id] = bundle
                    _downloadState.value = DownloadDialogState.ShowDialog(video, bundle)
                }
                .onFailure {
                    _downloadState.value = DownloadDialogState.Idle
                    _snackbarMessage.tryEmit("Failed to prepare download")
                }
        }
    }

    fun confirmDownload(video: VideoItem, bundle: StreamBundle, stream: StreamItem, downloadSubtitles: Boolean) {
        viewModelScope.launch {
            val selectedSubtitle: SubtitleItem? = if (downloadSubtitles) bundle.subtitles.firstOrNull() else null
            val isAudioOnly = stream.quality.contains("kbps", ignoreCase = true)
            downloadVideoUseCase(
                videoId = video.id,
                url = if (isAudioOnly) null else stream.url,
                title = bundle.title.ifBlank { video.title },
                thumbnailUrl = bundle.thumbnailUrl ?: video.thumbnailUrl,
                uploaderName = bundle.uploaderName.ifBlank { video.uploaderName },
                quality = stream.quality,
                format = stream.format,
                audioUrl = if (isAudioOnly) stream.url else if (stream.isAdaptive) bundle.bestAudioStreamUrl else null,
                subtitleUrl = selectedSubtitle?.url,
                subtitleLanguage = selectedSubtitle?.languageTag
            )
            _downloadState.value = DownloadDialogState.Idle
            _snackbarMessage.tryEmit("Download started")
        }
    }

    fun dismissDownloadDialog() {
        _downloadState.value = DownloadDialogState.Idle
    }

    override fun onCleared() {
        flushActiveWatchEngagement(useDetachedScope = true)
        playerPool.release()
    }
}

/**
 * A programmatic pager jump request. [videoId] is the source of truth (the index can shift when items
 * are prepended); [page] is only a fallback. [token] uniquely identifies the request so the UI can
 * acknowledge it via [ShortsViewModel.onScrollRequestHandled] without clearing a newer one.
 */
data class ShortsScrollRequest(
    val videoId: String,
    val page: Int,
    val token: Long
)

@androidx.compose.runtime.Immutable
data class ShortsCommentsState(
    val isVisible: Boolean = false,
    val videoId: String? = null,
    val comments: List<CommentItem> = emptyList(),
    val nextPage: Page? = null,
    val isFetching: Boolean = false,
    val replyThreads: Map<String, CommentRepliesThreadState> = emptyMap()
)
