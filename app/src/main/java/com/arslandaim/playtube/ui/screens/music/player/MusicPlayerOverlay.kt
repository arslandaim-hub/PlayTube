/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import android.content.Intent
import android.graphics.Bitmap
import android.media.audiofx.AudioEffect
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.repository.MusicDownloadManager
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicRepeatMode
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.ui.screens.music.MusicArtwork
import com.arslandaim.playtube.ui.screens.music.MusicCollectionCard
import com.arslandaim.playtube.ui.screens.music.MusicConfirmDialog
import com.arslandaim.playtube.ui.screens.music.MusicCreatePlaylistDialog
import com.arslandaim.playtube.ui.screens.music.MusicSaveToPlaylistSheet
import com.arslandaim.playtube.ui.screens.music.SheetActionItem
import com.arslandaim.playtube.ui.screens.music.formatMusicDuration
import com.arslandaim.playtube.ui.screens.music.shareMusicUrl
import com.arslandaim.playtube.ui.theme.DisplayCapabilityUtils
import com.arslandaim.playtube.ui.theme.LocalIsAmoledDisplay
import com.arslandaim.playtube.ui.theme.LocalIsDarkTheme
import com.arslandaim.playtube.ui.theme.MusicPlayerSurfacePalette
import com.arslandaim.playtube.ui.theme.PlayTubeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private enum class NowPlayingPanelTab {
    UP_NEXT,
    LYRICS,
    RELATED
}

private enum class MusicSettingsSheetMode {
    MAIN,
    SLEEP_TIMER,
    QUALITY,
    SPEED
}

