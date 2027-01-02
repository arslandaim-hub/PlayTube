/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.arslandaim.playtube.domain.model.VideoItem
import kotlinx.coroutines.launch

private val EmphasizedDecelerateEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

@UnstableApi
@Composable
fun PlayerOverlay(
    isExpanded: Boolean,
    currentVideo: VideoItem?,
    bottomBarHeight: Dp = 0.dp,
    isIncognito: Boolean = false,
    viewModel: PlayerViewModel,
    navController: NavHostController? = null,
    onClose: () -> Unit,
    onMaximize: () -> Unit,
    onMinimize: () -> Unit,
    onChannelClick: (String) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onAddToPlaylistClick: (VideoItem) -> Unit
) {
    val visibility by viewModel.miniPlayerManager.visibilityState.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isAudioOnlyMode by viewModel.isAudioOnlyMode.collectAsStateWithLifecycle()
    val playerUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    // Track navigation state to force BackHandler re-registration
    val navBackStackEntry by navController?.currentBackStackEntryAsState() ?: remember { mutableStateOf(null) }
    val currentRoute = navBackStackEntry?.destination?.route

    // Keep a local copy of the last non-null video so exit/close animations never flicker or cut abruptly
    var lastVideo by remember { mutableStateOf<VideoItem?>(null) }
    LaunchedEffect(currentVideo) {
        if (currentVideo != null) {
            lastVideo = currentVideo
        }
    }

    // Continuous overlay visibility progress: 0f = hidden, 1f = fully presented
    val openProgress = remember {
        Animatable(if (visibility == MiniPlayerVisibility.Hidden) 0f else 1f)
    }
    // Continuous expansion progress: 1f = full player, 0f = docked/floating mini-player
    val expandProgress = remember {
        Animatable(if (visibility == MiniPlayerVisibility.Expanded) 1f else 0f)
    }
    var previousVisibility by remember { mutableStateOf(visibility) }
    var isMinimizing by remember { mutableStateOf(false) }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val localContext = LocalContext.current

    val screenHeight = with(density) { configuration.screenHeightDp.dp.toPx() }
    val screenWidth = with(density) { configuration.screenWidthDp.dp.toPx() }
    val statusBarHeightPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBarHeight = WindowInsets.navigationBars.asPaddingValues(density).calculateBottomPadding()

    val miniPlayerWidth = 228.dp
    val miniPlayerHeight = 128.25.dp
    val miniPlayerWidthPx = with(density) { miniPlayerWidth.toPx() }
    val miniPlayerHeightPx = with(density) { miniPlayerHeight.toPx() }
    val miniInnerPaddingPx = with(density) { 4.dp.toPx() }
    val horizontalMarginPx = with(density) { 16.dp.toPx() }
    val maxMiniX = (screenWidth - miniPlayerWidthPx - horizontalMarginPx).coerceAtLeast(horizontalMarginPx)
    val defaultMiniX = maxMiniX

    // Persistent horizontal position for the floating mini-player
    var persistentMiniPlayerOffsetX by rememberSaveable { mutableFloatStateOf(defaultMiniX) }

    // Interactive drag offsets
    var expandedDragY by remember { mutableFloatStateOf(0f) }
    var miniDragX by remember { mutableFloatStateOf(0f) }
    var miniDragY by remember { mutableFloatStateOf(0f) }

    // Drive smooth open, close, minimize, and maximize animations whenever visibility transitions
    LaunchedEffect(visibility) {
        val from = previousVisibility
        previousVisibility = visibility

        when (visibility) {
            MiniPlayerVisibility.Expanded -> {
                expandedDragY = 0f
                miniDragX = 0f
                miniDragY = 0f
                if (from == MiniPlayerVisibility.Hidden) {
                    // Card click: rise & expand smoothly from Hidden -> Expanded
                    persistentMiniPlayerOffsetX = defaultMiniX
                    expandProgress.snapTo(1f)
                    if (openProgress.value < 0.99f) {
                        openProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = PlayerTransitionMetrics.OPEN_DURATION_MS,
                                easing = EmphasizedDecelerateEasing
                            )
                        )
                    }
                } else {
                    // Maximize from mini-player: smoothly expand from the mini-player's current corner rect
                    if (openProgress.value < 0.99f) {
                        openProgress.snapTo(1f)
                    }
                    expandProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = PlayerTransitionMetrics.MAXIMIZE_DURATION_MS,
                            easing = EmphasizedDecelerateEasing
                        )
                    )
                    persistentMiniPlayerOffsetX = defaultMiniX
                }
                isMinimizing = false
            }

            MiniPlayerVisibility.Minimized -> {
                expandedDragY = 0f
                if (from == MiniPlayerVisibility.Hidden) {
                    expandProgress.snapTo(0f)
                    openProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = PlayerTransitionMetrics.OPEN_DURATION_MS,
                            easing = EmphasizedDecelerateEasing
                        )
                    )
                } else {
                    // Minimize: smoothly morph full-screen video down into the exact mini-player corner rect
                    if (openProgress.value < 0.99f) {
                        openProgress.snapTo(1f)
                    }
                    expandProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = PlayerTransitionMetrics.MINIMIZE_DURATION_MS,
                            easing = FastOutSlowInEasing
                        )
                    )
                }
                isMinimizing = false
            }

            MiniPlayerVisibility.Hidden -> {
                expandedDragY = 0f
                miniDragX = 0f
                miniDragY = 0f
                if (openProgress.value > 0.001f) {
                    openProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = PlayerTransitionMetrics.CLOSE_DURATION_MS,
                            easing = FastOutLinearInEasing
                        )
                    )
                }
                isMinimizing = false
            }
        }
    }

    // Unmount only once completely hidden and exit animation has finished
    if (visibility == MiniPlayerVisibility.Hidden && openProgress.value <= 0.001f) return

    val displayVideo = currentVideo ?: lastVideo ?: return

    val safeMinimize = {
        if (!isMinimizing && visibility == MiniPlayerVisibility.Expanded) {
            isMinimizing = true
            (localContext as? android.app.Activity)?.requestedOrientation =
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            onMinimize()
        }
    }

    val effectiveMiniHeight = if (isAudioOnlyMode) 64.dp else miniPlayerHeight
    val bottomBarSpacing = (if (isAudioOnlyMode) 8.dp else 16.dp) + bottomBarHeight
    val miniTargetY = screenHeight - with(density) { (navBarHeight + bottomBarSpacing + effectiveMiniHeight).toPx() }
    val clampedMiniTargetX = persistentMiniPlayerOffsetX.coerceIn(horizontalMarginPx, maxMiniX)

    val animatedMiniX by animateFloatAsState(
        targetValue = clampedMiniTargetX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "MiniPlayerX"
    )
    val animatedMiniY by animateFloatAsState(
        targetValue = miniTargetY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "MiniPlayerY"
    )

    val dismissalThresholdPx = with(density) { 60.dp.toPx() }
    val isNearDismissalZone = remember(isExpanded, miniDragY, clampedMiniTargetX, miniDragX) {
        if (isExpanded) false else {
            val currentAbsoluteX = clampedMiniTargetX + miniDragX
            val playerCenterAbsoluteX = currentAbsoluteX + (miniPlayerWidthPx / 2f)
            miniDragY > dismissalThresholdPx && playerCenterAbsoluteX in (screenWidth * 0.25f)..(screenWidth * 0.75f)
        }
    }

    val miniDismissScale by animateFloatAsState(
        targetValue = if (isNearDismissalZone) 0.88f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "MiniPlayerDismissScale"
    )
    val miniDismissAlpha by animateFloatAsState(
        targetValue = if (isNearDismissalZone) 0.75f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "MiniPlayerDismissAlpha"
    )

    val dragRangePx = (miniTargetY - statusBarHeightPx).coerceAtLeast(screenHeight * 0.45f)
    val effectiveExpandProgress = PlayerTransitionMetrics.computeInteractiveExpandProgress(
        baseExpandProgress = expandProgress.value,
        dragOffsetYPx = expandedDragY,
        dragRangePx = dragRangePx
    )

    val openVal = openProgress.value
    val openTransform = PlayerTransitionMetrics.computeOpenTransform(
        openProgress = openVal,
        screenHeightPx = screenHeight
    )

    val metadataSlideDistancePx = with(density) { 96.dp.toPx() }
    val expandTransform = PlayerTransitionMetrics.computeExpandTransform(
        expandProgress = effectiveExpandProgress,
        screenWidthPx = screenWidth,
        statusBarHeightPx = statusBarHeightPx,
        miniVideoLeftPx = animatedMiniX + miniInnerPaddingPx,
        miniVideoTopPx = animatedMiniY + miniInnerPaddingPx,
        miniVideoWidthPx = (miniPlayerWidthPx - miniInnerPaddingPx * 2f).coerceAtLeast(1f),
        miniVideoHeightPx = (miniPlayerHeightPx - miniInnerPaddingPx * 2f).coerceAtLeast(1f),
        metadataSlideDistancePx = metadataSlideDistancePx
    )

    // Keep single PlayerView ownership: render PlayerScreen while expanding/minimizing,
    // and hand off to MiniPlayerUI on the exact frame it lands at expandProgress == 0f.
    val showExpandedPlayer = isExpanded || effectiveExpandProgress > 0.005f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
    ) {
        // Subtle dimming scrim while opening/closing the full player
        if (showExpandedPlayer && openVal < 0.999f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = openTransform.scrimAlpha * effectiveExpandProgress))
            )
        }

        // SSOT Back Interception: keep enabled during minimize animation to prevent back-bleed
        key(isExpanded, isMinimizing, isLandscape, currentRoute, showExpandedPlayer) {
            BackHandler(enabled = isExpanded || isMinimizing) {
                if (isLandscape) {
                    (localContext as? android.app.Activity)?.requestedOrientation =
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    safeMinimize()
                }
            }
        }

        if (isAudioOnlyMode) {
            // Audio-Only Mode: smooth crossfade & slide between full PlayerScreen and AudioMiniPlayerBar
            if (showExpandedPlayer) {
                val audioSlideY = (1f - effectiveExpandProgress) * (screenHeight * 0.22f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = openTransform.translationY + audioSlideY
                            scaleX = openTransform.scale
                            scaleY = openTransform.scale
                            alpha = openTransform.alpha * effectiveExpandProgress
                            if (openTransform.cornerRadiusDp > 0.1f) {
                                clip = true
                                shape = RoundedCornerShape(openTransform.cornerRadiusDp.dp)
                            }
                        }
                ) {
                    PlayerScreen(
                        videoId = displayVideo.id,
                        initialTitle = displayVideo.title,
                        initialThumbnail = displayVideo.thumbnailUrl,
                        isExpanded = isExpanded,
                        expandTransform = null,
                        viewModel = viewModel,
                        onBack = safeMinimize,
                        onVideoClick = onVideoClick,
                        onChannelClick = onChannelClick,
                        onAddToPlaylistClick = onAddToPlaylistClick
                    )
                }
            }

            val miniBarProgress = (1f - effectiveExpandProgress).coerceIn(0f, 1f)
            if (miniBarProgress > 0.01f) {
                val currentPosState = viewModel.currentPosition.collectAsStateWithLifecycle()
                val totalDurState = viewModel.duration.collectAsStateWithLifecycle()
                val activeSuccess = playerUiState as? PlayerUiState.Success
                val displayTitle = activeSuccess?.title?.takeIf { it.isNotBlank() } ?: displayVideo.title
                val displayUploader = activeSuccess?.uploader?.takeIf { it.isNotBlank() } ?: displayVideo.uploaderName
                val displayThumbnail = activeSuccess?.bundle?.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: displayVideo.thumbnailUrl
                val barSlidePx = with(density) { 48.dp.toPx() } * (1f - miniBarProgress)

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = navBarHeight + bottomBarHeight + 8.dp)
                        .graphicsLayer {
                            alpha = miniBarProgress * openTransform.alpha
                            translationY = barSlidePx + (1f - openVal) * with(density) { 24.dp.toPx() }
                        }
                ) {
                    AudioMiniPlayerBar(
                        videoId = displayVideo.id,
                        title = displayTitle,
                        uploaderName = displayUploader,
                        thumbnailUrl = displayThumbnail,
                        isPlaying = isPlaying,
                        isIncognito = isIncognito,
                        progressProvider = {
                            val totalDur = totalDurState.value
                            if (totalDur > 0) (currentPosState.value.toFloat() / totalDur).coerceIn(0f, 1f) else 0f
                        },
                        onMaximize = onMaximize,
                        onPlayPause = viewModel::togglePlayPause,
                        onClose = onClose
                    )
                }
            }
        } else if (showExpandedPlayer) {
            // Full Screen Player (also owns the single TextureView during smooth shrink/expand morph)
            val isActivelyMorphing = effectiveExpandProgress < 0.999f
            val activeExpandTransform = if (isActivelyMorphing && !isLandscape) expandTransform else null

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (openVal < 0.999f) {
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                            translationY = openTransform.translationY
                            scaleX = openTransform.scale
                            scaleY = openTransform.scale
                            alpha = openTransform.alpha
                            if (openTransform.cornerRadiusDp > 0.1f) {
                                clip = true
                                shape = RoundedCornerShape(openTransform.cornerRadiusDp.dp)
                            }
                        } else if (isLandscape && isActivelyMorphing) {
                            // Clean fallback slide+fade if minimizing directly from landscape before rotation finishes
                            translationY = (1f - effectiveExpandProgress) * (screenHeight * 0.25f)
                            alpha = effectiveExpandProgress
                        }
                    }
                    .pointerInput(isExpanded, isLandscape, dragRangePx) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                if (isExpanded && !isLandscape && (dragAmount.y > 0f || expandedDragY > 0f)) {
                                    change.consume()
                                    expandedDragY = (expandedDragY + dragAmount.y).coerceAtLeast(0f)
                                }
                            },
                            onDragEnd = {
                                if (expandedDragY > 0f) {
                                    val draggedProgress = PlayerTransitionMetrics.computeInteractiveExpandProgress(
                                        baseExpandProgress = expandProgress.value,
                                        dragOffsetYPx = expandedDragY,
                                        dragRangePx = dragRangePx
                                    )
                                    val shouldCommitMinimize = expandedDragY > dragRangePx * 0.20f
                                    expandedDragY = 0f
                                    coroutineScope.launch {
                                        expandProgress.snapTo(draggedProgress)
                                        if (shouldCommitMinimize) {
                                            safeMinimize()
                                        } else {
                                            expandProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            )
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                if (expandedDragY > 0f) {
                                    val draggedProgress = PlayerTransitionMetrics.computeInteractiveExpandProgress(
                                        baseExpandProgress = expandProgress.value,
                                        dragOffsetYPx = expandedDragY,
                                        dragRangePx = dragRangePx
                                    )
                                    expandedDragY = 0f
                                    coroutineScope.launch {
                                        expandProgress.snapTo(draggedProgress)
                                        expandProgress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }
                            }
                        )
                    }
            ) {
                PlayerScreen(
                    videoId = displayVideo.id,
                    initialTitle = displayVideo.title,
                    initialThumbnail = displayVideo.thumbnailUrl,
                    isExpanded = isExpanded,
                    expandTransform = activeExpandTransform,
                    viewModel = viewModel,
                    onBack = safeMinimize,
                    onVideoClick = onVideoClick,
                    onChannelClick = onChannelClick,
                    onAddToPlaylistClick = onAddToPlaylistClick
                )
            }
        } else {
            // Settled Mini Player - Horizontally Movable Rectangle
            Box(
                modifier = Modifier
                    .width(miniPlayerWidth)
                    .height(miniPlayerHeight)
                    .graphicsLayer {
                        val closeScale = 0.88f + 0.12f * openVal
                        val closeSlideY = (1f - openVal) * with(density) { 28.dp.toPx() }
                        translationX = animatedMiniX + miniDragX
                        translationY = animatedMiniY + miniDragY + closeSlideY
                        scaleX = miniDismissScale * closeScale
                        scaleY = miniDismissScale * closeScale
                        alpha = miniDismissAlpha * openTransform.alpha
                    }
                    .pointerInput(clampedMiniTargetX, maxMiniX) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val newOffsetX = miniDragX + dragAmount.x
                                val absoluteX = clampedMiniTargetX + newOffsetX
                                if (absoluteX in horizontalMarginPx..maxMiniX) {
                                    miniDragX = newOffsetX
                                }
                                miniDragY += dragAmount.y
                            },
                            onDragEnd = {
                                val currentAbsoluteX = clampedMiniTargetX + miniDragX
                                val playerCenterAbsoluteX = currentAbsoluteX + (miniPlayerWidthPx / 2f)
                                val isInMiddleZone = playerCenterAbsoluteX in (screenWidth * 0.25f)..(screenWidth * 0.75f)

                                val verticalThreshold = with(density) { 60.dp.toPx() }
                                val upThreshold = with(density) { 80.dp.toPx() }

                                if (miniDragY < -upThreshold) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onMaximize()
                                } else if (miniDragY > verticalThreshold && isInMiddleZone) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onClose()
                                } else {
                                    persistentMiniPlayerOffsetX = (clampedMiniTargetX + miniDragX).coerceIn(
                                        horizontalMarginPx,
                                        maxMiniX
                                    )
                                }

                                miniDragX = 0f
                                miniDragY = 0f
                            },
                            onDragCancel = {
                                miniDragX = 0f
                                miniDragY = 0f
                            }
                        )
                    }
            ) {
                val currentPosState = viewModel.currentPosition.collectAsStateWithLifecycle()
                val totalDurState = viewModel.duration.collectAsStateWithLifecycle()
                val renderedVideoId by viewModel.renderedVideoId.collectAsStateWithLifecycle()
                MiniPlayerUI(
                    player = viewModel.player,
                    isPlaying = isPlaying,
                    videoId = displayVideo.id,
                    thumbnailUrl = displayVideo.thumbnailUrl,
                    showThumbnailPlaceholder = renderedVideoId != displayVideo.id,
                    isIncognito = isIncognito,
                    progressProvider = {
                        val totalDur = totalDurState.value
                        if (totalDur > 0) (currentPosState.value.toFloat() / totalDur).coerceIn(0f, 1f) else 0f
                    },
                    onMaximize = onMaximize,
                    onPlayPause = viewModel::togglePlayPause,
                    onClose = onClose
                )
            }
        }
    }
}
