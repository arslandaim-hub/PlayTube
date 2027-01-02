/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.arslandaim.playtube.MainActivity
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity
import com.arslandaim.playtube.domain.model.music.MusicCollectionItem
import com.arslandaim.playtube.domain.model.music.MusicCollectionType
import com.arslandaim.playtube.domain.model.music.MusicMoodChip
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
import com.arslandaim.playtube.domain.model.music.MusicSearchResult
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.ui.theme.DisplayCapabilityUtils
import com.arslandaim.playtube.ui.theme.LocalIsAmoledDisplay
import com.arslandaim.playtube.ui.theme.LocalIsDarkTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    onWatchVideo: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MusicViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val activeTab by viewModel.activeTab.collectAsState()
    val selectedMood by viewModel.selectedMood.collectAsState()
    val homeShelves by viewModel.homeShelves.collectAsState()
    val isHomeLoading by viewModel.isHomeLoading.collectAsState()
    val isHomeRefreshing by viewModel.isHomeRefreshing.collectAsState()
    val homeError by viewModel.homeError.collectAsState()

    val exploreShelves by viewModel.exploreShelves.collectAsState()
    val isExploreLoading by viewModel.isExploreLoading.collectAsState()
    val exploreError by viewModel.exploreError.collectAsState()

    val isSearchOpen by viewModel.isSearchOpen.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchFilter by viewModel.searchFilter.collectAsState()
    val searchSuggestions by viewModel.searchSuggestions.collectAsState()
    val searchHistory by viewModel.searchHistory.collectAsState()
    val searchResult by viewModel.searchResult.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    val searchError by viewModel.searchError.collectAsState()

    val likedTracks by viewModel.likedTracks.collectAsState()
    val likedVideoIds by viewModel.likedVideoIds.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val completedDownloads by viewModel.completedDownloads.collectAsState()
    val downloadsByVideoId by viewModel.downloadsByVideoId.collectAsState()
    val recentHistory by viewModel.recentHistory.collectAsState()

    val isSettingsOpen by viewModel.isSettingsOpen.collectAsState()
    val streamingQuality by viewModel.streamingQuality.collectAsState()
    val downloadQuality by viewModel.downloadQuality.collectAsState()
    val wifiOnlyDownloads by viewModel.wifiOnlyDownloads.collectAsState()
    val autoplayEnabled by viewModel.autoplayEnabled.collectAsState()
    val skipSilenceEnabled by viewModel.skipSilenceEnabled.collectAsState()
    val loudnessNormalizationEnabled by viewModel.loudnessNormalizationEnabled.collectAsState()
    val musicHistoryPaused by viewModel.musicHistoryPaused.collectAsState()
    val amoledDynamicColorEnabled by viewModel.amoledDynamicColorEnabled.collectAsState()
    val audioCacheSizeBytes by viewModel.audioCacheSizeBytes.collectAsState()
    val downloadedStorageBytes by viewModel.downloadedStorageBytes.collectAsState()
    val backupProgress by viewModel.backupProgress.collectAsState()

    val activeDetail by viewModel.activeDetail.collectAsState()
    val currentTrack by viewModel.playbackManager.queueManager.currentTrack.collectAsState()
    val isMiniPlayerVisible by viewModel.playbackManager.isMiniPlayerVisible.collectAsState()
    val isPlayerExpanded by viewModel.playbackManager.isPlayerExpanded.collectAsState()
    val isSuspendedForVideoMode by viewModel.playbackManager.isSuspendedForVideoMode.collectAsState()
    val isEffectiveMiniBarVisible = isMiniPlayerVisible && !isSuspendedForVideoMode

    var optionsTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var optionsLocalPlaylistId by remember { mutableStateOf<Long?>(null) }
    var saveToPlaylistTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var pendingTrackForNewPlaylist by remember { mutableStateOf<MusicTrack?>(null) }
    var pendingConfirmation by remember { mutableStateOf<MusicPendingConfirmation?>(null) }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    BackHandler(enabled = !isPlayerExpanded && (activeDetail != null || isSettingsOpen || isSearchOpen)) {
        when {
            activeDetail != null -> viewModel.navigateBackDetail()
            isSettingsOpen -> viewModel.closeSettings()
            isSearchOpen -> viewModel.closeSearch()
        }
    }

    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomContentPadding = navBarBottomPadding + MainActivity.BOTTOM_BAR_HEIGHT +
        if (isEffectiveMiniBarVisible) 92.dp else 24.dp
    val isDark = LocalIsDarkTheme.current
    val isAmoledDisplay = LocalIsAmoledDisplay.current
    val effectiveAmoled = isAmoledDisplay && amoledDynamicColorEnabled
    val baseBackground = MaterialTheme.colorScheme.background
    val appPrimary = MaterialTheme.colorScheme.primary

    // Hardware-gated + user-toggleable AMOLED ambient header: pure theme background on non-AMOLED panels
    val ambientTopColor = remember(selectedMood?.id, activeTab, isDark, effectiveAmoled, baseBackground, appPrimary) {
        val moodTint = when (selectedMood?.id) {
            "workout", "energize", "party" -> Color(0xFFB71C1C)
            "relax", "sleep" -> Color(0xFF0D47A1)
            "focus" -> Color(0xFF004D40)
            "feel_good" -> Color(0xFFE65100)
            "romance" -> Color(0xFF880E4F)
            "sad" -> Color(0xFF283593)
            else -> appPrimary
        }
        DisplayCapabilityUtils.resolveAmbientHeaderColor(
            baseBackground = baseBackground,
            tintColor = moodTint,
            isDarkTheme = isDark,
            supportsAmoledDynamicColor = effectiveAmoled
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = baseBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        val containerBackgroundModifier = if (effectiveAmoled && ambientTopColor != baseBackground) {
            Modifier.background(
                Brush.verticalGradient(
                    0f to ambientTopColor,
                    0.26f to baseBackground,
                    1f to baseBackground
                )
            )
        } else {
            Modifier.background(baseBackground)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(containerBackgroundModifier)
        ) {
            when {
                activeDetail != null -> {
                    val detail = activeDetail!!
                    MusicCollectionDetailView(
                        detail = detail,
                        activeVideoId = currentTrack?.videoId,
                        downloadsByVideoId = downloadsByVideoId,
                        bottomPadding = bottomContentPadding,
                        onBack = { viewModel.navigateBackDetail() },
                        onPlayAll = { viewModel.playCollection(detail.tracks, shuffle = false) },
                        onShuffleAll = { viewModel.playCollection(detail.tracks, shuffle = true) },
                        onSaveCollection = { viewModel.saveActiveCollectionToLibrary() },
                        onDownloadAll = { viewModel.downloadTracks(detail.tracks) },
                        onShare = {
                            shareMusicUrl(
                                context,
                                title = detail.title,
                                url = detail.tracks.firstOrNull()?.let { "https://music.youtube.com/watch?v=${it.videoId}" }
                                    ?: "https://music.youtube.com"
                            )
                        },
                        onDeletePlaylist = detail.localPlaylistId?.let { id ->
                            {
                                pendingConfirmation = MusicPendingConfirmation.DeletePlaylist(
                                    playlistId = id,
                                    title = detail.title
                                )
                            }
                        },
                        onClearHistory = if (detail.source is MusicDetailSource.RecentHistory) {
                            { pendingConfirmation = MusicPendingConfirmation.ClearListeningHistory }
                        } else null,
                        onTrackClick = { track ->
                            val idx = detail.tracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
                            viewModel.playTrack(
                                track = track,
                                queue = detail.tracks,
                                startIndex = idx,
                                startRadio = false
                            )
                        },
                        onTrackOptions = { track ->
                            optionsTrack = track
                            optionsLocalPlaylistId = detail.localPlaylistId
                        },
                        onCollectionClick = { viewModel.openCollection(it) }
                    )
                }

                isSearchOpen -> {
                    MusicSearchOverlay(
                        query = searchQuery,
                        filter = searchFilter,
                        suggestions = searchSuggestions,
                        history = searchHistory,
                        result = searchResult,
                        isSearching = isSearching,
                        error = searchError,
                        activeVideoId = currentTrack?.videoId,
                        downloadsByVideoId = downloadsByVideoId,
                        bottomPadding = bottomContentPadding,
                        onBack = { viewModel.closeSearch() },
                        onQueryChange = { viewModel.updateSearchQuery(it) },
                        onSubmit = { viewModel.submitSearch(it) },
                        onSelectFilter = { viewModel.selectSearchFilter(it) },
                        onDeleteHistory = { query ->
                            pendingConfirmation = MusicPendingConfirmation.DeleteSearchQuery(query)
                        },
                        onClearHistory = {
                            pendingConfirmation = MusicPendingConfirmation.ClearSearchHistory
                        },
                        onTrackClick = { track, queue ->
                            viewModel.playTrack(track = track, queue = queue, startRadio = queue.size <= 1)
                        },
                        onStartRadio = { viewModel.startRadio(it) },
                        onTrackOptions = { track ->
                            optionsTrack = track
                            optionsLocalPlaylistId = null
                        },
                        onCollectionClick = { viewModel.openCollection(it) }
                    )
                }

                isSettingsOpen -> {
                    MusicSettingsScreen(
                        streamingQuality = streamingQuality,
                        downloadQuality = downloadQuality,
                        wifiOnlyDownloads = wifiOnlyDownloads,
                        autoplayEnabled = autoplayEnabled,
                        skipSilenceEnabled = skipSilenceEnabled,
                        loudnessNormalizationEnabled = loudnessNormalizationEnabled,
                        musicHistoryPaused = musicHistoryPaused,
                        amoledDynamicColorEnabled = amoledDynamicColorEnabled,
                        audioCacheSizeBytes = audioCacheSizeBytes,
                        downloadedStorageBytes = downloadedStorageBytes,
                        downloadedTrackCount = completedDownloads.size,
                        audioSessionId = viewModel.playbackManager.getAudioSessionId(),
                        backupProgress = backupProgress,
                        bottomPadding = bottomContentPadding,
                        onBack = { viewModel.closeSettings() },
                        onSelectStreamingQuality = { viewModel.setStreamingQuality(it) },
                        onSelectDownloadQuality = { viewModel.setDownloadQuality(it) },
                        onToggleWifiOnlyDownloads = { viewModel.setWifiOnlyDownloads(it) },
                        onToggleAutoplay = { viewModel.setAutoplayEnabled(it) },
                        onToggleSkipSilence = { viewModel.setSkipSilenceEnabled(it) },
                        onToggleLoudnessNormalization = { viewModel.setLoudnessNormalizationEnabled(it) },
                        onToggleMusicHistoryPaused = { viewModel.setMusicHistoryPaused(it) },
                        onToggleAmoledDynamicColor = { viewModel.setAmoledDynamicColorEnabled(it) },
                        onOpenDownloadedSongs = { viewModel.openDownloadedSongs() },
                        onCreateMusicBackup = { uri, includeAudio -> viewModel.createMusicBackup(uri, includeAudio) },
                        onRestoreMusicBackup = { uri -> viewModel.restoreMusicBackup(uri) },
                        onClearAudioCache = { viewModel.clearAudioCache() },
                        onClearMusicHistory = { viewModel.clearHistory() },
                        onClearMusicSearchHistory = { viewModel.clearSearchHistory() },
                        onResetTasteProfile = { viewModel.resetTasteProfile() },
                        onShowMessage = { viewModel.showFeedback(it) }
                    )
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        MusicTopBar(
                            activeTab = activeTab,
                            onSelectTab = { viewModel.selectTab(it) },
                            onOpenSearch = { viewModel.openSearch() },
                            onOpenSettings = { viewModel.openSettings() }
                        )

                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "music_section_tab"
                        ) { tab ->
                            when (tab) {
                                MusicSectionTab.HOME -> {
                                    MusicHomeContent(
                                        moodChips = viewModel.moodChips,
                                        selectedMood = selectedMood,
                                        shelves = homeShelves,
                                        isLoading = isHomeLoading,
                                        isRefreshing = isHomeRefreshing,
                                        error = homeError,
                                        activeVideoId = currentTrack?.videoId,
                                        downloadsByVideoId = downloadsByVideoId,
                                        bottomPadding = bottomContentPadding,
                                        onSelectMood = { viewModel.selectMood(it) },
                                        onRefresh = { viewModel.refreshHome() },
                                        onTrackClick = { track, shelfTracks ->
                                            val isQuickPicks = shelfTracks.size >= 4
                                            viewModel.playTrack(
                                                track = track,
                                                queue = if (isQuickPicks) listOf(track) else shelfTracks,
                                                startIndex = if (isQuickPicks) 0 else shelfTracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0),
                                                startRadio = isQuickPicks
                                            )
                                        },
                                        onPlayAll = { tracks -> viewModel.playCollection(tracks) },
                                        onTrackOptions = { track ->
                                            optionsTrack = track
                                            optionsLocalPlaylistId = null
                                        },
                                        onCollectionClick = { viewModel.openCollection(it) }
                                    )
                                }

                                MusicSectionTab.EXPLORE -> {
                                    MusicExploreContent(
                                        shelves = exploreShelves,
                                        isLoading = isExploreLoading,
                                        error = exploreError,
                                        activeVideoId = currentTrack?.videoId,
                                        downloadsByVideoId = downloadsByVideoId,
                                        bottomPadding = bottomContentPadding,
                                        onRefresh = { viewModel.loadExplore(forceRefresh = true) },
                                        onOpenMood = { mood ->
                                            viewModel.selectTab(MusicSectionTab.HOME)
                                            viewModel.selectMood(mood)
                                        },
                                        onTrackClick = { track, shelfTracks ->
                                            viewModel.playTrack(
                                                track = track,
                                                queue = shelfTracks,
                                                startIndex = shelfTracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0),
                                                startRadio = false
                                            )
                                        },
                                        onPlayAll = { tracks -> viewModel.playCollection(tracks) },
                                        onTrackOptions = { track ->
                                            optionsTrack = track
                                            optionsLocalPlaylistId = null
                                        },
                                        onCollectionClick = { viewModel.openCollection(it) },
                                        moods = viewModel.moodChips
                                    )
                                }

                                MusicSectionTab.LIBRARY -> {
                                    MusicLibraryContent(
                                        likedTracks = likedTracks,
                                        playlists = playlists,
                                        downloads = downloads,
                                        completedDownloads = completedDownloads,
                                        history = recentHistory,
                                        bottomPadding = bottomContentPadding,
                                        onOpenLiked = { viewModel.openLikedSongs() },
                                        onOpenDownloads = { viewModel.openDownloadedSongs() },
                                        onOpenHistory = { viewModel.openRecentHistory() },
                                        onOpenPlaylist = { viewModel.openLocalPlaylist(it) },
                                        onCreatePlaylist = {
                                            pendingTrackForNewPlaylist = null
                                            showCreatePlaylistDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Floating SnackbarHost cleanly positioned above PlayTube's overlay BottomBar + MiniPlayer
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = MainActivity.BOTTOM_BAR_HEIGHT + if (isEffectiveMiniBarVisible) 86.dp else 12.dp
                    )
            ) { snackbarData ->
                Snackbar(
                    snackbarData = snackbarData,
                    shape = RoundedCornerShape(12.dp),
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    actionColor = MaterialTheme.colorScheme.inversePrimary
                )
            }
        }
    }

    // --- Bottom Sheets & Dialogs ---
    optionsTrack?.let { track ->
        val dl = downloadsByVideoId[track.videoId]
        val isLiked = track.videoId in likedVideoIds
        val plId = optionsLocalPlaylistId
        MusicTrackOptionsSheet(
            track = track,
            isLiked = isLiked,
            downloadState = dl,
            localPlaylistId = plId,
            onDismiss = {
                optionsTrack = null
                optionsLocalPlaylistId = null
            },
            onStartRadio = { viewModel.startRadio(track) },
            onPlayNext = { viewModel.playNext(track) },
            onAddToQueue = { viewModel.addToQueue(track) },
            onToggleLike = { viewModel.toggleLike(track) },
            onDownloadOrRemove = {
                if (dl != null && dl.status != MusicDownloadStatus.FAILED) {
                    val isInProgress = dl.status == MusicDownloadStatus.DOWNLOADING ||
                        dl.status == MusicDownloadStatus.QUEUED
                    pendingConfirmation = MusicPendingConfirmation.RemoveDownload(
                        videoId = track.videoId,
                        title = track.title,
                        isInProgress = isInProgress
                    )
                } else {
                    viewModel.downloadTrack(track)
                }
            },
            onSaveToPlaylist = { saveToPlaylistTrack = track },
            onGoToArtist = { viewModel.openArtist(track.artistId, track.artist) },
            onWatchVideo = {
                viewModel.playbackManager.suspendForVideoMode()
                onWatchVideo(track.videoId)
            },
            onShare = {
                shareMusicUrl(context, track.title, "https://music.youtube.com/watch?v=${track.videoId}")
            },
            onDislike = { viewModel.dislikeTrack(track) },
            onRemoveFromLocalPlaylist = plId?.let { id ->
                {
                    pendingConfirmation = MusicPendingConfirmation.RemoveFromPlaylist(
                        playlistId = id,
                        videoId = track.videoId,
                        title = track.title
                    )
                }
            }
        )
    }

    saveToPlaylistTrack?.let { track ->
        MusicSaveToPlaylistSheet(
            playlists = playlists,
            onDismiss = { saveToPlaylistTrack = null },
            onSelectPlaylist = { playlistId ->
                viewModel.addTrackToPlaylist(playlistId, track)
            },
            onCreateNewPlaylist = {
                pendingTrackForNewPlaylist = track
                showCreatePlaylistDialog = true
            }
        )
    }

    if (showCreatePlaylistDialog) {
        MusicCreatePlaylistDialog(
            onDismiss = {
                showCreatePlaylistDialog = false
                pendingTrackForNewPlaylist = null
            },
            onCreate = { name, description ->
                viewModel.createPlaylist(name, description, pendingTrackForNewPlaylist)
            }
        )
    }

    pendingConfirmation?.let { pending ->
        when (pending) {
            is MusicPendingConfirmation.DeletePlaylist -> {
                MusicConfirmDialog(
                    title = stringResource(R.string.music_confirm_delete_playlist_title),
                    message = stringResource(R.string.music_confirm_delete_playlist_msg, pending.title),
                    confirmLabel = stringResource(R.string.delete),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        viewModel.deletePlaylist(pending.playlistId)
                        pendingConfirmation = null
                    }
                )
            }

            MusicPendingConfirmation.ClearListeningHistory -> {
                MusicConfirmDialog(
                    title = stringResource(R.string.music_settings_clear_history),
                    message = stringResource(R.string.music_settings_clear_history_confirm),
                    confirmLabel = stringResource(R.string.clear_all),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        viewModel.clearHistory()
                        pendingConfirmation = null
                    }
                )
            }

            MusicPendingConfirmation.ClearSearchHistory -> {
                MusicConfirmDialog(
                    title = stringResource(R.string.music_settings_clear_search_history),
                    message = stringResource(R.string.music_settings_clear_search_confirm),
                    confirmLabel = stringResource(R.string.clear_all),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        viewModel.clearSearchHistory()
                        pendingConfirmation = null
                    }
                )
            }

            is MusicPendingConfirmation.DeleteSearchQuery -> {
                MusicConfirmDialog(
                    title = stringResource(R.string.music_confirm_delete_search_title),
                    message = stringResource(R.string.music_confirm_delete_search_msg, pending.query),
                    confirmLabel = stringResource(R.string.delete),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        viewModel.deleteSearchHistory(pending.query)
                        pendingConfirmation = null
                    }
                )
            }

            is MusicPendingConfirmation.RemoveDownload -> {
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
                        viewModel.removeDownload(pending.videoId)
                        pendingConfirmation = null
                    }
                )
            }

            is MusicPendingConfirmation.RemoveFromPlaylist -> {
                MusicConfirmDialog(
                    title = stringResource(R.string.music_confirm_remove_from_playlist_title),
                    message = stringResource(R.string.music_confirm_remove_from_playlist_msg, pending.title),
                    confirmLabel = stringResource(R.string.music_remove_action),
                    onDismiss = { pendingConfirmation = null },
                    onConfirm = {
                        viewModel.removeTrackFromPlaylist(pending.playlistId, pending.videoId)
                        pendingConfirmation = null
                    }
                )
            }
        }
    }
}