/**
 * Persistent YouTube Music-grade Docked MiniPlayer + Full-Screen Now Playing Overlay.
 *
 * Design & hardware policy:
 * - Strictly honors PlayTube's Light Mode (pure white) and Dark Mode (pure black).
 * - Artwork-derived ambient background tinting is strictly enabled ONLY on AMOLED/OLED
 *   display hardware ([LocalIsAmoledDisplay]); non-AMOLED screens stay crisp pure black/white.
 * - Never overlaps the video player or minimized video mini-player: hides automatically
 *   whenever [isVideoPlayerActive] is true or audio is suspended for video mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerOverlay(
    playbackManager: MusicPlaybackManager,
    downloadManager: MusicDownloadManager,
    musicRepository: MusicRepository,
    bottomBarHeight: Dp,
    isVideoPlayerActive: Boolean,
    onWatchVideo: (String) -> Unit,
    navController: NavHostController? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDarkTheme = LocalIsDarkTheme.current
    val isAmoledDisplay = LocalIsAmoledDisplay.current
    val isAmoledDynamicColorEnabled by playbackManager.amoledDynamicColorEnabled.collectAsState()
    val effectiveAmoledDynamicColor = isAmoledDisplay && isAmoledDynamicColorEnabled
    val appAccent = MaterialTheme.colorScheme.primary

    val isVisible by playbackManager.isMiniPlayerVisible.collectAsState()
    val isExpanded by playbackManager.isPlayerExpanded.collectAsState()
    val isSuspendedForVideoMode by playbackManager.isSuspendedForVideoMode.collectAsState()
    val currentTrack by playbackManager.queueManager.currentTrack.collectAsState()
    val queue by playbackManager.queueManager.queue.collectAsState()
    val currentIndex by playbackManager.queueManager.currentIndex.collectAsState()
    val isShuffled by playbackManager.queueManager.isShuffled.collectAsState()
    val repeatMode by playbackManager.queueManager.repeatMode.collectAsState()
    val isAutoplayEnabled by playbackManager.queueManager.isAutoplayEnabled.collectAsState()

    val isPlaying by playbackManager.isPlaying.collectAsState()
    val isBuffering by playbackManager.isBuffering.collectAsState()
    val positionMs by playbackManager.positionMs.collectAsState()
    val durationMs by playbackManager.durationMs.collectAsState()
    val bufferedPositionMs by playbackManager.bufferedPositionMs.collectAsState()
    val likeStatus by playbackManager.currentLikeStatus.collectAsState()
    val playbackSpeed by playbackManager.playbackSpeed.collectAsState()
    val audioQuality by playbackManager.audioQuality.collectAsState()
    val lyrics by playbackManager.lyrics.collectAsState()
    val isLyricsLoading by playbackManager.isLyricsLoading.collectAsState()
    val relatedShelves by playbackManager.relatedShelves.collectAsState()
    val isRelatedLoading by playbackManager.isRelatedLoading.collectAsState()
    val errorMessage by playbackManager.errorMessage.collectAsState()
    val sleepTimerRemainingMs by playbackManager.sleepTimerRemainingMs.collectAsState()
    val sleepAtEndOfTrack by playbackManager.sleepAtEndOfTrack.collectAsState()
    val isAutoplayLoading by playbackManager.isAutoplayLoading.collectAsState()

    val downloads by downloadManager.observeDownloads().collectAsState(initial = emptyList())
    val playlists by musicRepository.observePlaylists().collectAsState(initial = emptyList())

    val track = currentTrack ?: return
    if (!isVisible) return

    val currentDownload: MusicDownloadEntity? = remember(downloads, track.videoId) {
        downloads.firstOrNull { it.videoId == track.videoId }
    }

    // Hardware-gated + user-toggleable artwork color extraction: completely bypassed on non-AMOLED panels
    var extractedArtworkColor by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(track.thumbnailUrl, effectiveAmoledDynamicColor) {
        if (!effectiveAmoledDynamicColor) {
            extractedArtworkColor = null
            return@LaunchedEffect
        }
        if (track.thumbnailUrl.isNotBlank()) {
            extractedArtworkColor = extractDominantArtworkColor(context, track.thumbnailUrl)
        } else {
            extractedArtworkColor = null
        }
    }

    val rawPalette = remember(isDarkTheme, effectiveAmoledDynamicColor, extractedArtworkColor, appAccent) {
        DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = isDarkTheme,
            supportsAmoledDynamicColor = effectiveAmoledDynamicColor,
            artworkColor = extractedArtworkColor,
            accentColor = appAccent
        )
    }

    val animatedTopBg by animateColorAsState(
        targetValue = rawPalette.backgroundTop,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "music_bg_top"
    )
    val animatedMidBg by animateColorAsState(
        targetValue = rawPalette.backgroundMid,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "music_bg_mid"
    )
    val animatedMiniBg by animateColorAsState(
        targetValue = rawPalette.miniPlayerBackground,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "music_mini_bg"
    )
    val animatedSheetBg by animateColorAsState(
        targetValue = rawPalette.sheetBackground,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "music_sheet_bg"
    )

    val palette = rawPalette.copy(
        backgroundTop = animatedTopBg,
        backgroundMid = animatedMidBg,
        miniPlayerBackground = animatedMiniBg,
        sheetBackground = animatedSheetBg
    )

    var activePanel by remember { mutableStateOf<NowPlayingPanelTab?>(null) }
    var settingsSheetMode by remember { mutableStateOf<MusicSettingsSheetMode?>(null) }
    var showSaveToPlaylistSheet by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var pendingConfirmation by remember { mutableStateOf<PlayerPendingConfirmation?>(null) }

    val currentBackStackEntry by navController?.currentBackStackEntryAsState()
        ?: remember { mutableStateOf(null) }
    val currentRoute = currentBackStackEntry?.destination?.route

    LaunchedEffect(isExpanded) {
        if (!isExpanded) {
            activePanel = null
        }
    }

    // Register BackHandler strictly while expanded and re-key on panel/route changes so it
    // always sits at the TOP of OnBackPressedDispatcher above NavHost and MusicScreen.
    if (isExpanded) {
        key(isExpanded, activePanel, currentRoute) {
            BackHandler(enabled = true) {
                if (activePanel != null) {
                    activePanel = null
                } else {
                    playbackManager.minimizePlayer()
                }
            }
        }
    }

    // Zero overlap rule: hide mini audio bar whenever video player is active (expanded OR minimized)
    // OR while audio is suspended for video mode.
    val showMiniPlayer = !isExpanded && !isVideoPlayerActive && !isSuspendedForVideoMode

    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(if (isExpanded) 180f else 120f)
    ) {
        // --- Floating Tinted Card Mini Audio Player ---
        AnimatedVisibility(
            visible = showMiniPlayer,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(240, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(180)),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(200, easing = FastOutSlowInEasing)
            ) + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = bottomBarHeight)
        ) {
            MusicMiniPlayerBar(
                track = track,
                palette = palette,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                isLiked = likeStatus == MusicLikeStatus.LIKED,
                isDownloaded = currentDownload?.status == MusicDownloadStatus.COMPLETED,
                progress = if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f,
                bufferedProgress = if (durationMs > 0L) {
                    (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f,
                onExpand = { playbackManager.expandPlayer() },
                onTogglePlayPause = { playbackManager.togglePlayPause() },
                onToggleLike = { playbackManager.toggleLikeCurrent() },
                onNext = { playbackManager.skipToNext() },
                onPrevious = { playbackManager.skipToPrevious() },
                onDismiss = { playbackManager.stopAndDismiss() }
            )
        }

        // --- Full-Screen Flagship Audio Player ---
        AnimatedVisibility(
            visible = isExpanded,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(300, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(220)),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(260, easing = FastOutSlowInEasing)
            ) + fadeOut(tween(180))
        ) {
            val density = LocalDensity.current
            val dismissThresholdPx = remember(density) { with(density) { 130.dp.toPx() } }
            var dismissDragPx by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(isExpanded, activePanel) {
                dismissDragPx = 0f
            }
            val animatedDismissY by animateFloatAsState(
                targetValue = dismissDragPx.coerceAtLeast(0f),
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "player_dismiss_y"
            )
            val dismissScale = 1f - (animatedDismissY / 2800f).coerceIn(0f, 0.045f)
            val dismissCornerDp = (animatedDismissY / 10f).coerceIn(0f, 24f).dp

            val backgroundModifier = if (palette.usesDynamicArtworkTint) {
                Modifier.background(
                    Brush.verticalGradient(
                        0.0f to palette.backgroundTop,
                        0.48f to palette.backgroundMid,
                        1.0f to palette.backgroundBottom
                    )
                )
            } else {
                Modifier.background(palette.backgroundBottom)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = animatedDismissY
                        scaleX = dismissScale
                        scaleY = dismissScale
                    }
                    .clip(RoundedCornerShape(topStart = dismissCornerDp, topEnd = dismissCornerDp))
                    .then(backgroundModifier)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(activePanel) {
                            if (activePanel != null) return@pointerInput
                            detectVerticalDragGestures(
                                onVerticalDrag = { _, dragAmount ->
                                    dismissDragPx = (dismissDragPx + dragAmount).coerceAtLeast(0f)
                                },
                                onDragEnd = {
                                    if (dismissDragPx >= dismissThresholdPx) {
                                        playbackManager.minimizePlayer()
                                    }
                                    dismissDragPx = 0f
                                },
                                onDragCancel = { dismissDragPx = 0f }
                            )
                        }
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val isTrackDownloaded = currentDownload?.status == MusicDownloadStatus.COMPLETED
                    val isDownloading = currentDownload?.status == MusicDownloadStatus.DOWNLOADING ||
                        currentDownload?.status == MusicDownloadStatus.QUEUED
                    val downloadedTint = if (palette.isDark) Color(0xFF4ADE80) else Color(0xFF15803D)

                    // Top Bar: Minimize | Audio Status Pill | More
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { playbackManager.minimizePlayer() }) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.back),
                                tint = palette.iconTint,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        val statusLabel = if (isTrackDownloaded) {
                            "OFFLINE • ${audioQuality.name}"
                        } else {
                            "${audioQuality.name} AUDIO"
                        }
                        Surface(
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.QUALITY },
                            shape = RoundedCornerShape(50),
                            color = palette.surfacePill,
                            border = BorderStroke(0.5.dp, palette.miniPlayerDivider)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isTrackDownloaded) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(downloadedTint)
                                    )
                                }
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.9.sp
                                    ),
                                    color = if (isTrackDownloaded) downloadedTint else palette.secondaryText
                                )
                            }
                        }

                        IconButton(onClick = { settingsSheetMode = MusicSettingsSheetMode.MAIN }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = stringResource(R.string.music_more_options),
                                tint = palette.iconTint,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    // Album Artwork with tactile playback scale, smooth track crossfade & live horizontal swipe nudge
                    val artworkScale by animateFloatAsState(
                        targetValue = if (isPlaying) 1.0f else 0.93f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessLow
                        ),
                        label = "artwork_playback_scale"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        var horizontalDrag by remember(track.videoId) { mutableFloatStateOf(0f) }
                        val animatedArtworkDragX by animateFloatAsState(
                            targetValue = horizontalDrag.coerceIn(-72f, 72f),
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "artwork_swipe_x"
                        )
                        val artShape = RoundedCornerShape(20.dp)
                        val subtleBorder = Modifier.border(
                            width = 0.5.dp,
                            color = if (palette.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.08f),
                            shape = artShape
                        )
                        val artShadow = if (!palette.isDark) {
                            Modifier.shadow(
                                20.dp,
                                artShape,
                                ambientColor = Color.Black.copy(alpha = 0.14f),
                                spotColor = Color.Black.copy(alpha = 0.18f)
                            )
                        } else {
                            Modifier.shadow(16.dp, artShape)
                        }

                        AnimatedContent(
                            targetState = track,
                            contentKey = { it.videoId },
                            transitionSpec = {
                                (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                                    scaleIn(initialScale = 0.96f, animationSpec = tween(260))) togetherWith
                                    (fadeOut(tween(180)) + scaleOut(targetScale = 0.96f, animationSpec = tween(180)))
                            },
                            label = "artwork_crossfade"
                        ) { displayedTrack ->
                            MusicArtwork(
                                url = displayedTrack.thumbnailUrl,
                                contentDescription = displayedTrack.title,
                                cornerRadius = 20.dp,
                                modifier = Modifier
                                    .fillMaxWidth(0.86f)
                                    .aspectRatio(1f)
                                    .graphicsLayer {
                                        scaleX = artworkScale
                                        scaleY = artworkScale
                                        translationX = animatedArtworkDragX
                                    }
                                    .then(artShadow)
                                    .then(subtleBorder)
                                    .pointerInput(displayedTrack.videoId) {
                                        detectHorizontalDragGestures(
                                            onHorizontalDrag = { _, dragAmount ->
                                                horizontalDrag += dragAmount
                                            },
                                            onDragEnd = {
                                                if (horizontalDrag < -110f) {
                                                    playbackManager.skipToNext()
                                                } else if (horizontalDrag > 110f) {
                                                    playbackManager.skipToPrevious()
                                                }
                                                horizontalDrag = 0f
                                            },
                                            onDragCancel = { horizontalDrag = 0f }
                                        )
                                    }
                            )
                        }
                    }

                    // Active Sleep Timer Badge
                    if (sleepTimerRemainingMs != null || sleepAtEndOfTrack) {
                        val timerLabel = if (sleepAtEndOfTrack) {
                            stringResource(R.string.music_sleep_end_of_track)
                        } else {
                            stringResource(
                                R.string.music_sleep_timer_active,
                                formatMusicDuration(sleepTimerRemainingMs ?: 0L)
                            )
                        }
                        Surface(
                            onClick = { playbackManager.cancelSleepTimer() },
                            shape = RoundedCornerShape(50),
                            color = palette.surfacePill,
                            border = BorderStroke(0.5.dp, palette.miniPlayerDivider),
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = null,
                                    tint = palette.primaryText,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = timerLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.primaryText
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = palette.secondaryText,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    // Playback Error Banner
                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.10f),
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.primaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { playbackManager.retryCurrent() }) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.retry), color = palette.accent)
                                }
                            }
                        }
                    }

                    // Centered Editorial Track Metadata
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp,
                                letterSpacing = (-0.4).sp
                            ),
                            color = palette.primaryText,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                initialDelayMillis = 1800
                            )
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                append(track.artist)
                                if (!track.album.isNullOrBlank()) {
                                    append(" • ")
                                    append(track.album)
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Sleek Custom Scrubbable SeekBar + Clean Timestamps
                    var isDraggingSlider by remember(track.videoId) { mutableStateOf(false) }
                    var sliderPosition by remember(track.videoId) { mutableFloatStateOf(0f) }
                    var showRemainingTime by remember { mutableStateOf(false) }
                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val displayedPosition = if (isDraggingSlider) {
                        (sliderPosition * safeDuration).toLong()
                    } else {
                        positionMs.coerceIn(0L, safeDuration)
                    }
                    val progressFraction = if (isDraggingSlider) {
                        sliderPosition
                    } else {
                        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    }
                    val bufferedFraction = (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

                    MusicSleekSeekBar(
                        progress = progressFraction,
                        bufferedProgress = bufferedFraction,
                        isDragging = isDraggingSlider,
                        palette = palette,
                        onSeekStart = { frac ->
                            isDraggingSlider = true
                            sliderPosition = frac
                        },
                        onSeekChange = { frac ->
                            sliderPosition = frac
                        },
                        onSeekEnd = { frac ->
                            if (durationMs > 0L) {
                                playbackManager.seekTo((frac * safeDuration).toLong())
                            }
                            isDraggingSlider = false
                        }
                    )

                    val rightTimestamp = if (showRemainingTime && durationMs > 0L) {
                        val remaining = (durationMs - displayedPosition).coerceAtLeast(0L)
                        "-${formatMusicDuration(remaining).ifEmpty { "0:00" }}"
                    } else {
                        formatMusicDuration(durationMs).ifEmpty { "0:00" }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMusicDuration(displayedPosition).ifEmpty { "0:00" },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = palette.secondaryText
                        )

                        Text(
                            text = rightTimestamp,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = palette.secondaryText,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { showRemainingTime = !showRemainingTime }
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Tactile Like Bounce Animation (only triggers on user like tap, not on track skips)
                    var likeBounceTrigger by remember(track.videoId) { mutableIntStateOf(0) }
                    val likeScale = remember { Animatable(1f) }
                    LaunchedEffect(track.videoId) {
                        likeScale.snapTo(1f)
                    }
                    LaunchedEffect(likeBounceTrigger) {
                        if (likeBounceTrigger > 0) {
                            likeScale.animateTo(1.24f, tween(110))
                            likeScale.animateTo(
                                1f,
                                spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        }
                    }

                    // Primary Centered Editorial Transport Row:
                    // Like (far left) — Prev — Play/Pause (70dp) — Next — Download (far right)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = {
                                if (likeStatus != MusicLikeStatus.LIKED) {
                                    likeBounceTrigger++
                                }
                                playbackManager.toggleLikeCurrent()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (likeStatus == MusicLikeStatus.LIKED) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Rounded.FavoriteBorder
                                },
                                contentDescription = stringResource(R.string.music_add_to_liked),
                                tint = if (likeStatus == MusicLikeStatus.LIKED) palette.accent else palette.iconTint,
                                modifier = Modifier
                                    .size(24.dp)
                                    .graphicsLayer {
                                        scaleX = likeScale.value
                                        scaleY = likeScale.value
                                    }
                            )
                        }

                        IconButton(
                            onClick = { playbackManager.skipToPrevious() },
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.music_previous),
                                tint = palette.iconTint,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        // Primary Play/Pause Button (70dp focal control)
                        Surface(
                            onClick = { playbackManager.togglePlayPause() },
                            shape = CircleShape,
                            color = palette.playButtonContainer,
                            modifier = Modifier.size(70.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isBuffering && !isPlaying) {
                                    CircularProgressIndicator(
                                        color = palette.playButtonContent,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.music_play),
                                        tint = palette.playButtonContent,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { playbackManager.skipToNext() },
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.music_next),
                                tint = palette.iconTint,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        // Spaced far right from Like: Download / Downloading / Saved button
                        IconButton(
                            onClick = {
                                if (isTrackDownloaded || isDownloading) {
                                    pendingConfirmation = PlayerPendingConfirmation.RemoveDownload(
                                        videoId = track.videoId,
                                        title = track.title,
                                        isInProgress = isDownloading
                                    )
                                } else {
                                    scope.launch {
                                        downloadManager.downloadTrack(track)
                                    }
                                }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            if (isDownloading) {
                                val progress = if (currentDownload.totalBytes > 0L) {
                                    (currentDownload.downloadedBytes.toFloat() / currentDownload.totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                                if (progress != null) {
                                    CircularProgressIndicator(
                                        progress = { progress },
                                        color = palette.primaryText,
                                        trackColor = palette.progressTrack,
                                        strokeWidth = 2.2.dp,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        color = palette.primaryText,
                                        strokeWidth = 2.2.dp,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = if (isTrackDownloaded) {
                                        Icons.Rounded.DownloadDone
                                    } else {
                                        Icons.Rounded.Download
                                    },
                                    contentDescription = stringResource(
                                        if (isTrackDownloaded) R.string.music_remove_download else R.string.music_download_short
                                    ),
                                    tint = if (isTrackDownloaded) downloadedTint else palette.iconTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Subtle Secondary Controls Row: Shuffle | Save to Playlist | Share | Repeat
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = { playbackManager.toggleShuffle() },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = stringResource(R.string.music_shuffle),
                                    tint = if (isShuffled) palette.primaryText else palette.tertiaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(if (isShuffled) palette.accent else Color.Transparent)
                            )
                        }

                        IconButton(
                            onClick = { showSaveToPlaylistSheet = true },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = stringResource(R.string.music_save_to_playlist),
                                tint = palette.secondaryText,
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                shareMusicUrl(
                                    context,
                                    track.title,
                                    "https://music.youtube.com/watch?v=${track.videoId}"
                                )
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.share),
                                tint = palette.secondaryText,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = { playbackManager.cycleRepeatMode() },
                                modifier = Modifier.size(40.dp)
                            ) {
                                val icon = if (repeatMode == MusicRepeatMode.ONE) {
                                    Icons.Rounded.RepeatOne
                                } else {
                                    Icons.Rounded.Repeat
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = stringResource(R.string.music_repeat),
                                    tint = if (repeatMode == MusicRepeatMode.OFF) {
                                        palette.tertiaryText
                                    } else {
                                        palette.primaryText
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(if (repeatMode != MusicRepeatMode.OFF) palette.accent else Color.Transparent)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Soft Floating Segmented Pill Dock: UP NEXT / LYRICS / RELATED
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = palette.surfacePill,
                        border = BorderStroke(0.5.dp, palette.miniPlayerDivider),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EditorialDockTab(
                                label = stringResource(R.string.music_tab_up_next),
                                selected = activePanel == NowPlayingPanelTab.UP_NEXT,
                                palette = palette,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    activePanel = if (activePanel == NowPlayingPanelTab.UP_NEXT) null else NowPlayingPanelTab.UP_NEXT
                                }
                            )
                            EditorialDockTab(
                                label = stringResource(R.string.music_tab_lyrics),
                                selected = activePanel == NowPlayingPanelTab.LYRICS,
                                palette = palette,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    activePanel = if (activePanel == NowPlayingPanelTab.LYRICS) null else NowPlayingPanelTab.LYRICS
                                }
                            )
                            EditorialDockTab(
                                label = stringResource(R.string.music_tab_related),
                                selected = activePanel == NowPlayingPanelTab.RELATED,
                                palette = palette,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    activePanel = if (activePanel == NowPlayingPanelTab.RELATED) null else NowPlayingPanelTab.RELATED
                                }
                            )
                        }
                    }
                }

                // --- Dimmed Tap-to-Dismiss Scrim behind Companion Drawer ---
                AnimatedVisibility(
                    visible = activePanel != null,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { activePanel = null }
                            )
                    )
                }

                // --- Sliding Companion Drawer (UP NEXT / LYRICS / RELATED) with Swipe-Down-to-Close ---
                AnimatedVisibility(
                    visible = activePanel != null,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                ) {
                    val drawerDismissThresholdPx = remember(density) { with(density) { 90.dp.toPx() } }
                    var drawerDragPx by remember { mutableFloatStateOf(0f) }
                    val animatedDrawerY by animateFloatAsState(
                        targetValue = drawerDragPx.coerceAtLeast(0f),
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "drawer_drag_y"
                    )

                    Surface(
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        color = palette.sheetBackground,
                        border = BorderStroke(0.5.dp, palette.miniPlayerDivider),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationY = animatedDrawerY }
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Swipe-down header area (drag handle + tab row)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        detectVerticalDragGestures(
                                            onVerticalDrag = { _, dragAmount ->
                                                drawerDragPx = (drawerDragPx + dragAmount).coerceAtLeast(0f)
                                            },
                                            onDragEnd = {
                                                if (drawerDragPx >= drawerDismissThresholdPx) {
                                                    activePanel = null
                                                }
                                                drawerDragPx = 0f
                                            },
                                            onDragCancel = { drawerDragPx = 0f }
                                        )
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activePanel = null }
                                        .padding(top = 10.dp, bottom = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(36.dp)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(palette.tertiaryText.copy(alpha = 0.45f))
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    BottomPanelTabButton(
                                        label = stringResource(R.string.music_tab_up_next),
                                        selected = activePanel == NowPlayingPanelTab.UP_NEXT,
                                        palette = palette,
                                        onClick = { activePanel = NowPlayingPanelTab.UP_NEXT }
                                    )
                                    BottomPanelTabButton(
                                        label = stringResource(R.string.music_tab_lyrics),
                                        selected = activePanel == NowPlayingPanelTab.LYRICS,
                                        palette = palette,
                                        onClick = { activePanel = NowPlayingPanelTab.LYRICS }
                                    )
                                    BottomPanelTabButton(
                                        label = stringResource(R.string.music_tab_related),
                                        selected = activePanel == NowPlayingPanelTab.RELATED,
                                        palette = palette,
                                        onClick = { activePanel = NowPlayingPanelTab.RELATED }
                                    )
                                }
                            }

                            HorizontalDivider(color = palette.miniPlayerDivider)

                            when (activePanel) {
                                NowPlayingPanelTab.UP_NEXT -> {
                                    UpNextQueuePanel(
                                        queue = queue,
                                        currentIndex = currentIndex,
                                        isAutoplayEnabled = isAutoplayEnabled,
                                        isAutoplayLoading = isAutoplayLoading,
                                        palette = palette,
                                        onToggleAutoplay = { playbackManager.setAutoplayEnabled(it) },
                                        onJumpTo = { playbackManager.jumpToQueueIndex(it) },
                                        onMoveUp = { idx ->
                                            if (idx > 0) playbackManager.moveQueueItem(idx, idx - 1)
                                        },
                                        onMoveDown = { idx ->
                                            if (idx < queue.lastIndex) playbackManager.moveQueueItem(idx, idx + 1)
                                        },
                                        onRemove = { idx ->
                                            val target = queue.getOrNull(idx)
                                            if (target != null) {
                                                pendingConfirmation = PlayerPendingConfirmation.RemoveFromQueue(
                                                    index = idx,
                                                    videoId = target.videoId,
                                                    title = target.title
                                                )
                                            }
                                        }
                                    )
                                }

                                NowPlayingPanelTab.LYRICS -> {
                                    LyricsPanel(
                                        lyricsText = lyrics?.text,
                                        source = lyrics?.source,
                                        isLoading = isLyricsLoading,
                                        palette = palette
                                    )
                                }

                                NowPlayingPanelTab.RELATED -> {
                                    RelatedPanel(
                                        shelves = relatedShelves,
                                        isLoading = isRelatedLoading,
                                        activeVideoId = track.videoId,
                                        palette = palette,
                                        onPlayTrack = { selected, list ->
                                            playbackManager.playTrack(
                                                track = selected,
                                                queue = list,
                                                startIndex = list.indexOfFirst { it.videoId == selected.videoId }.coerceAtLeast(0),
                                                startRadio = list.size <= 1,
                                                expandPlayer = true
                                            )
                                            activePanel = null
                                        }
                                    )
                                }

                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    // --- More / Sleep Timer / Quality / Speed Bottom Sheet ---
    settingsSheetMode?.let { mode ->
        ModalBottomSheet(
            onDismissRequest = { settingsSheetMode = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp)
            ) {
                when (mode) {
                    MusicSettingsSheetMode.MAIN -> {
                        SheetActionItem(
                            icon = Icons.Rounded.Radio,
                            label = stringResource(R.string.music_start_radio),
                            onClick = {
                                settingsSheetMode = null
                                playbackManager.startRadioFromTrack(track, expandPlayer = true)
                            }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.SmartDisplay,
                            label = stringResource(R.string.music_watch_video),
                            onClick = {
                                settingsSheetMode = null
                                playbackManager.suspendForVideoMode()
                                onWatchVideo(track.videoId)
                            }
                        )
                        SheetActionItem(
                            icon = if (likeStatus == MusicLikeStatus.DISLIKED) {
                                Icons.Rounded.ThumbDown
                            } else {
                                Icons.Rounded.ThumbDownOffAlt
                            },
                            label = stringResource(R.string.music_recommend_less),
                            tint = if (likeStatus == MusicLikeStatus.DISLIKED) appAccent else MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                settingsSheetMode = null
                                playbackManager.toggleDislikeCurrent()
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        SheetActionItem(
                            icon = Icons.Rounded.Bedtime,
                            label = stringResource(R.string.music_sleep_timer),
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.SLEEP_TIMER }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.HighQuality,
                            label = "${stringResource(R.string.music_audio_quality)} (${audioQuality.label})",
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.QUALITY }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.Speed,
                            label = "${stringResource(R.string.music_playback_speed)} (${formatSpeed(playbackSpeed)})",
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.SPEED }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.Equalizer,
                            label = stringResource(R.string.music_equalizer),
                            onClick = {
                                settingsSheetMode = null
                                openSystemEqualizer(context, playbackManager.getAudioSessionId())
                            }
                        )
                    }

                    MusicSettingsSheetMode.SLEEP_TIMER -> {
                        Text(
                            text = stringResource(R.string.music_sleep_timer),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                        listOf(10, 15, 30, 45, 60).forEach { minutes ->
                            SheetActionItem(
                                icon = Icons.Rounded.Bedtime,
                                label = "$minutes min",
                                onClick = {
                                    playbackManager.setSleepTimerMinutes(minutes)
                                    settingsSheetMode = null
                                }
                            )
                        }
                        SheetActionItem(
                            icon = Icons.Rounded.GraphicEq,
                            label = stringResource(R.string.music_sleep_end_of_track),
                            onClick = {
                                playbackManager.setSleepAtEndOfTrack(true)
                                settingsSheetMode = null
                            }
                        )
                        if (sleepTimerRemainingMs != null || sleepAtEndOfTrack) {
                            SheetActionItem(
                                icon = Icons.Rounded.Close,
                                label = stringResource(R.string.music_turn_off_timer),
                                onClick = {
                                    playbackManager.cancelSleepTimer()
                                    settingsSheetMode = null
                                }
                            )
                        }
                    }

                    MusicSettingsSheetMode.QUALITY -> {
                        Text(
                            text = stringResource(R.string.music_audio_quality),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                        MusicAudioQuality.entries.forEach { quality ->
                            SheetActionItem(
                                icon = if (quality == audioQuality) Icons.Rounded.Check else Icons.Rounded.HighQuality,
                                label = quality.label,
                                tint = if (quality == audioQuality) appAccent else MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    playbackManager.setAudioQuality(quality)
                                    settingsSheetMode = null
                                }
                            )
                        }
                    }

                    MusicSettingsSheetMode.SPEED -> {
                        Text(
                            text = stringResource(R.string.music_playback_speed),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { speed ->
                            val selected = kotlin.math.abs(speed - playbackSpeed) < 0.01f
                            SheetActionItem(
                                icon = if (selected) Icons.Rounded.Check else Icons.Rounded.Speed,
                                label = formatSpeed(speed),
                                tint = if (selected) appAccent else MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    playbackManager.setPlaybackSpeed(speed)
                                    settingsSheetMode = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveToPlaylistSheet) {
        MusicSaveToPlaylistSheet(
            playlists = playlists,
            onDismiss = { showSaveToPlaylistSheet = false },
            onSelectPlaylist = { playlistId ->
                scope.launch {
                    musicRepository.addTrackToPlaylist(playlistId, track)
                }
            },
            onCreateNewPlaylist = { showCreatePlaylistDialog = true }
        )
    }

    if (showCreatePlaylistDialog) {
        MusicCreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name, desc ->
                scope.launch {
                    val id = musicRepository.createPlaylist(name, desc)
                    musicRepository.addTrackToPlaylist(id, track)
                }
            }
        )
    }

    pendingConfirmation?.let { pending ->
        when (pending) {
            is PlayerPendingConfirmation.RemoveDownload -> {
                MusicConfirmDialog(
                    title = stringResource(
                        if (pending.isInProgress) {
                            R.string.music_confirm_cancel_download_title
                        } else {
                            R.string.music_confirm_remove_download_title
                        }
                    ),
                    message = stringResource(
                        if (pending.isInProgress) {
                            R.string.music_confirm_cancel_download_msg
                        } else {
                            R.string.music_confirm_remove_download_msg
                        },
                        pending.title
                    ),
                    confirmLabel = stringResource(
                        if (pending.isInProgress) {
                            R.string.music_cancel_download
                        } else {
                            R.string.music_remove_action
                        }
                    ),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        pendingConfirmation = null
                        scope.launch {
                            downloadManager.cancelOrDeleteDownload(pending.videoId)
                        }
                    }
                )
            }

            is PlayerPendingConfirmation.RemoveFromQueue -> {
                MusicConfirmDialog(
                    title = stringResource(R.string.music_confirm_remove_from_queue_title),
                    message = stringResource(R.string.music_confirm_remove_from_queue_msg, pending.title),
                    confirmLabel = stringResource(R.string.music_remove_action),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        val targetIdx = queue.getOrNull(pending.index)
                            ?.takeIf { it.videoId == pending.videoId }
                            ?.let { pending.index }
                            ?: queue.indexOfFirst { it.videoId == pending.videoId }
                        if (targetIdx >= 0 && queue.size > 1) {
                            playbackManager.removeFromQueue(targetIdx)
                        }
                        pendingConfirmation = null
                    }
                )
            }
        }
    }
}

private sealed interface PlayerPendingConfirmation {
    data class RemoveDownload(
        val videoId: String,
        val title: String,
        val isInProgress: Boolean
    ) : PlayerPendingConfirmation

    data class RemoveFromQueue(
        val index: Int,
        val videoId: String,
        val title: String
    ) : PlayerPendingConfirmation
}

/**
 * Floating Tinted Card Mini Audio Player.
 * - Elevated rounded card (`18.dp` radius) floating cleanly above the bottom navigation bar
 * - Hardware-gated AMOLED horizontal artwork gradient wash; crisp pure Light/Dark surface otherwise
 * - Artwork with live playing equalizer badge, offline indicator dot, quick Like action,
 *   high-contrast circular Play/Pause button, Skip Next, and inset rounded progress bar
 * - Swipe left/right to change track, swipe up to expand, swipe down to dismiss
 */
