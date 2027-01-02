/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.channel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.domain.model.ChannelDetails
import com.arslandaim.playtube.domain.model.ChannelPostItem
import com.arslandaim.playtube.domain.model.PlaylistItem
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetChannelDetailsUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.HistoryUtils.applyHistory
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject

enum class ChannelTab {
    VIDEOS,
    SHORTS,
    PLAYLISTS,
    POSTS
}

@androidx.compose.runtime.Immutable
data class ChannelTabFeed<T>(
    val items: List<T> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasLoaded: Boolean = false,
    val nextPage: Page? = null,
    val error: PlayTubeError? = null
)

@HiltViewModel
class ChannelViewModel @Inject constructor(
    private val getChannelDetailsUseCase: GetChannelDetailsUseCase,
    private val toggleSubscriptionUseCase: ToggleSubscriptionUseCase,
    private val libraryRepository: LibraryRepository,
    private val videoRepository: VideoRepository,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val getVideoStreamsUseCase: GetVideoStreamsUseCase,
    private val downloadVideoUseCase: DownloadVideoUseCase,
    private val preferencesManager: PreferencesManager,
    private val notificationWorkScheduler: com.arslandaim.playtube.workers.NotificationWorkScheduler
) : ViewModel() {

    private val _internalUiState = MutableStateFlow<ChannelUiState>(ChannelUiState.Loading)

    val uiState: StateFlow<ChannelUiState> = combine(
        _internalUiState,
        libraryRepository.getHistory()
    ) { state, history ->
        if (state is ChannelUiState.Success) {
            state.copy(details = state.details.copy(videos = state.details.videos.applyHistory(history)))
        } else {
            state
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChannelUiState.Loading)

    private val _isSubscribed = MutableStateFlow<Boolean?>(null)
    val isSubscribed: StateFlow<Boolean?> = _isSubscribed.asStateFlow()

    private val _isChannelNotificationsEnabled = MutableStateFlow(true)
    val isChannelNotificationsEnabled: StateFlow<Boolean> = _isChannelNotificationsEnabled.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _downloadState = MutableStateFlow<DownloadDialogState>(DownloadDialogState.Idle)
    val downloadState: StateFlow<DownloadDialogState> = _downloadState.asStateFlow()

    private var currentDetails: ChannelDetails? = null
    private var currentChannelUrl: String? = null
    private var canonicalChannelUrl: String? = null
    private var nextPage: Page? = null
    private var isFetchingNextPage = false

    private var loadChannelJob: Job? = null
    private var shortsLoadJob: Job? = null
    private var postsLoadJob: Job? = null
    private var subscriptionJob: Job? = null

    fun loadChannel(channelUrl: String) {
        if (currentChannelUrl == channelUrl && _internalUiState.value is ChannelUiState.Success) return
        currentChannelUrl = channelUrl
        canonicalChannelUrl = null
        nextPage = null
        isFetchingNextPage = false

        loadChannelJob?.cancel()
        shortsLoadJob?.cancel()
        postsLoadJob?.cancel()

        loadChannelJob = viewModelScope.launch {
            _internalUiState.value = ChannelUiState.Loading
            _isSubscribed.value = null // Reset for new channel

            // 1. Try immediate ID extraction from URL
            val immediateId = VideoUtils.extractChannelId(channelUrl)
            if (immediateId != null) {
                observeSubscription(immediateId)
            }

            getChannelDetailsUseCase(channelUrl)
                .onSuccess { details ->
                    currentDetails = details
                    nextPage = details.nextVideosPage
                    val resolvedUrl = resolveCanonicalChannelUrl(details.id, channelUrl)
                    canonicalChannelUrl = resolvedUrl

                    val playlistsFeed = ChannelTabFeed(
                        items = details.playlists,
                        isLoading = false,
                        hasLoaded = true,
                        nextPage = details.nextPlaylistsPage
                    )

                    _internalUiState.value = ChannelUiState.Success(
                        details = details,
                        selectedTab = ChannelTab.VIDEOS,
                        playlistsFeed = playlistsFeed,
                        shortsFeed = ChannelTabFeed(isLoading = true),
                        postsFeed = ChannelTabFeed(isLoading = true)
                    )

                    // 2. Observe using the REAL canonical channel ID (handles cases where URL was a name/@handle)
                    if (details.id.isNotBlank() && details.id != immediateId) {
                        observeSubscription(details.id)
                    }

                    // 3. Non-blocking background prefetch for Shorts & Posts tabs
                    prefetchShorts(resolvedUrl, details)
                    prefetchPosts(details)
                }
                .onFailure { exception ->
                    _internalUiState.value = ChannelUiState.Error(PlayTubeError.fromThrowable(exception))
                }
        }
    }

    fun selectTab(tab: ChannelTab) {
        val currentState = _internalUiState.value as? ChannelUiState.Success ?: return
        if (currentState.selectedTab != tab) {
            _internalUiState.value = currentState.copy(selectedTab = tab)
        }

        val details = currentState.details
        val resolvedUrl = canonicalChannelUrl ?: resolveCanonicalChannelUrl(details.id, currentChannelUrl.orEmpty())
        when (tab) {
            ChannelTab.SHORTS -> {
                if (!currentState.shortsFeed.hasLoaded && !currentState.shortsFeed.isLoading) {
                    prefetchShorts(resolvedUrl, details)
                }
            }
            ChannelTab.POSTS -> {
                if (!currentState.postsFeed.hasLoaded && !currentState.postsFeed.isLoading) {
                    prefetchPosts(details)
                }
            }
            ChannelTab.VIDEOS, ChannelTab.PLAYLISTS -> Unit
        }
    }

    fun retryTab(tab: ChannelTab) {
        val currentState = _internalUiState.value as? ChannelUiState.Success ?: return
        val details = currentState.details
        val resolvedUrl = canonicalChannelUrl ?: resolveCanonicalChannelUrl(details.id, currentChannelUrl.orEmpty())
        when (tab) {
            ChannelTab.SHORTS -> prefetchShorts(resolvedUrl, details)
            ChannelTab.POSTS -> prefetchPosts(details)
            ChannelTab.VIDEOS, ChannelTab.PLAYLISTS -> {
                val url = currentChannelUrl ?: return
                currentChannelUrl = null
                loadChannel(url)
            }
        }
    }

    private fun prefetchShorts(channelUrl: String, details: ChannelDetails) {
        shortsLoadJob?.cancel()
        shortsLoadJob = viewModelScope.launch {
            updateSuccessState { state ->
                state.copy(shortsFeed = state.shortsFeed.copy(isLoading = true, error = null))
            }
            try {
                val result = videoRepository.getChannelShorts(
                    channelUrl = channelUrl,
                    fallbackAvatarUrl = details.avatarUrl
                )
                updateSuccessState { state ->
                    state.copy(
                        shortsFeed = ChannelTabFeed(
                            items = result.items.distinctBy { it.id },
                            isLoading = false,
                            hasLoaded = true,
                            nextPage = result.nextPage,
                            error = null
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("ChannelViewModel", "Failed to load channel shorts: ${e.message}")
                updateSuccessState { state ->
                    state.copy(
                        shortsFeed = state.shortsFeed.copy(
                            isLoading = false,
                            hasLoaded = false,
                            error = PlayTubeError.fromThrowable(e)
                        )
                    )
                }
            }
        }
    }

    private fun prefetchPosts(details: ChannelDetails) {
        val channelId = details.id.takeIf { it.isNotBlank() }
            ?: VideoUtils.extractChannelId(currentChannelUrl.orEmpty())
        if (channelId.isNullOrBlank()) {
            updateSuccessState { state ->
                state.copy(postsFeed = ChannelTabFeed(items = emptyList(), isLoading = false, hasLoaded = true))
            }
            return
        }

        postsLoadJob?.cancel()
        postsLoadJob = viewModelScope.launch {
            updateSuccessState { state ->
                state.copy(postsFeed = state.postsFeed.copy(isLoading = true, error = null))
            }
            try {
                val result = videoRepository.getChannelPosts(
                    channelId = channelId,
                    fallbackChannelName = details.name,
                    fallbackAvatarUrl = details.avatarUrl
                )
                updateSuccessState { state ->
                    state.copy(
                        postsFeed = ChannelTabFeed(
                            items = result.items.distinctBy { it.id },
                            isLoading = false,
                            hasLoaded = true,
                            nextPage = result.nextPage,
                            error = null
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("ChannelViewModel", "Failed to load channel posts: ${e.message}")
                updateSuccessState { state ->
                    state.copy(
                        postsFeed = state.postsFeed.copy(
                            isLoading = false,
                            hasLoaded = false,
                            error = PlayTubeError.fromThrowable(e)
                        )
                    )
                }
            }
        }
    }

    fun loadNextPage() {
        val currentState = _internalUiState.value as? ChannelUiState.Success ?: return
        when (currentState.selectedTab) {
            ChannelTab.VIDEOS -> loadNextVideosPage()
            ChannelTab.SHORTS -> loadNextShortsPage()
            ChannelTab.PLAYLISTS -> loadNextPlaylistsPage()
            ChannelTab.POSTS -> loadNextPostsPage()
        }
    }

    private fun loadNextVideosPage() {
        val url = canonicalChannelUrl ?: currentChannelUrl
        val page = nextPage
        val currentState = _internalUiState.value

        if (isFetchingNextPage || page == null || url == null || currentState !is ChannelUiState.Success) return

        isFetchingNextPage = true
        _internalUiState.value = currentState.copy(isFetchingNextPage = true)

        viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextChannelVideosPage(url, page)
                updateSuccessState { updatedState ->
                    nextPage = result.nextPage
                    val updatedDetails = updatedState.details.copy(
                        videos = (updatedState.details.videos + result.items).distinctBy { it.id },
                        nextVideosPage = result.nextPage
                    )
                    currentDetails = updatedDetails
                    updatedState.copy(
                        details = updatedDetails,
                        isFetchingNextPage = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("ChannelViewModel", "Failed to load next videos page: ${e.message}")
                updateSuccessState { it.copy(isFetchingNextPage = false) }
            } finally {
                isFetchingNextPage = false
            }
        }
    }

    private fun loadNextShortsPage() {
        val currentState = _internalUiState.value as? ChannelUiState.Success ?: return
        val shortsFeed = currentState.shortsFeed
        val page = shortsFeed.nextPage ?: return
        val url = canonicalChannelUrl ?: currentChannelUrl ?: return
        if (shortsFeed.isLoading || shortsFeed.isLoadingMore) return

        updateSuccessState { state ->
            state.copy(shortsFeed = state.shortsFeed.copy(isLoadingMore = true))
        }

        viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextChannelShortsPage(
                    channelUrl = url,
                    page = page,
                    fallbackAvatarUrl = currentState.details.avatarUrl
                )
                updateSuccessState { state ->
                    state.copy(
                        shortsFeed = state.shortsFeed.copy(
                            items = (state.shortsFeed.items + result.items).distinctBy { it.id },
                            isLoadingMore = false,
                            nextPage = result.nextPage
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("ChannelViewModel", "Failed to load next shorts page: ${e.message}")
                updateSuccessState { state ->
                    state.copy(shortsFeed = state.shortsFeed.copy(isLoadingMore = false))
                }
            }
        }
    }

    private fun loadNextPlaylistsPage() {
        val currentState = _internalUiState.value as? ChannelUiState.Success ?: return
        val playlistsFeed = currentState.playlistsFeed
        val page = playlistsFeed.nextPage ?: return
        val url = canonicalChannelUrl ?: currentChannelUrl ?: return
        if (playlistsFeed.isLoading || playlistsFeed.isLoadingMore) return

        updateSuccessState { state ->
            state.copy(playlistsFeed = state.playlistsFeed.copy(isLoadingMore = true))
        }

        viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextChannelPlaylistsPage(url, page)
                updateSuccessState { state ->
                    val merged = (state.playlistsFeed.items + result.items).distinctBy { it.id }
                    val updatedDetails = state.details.copy(
                        playlists = merged,
                        nextPlaylistsPage = result.nextPage
                    )
                    currentDetails = updatedDetails
                    state.copy(
                        details = updatedDetails,
                        playlistsFeed = state.playlistsFeed.copy(
                            items = merged,
                            isLoadingMore = false,
                            nextPage = result.nextPage
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("ChannelViewModel", "Failed to load next playlists page: ${e.message}")
                updateSuccessState { state ->
                    state.copy(playlistsFeed = state.playlistsFeed.copy(isLoadingMore = false))
                }
            }
        }
    }

    private fun loadNextPostsPage() {
        val currentState = _internalUiState.value as? ChannelUiState.Success ?: return
        val postsFeed = currentState.postsFeed
        val page = postsFeed.nextPage ?: return
        val details = currentState.details
        val channelId = details.id.takeIf { it.isNotBlank() }
            ?: VideoUtils.extractChannelId(currentChannelUrl.orEmpty())
            ?: return
        if (postsFeed.isLoading || postsFeed.isLoadingMore) return

        updateSuccessState { state ->
            state.copy(postsFeed = state.postsFeed.copy(isLoadingMore = true))
        }

        viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextChannelPostsPage(
                    channelId = channelId,
                    page = page,
                    fallbackChannelName = details.name,
                    fallbackAvatarUrl = details.avatarUrl
                )
                updateSuccessState { state ->
                    state.copy(
                        postsFeed = state.postsFeed.copy(
                            items = (state.postsFeed.items + result.items).distinctBy { it.id },
                            isLoadingMore = false,
                            nextPage = result.nextPage
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("ChannelViewModel", "Failed to load next posts page: ${e.message}")
                updateSuccessState { state ->
                    state.copy(postsFeed = state.postsFeed.copy(isLoadingMore = false))
                }
            }
        }
    }

    private fun resolveCanonicalChannelUrl(channelId: String, fallbackUrl: String): String {
        return if (channelId.startsWith("UC") && !channelId.contains("/")) {
            Constants.YouTube.CHANNEL_URL_PREFIX + channelId
        } else {
            fallbackUrl
        }
    }

    private inline fun updateSuccessState(transform: (ChannelUiState.Success) -> ChannelUiState.Success) {
        _internalUiState.update { current ->
            if (current is ChannelUiState.Success) transform(current) else current
        }
    }

    private fun observeSubscription(channelId: String) {
        subscriptionJob?.cancel()
        subscriptionJob = viewModelScope.launch {
            libraryRepository.observeSubscription(channelId).collectLatest { sub ->
                _isSubscribed.value = sub != null
                _isChannelNotificationsEnabled.value = sub?.notificationsEnabled ?: true
            }
        }
    }

    fun toggleSubscription() {
        val details = currentDetails ?: return
        viewModelScope.launch {
            toggleSubscriptionUseCase(
                SubscriptionEntity(
                    channelId = details.id,
                    name = details.name,
                    thumbnailUrl = details.avatarUrl,
                    subscriberCount = details.subscriberCount
                )
            )
        }
    }

    fun toggleChannelNotifications() {
        val details = currentDetails ?: return
        viewModelScope.launch {
            val newEnabled = !_isChannelNotificationsEnabled.value
            libraryRepository.setChannelNotificationsEnabled(details.id, newEnabled)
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
                if (newEnabled) "Notifications enabled for ${details.name}"
                else "Notifications muted for ${details.name}"
            )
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

    fun dismissDownloadDialog() {
        _downloadState.value = DownloadDialogState.Idle
    }
}

@androidx.compose.runtime.Immutable
sealed interface ChannelUiState {
    object Loading : ChannelUiState
    data class Success(
        val details: ChannelDetails,
        val selectedTab: ChannelTab = ChannelTab.VIDEOS,
        val isFetchingNextPage: Boolean = false,
        val shortsFeed: ChannelTabFeed<VideoItem> = ChannelTabFeed(),
        val playlistsFeed: ChannelTabFeed<PlaylistItem> = ChannelTabFeed(),
        val postsFeed: ChannelTabFeed<ChannelPostItem> = ChannelTabFeed()
    ) : ChannelUiState
    data class Error(val error: PlayTubeError) : ChannelUiState
}
