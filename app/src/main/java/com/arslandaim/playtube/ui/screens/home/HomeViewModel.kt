/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.data.local.SearchHistoryDao
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.domain.repository.ShortsRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.data.local.BlacklistType
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.utils.AiContentDetector
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import com.arslandaim.playtube.utils.HistoryUtils.applyHistory
import com.arslandaim.playtube.utils.HistoryUtils.getContinuePlaying
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val searchRepository: SearchRepository,
    private val shortsRepository: ShortsRepository,
    private val preferencesManager: PreferencesManager,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val getVideoStreamsUseCase: GetVideoStreamsUseCase,
    private val downloadVideoUseCase: DownloadVideoUseCase,
    private val videoRepository: VideoRepository,
    private val getRecommendationsUseCase: com.arslandaim.playtube.domain.usecase.GetRecommendationsUseCase,
    private val markNotInterestedUseCase: com.arslandaim.playtube.domain.usecase.MarkNotInterestedUseCase,
    private val getTrendingVideosUseCase: com.arslandaim.playtube.domain.usecase.GetTrendingVideosUseCase,
    private val playbackPrefetcher: com.arslandaim.playtube.data.network.PlaybackPrefetcher,
    private val homeFeedPreloader: com.arslandaim.playtube.data.network.HomeFeedPreloader,
    private val networkUtils: com.arslandaim.playtube.utils.NetworkUtils,
    val inlineFeedPlayerManager: InlineFeedPlayerManager,
    miniPlayerManager: com.arslandaim.playtube.ui.screens.player.MiniPlayerManager
) : ViewModel() {

    companion object {
        private const val HOME_SHORTS_CACHE_KEY = "home_shorts_shelf"
        private const val HOME_SHORTS_SHELF_COUNT = 8
    }

    private val _internalState = MutableStateFlow(HomeState())

    val uiState: StateFlow<HomeState> = combine(
        _internalState,
        libraryRepository.getHistory()
    ) { state, history ->
        val continuePlaying = getContinuePlaying(history)
        if (continuePlaying.isNotEmpty()) {
            playbackPrefetcher.prefetchViewport(continuePlaying.map { it.id })
        }
        state.copy(
            trendingVideos = state.trendingVideos.applyHistory(history),
            continuePlayingVideos = continuePlaying
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    // Download Dialog States
    private val _downloadState = MutableStateFlow<DownloadDialogState>(DownloadDialogState.Idle)
    val downloadState: StateFlow<DownloadDialogState> = _downloadState.asStateFlow()

    val isInlinePlaybackAllowed: StateFlow<Boolean> = combine(
        preferencesManager.isInlinePlaybackEnabled,
        miniPlayerManager.visibilityState,
        inlineFeedPlayerManager.isForegroundEligible
    ) { inlineEnabled, miniVisibility, foregroundEligible ->
        inlineEnabled &&
            foregroundEligible &&
            miniVisibility == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Hidden
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private var trendingFetchJob: Job? = null
    private var shortsShelfJob: Job? = null
    private val sessionCategoryFeeds = mutableMapOf<String, Pair<List<VideoItem>, Page?>>()

    private fun getCategorySearchQuery(category: String): String {
        return when (category.lowercase()) {
            "music" -> "Trending Music"
            "gaming" -> "Gaming"
            "tech" -> "Technology News Reviews"
            "news" -> "Top News Headlines"
            "learning" -> "Education Learning Tutorials"
            else -> category
        }
    }

    private fun getCategoryCacheKey(category: String): String {
        return when {
            category.equals("All", ignoreCase = true) -> "home_all"
            category.equals("Trending", ignoreCase = true) -> "home_trending_only"
            else -> "home_category_${category.lowercase()}"
        }
    }

    init {
        // Fresh-first startup: keep shimmer loading skeleton visible until the preloaded fresh
        // Home feed & Shorts shelf arrive (no stale cross-session Room cache flash when online).
        loadTrending()
        loadHomeShortsShelf()
    }

    private suspend fun loadOfflineCachedFeed(cacheKey: String): List<VideoItem> {
        val cached = libraryRepository.getCachedFeed(cacheKey).firstOrNull()?.videos.orEmpty()
        return cached.filter { !VideoUtils.isShort(it) }
    }

    fun loadHomeShortsShelf(forceRefresh: Boolean = false) {
        shortsShelfJob?.cancel()
        shortsShelfJob = viewModelScope.launch {
            fetchHomeShortsShelf(forceRefresh = forceRefresh)
        }
    }

    private suspend fun fetchHomeShortsShelf(forceRefresh: Boolean = false) {
        val hadExisting = _internalState.value.shortsShelfVideos.isNotEmpty()
        if (!hadExisting) {
            _internalState.update { it.copy(isShortsShelfLoading = true) }
        }
        try {
            if (!networkUtils.isNetworkAvailable()) {
                val cachedShorts = libraryRepository.getCachedFeed(HOME_SHORTS_CACHE_KEY)
                    .firstOrNull()?.videos
                    ?.distinctBy { it.id }
                    ?.take(HOME_SHORTS_SHELF_COUNT)
                    .orEmpty()
                _internalState.update {
                    it.copy(
                        shortsShelfVideos = if (cachedShorts.isNotEmpty()) cachedShorts else it.shortsShelfVideos,
                        isShortsShelfLoading = false
                    )
                }
                return
            }

            val freshShorts = homeFeedPreloader.consumeOrFetchShortsShelf(
                count = HOME_SHORTS_SHELF_COUNT,
                forceRefresh = forceRefresh
            ).distinctBy { it.id }

            if (freshShorts.isNotEmpty()) {
                _internalState.update {
                    it.copy(
                        shortsShelfVideos = freshShorts,
                        isShortsShelfLoading = false
                    )
                }
                libraryRepository.updateCachedFeed(HOME_SHORTS_CACHE_KEY, freshShorts)
            } else {
                // Graceful fallback to cached shorts only if fresh fetch returned empty
                val fallbackShorts = if (!hadExisting) {
                    libraryRepository.getCachedFeed(HOME_SHORTS_CACHE_KEY)
                        .firstOrNull()?.videos
                        ?.distinctBy { it.id }
                        ?.take(HOME_SHORTS_SHELF_COUNT)
                        .orEmpty()
                } else {
                    emptyList()
                }
                _internalState.update {
                    it.copy(
                        shortsShelfVideos = if (fallbackShorts.isNotEmpty()) fallbackShorts else it.shortsShelfVideos,
                        isShortsShelfLoading = false
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Never disrupt the Home video feed if the Shorts shelf fails to load
            val fallbackShorts = if (!hadExisting) {
                runCatching {
                    libraryRepository.getCachedFeed(HOME_SHORTS_CACHE_KEY)
                        .firstOrNull()?.videos
                        ?.distinctBy { it.id }
                        ?.take(HOME_SHORTS_SHELF_COUNT)
                        .orEmpty()
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _internalState.update {
                it.copy(
                    shortsShelfVideos = if (fallbackShorts.isNotEmpty()) fallbackShorts else it.shortsShelfVideos,
                    isShortsShelfLoading = false
                )
            }
        }
    }

    fun refresh() {
        shortsShelfJob?.cancel()
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val category = _internalState.value.selectedCategory
                when {
                    category.equals("All", ignoreCase = true) -> coroutineScope {
                        val trendingDeferred = async { fetchTrending(isRefresh = true) }
                        val shortsDeferred = async { fetchHomeShortsShelf(forceRefresh = true) }
                        trendingDeferred.await()
                        shortsDeferred.await()
                    }
                    category.equals("Trending", ignoreCase = true) -> fetchPureTrending()
                    else -> fetchCategoryVideos(category)
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun selectCategory(category: String) {
        if (_internalState.value.selectedCategory.equals(category, ignoreCase = true) && !_internalState.value.isTrendingLoading && _internalState.value.trendingVideos.isNotEmpty()) return

        trendingFetchJob?.cancel()
        trendingFetchJob = viewModelScope.launch {
            val cacheKey = getCategoryCacheKey(category)
            val sessionCached = sessionCategoryFeeds[cacheKey]
            if (sessionCached != null && sessionCached.first.isNotEmpty()) {
                _internalState.update {
                    it.copy(
                        selectedCategory = category,
                        isTrendingLoading = false,
                        trendingVideos = sessionCached.first,
                        nextTrendingPage = sessionCached.second,
                        error = null
                    )
                }
                return@launch
            }

            // Show shimmer skeleton while fetching fresh category videos (no stale cross-session cache flash)
            _internalState.update {
                it.copy(
                    selectedCategory = category,
                    isTrendingLoading = true,
                    trendingVideos = emptyList(),
                    nextTrendingPage = null,
                    error = null
                )
            }

            try {
                when {
                    category.equals("All", ignoreCase = true) -> fetchTrending(isRefresh = false)
                    category.equals("Trending", ignoreCase = true) -> fetchPureTrending()
                    else -> fetchCategoryVideos(category)
                }
                if (coroutineContext.isActive) {
                    _internalState.update { it.copy(isTrendingLoading = false) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (coroutineContext.isActive) {
                    val fallback = loadOfflineCachedFeed(cacheKey)
                    if (fallback.isNotEmpty()) {
                        _internalState.update { it.copy(trendingVideos = fallback, error = null, isTrendingLoading = false) }
                    } else {
                        _internalState.update { it.copy(error = PlayTubeError.fromThrowable(e), isTrendingLoading = false) }
                    }
                }
            }
        }
    }

    private suspend fun fetchPureTrending() {
        val cacheKey = getCategoryCacheKey("Trending")
        if (!networkUtils.isNetworkAvailable()) {
            val fallback = loadOfflineCachedFeed(cacheKey)
            _internalState.update {
                if (fallback.isNotEmpty()) {
                    it.copy(trendingVideos = fallback, nextTrendingPage = null, isPersonalized = false, error = null)
                } else {
                    it.copy(error = PlayTubeError.Network)
                }
            }
            return
        }

        try {
            val trendingResult = getTrendingVideosUseCase().getOrNull()
            val trendingVideos = trendingResult?.items ?: emptyList()

            val blacklistedIds = libraryRepository.getBlacklistStatic().map { it.id }.toSet()
            val isBlockAiEnabled = preferencesManager.isBlockAiContentEnabled.first()

            val cleanVideos = trendingVideos.filter { video ->
                val isBlacklisted = video.id in blacklistedIds || 
                                    video.uploaderName in blacklistedIds || 
                                    (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds)
                val isAi = isBlockAiEnabled && AiContentDetector.isAiContent(video)
                val isShort = VideoUtils.isShort(video)
                !isBlacklisted && !isAi && !isShort
            }

            if (cleanVideos.isNotEmpty()) {
                sessionCategoryFeeds[cacheKey] = cleanVideos to trendingResult?.nextPage
                _internalState.update {
                    it.copy(
                        trendingVideos = cleanVideos,
                        nextTrendingPage = trendingResult?.nextPage,
                        isPersonalized = false,
                        error = null
                    )
                }
                playbackPrefetcher.prefetchViewport(cleanVideos.map { it.id })
                libraryRepository.updateCachedFeed(cacheKey, cleanVideos)
            } else if (_internalState.value.trendingVideos.isEmpty()) {
                val fallback = loadOfflineCachedFeed(cacheKey)
                if (fallback.isNotEmpty()) {
                    _internalState.update { it.copy(trendingVideos = fallback, nextTrendingPage = null, isPersonalized = false) }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val fallback = if (_internalState.value.trendingVideos.isEmpty()) loadOfflineCachedFeed(cacheKey) else emptyList()
            _internalState.update {
                if (fallback.isNotEmpty()) {
                    it.copy(trendingVideos = fallback, error = null)
                } else {
                    it.copy(error = PlayTubeError.fromThrowable(e))
                }
            }
        }
    }

    private suspend fun fetchCategoryVideos(category: String) {
        val cacheKey = getCategoryCacheKey(category)
        if (!networkUtils.isNetworkAvailable()) {
            val fallback = loadOfflineCachedFeed(cacheKey)
            _internalState.update {
                if (fallback.isNotEmpty()) {
                    it.copy(trendingVideos = fallback, nextTrendingPage = null, error = null)
                } else {
                    it.copy(error = PlayTubeError.Network)
                }
            }
            return
        }

        try {
            val query = getCategorySearchQuery(category)
            val searchResult = searchRepository.search(query)
            val categoryVideos = searchResult.items
                .filterIsInstance<SearchItem.Video>()
                .map { it.video }

            val blacklistedIds = libraryRepository.getBlacklistStatic().map { it.id }.toSet()
            val isBlockAiEnabled = preferencesManager.isBlockAiContentEnabled.first()

            val cleanVideos = categoryVideos.filter { video ->
                val isBlacklisted = video.id in blacklistedIds || 
                                    video.uploaderName in blacklistedIds || 
                                    (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds)
                val isAi = isBlockAiEnabled && AiContentDetector.isAiContent(video)
                val isShort = VideoUtils.isShort(video)
                !isBlacklisted && !isAi && !isShort
            }

            if (cleanVideos.isNotEmpty()) {
                sessionCategoryFeeds[cacheKey] = cleanVideos to searchResult.nextPage
                _internalState.update {
                    it.copy(
                        trendingVideos = cleanVideos,
                        nextTrendingPage = searchResult.nextPage,
                        error = null
                    )
                }
                playbackPrefetcher.prefetchViewport(cleanVideos.map { it.id })
                libraryRepository.updateCachedFeed(cacheKey, cleanVideos)
            } else if (_internalState.value.trendingVideos.isEmpty()) {
                val fallback = loadOfflineCachedFeed(cacheKey)
                if (fallback.isNotEmpty()) {
                    _internalState.update { it.copy(trendingVideos = fallback, nextTrendingPage = null) }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val fallback = if (_internalState.value.trendingVideos.isEmpty()) loadOfflineCachedFeed(cacheKey) else emptyList()
            _internalState.update {
                if (fallback.isNotEmpty()) {
                    it.copy(trendingVideos = fallback, error = null)
                } else {
                    it.copy(error = PlayTubeError.fromThrowable(e))
                }
            }
        }
    }

    fun loadTrending() {
        trendingFetchJob?.cancel()
        trendingFetchJob = viewModelScope.launch {
            _internalState.update { it.copy(isTrendingLoading = true, error = null) }
            try {
                fetchTrending(isRefresh = false)
                if (coroutineContext.isActive) {
                    _internalState.update { it.copy(isTrendingLoading = false) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (coroutineContext.isActive) {
                    val fallback = loadOfflineCachedFeed(getCategoryCacheKey("All"))
                    if (fallback.isNotEmpty()) {
                        _internalState.update { it.copy(trendingVideos = fallback, error = null, isTrendingLoading = false) }
                    } else {
                        _internalState.update { it.copy(error = PlayTubeError.fromThrowable(e), isTrendingLoading = false) }
                    }
                }
            }
        }
    }

    private suspend fun fetchTrending(isRefresh: Boolean) {
        val cacheKey = getCategoryCacheKey("All")
        if (!networkUtils.isNetworkAvailable()) {
            val fallback = loadOfflineCachedFeed(cacheKey)
            _internalState.update {
                if (fallback.isNotEmpty()) {
                    it.copy(
                        trendingVideos = fallback,
                        nextTrendingPage = null,
                        isPersonalized = false,
                        error = null
                    )
                } else {
                    it.copy(error = PlayTubeError.Network)
                }
            }
            return
        }

        try {
            val freshFeed = homeFeedPreloader.consumeOrFetchHomeFeed(forceRefresh = isRefresh)
            if (freshFeed.videos.isNotEmpty()) {
                sessionCategoryFeeds[cacheKey] = freshFeed.videos to freshFeed.nextTrendingPage
                _internalState.update {
                    it.copy(
                        trendingVideos = freshFeed.videos,
                        nextTrendingPage = freshFeed.nextTrendingPage,
                        isPersonalized = isRefresh && freshFeed.hasRecommendations,
                        error = null
                    )
                }

                // Proactively prefetch top visible fresh videos for instant tap-to-play
                playbackPrefetcher.prefetchViewport(freshFeed.videos.map { it.id })

                // Persist fresh feed silently for offline fallback only
                libraryRepository.updateCachedFeed(cacheKey, freshFeed.videos)
            } else if (_internalState.value.trendingVideos.isEmpty()) {
                val fallback = loadOfflineCachedFeed(cacheKey)
                if (fallback.isNotEmpty()) {
                    _internalState.update {
                        it.copy(
                            trendingVideos = fallback,
                            nextTrendingPage = null,
                            isPersonalized = false
                        )
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val fallback = if (_internalState.value.trendingVideos.isEmpty()) loadOfflineCachedFeed(cacheKey) else emptyList()
            _internalState.update {
                if (fallback.isNotEmpty()) {
                    it.copy(trendingVideos = fallback, error = null)
                } else {
                    it.copy(error = PlayTubeError.fromThrowable(e))
                }
            }
        }
    }

    fun loadNextTrendingPage() {
        val category = _internalState.value.selectedCategory
        val isAll = category.equals("All", ignoreCase = true)
        val isTrending = category.equals("Trending", ignoreCase = true)
        val isAllOrTrending = isAll || isTrending
        val page = _internalState.value.nextTrendingPage
        if (_internalState.value.isLoadingMore) return

        viewModelScope.launch {
            _internalState.update { it.copy(isLoadingMore = true) }
            try {
                if (isAllOrTrending) {
                    if (page != null) {
                        getTrendingVideosUseCase.fetchNextPage(page)
                            .onSuccess { result ->
                                val blacklistedIds = libraryRepository.getBlacklistStatic().map { it.id }.toSet()
                                val isBlockAiEnabled = preferencesManager.isBlockAiContentEnabled.first()
                                val cleanItems = result.items.filter { video ->
                                    val isBlacklisted = video.id in blacklistedIds || 
                                                        video.uploaderName in blacklistedIds || 
                                                        (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds)
                                    val isAi = isBlockAiEnabled && AiContentDetector.isAiContent(video)
                                    val isShort = VideoUtils.isShort(video)
                                    !isBlacklisted && !isAi && !isShort
                                }
                                val updatedVideos = (_internalState.value.trendingVideos + cleanItems).distinctBy { it.id }
                                val cacheKey = getCategoryCacheKey(category)
                                sessionCategoryFeeds[cacheKey] = updatedVideos to result.nextPage
                                _internalState.update { state ->
                                    state.copy(
                                        trendingVideos = updatedVideos,
                                        nextTrendingPage = result.nextPage,
                                        isLoadingMore = false
                                    )
                                }
                                playbackPrefetcher.prefetchViewport(cleanItems.map { it.id })
                                // Silent offline cache update
                                libraryRepository.updateCachedFeed(cacheKey, updatedVideos)
                            }
                            .onFailure {
                                _internalState.update { it.copy(isLoadingMore = false) }
                            }
                    } else if (isAll) {
                        // Fallback to recommendations only on "All" tab if no trending page is available
                        val result = getRecommendationsUseCase()
                        val newVideos = result.getOrDefault(emptyList())
                        val updatedVideos = (_internalState.value.trendingVideos + newVideos).distinctBy { it.id }
                        val cacheKey = getCategoryCacheKey(category)
                        sessionCategoryFeeds[cacheKey] = updatedVideos to _internalState.value.nextTrendingPage

                        _internalState.update { state ->
                            state.copy(
                                trendingVideos = updatedVideos,
                                isLoadingMore = false
                            )
                        }
                        playbackPrefetcher.prefetchViewport(newVideos.map { it.id })
                    } else {
                        _internalState.update { it.copy(isLoadingMore = false) }
                    }
                } else {
                    // Category pagination
                    if (page != null) {
                        val query = getCategorySearchQuery(category)
                        val searchResult = searchRepository.fetchNextPage(query = query, sort = SearchSort.RELEVANCE, page = page)
                        val categoryVideos = searchResult.items
                            .filterIsInstance<SearchItem.Video>()
                            .map { it.video }

                        val blacklistedIds = libraryRepository.getBlacklistStatic().map { it.id }.toSet()
                        val isBlockAiEnabled = preferencesManager.isBlockAiContentEnabled.first()

                        val cleanItems = categoryVideos.filter { video ->
                            val isBlacklisted = video.id in blacklistedIds || 
                                                video.uploaderName in blacklistedIds || 
                                                (video.uploaderUrl != null && video.uploaderUrl in blacklistedIds)
                            val isAi = isBlockAiEnabled && AiContentDetector.isAiContent(video)
                            val isShort = VideoUtils.isShort(video)
                            !isBlacklisted && !isAi && !isShort
                        }

                        val updatedVideos = (_internalState.value.trendingVideos + cleanItems).distinctBy { it.id }
                        val cacheKey = getCategoryCacheKey(category)
                        sessionCategoryFeeds[cacheKey] = updatedVideos to searchResult.nextPage

                        _internalState.update { state ->
                            state.copy(
                                trendingVideos = updatedVideos,
                                nextTrendingPage = searchResult.nextPage,
                                isLoadingMore = false
                            )
                        }
                        playbackPrefetcher.prefetchViewport(cleanItems.map { it.id })
                        libraryRepository.updateCachedFeed(cacheKey, updatedVideos)
                    } else {
                        _internalState.update { it.copy(isLoadingMore = false) }
                    }
                }
            } catch (e: Exception) {
                _internalState.update { it.copy(isLoadingMore = false) }
            }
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

    private fun selectSubtitleTrack(subtitles: List<SubtitleItem>, preferredLang: String?): SubtitleItem? {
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

            val preferredLang = preferencesManager.preferredSubtitleLanguage.first()
            val selectedSubtitle = if (downloadSubtitles) selectSubtitleTrack(bundle.subtitles, preferredLang) else null

            downloadVideoUseCase(
                videoId = video.id,
                url = url,
                title = video.title,
                thumbnailUrl = video.thumbnailUrl,
                uploaderName = video.uploaderName,
                quality = quality,
                format = format,
                audioUrl = audioUrl,
                subtitleUrl = selectedSubtitle?.url,
                subtitleLanguage = selectedSubtitle?.languageTag
            )
            _snackbarMessage.emit("Downloading started")
            _downloadState.value = DownloadDialogState.Idle
        }
    }

    fun downloadPlaylist(playlistTitle: String, videos: List<VideoItem>) {
        viewModelScope.launch {
            videos.forEach { video ->
                prepareDownload(video)
                // We need a way to automatically select quality for bulk download
                // For now, this just opens the dialog for each video (not ideal)
            }
        }
    }

    fun dismissDownloadDialog() {
        _downloadState.value = DownloadDialogState.Idle
    }

    fun onPersonalizedNotifyShown() {
        _internalState.update { it.copy(isPersonalized = false) }
    }

    fun stageShortForPlayback(video: VideoItem) {
        shortsRepository.stageShortForPlayback(video)
    }

    fun markShortNotInterested(video: VideoItem) {
        viewModelScope.launch {
            val remainingShorts = _internalState.value.shortsShelfVideos.filter { it.id != video.id }
            _internalState.update { state ->
                state.copy(shortsShelfVideos = remainingShorts)
            }
            shortsRepository.onShortDisliked(video)
            libraryRepository.updateCachedFeed(HOME_SHORTS_CACHE_KEY, remainingShorts)
            _snackbarMessage.emit("Short hidden from feed")
        }
    }

    fun markNotInterested(video: VideoItem) {
        viewModelScope.launch {
            markNotInterestedUseCase(video)
            getRecommendationsUseCase.invalidateCache()
            _snackbarMessage.emit("Video hidden from recommendations")
            
            // Prune from in-memory session caches so tab switching doesn't resurrect hidden videos
            sessionCategoryFeeds.keys.toList().forEach { key ->
                sessionCategoryFeeds[key]?.let { (videos, page) ->
                    sessionCategoryFeeds[key] = videos.filter { it.id != video.id } to page
                }
            }

            // Immediately remove from current UI state to feel responsive
            _internalState.update { state ->
                state.copy(
                    trendingVideos = state.trendingVideos.filter { it.id != video.id }
                )
            }
        }
    }

    fun blockChannel(video: VideoItem) {
        viewModelScope.launch {
            val channelKey = video.uploaderUrl ?: video.uploaderName
            libraryRepository.addToBlacklist(channelKey, BlacklistType.CHANNEL)
            if (video.uploaderName != channelKey) {
                libraryRepository.addToBlacklist(video.uploaderName, BlacklistType.CHANNEL)
            }
            libraryRepository.removeRelatedEdgesForChannel(video.uploaderName, video.uploaderUrl)
            libraryRepository.recordChannelDismissal(
                channelId = video.uploaderUrl,
                channelName = video.uploaderName,
                penalty = 10.0f
            )
            getRecommendationsUseCase.invalidateCache()
            _snackbarMessage.emit("Channel '${video.uploaderName}' blocked")

            val matchesBlockedChannel: (VideoItem) -> Boolean = { candidate ->
                (video.uploaderName.isNotBlank() && candidate.uploaderName == video.uploaderName) ||
                    (!video.uploaderUrl.isNullOrBlank() && candidate.uploaderUrl == video.uploaderUrl)
            }
            sessionCategoryFeeds.keys.toList().forEach { key ->
                sessionCategoryFeeds[key]?.let { (videos, page) ->
                    sessionCategoryFeeds[key] = videos.filterNot(matchesBlockedChannel) to page
                }
            }
            val remainingShorts = _internalState.value.shortsShelfVideos.filterNot(matchesBlockedChannel)
            _internalState.update { state ->
                state.copy(
                    trendingVideos = state.trendingVideos.filterNot(matchesBlockedChannel),
                    shortsShelfVideos = remainingShorts
                )
            }
            libraryRepository.updateCachedFeed(HOME_SHORTS_CACHE_KEY, remainingShorts)
        }
    }

    fun onInlineCandidateChanged(video: VideoItem?) {
        if (video == null) {
            inlineFeedPlayerManager.stopInlinePlayback()
        } else {
            inlineFeedPlayerManager.startInlinePlayback(video)
        }
    }

    fun setInlineHostResumed(resumed: Boolean) {
        inlineFeedPlayerManager.setHostResumed(resumed)
    }

    fun toggleInlineMute() {
        inlineFeedPlayerManager.toggleMute()
    }

    fun toggleInlineSubtitles() {
        inlineFeedPlayerManager.toggleSubtitles()
    }

    fun seekInlineToFraction(fraction: Float) {
        inlineFeedPlayerManager.seekToFraction(fraction)
    }

    fun stopInlinePlayback() {
        inlineFeedPlayerManager.stopInlinePlayback()
    }

    fun consumeInlineHandoff(videoId: String): Long? {
        return inlineFeedPlayerManager.consumeHandoffPosition(videoId)
    }

    fun onViewportVideosVisible(videoIds: List<String>) {
        playbackPrefetcher.prefetchViewport(videoIds)
    }

    override fun onCleared() {
        inlineFeedPlayerManager.setHostResumed(false)
        super.onCleared()
    }
}

@androidx.compose.runtime.Immutable
data class HomeState(
    val selectedCategory: String = "All",
    val trendingVideos: List<VideoItem> = emptyList(),
    val shortsShelfVideos: List<VideoItem> = emptyList(),
    val isShortsShelfLoading: Boolean = false,
    val continuePlayingVideos: List<VideoItem> = emptyList(),
    val nextTrendingPage: org.schabi.newpipe.extractor.Page? = null,
    val isTrendingLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isPersonalized: Boolean = false,
    val error: PlayTubeError? = null
)