@Composable
private fun MusicMiniPlayerBar(
    track: MusicTrack,
    palette: MusicPlayerSurfacePalette,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isLiked: Boolean,
    isDownloaded: Boolean,
    progress: Float,
    bufferedProgress: Float = 0f,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLike: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var horizontalOffset by remember(track.videoId) { mutableFloatStateOf(0f) }
    var verticalOffset by remember(track.videoId) { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = horizontalOffset.coerceIn(-48f, 48f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "mini_drag_x"
    )
    val animatedOffsetY by animateFloatAsState(
        targetValue = verticalOffset.coerceIn(-20f, 40f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "mini_drag_y"
    )

    // Tactile heart bounce only when the user actively likes the current track
    val likeScale = remember(track.videoId) { Animatable(1f) }
    var previousLiked by remember(track.videoId) { mutableStateOf(isLiked) }
    LaunchedEffect(isLiked) {
        if (isLiked && !previousLiked) {
            likeScale.animateTo(1.24f, tween(110))
            likeScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        } else {
            likeScale.snapTo(1f)
        }
        previousLiked = isLiked
    }

    val cardShape = RoundedCornerShape(18.dp)
    val surfaceModifier = if (palette.usesDynamicArtworkTint) {
        Modifier.background(
            Brush.horizontalGradient(
                colors = listOf(
                    palette.backgroundTop,
                    palette.miniPlayerBackground
                )
            )
        )
    } else {
        Modifier.background(palette.miniPlayerBackground)
    }
    val borderColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.11f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val offlineDotColor = if (palette.isDark) Color(0xFF4ADE80) else Color(0xFF15803D)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .offset { IntOffset(0, animatedOffsetY.roundToInt()) }
            .pointerInput(track.videoId) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, dragAmount ->
                        horizontalOffset += dragAmount
                    },
                    onDragEnd = {
                        when {
                            horizontalOffset < -95f -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            }
                            horizontalOffset > 95f -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPrevious()
                            }
                        }
                        horizontalOffset = 0f
                    },
                    onDragCancel = { horizontalOffset = 0f }
                )
            }
            .pointerInput(track.videoId) {
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount ->
                        verticalOffset += dragAmount
                    },
                    onDragEnd = {
                        when {
                            verticalOffset > 85f -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDismiss()
                            }
                            verticalOffset < -70f -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onExpand()
                            }
                        }
                        verticalOffset = 0f
                    },
                    onDragCancel = { verticalOffset = 0f }
                )
            },
        shape = cardShape,
        color = Color.Transparent,
        shadowElevation = if (palette.isDark) 10.dp else 6.dp,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(surfaceModifier)
                .clickable(
                    role = Role.Button,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onExpand()
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Track artwork & metadata (smooth track crossfade + horizontal swipe nudge)
                AnimatedContent(
                    targetState = track,
                    contentKey = { it.videoId },
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "mini_track_crossfade",
                    modifier = Modifier
                        .weight(1f)
                        .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                ) { displayedTrack ->
                    val artShape = RoundedCornerShape(11.dp)
                    val subtitleText = remember(displayedTrack.artist, displayedTrack.album, displayedTrack.title) {
                        val album = displayedTrack.album?.trim().orEmpty()
                        if (album.isNotEmpty() &&
                            !album.equals(displayedTrack.artist, ignoreCase = true) &&
                            !album.equals(displayedTrack.title, ignoreCase = true)
                        ) {
                            "${displayedTrack.artist} • $album"
                        } else {
                            displayedTrack.artist
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(46.dp)) {
                            MusicArtwork(
                                url = displayedTrack.thumbnailUrl,
                                contentDescription = displayedTrack.title,
                                cornerRadius = 11.dp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (!palette.isDark) {
                                            Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.08f), artShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                            )

                            // Subtle live equalizer badge while playing
                            androidx.compose.animation.AnimatedVisibility(
                                visible = isPlaying,
                                enter = scaleIn(tween(180)) + fadeIn(tween(160)),
                                exit = scaleOut(tween(150)) + fadeOut(tween(140)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.72f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = displayedTrack.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.15).sp
                                ),
                                color = palette.primaryText,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(
                                    iterations = Int.MAX_VALUE,
                                    initialDelayMillis = 2200
                                )
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isDownloaded) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(offlineDotColor)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                }
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.sp
                                    ),
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Quick Like action
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleLike()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = stringResource(R.string.music_add_to_liked),
                        tint = if (isLiked) palette.accent else palette.secondaryText,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                scaleX = likeScale.value
                                scaleY = likeScale.value
                            }
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // High-contrast circular Play / Pause button
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(palette.playButtonContainer)
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTogglePlayPause()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBuffering && !isPlaying) {
                        CircularProgressIndicator(
                            color = palette.playButtonContent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                (scaleIn(initialScale = 0.78f, animationSpec = tween(150)) + fadeIn(tween(140))) togetherWith
                                    (scaleOut(targetScale = 0.78f, animationSpec = tween(120)) + fadeOut(tween(110)))
                            },
                            label = "mini_play_pause_icon"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.music_play),
                                tint = palette.playButtonContent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(2.dp))

                // Skip Next button
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNext()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.music_next),
                        tint = palette.iconTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Inset rounded pill progress bar (never clips against rounded card corners)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 5.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(palette.progressTrack)
            ) {
                val clampedBuffered = bufferedProgress.coerceIn(0f, 1f)
                if (clampedBuffered > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(clampedBuffered)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(palette.progressBuffered)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(palette.progressActive)
                )
            }
        }
    }
}

