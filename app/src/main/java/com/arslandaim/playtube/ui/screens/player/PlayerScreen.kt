/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arslandaim.playtube.R
import com.arslandaim.playtube.ui.components.InfiniteScrollEffect
import com.arslandaim.playtube.ui.components.player.PersistentProgressBar
import com.arslandaim.playtube.ui.components.DownloadSelectionSheet
import com.arslandaim.playtube.ui.components.PlaybackSpeedSelectionSheet
import com.arslandaim.playtube.ui.components.PitchSelectionSheet
import com.arslandaim.playtube.ui.components.QualitySelectionSheet
import com.arslandaim.playtube.ui.components.Media3SubtitleOverlay
import com.arslandaim.playtube.ui.components.SubtitleSelectionSheet
import com.arslandaim.playtube.ui.components.AudioTrackSelectionSheet
import com.arslandaim.playtube.ui.components.VolumeBoostSelectionSheet
import com.arslandaim.playtube.ui.components.ABLoopSelectionSheet
import com.arslandaim.playtube.ui.components.ChapterSelectionSheet
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.ViewTimeline
import com.arslandaim.playtube.ui.components.DownloadDialogState
import com.arslandaim.playtube.ui.theme.ButtonShape
import com.arslandaim.playtube.ui.theme.ChipShape
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.ui.components.VideoItemRow
import com.arslandaim.playtube.ui.components.ThumbnailImage
import com.arslandaim.playtube.ui.components.rememberSyncShimmerTransition
import com.arslandaim.playtube.ui.components.EmptyState
import com.arslandaim.playtube.ui.components.player.VideoPlayerView
import com.arslandaim.playtube.utils.PlayTubeError
import com.arslandaim.playtube.utils.VideoUtils
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.ErrorOutline
import kotlinx.coroutines.delay
import android.media.AudioManager
import android.provider.Settings
import android.content.res.Configuration
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.SkipNext
import com.arslandaim.playtube.ui.theme.settingsSwitchColors
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import com.arslandaim.playtube.utils.VideoChapter
import kotlinx.coroutines.flow.SharedFlow

