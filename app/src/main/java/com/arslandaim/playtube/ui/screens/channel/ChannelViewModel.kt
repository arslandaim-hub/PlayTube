/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.channel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.local.FavoriteEntity
import com.arslandaim.playtube.domain.model.ChannelDetails
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.usecase.*
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import com.arslandaim.playtube.utils.HistoryUtils.applyHistory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import javax.inject.Inject

@HiltViewModel
class ChannelViewModel @Inject constructor(
    private val getChannelDetailsUseCase: GetChannelDetailsUseCase,
    private val toggleSubscriptionUseCase: ToggleSubscriptionUseCase,
    private val libraryRepository: LibraryRepository,
    private val videoRepository: com.arslandaim.playtube.domain.repository.VideoRepository,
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
            ChannelUiState.Success(state.details.copy(videos = state.details.videos.applyHistory(history)))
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
    private var nextPage: Page? = null
    private var isFetchingNextPage = false

    private var subscriptionJob: Job? = null

    fun loadChannel(channelUrl: String) {
        if (currentChannelUrl == channelUrl && _internalUiState.value is ChannelUiState.Success) return
        currentChannelUrl = channelUrl
        nextPage = null

        viewModelScope.launch {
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
                    _internalUiState.value = ChannelUiState.Success(details)
                    
                    // 2. Observe using the REAL canonical channel ID (handles cases where URL was a name/@handle)
                    if (details.id != immediateId) {
                        observeSubscription(details.id)
                    }
                }
                .onFailure { exception ->
                    _internalUiState.value = ChannelUiState.Error(PlayTubeError.fromThrowable(exception))
                }
        }
    }

    fun loadNextPage() {
        val url = currentChannelUrl
        val page = nextPage
        val currentState = _internalUiState.value
        
        if (isFetchingNextPage || page == null || url == null || currentState !is ChannelUiState.Success) return

        isFetchingNextPage = true
        _internalUiState.value = currentState.copy(isFetchingNextPage = true)

        viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextChannelVideosPage(url, page)
                val updatedState = _internalUiState.value
                if (updatedState is ChannelUiState.Success) {
                    nextPage = result.nextPage
                    val updatedDetails = updatedState.details.copy(
                        videos = (updatedState.details.videos + result.items).distinctBy { it.id },
                        nextVideosPage = result.nextPage
                    )
                    currentDetails = updatedDetails
                    _internalUiState.value = ChannelUiState.Success(
                        details = updatedDetails,
                        isFetchingNextPage = false
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
                val errorState = _internalUiState.value
                if (errorState is ChannelUiState.Success) {
                    _internalUiState.value = errorState.copy(isFetchingNextPage = false)
                }
            } finally {
                isFetchingNextPage = false
            }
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
        val isFetchingNextPage: Boolean = false
    ) : ChannelUiState
    data class Error(val error: PlayTubeError) : ChannelUiState
}