/**
 * Custom thin scrubbable seekbar for the Full-Screen Audio Player.
 * Shows buffered track progress, expands subtly while scrubbing, and eliminates Material Slider's
 * oversized vertical dead-zone.
 */
@Composable
private fun MusicSleekSeekBar(
    progress: Float,
    bufferedProgress: Float,
    isDragging: Boolean,
    palette: MusicPlayerSurfacePalette,
    onSeekStart: (Float) -> Unit,
    onSeekChange: (Float) -> Unit,
    onSeekEnd: (Float) -> Unit
) {
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 5.dp else 3.dp,
        animationSpec = tween(140),
        label = "seekbar_track_h"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 7.dp else 5.dp,
        animationSpec = tween(140),
        label = "seekbar_thumb_r"
    )
    var latestFraction by remember { mutableFloatStateOf(progress) }
    val currentOnSeekStart by rememberUpdatedState(onSeekStart)
    val currentOnSeekChange by rememberUpdatedState(onSeekChange)
    val currentOnSeekEnd by rememberUpdatedState(onSeekEnd)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnSeekStart(frac)
                    currentOnSeekEnd(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestFraction = frac
                        currentOnSeekStart(frac)
                    },
                    onHorizontalDrag = { change, _ ->
                        val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestFraction = frac
                        currentOnSeekChange(frac)
                    },
                    onDragEnd = {
                        currentOnSeekEnd(latestFraction)
                    },
                    onDragCancel = {
                        currentOnSeekEnd(latestFraction)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
        ) {
            val h = trackHeight.toPx()
            val y = (size.height - h) / 2f
            val corner = CornerRadius(h / 2f, h / 2f)
            val width = size.width

            // Inactive track
            drawRoundRect(
                color = palette.progressTrack,
                topLeft = Offset(0f, y),
                size = Size(width, h),
                cornerRadius = corner
            )

            // Buffered track
            val bufW = (width * bufferedProgress.coerceIn(0f, 1f)).coerceAtLeast(0f)
            if (bufW > 0f) {
                drawRoundRect(
                    color = palette.progressBuffered,
                    topLeft = Offset(0f, y),
                    size = Size(bufW, h),
                    cornerRadius = corner
                )
            }

            // Active played track
            val activeW = (width * progress.coerceIn(0f, 1f)).coerceAtLeast(0f)
            if (activeW > 0f) {
                drawRoundRect(
                    color = palette.progressActive,
                    topLeft = Offset(0f, y),
                    size = Size(activeW, h),
                    cornerRadius = corner
                )
            }

            // Crisp circular thumb with soft drag halo while scrubbing
            val r = thumbRadius.toPx()
            val cx = activeW.coerceIn(r, (width - r).coerceAtLeast(r))
            if (isDragging) {
                drawCircle(
                    color = palette.progressActive.copy(alpha = 0.22f),
                    radius = r * 1.9f,
                    center = Offset(cx, size.height / 2f)
                )
            }
            drawCircle(
                color = palette.progressActive,
                radius = r,
                center = Offset(cx, size.height / 2f)
            )
        }
    }
}

