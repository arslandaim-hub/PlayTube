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
        libraryRepository.getHistory(),
        preferencesManager.isHideHomeShortsEnabled
    ) { state, history, hideHomeShorts ->
        val continuePlaying = getContinuePlaying(history)
        val updatedCategoryFeeds = state.categoryFeeds.mapValues { (_, feed) ->
            feed.copy(videos = feed.videos.applyHistory(history))
        }
        state.copy(
            trendingVideos = state.trendingVideos.applyHistory(history),
            continuePlayingVideos = continuePlaying,
            categoryFeeds = updatedCategoryFeeds,
            hideHomeShorts = hideHomeShorts,
            shortsShelfVideos = if (hideHomeShorts) emptyList() else state.shortsShelfVideos,
            isShortsShelfLoading = if (hideHomeShorts) false else state.isShortsShelfLoading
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
    private val categoryFetchJobs = mutableMapOf<String, Job>()
    private val sessionCategoryFeeds = mutableMapOf<String, Pair<List<VideoItem>, Page?>>()

    private fun normalizeCategory(category: String): String = category.lowercase()

    private fun updateCategoryState(
        category: String,
        setSelected: Boolean = false,
        transform: (CategoryFeedState) -> CategoryFeedState
    ) {
        val key = normalizeCategory(category)
        _internalState.update { state ->
            val current = state.categoryFeeds[key] ?: CategoryFeedState()
            val updated = transform(current)
            val newSelected = if (setSelected) category else state.selectedCategory
            val isActive = newSelected.equals(category, ignoreCase = true)
            state.copy(
                selectedCategory = newSelected,
                categoryFeeds = state.categoryFeeds + (key to updated),
                trendingVideos = if (isActive) updated.videos else state.trendingVideos,
                nextTrendingPage = if (isActive) updated.nextPage else state.nextTrendingPage,
                isTrendingLoading = if (isActive) updated.isLoading else state.isTrendingLoading,
                isLoadingMore = if (isActive) updated.isLoadingMore else state.isLoadingMore,
                error = if (isActive) updated.error else state.error
            )
        }
    }

    private fun getCategoryFeed(category: String): CategoryFeedState {
        return _internalState.value.categoryFeeds[normalizeCategory(category)] ?: CategoryFeedState()
    }

    private fun getCategorySearchQuery(category: String): String {
        return when (category.lowercase()) {
            "music" -> "Trending Music"
            "live" -> "Live streams"
            "podcasts" -> "Podcasts full episodes"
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
        observeHomeShortsPreference()
        observeContentCountryChanges()
    }

    private fun observeContentCountryChanges() {
        viewModelScope.launch {
            preferencesManager.contentCountry
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    getRecommendationsUseCase.invalidateCache()
                    sessionCategoryFeeds.clear()
                    refresh(_internalState.value.selectedCategory)
                }
        }
    }

    private fun observeHomeShortsPreference() {
        viewModelScope.launch {
            preferencesManager.isHideHomeShortsEnabled
                .distinctUntilChanged()
                .collect { hideHomeShorts ->
                    if (hideHomeShorts) {
                        shortsShelfJob?.cancel()
                        _internalState.update {
                            it.copy(
                                shortsShelfVideos = emptyList(),
                                isShortsShelfLoading = false
                            )
                        }
                    } else if (_internalState.value.shortsShelfVideos.isEmpty()) {
                        loadHomeShortsShelf()
                    }
                }
        }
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
        if (preferencesManager.isHideHomeShortsEnabled.first()) {
            _internalState.update {
                it.copy(
                    shortsShelfVideos = emptyList(),
                    isShortsShelfLoading = false
                )
            }
            return
        }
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

    fun refresh(category: String = _internalState.value.selectedCategory) {
        if (category.equals("All", ignoreCase = true)) {
            shortsShelfJob?.cancel()
        }
        viewModelScope.launch {
            if (category.equals(_internalState.value.selectedCategory, ignoreCase = true)) {
                _isRefreshing.value = true
            }
            updateCategoryState(category) { it.copy(isRefreshing = true) }
            try {
                when {
                    category.equals("All", ignoreCase = true) -> coroutineScope {
                        val trendingDeferred = async { fetchTrending(isRefresh = true) }
                        val shortsDeferred = if (!preferencesManager.isHideHomeShortsEnabled.first()) {
                            async { fetchHomeShortsShelf(forceRefresh = true) }
                        } else {
                            null
                        }
                        trendingDeferred.await()
                        shortsDeferred?.await()
                    }
                    category.equals("Trending", ignoreCase = true) -> fetchPureTrending()
                    else -> fetchCategoryVideos(category)
                }
            } finally {
                updateCategoryState(category) { it.copy(isRefreshing = false) }
                if (category.equals(_internalState.value.selectedCategory, ignoreCase = true)) {
                    _isRefreshing.value = false
                }
            }
        }
    }

    fun selectCategory(category: String) {
        val normKey = normalizeCategory(category)
        val existing = getCategoryFeed(category)
        if (existing.videos.isNotEmpty() && !existing.isLoading) {
            updateCategoryState(category, setSelected = true) { it }
            return
        }
        if (categoryFetchJobs[normKey]?.isActive == true) {
            updateCategoryState(category, setSelected = true) { it }
            return
        }

        val cacheKey = getCategoryCacheKey(category)
        val sessionCached = sessionCategoryFeeds[cacheKey]
        if (sessionCached != null && sessionCached.first.isNotEmpty()) {
            updateCategoryState(category, setSelected = true) {
                it.copy(
                    isLoading = false,
                    videos = sessionCached.first,
                    nextPage = sessionCached.second,
                    error = null
                )
            }
            return
        }

        val job = viewModelScope.launch {
            // Show shimmer skeleton while fetching fresh category videos (no stale cross-session cache flash)
            updateCategoryState(category, setSelected = true) {
                it.copy(
                    isLoading = true,
                    videos = emptyList(),
                    nextPage = null,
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
                    updateCategoryState(category) { it.copy(isLoading = false) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (coroutineContext.isActive) {
                    val fallback = loadOfflineCachedFeed(cacheKey)
                    if (fallback.isNotEmpty()) {
                        updateCategoryState(category) {
                            it.copy(videos = fallback, error = null, isLoading = false)
                        }
                    } else {
                        updateCategoryState(category) {
                            it.copy(error = PlayTubeError.fromThrowable(e), isLoading = false)
                        }
                    }
                }
            }
        }
        categoryFetchJobs[normKey] = job
        trendingFetchJob = job
    }

    fun ensureCategoryLoaded(category: String) {
        selectCategory(category)
    }

    private suspend fun fetchPureTrending() {
        val category = "Trending"
        val cacheKey = getCategoryCacheKey(category)
        if (!networkUtils.isNetworkAvailable()) {
            val fallback = loadOfflineCachedFeed(cacheKey)
            updateCategoryState(category) {
                if (fallback.isNotEmpty()) {
                    it.copy(videos = fallback, nextPage = null, error = null)
                } else {
                    it.copy(error = PlayTubeError.Network)
                }
            }
            return
        }

        try {
            val trendingResult = getTrendingVideosUseCase()
            val trendingPage = trendingResult.getOrNull()
            val trendingVideos = trendingPage?.items ?: emptyList()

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
                sessionCategoryFeeds[cacheKey] = cleanVideos to trendingPage?.nextPage
                updateCategoryState(category) {
                    it.copy(
                        videos = cleanVideos,
                        nextPage = trendingPage?.nextPage,
                        error = null
                    )
                }
                if (_internalState.value.selectedCategory.equals(category, ignoreCase = true)) {
                    _internalState.update { it.copy(isPersonalized = false) }
                }
                libraryRepository.updateCachedFeed(cacheKey, cleanVideos)
            } else if (getCategoryFeed(category).videos.isEmpty()) {
                val fallback = loadOfflineCachedFeed(cacheKey)
                val trendingError = trendingResult.exceptionOrNull()
                if (fallback.isNotEmpty()) {
                    updateCategoryState(category) {
                        it.copy(videos = fallback, nextPage = null, error = null)
                    }
                } else if (trendingError != null) {
                    updateCategoryState(category) {
                        it.copy(error = PlayTubeError.fromThrowable(trendingError))
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val fallback = if (getCategoryFeed(category).videos.isEmpty()) loadOfflineCachedFeed(cacheKey) else emptyList()
            updateCategoryState(category) {
                if (fallback.isNotEmpty()) {
                    it.copy(videos = fallback, error = null)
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
            updateCategoryState(category) {
                if (fallback.isNotEmpty()) {
                    it.copy(videos = fallback, nextPage = null, error = null)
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
                updateCategoryState(category) {
                    it.copy(
                        videos = cleanVideos,
                        nextPage = searchResult.nextPage,
                        error = null
                    )
                }
                playbackPrefetcher.prefetchViewport(cleanVideos.map { it.id })
                libraryRepository.updateCachedFeed(cacheKey, cleanVideos)
            } else if (getCategoryFeed(category).videos.isEmpty()) {
                val fallback = loadOfflineCachedFeed(cacheKey)
                if (fallback.isNotEmpty()) {
                    updateCategoryState(category) {
                        it.copy(videos = fallback, nextPage = null)
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val fallback = if (getCategoryFeed(category).videos.isEmpty()) loadOfflineCachedFeed(cacheKey) else emptyList()
            updateCategoryState(category) {
                if (fallback.isNotEmpty()) {
                    it.copy(videos = fallback, error = null)
                } else {
                    it.copy(error = PlayTubeError.fromThrowable(e))
                }
            }
        }
    }

    fun loadTrending() {
        trendingFetchJob?.cancel()
        val job = viewModelScope.launch {
            updateCategoryState("All") { it.copy(isLoading = true, error = null) }
            try {
                fetchTrending(isRefresh = false)
                if (coroutineContext.isActive) {
                    updateCategoryState("All") { it.copy(isLoading = false) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (coroutineContext.isActive) {
                    val fallback = loadOfflineCachedFeed(getCategoryCacheKey("All"))
                    if (fallback.isNotEmpty()) {
                        updateCategoryState("All") { it.copy(videos = fallback, error = null, isLoading = false) }
                    } else {
                        updateCategoryState("All") { it.copy(error = PlayTubeError.fromThrowable(e), isLoading = false) }
                    }
                }
            }
        }
        categoryFetchJobs[normalizeCategory("All")] = job
        trendingFetchJob = job
    }

    private suspend fun fetchTrending(isRefresh: Boolean) {
        val category = "All"
        val cacheKey = getCategoryCacheKey(category)
        if (!networkUtils.isNetworkAvailable()) {
            val fallback = loadOfflineCachedFeed(cacheKey)
            updateCategoryState(category) {
                if (fallback.isNotEmpty()) {
                    it.copy(
                        videos = fallback,
                        nextPage = null,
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
                updateCategoryState(category) {
                    it.copy(
                        videos = freshFeed.videos,
                        nextPage = freshFeed.nextTrendingPage,
                        error = null
                    )
                }
                if (_internalState.value.selectedCategory.equals(category, ignoreCase = true)) {
                    _internalState.update { it.copy(isPersonalized = isRefresh && freshFeed.hasRecommendations) }
                }

                // Persist fresh feed silently for offline fallback only
                libraryRepository.updateCachedFeed(cacheKey, freshFeed.videos)
            } else if (getCategoryFeed(category).videos.isEmpty()) {
                val fallback = loadOfflineCachedFeed(cacheKey)
                if (fallback.isNotEmpty()) {
                    updateCategoryState(category) {
                        it.copy(
                            videos = fallback,
                            nextPage = null,
                            error = null
                        )
                    }
                } else if (freshFeed.error != null) {
                    updateCategoryState(category) {
                        it.copy(error = PlayTubeError.fromThrowable(freshFeed.error))
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val fallback = if (getCategoryFeed(category).videos.isEmpty()) loadOfflineCachedFeed(cacheKey) else emptyList()
            updateCategoryState(category) {
                if (fallback.isNotEmpty()) {
                    it.copy(videos = fallback, error = null)
                } else {
                    it.copy(error = PlayTubeError.fromThrowable(e))
                }
            }
        }
    }

    fun loadNextTrendingPage(category: String = _internalState.value.selectedCategory) {
        val isAll = category.equals("All", ignoreCase = true)
        val isTrending = category.equals("Trending", ignoreCase = true)
        val isAllOrTrending = isAll || isTrending
        val currentFeed = getCategoryFeed(category)
        val page = currentFeed.nextPage
        if (currentFeed.isLoadingMore) return

        viewModelScope.launch {
            updateCategoryState(category) { it.copy(isLoadingMore = true) }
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
                                val updatedVideos = (getCategoryFeed(category).videos + cleanItems).distinctBy { it.id }
                                val cacheKey = getCategoryCacheKey(category)
                                sessionCategoryFeeds[cacheKey] = updatedVideos to result.nextPage
                                updateCategoryState(category) {
                                    it.copy(
                                        videos = updatedVideos,
                                        nextPage = result.nextPage,
                                        isLoadingMore = false
                                    )
                                }
                                playbackPrefetcher.prefetchViewport(cleanItems.map { it.id })
                                // Silent offline cache update
                                libraryRepository.updateCachedFeed(cacheKey, updatedVideos)
                            }
                            .onFailure {
                                updateCategoryState(category) { it.copy(isLoadingMore = false) }
                            }
                    } else if (isAll) {
                        // Fallback to recommendations only on "All" tab if no trending page is available
                        val result = getRecommendationsUseCase()
                        val newVideos = result.getOrDefault(emptyList())
                        val updatedVideos = (getCategoryFeed(category).videos + newVideos).distinctBy { it.id }
                        val cacheKey = getCategoryCacheKey(category)
                        sessionCategoryFeeds[cacheKey] = updatedVideos to getCategoryFeed(category).nextPage

                        updateCategoryState(category) {
                            it.copy(
                                videos = updatedVideos,
                                isLoadingMore = false
                            )
                        }
                        playbackPrefetcher.prefetchViewport(newVideos.map { it.id })
                    } else {
                        updateCategoryState(category) { it.copy(isLoadingMore = false) }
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

                        val updatedVideos = (getCategoryFeed(category).videos + cleanItems).distinctBy { it.id }
                        val cacheKey = getCategoryCacheKey(category)
                        sessionCategoryFeeds[cacheKey] = updatedVideos to searchResult.nextPage

                        updateCategoryState(category) {
                            it.copy(
                                videos = updatedVideos,
                                nextPage = searchResult.nextPage,
                                isLoadingMore = false
                            )
                        }
                        playbackPrefetcher.prefetchViewport(cleanItems.map { it.id })
                        libraryRepository.updateCachedFeed(cacheKey, updatedVideos)
                    } else {
                        updateCategoryState(category) { it.copy(isLoadingMore = false) }
                    }
                }
            } catch (e: Exception) {
                updateCategoryState(category) { it.copy(isLoadingMore = false) }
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

            // Immediately remove from current UI state and all cached category feeds to feel responsive
            _internalState.update { state ->
                state.copy(
                    trendingVideos = state.trendingVideos.filter { it.id != video.id },
                    categoryFeeds = state.categoryFeeds.mapValues { (_, feed) ->
                        feed.copy(videos = feed.videos.filter { it.id != video.id })
                    }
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
                    categoryFeeds = state.categoryFeeds.mapValues { (_, feed) ->
                        feed.copy(videos = feed.videos.filterNot(matchesBlockedChannel))
                    },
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
data class CategoryFeedState(
    val videos: List<VideoItem> = emptyList(),
    val nextPage: org.schabi.newpipe.extractor.Page? = null,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: PlayTubeError? = null
)

@androidx.compose.runtime.Immutable
data class HomeState(
    val selectedCategory: String = "All",
    val trendingVideos: List<VideoItem> = emptyList(),
    val shortsShelfVideos: List<VideoItem> = emptyList(),
    val isShortsShelfLoading: Boolean = false,
    val hideHomeShorts: Boolean = false,
    val continuePlayingVideos: List<VideoItem> = emptyList(),
    val nextTrendingPage: org.schabi.newpipe.extractor.Page? = null,
    val isTrendingLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isPersonalized: Boolean = false,
    val error: PlayTubeError? = null,
    val categoryFeeds: Map<String, CategoryFeedState> = emptyMap()
)
