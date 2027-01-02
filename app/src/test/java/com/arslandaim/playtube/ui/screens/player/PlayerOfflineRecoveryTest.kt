/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator
import com.arslandaim.playtube.data.network.PlaybackPrefetcher
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.DownloadRepository
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.domain.usecase.AddToHistoryUseCase
import com.arslandaim.playtube.domain.usecase.DownloadVideoUseCase
import com.arslandaim.playtube.domain.usecase.GetPlaylistDetailsUseCase
import com.arslandaim.playtube.domain.usecase.GetSponsorSegmentsUseCase
import com.arslandaim.playtube.domain.usecase.GetVideoStreamsUseCase
import com.arslandaim.playtube.domain.usecase.IsFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.IsSavedUseCase
import com.arslandaim.playtube.domain.usecase.IsSubscribedUseCase
import com.arslandaim.playtube.domain.usecase.ToggleFavoriteUseCase
import com.arslandaim.playtube.domain.usecase.ToggleSubscriptionUseCase
import com.arslandaim.playtube.domain.usecase.UpdateUserInterestsUseCase
import com.arslandaim.playtube.domain.usecase.UpdateWatchProgressUseCase
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.UnknownHostException

@OptIn(UnstableApi::class)
class PlayerOfflineRecoveryTest {

    private lateinit var testScope: CoroutineScope

    private val sampleVideo = VideoItem(
        id = "vid_offline_01",
        title = "Mid-Video Offline Resilience Test",
        thumbnailUrl = "https://i.ytimg.com/vi/vid_offline_01/hqdefault.jpg",
        uploaderName = "Test Channel",
        uploaderUrl = "https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw",
        viewCount = 10_000L,
        uploadDate = "1 day ago",
        duration = 600L,
        isShort = false
    )

    private val sampleStream = StreamItem(
        url = "https://rr1.googlevideo.com/v720",
        quality = "720p",
        format = "mp4",
        isAdaptive = false
    )

    private val sampleBundle = StreamBundle(
        videoStreams = listOf(sampleStream),
        audioStreams = emptyList(),
        title = sampleVideo.title,
        uploaderName = sampleVideo.uploaderName,
        uploaderUrl = sampleVideo.uploaderUrl,
        uploaderThumbnailUrl = null,
        description = "Test description",
        viewCount = 10_000L,
        uploadDate = "1 day ago",
        thumbnailUrl = sampleVideo.thumbnailUrl
    )