@Composable
private fun EditorialDockTab(
    label: String,
    selected: Boolean,
    palette: MusicPlayerSurfacePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) palette.surfacePillSelected else Color.Transparent,
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
        ) {
            Text(
                text = label.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.5.sp,
                    letterSpacing = 0.6.sp
                ),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) palette.primaryText else palette.secondaryText,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BottomPanelTabButton(
    label: String,
    selected: Boolean,
    palette: MusicPlayerSurfacePalette,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.6.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) palette.primaryText else palette.secondaryText
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) palette.primaryText else Color.Transparent)
        )
    }
}

@Composable
private fun UpNextQueuePanel(
    queue: List<MusicTrack>,
    currentIndex: Int,
    isAutoplayEnabled: Boolean,
    isAutoplayLoading: Boolean,
    palette: MusicPlayerSurfacePalette,
    onToggleAutoplay: (Boolean) -> Unit,
    onJumpTo: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemove: (Int) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "autoplay_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.music_autoplay),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primaryText
                    )
                    Text(
                        text = stringResource(R.string.music_autoplay_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText
                    )
                }
                Switch(
                    checked = isAutoplayEnabled,
                    onCheckedChange = onToggleAutoplay,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.playButtonContent,
                        checkedTrackColor = palette.playButtonContainer
                    )
                )
            }
            HorizontalDivider(color = palette.miniPlayerDivider)
        }

        itemsIndexed(queue, key = { idx, t -> "${t.videoId}_$idx" }) { index, item ->
            val isCurrent = index == currentIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isCurrent) palette.surfacePill else Color.Transparent)
                    .clickable { onJumpTo(index) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(46.dp)) {
                    MusicArtwork(
                        url = item.thumbnailUrl,
                        contentDescription = item.title,
                        cornerRadius = 6.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.52f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCurrent) palette.accent else palette.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (index > 0) {
                    IconButton(onClick = { onMoveUp(index) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (index < queue.lastIndex) {
                    IconButton(onClick = { onMoveDown(index) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (queue.size > 1) {
                    IconButton(onClick = { onRemove(index) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.delete),
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (isAutoplayLoading) {
            item(key = "autoplay_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = palette.primaryText,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel(
    lyricsText: String?,
    source: String?,
    isLoading: Boolean,
    palette: MusicPlayerSurfacePalette
) {
    when {
        isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.primaryText)
            }
        }
        lyricsText.isNullOrBlank() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.music_lyrics_unavailable),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.secondaryText,
                    textAlign = TextAlign.Center
                )
            }
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Text(
                    text = lyricsText,
                    style = MaterialTheme.typography.titleLarge.copy(
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = palette.primaryText
                )
                if (!source.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = source,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.tertiaryText
                    )
                }
            }
        }
    }
}

@Composable
private fun RelatedPanel(
    shelves: List<com.arslandaim.playtube.domain.model.music.MusicShelf>,
    isLoading: Boolean,
    activeVideoId: String,
    palette: MusicPlayerSurfacePalette,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit
) {
    when {
        isLoading && shelves.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.primaryText)
            }
        }
        shelves.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.music_related_unavailable),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.secondaryText,
                    textAlign = TextAlign.Center
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(shelves, key = { it.id }) { shelf ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = shelf.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.primaryText,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                        )
                        if (shelf.tracks.isNotEmpty()) {
                            shelf.tracks.take(8).forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPlayTrack(item, shelf.tracks) }
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MusicArtwork(
                                        url = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        cornerRadius = 6.dp,
                                        modifier = Modifier.size(46.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (item.videoId == activeVideoId) palette.accent else palette.primaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        } else if (shelf.collections.isNotEmpty()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(shelf.collections, key = { "rel_c_${it.id}" }) { col ->
                                    MusicCollectionCard(
                                        item = col,
                                        width = 132.dp,
                                        onClick = {
                                            col.tracks.firstOrNull()?.let { first ->
                                                onPlayTrack(first, col.tracks)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSpeed(speed: Float): String =
    if (speed == 1.0f) "1.0x" else String.format(Locale.US, "%.2gx", speed)

private fun openSystemEqualizer(context: android.content.Context, audioSessionId: Int) {
    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(
            context,
            context.getString(R.string.music_equalizer_unavailable),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private suspend fun extractDominantArtworkColor(
    context: android.content.Context,
    url: String
): Color? = withContext(Dispatchers.Default) {
    runCatching {
        val loader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(64)
            .allowHardware(false)
            .build()
        val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
        val bitmap = result.image.toBitmap()
        sampleRichColor(bitmap)
    }.getOrNull()
}

private fun sampleRichColor(bitmap: Bitmap): Color? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null

    var sumR = 0.0
    var sumG = 0.0
    var sumB = 0.0
    var totalWeight = 0.0

    val stepX = (width / 12).coerceAtLeast(1)
    val stepY = (height / 12).coerceAtLeast(1)
    val hsv = FloatArray(3)

    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val value = hsv[2]
            if (value in 0.14f..0.92f) {
                val weight = (0.35 + sat * 2.2)
                sumR += r * weight
                sumG += g * weight
                sumB += b * weight
                totalWeight += weight
            }
            x += stepX
        }
        y += stepY
    }

    if (totalWeight <= 0.0) return null
    val avgR = (sumR / totalWeight).toInt().coerceIn(20, 210)
    val avgG = (sumG / totalWeight).toInt().coerceIn(20, 210)
    val avgB = (sumB / totalWeight).toInt().coerceIn(20, 210)
    return Color(avgR, avgG, avgB)
}

@Preview(name = "Music Mini Player - Dark AMOLED", widthDp = 390)
@Composable
private fun MusicMiniPlayerBarDarkAmoledPreview() {
    PlayTubeTheme(darkTheme = true) {
        val palette = DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = true,
            supportsAmoledDynamicColor = true,
            artworkColor = Color(0xFF9333EA),
            accentColor = MaterialTheme.colorScheme.primary
        )
        MusicMiniPlayerBar(
            track = MusicTrack(
                videoId = "preview_1",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                thumbnailUrl = ""
            ),
            palette = palette,
            isPlaying = true,
            isBuffering = false,
            isLiked = true,
            isDownloaded = true,
            progress = 0.58f,
            bufferedProgress = 0.82f,
            onExpand = {},
            onTogglePlayPause = {},
            onToggleLike = {},
            onNext = {},
            onPrevious = {},
            onDismiss = {}
        )
    }
}

@Preview(name = "Music Mini Player - Light", widthDp = 390)
@Composable
private fun MusicMiniPlayerBarLightPreview() {
    PlayTubeTheme(darkTheme = false) {
        val palette = DisplayCapabilityUtils.buildMusicPlayerPalette(
            isDarkTheme = false,
            supportsAmoledDynamicColor = false,
            artworkColor = null,
            accentColor = MaterialTheme.colorScheme.primary
        )
        MusicMiniPlayerBar(
            track = MusicTrack(
                videoId = "preview_2",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                thumbnailUrl = ""
            ),
            palette = palette,
            isPlaying = true,
            isBuffering = false,
            isLiked = true,
            isDownloaded = true,
            progress = 0.58f,
            bufferedProgress = 0.82f,
            onExpand = {},
            onTogglePlayPause = {},
            onToggleLike = {},
            onNext = {},
            onPrevious = {},
            onDismiss = {}
        )
    }
}

