/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.util.Consumer
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.arslandaim.playtube.data.repository.MusicDownloadManager
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.music.MediaAudioCoordinator
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.services.MusicPlaybackService
import com.arslandaim.playtube.services.PlaybackService
import com.arslandaim.playtube.ui.screens.music.player.MusicPlaybackManager
import com.arslandaim.playtube.ui.screens.music.player.MusicPlayerOverlay
import com.arslandaim.playtube.ui.components.ActionTabsSkeleton
import com.arslandaim.playtube.ui.components.GlassSurface
import com.arslandaim.playtube.ui.components.main.ACTION_TAB_HOME_INDEX
import com.arslandaim.playtube.ui.components.main.ACTION_TAB_MORE_INDEX
import com.arslandaim.playtube.ui.components.main.OfflineBottomBanner
import com.arslandaim.playtube.ui.components.main.PlayTubeActionTabs
import com.arslandaim.playtube.ui.components.main.PlayTubeTopAppBar
import com.arslandaim.playtube.ui.components.main.PrimaryActionTabs
import com.arslandaim.playtube.ui.components.main.RestorationBanner
import com.arslandaim.playtube.ui.navigation.NavGraph
import com.arslandaim.playtube.ui.navigation.Destination
import com.arslandaim.playtube.ui.navigation.toDestination
import com.arslandaim.playtube.ui.screens.player.MiniPlayerManager
import com.arslandaim.playtube.ui.screens.player.PlayerOverlay
import com.arslandaim.playtube.ui.screens.player.shouldAllowBackgroundPlayback
import com.arslandaim.playtube.ui.screens.settings.UpdateViewModel
import com.arslandaim.playtube.ui.theme.IncognitoPurple
import com.arslandaim.playtube.ui.theme.LocalTopChromeHeight
import com.arslandaim.playtube.ui.theme.PlayTubeTheme
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    companion object {
        val TOP_BAR_HEIGHT = 56.dp
        val BOTTOM_BAR_HEIGHT = 62.dp

        internal sealed interface DeepLinkTarget {
            data class Video(val videoId: String, val playlistId: String? = null) : DeepLinkTarget
            data class Short(val videoId: String) : DeepLinkTarget
            data class Playlist(val playlistId: String) : DeepLinkTarget
            data class Channel(val channelUrl: String) : DeepLinkTarget
            data class Search(val query: String) : DeepLinkTarget
        }

        internal fun resolveDeepLinkTarget(url: String, searchQueryParam: String? = null): DeepLinkTarget? {
            val videoId = com.arslandaim.playtube.utils.VideoUtils.extractVideoId(url)
            val playlistId = com.arslandaim.playtube.utils.VideoUtils.extractPlaylistId(url)
            return when {
                url.contains("/shorts/", ignoreCase = true) && videoId.isNotBlank() -> {
                    DeepLinkTarget.Short(videoId)
                }
                url.contains("/playlist", ignoreCase = true) && playlistId.isNotBlank() -> {
                    DeepLinkTarget.Playlist(playlistId)
                }
                videoId.isNotBlank() -> {
                    DeepLinkTarget.Video(
                        videoId = videoId,
                        playlistId = playlistId.takeIf { it.isNotBlank() }
                    )
                }
                playlistId.isNotBlank() -> {
                    DeepLinkTarget.Playlist(playlistId)
                }
                url.contains("/channel/", ignoreCase = true) ||
                    url.contains("/c/", ignoreCase = true) ||
                    url.contains("/user/", ignoreCase = true) ||
                    url.contains("/@", ignoreCase = true) -> {
                    DeepLinkTarget.Channel(url)
                }
                (url.contains("/results?search_query=", ignoreCase = true) ||
                    url.contains("/results?q=", ignoreCase = true)) && !searchQueryParam.isNullOrBlank() -> {
                    DeepLinkTarget.Search(searchQueryParam)
                }
                else -> null
            }
        }
    }

    @Inject lateinit var connectivityObserver: ConnectivityObserver
    @Inject lateinit var miniPlayerManager: MiniPlayerManager
    @Inject lateinit var shortsRepository: com.arslandaim.playtube.domain.repository.ShortsRepository
    @Inject lateinit var inlineFeedPlayerManager: com.arslandaim.playtube.ui.screens.home.InlineFeedPlayerManager
    @Inject lateinit var musicPlaybackManager: MusicPlaybackManager
    @Inject lateinit var musicDownloadManager: MusicDownloadManager
    @Inject lateinit var musicRepository: MusicRepository
    @Inject lateinit var mediaAudioCoordinator: MediaAudioCoordinator
    
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Handle permission result if needed
    }

    private val mainViewModel: MainViewModel by viewModels()
    private val homeViewModel: com.arslandaim.playtube.ui.screens.home.HomeViewModel by viewModels()
    private val playerViewModel: com.arslandaim.playtube.ui.screens.player.PlayerViewModel by viewModels()
    private val shortsViewModel: com.arslandaim.playtube.ui.screens.shorts.ShortsViewModel by viewModels()
    private val updateViewModel: UpdateViewModel by viewModels()

    private val pendingDeepLink = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            shortsRepository.markSessionStale()
        }

        pendingDeepLink.value = intent

        // Safety timeout for SplashScreen: don't hang for more than 3 seconds
        val startTime = System.currentTimeMillis()
        splashScreen.setKeepOnScreenCondition {
            val elapsed = System.currentTimeMillis() - startTime
            val statusKnown = mainViewModel.isOnboardingCompleted.value != null
            !statusKnown && elapsed < 3000
        }

        // Observe critical events
        lifecycleScope.launch {
            playerViewModel.sleepTimerManager.timerFinishedEvent.collectLatest {
                if (playerViewModel.sleepTimerManager.shouldCloseApp.value) {
                    finishAndRemoveTask()
                }
            }
        }

        setContent {
            val systemInDark = isSystemInDarkTheme()
            val appThemeMode by mainViewModel.appThemeMode.collectAsStateWithLifecycle()
            val isOled = appThemeMode.equals("OLED", ignoreCase = true)
            val darkTheme = when {
                appThemeMode.equals("LIGHT", ignoreCase = true) -> false
                appThemeMode.equals("DARK", ignoreCase = true) -> true
                isOled -> true
                else -> systemInDark
            }
            val isBackgroundPlayEnabled by mainViewModel.isBackgroundPlayEnabled.collectAsStateWithLifecycle()
            val isOnboardingCompleted by mainViewModel.isOnboardingCompleted.collectAsStateWithLifecycle()
            val hideViewCounts by mainViewModel.isHideViewCountsEnabled.collectAsStateWithLifecycle()
            val hideLikeCounts by mainViewModel.isHideLikeCountsEnabled.collectAsStateWithLifecycle()
            val hideSubscriberCounts by mainViewModel.isHideSubscriberCountsEnabled.collectAsStateWithLifecycle()
            val hideComments by mainViewModel.isHideCommentsEnabled.collectAsStateWithLifecycle()

            if (isOnboardingCompleted == null) return@setContent
            
            val startDestination = if (isOnboardingCompleted == true) Destination.Home else Destination.Onboarding

            // Always-On MediaSession Connection
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    if (ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            DisposableEffect(Unit) {
                val sessionToken = SessionToken(this@MainActivity, android.content.ComponentName(this@MainActivity, PlaybackService::class.java))
                val controllerFuture = MediaController.Builder(this@MainActivity, sessionToken).buildAsync()
                controllerFuture.addListener({}, MoreExecutors.directExecutor())
                onDispose {
                    MediaController.releaseFuture(controllerFuture)
                }
            }

            val navController = rememberNavController()
            val actionTabsScope = rememberCoroutineScope()
            val actionTabsPagerState = rememberPagerState(
                initialPage = ACTION_TAB_HOME_INDEX,
                pageCount = { PrimaryActionTabs.size }
            )
            var activeOverflowCategory by rememberSaveable { mutableStateOf<String?>(null) }
            var showMoreCategoryFeed by rememberSaveable { mutableStateOf(false) }

            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route
            val currentScreen = remember<Destination?>(currentRoute) { currentRoute.toDestination() }
            val isMainRoute = currentScreen?.isTopLevel == true
            val isOnboarding = currentScreen is Destination.Onboarding
            val isShortsRoute = currentScreen is Destination.Shorts
            val isMusicPlayerExpanded by musicPlaybackManager.isPlayerExpanded.collectAsStateWithLifecycle()

            PlayTubeTheme(
                darkTheme = darkTheme,
                isDynamicColorEnabled = mainViewModel.isDynamicColorEnabled.collectAsStateWithLifecycle().value,
                appThemeColor = mainViewModel.appThemeColor.collectAsStateWithLifecycle().value,
                isOledTheme = isOled,
                useLightStatusBarIcons = darkTheme || isOled || (isShortsRoute && !isMusicPlayerExpanded),
                useLightNavigationBarIcons = darkTheme || isOled
            ) {
                CompositionLocalProvider(
                    com.arslandaim.playtube.ui.theme.LocalVisualMetrics provides com.arslandaim.playtube.ui.theme.VisualMetricsConfig(
                        hideViewCounts = hideViewCounts,
                        hideLikeCounts = hideLikeCounts,
                        hideSubscriberCounts = hideSubscriberCounts,
                        hideComments = hideComments
                    )
                ) {
                val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()

                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                LaunchedEffect(navController, isOnboardingCompleted, lifecycleOwner) {
                    if (isOnboardingCompleted == true) {
                        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                            pendingDeepLink.collectLatest { intent ->
                                if (intent != null) {
                                    handleDeepLink(intent, navController)
                                    pendingDeepLink.value = null
                                }
                            }
                        }
                    }
                }

                val playerVisibility by miniPlayerManager.visibilityState.collectAsStateWithLifecycle()
                val isExpanded = playerVisibility == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Expanded

                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

                LaunchedEffect(isExpanded) {
                    if (isExpanded) {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                    }
                }

                val currentVideo by miniPlayerManager.currentVideo.collectAsStateWithLifecycle()

                val isIncognitoMode by mainViewModel.isIncognitoMode.collectAsStateWithLifecycle()
                val isOffline by mainViewModel.isOffline.collectAsStateWithLifecycle()
                
                LaunchedEffect(currentRoute) {
                    val isPlayer = currentRoute?.contains("Player") == true
                    mainViewModel.setPlayerScreen(isPlayer)
                    
                    if (isMainRoute) {
                        mainViewModel.setBarsVisibility(true)
                    } else if (isOnboarding || isPlayer) {
                        mainViewModel.setBarsVisibility(false)
                    }
                }

                // Pause main player and music audio cleanly when user enters the Shorts tab
                LaunchedEffect(isShortsRoute) {
                    if (isShortsRoute) {
                        if (playerViewModel.player.isPlaying) {
                            playerViewModel.player.pause()
                        }
                        mediaAudioCoordinator.onVideoPlaybackStarted()
                    }
                }

                // Register video pauser with MediaAudioCoordinator so Music playback cleanly pauses Video/Inline without coupling
                DisposableEffect(Unit) {
                    val unregister = mediaAudioCoordinator.registerVideoPauser {
                        if (playerViewModel.player.isPlaying) {
                            playerViewModel.player.pause()
                        }
                        if (miniPlayerManager.visibilityState.value == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Minimized) {
                            miniPlayerManager.close { playerViewModel.stopPlayback() }
                        }
                        inlineFeedPlayerManager.stopInlinePlayback()
                    }
                    onDispose { unregister() }
                }

                val isMusicMiniPlayerVisible by musicPlaybackManager.isMiniPlayerVisible.collectAsStateWithLifecycle()
                DisposableEffect(isMusicMiniPlayerVisible) {
                    if (!isMusicMiniPlayerVisible) {
                        onDispose { }
                    } else {
                        val musicToken = SessionToken(
                            this@MainActivity,
                            android.content.ComponentName(this@MainActivity, MusicPlaybackService::class.java)
                        )
                        val musicControllerFuture = MediaController.Builder(this@MainActivity, musicToken).buildAsync()
                        musicControllerFuture.addListener({}, MoreExecutors.directExecutor())
                        onDispose {
                            MediaController.releaseFuture(musicControllerFuture)
                        }
                    }
                }

                val showBars by remember(isMainRoute, isOnboarding, uiState.isInPipMode) {
                    derivedStateOf { isMainRoute && !uiState.isInPipMode && !isOnboarding }
                }

                val showTopBarActual by remember(showBars, currentScreen) {
                    derivedStateOf {
                        showBars &&
                            currentScreen !is Destination.Search &&
                            currentScreen !is Destination.Shorts &&
                            currentScreen !is Destination.Music
                    }
                }

                val showActionTabs by remember(showTopBarActual, currentScreen) {
                    derivedStateOf {
                        showTopBarActual && (currentScreen is Destination.Home || currentScreen is Destination.Subscriptions)
                    }
                }
                
                val barsVisibilityProgressState = animateFloatAsState(
                    targetValue = if (showBars && uiState.isBarsVisible) 1f else 0f,
                    animationSpec = tween(
                        durationMillis = 260,
                        easing = FastOutSlowInEasing
                    ),
                    label = "BarsVisibility"
                )

                DisposableEffect(Unit) {
                    val consumer = Consumer<Configuration> {
                        mainViewModel.setPipMode(isInPictureInPictureMode)
                    }
                    addOnConfigurationChangedListener(consumer)
                    onDispose {
                        removeOnConfigurationChangedListener(consumer)
                    }
                }

                DisposableEffect(playerViewModel.player, isExpanded) {
                    val listener = object : androidx.media3.common.Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            if (isPlaying) {
                                mediaAudioCoordinator.onVideoPlaybackStarted()
                            }
                            if (isPlaying && isExpanded) {
                                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            } else {
                                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }
                            updatePipParams()
                        }

                        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                            updatePipParams()
                        }
                    }
                    playerViewModel.player.addListener(listener)
                    updatePipParams()
                    if (playerViewModel.player.isPlaying && isExpanded) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    
                    onDispose {
                        playerViewModel.player.removeListener(listener)
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                val density = LocalDensity.current
                val statusBarHeightPx = WindowInsets.statusBars.getTop(density)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .clipToBounds()
                ) {
                    SubcomposeLayout(
                        modifier = Modifier.fillMaxSize()
                    ) { constraints ->
                        val topBarPlaceables = subcompose("topBar") {
                            // Collapsible top chrome overlay (slides off via GPU layer without shifting feed content)
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (showTopBarActual) {
                                    GlassSurface(
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                        border = null,
                                        containerColor = MaterialTheme.colorScheme.background
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            RestorationBanner(isOffline)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(TOP_BAR_HEIGHT)
                                            ) {
                                                PlayTubeTopAppBar(
                                                    isIncognitoMode = isIncognitoMode,
                                                    currentRoute = currentRoute,
                                                    navController = navController,
                                                    mainViewModel = mainViewModel,
                                                    updateViewModel = updateViewModel
                                                )
                                            }
                                            if (showActionTabs) {
                                                val isInitialHomeLoading by remember(homeViewModel) {
                                                    homeViewModel.uiState
                                                        .map { homeState ->
                                                            val allFeed = homeState.categoryFeeds["all"]
                                                            if (allFeed != null) {
                                                                allFeed.isLoading && allFeed.videos.isEmpty()
                                                            } else {
                                                                homeState.isTrendingLoading && homeState.trendingVideos.isEmpty()
                                                            }
                                                        }
                                                        .distinctUntilChanged()
                                                }.collectAsStateWithLifecycle(initialValue = true)

                                                val showActionTabsSkeleton =
                                                    currentScreen is Destination.Home &&
                                                        actionTabsPagerState.currentPage == ACTION_TAB_HOME_INDEX &&
                                                        isInitialHomeLoading

                                                if (showActionTabsSkeleton) {
                                                    ActionTabsSkeleton()
                                                } else {
                                                    PlayTubeActionTabs(
                                                        pagerState = actionTabsPagerState,
                                                        activeOverflowCategoryKey = if (showMoreCategoryFeed) activeOverflowCategory else null,
                                                        onTabSelected = { index ->
                                                            homeViewModel.stopInlinePlayback()
                                                            if (currentScreen is Destination.Subscriptions) {
                                                                navController.navigate(Destination.Home) {
                                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                                        saveState = true
                                                                    }
                                                                    launchSingleTop = true
                                                                    restoreState = true
                                                                }
                                                            }
                                                            if (index == ACTION_TAB_MORE_INDEX &&
                                                                actionTabsPagerState.currentPage == ACTION_TAB_MORE_INDEX &&
                                                                showMoreCategoryFeed
                                                            ) {
                                                                showMoreCategoryFeed = false
                                                            } else {
                                                                actionTabsScope.launch {
                                                                    actionTabsPagerState.animateScrollToPage(index)
                                                                }
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }

                        val topBarHeightPx = topBarPlaceables.maxOfOrNull { it.height } ?: 0
                        val hasTopBar = showTopBarActual && topBarHeightPx > 0
                        val effectiveStatusBarHeight = if (hasTopBar) statusBarHeightPx else 0
                        val staticTopChromeHeightDp = if (hasTopBar) topBarHeightPx.toDp() else 0.dp

                        val statusBarScrimPlaceables = subcompose("statusBarScrim") {
                            // Status bar mask so sliding top chrome cleanly tucks beneath system status icons
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                            )
                        }.map {
                            it.measure(
                                constraints.copy(
                                    minHeight = effectiveStatusBarHeight,
                                    maxHeight = effectiveStatusBarHeight
                                )
                            )
                        }

                        val contentHeight = (constraints.maxHeight - effectiveStatusBarHeight).coerceAtLeast(0)
                        val contentPlaceables = subcompose("content") {
                            // Main screen content stays fixed in height & position; screens consume LocalTopChromeHeight as list contentPadding
                            CompositionLocalProvider(LocalTopChromeHeight provides staticTopChromeHeightDp) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    NavGraph(
                                        navController = navController,
                                        startDestination = startDestination,
                                        actionTabsPagerState = actionTabsPagerState,
                                        activeOverflowCategory = activeOverflowCategory,
                                        showMoreCategoryFeed = showMoreCategoryFeed,
                                        onOverflowCategorySelected = { category ->
                                            activeOverflowCategory = category
                                            showMoreCategoryFeed = true
                                            homeViewModel.selectCategory(category)
                                        },
                                        onShowMoreOptions = {
                                            showMoreCategoryFeed = false
                                        },
                                        onBarsVisibilityChange = { mainViewModel.setBarsVisibility(it) }
                                    )
                                }
                            }
                        }.map {
                            it.measure(
                                constraints.copy(
                                    minHeight = contentHeight,
                                    maxHeight = contentHeight
                                )
                            )
                        }

                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val progress = barsVisibilityProgressState.value
                            contentPlaceables.forEach { it.placeRelative(0, effectiveStatusBarHeight) }
                            if (hasTopBar && progress > 0.001f) {
                                topBarPlaceables.forEach {
                                    it.placeRelativeWithLayer(0, effectiveStatusBarHeight) {
                                        translationY = -topBarHeightPx * (1f - progress)
                                    }
                                }
                            }
                            if (effectiveStatusBarHeight > 0) {
                                statusBarScrimPlaceables.forEach { it.placeRelative(0, 0) }
                            }
                        }
                    }

                    // Independent bottom navigation bar layer: slides straight down off-screen at full opacity without pushing content
                    if (showBars) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = size.height * (1f - barsVisibilityProgressState.value)
                                }
                        ) {
                            GlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RectangleShape,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                border = null,
                                containerColor = MaterialTheme.colorScheme.background
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .navigationBarsPadding()
                                            .height(MainActivity.BOTTOM_BAR_HEIGHT)
                                    ) {
                                        PlayTubeBottomBar(
                                            navController = navController,
                                            isInteractive = uiState.isBarsVisible,
                                            onHomeReselected = {
                                                if (actionTabsPagerState.currentPage != ACTION_TAB_HOME_INDEX) {
                                                    homeViewModel.stopInlinePlayback()
                                                    actionTabsScope.launch {
                                                        actionTabsPagerState.animateScrollToPage(ACTION_TAB_HOME_INDEX)
                                                    }
                                                }
                                            },
                                            onShortsReselected = { shortsViewModel.refreshFeed() }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isShortsRoute || isExpanded) {
                    BarAnimatedOverlaySlot {
                        PlayerOverlay(
                            isExpanded = isExpanded,
                            currentVideo = currentVideo,
                            bottomBarHeight = if (showBars) BOTTOM_BAR_HEIGHT * barsVisibilityProgressState.value else 0.dp,
                            isIncognito = isIncognitoMode,
                            viewModel = playerViewModel,
                            navController = navController,
                            onClose = { miniPlayerManager.close { playerViewModel.stopPlayback() } },
                            onMaximize = { playerViewModel.expandFromMiniPlayer() },
                            onMinimize = { currentVideo?.let { miniPlayerManager.minimize(it) } },
                            onChannelClick = { url ->
                                currentVideo?.let { miniPlayerManager.minimize(it) }
                                navController.navigate(Destination.Channel(url))
                            },
                            onVideoClick = { playerViewModel.loadVideo(it) },
                            onAddToPlaylistClick = { mainViewModel.showPlaylistSelection(it) }
                        )
                    }
                }

                val isVideoPlayerActive = playerVisibility != com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Hidden

                // Video/Audio Handoff Sync:
                // 1. Whenever the video player is active (Expanded OR Minimized), suspend audio UI so
                //    the Music mini-bar disappears completely with zero overlap.
                // 2. When the user closes the video player and enters (or is in) the Music section,
                //    cleanly restore the Music mini-bar there.
                LaunchedEffect(playerVisibility) {
                    if (playerVisibility != com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Hidden) {
                        musicPlaybackManager.suspendForVideoMode()
                    }
                }
                LaunchedEffect(currentScreen, playerVisibility) {
                    if (currentScreen is Destination.Music &&
                        playerVisibility == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Hidden
                    ) {
                        musicPlaybackManager.restoreFromVideoMode()
                    }
                }

                BarAnimatedOverlaySlot {
                    MusicPlayerOverlay(
                        playbackManager = musicPlaybackManager,
                        downloadManager = musicDownloadManager,
                        musicRepository = musicRepository,
                        bottomBarHeight = if (showBars) BOTTOM_BAR_HEIGHT * barsVisibilityProgressState.value else 0.dp,
                        isVideoPlayerActive = isVideoPlayerActive,
                        navController = navController,
                        onWatchVideo = { videoId ->
                            musicPlaybackManager.suspendForVideoMode()
                            playerViewModel.loadVideo(
                                VideoItem(
                                    id = videoId,
                                    title = "Loading...",
                                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    uploaderName = "",
                                    uploaderUrl = null,
                                    viewCount = 0L,
                                    uploadDate = null,
                                    duration = 0L,
                                    isShort = false
                                )
                            )
                        }
                    )
                }

                // Global Offline Notification (stays visible until reconnected or dismissed; hidden on Downloads & Player)
                var offlineBannerDismissed by remember { mutableStateOf(false) }
                LaunchedEffect(isOffline) {
                    if (!isOffline) offlineBannerDismissed = false
                }
                val isPlayerExpanded = playerVisibility == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Expanded
                val showOfflineBanner = isOffline && !offlineBannerDismissed && !isPlayerExpanded && currentScreen !is Destination.Downloads

                val isMiniPlayerActive = playerVisibility == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Minimized
                BarAnimatedOverlaySlot {
                    Box(modifier = Modifier.fillMaxSize().zIndex(200f)) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    bottom = if (showBars) {
                                        (BOTTOM_BAR_HEIGHT * barsVisibilityProgressState.value) + 20.dp
                                    } else {
                                        16.dp
                                    }
                                )
                                .then(if (isMiniPlayerActive) Modifier.padding(bottom = 80.dp) else Modifier)
                                .navigationBarsPadding(),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            OfflineBottomBanner(
                                visible = showOfflineBanner,
                                onNavigateToDownloads = {
                                    navController.navigate(Destination.Downloads) { launchSingleTop = true }
                                },
                                onDismiss = { offlineBannerDismissed = true }
                            )
                        }
                    }
                }

                // Global Offline Dialog
                val showOfflineDialog by mainViewModel.showOfflineDialog.collectAsStateWithLifecycle()
                if (showOfflineDialog) {
                    AlertDialog(
                        onDismissRequest = { mainViewModel.dismissOfflineDialog() },
                        icon = { Icon(Icons.Default.WifiOff, null) },
                        title = { Text(stringResource(R.string.no_internet)) },
                        text = { Text(stringResource(R.string.offline_dialog_text)) },
                        confirmButton = {
                            Button(onClick = { 
                                mainViewModel.dismissOfflineDialog()
                                navController.navigate(Destination.Downloads) { launchSingleTop = true }
                            }) { Text(stringResource(R.string.go_to_downloads)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { mainViewModel.dismissOfflineDialog() }) { Text(stringResource(R.string.close)) }
                        }
                    )
                }

                // Home Screen App Update Popup
                val shouldShowUpdatePopup by updateViewModel.shouldShowUpdatePopup.collectAsStateWithLifecycle()
                val updateInfo by updateViewModel.updateInfo.collectAsStateWithLifecycle()
                if (currentScreen is Destination.Home && shouldShowUpdatePopup && !showOfflineDialog) {
                    com.arslandaim.playtube.ui.components.main.UpdateAvailableDialog(
                        updateInfo = updateInfo,
                        onDownloadClick = {
                            updateViewModel.dismissUpdatePopup()
                            if (updateInfo.updateUrl.isNotBlank()) {
                                runCatching {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateInfo.updateUrl)))
                                }
                            }
                        },
                        onDismiss = { updateViewModel.dismissUpdatePopup() }
                    )
                }

                // Global Playlist Selection Sheet
                val playlistSelectionState by mainViewModel.playlistSelectionState.collectAsStateWithLifecycle()
                val localPlaylists by mainViewModel.localPlaylists.collectAsStateWithLifecycle()
                
                if (playlistSelectionState.isVisible) {
                    var showCreateDialog by remember { mutableStateOf(false) }
                    
                    com.arslandaim.playtube.ui.components.AddToPlaylistSheet(
                        playlists = localPlaylists,
                        playlistsWithVideo = playlistSelectionState.playlistsWithVideo,
                        onDismiss = { mainViewModel.hidePlaylistSelection() },
                        onPlaylistSelected = { playlist ->
                            playlistSelectionState.video?.let { video ->
                                mainViewModel.addVideoToPlaylist(playlist.id, video)
                            }
                        },
                        onCreateNewPlaylist = { showCreateDialog = true }
                    )

                    if (showCreateDialog) {
                        var name by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showCreateDialog = false },
                            title = { Text(stringResource(R.string.create_new_playlist)) },
                            text = {
                                TextField(
                                    value = name,
                                    onValueChange = { name = it },
                                    placeholder = { Text(stringResource(R.string.playlist_name)) },
                                    singleLine = true
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        if (name.isNotBlank()) mainViewModel.createLocalPlaylist(name)
                                        showCreateDialog = false
                                    }
                                ) { Text(stringResource(R.string.create)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { showCreateDialog = false }) { Text(stringResource(R.string.cancel)) }
                            }
                        )
                    }
                }
                }
            }
        }
    }

    fun updatePipParams(surfaceBounds: android.graphics.Rect? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val videoSize = playerViewModel.player.videoSize
            val rational = if (videoSize.width > 0 && videoSize.height > 0) {
                val aspect = videoSize.width.toFloat() / videoSize.height.toFloat()
                val clampedAspect = aspect.coerceIn(100f / 239f, 239f / 100f)
                Rational((clampedAspect * 1000).toInt(), 1000)
            } else {
                Rational(16, 9)
            }

            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(rational)

            if (surfaceBounds != null && !surfaceBounds.isEmpty) {
                builder.setSourceRectHint(surfaceBounds)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val isPipEnabled = mainViewModel.isPipEnabled.value
                val isPlaying = playerViewModel.player.isPlaying
                val isExpanded = miniPlayerManager.visibilityState.value == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Expanded
                builder.setAutoEnterEnabled(isPipEnabled && isPlaying && isExpanded)
                builder.setSeamlessResizeEnabled(true)
            }

            setPictureInPictureParams(builder.build())
        } catch (e: Exception) {
            PTLog.w("MainActivity", "Failed to set PictureInPictureParams: ${e.message}")
        }
    }

    override fun onResume() {
        super.onResume()
        inlineFeedPlayerManager.setAppInForeground(true)
    }

    override fun onPause() {
        super.onPause()
        inlineFeedPlayerManager.setAppInForeground(false)
        val isInPictureInPictureMode = isInPictureInPictureMode
        val allowBackgroundPlayback = shouldAllowBackgroundPlayback(
            isBackgroundPlaySettingEnabled = mainViewModel.isBackgroundPlayEnabled.value,
            isAudioOnlyMode = playerViewModel.isAudioOnlyMode.value
        )
        if (!isInPictureInPictureMode && !isChangingConfigurations && !allowBackgroundPlayback) {
            playerViewModel.player.pause()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            inlineFeedPlayerManager.setAppInForeground(false)
            inlineFeedPlayerManager.releasePlayer()
        }
        if (isFinishing) {
            playerViewModel.player.stop()
            playerViewModel.player.clearMediaItems()
            miniPlayerManager.clear()
            stopService(Intent(this, PlaybackService::class.java))
            musicPlaybackManager.stopAndDismiss()
            stopService(Intent(this, MusicPlaybackService::class.java))
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        mainViewModel.setPipMode(isInPictureInPictureMode)
        if (!isInPictureInPictureMode && lifecycle.currentState == androidx.lifecycle.Lifecycle.State.CREATED) {
            playerViewModel.player.pause()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val isExpanded = miniPlayerManager.visibilityState.value == com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Expanded
            if (mainViewModel.isPipEnabled.value && playerViewModel.player.isPlaying && isExpanded) {
                updatePipParams()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try {
                        val videoSize = playerViewModel.player.videoSize
                        val rational = if (videoSize.width > 0 && videoSize.height > 0) {
                            val aspect = videoSize.width.toFloat() / videoSize.height.toFloat()
                            val clampedAspect = aspect.coerceIn(100f / 239f, 239f / 100f)
                            Rational((clampedAspect * 1000).toInt(), 1000)
                        } else Rational(16, 9)
                        enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(rational).build())
                    } catch (e: Exception) {
                        PTLog.w("MainActivity", "Failed to enter PiP: ${e.message}")
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink.value = intent
    }

    private fun handleDeepLink(intent: Intent, navController: NavHostController) {
        if (intent.getBooleanExtra(MusicPlaybackService.EXTRA_OPEN_MUSIC_PLAYER, false)) {
            intent.removeExtra(MusicPlaybackService.EXTRA_OPEN_MUSIC_PLAYER)
            if (miniPlayerManager.visibilityState.value != com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility.Hidden) {
                miniPlayerManager.close { playerViewModel.stopPlayback() }
            }
            musicPlaybackManager.restoreFromVideoMode()
            musicPlaybackManager.expandPlayer()
            return
        }

        if (intent.getBooleanExtra("OPEN_PLAYER", false)) {
            playerViewModel.expandFromMiniPlayer()
            intent.removeExtra("OPEN_PLAYER")
        }

        if (intent.getBooleanExtra(com.arslandaim.playtube.utils.Constants.EXTRA_OPEN_UPDATE_DIALOG, false)) {
            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_OPEN_UPDATE_DIALOG)
            updateViewModel.openUpdateDialogFromNotification()
            navController.navigate(Destination.Home) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            return
        }

        val notifVideoId = intent.getStringExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_ID)
        if (!notifVideoId.isNullOrBlank()) {
            val title = intent.getStringExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_TITLE) ?: "Loading..."
            val thumbnail = intent.getStringExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_THUMBNAIL) ?: ""
            val uploader = intent.getStringExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_UPLOADER) ?: ""
            val uploaderUrl = intent.getStringExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_UPLOADER_URL)
            val isShort = intent.getBooleanExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_IS_SHORT, false)

            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_ID)
            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_TITLE)
            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_THUMBNAIL)
            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_UPLOADER)
            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_VIDEO_UPLOADER_URL)
            intent.removeExtra(com.arslandaim.playtube.utils.Constants.EXTRA_NOTIFICATION_IS_SHORT)

            if (isShort) {
                navController.navigate(Destination.Shorts(initialVideoId = notifVideoId)) {
                    launchSingleTop = true
                }
            } else {
                playerViewModel.loadVideo(
                    VideoItem(
                        id = notifVideoId,
                        title = title,
                        thumbnailUrl = thumbnail,
                        uploaderName = uploader,
                        uploaderUrl = uploaderUrl,
                        viewCount = 0L,
                        uploadDate = null,
                        duration = 0L,
                        isShort = false
                    )
                )
            }
            return
        }

        val data: Uri = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        val url = data.toString()
        val searchQuery = data.getQueryParameter("search_query") ?: data.getQueryParameter("q")
        when (val target = resolveDeepLinkTarget(url, searchQuery)) {
            is DeepLinkTarget.Playlist -> {
                navController.navigate(Destination.Playlist(target.playlistId)) { launchSingleTop = true }
            }
            is DeepLinkTarget.Channel -> {
                navController.navigate(Destination.Channel(target.channelUrl)) { launchSingleTop = true }
            }
            is DeepLinkTarget.Search -> {
                navController.navigate(Destination.Search(target.query)) { launchSingleTop = true }
            }
            is DeepLinkTarget.Short -> {
                navController.navigate(Destination.Shorts(initialVideoId = target.videoId)) {
                    launchSingleTop = true
                }
            }
            is DeepLinkTarget.Video -> {
                playerViewModel.loadVideo(
                    video = VideoItem(
                        id = target.videoId,
                        title = "Loading...",
                        thumbnailUrl = "",
                        uploaderName = "",
                        uploaderUrl = null,
                        viewCount = 0,
                        uploadDate = null,
                        duration = 0,
                        isShort = false
                    ),
                    playlistId = target.playlistId
                )
            }
            null -> Unit
        }
        intent.action = null
    }
}