@UnstableApi
@Composable
fun PlayerScreen(
    videoId: String,
    initialTitle: String? = null,
    initialThumbnail: String? = null,
    isExpanded: Boolean = true,
    expandTransform: PlayerExpandTransform? = null,
    viewModel: PlayerViewModel,
    onBack: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val isSaved by viewModel.isSaved.collectAsStateWithLifecycle()
    val isSubscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val currentQuality by viewModel.currentQuality.collectAsStateWithLifecycle()
    val displayQuality by viewModel.displayQuality.collectAsStateWithLifecycle()
    val isBuffering by viewModel.isBuffering.collectAsStateWithLifecycle()
    val isLoadingVideo by viewModel.isLoadingVideo.collectAsStateWithLifecycle()
    val renderedVideoId by viewModel.renderedVideoId.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedVideoIds.collectAsStateWithLifecycle()
    val favoritesFlow = remember(viewModel) { viewModel.libraryRepository.getFavorites() }
    val favorites by favoritesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val seekAmount by viewModel.seekAmount.collectAsStateWithLifecycle()
    val showSeekFeedback by viewModel.showSeekFeedback.collectAsStateWithLifecycle()
    val isSeekForward by viewModel.isSeekForward.collectAsStateWithLifecycle()
    val isCcEnabled by viewModel.isCcEnabled.collectAsStateWithLifecycle()
    val availableSubtitles by viewModel.availableSubtitles.collectAsStateWithLifecycle()
    val selectedSubtitleLanguage by viewModel.selectedSubtitleLanguage.collectAsStateWithLifecycle()
    val availableAudioStreams by viewModel.availableAudioStreams.collectAsStateWithLifecycle()
    val selectedAudioStream by viewModel.selectedAudioStream.collectAsStateWithLifecycle()
    // Collect high-frequency playback states as State<T> so PlayerScreen itself does not recompose on every tick
    val currentPositionState = viewModel.currentPosition.collectAsStateWithLifecycle()
    val bufferedPositionState = viewModel.bufferedPosition.collectAsStateWithLifecycle()
    val durationState = viewModel.duration.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
    val isRecovering by viewModel.isRecovering.collectAsStateWithLifecycle()
    val playbackConnectionState by viewModel.playbackConnectionState.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isIncognito by viewModel.isIncognitoMode.collectAsStateWithLifecycle()
    val repeatMode by viewModel.repeatMode.collectAsStateWithLifecycle()
    val preferredQuality by viewModel.preferredQuality.collectAsStateWithLifecycle()
    val sleepTimerRemainingTime by viewModel.sleepTimerRemainingTime.collectAsStateWithLifecycle()
    val shouldCloseAppOnTimerFinish by viewModel.shouldCloseAppOnTimerFinish.collectAsStateWithLifecycle()
    val subtitleFontSize by viewModel.subtitleFontSize.collectAsStateWithLifecycle()
    val subtitleBackgroundOpacity by viewModel.subtitleBackgroundOpacity.collectAsStateWithLifecycle()
    val isPlayerGesturesEnabled by viewModel.isPlayerGesturesEnabled.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val playbackPitch by viewModel.playbackPitch.collectAsStateWithLifecycle()
    val volumeBoostLevel by viewModel.volumeBoostLevel.collectAsStateWithLifecycle()
    val isAudioOnlyMode by viewModel.isAudioOnlyMode.collectAsStateWithLifecycle()
    val abLoopState by viewModel.abLoopState.collectAsStateWithLifecycle()
    val showStatsForNerds by viewModel.showStatsForNerds.collectAsStateWithLifecycle()
    val playbackStatsState = viewModel.playbackStats.collectAsStateWithLifecycle()
    val comments by viewModel.comments.collectAsStateWithLifecycle()
    val isFetchingComments by viewModel.isFetchingComments.collectAsStateWithLifecycle()
    val replyThreads by viewModel.replyThreads.collectAsStateWithLifecycle()
    val currentPlaylist by viewModel.currentPlaylist.collectAsStateWithLifecycle()
    val playlistIndex by viewModel.playlistIndex.collectAsStateWithLifecycle()
    val isRelatedVideosCompact by viewModel.isRelatedVideosCompact.collectAsStateWithLifecycle()
    val isSecondaryContentReady by viewModel.isSecondaryContentReady.collectAsStateWithLifecycle()
    val syncTransition = rememberSyncShimmerTransition()

    val activeCues by viewModel.currentCues.collectAsStateWithLifecycle()
    val activeSubtitleText by viewModel.activeSubtitleText.collectAsStateWithLifecycle()

    val favoriteIds = remember(favorites) {
        favorites.map { it.videoId }.toSet()
    }
    
    val sponsorSegments by viewModel.sponsorSegments.collectAsStateWithLifecycle()
    val activeFlaggedSponsorSegment by viewModel.activeFlaggedSponsorSegment.collectAsStateWithLifecycle()
    val sponsorBlockMode by viewModel.sponsorBlockMode.collectAsStateWithLifecycle()
    val isSponsorBlockFlagPillVisible by viewModel.isSponsorBlockFlagPillVisible.collectAsStateWithLifecycle()
    
    // Memoize subtitle list to prevent redundant recompositions when other states change
    val memoizedSubtitles = remember(availableSubtitles) { availableSubtitles }
    
        PlayerContent(
            videoId = videoId,
            initialTitle = initialTitle,
            initialThumbnail = initialThumbnail,
            uiState = uiState,
            isFavorite = isFavorite,
            isSaved = isSaved,
            isSubscribed = isSubscribed,
            playbackSpeed = playbackSpeed,
            currentQuality = currentQuality,
            displayQuality = displayQuality,
            isBuffering = isBuffering,
            isLoadingVideo = isLoadingVideo,
            renderedVideoId = renderedVideoId,
            isRecovering = isRecovering,
            playbackConnectionState = playbackConnectionState,
            isPlaying = isPlaying,
            isIncognito = isIncognito,
            preferredQuality = preferredQuality,
            downloadedIds = downloadedIds,
            favoriteIds = favoriteIds,
            seekAmount = seekAmount,
            showSeekFeedback = showSeekFeedback,
            isSeekForward = isSeekForward,
            isCcEnabled = isCcEnabled,
            availableSubtitles = memoizedSubtitles,
            selectedSubtitleLanguage = selectedSubtitleLanguage,
            availableAudioStreams = availableAudioStreams,
            selectedAudioStream = selectedAudioStream,
            sponsorSegments = sponsorSegments,
            activeFlaggedSponsorSegment = activeFlaggedSponsorSegment,
            sponsorBlockMode = sponsorBlockMode,
            isSponsorBlockFlagPillVisible = isSponsorBlockFlagPillVisible,
            onSetSponsorBlockFlagPillVisible = viewModel::setSponsorBlockFlagPillVisible,
            onSkipSponsorSegment = viewModel::skipSponsorSegment,
            currentPosition = { currentPositionState.value },
            bufferedPosition = { bufferedPositionState.value },
            duration = { durationState.value },
            downloadState = downloadState,
            player = viewModel.player,
            activeCues = activeCues,
            activeSubtitleText = activeSubtitleText,
            syncTransition = syncTransition,
            snackbarMessage = viewModel.snackbarMessage,
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onToggleSubscription = viewModel::toggleSubscription,
            onSetQuality = viewModel::setQuality,
            onSetPlaybackSpeed = viewModel::setPlaybackSpeed,
            onSetTemporarySpeedBoost = viewModel::setTemporarySpeedBoost,
            onToggleSubtitles = viewModel::toggleSubtitles,
            onSetSubtitleLanguage = viewModel::setSubtitleLanguage,
            onSetAudioTrack = viewModel::setAudioTrack,
            onPlayPause = viewModel::togglePlayPause,
            onSkipNext = viewModel::playNext,
            onSkipPrevious = viewModel::playPrevious,
            onDownloadConfirm = viewModel::download,
            onDownloadClick = { viewModel.prepareDownload(it) },
            onDismissDownload = viewModel::dismissDownloadDialog,
            onLoadMore = viewModel::loadNextRelatedPage,
            onSeekForward = viewModel::seekForward,
            onSeekBackward = viewModel::seekBackward,
            onSeekTo = viewModel::seekTo,
            onShareVideo = viewModel::shareVideo,
            onBack = onBack,
            onVideoClick = onVideoClick,
            onChannelClick = onChannelClick,
            onAddToPlaylistClick = onAddToPlaylistClick,
            onRetry = viewModel::retryCurrentVideo,
            repeatMode = repeatMode,
            onRepeatClick = viewModel::cycleRepeatMode,
            sleepTimerRemainingTime = sleepTimerRemainingTime,
            shouldCloseAppOnTimerFinish = shouldCloseAppOnTimerFinish,
            onStartSleepTimer = viewModel.sleepTimerManager::startTimer,
            onSetEndOfVideoSleepTimer = viewModel.sleepTimerManager::setEndOfVideo,
            onCancelSleepTimer = viewModel.sleepTimerManager::cancelTimer,
            onSetShouldCloseApp = viewModel.sleepTimerManager::setShouldCloseApp,
            playbackPitch = playbackPitch,
            onSetPlaybackPitch = viewModel::setPlaybackPitch,
            volumeBoostLevel = volumeBoostLevel,
            onSetVolumeBoostLevel = viewModel::setVolumeBoostLevel,
            isAudioOnlyMode = isAudioOnlyMode,
            onSetAudioOnlyMode = viewModel::setAudioOnlyMode,
            abLoopState = abLoopState,
            onSetABLoopPointA = viewModel::setABLoopPointA,
            onSetABLoopPointB = viewModel::setABLoopPointB,
            onClearABLoop = viewModel::clearABLoop,
            showStatsForNerds = showStatsForNerds,
            playbackStats = { playbackStatsState.value },
            onToggleStats = viewModel::toggleStatsForNerds,
            subtitleFontSize = subtitleFontSize,
            subtitleBackgroundOpacity = subtitleBackgroundOpacity,
            isPlayerGesturesEnabled = isPlayerGesturesEnabled,
            chapters = chapters,
            comments = comments,
            isFetchingComments = isFetchingComments,
            onLoadComments = viewModel::loadComments,
            onLoadNextCommentsPage = viewModel::loadNextCommentsPage,
            replyThreads = replyThreads,
            onToggleReplies = viewModel::toggleCommentReplies,
            onLoadMoreReplies = viewModel::loadMoreCommentReplies,
            onRetryReplies = viewModel::retryCommentReplies,
            currentPlaylist = currentPlaylist,
            playlistIndex = playlistIndex,
            isRelatedVideosCompact = isRelatedVideosCompact,
            isSecondaryContentReady = isSecondaryContentReady,
            isExpanded = isExpanded,
            expandTransform = expandTransform,
            onToggleRelatedVideosLayout = viewModel::toggleRelatedVideosLayout,
            onPlaylistVideoClick = { video ->
                currentPlaylist?.let { viewModel.loadVideo(video, it.id, it.title) }
            }
        )
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
private fun PlayerContent(
    videoId: String,
    initialTitle: String?,
    initialThumbnail: String?,
    uiState: PlayerUiState,
    isFavorite: Boolean,
    isSaved: Boolean,
    isSubscribed: Boolean,
    playbackSpeed: Float,
    currentQuality: String?,
    displayQuality: String,
    isBuffering: Boolean,
    isLoadingVideo: Boolean,
    renderedVideoId: String?,
    isRecovering: Boolean,
    playbackConnectionState: PlaybackConnectionState,
    isPlaying: Boolean,
    isIncognito: Boolean,
    preferredQuality: String,
    downloadedIds: Set<String>,
    favoriteIds: Set<String>,
    seekAmount: Int,
    showSeekFeedback: Boolean,
    isSeekForward: Boolean,
    isCcEnabled: Boolean,
    availableSubtitles: List<com.arslandaim.playtube.domain.model.SubtitleItem>,
    selectedSubtitleLanguage: String?,
    availableAudioStreams: List<com.arslandaim.playtube.domain.model.StreamItem>,
    selectedAudioStream: com.arslandaim.playtube.domain.model.StreamItem?,
    sponsorSegments: List<com.arslandaim.playtube.domain.model.SponsorSegment> = emptyList(),
    activeFlaggedSponsorSegment: com.arslandaim.playtube.domain.model.SponsorSegment? = null,
    sponsorBlockMode: com.arslandaim.playtube.domain.model.SponsorBlockMode = com.arslandaim.playtube.domain.model.SponsorBlockMode.SKIP,
    isSponsorBlockFlagPillVisible: Boolean = true,
    onSetSponsorBlockFlagPillVisible: (Boolean) -> Unit = {},
    onSkipSponsorSegment: (com.arslandaim.playtube.domain.model.SponsorSegment) -> Unit = {},
    currentPosition: () -> Long,
    bufferedPosition: () -> Long,
    duration: () -> Long,
    downloadState: DownloadDialogState,
    player: Player,
    activeCues: List<Cue>,
    activeSubtitleText: String?,
    syncTransition: InfiniteTransition,
    snackbarMessage: SharedFlow<String>,
    onToggleFavorite: (VideoItem?) -> Unit,
    onToggleSubscription: () -> Unit,
    onSetQuality: (com.arslandaim.playtube.domain.model.StreamItem?) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetTemporarySpeedBoost: (Boolean) -> Unit,
    onToggleSubtitles: () -> Unit,
    onSetSubtitleLanguage: (String?) -> Unit,
    onSetAudioTrack: (com.arslandaim.playtube.domain.model.StreamItem) -> Unit,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onDownloadConfirm: (VideoItem, StreamBundle, String?, String?, String?, Boolean, Boolean) -> Unit,
    onDownloadClick: (VideoItem?) -> Unit,
    onDismissDownload: () -> Unit,
    onLoadMore: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onShareVideo: () -> Unit,
    onBack: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit,
    onRetry: () -> Unit,
    repeatMode: RepeatMode,
    onRepeatClick: () -> Unit,
    sleepTimerRemainingTime: Int?,
    shouldCloseAppOnTimerFinish: Boolean,
    onStartSleepTimer: (Int) -> Unit,
    onSetEndOfVideoSleepTimer: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onSetShouldCloseApp: (Boolean) -> Unit,
    playbackPitch: Float,
    onSetPlaybackPitch: (Float) -> Unit,
    volumeBoostLevel: com.arslandaim.playtube.utils.VolumeBoostLevel,
    onSetVolumeBoostLevel: (com.arslandaim.playtube.utils.VolumeBoostLevel) -> Unit,
    isAudioOnlyMode: Boolean,
    onSetAudioOnlyMode: (Boolean) -> Unit,
    abLoopState: ABLoopState,
    onSetABLoopPointA: () -> Unit,
    onSetABLoopPointB: () -> Unit,
    onClearABLoop: () -> Unit,
    showStatsForNerds: Boolean,
    playbackStats: () -> com.arslandaim.playtube.ui.screens.player.PlaybackStats,
    onToggleStats: () -> Unit,
    subtitleFontSize: Float,
    subtitleBackgroundOpacity: Float,
    isPlayerGesturesEnabled: Boolean = true,
    chapters: List<VideoChapter> = emptyList(),
    comments: List<com.arslandaim.playtube.domain.model.CommentItem>,
    isFetchingComments: Boolean,
    onLoadComments: () -> Unit,
    onLoadNextCommentsPage: () -> Unit,
    replyThreads: Map<String, CommentRepliesThreadState>,
    onToggleReplies: (com.arslandaim.playtube.domain.model.CommentItem) -> Unit,
    onLoadMoreReplies: (com.arslandaim.playtube.domain.model.CommentItem) -> Unit,
    onRetryReplies: (com.arslandaim.playtube.domain.model.CommentItem) -> Unit,
    currentPlaylist: com.arslandaim.playtube.domain.model.PlaylistDetails?,
    playlistIndex: Int,
    isRelatedVideosCompact: Boolean,
    isSecondaryContentReady: Boolean = true,
    isExpanded: Boolean = true,
    expandTransform: PlayerExpandTransform? = null,
    onToggleRelatedVideosLayout: () -> Unit,
    onPlaylistVideoClick: (VideoItem) -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showAudioTrackSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showPitchSheet by remember { mutableStateOf(false) }
    var showVolumeBoostSheet by remember { mutableStateOf(false) }
    var showABLoopSheet by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showDescriptionSheet by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }

    val hideComments = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideComments

    LaunchedEffect(videoId, hideComments, isSecondaryContentReady) {
        if (!hideComments && isSecondaryContentReady) {
            onLoadComments()
        }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current

    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var aspectRatioText by remember { mutableStateOf("Fit") }
    var aspectRatioOverlayVisible by remember { mutableStateOf(false) }

    fun cycleAspectRatio() {
        if (!isLandscape) return
        resizeMode = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> {
                aspectRatioText = "Zoom (Fill)"
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> {
                aspectRatioText = "Stretch"
                AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
            else -> {
                aspectRatioText = "Fit"
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }
        aspectRatioOverlayVisible = true
    }

    LaunchedEffect(isLandscape) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        
        if (isLandscape) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            aspectRatioText = "Fit"
        }
    }

    // Gesture states
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val activity = context as? Activity
    val initialWindowBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness
            ?: android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    var hasModifiedBrightness by remember { mutableStateOf(false) }
    var brightnessOverlayVisible by remember { mutableStateOf(false) }
    var volumeOverlayVisible by remember { mutableStateOf(false) }
    var brightnessLevel by remember { mutableFloatStateOf(0f) }
    var volumeLevel by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var isSpeedBoostActive by remember { mutableStateOf(false) }

    // Initialize brightnessLevel safely
    LaunchedEffect(Unit) {
        val layoutParams = activity?.window?.attributes
        val systemBrightness = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrNull()
        brightnessLevel = resolveInitialBrightnessLevel(
            windowBrightness = layoutParams?.screenBrightness
                ?: android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
            systemBrightness = systemBrightness
        )
    }

    // Restore window brightness when entering PiP so the override doesn't affect other apps
    val isInPipMode = activity?.isInPictureInPictureMode == true
    LaunchedEffect(configuration, isInPipMode) {
        if (isInPipMode && hasModifiedBrightness) {
            val window = activity.window
            if (window != null) {
                val params = window.attributes
                params.screenBrightness = initialWindowBrightness
                window.attributes = params
            }
            hasModifiedBrightness = false
        }
    }

    // Restore window brightness & system bars immediately when minimize begins (even while shrink animation finishes)
    LaunchedEffect(isExpanded) {
        if (!isExpanded) {
            val currentActivity = context as? Activity
            currentActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val window = currentActivity?.window
            if (window != null) {
                if (hasModifiedBrightness) {
                    val params = window.attributes
                    params.screenBrightness = initialWindowBrightness
                    window.attributes = params
                    hasModifiedBrightness = false
                }
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(Unit) {
        snackbarMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val listState = rememberLazyListState()
    InfiniteScrollEffect(
        listState = listState,
        buffer = 5,
        enabled = uiState is PlayerUiState.Success && !isBuffering,
        onLoadMore = onLoadMore
    )

    DisposableEffect(Unit) {
        onDispose {
            val currentActivity = context as? Activity
            // Reset orientation on dispose
            currentActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

            // Restore window brightness & system bars on dispose (minimize / audio-only / close)
            val window = currentActivity?.window
            if (window != null) {
                if (hasModifiedBrightness) {
                    val params = window.attributes
                    params.screenBrightness = initialWindowBrightness
                    window.attributes = params
                }
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    if (showQualityDialog) {
        val state = uiState as? PlayerUiState.Success
        state?.let {
            QualitySelectionSheet(
                videoStreams = it.bundle.videoStreams,
                currentQuality = currentQuality,
                preferredQuality = preferredQuality,
                onDismiss = { showQualityDialog = false },
                onQualitySelected = { stream ->
                    onSetQuality(stream)
                    showQualityDialog = false
                }
            )
        }
    }

    if (showSubtitleSheet) {
        SubtitleSelectionSheet(
            subtitles = availableSubtitles,
            currentLanguage = selectedSubtitleLanguage,
            isCcEnabled = isCcEnabled,
            onDismiss = { showSubtitleSheet = false },
            onLanguageSelected = { lang ->
                onSetSubtitleLanguage(lang)
                showSubtitleSheet = false
            }
        )
    }

    if (showSpeedSheet) {
        PlaybackSpeedSelectionSheet(
            currentSpeed = playbackSpeed,
            onDismiss = { showSpeedSheet = false },
            onSpeedSelected = { speed ->
                onSetPlaybackSpeed(speed)
                showSpeedSheet = false
            }
        )
    }

    if (showPitchSheet) {
        PitchSelectionSheet(
            currentPitch = playbackPitch,
            onDismiss = { showPitchSheet = false },
            onPitchSelected = { pitch ->
                onSetPlaybackPitch(pitch)
                showPitchSheet = false
            }
        )
    }

    if (showAudioTrackSheet) {
        AudioTrackSelectionSheet(
            audioStreams = availableAudioStreams,
            currentAudioStream = selectedAudioStream,
            onDismiss = { showAudioTrackSheet = false },
            onAudioStreamSelected = { stream ->
                onSetAudioTrack(stream)
                showAudioTrackSheet = false
            }
        )
    }

    if (showVolumeBoostSheet) {
        VolumeBoostSelectionSheet(
            currentLevel = volumeBoostLevel,
            onDismiss = { showVolumeBoostSheet = false },
            onLevelSelected = { level ->
                onSetVolumeBoostLevel(level)
                showVolumeBoostSheet = false
            }
        )
    }

    if (showABLoopSheet) {
        ABLoopSelectionSheet(
            pointAMs = abLoopState.pointA,
            pointBMs = abLoopState.pointB,
            onSetPointA = onSetABLoopPointA,
            onSetPointB = onSetABLoopPointB,
            onClearLoop = onClearABLoop,
            onDismiss = { showABLoopSheet = false }
        )
    }

    if (showChaptersSheet && chapters.isNotEmpty()) {
        ChapterSelectionSheet(
            chapters = chapters,
            currentPositionMs = currentPosition(),
            onDismiss = { showChaptersSheet = false },
            onChapterSelected = { chapter ->
                onSeekTo(chapter.startMs)
                showChaptersSheet = false
            }
        )
    }

    if (showDescriptionSheet) {
        val state = uiState as? PlayerUiState.Success
        state?.let {
            val hideViews = com.arslandaim.playtube.ui.theme.LocalVisualMetrics.current.hideViewCounts
            val hashtags = remember(it.bundle.tags, it.bundle.description) {
                extractVideoHashtags(it.bundle.tags, it.bundle.description, maxCount = 5)
            }
            ModalBottomSheet(
                onDismissRequest = { showDescriptionSheet = false },
                sheetState = rememberModalBottomSheetState()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = stringResource(R.string.description),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = it.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val meta = buildList {
                        if (!hideViews && it.bundle.viewCount >= 0L) {
                            add("${VideoUtils.formatViewCount(it.bundle.viewCount)} views")
                        }
                        val date = VideoUtils.formatUploadDate(it.bundle.uploadDate).trim()
                        if (date.isNotEmpty()) add(date)
                    }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (hashtags.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = hashtags.joinToString(" "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = it.bundle.description?.takeIf { desc -> desc.isNotBlank() }
                                ?: stringResource(R.string.no_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 22.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }

    if (showCommentsSheet && !hideComments) {
        ModalBottomSheet(
            onDismissRequest = {
                showCommentsSheet = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            scrimColor = Color.Black.copy(alpha = 0.25f)
        ) {
            CommentsSheet(
                comments = comments,
                isFetching = isFetchingComments,
                onLoadMore = onLoadNextCommentsPage,
                onDismiss = {
                    showCommentsSheet = false
                },
                replyThreads = replyThreads,
                onToggleReplies = onToggleReplies,
                onLoadMoreReplies = onLoadMoreReplies,
                onRetryReplies = onRetryReplies
            )
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false }
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 32.dp)
            ) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.quality)) },
                    supportingContent = { Text(if (isAudioOnlyMode) stringResource(R.string.audio_only) else displayQuality) },
                    leadingContent = { Icon(Icons.Default.Settings, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showQualityDialog = true
                    }
                )
                val currentLangName = selectedSubtitleLanguage?.let { 
                    java.util.Locale.forLanguageTag(it).displayLanguage.replaceFirstChar { c -> c.uppercase() } 
                } ?: stringResource(R.string.off)
                ListItem(
                    headlineContent = { Text(stringResource(R.string.subtitles)) },
                    supportingContent = { Text(if (isCcEnabled) currentLangName else stringResource(R.string.off)) },
                    leadingContent = { Icon(Icons.Default.ClosedCaption, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showSubtitleSheet = true
                    }
                )
                if (availableAudioStreams.isNotEmpty()) {
                    val currentAudioLabel = selectedAudioStream?.quality ?: availableAudioStreams.firstOrNull()?.quality ?: "Default"
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.audio_track)) },
                        supportingContent = { Text(currentAudioLabel) },
                        leadingContent = { Icon(Icons.Default.GraphicEq, null) },
                        modifier = Modifier.clickable {
                            showSettingsSheet = false
                            showAudioTrackSheet = true
                        }
                    )
                }
                if (chapters.isNotEmpty()) {
                    ListItem(
                        headlineContent = { Text("Chapters (${chapters.size})") },
                        supportingContent = {
                            val pos = currentPosition()
                            val activeChapter = chapters.lastOrNull { pos >= it.startMs }?.title ?: chapters.first().title
                            Text(activeChapter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        leadingContent = { Icon(Icons.Default.ViewTimeline, null) },
                        modifier = Modifier.clickable {
                            showSettingsSheet = false
                            showChaptersSheet = true
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.playback_speed)) },
                    supportingContent = { Text(if (playbackSpeed == 1f) stringResource(R.string.normal_speed) else "${playbackSpeed}x") },
                    leadingContent = { Icon(Icons.Default.Speed, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showSpeedSheet = true
                    }
                )
                ListItem(
                    headlineContent = { Text("Volume Boost") },
                    supportingContent = {
                        Text(volumeBoostLevel.label)
                    },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showVolumeBoostSheet = true
                    }
                )
                ListItem(
                    headlineContent = { Text("A-B Repeat Loop") },
                    supportingContent = {
                        val loopText = when {
                            abLoopState.isActive -> "${VideoUtils.formatDuration((abLoopState.pointA ?: 0L) / 1000)} → ${VideoUtils.formatDuration((abLoopState.pointB ?: 0L) / 1000)}"
                            abLoopState.pointA != null -> "Start: ${VideoUtils.formatDuration(abLoopState.pointA / 1000)} (Select B)"
                            else -> "Off"
                        }
                        Text(loopText)
                    },
                    leadingContent = { Icon(Icons.Default.Repeat, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showABLoopSheet = true
                    }
                )
                ListItem(
                    headlineContent = { Text("Audio Pitch") },
                    supportingContent = { Text(if (playbackPitch == 1f) "Normal" else "${playbackPitch}x") },
                    leadingContent = { Icon(Icons.Default.MusicNote, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showPitchSheet = true
                    }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.sleep_timer)) },
                    supportingContent = {
                        Text(
                            when (sleepTimerRemainingTime) {
                                null -> stringResource(R.string.timer_off)
                                -1 -> stringResource(R.string.timer_end_of_video_active)
                                else -> stringResource(R.string.timer_minutes_remaining, sleepTimerRemainingTime)
                            }
                        )
                    },
                    leadingContent = { Icon(Icons.Default.Timer, null) },
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        showSleepTimerSheet = true
                    }
                )
                if (sponsorBlockMode == com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.sponsorblock_flag_pill_toggle_title)) },
                        supportingContent = { Text(stringResource(R.string.sponsorblock_flag_pill_toggle_desc)) },
                        trailingContent = {
                            Switch(
                                checked = isSponsorBlockFlagPillVisible,
                                onCheckedChange = onSetSponsorBlockFlagPillVisible,
                                colors = settingsSwitchColors()
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Flag, null) },
                        modifier = Modifier.clickable {
                            onSetSponsorBlockFlagPillVisible(!isSponsorBlockFlagPillVisible)
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text("Stats for Nerds") },
                    trailingContent = {
                        Switch(
                            checked = showStatsForNerds,
                            onCheckedChange = { onToggleStats() },
                            colors = settingsSwitchColors()
                        )
                    },
                    leadingContent = { Icon(Icons.Default.Info, null) },
                    modifier = Modifier.clickable { onToggleStats() }
                )
            }
        }
    }

    if (showSleepTimerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepTimerSheet = false }
        ) {
            Column(modifier = Modifier.padding(bottom = 32.dp)) {
                Text(
                    text = stringResource(R.string.sleep_timer),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(16.dp),
                    fontWeight = FontWeight.Bold
                )

                val currentMinutes = if (sleepTimerRemainingTime != null && sleepTimerRemainingTime > 0) sleepTimerRemainingTime else 0
                var selectedMinutes by remember { mutableIntStateOf(currentMinutes) }
                val isEndOfVideo = sleepTimerRemainingTime == -1

                ListItem(
                    headlineContent = { Text("${stringResource(R.string.duration)}: ${if (isEndOfVideo) stringResource(R.string.timer_end_of_video) else if (selectedMinutes == 0) stringResource(R.string.off) else stringResource(R.string.timer_minutes_placeholder, selectedMinutes)}") },
                    trailingContent = {
                        if (!isEndOfVideo && selectedMinutes > 0) {
                            val timeFormat = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
                            Text(
                                text = stringResource(R.string.ends_at, timeFormat.format(System.currentTimeMillis() + selectedMinutes * 60000)),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                )

                Slider(
                    value = if (isEndOfVideo) 0f else selectedMinutes.toFloat(),
                    onValueChange = { selectedMinutes = it.roundToInt() },
                    valueRange = 0f..120f,
                    steps = 23, // 5 min gaps: (120/5)-1 = 23
                    modifier = Modifier.padding(horizontal = 24.dp),
                    enabled = !isEndOfVideo
                )

                ListItem(
                    headlineContent = { Text(stringResource(R.string.timer_end_of_video)) },
                    trailingContent = {
                        Switch(
                            checked = isEndOfVideo,
                            onCheckedChange = { if (it) onSetEndOfVideoSleepTimer() else onCancelSleepTimer() },
                            colors = settingsSwitchColors()
                        )
                    }
                )

                ListItem(
                    headlineContent = { Text(stringResource(R.string.close_app_on_finish)) },
                    supportingContent = { Text(stringResource(R.string.close_app_desc)) },
                    trailingContent = {
                        Switch(
                            checked = shouldCloseAppOnTimerFinish,
                            onCheckedChange = onSetShouldCloseApp,
                            colors = settingsSwitchColors()
                        )
                    }
                )

                Button(
                    onClick = {
                        if (!isEndOfVideo) {
                            if (selectedMinutes > 0) onStartSleepTimer(selectedMinutes)
                            else onCancelSleepTimer()
                        }
                        showSleepTimerSheet = false
                    },
                    shape = ButtonShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text(stringResource(R.string.apply))
                }
            }
        }
    }

    LaunchedEffect(brightnessOverlayVisible) {
        if (brightnessOverlayVisible) {
            delay(3000L)
            brightnessOverlayVisible = false
        }
    }

    LaunchedEffect(volumeOverlayVisible) {
        if (volumeOverlayVisible) {
            delay(3000L)
            volumeOverlayVisible = false
        }
    }

    val activeExpandTransform = if (!isLandscape) expandTransform else null
    val backgroundAlpha = activeExpandTransform?.backgroundAlpha ?: 1f
    val metadataAlpha = activeExpandTransform?.metadataAlpha ?: 1f
    val metadataTranslationY = activeExpandTransform?.metadataTranslationY ?: 0f
    val controlsTransitionAlpha = activeExpandTransform?.controlsAlpha ?: 1f

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0), // Force edge-to-edge
        containerColor = Color.Transparent
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = backgroundAlpha))
        ) {

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                if (!isLandscape) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                            .background(Color.Black.copy(alpha = backgroundAlpha))
                    )
                }

                // Player Area (pure 16:9 box in portrait so morph transforms align pixel-for-pixel with MiniPlayer)
                Box(
                    modifier = Modifier
                        .zIndex(2f)
                        .fillMaxWidth()
                        .then(
                            if (isLandscape) Modifier.fillMaxHeight()
                            else Modifier.aspectRatio(16f / 9f)
                        )
                        .graphicsLayer {
                            if (activeExpandTransform != null) {
                                transformOrigin = TransformOrigin(0f, 0f)
                                translationX = activeExpandTransform.videoTranslationX
                                translationY = activeExpandTransform.videoTranslationY
                                scaleX = activeExpandTransform.videoScaleX
                                scaleY = activeExpandTransform.videoScaleY
                                if (activeExpandTransform.videoCornerRadiusDp > 0.1f) {
                                    clip = true
                                    shape = RoundedCornerShape(activeExpandTransform.videoCornerRadiusDp.dp)
                                }
                            }
                        }
                        .background(Color.Black)
                ) {
                    when (uiState) {
                        is PlayerUiState.Loading, is PlayerUiState.Error, is PlayerUiState.Upcoming -> {
                            // Show high-res placeholder during loading, error, or upcoming
                            ThumbnailImage(
                                videoId = videoId,
                                thumbnailUrl = (uiState as? PlayerUiState.Upcoming)?.thumbnailUrl
                                    ?: initialThumbnail
                                    ?: VideoUtils.getBestThumbnailUrl(videoId),
                                quality = com.arslandaim.playtube.ui.components.ThumbnailQuality.Ultra,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.High
                            )

                            if (uiState is PlayerUiState.Upcoming) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Timer,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(48.dp)
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = "Upcoming Content",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "This Premiere or Live Stream has not started yet.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.8f),
                                            textAlign = TextAlign.Center
                                        )
                                        uiState.scheduledTime?.let { time ->
                                            Spacer(modifier = Modifier.height(16.dp))
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = RoundedCornerShape(20.dp)
                                            ) {
                                                Text(
                                                    text = VideoUtils.formatUploadDate(time),
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (uiState is PlayerUiState.Error) {
                                val isNetworkError = uiState.error.isNetworkRelated
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.72f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    EmptyState(
                                        icon = if (isNetworkError) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                                        title = uiState.error.getTitle(),
                                        description = uiState.error.getMessage(),
                                        actionText = if (uiState.error.isRetryable) stringResource(R.string.retry) else null,
                                        onActionClick = if (uiState.error.isRetryable) onRetry else null
                                    )
                                }
                            }
                        }
                        is PlayerUiState.Success -> {
                            val isLive = uiState.bundle.isLive
                            VideoPlayerGestureDetector(
                                areVolumeBrightnessGesturesEnabled = isPlayerGesturesEnabled,
                                onDoubleTapLeft = onSeekBackward,
                                onDoubleTapRight = onSeekForward,
                                onSingleTap = { controlsVisible = !controlsVisible },
                                onSwipeDown = {
                                    if (isLandscape) {
                                        val activity = context as? Activity
                                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    } else {
                                        onBack()
                                    }
                                },
                                onSwipeUp = {
                                    val activity = context as? Activity
                                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                },
                                onDragStart = {
                                    isDragging = true
                                    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    volumeLevel = currentVolume.toFloat() / maxVolume
                                },
                                onVerticalSwipeLeft = { dragPercentage ->
                                    brightnessLevel = clampGestureBrightness(brightnessLevel + dragPercentage)
                                    val window = (context as? Activity)?.window
                                    if (window != null) {
                                        val layoutParams = window.attributes
                                        layoutParams.screenBrightness = brightnessLevel
                                        window.attributes = layoutParams
                                        hasModifiedBrightness = true
                                    }
                                    
                                    brightnessOverlayVisible = true
                                    volumeOverlayVisible = false
                                },
                                onVerticalSwipeRight = { dragPercentage ->
                                    volumeLevel = (volumeLevel + dragPercentage).coerceIn(0f, 1f)
                                    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val newVolume = (volumeLevel * maxVolume).toInt()
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVolume, 0)
                                    
                                    volumeOverlayVisible = true
                                    brightnessOverlayVisible = false
                                },
                                onLongPressStart = {
                                    if (!isLive && !isSpeedBoostActive) {
                                        onSetTemporarySpeedBoost(true)
                                        isSpeedBoostActive = true
                                    }
                                },
                                onLongPressEnd = {
                                    if (isSpeedBoostActive) {
                                        onSetTemporarySpeedBoost(false)
                                        isSpeedBoostActive = false
                                    }
                                },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false }
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    VideoPlayerView(
                                        player = player,
                                        resizeMode = resizeMode,
                                        keepScreenOn = isPlaying,
                                        useTextureView = true,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = !isAudioOnlyMode && renderedVideoId != videoId,
                                        enter = EnterTransition.None,
                                        exit = fadeOut(animationSpec = tween(durationMillis = 150)),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black)
                                        ) {
                                            key(videoId) {
                                                ThumbnailImage(
                                                    videoId = videoId,
                                                    thumbnailUrl = uiState.bundle.thumbnailUrl
                                                        ?: initialThumbnail
                                                        ?: VideoUtils.getBestThumbnailUrl(videoId),
                                                    quality = com.arslandaim.playtube.ui.components.ThumbnailQuality.High,
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop,
                                                    filterQuality = FilterQuality.High
                                                )
                                            }
                                        }
                                    }

                                    if (isAudioOnlyMode) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.85f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ThumbnailImage(
                                                videoId = videoId,
                                                thumbnailUrl = uiState.bundle.thumbnailUrl ?: initialThumbnail ?: VideoUtils.getBestThumbnailUrl(videoId),
                                                quality = com.arslandaim.playtube.ui.components.ThumbnailQuality.High,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer { alpha = 0.25f },
                                                contentScale = ContentScale.Crop
                                            )
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(16.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Headphones,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(36.dp)
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(
                                                    text = "Audio-Only Mode",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Surface(
                                                    onClick = { onSetAudioOnlyMode(false) },
                                                    shape = ChipShape,
                                                    color = Color.White.copy(alpha = 0.15f),
                                                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.3f))
                                                ) {
                                                    Text(
                                                        text = "Switch to Video",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 2x Speed Boost Pill Overlay
                                    if (isSpeedBoostActive) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .padding(top = 16.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "2x Speed",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }

                                    // Subtitle Overlay
                                    val activeSub = availableSubtitles.find {
                                        it.languageTag.equals(selectedSubtitleLanguage, ignoreCase = true) ||
                                        it.id == selectedSubtitleLanguage
                                    }
                                    Media3SubtitleOverlay(
                                        player = player,
                                        enabled = isCcEnabled,
                                        externalCues = activeCues,
                                        externalSubtitleText = activeSubtitleText,
                                        isAutoGenerated = activeSub?.isAutoGenerated == true,
                                        fontSizeSp = subtitleFontSize,
                                        backgroundOpacity = subtitleBackgroundOpacity,
                                        bottomPaddingDp = if (controlsVisible) 56f else 16f
                                    )
                                }
                            }

                            // Vertical HUDs Left: Brightness, Right: Volume
                            VerticalGestureHUD(
                                visible = brightnessOverlayVisible,
                                progress = brightnessLevel,
                                icon = Icons.Default.BrightnessLow,
                                isRightSide = false,
                                modifier = Modifier.align(Alignment.CenterStart)
                            )
                            
                            VerticalGestureHUD(
                                visible = volumeOverlayVisible,
                                progress = volumeLevel,
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                isRightSide = true,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )

                            // Custom Controls Overlay
                            androidx.compose.animation.AnimatedVisibility(
                                visible = controlsVisible && controlsTransitionAlpha > 0.05f,
                                enter = androidx.compose.animation.fadeIn(),
                                exit = androidx.compose.animation.fadeOut(),
                                modifier = Modifier.graphicsLayer { alpha = controlsTransitionAlpha }
                            ) {
                                PlayerControlsOverlay(
                                    isPlaying = isPlaying,
                                    currentPosition = currentPosition,
                                    duration = duration,
                                    isLive = isLive,
                                    qualityLabel = if (isAudioOnlyMode) stringResource(R.string.audio_only) else displayQuality,
                                    isAudioOnlyMode = isAudioOnlyMode,
                                    isCcEnabled = isCcEnabled,
                                    isIncognito = isIncognito,
                                    hasSubtitles = (uiState as? PlayerUiState.Success)?.bundle?.subtitles?.isNotEmpty() == true,
                                    chapters = chapters,
                                    isAspectRatioEnabled = isLandscape,
                                    isLandscape = isLandscape,
                                    onPlayPause = onPlayPause,
                                    onSkipNext = onSkipNext,
                                    onSkipPrevious = onSkipPrevious,
                                    onShowQuality = { showQualityDialog = true },
                                    onToggleAudioOnly = {
                                        val nextEnabled = !isAudioOnlyMode
                                        onSetAudioOnlyMode(nextEnabled)
                                        if (nextEnabled) {
                                            onBack()
                                        }
                                    },
                                    onToggleSubtitles = onToggleSubtitles,
                                    onShowSubtitleSettings = { showSubtitleSheet = true },
                                    onShowChapters = { showChaptersSheet = true },
                                    onShowSettings = { showSettingsSheet = true },
                                    onToggleAspectRatio = { cycleAspectRatio() },
                                    onToggleFullscreen = {
                                        val activity = context as? Activity
                                        if (isLandscape) {
                                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        } else {
                                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                        }
                                    },
                                    onBack = onBack
                                )
                            }

                            // Persistent Progress Bar (Always visible at the very bottom border)
                            // move it after the controls to ensure it stays on top of the darkened overlay background
                            PersistentProgressBar(
                                progress = {
                                    val dur = duration()
                                    if (isLive) 1f else if (dur > 0) currentPosition().toFloat() / dur else 0f
                                },
                                bufferedProgress = {
                                    val dur = duration()
                                    if (isLive) 1f else if (dur > 0) bufferedPosition().toFloat() / dur else 0f
                                },
                                isInteractive = controlsVisible && !isLive,
                                chapters = chapters,
                                sponsorSegments = sponsorSegments,
                                durationMs = duration(),
                                abLoopStartMs = abLoopState.pointA,
                                abLoopEndMs = abLoopState.pointB,
                                onChapterClick = if (chapters.isNotEmpty()) { { showChaptersSheet = true } } else null,
                                showInlineChapterBadge = false,
                                activeColor = MaterialTheme.colorScheme.primary,
                                onSeek = { percentage: Float ->
                                    val totalDuration = duration()
                                    if (totalDuration > 0) {
                                        onSeekTo((percentage * totalDuration).toLong())
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                            )

                            LaunchedEffect(controlsVisible, player.isPlaying) {
                                if (controlsVisible && player.isPlaying) {
                                    delay(3000L)
                                    controlsVisible = false
                                }
                            }

                            SeekGestureOverlay(
                                visible = showSeekFeedback,
                                amount = seekAmount,
                                isForward = isSeekForward
                            )

                            // In-player SponsorBlock Flag Pill (Flag-Only mode, can be hidden from Player Settings)
                            var lastFlaggedSegment by remember {
                                mutableStateOf<com.arslandaim.playtube.domain.model.SponsorSegment?>(null)
                            }
                            LaunchedEffect(activeFlaggedSponsorSegment) {
                                if (activeFlaggedSponsorSegment != null) {
                                    lastFlaggedSegment = activeFlaggedSponsorSegment
                                }
                            }
                            val showSponsorFlagPill =
                                sponsorBlockMode == com.arslandaim.playtube.domain.model.SponsorBlockMode.FLAG_ONLY &&
                                    isSponsorBlockFlagPillVisible &&
                                    activeFlaggedSponsorSegment != null &&
                                    !isAudioOnlyMode

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showSponsorFlagPill,
                                enter = fadeIn(animationSpec = tween(180)) +
                                    slideInVertically(animationSpec = tween(180)) { it / 2 },
                                exit = fadeOut(animationSpec = tween(150)) +
                                    slideOutVertically(animationSpec = tween(150)) { it / 2 },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                                    .padding(
                                        end = 12.dp,
                                        bottom = if (controlsVisible) 56.dp else 14.dp
                                    )
                            ) {
                                val displayedSegment = activeFlaggedSponsorSegment ?: lastFlaggedSegment
                                if (displayedSegment != null) {
                                    SponsorFlagPill(
                                        segment = displayedSegment,
                                        onSkipClick = { onSkipSponsorSegment(displayedSegment) }
                                    )
                                }
                            }

                            if (showStatsForNerds) {
                                StatsForNerdsOverlay(
                                    stats = playbackStats(),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(16.dp)
                                )
                            }

                            // Consolidated Player Loading & Connection State Overlay
                            val isConnectionOverlay = playbackConnectionState != PlaybackConnectionState.CONNECTED
                            val showLoader = isLoadingVideo || isBuffering || isRecovering || isConnectionOverlay
                            if (showLoader) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            if (isConnectionOverlay) Color.Black.copy(alpha = 0.62f)
                                            else Color.Transparent
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when (playbackConnectionState) {
                                        PlaybackConnectionState.WAITING_FOR_NETWORK -> {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(horizontal = 24.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.WifiOff,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(34.dp)
                                                )
                                                Spacer(modifier = Modifier.height(10.dp))
                                                Text(
                                                    text = stringResource(R.string.no_internet),
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = stringResource(R.string.connection_lost_waiting),
                                                    color = Color.White.copy(alpha = 0.8f),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        }
                                        PlaybackConnectionState.RECONNECTING -> {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(44.dp),
                                                    color = Color.White,
                                                    strokeWidth = 3.dp
                                                )
                                                Spacer(modifier = Modifier.height(12.dp))
                                                Text(
                                                    text = stringResource(R.string.reconnecting),
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                        PlaybackConnectionState.FAILED -> {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.padding(horizontal = 24.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.WifiOff,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(34.dp)
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(
                                                    text = "Connection interrupted",
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Spacer(modifier = Modifier.height(12.dp))
                                                Button(
                                                    onClick = onRetry,
                                                    shape = RoundedCornerShape(20.dp)
                                                ) {
                                                    Text(stringResource(R.string.retry))
                                                }
                                            }
                                        }
                                        PlaybackConnectionState.CONNECTED -> {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(52.dp),
                                                color = Color.White,
                                                strokeWidth = 3.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Metadata Area
                AnimatedVisibility(
                    visible = !isLandscape && uiState !is PlayerUiState.Error,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = metadataAlpha
                                translationY = metadataTranslationY
                            }
                            .navigationBarsPadding()
                    ) {
                        when (uiState) {
                            is PlayerUiState.Loading -> {
                                item {
                                    com.arslandaim.playtube.ui.components.PlayerMetadataSkeleton(syncTransition)
                                }

                                items(3) {
                                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        com.arslandaim.playtube.ui.components.VideoCardSkeleton(syncTransition)
                                    }
                                }
                            }
                            is PlayerUiState.Success -> {
                                item {
                                    if (currentPlaylist != null && playlistIndex != -1) {
                                        PlaylistStack(
                                            playlist = currentPlaylist,
                                            currentIndex = playlistIndex,
                                            onVideoClick = onPlaylistVideoClick
                                        )
                                    }
                                }
                                item {
                                    UnifiedMetadataHub(
                                        title = uiState.title,
                                        viewCount = uiState.bundle.viewCount,
                                        uploadDate = uiState.bundle.uploadDate,
                                        description = uiState.bundle.description,
                                        tags = uiState.bundle.tags,
                                        uploaderName = uiState.uploader,
                                        uploaderThumbnailUrl = uiState.bundle.uploaderThumbnailUrl,
                                        uploaderUrl = uiState.bundle.uploaderUrl,
                                        subscriberCount = uiState.bundle.uploaderSubscriberCount,
                                        isSubscribed = isSubscribed,
                                        isFavorite = isFavorite,
                                        likeCount = uiState.bundle.likeCount,
                                        isSaved = isSaved,
                                        isDownloaded = downloadedIds.contains(videoId),
                                        repeatMode = repeatMode,
                                        comments = comments,
                                        commentCount = null,
                                        onToggleSubscription = onToggleSubscription,
                                        onToggleFavorite = { onToggleFavorite(null) },
                                        onSaveClick = {
                                            uiState.bundle.let { bundle ->
                                                onAddToPlaylistClick(
                                                    VideoItem(
                                                        id = videoId,
                                                        title = uiState.title,
                                                        thumbnailUrl = bundle.thumbnailUrl ?: "",
                                                        uploaderName = uiState.uploader,
                                                        uploaderUrl = bundle.uploaderUrl,
                                                        viewCount = bundle.viewCount,
                                                        uploadDate = bundle.uploadDate,
                                                        duration = duration() / 1000,
                                                        isShort = false
                                                    )
                                                )
                                            }
                                        },
                                        onDownloadClick = { if (!downloadedIds.contains(videoId)) onDownloadClick(null) },
                                        onRepeatClick = onRepeatClick,
                                        onShareClick = onShareVideo,
                                        onChannelClick = onChannelClick,
                                        onDescriptionClick = { showDescriptionSheet = true },
                                        onCommentsClick = { showCommentsSheet = true }
                                    )
                                }

                                val visibleRelatedVideos = if (isSecondaryContentReady) {
                                    uiState.bundle.relatedVideos
                                } else {
                                    emptyList()
                                }
                                val isLoadingRelated = !isSecondaryContentReady ||
                                    (!uiState.bundle.isMetadataEnriched && uiState.bundle.relatedVideos.isEmpty())

                                relatedVideosSection(
                                    relatedVideos = visibleRelatedVideos,
                                    isCompactLayout = isRelatedVideosCompact,
                                    isLoadingRelated = isLoadingRelated,
                                    onToggleLayout = onToggleRelatedVideosLayout,
                                    downloadedIds = downloadedIds,
                                    favoriteIds = favoriteIds,
                                    onVideoClick = onVideoClick,
                                    onChannelClick = onChannelClick,
                                    onFavoriteClick = { onToggleFavorite(it) },
                                    onAddToPlaylistClick = onAddToPlaylistClick,
                                    onDownloadClick = { onDownloadClick(it) }
                                )
                            }
                            is PlayerUiState.Upcoming -> {
                                item {
                                    UnifiedMetadataHub(
                                        title = uiState.title,
                                        viewCount = -1L,
                                        uploadDate = uiState.scheduledTime,
                                        description = null,
                                        tags = emptyList(),
                                        uploaderName = uiState.uploader,
                                        uploaderThumbnailUrl = null,
                                        uploaderUrl = null,
                                        subscriberCount = null,
                                        isSubscribed = isSubscribed,
                                        isFavorite = isFavorite,
                                        isSaved = isSaved,
                                        isDownloaded = false,
                                        repeatMode = repeatMode,
                                        comments = emptyList(),
                                        commentCount = null,
                                        onToggleSubscription = onToggleSubscription,
                                        onToggleFavorite = { onToggleFavorite(null) },
                                        onSaveClick = {
                                            onAddToPlaylistClick(
                                                VideoItem(
                                                    id = videoId,
                                                    title = uiState.title,
                                                    thumbnailUrl = uiState.thumbnailUrl ?: "",
                                                    uploaderName = uiState.uploader,
                                                    uploaderUrl = null,
                                                    viewCount = -1L,
                                                    uploadDate = uiState.scheduledTime,
                                                    duration = 0L,
                                                    isShort = false
                                                )
                                            )
                                        },
                                        onDownloadClick = { },
                                        onRepeatClick = onRepeatClick,
                                        onShareClick = onShareVideo,
                                        onChannelClick = onChannelClick,
                                        onDescriptionClick = { },
                                        showMoreButton = false,
                                        onCommentsClick = { }
                                    )
                                }
                            }
                            else -> {
                                // Handled by AnimatedVisibility
                            }
                        }
                    }
                }
            }

            // Shared Download Dialog logic
            when (val currentDownloadState = downloadState) {
                DownloadDialogState.Idle -> {}
                is DownloadDialogState.Loading -> {
                    AlertDialog(
                        onDismissRequest = { onDismissDownload() },
                        confirmButton = {},
                        title = { Text(stringResource(R.string.loading)) },
                        text = {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    )
                }
                is DownloadDialogState.ShowDialog -> {
                DownloadSelectionSheet(
                    videoStreams = currentDownloadState.bundle.videoStreams,
                    audioStreams = currentDownloadState.bundle.audioStreams,
                    subtitles = currentDownloadState.bundle.subtitles,
                    preferredLanguage = selectedSubtitleLanguage,
                    onDismiss = { onDismissDownload() },
                    onDownload = { stream, downloadSubtitles ->
                        onDownloadConfirm(
                            currentDownloadState.video,
                            currentDownloadState.bundle,
                            stream.url,
                            stream.quality,
                            stream.format,
                            stream.isAdaptive,
                            downloadSubtitles
                        )
                    }
                )
            }
            }
        }
    }
}