    @Before
    fun setUp() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic("androidx.lifecycle.ViewModelKt")
        every { any<ViewModel>().viewModelScope } returns testScope

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)

        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } returns 1_000L
    }

    @After
    fun tearDown() {
        testScope.cancel()
        unmockkStatic(SystemClock::class)
        unmockkStatic(Uri::class)
        unmockkStatic("androidx.lifecycle.ViewModelKt")
        unmockkObject(PTLog)
    }

    @Test
    fun `PlaybackManager routes network disconnect to playbackError and HTTP 403 to recoveryRequired`() = runBlocking {
        val player = mockk<ExoPlayer>(relaxed = true)
        val listenerSlot = slot<Player.Listener>()
        every { player.addListener(capture(listenerSlot)) } returns Unit
        every { player.currentPosition } returns 42_500L
        every { player.playWhenReady } returns true

        val manager = PlaybackManager(
            context = mockk<Context>(relaxed = true),
            player = player,
            libraryRepository = mockk<LibraryRepository>(relaxed = true),
            bandwidthSampleTracker = mockk<BandwidthSampleTracker>(relaxed = true),
            networkUtils = mockk<NetworkUtils>(relaxed = true),
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            httpDataSourceFactory = mockk(relaxed = true),
            dataSourceFactory = mockk(relaxed = true),
            trackManager = mockk<PlayerTrackManager>(relaxed = true),
            dashManifestGenerator = mockk<AdaptiveDashManifestGenerator>(relaxed = true),
            mainDispatcher = Dispatchers.Unconfined
        )

        val playbackErrors = mutableListOf<PlaybackException>()
        val recoveryPositions = mutableListOf<Long>()
        val job1 = launch(Dispatchers.Unconfined) { manager.playbackError.collect { playbackErrors.add(it) } }
        val job2 = launch(Dispatchers.Unconfined) { manager.recoveryRequired.collect { recoveryPositions.add(it) } }

        // 1. Offline disconnect must go to playbackError (NOT recoveryRequired)
        val disconnectError = PlaybackException(
            "Source error",
            UnknownHostException("No internet"),
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        )
        listenerSlot.captured.onPlayerError(disconnectError)

        assertEquals(1, playbackErrors.size)
        assertEquals(0, recoveryPositions.size)

        // 2. HTTP 403 Forbidden must go to recoveryRequired at currentPosition
        val forbidden = HttpDataSource.InvalidResponseCodeException(
            403,
            "Forbidden",
            null,
            emptyMap(),
            DataSpec.Builder().setUri("https://rr1.googlevideo.com/v720").build(),
            ByteArray(0)
        )
        val forbiddenError = PlaybackException(
            "Source error",
            forbidden,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )
        listenerSlot.captured.onPlayerError(forbiddenError)

        assertEquals(1, playbackErrors.size)
        assertEquals(listOf(42_500L), recoveryPositions)

        job1.cancel()
        job2.cancel()
    }

    @Test
    fun `mid-video offline drop preserves Success UI, waits without offline extraction, and auto-resumes at exact position when back online`() = runBlocking {
        val connectivityFlow = MutableStateFlow(ConnectivityObserver.Status.Available)
        var connectedNow = true
        val connectivityObserver = object : ConnectivityObserver {
            override fun observe() = connectivityFlow
            override fun isConnectedNow(): Boolean = connectedNow
        }

        val playbackErrorFlow = MutableSharedFlow<PlaybackException>(extraBufferCapacity = 4)
        val recoveryRequiredFlow = MutableSharedFlow<Long>(extraBufferCapacity = 4)
        val isPlayingFlow = MutableStateFlow(false)
        val player = mockk<ExoPlayer>(relaxed = true)
        every { player.currentPosition } returns 95_000L
        every { player.playWhenReady } returns true
        every { player.playbackState } returns Player.STATE_IDLE
        every { player.mediaItemCount } returns 1

        val playbackManager = mockk<PlaybackManager>(relaxed = true)
        every { playbackManager.player } returns player
        every { playbackManager.playbackError } returns playbackErrorFlow
        every { playbackManager.recoveryRequired } returns recoveryRequiredFlow
        every { playbackManager.isPlaying } returns isPlayingFlow
        every { playbackManager.isBuffering } returns MutableStateFlow(false)
        every { playbackManager.renderedVideoId } returns MutableStateFlow(sampleVideo.id)
        every { playbackManager.currentPosition } returns MutableStateFlow(95_000L)
        every { playbackManager.duration } returns MutableStateFlow(600_000L)
        every { playbackManager.bufferedPosition } returns MutableStateFlow(95_000L)
        every { playbackManager.playbackStats } returns MutableStateFlow(PlaybackStats())
        every { playbackManager.activeStreamQuality } returns MutableStateFlow("720p")
        every { playbackManager.currentCues } returns MutableStateFlow(emptyList())
        every { playbackManager.activeSubtitleText } returns MutableStateFlow(null)
        every { playbackManager.volumeBoostLevel } returns MutableStateFlow(com.arslandaim.playtube.utils.VolumeBoostLevel.OFF)
        every { playbackManager.isAudioOnlyMode } returns MutableStateFlow(false)
        every { playbackManager.mediaItemTransition } returns MutableSharedFlow()
        every { playbackManager.playbackEnded } returns MutableSharedFlow()
        every { playbackManager.onSponsorSkipped } returns MutableSharedFlow()
        every { playbackManager.activeFlaggedSponsorSegment } returns MutableStateFlow(null)

        val getVideoStreamsUseCase = mockk<GetVideoStreamsUseCase>(relaxed = true)
        coEvery { getVideoStreamsUseCase(sampleVideo.id, any()) } returns Result.success(sampleBundle)
        coEvery { getVideoStreamsUseCase.fetchFastPlayable(sampleVideo.id, any()) } returns Result.success(sampleBundle)

        val downloadRepository = mockk<DownloadRepository>(relaxed = true)
        coEvery { downloadRepository.getDownloadByVideoIdResilient(any()) } returns null

        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        coEvery { libraryRepository.getHistoryItem(any()) } returns null

        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.playbackSpeed } returns flowOf(1.0f)
        every { preferencesManager.playbackPitch } returns flowOf(1.0f)
        every { preferencesManager.isSubtitlesEnabled } returns flowOf(false)
        every { preferencesManager.preferredSubtitleLanguage } returns flowOf(null)
        every { preferencesManager.isAutoplayEnabled } returns flowOf(true)
        every { preferencesManager.repeatMode } returns flowOf("OFF")
        every { preferencesManager.isBackgroundPlayEnabled } returns flowOf(false)
        every { preferencesManager.isIncognitoMode } returns flowOf(false)
        every { preferencesManager.preferredQuality } returns flowOf("Auto")
        every { preferencesManager.subtitleFontSize } returns flowOf(16f)
        every { preferencesManager.subtitleBackgroundOpacity } returns flowOf(0.65f)
        every { preferencesManager.isPlayerGesturesEnabled } returns flowOf(true)
        every { preferencesManager.isSponsorBlockSkipEnabled } returns flowOf(true)
        every { preferencesManager.isSponsorBlockFlagOnlyEnabled } returns flowOf(false)
        every { preferencesManager.isSponsorBlockFlagPillVisible } returns flowOf(true)
        every { preferencesManager.isHistoryEnabled } returns flowOf(false)
        every { preferencesManager.lastPlayedVideoId } returns flowOf(null)
        every { preferencesManager.lastPlayedPosition } returns flowOf(0L)

        val queueManager = mockk<QueueManager>(relaxed = true)
        every { queueManager.skipToNextEvent } returns MutableSharedFlow()
        every { queueManager.skipToPreviousEvent } returns MutableSharedFlow()

        val sleepTimerManager = mockk<SleepTimerManager>(relaxed = true)
        every { sleepTimerManager.remainingTime } returns MutableStateFlow(null)
        every { sleepTimerManager.shouldCloseApp } returns MutableStateFlow(false)

        val viewModel = PlayerViewModel(
            context = mockk<Context>(relaxed = true),
            getVideoStreamsUseCase = getVideoStreamsUseCase,
            downloadVideoUseCase = mockk<DownloadVideoUseCase>(relaxed = true),
            getPlaylistDetailsUseCase = mockk<GetPlaylistDetailsUseCase>(relaxed = true),
            downloadRepository = downloadRepository,
            libraryRepository = libraryRepository,
            videoRepository = mockk<VideoRepository>(relaxed = true),
            addToHistoryUseCase = mockk<AddToHistoryUseCase>(relaxed = true),
            toggleFavoriteUseCase = mockk<ToggleFavoriteUseCase>(relaxed = true),
            isFavoriteUseCase = mockk<IsFavoriteUseCase>(relaxed = true).apply {
                every { this@apply.invoke(any()) } returns flowOf(false)
            },
            isSavedUseCase = mockk<IsSavedUseCase>(relaxed = true).apply {
                every { this@apply.invoke(any()) } returns flowOf(false)
            },
            toggleSubscriptionUseCase = mockk<ToggleSubscriptionUseCase>(relaxed = true),
            isSubscribedUseCase = mockk<IsSubscribedUseCase>(relaxed = true).apply {
                every { this@apply.invoke(any()) } returns flowOf(false)
            },
            updateWatchProgressUseCase = mockk<UpdateWatchProgressUseCase>(relaxed = true),
            updateUserInterestsUseCase = mockk<UpdateUserInterestsUseCase>(relaxed = true),
            getSponsorSegmentsUseCase = mockk<GetSponsorSegmentsUseCase>(relaxed = true).apply {
                coEvery { this@apply.invoke(any()) } returns Result.success(emptyList())
            },
            preferencesManager = preferencesManager,
            connectivityObserver = connectivityObserver,
            playbackManager = playbackManager,
            playbackPrefetcher = mockk<PlaybackPrefetcher>(relaxed = true),
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            externalScope = testScope,
            miniPlayerManager = mockk<MiniPlayerManager>(relaxed = true),
            sleepTimerManager = sleepTimerManager,
            queueManager = queueManager
        )

        // Start playback
        viewModel.loadVideo(sampleVideo)
        withTimeout(3_000L) {
            viewModel.uiState.first { it is PlayerUiState.Success && it.bundle.videoStreams.isNotEmpty() }
        }
        isPlayingFlow.value = true

        // Simulate internet dropping mid-video at 95s
        connectedNow = false
        connectivityFlow.value = ConnectivityObserver.Status.Lost
        isPlayingFlow.value = false
        playbackErrorFlow.emit(
            PlaybackException(
                "Source error",
                UnknownHostException("Unable to resolve host"),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            )
        )

        withTimeout(3_000L) {
            viewModel.playbackConnectionState.first { it == PlaybackConnectionState.WAITING_FOR_NETWORK }
        }

        // Video metadata/UI MUST remain Success (not wiped out to full-screen Error)
        assertTrue(viewModel.uiState.value is PlayerUiState.Success)
        // Must NOT hammer YouTube with forceRefresh while offline
        coVerify(exactly = 0) { getVideoStreamsUseCase(sampleVideo.id, forceRefresh = true) }

        // Simulate internet returning
        connectedNow = true
        connectivityFlow.value = ConnectivityObserver.Status.Available

        // Stage 1 instant resume must seek to exact 95s position, prepare, and resume
        withTimeout(3_000L) {
            viewModel.playbackConnectionState.first { it == PlaybackConnectionState.RECONNECTING }
        }
        verify(atLeast = 1) { player.seekTo(95_000L) }
        verify(atLeast = 1) { player.prepare() }
        verify(atLeast = 1) { playbackManager.resume() }

        // Once playback starts again, connection state returns to CONNECTED
        isPlayingFlow.value = true
        assertEquals(PlaybackConnectionState.CONNECTED, viewModel.playbackConnectionState.value)
    }

    @Test
    fun `online 403 stream recovery preserves existing related videos and stays in CONNECTED state`() = runBlocking {
        val connectivityObserver = object : ConnectivityObserver {
            override fun observe() = MutableStateFlow(ConnectivityObserver.Status.Available)
            override fun isConnectedNow(): Boolean = true
        }

        val initialRelated = listOf(
            sampleVideo.copy(id = "rel_1", title = "Original Related 1"),
            sampleVideo.copy(id = "rel_2", title = "Original Related 2")
        )
        val refreshedRelated = listOf(
            sampleVideo.copy(id = "rel_new", title = "Unexpected New Related")
        )
        val refreshedStream = sampleStream.copy(url = "https://rr2.googlevideo.com/v720_fresh")

        val initialBundle = sampleBundle.copy(relatedVideos = initialRelated)
        val refreshedBundle = sampleBundle.copy(
            videoStreams = listOf(refreshedStream),
            relatedVideos = refreshedRelated
        )

        val playbackErrorFlow = MutableSharedFlow<PlaybackException>(extraBufferCapacity = 4)
        val recoveryRequiredFlow = MutableSharedFlow<Long>(extraBufferCapacity = 4)
        val isPlayingFlow = MutableStateFlow(false)
        val player = mockk<ExoPlayer>(relaxed = true)
        every { player.currentPosition } returns 42_000L
        every { player.playWhenReady } returns true
        every { player.playbackState } returns Player.STATE_IDLE
        every { player.mediaItemCount } returns 1

        val playbackManager = mockk<PlaybackManager>(relaxed = true)
        every { playbackManager.player } returns player
        every { playbackManager.playbackError } returns playbackErrorFlow
        every { playbackManager.recoveryRequired } returns recoveryRequiredFlow
        every { playbackManager.isPlaying } returns isPlayingFlow
        every { playbackManager.isBuffering } returns MutableStateFlow(false)
        every { playbackManager.renderedVideoId } returns MutableStateFlow(sampleVideo.id)
        every { playbackManager.currentPosition } returns MutableStateFlow(42_000L)
        every { playbackManager.duration } returns MutableStateFlow(600_000L)
        every { playbackManager.bufferedPosition } returns MutableStateFlow(42_000L)
        every { playbackManager.playbackStats } returns MutableStateFlow(PlaybackStats())
        every { playbackManager.activeStreamQuality } returns MutableStateFlow("720p")
        every { playbackManager.currentCues } returns MutableStateFlow(emptyList())
        every { playbackManager.activeSubtitleText } returns MutableStateFlow(null)
        every { playbackManager.volumeBoostLevel } returns MutableStateFlow(com.arslandaim.playtube.utils.VolumeBoostLevel.OFF)
        every { playbackManager.isAudioOnlyMode } returns MutableStateFlow(false)
        every { playbackManager.mediaItemTransition } returns MutableSharedFlow()
        every { playbackManager.playbackEnded } returns MutableSharedFlow()
        every { playbackManager.onSponsorSkipped } returns MutableSharedFlow()
        every { playbackManager.activeFlaggedSponsorSegment } returns MutableStateFlow(null)
        every { playbackManager.selectAutoQualityStream(any()) } answers { firstArg<List<StreamItem>>().firstOrNull() }

        val getVideoStreamsUseCase = mockk<GetVideoStreamsUseCase>(relaxed = true)
        coEvery { getVideoStreamsUseCase(sampleVideo.id, false) } returns Result.success(initialBundle)
        coEvery { getVideoStreamsUseCase(sampleVideo.id, true) } returns Result.success(refreshedBundle)
        coEvery { getVideoStreamsUseCase.fetchFastPlayable(sampleVideo.id, false) } returns Result.success(initialBundle)
        coEvery { getVideoStreamsUseCase.fetchFastPlayable(sampleVideo.id, true) } returns Result.success(refreshedBundle)

        val downloadRepository = mockk<DownloadRepository>(relaxed = true)
        coEvery { downloadRepository.getDownloadByVideoIdResilient(any()) } returns null

        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        coEvery { libraryRepository.getHistoryItem(any()) } returns null

        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        every { preferencesManager.playbackSpeed } returns flowOf(1.0f)
        every { preferencesManager.playbackPitch } returns flowOf(1.0f)
        every { preferencesManager.isSubtitlesEnabled } returns flowOf(false)
        every { preferencesManager.preferredSubtitleLanguage } returns flowOf(null)
        every { preferencesManager.isAutoplayEnabled } returns flowOf(true)
        every { preferencesManager.repeatMode } returns flowOf("OFF")
        every { preferencesManager.isBackgroundPlayEnabled } returns flowOf(false)
        every { preferencesManager.isIncognitoMode } returns flowOf(false)
        every { preferencesManager.preferredQuality } returns flowOf("Auto")
        every { preferencesManager.subtitleFontSize } returns flowOf(16f)
        every { preferencesManager.subtitleBackgroundOpacity } returns flowOf(0.65f)
        every { preferencesManager.isPlayerGesturesEnabled } returns flowOf(true)
        every { preferencesManager.isSponsorBlockSkipEnabled } returns flowOf(true)
        every { preferencesManager.isSponsorBlockFlagOnlyEnabled } returns flowOf(false)
        every { preferencesManager.isSponsorBlockFlagPillVisible } returns flowOf(true)
        every { preferencesManager.isHistoryEnabled } returns flowOf(false)
        every { preferencesManager.lastPlayedVideoId } returns flowOf(null)
        every { preferencesManager.lastPlayedPosition } returns flowOf(0L)

        val queueManager = mockk<QueueManager>(relaxed = true)
        every { queueManager.skipToNextEvent } returns MutableSharedFlow()
        every { queueManager.skipToPreviousEvent } returns MutableSharedFlow()

        val sleepTimerManager = mockk<SleepTimerManager>(relaxed = true)
        every { sleepTimerManager.remainingTime } returns MutableStateFlow(null)
        every { sleepTimerManager.shouldCloseApp } returns MutableStateFlow(false)

        val viewModel = PlayerViewModel(
            context = mockk<Context>(relaxed = true),
            getVideoStreamsUseCase = getVideoStreamsUseCase,
            downloadVideoUseCase = mockk<DownloadVideoUseCase>(relaxed = true),
            getPlaylistDetailsUseCase = mockk<GetPlaylistDetailsUseCase>(relaxed = true),
            downloadRepository = downloadRepository,
            libraryRepository = libraryRepository,
            videoRepository = mockk<VideoRepository>(relaxed = true),
            addToHistoryUseCase = mockk<AddToHistoryUseCase>(relaxed = true),
            toggleFavoriteUseCase = mockk<ToggleFavoriteUseCase>(relaxed = true),
            isFavoriteUseCase = mockk<IsFavoriteUseCase>(relaxed = true).apply {
                every { this@apply.invoke(any()) } returns flowOf(false)
            },
            isSavedUseCase = mockk<IsSavedUseCase>(relaxed = true).apply {
                every { this@apply.invoke(any()) } returns flowOf(false)
            },
            toggleSubscriptionUseCase = mockk<ToggleSubscriptionUseCase>(relaxed = true),
            isSubscribedUseCase = mockk<IsSubscribedUseCase>(relaxed = true).apply {
                every { this@apply.invoke(any()) } returns flowOf(false)
            },
            updateWatchProgressUseCase = mockk<UpdateWatchProgressUseCase>(relaxed = true),
            updateUserInterestsUseCase = mockk<UpdateUserInterestsUseCase>(relaxed = true),
            getSponsorSegmentsUseCase = mockk<GetSponsorSegmentsUseCase>(relaxed = true).apply {
                coEvery { this@apply.invoke(any()) } returns Result.success(emptyList())
            },
            preferencesManager = preferencesManager,
            connectivityObserver = connectivityObserver,
            playbackManager = playbackManager,
            playbackPrefetcher = mockk<PlaybackPrefetcher>(relaxed = true),
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            externalScope = testScope,
            miniPlayerManager = mockk<MiniPlayerManager>(relaxed = true),
            sleepTimerManager = sleepTimerManager,
            queueManager = queueManager
        )

        val observedConnectionStates = mutableListOf<PlaybackConnectionState>()
        val collectJob = launch {
            viewModel.playbackConnectionState.collect { observedConnectionStates.add(it) }
        }

        // Start playback
        viewModel.loadVideo(sampleVideo)
        withTimeout(3_000L) {
            viewModel.uiState.first { it is PlayerUiState.Success && it.bundle.relatedVideos == initialRelated }
        }
        isPlayingFlow.value = true

        // Trigger online HTTP 403 stream recovery at 42s
        recoveryRequiredFlow.emit(42_000L)

        // Wait until fresh stream URL is merged into UI state
        withTimeout(3_000L) {
            viewModel.uiState.first {
                it is PlayerUiState.Success && it.bundle.videoStreams.firstOrNull()?.url == refreshedStream.url
            }
        }

        val finalState = viewModel.uiState.value as PlayerUiState.Success
        // Related videos must remain unchanged (must NOT be replaced by refreshedBundle.relatedVideos)
        assertEquals(initialRelated, finalState.bundle.relatedVideos)
        // Must hot-swap with the fresh stream at 42s
        verify(exactly = 1) {
            playbackManager.hotSwapSource(sampleVideo.id, match { it.relatedVideos == initialRelated }, refreshedStream, 42_000L)
        }
        // Must NEVER show WAITING_FOR_NETWORK or RECONNECTING during an online 403 refresh
        assertTrue(observedConnectionStates.all { it == PlaybackConnectionState.CONNECTED })

        collectJob.cancel()
    }
}