@Composable
private fun BarAnimatedOverlaySlot(content: @Composable () -> Unit) {
    content()
}

private data class BottomNavTab(
    val destination: Destination,
    val selectedIcon: ImageVector?,
    val unselectedIcon: ImageVector?,
    val labelRes: Int
)

@Composable
fun PlayTubeBottomBar(
    navController: androidx.navigation.NavHostController,
    isInteractive: Boolean = true,
    onHomeReselected: () -> Unit = {},
    onShortsReselected: () -> Unit = {}
) {
    val shortsOutlined = androidx.compose.ui.res.painterResource(R.drawable.ic_shorts)
    val shortsFilled = androidx.compose.ui.res.painterResource(R.drawable.ic_shorts_filled)
    val haptic = LocalHapticFeedback.current

    val items = remember {
        listOf(
            BottomNavTab(Destination.Home, Icons.Rounded.Home, Icons.Outlined.Home, R.string.tab_home),
            BottomNavTab(Destination.Shorts(), null, null, R.string.shorts),
            BottomNavTab(Destination.Music, Icons.Rounded.MusicNote, Icons.Outlined.MusicNote, R.string.nav_music),
            BottomNavTab(Destination.Search(""), Icons.Rounded.Search, Icons.Outlined.Search, R.string.search),
            BottomNavTab(Destination.Library, Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary, R.string.library)
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isOnSubscriptions = currentDestination?.hierarchy?.any {
        it.route?.contains(Destination.Subscriptions.routeRoot, ignoreCase = true) == true
    } == true

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { tab ->
            val destination = tab.destination
            val label = stringResource(tab.labelRes)
            val isRouteMatch = currentDestination?.hierarchy?.any {
                it.route?.contains(destination.routeRoot, ignoreCase = true) == true
            } == true
            val isSelected = isRouteMatch || (destination is Destination.Home && isOnSubscriptions)

            val contentColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                },
                animationSpec = tween(durationMillis = 180),
                label = "BottomNavColor"
            )
            val indicatorColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                } else {
                    Color.Transparent
                },
                animationSpec = tween(durationMillis = 200),
                label = "BottomNavIndicator"
            )
            val indicatorScaleX by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0.75f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "BottomNavIndicatorScale"
            )
            val iconScale by animateFloatAsState(
                targetValue = if (isSelected) 1.06f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "BottomNavIconScale"
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(
                        selected = isSelected,
                        enabled = isInteractive,
                        role = Role.Tab,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!isRouteMatch) {
                                navController.navigate(destination) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            } else if (destination is Destination.Home) {
                                onHomeReselected()
                            } else if (destination is Destination.Shorts) {
                                onShortsReselected()
                            }
                        }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(30.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { scaleX = indicatorScaleX }
                            .clip(CircleShape)
                            .background(indicatorColor)
                    )

                    val iconModifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }

                    val vectorIcon = if (isSelected) tab.selectedIcon else tab.unselectedIcon
                    if (vectorIcon != null) {
                        Icon(
                            imageVector = vectorIcon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = iconModifier
                        )
                    } else {
                        Icon(
                            painter = if (isSelected) shortsFilled else shortsOutlined,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = iconModifier
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.1.sp
                    ),
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