@UnstableApi
@Composable
private fun StatsForNerdsOverlay(
    stats: com.arslandaim.playtube.ui.screens.player.PlaybackStats,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.widthIn(max = 260.dp),
        color = Color.Black.copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.15f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Stats for Nerds", color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Black)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), thickness = 0.5.dp, color = Color.White.copy(alpha = 0.2f))
            
            StatRow("Resolution", stats.resolution)
            StatRow("Format", stats.videoFormat ?: "Unknown")
            StatRow("Bitrate", "${stats.bitrate / 1000} kbps")
            StatRow("Dropped Frames", stats.droppedFrames.toString())
            StatRow("Bandwidth", "${stats.bandwidthEstimate / 1000000} Mbps")
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ManualSubtitleView(
    cues: List<Cue>,
    fontSize: Float,
    backgroundOpacity: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        cues.forEach { cue ->
            val text = cue.text
            if (text != null && text.isNotEmpty()) {
                Surface(
                    color = Color.Black.copy(alpha = backgroundOpacity),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = text.toString(),
                        color = Color.White,
                        fontSize = fontSize.sp,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            lineHeight = (fontSize * 1.3f).sp,
                            textAlign = TextAlign.Center,
                            shadow = androidx.compose.ui.graphics.Shadow(
                                color = Color.Black.copy(alpha = 0.8f),
                                offset = androidx.compose.ui.geometry.Offset(1.5f, 1.5f),
                                blurRadius = 3f
                            )
                        ),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@UnstableApi
@Composable
private fun PlayerControlsOverlay(
    isPlaying: Boolean,
    currentPosition: () -> Long,
    duration: () -> Long,
    isLive: Boolean,
    qualityLabel: String,
    isAudioOnlyMode: Boolean,
    isCcEnabled: Boolean,
    isIncognito: Boolean,
    hasSubtitles: Boolean,
    chapters: List<VideoChapter>,
    isAspectRatioEnabled: Boolean = true,
    isLandscape: Boolean,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShowQuality: () -> Unit,
    onToggleAudioOnly: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onShowSubtitleSettings: () -> Unit,
    onShowChapters: () -> Unit,
    onShowSettings: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onBack: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val accentColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.72f),
                    0.35f to Color.Black.copy(alpha = 0.24f),
                    0.65f to Color.Black.copy(alpha = 0.24f),
                    1.0f to Color.Black.copy(alpha = 0.80f)
                )
            )
    ) {
        // Top Overlay Bar: Minimize + Quality Pill on left; CC, Audio-Only, (Landscape Aspect), Settings on right
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .then(
                    if (isLandscape) {
                        Modifier
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    } else {
                        Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    }
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Minimize player",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Surface(
                onClick = onShowQuality,
                color = Color.Black.copy(alpha = 0.52f),
                shape = CircleShape,
                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f))
            ) {
                Text(
                    text = qualityLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            if (isIncognito) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = CircleShape,
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VisibilityOff,
                            contentDescription = stringResource(R.string.incognito_label),
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        if (isLandscape) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.incognito_label),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (hasSubtitles) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleSubtitles()
                                },
                                onLongClick = onShowSubtitleSettings
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = if (isCcEnabled) accentColor else Color.Transparent,
                            shape = RoundedCornerShape(4.dp),
                            border = if (isCcEnabled) null else BorderStroke(1.2.dp, Color.White.copy(alpha = 0.85f)),
                            modifier = Modifier.size(width = 24.dp, height = 18.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "CC",
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    lineHeight = 9.sp
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleAudioOnly()
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = "Audio-Only Mode",
                        tint = if (isAudioOnlyMode) accentColor else Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                }

                if (isLandscape) {
                    IconButton(
                        onClick = onToggleAspectRatio,
                        enabled = isAspectRatioEnabled,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AspectRatio,
                            contentDescription = "Aspect Ratio",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onShowSettings,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = stringResource(R.string.settings),
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }

        // Center Transport Controls
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 44.dp else 32.dp)
        ) {
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSkipPrevious()
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Previous",
                    tint = Color.White,
                    modifier = Modifier.size(if (isLandscape) 34.dp else 28.dp)
                )
            }

            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPlayPause()
                },
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                modifier = Modifier.size(if (isLandscape) 68.dp else 58.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(if (isLandscape) 38.dp else 32.dp)
                    )
                }
            }

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSkipNext()
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier.size(if (isLandscape) 34.dp else 28.dp)
                )
            }
        }

        // Bottom Bar (Timestamp + Active Chapter on left, Fullscreen on right, directly above progress bar)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                .padding(start = 14.dp, end = 6.dp, bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(accentColor.copy(alpha = 0.9f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(Color.White, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "LIVE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp
                        ),
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            } else {
                PlayerTimestampAndChapterRow(
                    currentPosition = currentPosition,
                    duration = duration,
                    chapters = chapters,
                    onChapterClick = onShowChapters,
                    modifier = Modifier.weight(1f)
                )
            }

            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = "Fullscreen",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun PlayerTimestampAndChapterRow(
    currentPosition: () -> Long,
    duration: () -> Long,
    chapters: List<VideoChapter>,
    onChapterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentSec by remember(currentPosition) {
        derivedStateOf { currentPosition() / 1000L }
    }
    val durationSec by remember(duration) {
        derivedStateOf { duration() / 1000L }
    }
    val activeChapterTitle by remember(chapters, currentPosition) {
        derivedStateOf {
            if (chapters.isEmpty()) null
            else {
                val posMs = currentPosition()
                chapters.lastOrNull { posMs >= it.startMs }?.title ?: chapters.first().title
            }
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                    append(VideoUtils.formatDuration(currentSec))
                }
                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.68f), fontWeight = FontWeight.Normal)) {
                    append(" / ")
                    append(VideoUtils.formatDuration(durationSec))
                }
            },
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 4f)
            ),
            maxLines = 1,
            softWrap = false
        )

        if (!activeChapterTitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "· $activeChapterTitle ›",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 4f)
                ),
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onChapterClick)
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SponsorFlagPill(
    segment: com.arslandaim.playtube.domain.model.SponsorSegment,
    onSkipClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = remember(segment.category) {
        when (segment.category.lowercase()) {
            "sponsor" -> Color(0xFFFFD700)
            "intro", "outro" -> Color(0xFF00E5FF)
            "selfpromo", "interaction" -> Color(0xFF00E676)
            "music_offtopic" -> Color(0xFFFF4081)
            else -> Color(0xFFFFA000)
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.65f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Flag,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = segment.displayLabel(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                softWrap = false
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .width(1.dp)
                    .height(14.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onSkipClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.sponsorblock_skip_action),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

internal const val MIN_GESTURE_BRIGHTNESS = 0.01f

internal fun clampGestureBrightness(level: Float): Float {
    return level.coerceIn(MIN_GESTURE_BRIGHTNESS, 1f)
}

internal fun resolveInitialBrightnessLevel(
    windowBrightness: Float,
    systemBrightness: Int?
): Float {
    if (windowBrightness >= 0f) {
        return clampGestureBrightness(windowBrightness)
    }
    if (systemBrightness != null && systemBrightness >= 0) {
        return clampGestureBrightness(systemBrightness / 255f)
    }
    return 0.5f
}
