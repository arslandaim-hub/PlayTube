/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.*
import com.arslandaim.playtube.di.ApplicationScope
import com.arslandaim.playtube.domain.model.*
import com.arslandaim.playtube.domain.repository.*
import com.arslandaim.playtube.domain.usecase.*
import com.arslandaim.playtube.services.PlaybackService
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.utils.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.schabi.newpipe.extractor.Page
import java.io.File
import javax.inject.Inject
import kotlin.math.abs

import androidx.media3.common.text.Cue

@UnstableApi
@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val getVideoStreamsUseCase: GetVideoStreamsUseCase,
    private val downloadVideoUseCase: DownloadVideoUseCase,
    private val getPlaylistDetailsUseCase: GetPlaylistDetailsUseCase,
    private val downloadRepository: DownloadRepository,
    val libraryRepository: LibraryRepository,
    private val videoRepository: VideoRepository,
    private val addToHistoryUseCase: AddToHistoryUseCase,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val isFavoriteUseCase: IsFavoriteUseCase,
    private val isSavedUseCase: IsSavedUseCase,
    private val toggleSubscriptionUseCase: ToggleSubscriptionUseCase,
    private val isSubscribedUseCase: IsSubscribedUseCase,
    private val updateWatchProgressUseCase: UpdateWatchProgressUseCase,
    private val updateUserInterestsUseCase: UpdateUserInterestsUseCase,
    private val getSponsorSegmentsUseCase: GetSponsorSegmentsUseCase,
    private val preferencesManager: PreferencesManager,
    private val connectivityObserver: ConnectivityObserver,
    private val playbackManager: PlaybackManager,
    private val playbackPrefetcher: com.arslandaim.playtube.data.network.PlaybackPrefetcher,
    private val okHttpClient: okhttp3.OkHttpClient,
    @ApplicationScope private val externalScope: CoroutineScope,
    val miniPlayerManager: MiniPlayerManager,
    val sleepTimerManager: SleepTimerManager,
    val queueManager: QueueManager
) : ViewModel() {

    val player: Player = playbackManager.player
    
    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    val isBuffering: StateFlow<Boolean> = playbackManager.isBuffering
    val isPlaying: StateFlow<Boolean> = playbackManager.isPlaying
    val renderedVideoId: StateFlow<String?> = playbackManager.renderedVideoId
    val currentPosition: StateFlow<Long> = playbackManager.currentPosition
    val duration: StateFlow<Long> = playbackManager.duration
    val bufferedPosition: StateFlow<Long> = playbackManager.bufferedPosition
    val playbackStats: StateFlow<PlaybackStats> = playbackManager.playbackStats

    private val _isLoadingVideo = MutableStateFlow(false)
    val isLoadingVideo: StateFlow<Boolean> = _isLoadingVideo.asStateFlow()

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()

    private val _isSaved = MutableStateFlow(false)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    private val _isSubscribed = MutableStateFlow(false)
    val isSubscribed: StateFlow<Boolean> = _isSubscribed.asStateFlow()

    private val _currentPlaylist = MutableStateFlow<PlaylistDetails?>(null)
    val currentPlaylist: StateFlow<PlaylistDetails?> = _currentPlaylist.asStateFlow()

    private val _playlistIndex = MutableStateFlow(-1)
    val playlistIndex: StateFlow<Int> = _playlistIndex.asStateFlow()

    private val _isCcEnabled = MutableStateFlow(false)
    val isCcEnabled: StateFlow<Boolean> = _isCcEnabled.asStateFlow()

    private val _isAutoplayEnabled = MutableStateFlow(true)
    val isAutoplayEnabled: StateFlow<Boolean> = _isAutoplayEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    val sleepTimerRemainingTime: StateFlow<Int?> = sleepTimerManager.remainingTime
    val shouldCloseAppOnTimerFinish: StateFlow<Boolean> = sleepTimerManager.shouldCloseApp

    private val _isRecovering = MutableStateFlow(false)
    val isRecovering: StateFlow<Boolean> = _isRecovering.asStateFlow()

    private val _playbackConnectionState = MutableStateFlow(PlaybackConnectionState.CONNECTED)
    val playbackConnectionState: StateFlow<PlaybackConnectionState> = _playbackConnectionState.asStateFlow()

    private val _selectedSubtitleLanguage = MutableStateFlow<String?>(null)
    val selectedSubtitleLanguage: StateFlow<String?> = _selectedSubtitleLanguage.asStateFlow()

    private val _selectedSubtitle = MutableStateFlow<SubtitleItem?>(null)
    val selectedSubtitle: StateFlow<SubtitleItem?> = _selectedSubtitle.asStateFlow()

    val currentCues: StateFlow<List<Cue>> = playbackManager.currentCues
    val activeSubtitleText: StateFlow<String?> = playbackManager.activeSubtitleText

    val availableSubtitles: StateFlow<List<SubtitleItem>> = uiState.map { state ->
        if (state is PlayerUiState.Success) state.bundle.subtitles else emptyList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedAudioStream = MutableStateFlow<StreamItem?>(null)
    val selectedAudioStream: StateFlow<StreamItem?> = _selectedAudioStream.asStateFlow()

    val availableAudioStreams: StateFlow<List<StreamItem>> = uiState.map { state ->
        if (state is PlayerUiState.Success) {
            val streams = state.bundle.audioStreams
            val distinctByTrack = streams
                .groupBy { "${it.languageTag ?: "und"}:${it.trackType ?: "ORIGINAL"}" }
                .values
                .mapNotNull { group ->
                    group.maxByOrNull { it.quality.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
                }
            if (distinctByTrack.size > 1) distinctByTrack else emptyList()
        } else {
            emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val volumeBoostLevel: StateFlow<VolumeBoostLevel> = playbackManager.volumeBoostLevel
    val isAudioOnlyMode: StateFlow<Boolean> = playbackManager.isAudioOnlyMode

    val isIncognitoMode: StateFlow<Boolean> = preferencesManager.isIncognitoMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val preferredQuality: StateFlow<String> = preferencesManager.preferredQuality
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Auto")

    val subtitleFontSize: StateFlow<Float> = preferencesManager.subtitleFontSize
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 16f)

    val subtitleBackgroundOpacity: StateFlow<Float> = preferencesManager.subtitleBackgroundOpacity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.65f)

    val isPlayerGesturesEnabled: StateFlow<Boolean> = preferencesManager.isPlayerGesturesEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val chapters: StateFlow<List<VideoChapter>> = uiState.map { state ->
        if (state is PlayerUiState.Success) {
            VideoChapterParser.parseChapters(state.bundle.description)
        } else {
            emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _currentQuality = MutableStateFlow<String?>(null)
    val currentQuality: StateFlow<String?> = _currentQuality.asStateFlow()

    val displayQuality: StateFlow<String> = combine(
        preferredQuality,
        currentQuality,
        playbackManager.activeStreamQuality,
        playbackStats
    ) { preferred, current, activeQual, stats ->
        formatDisplayQualityLabel(
            preferredQuality = preferred,
            currentQuality = current,
            activeStreamQuality = activeQual,
            statsResolution = stats.resolution
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Auto")

    val isRelatedVideosCompact: StateFlow<Boolean> = preferencesManager.isRelatedVideosCompact
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _isSpeedBoosted = MutableStateFlow(false)
    val isSpeedBoosted: StateFlow<Boolean> = _isSpeedBoosted.asStateFlow()

    val sponsorSegments: StateFlow<List<com.arslandaim.playtube.domain.model.SponsorSegment>> = playbackManager.sponsorSegmentsFlow

    val activeFlaggedSponsorSegment: StateFlow<com.arslandaim.playtube.domain.model.SponsorSegment?> =
        playbackManager.activeFlaggedSponsorSegment

    val sponsorBlockMode: StateFlow<com.arslandaim.playtube.domain.model.SponsorBlockMode> = combine(
        preferencesManager.isSponsorBlockSkipEnabled,
        preferencesManager.isSponsorBlockFlagOnlyEnabled
    ) { skipEnabled, flagOnlyEnabled ->
        com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(skipEnabled, flagOnlyEnabled)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP)

    val isSponsorBlockFlagPillVisible: StateFlow<Boolean> = preferencesManager.isSponsorBlockFlagPillVisible
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private var sponsorSegmentsFetchedVideoId: String? = null

    private val _playbackPitch = MutableStateFlow(1f)
    val playbackPitch: StateFlow<Float> = _playbackPitch.asStateFlow()

    private val _seekAmount = MutableStateFlow(0)
    val seekAmount: StateFlow<Int> = _seekAmount.asStateFlow()

    private val _showSeekFeedback = MutableStateFlow(false)
    val showSeekFeedback: StateFlow<Boolean> = _showSeekFeedback.asStateFlow()

    private val _isSeekForward = MutableStateFlow(true)
    val isSeekForward: StateFlow<Boolean> = _isSeekForward.asStateFlow()

    private val _showStatsForNerds = MutableStateFlow(false)
    val showStatsForNerds: StateFlow<Boolean> = _showStatsForNerds.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _downloadState = MutableStateFlow<DownloadDialogState>(DownloadDialogState.Idle)
    val downloadState: StateFlow<DownloadDialogState> = _downloadState.asStateFlow()

    private val _comments = MutableStateFlow<List<CommentItem>>(emptyList())
    val comments: StateFlow<List<CommentItem>> = _comments.asStateFlow()

    private val _isFetchingComments = MutableStateFlow(false)
    val isFetchingComments: StateFlow<Boolean> = _isFetchingComments.asStateFlow()

    private val _replyThreads = MutableStateFlow<Map<String, CommentRepliesThreadState>>(emptyMap())
    val replyThreads: StateFlow<Map<String, CommentRepliesThreadState>> = _replyThreads.asStateFlow()

    /**
     * Gates related-video cards, comments, and Phase-2 `/next` enrichment until ExoPlayer renders
     * the first video frame (or a short safety deadline) so startup bandwidth and CPU go 100% to playback.
     */
    private val _isSecondaryContentReady = MutableStateFlow(false)
    val isSecondaryContentReady: StateFlow<Boolean> = _isSecondaryContentReady.asStateFlow()

    private var nextCommentsPage: Page? = null
    private val replyJobs = mutableMapOf<String, Job>()

    val downloadedVideoIds: StateFlow<Set<String>> = downloadRepository.getAllDownloads()
        .map { list -> 
            list.filter { it.status == DownloadStatus.COMPLETED }
                .map { it.videoId }
                .toSet() 
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private var currentBundle: StreamBundle? = null
    var currentVideoItem: VideoItem? = null
    private var currentVideoId: String? = null
    private var loadingJob: Job? = null
    private var nextRelatedPage: Page? = null
    private var isFetchingNextRelatedPage = false
    private var lastSavedPosition = 0L
    private var hasUpdatedInterestsForCurrentVideo = false
    private var isStalledDueToNetwork = false
    private var wasPlayingBeforeNetworkLoss = false
    private var lastFailedPosition = 0L
    private var lastPauseTimestamp = 0L
    private var retryCount = 0
    private var recoveryAttempts = 0
    private var retryJob: Job? = null
    private var preloadingJob: Job? = null
    private var subtitleLoadJob: Job? = null
    private var secondaryContentGateJob: Job? = null
    private var metadataEnrichmentJob: Job? = null
    private var isPreloaded = false
    private val sessionHistory = mutableListOf<String>()

    init {
        viewModelScope.launch {
            playbackManager.activeStreamQuality.collect { activeQuality ->
                if (activeQuality != null && _currentQuality.value?.startsWith("Local") != true) {
                    _currentQuality.value = activeQuality
                }
            }
        }
        viewModelScope.launch {
            playbackManager.playbackError.collect { handlePlayerError(it) }
        }
        viewModelScope.launch {
            playbackManager.recoveryRequired.collect { pos ->
                lastFailedPosition = pos
                recoverExpiredUrl()
            }
        }
        viewModelScope.launch {
            playbackManager.mediaItemTransition.collect { videoId ->
                if (videoId != null && videoId != currentVideoId) {
                    // Pre-fill UI with basic metadata from player if available to avoid skeleton stall
                    val metadata = player.mediaMetadata
                    if (metadata.title != null) {
                        val placeholderVideo = VideoItem(
                            id = videoId,
                            title = metadata.title.toString(),
                            thumbnailUrl = metadata.artworkUri?.toString() ?: "",
                            uploaderName = metadata.artist?.toString() ?: "",
                            uploaderUrl = null,
                            uploaderThumbnailUrl = null,
                            viewCount = 0,
                            uploadDate = null,
                            rawUploadDate = null,
                            duration = player.duration / 1000,
                            isShort = false
                        )
                        updateUiWithPlaceholder(placeholderVideo)
                        miniPlayerManager.updateMetadata(placeholderVideo)
                    }
                    loadVideoMetadata(videoId)
                }
            }
        }
        viewModelScope.launch {
            playbackManager.playbackEnded.collect {
                saveWatchProgress()
                if (_repeatMode.value == RepeatMode.PLAY_NEXT && !sleepTimerManager.isTimerActive()) {
                    playNext()
                }
            }
        }
        viewModelScope.launch {
            playbackManager.isPlaying.collect { playing ->
                if (playing) {
                    isStalledDueToNetwork = false
                    wasPlayingBeforeNetworkLoss = false
                    _isRecovering.value = false
                    _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
                    retryCount = 0
                    recoveryAttempts = 0
                    retryJob?.cancel()
                } else {
                    saveWatchProgress()
                }
            }
        }
        viewModelScope.launch {
            playbackManager.currentPosition.collect { pos ->
                val dur = playbackManager.duration.value
                if (!isPreloaded && dur > 0) {
                    val progress = pos.toFloat() / dur
                    val remainingTime = dur - pos
                    if (progress > 0.9f || remainingTime < 60000) {
                        preloadNextVideo()
                    }
                }
                if (abs(pos - lastSavedPosition) >= 5000) {
                    saveWatchProgress()
                }
            }
        }

        // Load preferences
        viewModelScope.launch {
            preferencesManager.isSubtitlesEnabled.collect { enabled ->
                if (_isCcEnabled.value != enabled) {
                    _isCcEnabled.value = enabled
                    val activeVideoId = currentVideoId
                    val targetSub = _selectedSubtitle.value
                    if (enabled && activeVideoId != null && targetSub != null) {
                        applySubtitleTrackAsync(activeVideoId, targetSub, enableCc = true)
                    } else {
                        if (!enabled) {
                            subtitleLoadJob?.cancel()
                            subtitleLoadJob = null
                        }
                        playbackManager.updateCcState(enabled, _selectedSubtitleLanguage.value, _selectedSubtitle.value)
                    }
                }
            }
        }
        viewModelScope.launch {
            preferencesManager.preferredSubtitleLanguage.collect { lang ->
                val available = (uiState.value as? PlayerUiState.Success)?.bundle?.subtitles ?: emptyList()
                if (available.isEmpty() || lang == null || available.any { it.languageTag.equals(lang, ignoreCase = true) }) {
                    _selectedSubtitleLanguage.value = lang
                    playbackManager.updateCcState(_isCcEnabled.value, lang, _selectedSubtitle.value)
                }
            }
        }
        viewModelScope.launch {
            preferencesManager.isAutoplayEnabled.collect { _isAutoplayEnabled.value = it }
        }
        viewModelScope.launch {
            preferencesManager.repeatMode.collect { savedMode ->
                val mode = try { RepeatMode.valueOf(savedMode) } catch (e: Exception) { RepeatMode.OFF }
                _repeatMode.value = mode
                playbackManager.player.repeatMode = if (mode == RepeatMode.REPEAT_ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            }
        }

        // Network recovery: auto-resume as soon as validated connectivity returns
        viewModelScope.launch {
            connectivityObserver.observe().collectLatest { status ->
                when (status) {
                    ConnectivityObserver.Status.Available -> {
                        if (isStalledDueToNetwork) {
                            retryCount = 0
                            recoveryAttempts = 0
                            retryJob?.cancel()
                            if (_uiState.value is PlayerUiState.Error) {
                                retryCurrentVideo()
                            } else {
                                _playbackConnectionState.value = PlaybackConnectionState.RECONNECTING
                                _isRecovering.value = true
                                retryPlayback()
                            }
                        }
                    }
                    ConnectivityObserver.Status.Lost, ConnectivityObserver.Status.Unavailable -> {
                        if (isStalledDueToNetwork && _uiState.value is PlayerUiState.Success) {
                            retryJob?.cancel()
                            _playbackConnectionState.value = PlaybackConnectionState.WAITING_FOR_NETWORK
                            _isRecovering.value = true
                        }
                    }
                    else -> {}
                }
            }
        }

        // Remote events
        viewModelScope.launch { queueManager.skipToNextEvent.collect { playNext() } }
        viewModelScope.launch { queueManager.skipToPreviousEvent.collect { playPrevious() } }

        viewModelScope.launch {
            playbackManager.onSponsorSkipped.collect { segment ->
                _snackbarMessage.emit(context.getString(R.string.skipped_segment, segment.category))
            }
        }

        viewModelScope.launch {
            combine(
                preferencesManager.isSponsorBlockSkipEnabled,
                preferencesManager.isSponsorBlockFlagOnlyEnabled
            ) { skipEnabled, flagOnlyEnabled ->
                com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(skipEnabled, flagOnlyEnabled)
            }.collect { mode ->
                playbackManager.setSponsorBlockMode(mode)
                if (mode == com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED) {
                    sponsorSegmentsFetchedVideoId = null
                } else {
                    val activeId = currentVideoId
                    if (!activeId.isNullOrBlank() && sponsorSegmentsFetchedVideoId != activeId) {
                        fetchSponsorSegmentsIfNeeded(activeId, mode)
                    }
                }
            }
        }
    }

    private fun fetchSponsorSegmentsIfNeeded(
        videoId: String,
        mode: com.arslandaim.playtube.domain.model.SponsorBlockMode = sponsorBlockMode.value
    ) {
        if (videoId.isBlank() || mode == com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED) {
            return
        }
        if (sponsorSegmentsFetchedVideoId == videoId) return
        sponsorSegmentsFetchedVideoId = videoId
        viewModelScope.launch {
            getSponsorSegmentsUseCase(videoId)
                .onSuccess { segments ->
                    val latestMode = com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(
                        skipEnabled = preferencesManager.isSponsorBlockSkipEnabled.first(),
                        flagOnlyEnabled = preferencesManager.isSponsorBlockFlagOnlyEnabled.first()
                    )
                    if (currentVideoId == videoId &&
                        latestMode != com.arslandaim.playtube.domain.model.SponsorBlockMode.DISABLED
                    ) {
                        playbackManager.setSponsorSegments(segments)
                    }
                }
                .onFailure {
                    if (sponsorSegmentsFetchedVideoId == videoId) {
                        sponsorSegmentsFetchedVideoId = null
                    }
                }
        }
    }

    fun setSponsorBlockFlagPillVisible(visible: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSponsorBlockFlagPillVisible(visible)
        }
    }

    fun skipSponsorSegment(segment: com.arslandaim.playtube.domain.model.SponsorSegment) {
        playbackManager.skipSponsorSegment(segment)
    }

    private fun loadVideoMetadata(videoId: String) {
        if (videoId.isBlank() || videoId == currentVideoId) return
        loadingJob?.cancel()
        currentVideoId = videoId
        lastSavedPosition = 0L
        hasUpdatedInterestsForCurrentVideo = false
        nextRelatedPage = null
        isPreloaded = false
        preloadingJob?.cancel()

        loadingJob = viewModelScope.launch {
            val download = withContext(Dispatchers.IO) { downloadRepository.getDownloadByVideoIdResilient(videoId) }
            if (download != null && download.status == DownloadStatus.COMPLETED) {
                val localFile = File(download.filePath)
                if (withContext(Dispatchers.IO) { localFile.exists() }) {
                    val localSubtitles = if (!download.subtitlePath.isNullOrBlank() && withContext(Dispatchers.IO) { File(download.subtitlePath).exists() }) {
                        val subFile = File(download.subtitlePath)
                        val lang = download.subtitleLanguage ?: "en"
                        val format = if (subFile.name.endsWith(".ttml", ignoreCase = true)) "ttml" else "vtt"
                        listOf(
                            SubtitleItem(
                                id = "$lang:offline",
                                url = android.net.Uri.fromFile(subFile).toString(),
                                languageTag = lang,
                                format = format,
                                isAutoGenerated = false,
                                name = "Offline Subtitles"
                            )
                        )
                    } else emptyList()

                    val localBundle = StreamBundle(
                        videoStreams = emptyList(),
                        audioStreams = emptyList(),
                        title = download.title,
                        uploaderName = download.uploaderName,
                        uploaderUrl = null,
                        uploaderThumbnailUrl = null,
                        description = "Playing from local storage",
                        viewCount = 0,
                        uploadDate = null,
                        thumbnailUrl = download.thumbnailUrl,
                        subtitles = localSubtitles
                    )
                    currentBundle = localBundle
                    currentVideoItem = VideoItem(id = videoId, title = download.title, thumbnailUrl = download.thumbnailUrl, uploaderName = download.uploaderName, uploaderUrl = null, uploaderThumbnailUrl = null, viewCount = 0, uploadDate = null, rawUploadDate = null, duration = playbackManager.duration.value / 1000, isShort = false)
                    _uiState.value = PlayerUiState.Success(download.title, download.uploaderName, localBundle)
                    if (localSubtitles.isNotEmpty()) {
                        val activeSub = localSubtitles.first()
                        _selectedSubtitle.value = activeSub
                        _selectedSubtitleLanguage.value = activeSub.languageTag
                        _isCcEnabled.value = true
                        applySubtitleTrackAsync(videoId, activeSub, enableCc = true)
                    }
                    miniPlayerManager.updateMetadata(currentVideoItem)
                    _currentQuality.value = "Local (${download.quality})"
                    updatePlaylistIndex()
                    launch { isSavedUseCase(videoId).collectLatest { _isSaved.value = it } }
                    return@launch
                }
            }

            getVideoStreamsUseCase(videoId)
                .onSuccess { bundle ->
                    if (bundle.isUpcoming) {
                        _uiState.value = PlayerUiState.Upcoming(bundle.title, bundle.uploaderName, bundle.scheduledStartTime, bundle.thumbnailUrl)
                        miniPlayerManager.updateMetadata(VideoItem(id = videoId, title = bundle.title, thumbnailUrl = bundle.thumbnailUrl ?: "", uploaderName = bundle.uploaderName, uploaderUrl = bundle.uploaderUrl, uploaderThumbnailUrl = bundle.uploaderThumbnailUrl, viewCount = -1L, uploadDate = bundle.uploadDate, rawUploadDate = null, duration = 0, isShort = false))
                        return@onSuccess
                    }
                    val activeBundle = resolveInitialSubtitles(videoId, bundle)
                    currentBundle = activeBundle
                    currentVideoItem = VideoItem(id = videoId, title = activeBundle.title, thumbnailUrl = activeBundle.thumbnailUrl ?: "", uploaderName = activeBundle.uploaderName, uploaderUrl = activeBundle.uploaderUrl, uploaderThumbnailUrl = activeBundle.uploaderThumbnailUrl, viewCount = activeBundle.viewCount, uploadDate = activeBundle.uploadDate, rawUploadDate = null, duration = playbackManager.duration.value / 1000, isShort = false)
                    nextRelatedPage = activeBundle.nextRelatedVideosPage
                    _uiState.value = PlayerUiState.Success(activeBundle.title, activeBundle.uploaderName, activeBundle)
                    miniPlayerManager.updateMetadata(currentVideoItem)
                    syncAudioTrack(activeBundle)
                    updatePlaylistIndex()
                    
                    val uploaderId = VideoUtils.extractChannelId(bundle.uploaderUrl) ?: bundle.uploaderUrl
                    uploaderId?.let { id -> launch { isSubscribedUseCase(id).collectLatest { _isSubscribed.value = it } } }
                    launch { isSavedUseCase(videoId).collectLatest { _isSaved.value = it } }
                }
                .onFailure { _uiState.value = PlayerUiState.Error(PlayTubeError.fromThrowable(it)) }
        }
    }

    fun loadVideo(
        video: VideoItem,
        playlistId: String? = null,
        playlistTitle: String? = null,
        startPositionOverrideMs: Long? = null,
        forceRefresh: Boolean = false,
        preserveMiniPlayerState: Boolean = false
    ) {
        val videoId = video.id
        if (videoId.isBlank()) return

        if (!forceRefresh) {
            playbackPrefetcher.onVideoTapped(videoId)
        }
        
        val isSameVideo = currentVideoId == videoId && playbackManager.player.mediaItemCount > 0
        if (!forceRefresh && isSameVideo && _uiState.value is PlayerUiState.Success && !(uiState.value as PlayerUiState.Success).bundle.videoStreams.isEmpty()) {
            _isSecondaryContentReady.value = true
            if (!preserveMiniPlayerState) {
                expandFromMiniPlayer()
            }
            if (!playbackManager.isPlaying.value && playbackManager.player.playWhenReady) playbackManager.resume()
            return
        }

        if (!isSameVideo) {
            // Persist outgoing video progress while currentVideoId and ExoPlayer still match the outgoing item
            saveWatchProgress()
            playbackManager.stop()
            if (!preserveMiniPlayerState && playbackManager.isAudioOnlyMode.value) {
                playbackManager.setAudioOnlyMode(false)
            }
        }

        // If we are navigating within the same playlist, don't clear the playlist state to avoid UI flicker
        val keepPlaylist = playlistId != null && playlistId == _currentPlaylist.value?.id
        resetPlaybackState(videoId, video, keepPlaylist)
        
        if (playlistId != null && !keepPlaylist) {
            loadPlaylist(playlistId, playlistTitle)
        } else if (keepPlaylist) {
            updatePlaylistIndex()
        }

        if (!isSameVideo) {
            if (preserveMiniPlayerState && miniPlayerManager.isMinimized.value) {
                miniPlayerManager.updateMetadata(video)
            } else {
                miniPlayerManager.onNewVideoSelected(video)
            }
        }
        _isLoadingVideo.value = !isSameVideo || playbackManager.player.playbackState == Player.STATE_IDLE
        
        updateUiWithPlaceholder(video)
        
        // Restore Session Metadata (Speed, Pitch, Subtitles)
        viewModelScope.launch {
            var speed = preferencesManager.playbackSpeed.first()
            if (speed == 2.0f) {
                speed = 1.0f
                preferencesManager.setPlaybackSpeed(1.0f)
            }
            val pitch = preferencesManager.playbackPitch.first()
            _playbackSpeed.value = speed
            _playbackPitch.value = pitch
            playbackManager.setPlaybackSpeed(speed)
            playbackManager.setPitch(pitch)

            val subsEnabled = preferencesManager.isSubtitlesEnabled.first()
            val lang = preferencesManager.preferredSubtitleLanguage.first()
            _isCcEnabled.value = subsEnabled
            _selectedSubtitleLanguage.value = lang
            playbackManager.updateCcState(subsEnabled, lang)
        }
        
        viewModelScope.launch {
            if (shouldAllowBackgroundPlayback(
                    isBackgroundPlaySettingEnabled = preferencesManager.isBackgroundPlayEnabled.first(),
                    isAudioOnlyMode = playbackManager.isAudioOnlyMode.value
                )
            ) {
                runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
            }
        }
        
        loadingJob = viewModelScope.launch {
            val downloadDeferred = async(Dispatchers.IO) {
                downloadRepository.getDownloadByVideoIdResilient(videoId)
            }
            val resumeDeferred = async(Dispatchers.IO) {
                startPositionOverrideMs ?: getResumePosition(videoId)
            }

            val downloadedVideo = downloadDeferred.await()
            if (downloadedVideo != null && downloadedVideo.status == DownloadStatus.COMPLETED) {
                val localFile = File(downloadedVideo.filePath)
                if (withContext(Dispatchers.IO) { localFile.exists() }) {
                    val resumePos = resumeDeferred.await()
                    playLocal(videoId, downloadedVideo, localFile, isSameVideo, resumePos)
                    if (currentVideoId == videoId) _isLoadingVideo.value = false
                    return@launch
                }
            }

            // Phase 1: Fast-Path Stream Extraction (/youtubei/v1/player first, skipping /next related-videos wait)
            getVideoStreamsUseCase.fetchFastPlayable(videoId, forceRefresh = forceRefresh).onSuccess { bundle ->
                com.arslandaim.playtube.utils.InstantPlaybackTracker.onStreamResolved(videoId)
                if (bundle.isUpcoming) {
                    if (currentVideoId == videoId) {
                        _isLoadingVideo.value = false
                        _isSecondaryContentReady.value = true
                    }
                    _uiState.value = PlayerUiState.Upcoming(bundle.title, bundle.uploaderName, bundle.scheduledStartTime, bundle.thumbnailUrl)
                    miniPlayerManager.updateMetadata(
                        VideoItem(
                            id = videoId,
                            title = bundle.title,
                            thumbnailUrl = bundle.thumbnailUrl ?: "",
                            uploaderName = bundle.uploaderName,
                            uploaderUrl = bundle.uploaderUrl,
                            uploaderThumbnailUrl = bundle.uploaderThumbnailUrl,
                            viewCount = -1L,
                            uploadDate = bundle.uploadDate,
                            rawUploadDate = null,
                            duration = 0,
                            isShort = false
                        )
                    )
                    return@onSuccess
                }

                val preferred = preferredQuality.value
                playbackManager.setAutoQualityEnabled(preferred == "Auto")
                val stream = selectBestMatchingQuality(bundle.videoStreams, preferred)
                if (stream == null) {
                    if (currentVideoId == videoId) {
                        _isLoadingVideo.value = false
                        _uiState.value = PlayerUiState.Error(
                            PlayTubeError.Extraction(
                                errorMessage = "Couldn't load playable streams for this video. Please try again.",
                                debugMessage = "Empty videoStreams for $videoId"
                            )
                        )
                    }
                    return@onSuccess
                }

                // Start ExoPlayer FIRST before publishing related videos or firing secondary network requests
                val resumePos = if (bundle.isLive) 0L else resumeDeferred.await()
                playbackPrefetcher.cancelPrefetch(videoId)
                if (!isSameVideo || playbackManager.player.playbackState == Player.STATE_IDLE) {
                    playbackManager.play(videoId, bundle, stream, resumePos)
                }

                currentBundle = bundle
                nextRelatedPage = bundle.nextRelatedVideosPage
                syncAudioTrack(bundle)
                _currentQuality.value = stream.quality
                _uiState.value = PlayerUiState.Success(bundle.title, bundle.uploaderName, bundle)
                if (currentVideoId == videoId) _isLoadingVideo.value = false

                // Phase 2: Wait for first rendered video frame (or short safety deadline) before hydrating
                // related videos, comments, full /next metadata, SponsorBlock, and subtitles.
                scheduleSecondaryContentAndEnrichment(videoId, bundle, resumePos)
            }.onFailure {
                if (currentVideoId == videoId) _isLoadingVideo.value = false
                val mappedError = PlayTubeError.fromThrowable(it)
                if (mappedError.isNetworkRelated) {
                    isStalledDueToNetwork = true
                    if (startPositionOverrideMs != null && startPositionOverrideMs > 0L) {
                        lastFailedPosition = startPositionOverrideMs
                    }
                }
                _uiState.value = PlayerUiState.Error(mappedError)
            }
        }
    }

    private fun scheduleSecondaryContentAndEnrichment(
        videoId: String,
        initialBundle: StreamBundle,
        resumePos: Long
    ) {
        secondaryContentGateJob?.cancel()
        metadataEnrichmentJob?.cancel()
        secondaryContentGateJob = viewModelScope.launch {
            withTimeoutOrNull(SECONDARY_CONTENT_GATE_TIMEOUT_MS) {
                combine(renderedVideoId, isAudioOnlyMode, isPlaying) { renderedId, audioOnly, playing ->
                    renderedId == videoId || (audioOnly && playing)
                }.first { it }
            }
            if (currentVideoId != videoId) return@launch

            _isSecondaryContentReady.value = true

            // Non-blocking secondary lookups (now that video playback is underway)
            launch { isFavoriteUseCase(videoId).collectLatest { _isFavorite.value = it } }
            launch { isSavedUseCase(videoId).collectLatest { _isSaved.value = it } }
            launch {
                val mode = com.arslandaim.playtube.domain.model.resolveSponsorBlockMode(
                    skipEnabled = preferencesManager.isSponsorBlockSkipEnabled.first(),
                    flagOnlyEnabled = preferencesManager.isSponsorBlockFlagOnlyEnabled.first()
                )
                fetchSponsorSegmentsIfNeeded(videoId, mode)
            }
            val initialUploaderId = VideoUtils.extractChannelId(initialBundle.uploaderUrl) ?: initialBundle.uploaderUrl
            initialUploaderId?.let { id ->
                launch { isSubscribedUseCase(id).collectLatest { _isSubscribed.value = it } }
            }
            launch {
                if (preferencesManager.isHistoryEnabled.first()) {
                    addToHistoryUseCase(
                        HistoryEntity(
                            videoId = videoId,
                            title = initialBundle.title,
                            thumbnailUrl = initialBundle.thumbnailUrl ?: "",
                            uploaderName = initialBundle.uploaderName,
                            progressMs = resumePos
                        )
                    )
                }
            }

            if (!initialBundle.isMetadataEnriched) {
                metadataEnrichmentJob = launch {
                    getVideoStreamsUseCase(videoId, forceRefresh = false).onSuccess { enriched ->
                        if (currentVideoId != videoId) return@onSuccess
                        val base = currentBundle ?: initialBundle
                        val merged = base.mergeEnrichedMetadata(enriched)
                        currentBundle = merged
                        nextRelatedPage = merged.nextRelatedVideosPage
                        val currentState = _uiState.value
                        if (currentState is PlayerUiState.Success) {
                            _uiState.value = currentState.copy(
                                title = merged.title,
                                uploader = merged.uploaderName,
                                bundle = merged
                            )
                        }
                        getVideoStreamsUseCase.cacheEnriched(videoId, merged)

                        val enrichedUploaderId = VideoUtils.extractChannelId(merged.uploaderUrl) ?: merged.uploaderUrl
                        if (enrichedUploaderId != null && enrichedUploaderId != initialUploaderId) {
                            launch { isSubscribedUseCase(enrichedUploaderId).collectLatest { _isSubscribed.value = it } }
                        }

                        // Resolve sanitized subtitle cues asynchronously without rebuilding MediaSource
                        val withSubtitles = resolveInitialSubtitles(videoId, merged)
                        if (currentVideoId == videoId) {
                            currentBundle = withSubtitles
                            val updatedState = _uiState.value
                            if (updatedState is PlayerUiState.Success) {
                                _uiState.value = updatedState.copy(bundle = withSubtitles)
                            }
                        }
                    }.onFailure { e ->
                        PTLog.w("PlayerViewModel", "Background metadata enrichment skipped for $videoId: ${e.message}")
                    }
                }
            } else {
                // Already enriched (cache hit or full fallback): resolve subtitle cues asynchronously
                launch {
                    val activeBundle = resolveInitialSubtitles(videoId, initialBundle)
                    if (currentVideoId == videoId) {
                        currentBundle = activeBundle
                        val currentState = _uiState.value
                        if (currentState is PlayerUiState.Success) {
                            _uiState.value = currentState.copy(bundle = activeBundle)
                        }
                    }
                }
            }
        }
    }

    private fun playLocal(
        videoId: String,
        downloadedVideo: DownloadEntity,
        localFile: File,
        isSameVideo: Boolean,
        initialPositionMs: Long? = null
    ) {
        val localSubtitles = if (!downloadedVideo.subtitlePath.isNullOrBlank() && File(downloadedVideo.subtitlePath).exists()) {
            val subFile = File(downloadedVideo.subtitlePath)
            val lang = downloadedVideo.subtitleLanguage ?: "en"
            val format = if (subFile.name.endsWith(".ttml", ignoreCase = true)) "ttml" else "vtt"
            listOf(
                SubtitleItem(
                    id = "$lang:offline",
                    url = android.net.Uri.fromFile(subFile).toString(),
                    languageTag = lang,
                    format = format,
                    isAutoGenerated = false,
                    name = "Offline Subtitles"
                )
            )
        } else emptyList()

        val localBundle = StreamBundle(
            videoStreams = emptyList(), 
            audioStreams = emptyList(), 
            title = downloadedVideo.title, 
            uploaderName = downloadedVideo.uploaderName, 
            uploaderUrl = null, 
            uploaderThumbnailUrl = null, 
            description = "Playing from local storage", 
            viewCount = 0, 
            uploadDate = null, 
            thumbnailUrl = downloadedVideo.thumbnailUrl,
            subtitles = localSubtitles
        )
        currentBundle = localBundle
        _isSecondaryContentReady.value = true
        _uiState.value = PlayerUiState.Success(downloadedVideo.title, downloadedVideo.uploaderName, localBundle)

        if (localSubtitles.isNotEmpty()) {
            val activeSub = localSubtitles.first()
            _selectedSubtitle.value = activeSub
            _selectedSubtitleLanguage.value = activeSub.languageTag
            _isCcEnabled.value = true
        }

        if (!isSameVideo) {
            val initialPos = (initialPositionMs ?: 0L).coerceAtLeast(0L)
            playbackManager.playLocal(
                videoId = videoId, 
                file = localFile, 
                title = downloadedVideo.title, 
                uploader = downloadedVideo.uploaderName, 
                thumbnail = downloadedVideo.thumbnailUrl,
                bundle = localBundle,
                startPosition = initialPos
            )
            if (initialPositionMs == null) {
                viewModelScope.launch {
                    val seekPos = getResumePosition(videoId)
                    if (seekPos > 0L && currentVideoId == videoId) {
                        playbackManager.player.seekTo(seekPos)
                    }
                }
            }
        }
        if (localSubtitles.isNotEmpty()) {
            applySubtitleTrackAsync(videoId, localSubtitles.first(), enableCc = true)
        }
        _currentQuality.value = "Local (${downloadedVideo.quality})"

        // Populate downloaded videos playlist stack if no active online playlist
        viewModelScope.launch {
            val completedDownloads = withContext(Dispatchers.IO) {
                downloadRepository.getAllDownloads().first().filter { it.status == DownloadStatus.COMPLETED }
            }
            if (completedDownloads.isNotEmpty() && (_currentPlaylist.value == null || _currentPlaylist.value?.id == "downloads")) {
                val downloadedVideos = completedDownloads.map { it.toVideoItem() }
                val downloadedPlaylist = PlaylistDetails(
                    id = "downloads",
                    title = context.getString(R.string.downloaded_videos),
                    uploaderName = context.getString(R.string.offline_downloads),
                    uploaderUrl = null,
                    thumbnailUrl = downloadedVideo.thumbnailUrl,
                    videos = downloadedVideos
                )
                _currentPlaylist.value = downloadedPlaylist
                updatePlaylistIndex()
            }
        }
    }

    private fun resetPlaybackState(videoId: String, video: VideoItem, keepPlaylist: Boolean = false) {
        subtitleLoadJob?.cancel()
        subtitleLoadJob = null
        secondaryContentGateJob?.cancel()
        secondaryContentGateJob = null
        metadataEnrichmentJob?.cancel()
        metadataEnrichmentJob = null
        _isSecondaryContentReady.value = false
        _isFavorite.value = false
        _isSaved.value = false
        _isSubscribed.value = false
        _currentQuality.value = null
        _selectedAudioStream.value = null
        _selectedSubtitle.value = null
        _isCcEnabled.value = false
        _comments.value = emptyList()
        nextCommentsPage = null
        clearReplyThreads()
        
        if (!keepPlaylist) {
            _currentPlaylist.value = null
            _playlistIndex.value = -1
        }

        sponsorSegmentsFetchedVideoId = null
        playbackManager.setSponsorSegments(emptyList())
        lastPauseTimestamp = 0L
        if (!sessionHistory.contains(videoId)) {
            sessionHistory.add(videoId)
            if (sessionHistory.size > 10) sessionHistory.removeAt(0)
        }
        loadingJob?.cancel()
        currentVideoId = videoId
        currentVideoItem = video
        nextRelatedPage = null
        lastSavedPosition = 0L
        hasUpdatedInterestsForCurrentVideo = false
        isStalledDueToNetwork = false
        wasPlayingBeforeNetworkLoss = false
        lastFailedPosition = 0L
        _isRecovering.value = false
        _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
        isPreloaded = false
        preloadingJob?.cancel()
        retryCount = 0
        recoveryAttempts = 0
        retryJob?.cancel()
    }

    private fun updateUiWithPlaceholder(video: VideoItem) {
        val placeholderBundle = StreamBundle(videoStreams = emptyList(), audioStreams = emptyList(), title = video.title, uploaderName = video.uploaderName, uploaderUrl = video.uploaderUrl, uploaderThumbnailUrl = video.uploaderThumbnailUrl, description = null, viewCount = video.viewCount, uploadDate = video.uploadDate, thumbnailUrl = video.thumbnailUrl, isMetadataEnriched = false)
        currentBundle = placeholderBundle
        _uiState.value = PlayerUiState.Success(video.title, video.uploaderName, placeholderBundle)
    }

    private suspend fun getResumePosition(videoId: String): Long {
        val item = libraryRepository.getHistoryItem(videoId)
        val dur = item?.durationMs ?: 0L

        val historyProgress = if (item != null && dur > 0 && item.progressMs < (dur * 0.90) && (dur - item.progressMs) > 5000L) {
            item.progressMs
        } else {
            0L
        }

        val lastSessionId = preferencesManager.lastPlayedVideoId.first()
        if (lastSessionId == videoId) {
            val lastPos = preferencesManager.lastPlayedPosition.first()
            if (lastPos > 0) {
                if (dur > 0 && (lastPos >= (dur * 0.90) || (dur - lastPos) <= 5000L)) {
                    return 0L
                }
                return lastPos
            }
        }
        return historyProgress
    }

    fun toggleFavorite(video: VideoItem? = null) {
        val target = video ?: currentVideoItem ?: return
        val activeBundle = if (video == null || video.id == currentVideoId) currentBundle else null
        val resolvedDuration = if (activeBundle != null && activeBundle.durationMs > 0L) {
            activeBundle.durationMs / 1000L
        } else {
            target.duration
        }
        val resolvedViewCount = if (activeBundle != null && activeBundle.viewCount > 0L) {
            activeBundle.viewCount
        } else {
            target.viewCount
        }
        val resolvedUploadDate = activeBundle?.uploadDate?.takeIf { it.isNotBlank() } ?: target.uploadDate

        viewModelScope.launch {
            val isFav = libraryRepository.isFavorite(target.id).first()
            toggleFavoriteUseCase(
                favorite = FavoriteEntity(
                    videoId = target.id,
                    title = target.title,
                    thumbnailUrl = target.thumbnailUrl,
                    uploaderName = target.uploaderName,
                    duration = resolvedDuration,
                    viewCount = resolvedViewCount,
                    uploadDate = resolvedUploadDate
                ),
                uploaderUrl = activeBundle?.uploaderUrl ?: target.uploaderUrl,
                category = activeBundle?.category,
                tags = activeBundle?.tags ?: emptyList(),
                relatedVideos = activeBundle?.relatedVideos ?: emptyList(),
                recordForRecommendations = true
            )
            _snackbarMessage.emit(if (isFav) context.getString(R.string.removed_from_favorites) else context.getString(R.string.added_to_favorites))
        }
    }

    fun toggleSubscription() {
        val bundle = currentBundle ?: return
        val uploaderId = VideoUtils.extractChannelId(bundle.uploaderUrl) ?: bundle.uploaderUrl ?: return
        viewModelScope.launch { toggleSubscriptionUseCase(SubscriptionEntity(channelId = uploaderId, name = bundle.uploaderName, thumbnailUrl = bundle.uploaderThumbnailUrl, subscriberCount = bundle.uploaderSubscriberCount)) }
    }

    fun retryCurrentVideo() {
        val videoId = currentVideoId
        val video = currentVideoItem
        retryJob?.cancel()
        retryCount = 0
        recoveryAttempts = 0

        if (_uiState.value is PlayerUiState.Success && videoId != null) {
            isStalledDueToNetwork = true
            wasPlayingBeforeNetworkLoss = true
            _playbackConnectionState.value = PlaybackConnectionState.RECONNECTING
            _isRecovering.value = true
            recoverExpiredUrl()
        } else if (video != null) {
            val resumeAt = lastFailedPosition.takeIf { it > 0L }
            loadVideo(video, startPositionOverrideMs = resumeAt, forceRefresh = true)
        }
    }

    private fun handlePlayerError(error: PlaybackException) {
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            playbackManager.player.seekToDefaultPosition()
            playbackManager.player.prepare()
            playbackManager.resume()
            return
        }
        val invalidResp = generateSequence<Throwable>(error) { it.cause }
            .take(8)
            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
        if (invalidResp != null && (invalidResp.responseCode == 403 || invalidResp.responseCode == 410)) {
            captureFailurePosition()
            recoverExpiredUrl()
            return
        }
        if (isNetworkError(error)) {
            captureFailurePosition()
            wasPlayingBeforeNetworkLoss = wasPlayingBeforeNetworkLoss || playbackManager.player.playWhenReady
            isStalledDueToNetwork = true

            if (_uiState.value !is PlayerUiState.Success) {
                _isRecovering.value = false
                _uiState.value = PlayerUiState.Error(PlayTubeError.fromThrowable(error))
                return
            }

            // Keep PlayerUiState.Success intact so metadata, comments, and last frame stay visible.
            viewModelScope.launch {
                if (trySwitchToCompletedDownload(lastFailedPosition)) {
                    return@launch
                }

                if (!connectivityObserver.isConnectedNow()) {
                    retryJob?.cancel()
                    _playbackConnectionState.value = PlaybackConnectionState.WAITING_FOR_NETWORK
                    _isRecovering.value = true
                } else {
                    _playbackConnectionState.value = PlaybackConnectionState.RECONNECTING
                    _isRecovering.value = true
                    scheduleRetry()
                }
            }
        } else {
            _isRecovering.value = false
            _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
            _uiState.value = PlayerUiState.Error(PlayTubeError.fromThrowable(error))
        }
    }

    private fun captureFailurePosition() {
        val currentPos = playbackManager.player.currentPosition
        if (currentPos > 0L) {
            lastFailedPosition = currentPos
        }
    }

    private fun isNetworkError(error: PlaybackException): Boolean {
        val networkCode = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> true
            else -> false
        }
        if (networkCode) return true
        return generateSequence<Throwable>(error) { it.cause }
            .take(8)
            .any {
                it is java.net.UnknownHostException ||
                    it is java.net.ConnectException ||
                    it is java.net.SocketTimeoutException ||
                    it is java.net.SocketException
            }
    }

    private fun scheduleRetry() {
        retryJob?.cancel()
        if (!connectivityObserver.isConnectedNow()) {
            _playbackConnectionState.value = PlaybackConnectionState.WAITING_FOR_NETWORK
            _isRecovering.value = true
            return
        }
        // Stage 1: up to 2 fast in-place retries; Stage 2: 1 fresh URL hot-swap (handles IP changes / expired URLs)
        if (retryCount >= 3) {
            _isRecovering.value = false
            _playbackConnectionState.value = PlaybackConnectionState.FAILED
            return
        }
        val attempt = retryCount
        val delayMs = (1L shl attempt) * 1000L // 1s, 2s, 4s
        retryCount++
        retryJob = viewModelScope.launch {
            delay(delayMs)
            if (!isStalledDueToNetwork) return@launch
            if (!connectivityObserver.isConnectedNow()) {
                _playbackConnectionState.value = PlaybackConnectionState.WAITING_FOR_NETWORK
                _isRecovering.value = true
                return@launch
            }
            if (attempt < 2) {
                retryPlayback()
            } else {
                recoverExpiredUrl()
            }
        }
    }

    private fun retryPlayback() {
        viewModelScope.launch {
            if (trySwitchToCompletedDownload(lastFailedPosition)) {
                return@launch
            }
            if (lastFailedPosition > 0L) {
                playbackManager.player.seekTo(lastFailedPosition)
            }
            playbackManager.player.prepare()
            if (wasPlayingBeforeNetworkLoss) {
                playbackManager.resume()
            } else {
                _isRecovering.value = false
                _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
                isStalledDueToNetwork = false
            }
        }
    }

    private suspend fun trySwitchToCompletedDownload(resumePosMs: Long): Boolean {
        val videoId = currentVideoId ?: return false
        val download = withContext(Dispatchers.IO) { downloadRepository.getDownloadByVideoIdResilient(videoId) }
            ?: return false
        if (download.status != DownloadStatus.COMPLETED) return false
        val localFile = File(download.filePath)
        if (!withContext(Dispatchers.IO) { localFile.exists() }) return false

        playLocal(videoId, download, localFile, isSameVideo = false, initialPositionMs = resumePosMs)
        isStalledDueToNetwork = false
        wasPlayingBeforeNetworkLoss = false
        _isRecovering.value = false
        _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
        return true
    }

    private fun recoverExpiredUrl() {
        val videoId = currentVideoId ?: return
        if (!connectivityObserver.isConnectedNow()) {
            isStalledDueToNetwork = true
            _playbackConnectionState.value = PlaybackConnectionState.WAITING_FOR_NETWORK
            _isRecovering.value = true
            return
        }
        if (recoveryAttempts >= 2) {
            _isRecovering.value = false
            if (_uiState.value is PlayerUiState.Success) {
                _playbackConnectionState.value = PlaybackConnectionState.FAILED
            } else {
                _uiState.value = PlayerUiState.Error(
                    PlayTubeError.Extraction("Couldn't resume playback. Please try again.")
                )
            }
            return
        }
        recoveryAttempts++
        val previousQuality = _currentQuality.value
        _isRecovering.value = true
        if (isStalledDueToNetwork) {
            _playbackConnectionState.value = PlaybackConnectionState.RECONNECTING
        }
        viewModelScope.launch {
            if (trySwitchToCompletedDownload(lastFailedPosition)) {
                return@launch
            }

            getVideoStreamsUseCase(videoId, forceRefresh = true).onSuccess { bundle ->
                if (currentVideoId != videoId) return@onSuccess
                val existingSuccess = _uiState.value as? PlayerUiState.Success
                val mergedBundle = if (existingSuccess != null) {
                    existingSuccess.bundle.copy(
                        videoStreams = bundle.videoStreams,
                        audioStreams = bundle.audioStreams,
                        dashVideoStreams = bundle.dashVideoStreams,
                        bestAudioStreamUrl = bundle.bestAudioStreamUrl,
                        lowBitrateAudioStreamUrl = bundle.lowBitrateAudioStreamUrl,
                        subtitles = bundle.subtitles,
                        clientUserAgent = bundle.clientUserAgent,
                        extractedAt = bundle.extractedAt
                    )
                } else {
                    bundle
                }
                currentBundle = mergedBundle
                _uiState.value = if (existingSuccess != null) {
                    existingSuccess.copy(bundle = mergedBundle)
                } else {
                    PlayerUiState.Success(bundle.title, bundle.uploaderName, mergedBundle)
                }
                syncAudioTrack(mergedBundle)
                
                val preferred = preferredQuality.value
                val primaryStream = selectBestMatchingQuality(mergedBundle.videoStreams, preferred)
                val stream = if (recoveryAttempts > 1 && previousQuality != null && mergedBundle.videoStreams.size > 1) {
                    mergedBundle.videoStreams.firstOrNull { it.quality != previousQuality } ?: primaryStream
                } else {
                    primaryStream
                }

                if (stream != null) {
                    // Seamless Hot-Swap Recovery at the exact interrupted position
                    playbackManager.hotSwapSource(videoId, mergedBundle, stream, lastFailedPosition)
                    _currentQuality.value = stream.quality
                    isStalledDueToNetwork = false
                    wasPlayingBeforeNetworkLoss = false
                    _isRecovering.value = false
                    _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
                } else {
                    _isRecovering.value = false
                    _playbackConnectionState.value = PlaybackConnectionState.FAILED
                    if (_uiState.value !is PlayerUiState.Success) {
                        _uiState.value = PlayerUiState.Error(
                            PlayTubeError.ContentUnavailable("No playable streams were found for this video.")
                        )
                    }
                }

                launch {
                    val activeBundle = resolveInitialSubtitles(videoId, mergedBundle)
                    if (currentVideoId == videoId) {
                        currentBundle = activeBundle
                    }
                }
            }.onFailure { err ->
                if (currentVideoId != videoId) return@onFailure
                val mappedError = PlayTubeError.fromThrowable(err)
                if (!connectivityObserver.isConnectedNow() || mappedError is PlayTubeError.Network) {
                    isStalledDueToNetwork = true
                    if (_uiState.value is PlayerUiState.Success) {
                        _playbackConnectionState.value = PlaybackConnectionState.WAITING_FOR_NETWORK
                        _isRecovering.value = true
                    } else {
                        _isRecovering.value = false
                        _uiState.value = PlayerUiState.Error(mappedError)
                    }
                } else {
                    _isRecovering.value = false
                    if (_uiState.value is PlayerUiState.Success) {
                        _playbackConnectionState.value = PlaybackConnectionState.FAILED
                    } else {
                        _uiState.value = PlayerUiState.Error(mappedError)
                    }
                }
            }
        }
    }

    private fun preloadNextVideo() {
        // Condition prevents preloading of next video when Autoplay is set to off.
        if (_repeatMode.value == RepeatMode.OFF || !_isAutoplayEnabled.value) return

        val next = getNextAutoplayVideo() ?: return
        isPreloaded = true
        preloadingJob = viewModelScope.launch(Dispatchers.IO) {
            val download = downloadRepository.getDownloadByVideoId(next.id)
            if (download != null && download.status == DownloadStatus.COMPLETED) {
                val localFile = File(download.filePath)
                if (localFile.exists()) {
                    withContext(Dispatchers.Main) {
                        if (_isAutoplayEnabled.value) playbackManager.prepareNextLocalSource(next, localFile)
                    }
                    return@launch
                }
            }

            videoRepository.preloadStreamBundle(next.id)
            getVideoStreamsUseCase(next.id).onSuccess { bundle -> withContext(Dispatchers.Main) { if (_isAutoplayEnabled.value) playbackManager.prepareNextSource(next, bundle) } }
        }
    }

    private fun getNextAutoplayVideo(): VideoItem? {
        val playlist = _currentPlaylist.value
        val index = _playlistIndex.value
        if (playlist != null && index != -1 && index < playlist.videos.size - 1) {
            return playlist.videos[index + 1]
        }

        val related = currentBundle?.relatedVideos ?: return null
        return related.find { it.id !in sessionHistory } ?: related.firstOrNull()
    }

    private fun saveWatchProgress() {
        val videoId = currentVideoId ?: return
        val loadedMediaId = playbackManager.player.currentMediaItem?.mediaId
        val pos = playbackManager.currentPosition.value.coerceAtLeast(0L)
        val dur = playbackManager.duration.value
        val bundle = currentBundle
        if (!canSaveProgressForMedia(
                targetVideoId = videoId,
                loadedMediaId = loadedMediaId,
                durationMs = dur,
                isLive = bundle?.isLive == true
            )
        ) {
            return
        }
        lastSavedPosition = pos
        val ratio = (pos.toFloat() / dur).coerceIn(0f, 1f)
        val shouldRecordInterests = !hasUpdatedInterestsForCurrentVideo && bundle != null && (pos >= 10_000L || ratio >= 0.15f)
        if (shouldRecordInterests) {
            hasUpdatedInterestsForCurrentVideo = true
        }
        externalScope.launch {
            val isLocal = currentQuality.value?.contains("Local") == true
            preferencesManager.setLastPlayedSession(videoId, pos, isLocal)
            
            if (preferencesManager.isHistoryEnabled.first()) {
                updateWatchProgressUseCase(videoId, pos, dur)
                if (shouldRecordInterests) {
                    updateUserInterestsUseCase.recordVideoEngagement(
                        com.arslandaim.playtube.domain.usecase.VideoEngagementSignal(
                            videoId = videoId,
                            title = bundle.title,
                            category = bundle.category,
                            tags = bundle.tags,
                            description = bundle.description,
                            uploaderName = bundle.uploaderName,
                            uploaderUrl = bundle.uploaderUrl,
                            uploaderThumbnailUrl = bundle.uploaderThumbnailUrl,
                            durationMs = dur,
                            watchRatio = ratio.coerceAtLeast(0.35f),
                            relatedVideos = bundle.relatedVideos,
                            isFavoriteBoost = false
                        )
                    )
                }
            }
        }
    }

    fun togglePlayPause() {
        if (playbackManager.isPlaying.value) {
            playbackManager.pause()
        } else {
            playbackManager.resume()
        }
    }
    fun seekTo(pos: Long) { playbackManager.seekTo(pos); saveWatchProgress() }
    fun setPlaybackSpeed(speed: Float) { 
        _playbackSpeed.value = speed
        playbackManager.setPlaybackSpeed(speed)
        viewModelScope.launch { preferencesManager.setPlaybackSpeed(speed) }
    }
    fun setTemporarySpeedBoost(active: Boolean) {
        _isSpeedBoosted.value = active
        if (active) {
            playbackManager.setPlaybackSpeed(2.0f)
        } else {
            playbackManager.setPlaybackSpeed(_playbackSpeed.value)
        }
    }
    fun setPlaybackPitch(pitch: Float) { 
        _playbackPitch.value = pitch
        playbackManager.setPitch(pitch)
        viewModelScope.launch { preferencesManager.setPlaybackPitch(pitch) }
    }
    fun setVolumeBoostLevel(level: VolumeBoostLevel) {
        playbackManager.setVolumeBoostLevel(level)
    }
    fun setAudioOnlyMode(enabled: Boolean) {
        playbackManager.setAudioOnlyMode(enabled)
        if (enabled) {
            runCatching {
                context.startService(Intent(context, PlaybackService::class.java))
            }.onFailure { error ->
                PTLog.w("PlayerViewModel", "Failed to start PlaybackService for audio-only mode: ${error.message}")
            }
        }
    }

    fun expandFromMiniPlayer() {
        if (playbackManager.isAudioOnlyMode.value) {
            playbackManager.setAudioOnlyMode(false)
        }
        miniPlayerManager.maximize()
    }
    fun setQuality(stream: StreamItem?) {
        val videoId = currentVideoId ?: return
        val bundle = currentBundle ?: return

        viewModelScope.launch {
            if (stream == null) {
                // User selected "Auto"
                playbackManager.setAutoQualityEnabled(true)
                preferencesManager.setPreferredQuality("Auto")
                val autoStream = selectAutoQuality(bundle.videoStreams)
                autoStream?.let { 
                    playbackManager.switchQualitySeamlessly(videoId, bundle, it)
                    _currentQuality.value = playbackManager.activeStreamQuality.value ?: it.quality
                }
            } else {
                playbackManager.setAutoQualityEnabled(false)
                preferencesManager.setPreferredQuality(stream.quality)
                playbackManager.switchQualitySeamlessly(videoId, bundle, stream)
                _currentQuality.value = stream.quality
            }
        }
    }

    fun toggleStatsForNerds() {
        _showStatsForNerds.value = !_showStatsForNerds.value
    }

    fun toggleRelatedVideosLayout() {
        viewModelScope.launch {
            preferencesManager.setRelatedVideosCompact(!isRelatedVideosCompact.value)
        }
    }

    private fun selectAutoQuality(streams: List<StreamItem>): StreamItem? {
        return playbackManager.selectAutoQualityStream(streams)
    }

    private fun selectBestMatchingQuality(streams: List<StreamItem>, preferred: String): StreamItem? {
        if (streams.isEmpty()) return null
        if (preferred == "Auto") return selectAutoQuality(streams)

        val targetHeight = VideoUtils.parseResolutionHeight(preferred).takeIf { it > 0 }
            ?: return selectAutoQuality(streams)

        val streamsWithHeight = streams.map { stream ->
            stream to VideoUtils.parseResolutionHeight(stream.quality)
        }

        // 1. Try exact height match (e.g. preferred "1080p", stream has "1080p60")
        val exactMatch = streamsWithHeight.find { it.second == targetHeight }
        if (exactMatch != null) return exactMatch.first

        // 2. Highest resolution <= targetHeight (e.g. preferred 1080p, max video quality 720p)
        val highestLowerOrEqual = streamsWithHeight
            .filter { it.second in 1..targetHeight }
            .maxByOrNull { it.second }
        if (highestLowerOrEqual != null) return highestLowerOrEqual.first

        // 3. Lowest resolution > targetHeight if all available streams exceed targetHeight
        val lowestHigher = streamsWithHeight
            .filter { it.second > targetHeight }
            .minByOrNull { it.second }
        if (lowestHigher != null) return lowestHigher.first

        return selectAutoQuality(streams)
    }

    private fun updateBundleWithSubtitle(preparedSub: SubtitleItem) {
        val bundle = currentBundle ?: return
        val existingSubtitles = bundle.subtitles.toMutableList()
        val index = if (preparedSub.id.isNotBlank()) {
            existingSubtitles.indexOfFirst { it.id == preparedSub.id }.takeIf { it != -1 }
                ?: existingSubtitles.indexOfFirst { it.languageTag.equals(preparedSub.languageTag, ignoreCase = true) }
        } else {
            existingSubtitles.indexOfFirst { it.languageTag.equals(preparedSub.languageTag, ignoreCase = true) }
        }
        if (index != -1) {
            existingSubtitles[index] = preparedSub
        } else {
            existingSubtitles.add(preparedSub)
        }
        val updatedBundle = bundle.copy(subtitles = existingSubtitles)
        currentBundle = updatedBundle
        val state = _uiState.value
        if (state is PlayerUiState.Success) {
            _uiState.value = state.copy(bundle = updatedBundle)
        }
    }

    private fun subtitleTrackKey(sub: SubtitleItem): String {
        return sub.id.ifBlank { "${sub.languageTag}:${if (sub.isAutoGenerated) "asr" else "manual"}" }
    }

    private suspend fun loadSubtitleCues(videoId: String, sub: SubtitleItem): Pair<SubtitleItem, List<SubtitleCue>> =
        withContext(Dispatchers.IO) {
            if (sub.url.startsWith("file:") || sub.url.startsWith("content:")) {
                val rawText = readLocalSubtitleText(sub.url)
                if (rawText.isNullOrBlank()) return@withContext sub to emptyList()
                val alreadySanitized = sub.url.contains("sub_v2_") && sub.url.endsWith(".vtt", ignoreCase = true)
                val vtt = if (alreadySanitized) rawText else SubtitleSanitizer.sanitizeWebVtt(rawText)
                return@withContext sub to SubtitleSanitizer.parseWebVttCues(vtt)
            }

            val lang = sub.languageTag
            val safeId = sub.id.ifBlank { lang }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val cacheFile = File(context.cacheDir, "sub_v2_${videoId}_${safeId}.vtt")

            if (cacheFile.exists() && cacheFile.length() > 15) {
                val cachedVtt = try {
                    cacheFile.readText(Charsets.UTF_8)
                } catch (_: Exception) {
                    ""
                }
                val cachedCues = SubtitleSanitizer.parseWebVttCues(cachedVtt)
                if (cachedCues.isNotEmpty()) {
                    val cachedSub = sub.copy(url = android.net.Uri.fromFile(cacheFile).toString(), format = "vtt")
                    return@withContext cachedSub to cachedCues
                }
            }

            val (normalizedUrl, _) = CaptionTrackResolver.normalizeSubtitleUrl(sub.url, sub.format)
            val candidateUrls = listOf(normalizedUrl, sub.url).filter { it.isNotBlank() }.distinct()

            for (targetUrl in candidateUrls) {
                try {
                    val requestBuilder = okhttp3.Request.Builder()
                        .url(targetUrl)
                        .header("User-Agent", Constants.DEFAULT_USER_AGENT)
                        .header("Accept-Language", "en-US,en;q=0.9")

                    okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                        if (response.isSuccessful) {
                            val rawText = response.body.string()
                            val cleanWebVtt = if (rawText.isNotBlank()) {
                                SubtitleSanitizer.sanitizeWebVtt(rawText)
                            } else ""
                            val cues = SubtitleSanitizer.parseWebVttCues(cleanWebVtt)
                            if (cues.isNotEmpty()) {
                                try {
                                    cacheFile.writeText(cleanWebVtt, Charsets.UTF_8)
                                } catch (e: Exception) {
                                    PTLog.w("PlayerViewModel", "Failed to cache subtitle file for $videoId: ${e.message}")
                                }
                                PTLog.d("PlayerViewModel", "Loaded ${cues.size} sanitized subtitle cues for $videoId ($lang)")
                                val cachedSub = sub.copy(url = android.net.Uri.fromFile(cacheFile).toString(), format = "vtt")
                                return@withContext cachedSub to cues
                            } else {
                                PTLog.w("PlayerViewModel", "Subtitle response had no parseable cues from $targetUrl for $videoId ($lang)")
                            }
                        } else {
                            PTLog.w("PlayerViewModel", "Subtitle HTTP request failed with code ${response.code} for $videoId ($lang)")
                        }
                    }
                } catch (e: Exception) {
                    PTLog.e("PlayerViewModel", "Error fetching subtitle track from $targetUrl for $videoId ($lang)", e)
                }
            }

            sub to emptyList()
        }

    private fun readLocalSubtitleText(uriString: String): String? {
        return try {
            val uri = android.net.Uri.parse(uriString)
            if (uri.scheme == "file") {
                val path = uri.path ?: return null
                File(path).takeIf { it.exists() }?.readText(Charsets.UTF_8)
            } else {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }
        } catch (e: Exception) {
            PTLog.w("PlayerViewModel", "Failed to read local subtitle URI $uriString: ${e.message}")
            null
        }
    }

    private fun applySubtitleTrackAsync(videoId: String, sub: SubtitleItem, enableCc: Boolean) {
        subtitleLoadJob?.cancel()
        val trackKey = subtitleTrackKey(sub)
        _selectedSubtitle.value = sub
        _selectedSubtitleLanguage.value = sub.languageTag

        if (playbackManager.hasLoadedExternalSubtitles(videoId, trackKey)) {
            playbackManager.updateCcState(enableCc, sub.languageTag, sub)
            return
        }

        subtitleLoadJob = viewModelScope.launch {
            val (preparedSub, cues) = loadSubtitleCues(videoId, sub)
            if (currentVideoId != videoId) return@launch
            _selectedSubtitle.value = preparedSub
            updateBundleWithSubtitle(preparedSub)
            playbackManager.setExternalSubtitleCues(
                videoId = videoId,
                trackKey = trackKey,
                cues = cues,
                subtitleItem = preparedSub,
                enableCc = enableCc && _isCcEnabled.value
            )
        }
    }

    fun setSubtitlesEnabled(enabled: Boolean) {
        _isCcEnabled.value = enabled
        if (!enabled) {
            subtitleLoadJob?.cancel()
            subtitleLoadJob = null
            playbackManager.updateCcState(false, _selectedSubtitleLanguage.value, _selectedSubtitle.value)
            viewModelScope.launch { preferencesManager.setSubtitlesEnabled(false) }
            return
        }

        viewModelScope.launch {
            preferencesManager.setSubtitlesEnabled(true)
            val available = (uiState.value as? PlayerUiState.Success)?.bundle?.subtitles
                ?: currentBundle?.subtitles
                ?: emptyList()
            val preferredLang = _selectedSubtitleLanguage.value ?: preferencesManager.preferredSubtitleLanguage.first()
            if (available.isEmpty()) {
                // Allow embedded captions (e.g. HLS/DASH live streams) when no sidecar tracks exist
                playbackManager.updateCcState(true, preferredLang, null)
                return@launch
            }

            val targetSub = _selectedSubtitle.value?.takeIf { sel ->
                available.any { it.id == sel.id || it.languageTag.equals(sel.languageTag, ignoreCase = true) }
            } ?: selectSubtitleTrack(available, preferredLang)

            val activeVideoId = currentVideoId
            if (targetSub != null && activeVideoId != null) {
                applySubtitleTrackAsync(activeVideoId, targetSub, enableCc = true)
            } else {
                playbackManager.updateCcState(true, preferredLang, null)
            }
        }
    }

    fun setSubtitleLanguage(lang: String?) { 
        viewModelScope.launch { 
            if (lang == null) {
                _selectedSubtitle.value = null
                setSubtitlesEnabled(false)
            } else { 
                val available = (uiState.value as? PlayerUiState.Success)?.bundle?.subtitles
                    ?: currentBundle?.subtitles
                    ?: emptyList()
                val matching = available.find { it.id.equals(lang, ignoreCase = true) }
                    ?: available.find { it.languageTag.equals(lang, ignoreCase = true) && !it.isAutoGenerated }
                    ?: available.find { it.languageTag.equals(lang, ignoreCase = true) }
                    ?: available.find { it.languageTag.startsWith(lang, ignoreCase = true) }

                if (matching != null) {
                    _isCcEnabled.value = true
                    _selectedSubtitle.value = matching
                    _selectedSubtitleLanguage.value = matching.languageTag
                    preferencesManager.setSubtitlesEnabled(true)
                    preferencesManager.setPreferredSubtitleLanguage(matching.languageTag)

                    val activeVideoId = currentVideoId
                    if (activeVideoId != null) {
                        applySubtitleTrackAsync(activeVideoId, matching, enableCc = true)
                    } else {
                        playbackManager.updateCcState(true, matching.languageTag, matching)
                    }
                } else {
                    subtitleLoadJob?.cancel()
                    subtitleLoadJob = null
                    _selectedSubtitleLanguage.value = lang
                    _isCcEnabled.value = false
                    playbackManager.updateCcState(false, lang, null)
                    preferencesManager.setSubtitlesEnabled(false)
                    preferencesManager.setPreferredSubtitleLanguage(lang)
                }
            } 
        } 
    }
    fun setAudioTrack(stream: StreamItem) {
        val videoId = currentVideoId ?: return
        val bundle = currentBundle ?: return
        _selectedAudioStream.value = stream
        playbackManager.switchAudioTrack(videoId, bundle, stream)
    }
    fun setAutoplayEnabled(enabled: Boolean) { _isAutoplayEnabled.value = enabled; viewModelScope.launch { preferencesManager.setAutoplayEnabled(enabled) } }
    
    fun setRepeatMode(mode: RepeatMode) {
        _repeatMode.value = mode
        playbackManager.player.repeatMode = if (mode == RepeatMode.REPEAT_ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        viewModelScope.launch { preferencesManager.setRepeatMode(mode.name) }

        // If repeat mode is off, video in the queue will not be played.
        // Clears out preloaded next item.
        if (mode == RepeatMode.OFF && _currentPlaylist.value == null) {
            while (playbackManager.player.mediaItemCount > 1) {
                playbackManager.player.removeMediaItem(1)
            }
        }

    }

    fun cycleRepeatMode() {
        val nextMode = when (_repeatMode.value) {
            RepeatMode.OFF -> RepeatMode.REPEAT_ONE
            RepeatMode.REPEAT_ONE -> RepeatMode.PLAY_NEXT
            RepeatMode.PLAY_NEXT -> RepeatMode.OFF
        }
        setRepeatMode(nextMode)
    }
    
    private var pendingSeekTargetMs: Long? = null

    fun performSeek(forward: Boolean) {
        seekJob?.cancel()
        val currentPos = playbackManager.player.currentPosition
        if (_isSeekForward.value != forward || !_showSeekFeedback.value) {
            _seekAmount.value = 10
            pendingSeekTargetMs = currentPos
        } else {
            _seekAmount.value += 10
        }
        _isSeekForward.value = forward
        _showSeekFeedback.value = true

        val basePos = pendingSeekTargetMs ?: currentPos
        val targetPos = (basePos + if (forward) 10000L else -10000L).coerceAtLeast(0L)
        pendingSeekTargetMs = targetPos

        seekJob = viewModelScope.launch {
            delay(400)
            pendingSeekTargetMs?.let { pos ->
                playbackManager.seekTo(pos)
                saveWatchProgress()
            }
            _showSeekFeedback.value = false
            _seekAmount.value = 0
            pendingSeekTargetMs = null
        }
    }
    private var seekJob: Job? = null
    fun seekForward() = performSeek(true)
    fun seekBackward() = performSeek(false)
    fun toggleSubtitles() = setSubtitlesEnabled(!_isCcEnabled.value)

    val abLoopState: StateFlow<ABLoopState> = playbackManager.abLoopState

    fun setABLoopPointA() {
        playbackManager.setABLoopPointA(playbackManager.player.currentPosition)
    }

    fun setABLoopPointB() {
        playbackManager.setABLoopPointB(playbackManager.player.currentPosition)
    }

    fun clearABLoop() {
        playbackManager.clearABLoop()
    }

    private fun syncAudioTrack(bundle: StreamBundle) {
        val defaultAudio = bundle.audioStreams.firstOrNull { it.url == bundle.bestAudioStreamUrl }
            ?: bundle.audioStreams.firstOrNull()
        _selectedAudioStream.value = defaultAudio
    }

    private suspend fun resolveInitialSubtitles(videoId: String, bundle: StreamBundle): StreamBundle {
        val available = bundle.subtitles
        if (available.isEmpty()) {
            _selectedSubtitle.value = null
            _selectedSubtitleLanguage.value = null
            if (!bundle.isLive) {
                _isCcEnabled.value = false
                playbackManager.updateCcState(false, null, null)
            } else {
                val isEnabled = preferencesManager.isSubtitlesEnabled.first()
                val preferredLang = preferencesManager.preferredSubtitleLanguage.first()
                _isCcEnabled.value = isEnabled
                playbackManager.updateCcState(isEnabled, preferredLang, null)
            }
            return bundle
        }

        val preferredLang = preferencesManager.preferredSubtitleLanguage.first()
        val isEnabled = preferencesManager.isSubtitlesEnabled.first()
        val matchedSubtitle = selectSubtitleTrack(available, preferredLang)

        if (matchedSubtitle != null && isEnabled) {
            _selectedSubtitle.value = matchedSubtitle
            _selectedSubtitleLanguage.value = matchedSubtitle.languageTag
            _isCcEnabled.value = true
            applySubtitleTrackAsync(videoId, matchedSubtitle, enableCc = true)
            return bundle
        } else {
            _selectedSubtitle.value = matchedSubtitle
            _selectedSubtitleLanguage.value = matchedSubtitle?.languageTag ?: preferredLang
            _isCcEnabled.value = false
            playbackManager.updateCcState(
                enabled = false,
                preferredLang = _selectedSubtitleLanguage.value,
                selectedSubtitle = matchedSubtitle
            )
            return bundle
        }
    }

    fun shareVideo() {
        val videoId = currentVideoId ?: return
        val url = "https://www.youtube.com/watch?v=$videoId"
        val sendIntent = Intent().apply { action = Intent.ACTION_SEND; putExtra(Intent.EXTRA_TEXT, "${currentBundle?.title}\n\n$url"); type = "text/plain" }
        context.startActivity(Intent.createChooser(sendIntent, null).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }

    fun minimize() {
        if (miniPlayerManager.isMinimized.value) return
        val bundle = currentBundle ?: return
        miniPlayerManager.minimize(VideoItem(id = currentVideoId ?: "", title = bundle.title, thumbnailUrl = bundle.thumbnailUrl ?: "", uploaderName = bundle.uploaderName, uploaderUrl = bundle.uploaderUrl, viewCount = bundle.viewCount ?: 0, uploadDate = bundle.uploadDate, rawUploadDate = null, duration = playbackManager.duration.value / 1000, watchProgress = if (playbackManager.duration.value > 0) playbackManager.currentPosition.value.toFloat() / playbackManager.duration.value else null, isShort = false))
    }

    private fun loadPlaylist(playlistId: String, title: String? = null) {
        val playlistUrl = if (playlistId.startsWith("http")) playlistId else "https://www.youtube.com/playlist?list=$playlistId"
        
        viewModelScope.launch {
            if (playlistId.startsWith("local:")) {
                val id = playlistId.substringAfter("local:").toIntOrNull()
                if (id != null) {
                    libraryRepository.getLocalPlaylists().firstOrNull()?.find { it.id == id }?.let { playlist ->
                        libraryRepository.getVideosForLocalPlaylist(id).firstOrNull()?.let { videos ->
                            val details = PlaylistDetails(
                                id = "local:$id",
                                title = playlist.name,
                                uploaderName = "Local Playlist",
                                uploaderUrl = null,
                                thumbnailUrl = playlist.thumbnailUrl ?: videos.firstOrNull()?.thumbnailUrl ?: "",
                                videos = videos.map { it.toVideoItem() }
                            )
                            _currentPlaylist.value = details
                            updatePlaylistIndex()
                        }
                    }
                }
                return@launch
            }

            getPlaylistDetailsUseCase(playlistUrl)
                .onSuccess { details ->
                    _currentPlaylist.value = if (title != null) details.copy(title = title) else details
                    updatePlaylistIndex()
                }
        }
    }

    private fun LocalPlaylistVideoEntity.toVideoItem() = VideoItem(
        id = videoId,
        title = title,
        thumbnailUrl = thumbnailUrl,
        uploaderName = uploaderName,
        uploaderUrl = null,
        uploaderThumbnailUrl = null,
        viewCount = 0,
        uploadDate = null,
        rawUploadDate = null,
        duration = duration,
        isShort = false
    )

    private fun updatePlaylistIndex() {
        val currentId = currentVideoId ?: return
        val playlist = _currentPlaylist.value ?: return
        val index = playlist.videos.indexOfFirst { it.id == currentId }
        _playlistIndex.value = index
    }

    fun playNext() {
        val playlist = _currentPlaylist.value
        val index = _playlistIndex.value
        val keepMinimized = miniPlayerManager.isMinimized.value
        
        if (playlist != null && index != -1) {
            if (index < playlist.videos.size - 1) {
                loadVideo(playlist.videos[index + 1], playlist.id, playlist.title, preserveMiniPlayerState = keepMinimized)
            } else if (_repeatMode.value == RepeatMode.PLAY_NEXT && playlist.videos.isNotEmpty()) {
                loadVideo(playlist.videos[0], playlist.id, playlist.title, preserveMiniPlayerState = keepMinimized)
            }
        } else if (playbackManager.player.hasNextMediaItem()) {
            saveWatchProgress()
            playbackManager.player.seekToNextMediaItem()
        } else {
            getNextAutoplayVideo()?.let { loadVideo(it, preserveMiniPlayerState = keepMinimized) }
        }
    }

    fun playPrevious() {
        val playlist = _currentPlaylist.value
        val index = _playlistIndex.value
        val keepMinimized = miniPlayerManager.isMinimized.value

        if (playbackManager.player.currentPosition > 5000) {
            playbackManager.seekTo(0)
        } else if (playlist != null && index != -1 && index > 0) {
            loadVideo(playlist.videos[index - 1], playlist.id, playlist.title, preserveMiniPlayerState = keepMinimized)
        } else {
            _snackbarMessage.tryEmit(context.getString(R.string.no_previous_video))
        }
    }

    fun loadNextRelatedPage() {
        val currentId = currentVideoId
        val currentPage = nextRelatedPage
        if (isFetchingNextRelatedPage || currentPage == null || currentId == null) return

        isFetchingNextRelatedPage = true
        viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextRelatedPage(currentId, currentPage)
                val currentState = _uiState.value
                if (currentState is PlayerUiState.Success) {
                    val combinedRelated = (currentState.bundle.relatedVideos + result.items)
                        .filter { it.id.isNotBlank() && it.id != currentId }
                        .distinctBy { it.id }
                    val existingIds = currentState.bundle.relatedVideos.map { it.id }.toSet()
                    val nextUnseenSeed = result.items.firstOrNull { it.id !in existingIds }?.id
                    nextRelatedPage = nextUnseenSeed?.let {
                        Page(Constants.YouTube.VIDEO_URL_PREFIX + it, it)
                    } ?: result.nextPage
                    val updatedBundle = currentState.bundle.copy(
                        relatedVideos = combinedRelated,
                        nextRelatedVideosPage = nextRelatedPage
                    )
                    currentBundle = updatedBundle
                    _uiState.value = PlayerUiState.Success(currentState.title, currentState.uploader, updatedBundle)
                }
            } catch (e: Exception) {
                PTLog.e("PlayerViewModel", "Error fetching next related page", e)
            }
            isFetchingNextRelatedPage = false
        }
    }

    fun stopPlayback() {
        saveWatchProgress()
        loadingJob?.cancel()
        retryJob?.cancel()
        preloadingJob?.cancel()
        playbackManager.stop()
        if (playbackManager.isAudioOnlyMode.value) {
            playbackManager.setAudioOnlyMode(false)
        }
        currentVideoId = null
        currentBundle = null
        isStalledDueToNetwork = false
        wasPlayingBeforeNetworkLoss = false
        lastFailedPosition = 0L
        _isLoadingVideo.value = false
        _isRecovering.value = false
        _playbackConnectionState.value = PlaybackConnectionState.CONNECTED
        _uiState.value = PlayerUiState.Loading
        _comments.value = emptyList()
        nextCommentsPage = null
        clearReplyThreads()
    }

    fun loadComments() {
        val videoId = currentVideoId ?: return
        if (_isFetchingComments.value) return

        viewModelScope.launch {
            _isFetchingComments.value = true
            try {
                val result = videoRepository.getComments(videoId)
                _comments.value = result.items
                nextCommentsPage = result.nextPage
            } catch (e: Exception) {
                PTLog.e("PlayerViewModel", "Error loading comments", e)
            } finally {
                _isFetchingComments.value = false
            }
        }
    }

    fun loadNextCommentsPage() {
        val videoId = currentVideoId ?: return
        val page = nextCommentsPage ?: return
        if (_isFetchingComments.value) return

        viewModelScope.launch {
            _isFetchingComments.value = true
            try {
                val result = videoRepository.fetchNextCommentsPage(videoId, page)
                _comments.value = _comments.value + result.items
                nextCommentsPage = result.nextPage
            } catch (e: Exception) {
                PTLog.e("PlayerViewModel", "Error loading next comments page", e)
            } finally {
                _isFetchingComments.value = false
            }
        }
    }

    private fun clearReplyThreads() {
        replyJobs.values.forEach { it.cancel() }
        replyJobs.clear()
        _replyThreads.value = emptyMap()
    }

    fun toggleCommentReplies(parent: CommentItem) {
        val commentId = parent.commentId
        if (commentId.isBlank()) return
        val existing = _replyThreads.value[commentId]
        if (existing != null) {
            if (existing.isExpanded) {
                _replyThreads.update { threads ->
                    val current = threads[commentId] ?: return@update threads
                    threads + (commentId to current.copy(isExpanded = false))
                }
                return
            }
            if (existing.replies.isNotEmpty() && existing.error == null) {
                _replyThreads.update { threads ->
                    val current = threads[commentId] ?: return@update threads
                    threads + (commentId to current.copy(isExpanded = true))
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
        val videoId = currentVideoId ?: return
        val commentId = parent.commentId
        if (commentId.isBlank()) return
        if (_replyThreads.value[commentId]?.isLoading == true) return

        replyJobs[commentId]?.cancel()
        _replyThreads.update { threads ->
            threads + (
                commentId to CommentRepliesThreadState(
                    isExpanded = true,
                    replies = emptyList(),
                    nextPage = null,
                    isLoading = true,
                    error = null
                )
            )
        }

        replyJobs[commentId] = viewModelScope.launch {
            try {
                val result = videoRepository.getCommentReplies(videoId, parent)
                if (currentVideoId != videoId) return@launch
                _replyThreads.update { threads ->
                    val current = threads[commentId] ?: CommentRepliesThreadState(isExpanded = true)
                    threads + (
                        commentId to current.copy(
                            replies = result.items,
                            nextPage = result.nextPage,
                            isLoading = false,
                            error = null
                        )
                    )
                }
            } catch (e: Exception) {
                PTLog.e("PlayerViewModel", "Error loading replies", e)
                if (currentVideoId != videoId) return@launch
                _replyThreads.update { threads ->
                    val current = threads[commentId] ?: CommentRepliesThreadState(isExpanded = true)
                    threads + (
                        commentId to current.copy(
                            isLoading = false,
                            error = e.message ?: "Failed to load replies"
                        )
                    )
                }
            } finally {
                replyJobs.remove(commentId)
            }
        }
    }

    fun loadMoreCommentReplies(parent: CommentItem) {
        val videoId = currentVideoId ?: return
        val commentId = parent.commentId
        val thread = _replyThreads.value[commentId] ?: return
        val page = thread.nextPage ?: return
        if (thread.isLoading) return

        _replyThreads.update { threads ->
            val current = threads[commentId] ?: return@update threads
            threads + (commentId to current.copy(isLoading = true, error = null))
        }

        replyJobs[commentId] = viewModelScope.launch {
            try {
                val result = videoRepository.fetchNextCommentRepliesPage(videoId, commentId, page)
                if (currentVideoId != videoId) return@launch
                _replyThreads.update { threads ->
                    val current = threads[commentId] ?: return@update threads
                    val existingIds = current.replies.mapTo(HashSet()) { it.commentId }
                    val appended = result.items.filter { it.commentId.isBlank() || it.commentId !in existingIds }
                    threads + (
                        commentId to current.copy(
                            replies = current.replies + appended,
                            nextPage = result.nextPage,
                            isLoading = false,
                            error = null
                        )
                    )
                }
            } catch (e: Exception) {
                PTLog.e("PlayerViewModel", "Error loading next replies page", e)
                if (currentVideoId != videoId) return@launch
                _replyThreads.update { threads ->
                    val current = threads[commentId] ?: return@update threads
                    threads + (
                        commentId to current.copy(
                            isLoading = false,
                            error = e.message ?: "Failed to load replies"
                        )
                    )
                }
            } finally {
                replyJobs.remove(commentId)
            }
        }
    }

    fun prepareDownload(video: VideoItem? = null) {
        val target = video ?: currentVideoItem ?: return
        if (target.id == currentVideoId && currentBundle != null && !currentBundle!!.videoStreams.isEmpty()) {
            _downloadState.value = DownloadDialogState.ShowDialog(target, currentBundle!!)
            return
        }
        viewModelScope.launch {
            val cached = videoRepository.getCachedStreamBundle(target.id)
            if (cached != null && !cached.videoStreams.isEmpty()) {
                _downloadState.value = DownloadDialogState.ShowDialog(target, cached)
                return@launch
            }
            _downloadState.value = DownloadDialogState.Loading(target)
            getVideoStreamsUseCase(target.id).onSuccess { _downloadState.value = DownloadDialogState.ShowDialog(target, it) }.onFailure { _downloadState.value = DownloadDialogState.Idle }
        }
    }

    private fun selectSubtitleTrack(subtitles: List<SubtitleItem>, preferredLang: String?): SubtitleItem? {
        if (subtitles.isEmpty()) return null
        if (!preferredLang.isNullOrBlank()) {
            val match = subtitles.find { 
                it.languageTag.equals(preferredLang, ignoreCase = true) || 
                it.id == preferredLang ||
                it.languageTag.startsWith(preferredLang, ignoreCase = true) 
            }
            if (match != null) return match
        }
        return subtitles.find { it.languageTag.startsWith("en", ignoreCase = true) }
            ?: subtitles.find { !it.isAutoGenerated }
            ?: subtitles.firstOrNull()
    }

    fun download(video: VideoItem, bundle: StreamBundle, url: String?, quality: String?, format: String?, isAdaptive: Boolean, downloadSubtitles: Boolean = false) {
        viewModelScope.launch {
            val audioUrl = if (isAdaptive) {
                val isWebm = format?.contains("webm", ignoreCase = true) == true
                val compatible = bundle.audioStreams.filter { if (isWebm) it.format.contains("webm", ignoreCase = true) || it.format.contains("opus", ignoreCase = true) else it.format.contains("m4a", ignoreCase = true) || it.format.contains("aac", ignoreCase = true) }
                (compatible.filter { it.trackType == "ORIGINAL" }.maxByOrNull { it.quality.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 } ?: compatible.maxByOrNull { it.quality.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 })?.url
            } else null

            val selectedSubtitle = if (downloadSubtitles) {
                selectSubtitleTrack(bundle.subtitles, selectedSubtitleLanguage.value ?: preferencesManager.preferredSubtitleLanguage.first())
            } else null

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
            _snackbarMessage.emit(context.getString(R.string.downloading_started))
            _downloadState.value = DownloadDialogState.Idle
        }
    }

    fun dismissDownloadDialog() { _downloadState.value = DownloadDialogState.Idle }

    override fun onCleared() {
        saveWatchProgress()
        loadingJob?.cancel()
        retryJob?.cancel()
        preloadingJob?.cancel()
        clearReplyThreads()
        super.onCleared()
    }
}

enum class PlaybackConnectionState {
    CONNECTED,
    WAITING_FOR_NETWORK,
    RECONNECTING,
    FAILED
}

enum class RepeatMode {
    OFF,
    REPEAT_ONE,
    PLAY_NEXT
}

@androidx.compose.runtime.Immutable
sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data class Success(val title: String, val uploader: String, val bundle: StreamBundle) : PlayerUiState
    data class Upcoming(val title: String, val uploader: String, val scheduledTime: String?, val thumbnailUrl: String?) : PlayerUiState
    data class Error(val error: PlayTubeError) : PlayerUiState
}

internal const val SECONDARY_CONTENT_GATE_TIMEOUT_MS = 900L

internal fun canSaveProgressForMedia(
    targetVideoId: String?,
    loadedMediaId: String?,
    durationMs: Long,
    isLive: Boolean
): Boolean {
    if (targetVideoId.isNullOrBlank()) return false
    if (loadedMediaId.isNullOrBlank() || loadedMediaId != targetVideoId) return false
    if (isLive) return false
    if (durationMs <= 0L) return false
    return true
}