private sealed interface MusicPendingConfirmation {
    data class DeletePlaylist(val playlistId: Long, val title: String) : MusicPendingConfirmation
    data object ClearListeningHistory : MusicPendingConfirmation
    data object ClearSearchHistory : MusicPendingConfirmation
    data class DeleteSearchQuery(val query: String) : MusicPendingConfirmation
    data class RemoveDownload(
        val videoId: String,
        val title: String,
        val isInProgress: Boolean
    ) : MusicPendingConfirmation

    data class RemoveFromPlaylist(
        val playlistId: Long,
        val videoId: String,
        val title: String
    ) : MusicPendingConfirmation
}

@Composable
private fun MusicTopBar(
    activeTab: MusicSectionTab,
    onSelectTab: (MusicSectionTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Brand & Action Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            style = SpanStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.Bold
                            )
                        ) {
                            append("Play")
                        }
                        withStyle(
                            style = SpanStyle(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.ExtraBold
                            )
                        ) {
                            append("Tube")
                        }
                        withStyle(
                            style = SpanStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.SemiBold
                            )
                        ) {
                            append(" Music")
                        }
                    },
                    style = MaterialTheme.typography.titleLarge.copy(
                        letterSpacing = (-0.5).sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.music_search_hint),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.music_settings_title),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        // Dedicated Section Navigation Tab Strip directly below the top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val tabs = listOf(
                MusicSectionTab.HOME to R.string.music_tab_home,
                MusicSectionTab.EXPLORE to R.string.music_tab_explore,
                MusicSectionTab.LIBRARY to R.string.library
            )
            tabs.forEach { (tab, labelRes) ->
                val selected = activeTab == tab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .clickable { onSelectTab(tab) }
                        .padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.56f)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                            )
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicHomeContent(
    moodChips: List<MusicMoodChip>,
    selectedMood: MusicMoodChip?,
    shelves: List<MusicShelf>,
    isLoading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    activeVideoId: String?,
    downloadsByVideoId: Map<String, MusicDownloadEntity>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelectMood: (MusicMoodChip) -> Unit,
    onRefresh: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onPlayAll: (List<MusicTrack>) -> Unit,
    onTrackOptions: (MusicTrack) -> Unit,
    onCollectionClick: (MusicCollectionItem) -> Unit
) {
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Mood chips bar
            item(key = "mood_chips") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(moodChips, key = { it.id }) { chip ->
                        val isSelected = selectedMood?.id == chip.id
                        Surface(
                            onClick = { onSelectMood(chip) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onBackground
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                            border = if (isSelected) null else BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.background
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            if (isLoading && !isRefreshing) {
                item(key = "home_loading") {
                    MusicHomeSkeleton()
                }
            } else if (error != null && shelves.isEmpty()) {
                item(key = "home_error") {
                    MusicErrorState(message = error, onRetry = onRefresh)
                }
            } else {
                items(shelves, key = { it.id }) { shelf ->
                    MusicShelfSection(
                        shelf = shelf,
                        activeVideoId = activeVideoId,
                        downloadsByVideoId = downloadsByVideoId,
                        onTrackClick = onTrackClick,
                        onTrackOptionsClick = onTrackOptions,
                        onCollectionClick = onCollectionClick,
                        onPlayAllClick = onPlayAll
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicExploreContent(
    shelves: List<MusicShelf>,
    isLoading: Boolean,
    error: String?,
    activeVideoId: String?,
    downloadsByVideoId: Map<String, MusicDownloadEntity>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onRefresh: () -> Unit,
    onOpenMood: (MusicMoodChip) -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onPlayAll: (List<MusicTrack>) -> Unit,
    onTrackOptions: (MusicTrack) -> Unit,
    onCollectionClick: (MusicCollectionItem) -> Unit,
    moods: List<MusicMoodChip>
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "explore_shortcuts") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExploreQuickCard(
                    icon = Icons.Rounded.TrendingUp,
                    label = stringResource(R.string.music_charts),
                    modifier = Modifier.weight(1f),
                    onClick = onRefresh
                )
                ExploreQuickCard(
                    icon = Icons.Rounded.Explore,
                    label = stringResource(R.string.music_moods_genres),
                    modifier = Modifier.weight(1f),
                    onClick = { moods.firstOrNull()?.let(onOpenMood) }
                )
            }
        }

        if (isLoading && shelves.isEmpty()) {
            item(key = "explore_loading") {
                MusicExploreSkeleton()
            }
        } else if (error != null && shelves.isEmpty()) {
            item(key = "explore_error") {
                MusicErrorState(message = error, onRetry = onRefresh)
            }
        } else {
            items(shelves, key = { it.id }) { shelf ->
                MusicShelfSection(
                    shelf = shelf,
                    activeVideoId = activeVideoId,
                    downloadsByVideoId = downloadsByVideoId,
                    onTrackClick = onTrackClick,
                    onTrackOptionsClick = onTrackOptions,
                    onCollectionClick = onCollectionClick,
                    onPlayAllClick = onPlayAll
                )
            }
        }

        // Moods & Genres color strips (YouTube Music signature grid)
        if (!(isLoading && shelves.isEmpty())) {
            item(key = "explore_mood_strips") {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = stringResource(R.string.music_moods_genres),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    val accentColors = listOf(
                        Color(0xFFFF5252), Color(0xFF448AFF), Color(0xFF00E676),
                        Color(0xFFFFAB40), Color(0xFFE040FB), Color(0xFF40C4FF),
                        Color(0xFFFF4081), Color(0xFFFFD740), Color(0xFF7C4DFF),
                        Color(0xFF64FFDA)
                    )
                    moods.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEachIndexed { colIdx, chip ->
                                val stripe = accentColors[(rowIdx * 2 + colIdx) % accentColors.size]
                                Surface(
                                    onClick = { onOpenMood(chip) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .width(6.dp)
                                                .height(48.dp)
                                                .background(stripe)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = chip.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreQuickCard(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.height(54.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MusicLibraryContent(
    likedTracks: List<MusicLikeEntity>,
    playlists: List<MusicPlaylistEntity>,
    downloads: List<MusicDownloadEntity>,
    completedDownloads: List<MusicDownloadEntity>,
    history: List<MusicHistoryEntity>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onOpenLiked: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPlaylist: (MusicPlaylistEntity) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val activeDownloadCount = remember(downloads) {
        downloads.count {
            it.status == MusicDownloadStatus.QUEUED || it.status == MusicDownloadStatus.DOWNLOADING
        }
    }
    val userPlaylists = remember(playlists) { playlists.filter { !it.isAlbum } }
    val savedAlbums = remember(playlists) { playlists.filter { it.isAlbum } }
    val albumRows = remember(savedAlbums) { savedAlbums.chunked(2) }

    val likedAccent = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val downloadsAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val historyAccent = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // --- 2-Column Bento Quick-Access Tiles: Liked Music & Downloads ---
        item(key = "library_bento_primary") {
            val likedSubtitle = if (likedTracks.size == 1) "1 song" else "${likedTracks.size} songs"
            val downloadsSubtitle = if (activeDownloadCount > 0) {
                "${completedDownloads.size} offline • $activeDownloadCount active"
            } else {
                "${completedDownloads.size} offline"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LibraryBentoTile(
                    title = stringResource(R.string.music_liked_songs),
                    subtitle = likedSubtitle,
                    icon = Icons.Rounded.Favorite,
                    accentColor = likedAccent,
                    onClick = onOpenLiked,
                    modifier = Modifier.weight(1f)
                )
                LibraryBentoTile(
                    title = stringResource(R.string.music_downloaded_songs),
                    subtitle = downloadsSubtitle,
                    icon = Icons.Rounded.DownloadDone,
                    accentColor = downloadsAccent,
                    showActiveIndicator = activeDownloadCount > 0,
                    onClick = onOpenDownloads,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // --- Full-Width Listening History Card ---
        item(key = "library_bento_history") {
            LibraryWideSmartCard(
                title = stringResource(R.string.music_listening_history),
                subtitle = "${history.size} recently played",
                icon = Icons.Rounded.History,
                accentColor = historyAccent,
                onClick = onOpenHistory
            )
        }

        // --- Playlists Section Header + Compact New Pill ---
        item(key = "library_playlists_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.music_filter_playlists),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Surface(
                    onClick = onCreatePlaylist,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.music_new_playlist),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // --- Grouped Playlists Card (or Clean Empty State Card) ---
        if (userPlaylists.isEmpty()) {
            item(key = "library_playlists_empty") {
                Surface(
                    onClick = onCreatePlaylist,
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.music_new_playlist),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.music_no_playlists_yet),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        } else {
            item(key = "library_playlists_group") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        userPlaylists.forEachIndexed { index, playlist ->
                            LibraryGroupedPlaylistRow(
                                playlist = playlist,
                                onClick = { onOpenPlaylist(playlist) }
                            )
                            if (index < userPlaylists.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 74.dp, end = 14.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- Saved Albums 2-Column Visual Grid ---
        if (savedAlbums.isNotEmpty()) {
            item(key = "library_albums_header") {
                Text(
                    text = stringResource(R.string.music_filter_albums),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            itemsIndexed(
                items = albumRows,
                key = { idx, row -> "alb_row_${idx}_${row.first().id}" }
            ) { _, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { album ->
                        LibraryAlbumGridCard(
                            album = album,
                            onClick = { onOpenPlaylist(album) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (row.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryBentoTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showActiveIndicator: Boolean = false
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(25.dp)
                    )
                }
                if (showActiveIndicator) {
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp, end = 2.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LibraryWideSmartCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(25.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun LibraryGroupedPlaylistRow(
    playlist: MusicPlaylistEntity,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MusicArtwork(
            url = playlist.thumbnailUrl.orEmpty(),
            contentDescription = playlist.name,
            cornerRadius = 10.dp,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = playlist.description?.takeIf { it.isNotBlank() } ?: "Playlist",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun LibraryAlbumGridCard(
    album: MusicPlaylistEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp)
    ) {
        MusicArtwork(
            url = album.thumbnailUrl.orEmpty(),
            contentDescription = album.name,
            cornerRadius = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = album.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = album.description?.takeIf { it.isNotBlank() } ?: "Saved Album",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MusicSearchOverlay(
    query: String,
    filter: MusicSearchFilter,
    suggestions: List<String>,
    history: List<MusicSearchHistoryEntity>,
    result: MusicSearchResult?,
    isSearching: Boolean,
    error: String?,
    activeVideoId: String?,
    downloadsByVideoId: Map<String, MusicDownloadEntity>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onSelectFilter: (MusicSearchFilter) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    onTrackOptions: (MusicTrack) -> Unit,
    onCollectionClick: (MusicCollectionItem) -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.music_search_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = MaterialTheme.typography.bodyLarge.fontSize
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboardController?.hide()
                                    onSubmit(query)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.clear),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Filter Chips when showing results or loading (All combines Songs + All)
        if (result != null || isSearching || error != null) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filterItems = listOf(
                    MusicSearchFilter.ALL to R.string.music_filter_all,
                    MusicSearchFilter.ALBUMS to R.string.music_filter_albums,
                    MusicSearchFilter.ARTISTS to R.string.music_filter_artists,
                    MusicSearchFilter.PLAYLISTS to R.string.music_filter_playlists,
                    MusicSearchFilter.VIDEOS to R.string.music_filter_videos
                )
                items(filterItems) { (f, labelRes) ->
                    val selected = filter == f ||
                        (f == MusicSearchFilter.ALL && filter == MusicSearchFilter.SONGS)
                    Surface(
                        onClick = { onSelectFilter(f) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        }
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) {
                                MaterialTheme.colorScheme.background
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            },
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding)
        ) {
            if (isSearching) {
                item(key = "searching_loader") {
                    MusicSearchSkeleton(filter = filter)
                }
            } else if (error != null && result == null) {
                item(key = "search_error") {
                    MusicErrorState(
                        message = error,
                        onRetry = { onSubmit(query) }
                    )
                }
            } else if (result != null) {
                when (filter) {
                    MusicSearchFilter.ALL, MusicSearchFilter.SONGS -> {
                        if (result.topResultTrack != null) {
                            val top = result.topResultTrack
                            item(key = "top_result_track") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        text = stringResource(R.string.music_top_result),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        onClick = { onTrackClick(top, listOf(top)) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                MusicArtwork(
                                                    url = top.thumbnailUrl,
                                                    contentDescription = top.title,
                                                    cornerRadius = 8.dp,
                                                    modifier = Modifier.size(64.dp)
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = top.title,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = top.artist,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(12.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Button(
                                                    onClick = { onTrackClick(top, listOf(top)) },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = MaterialTheme.colorScheme.onBackground,
                                                        contentColor = MaterialTheme.colorScheme.background
                                                    ),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(stringResource(R.string.music_play))
                                                }
                                                OutlinedButton(
                                                    onClick = { onStartRadio(top) },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Radio, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(stringResource(R.string.music_radio))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (result.topResultCollection != null) {
                            val topCol = result.topResultCollection
                            item(key = "top_result_collection") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        text = stringResource(R.string.music_top_result),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        onClick = { onCollectionClick(topCol) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            MusicArtwork(
                                                url = topCol.thumbnailUrl,
                                                contentDescription = topCol.title,
                                                cornerRadius = 8.dp,
                                                isCircle = topCol.type == MusicCollectionType.ARTIST,
                                                modifier = Modifier.size(64.dp)
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = topCol.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (topCol.subtitle.isNotBlank()) {
                                                    Text(
                                                        text = topCol.subtitle,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (result.tracks.isNotEmpty()) {
                            item(key = "search_songs_header") {
                                Text(
                                    text = stringResource(R.string.music_tab_related),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                            items(result.tracks, key = { "sr_${it.videoId}" }) { track ->
                                MusicCompactTrackRow(
                                    track = track,
                                    isPlayingThis = track.videoId == activeVideoId,
                                    downloadState = downloadsByVideoId[track.videoId],
                                    onClick = { onTrackClick(track, result.tracks) },
                                    onMoreClick = { onTrackOptions(track) },
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                            }
                        }

                        if (result.collections.isNotEmpty()) {
                            item(key = "search_collections_header") {
                                Text(
                                    text = stringResource(R.string.music_albums_artists_playlists),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            item(key = "search_collections_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(result.collections, key = { "sc_${it.id}" }) { col ->
                                        MusicCollectionCard(item = col, onClick = { onCollectionClick(col) })
                                    }
                                }
                            }
                        }
                    }

                    MusicSearchFilter.ALBUMS, MusicSearchFilter.ARTISTS, MusicSearchFilter.PLAYLISTS -> {
                        val mergedCollections = (listOfNotNull(result.topResultCollection) + result.collections)
                            .distinctBy { it.id }
                        if (mergedCollections.isNotEmpty()) {
                            item(key = "collection_list_top_spacer") {
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                            items(mergedCollections, key = { "scl_${it.id}" }) { col ->
                                MusicSearchCollectionRow(
                                    item = col,
                                    isCircle = filter == MusicSearchFilter.ARTISTS ||
                                        col.type == MusicCollectionType.ARTIST,
                                    onClick = { onCollectionClick(col) }
                                )
                            }
                        }
                        if (mergedCollections.isEmpty() && result.tracks.isNotEmpty()) {
                            items(result.tracks, key = { "sr_fb_${it.videoId}" }) { track ->
                                MusicCompactTrackRow(
                                    track = track,
                                    isPlayingThis = track.videoId == activeVideoId,
                                    downloadState = downloadsByVideoId[track.videoId],
                                    onClick = { onTrackClick(track, result.tracks) },
                                    onMoreClick = { onTrackOptions(track) },
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                            }
                        }
                    }

                    MusicSearchFilter.VIDEOS -> {
                        val mergedVideos = (listOfNotNull(result.topResultTrack) + result.tracks)
                            .distinctBy { it.videoId }
                        if (mergedVideos.isNotEmpty()) {
                            item(key = "videos_list_top_spacer") {
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                            items(mergedVideos, key = { "sv_${it.videoId}" }) { track ->
                                MusicSearchVideoRow(
                                    track = track,
                                    isPlayingThis = track.videoId == activeVideoId,
                                    downloadState = downloadsByVideoId[track.videoId],
                                    onClick = { onTrackClick(track, mergedVideos) },
                                    onMoreClick = { onTrackOptions(track) }
                                )
                            }
                        }
                    }
                }

                if (result.topResultTrack == null &&
                    result.topResultCollection == null &&
                    result.tracks.isEmpty() &&
                    result.collections.isEmpty()
                ) {
                    item(key = "search_no_results") {
                        MusicEmptyHint(text = error ?: stringResource(R.string.music_no_results))
                    }
                }
            } else if (suggestions.isNotEmpty()) {
                items(suggestions, key = { "sug_$it" }) { suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                keyboardController?.hide()
                                onSubmit(suggestion)
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = { onQueryChange(suggestion) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NorthWest,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            } else if (history.isNotEmpty()) {
                item(key = "search_history_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.music_recent_searches),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = onClearHistory) {
                            Text(stringResource(R.string.clear))
                        }
                    }
                }
                items(history, key = { "sh_${it.query}" }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                keyboardController?.hide()
                                onSubmit(item.query)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = item.query,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = { onDeleteHistory(item.query) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicSearchCollectionRow(
    item: MusicCollectionItem,
    isCircle: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MusicArtwork(
            url = item.thumbnailUrl,
            contentDescription = item.title,
            cornerRadius = 8.dp,
            isCircle = isCircle,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun MusicSearchVideoRow(
    track: MusicTrack,
    isPlayingThis: Boolean,
    downloadState: MusicDownloadEntity?,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isPlayingThis) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(96.dp)
                .height(54.dp)
        ) {
            MusicArtwork(
                url = track.thumbnailUrl,
                contentDescription = track.title,
                cornerRadius = 6.dp,
                modifier = Modifier.fillMaxSize()
            )
            if (isPlayingThis) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else if (track.durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = formatMusicDuration(track.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloadState?.status == MusicDownloadStatus.COMPLETED) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(14.dp)
                            .padding(end = 2.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.music_more_options),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MusicCollectionDetailView(
    detail: MusicDetailUiState,
    activeVideoId: String?,
    downloadsByVideoId: Map<String, MusicDownloadEntity>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onSaveCollection: () -> Unit,
    onDownloadAll: () -> Unit,
    onShare: () -> Unit,
    onDeletePlaylist: (() -> Unit)?,
    onClearHistory: (() -> Unit)?,
    onTrackClick: (MusicTrack) -> Unit,
    onTrackOptions: (MusicTrack) -> Unit,
    onCollectionClick: (MusicCollectionItem) -> Unit
) {
    val isArtist = detail.type == MusicCollectionType.ARTIST
    val isDownloadedSongsView = detail.source is MusicDetailSource.DownloadedSongs
    val allAlreadyDownloaded = detail.tracks.isNotEmpty() &&
        detail.tracks.all { downloadsByVideoId[it.videoId]?.status == MusicDownloadStatus.COMPLETED }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Row {
                if (detail.tracks.isNotEmpty()) {
                    if (!isDownloadedSongsView) {
                        IconButton(
                            onClick = onDownloadAll,
                            enabled = !allAlreadyDownloaded
                        ) {
                            Icon(
                                imageVector = if (allAlreadyDownloaded) {
                                    Icons.Rounded.DownloadDone
                                } else {
                                    Icons.Rounded.Download
                                },
                                contentDescription = stringResource(R.string.music_download_all),
                                tint = if (allAlreadyDownloaded) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                            )
                        }
                    }
                    IconButton(onClick = onShare) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.share)
                        )
                    }
                }
                if (onDeletePlaylist != null) {
                    IconButton(onClick = onDeletePlaylist) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.delete)
                        )
                    }
                }
                if (onClearHistory != null && detail.tracks.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Text(stringResource(R.string.clear))
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding)
        ) {
            item(key = "detail_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MusicArtwork(
                        url = detail.thumbnailUrl,
                        contentDescription = detail.title,
                        cornerRadius = 14.dp,
                        isCircle = isArtist,
                        modifier = Modifier.size(196.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (detail.subtitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = detail.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!detail.description.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = detail.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onPlayAll,
                            enabled = detail.tracks.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.onBackground,
                                contentColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.music_play))
                        }

                        FilledTonalButton(
                            onClick = onShuffleAll,
                            enabled = detail.tracks.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.music_shuffle))
                        }

                        if (detail.source is MusicDetailSource.Remote) {
                            IconButton(
                                onClick = onSaveCollection,
                                enabled = !detail.isSavedToLibrary && detail.tracks.isNotEmpty()
                            ) {
                                Icon(
                                    imageVector = if (detail.isSavedToLibrary) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = stringResource(R.string.music_save_to_library),
                                    tint = if (detail.isSavedToLibrary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            }

            if (detail.isLoading) {
                item(key = "detail_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else if (detail.error != null && detail.tracks.isEmpty()) {
                item(key = "detail_error") {
                    MusicEmptyHint(text = detail.error)
                }
            } else if (detail.tracks.isEmpty()) {
                item(key = "detail_empty") {
                    MusicEmptyHint(text = stringResource(R.string.music_empty_collection))
                }
            } else {
                itemsIndexed(detail.tracks, key = { idx, t -> "${t.videoId}_$idx" }) { index, track ->
                    MusicCompactTrackRow(
                        track = track,
                        isPlayingThis = track.videoId == activeVideoId,
                        downloadState = downloadsByVideoId[track.videoId],
                        leadingIndex = index + 1,
                        onClick = { onTrackClick(track) },
                        onMoreClick = { onTrackOptions(track) },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }

            if (detail.relatedCollections.isNotEmpty()) {
                item(key = "detail_related_header") {
                    Text(
                        text = stringResource(R.string.music_more_like_this),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp)
                    )
                }
                item(key = "detail_related_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(detail.relatedCollections, key = { "rel_${it.id}" }) { item ->
                            MusicCollectionCard(item = item, onClick = { onCollectionClick(item) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicErrorState(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.LibraryMusic,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        FilledTonalButton(onClick = onRetry) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.retry))
        }
    }
}

@Composable
private fun MusicEmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

internal fun shareMusicUrl(context: Context, title: String, url: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, "$title\n$url")
    }
    context.startActivity(Intent.createChooser(intent, null))
}
