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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.services.PlaybackService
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
import com.arslandaim.playtube.ui.screens.settings.UpdateViewModel
import com.arslandaim.playtube.ui.theme.IncognitoPurple
import com.arslandaim.playtube.ui.theme.PlayTubeTheme
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    companion object {
        val TOP_BAR_HEIGHT = 56.dp
        val BOTTOM_BAR_HEIGHT = 52.dp
    }

    @Inject lateinit var connectivityObserver: ConnectivityObserver
    @Inject lateinit var miniPlayerManager: MiniPlayerManager
    @Inject lateinit var shortsRepository: com.arslandaim.playtube.domain.repository.ShortsRepository
    @Inject lateinit var inlineFeedPlayerManager: com.arslandaim.playtube.ui.screens.home.InlineFeedPlayerManager
    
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

        // Local Network Protection check (Android 16+ / API 36+)
        if (Build.VERSION.SDK_INT >= 36) {
            val permission = if (Build.VERSION.SDK_INT >= 37) {
                "android.permission.ACCESS_LOCAL_NETWORK"
            } else {
                Manifest.permission.NEARBY_WIFI_DEVICES
            }

            try {
                if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                    // Only request if not previously denied in this session or check rationale
                    if (shouldShowRequestPermissionRationale(permission)) {
                        PTLog.d("MainActivity", "Local Network permission rationale needed.")
                        // For simplicity in startup, we just launch, but a dialog would be better
                    }
                    requestPermissionLauncher.launch(permission)
                }
            } catch (e: Exception) {
                PTLog.e("MainActivity", "Failed to request local network permission", e)
            }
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

            PlayTubeTheme(
                darkTheme = darkTheme,
                isDynamicColorEnabled = mainViewModel.isDynamicColorEnabled.collectAsStateWithLifecycle().value,
                appThemeColor = mainViewModel.appThemeColor.collectAsStateWithLifecycle().value,
                isOledTheme = isOled,
                useLightStatusBarIcons = darkTheme || isOled || isShortsRoute,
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
                
                androidx.activity.compose.BackHandler(enabled = isExpanded) {
                    currentVideo?.let { miniPlayerManager.minimize(it) } ?: miniPlayerManager.close()
                }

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

                // Pause main player audio cleanly when user enters the Shorts tab
                LaunchedEffect(isShortsRoute) {
                    if (isShortsRoute && playerViewModel.player.isPlaying) {
                        playerViewModel.player.pause()
                    }
                }

                val showBars by remember(isMainRoute, isOnboarding, uiState.isInPipMode) {
                    derivedStateOf { isMainRoute && !uiState.isInPipMode && !isOnboarding }
                }

                val showTopBarActual by remember(showBars, currentScreen) {
                    derivedStateOf {
                        showBars && currentScreen !is Destination.Search && currentScreen !is Destination.Shorts
                    }
                }

                val showActionTabs by remember(showTopBarActual, currentScreen) {
                    derivedStateOf {
                        showTopBarActual && (currentScreen is Destination.Home || currentScreen is Destination.Subscriptions)
                    }
                }
                
                val barsVisibilityProgress by animateFloatAsState(
                    targetValue = if (showBars && uiState.isBarsVisible) 1f else 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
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

                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        if (showTopBarActual) {
                            val barsProgress = barsVisibilityProgress
                            var heightPx by remember { mutableFloatStateOf(0f) }
                            
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { heightPx = it.height.toFloat() }
                                    .graphicsLayer {
                                        translationY = -heightPx * (1f - barsProgress)
                                        alpha = barsProgress
                                    }
                            ) {
                                GlassSurface(
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    border = null,
                                    containerColor = MaterialTheme.colorScheme.background
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                                        RestorationBanner(isOffline)
                                        if (uiState.isBarsVisible || barsProgress > 0f) {
                                            Box(modifier = Modifier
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
                    }
                ) { innerPadding ->
                    val barsProgress = barsVisibilityProgress
                    val topPadding = innerPadding.calculateTopPadding()
                    val density = LocalDensity.current
                    val statusBarHeightPx = WindowInsets.statusBars.getTop(density).toFloat()

                    Box(modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topPadding, bottom = innerPadding.calculateBottomPadding())
                        .graphicsLayer {
                            val topPaddingPx = topPadding.toPx()
                            if (topPaddingPx > 0) {
                                translationY = -(topPaddingPx - statusBarHeightPx) * (1f - barsProgress)
                            }
                        }
                    ) {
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

                        if (showBars || barsVisibilityProgress > 0f) {
                            var bottomBarHeightPx by remember { mutableFloatStateOf(0f) }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .onSizeChanged { bottomBarHeightPx = it.height.toFloat() }
                                    .graphicsLayer {
                                        translationY = if (bottomBarHeightPx > 0f) {
                                            bottomBarHeightPx * (1f - barsVisibilityProgress)
                                        } else {
                                            150.dp.toPx() * (1f - barsVisibilityProgress)
                                        }
                                        alpha = barsVisibilityProgress
                                    }
                            ) {
                                GlassSurface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = androidx.compose.ui.graphics.RectangleShape,
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    border = null,
                                    containerColor = MaterialTheme.colorScheme.background
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .navigationBarsPadding()
                                            .height(MainActivity.BOTTOM_BAR_HEIGHT)
                                    ) {
                                        PlayTubeBottomBar(
                                            navController = navController,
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
                    PlayerOverlay(
                        isExpanded = isExpanded,
                        currentVideo = currentVideo,
                        bottomBarHeight = if (showBars) BOTTOM_BAR_HEIGHT * barsVisibilityProgress else 0.dp,
                        isIncognito = isIncognitoMode,
                        viewModel = playerViewModel,
                        navController = navController,
                        onClose = { miniPlayerManager.close { playerViewModel.stopPlayback() } },
                        onMaximize = { miniPlayerManager.maximize() },
                        onMinimize = { currentVideo?.let { miniPlayerManager.minimize(it) } },
                        onChannelClick = { url ->
                            currentVideo?.let { miniPlayerManager.minimize(it) }
                            navController.navigate(Destination.Channel(url))
                        },
                        onVideoClick = { playerViewModel.loadVideo(it) },
                        onAddToPlaylistClick = { mainViewModel.showPlaylistSelection(it) },
                        content = {}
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
                Box(modifier = Modifier.fillMaxSize().zIndex(200f)) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (showBars) BOTTOM_BAR_HEIGHT + 24.dp else 16.dp)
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
        val isBackgroundPlayEnabled = mainViewModel.isBackgroundPlayEnabled.value
        if (!isInPictureInPictureMode && !isChangingConfigurations && !isBackgroundPlayEnabled) {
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
            if (mainViewModel.isPipEnabled.value && playerViewModel.player.isPlaying) {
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
        if (intent.getBooleanExtra("OPEN_PLAYER", false)) {
            miniPlayerManager.maximize()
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
        val videoId = com.arslandaim.playtube.utils.VideoUtils.extractVideoId(url)
        val playlistId = com.arslandaim.playtube.utils.VideoUtils.extractPlaylistId(url)
        when {
            url.contains("/playlist?list=") || url.contains("&list=") -> {
                if (playlistId.isNotBlank()) navController.navigate(Destination.Playlist(playlistId)) { launchSingleTop = true }
            }
            url.contains("/channel/") || url.contains("/c/") || url.contains("/user/") || url.contains("/@") -> {
                navController.navigate(Destination.Channel(url)) { launchSingleTop = true }
            }
            url.contains("/results?search_query=") || url.contains("/results?q=") -> {
                val query = data.getQueryParameter("search_query") ?: data.getQueryParameter("q")
                if (!query.isNullOrBlank()) navController.navigate(Destination.Search(query)) { launchSingleTop = true }
            }
            url.contains("/shorts/") && videoId.isNotBlank() -> {
                navController.navigate(Destination.Shorts(initialVideoId = videoId)) {
                    launchSingleTop = true
                }
            }
            videoId.isNotBlank() -> playerViewModel.loadVideo(VideoItem(id = videoId, title = "Loading...", thumbnailUrl = "", uploaderName = "", uploaderUrl = null, viewCount = 0, uploadDate = null, duration = 0, isShort = false))
        }
        intent.action = null
    }
}

@Composable
fun PlayTubeBottomBar(
    navController: androidx.navigation.NavHostController,
    onHomeReselected: () -> Unit = {},
    onShortsReselected: () -> Unit = {}
) {
    val shortsOutlined = androidx.compose.ui.res.painterResource(R.drawable.ic_shorts)
    val shortsFilled = androidx.compose.ui.res.painterResource(R.drawable.ic_shorts_filled)

    val items: List<Triple<Destination, androidx.compose.ui.graphics.vector.ImageVector?, String>> = listOf(
        Triple(Destination.Home, Icons.Default.Home, stringResource(R.string.tab_home)),
        Triple(Destination.Shorts(), null, stringResource(R.string.shorts)),
        Triple(Destination.Search(""), Icons.Default.Search, stringResource(R.string.search)),
        Triple(Destination.Library, Icons.Default.LibraryMusic, stringResource(R.string.library))
    )
    
    NavigationBar(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        windowInsets = WindowInsets(0, 0, 0, 0)
    ) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination
        val isOnSubscriptions = currentDestination?.hierarchy?.any {
            it.route?.contains(Destination.Subscriptions.routeRoot, ignoreCase = true) == true
        } == true
        
        items.forEach { (destination, icon, label) ->
            val isRouteMatch = currentDestination?.hierarchy?.any { 
                it.route?.contains(destination.routeRoot, ignoreCase = true) == true 
            } == true
            val isSelected = isRouteMatch || (destination is Destination.Home && isOnSubscriptions)
            
            NavigationBarItem(
                icon = {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            painter = if (isSelected) shortsFilled else shortsOutlined,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                label = { 
                    Text(
                        text = label, 
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    ) 
                },
                selected = isSelected,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    indicatorColor = Color.Transparent
                ),
                onClick = {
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
            )
        }
    }
}
