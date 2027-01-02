/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.di.MusicCache
import com.arslandaim.playtube.di.MusicDataSource
import com.arslandaim.playtube.di.MusicPlayer
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicLyrics
import com.arslandaim.playtube.domain.model.music.MusicRepeatMode
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.music.MediaAudioCoordinator
import com.arslandaim.playtube.domain.music.MusicRecommendationEngine
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.domain.repository.ResolvedMusicStream
import com.arslandaim.playtube.services.MusicPlaybackService
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Isolated audio playback manager for PlayTube Music.
 * Owns its own @MusicPlayer ExoPlayer, MusicQueueManager, native Media3 2-item gapless lookahead,
 * lyrics/related loading, endless radio autoplay, zero-contention queue prefetching,
 * sleep timer, and behavioral taste signals.
 */
@OptIn(UnstableApi::class)
@Singleton
class MusicPlaybackManager internal constructor(
    private val context: Context,
    val player: ExoPlayer,
    private val musicDataSourceFactory: DataSource.Factory,
    private val musicCacheProvider: Provider<SimpleCache>,
    val queueManager: MusicQueueManager,
    private val musicRepository: MusicRepository,
    private val recommendationEngine: MusicRecommendationEngine,
    private val mediaAudioCoordinator: MediaAudioCoordinator,
    private val preferencesManager: PreferencesManager,
    private val connectivityObserver: ConnectivityObserver? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @MusicPlayer player: ExoPlayer,
        @MusicDataSource musicDataSourceFactory: DataSource.Factory,
        @MusicCache musicCacheProvider: Provider<SimpleCache>,
        queueManager: MusicQueueManager,
        musicRepository: MusicRepository,
        recommendationEngine: MusicRecommendationEngine,
        mediaAudioCoordinator: MediaAudioCoordinator,
        preferencesManager: PreferencesManager,
        connectivityObserver: ConnectivityObserver
    ) : this(
        context = context,
        player = player,
        musicDataSourceFactory = musicDataSourceFactory,
        musicCacheProvider = musicCacheProvider,
        queueManager = queueManager,
        musicRepository = musicRepository,
        recommendationEngine = recommendationEngine,
        mediaAudioCoordinator = mediaAudioCoordinator,
        preferencesManager = preferencesManager,
        connectivityObserver = connectivityObserver,
        mainDispatcher = Dispatchers.Main,
        ioDispatcher = Dispatchers.IO
    )

    private val scope = CoroutineScope(mainDispatcher + SupervisorJob())

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _bufferedPositionMs = MutableStateFlow(0L)
    val bufferedPositionMs: StateFlow<Long> = _bufferedPositionMs.asStateFlow()

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    private val _isMiniPlayerVisible = MutableStateFlow(false)
    val isMiniPlayerVisible: StateFlow<Boolean> = _isMiniPlayerVisible.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _audioQuality = MutableStateFlow(MusicAudioQuality.HIGH)
    val audioQuality: StateFlow<MusicAudioQuality> = _audioQuality.asStateFlow()

    private val _skipSilenceEnabled = MutableStateFlow(false)
    val skipSilenceEnabled: StateFlow<Boolean> = _skipSilenceEnabled.asStateFlow()

    private val _loudnessNormalizationEnabled = MutableStateFlow(false)
    val loudnessNormalizationEnabled: StateFlow<Boolean> = _loudnessNormalizationEnabled.asStateFlow()

    private val _amoledDynamicColorEnabled = MutableStateFlow(true)
    val amoledDynamicColorEnabled: StateFlow<Boolean> = _amoledDynamicColorEnabled.asStateFlow()

    private val _currentLikeStatus = MutableStateFlow(MusicLikeStatus.NONE)
    val currentLikeStatus: StateFlow<MusicLikeStatus> = _currentLikeStatus.asStateFlow()

    private val _lyrics = MutableStateFlow<MusicLyrics?>(null)
    val lyrics: StateFlow<MusicLyrics?> = _lyrics.asStateFlow()

    private val _isLyricsLoading = MutableStateFlow(false)
    val isLyricsLoading: StateFlow<Boolean> = _isLyricsLoading.asStateFlow()

    private val _relatedShelves = MutableStateFlow<List<MusicShelf>>(emptyList())
    val relatedShelves: StateFlow<List<MusicShelf>> = _relatedShelves.asStateFlow()

    private val _isRelatedLoading = MutableStateFlow(false)
    val isRelatedLoading: StateFlow<Boolean> = _isRelatedLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = _sleepTimerRemainingMs.asStateFlow()

    private val _sleepAtEndOfTrack = MutableStateFlow(false)
    val sleepAtEndOfTrack: StateFlow<Boolean> = _sleepAtEndOfTrack.asStateFlow()

    private val _isAutoplayLoading = MutableStateFlow(false)
    val isAutoplayLoading: StateFlow<Boolean> = _isAutoplayLoading.asStateFlow()

    /**
     * True when the user transitioned from Audio -> Video (or Video playback took over).
     * While suspended, the Music mini-bar stays completely hidden so it never overlaps
     * the video player or minimized video mini-player. Cleared when the user closes the
     * video player and returns to the Music section, or explicitly starts music playback.
     */
    private val _isSuspendedForVideoMode = MutableStateFlow(false)
    val isSuspendedForVideoMode: StateFlow<Boolean> = _isSuspendedForVideoMode.asStateFlow()

    private var loadJob: Job? = null
    private var metadataJob: Job? = null
    private var autoplayJob: Job? = null
    private var prefetchJob: Job? = null
    private var warmCandidatesJob: Job? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var likeObserverJob: Job? = null

    private var activeTrack: MusicTrack? = null
    private var armedLookaheadVideoId: String? = null
    private var errorRetryAttempt: Int = 0
    private var awaitingNetworkRecovery: Boolean = false
    private var pendingNetworkRecoveryPositionMs: Long = 0L
    private var loadGeneration: Long = 0L
    private var lastSkipTimestampMs: Long = 0L
    private var isResolvingStream: Boolean = false
    private var pendingAutoStart: Boolean = true
    private var pendingSeekWhileResolvingMs: Long? = null
    private var pendingAutoPlayAfterAutoplayFetch: Boolean = false
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var loudnessSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private val sessionPlayedIds = LinkedHashSet<String>()
    private val prebufferedVideoIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val activeCacheWriterHandles = ConcurrentHashMap<String, ActivePrebufferHandle>()

    private class ActivePrebufferHandle(
        val writer: CacheWriter,
        val job: Job
    )

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isResolvingStream && isPlaying) return
            if (isResolvingStream) return
            _isPlaying.value = isPlaying
            if (isPlaying) {
                errorRetryAttempt = 0
                awaitingNetworkRecovery = false
                mediaAudioCoordinator.onMusicPlaybackStarted()
                startPositionPolling()
            } else {
                stopPositionPolling()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (isResolvingStream) return
            // Synchronize pendingAutoStart when Android pauses playback externally
            // (e.g., permanent audio focus loss, Bluetooth headphone unplug / noisy, or remote stop).
            if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                pendingAutoStart = false
                _isPlaying.value = false
                _isBuffering.value = false
            } else if (playWhenReady) {
                pendingAutoStart = true
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (isResolvingStream || mediaItem == null) return
            when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> {
                    // Native RepeatMode.ONE looped seamlessly at 0ms
                    recordActiveTrackSignalIfNeeded(forceCompleted = true)
                    if (_sleepAtEndOfTrack.value) {
                        _sleepAtEndOfTrack.value = false
                        syncExoPlayerRepeatMode()
                        pause()
                        player.seekTo(0L)
                        _positionMs.value = 0L
                        return
                    }
                    _positionMs.value = 0L
                }

                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                    // Native gapless transition to our armed lookahead item (index 1)!
                    handleGaplessAutoTransition(mediaItem)
                }

                else -> Unit
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isResolvingStream) {
                // Only show buffering spinner while user intends auto-start; if user paused during
                // resolution, keep UI responsive in crisp Paused state.
                _isBuffering.value = pendingAutoStart
                return
            }
            _isBuffering.value = playbackState == Player.STATE_BUFFERING && player.playWhenReady
            if (playbackState == Player.STATE_READY) {
                val dur = player.duration
                if (dur > 0L) _durationMs.value = dur
                _errorMessage.value = null
                errorRetryAttempt = 0
                awaitingNetworkRecovery = false
            } else if (playbackState == Player.STATE_ENDED) {
                handleTrackEnded()
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (_loudnessNormalizationEnabled.value) {
                applyLoudnessEnhancer(enabled = true, sessionId = audioSessionId)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isResolvingStream) return
            PTLog.w(TAG, "Music ExoPlayer error: ${error.errorCodeName} - ${error.message}")
            val track = activeTrack ?: return
            val resumePos = player.currentPosition.coerceAtLeast(_positionMs.value).coerceAtLeast(0L)
            val shouldAutoResume = pendingAutoStart

            if (errorRetryAttempt < MAX_AUTO_RECOVERY_ATTEMPTS) {
                errorRetryAttempt++
                val attempt = errorRetryAttempt
                PTLog.i(TAG, "Recovering music track ${track.videoId} (attempt $attempt) at ${resumePos}ms")
                loadAndPlayTrack(
                    track = track,
                    forceRefresh = true,
                    fetchRadioIfNeeded = false,
                    resumePositionMs = resumePos,
                    autoStart = shouldAutoResume,
                    preserveErrorRetryCount = true,
                    retryBackoffMs = if (attempt > 1) 550L else 0L
                )
            } else {
                _isPlaying.value = false
                _isBuffering.value = false
                if (shouldAutoResume && isLikelyNetworkFailure(error)) {
                    awaitingNetworkRecovery = true
                    pendingNetworkRecoveryPositionMs = resumePos
                }
                _errorMessage.value = "Playback interrupted. Tap retry or skip to next track."
            }
        }
    }

    init {
        player.addListener(playerListener)
        mediaAudioCoordinator.registerMusicPauser {
            scope.launch {
                if (isResolvingStream && pendingAutoStart) {
                    pause()
                } else if (player.isPlaying || player.playWhenReady) {
                    pause()
                }
            }
        }
        observePersistedMusicSettings()
        observeNetworkRecovery()
    }

    private fun observeNetworkRecovery() {
        val observer = connectivityObserver ?: return
        scope.launch {
            observer.observe().collect { status ->
                if (status == ConnectivityObserver.Status.Available && awaitingNetworkRecovery) {
                    val track = activeTrack
                    if (track != null && !_isSuspendedForVideoMode.value) {
                        val resumeAt = pendingNetworkRecoveryPositionMs
                        awaitingNetworkRecovery = false
                        errorRetryAttempt = 0
                        PTLog.i(TAG, "Network restored; auto-resuming ${track.videoId} at ${resumeAt}ms")
                        loadAndPlayTrack(
                            track = track,
                            forceRefresh = true,
                            fetchRadioIfNeeded = false,
                            resumePositionMs = resumeAt,
                            autoStart = true
                        )
                    }
                }
            }
        }
    }

    private fun isLikelyNetworkFailure(error: PlaybackException): Boolean {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> true
            else -> false
        }
    }

    private fun observePersistedMusicSettings() {
        scope.launch {
            preferencesManager.musicStreamingQuality.collect { saved ->
                val parsed = MusicAudioQuality.entries.firstOrNull { it.name.equals(saved, ignoreCase = true) }
                    ?: MusicAudioQuality.HIGH
                _audioQuality.value = parsed
            }
        }
        scope.launch {
            preferencesManager.isMusicAutoplayEnabled.collect { enabled ->
                queueManager.setAutoplayEnabled(enabled)
            }
        }
        scope.launch {
            preferencesManager.isMusicSkipSilenceEnabled.collect { enabled ->
                _skipSilenceEnabled.value = enabled
                runCatching { player.skipSilenceEnabled = enabled }
            }
        }
        scope.launch {
            preferencesManager.isMusicLoudnessNormalizationEnabled.collect { enabled ->
                _loudnessNormalizationEnabled.value = enabled
                applyLoudnessEnhancer(enabled = enabled, sessionId = player.audioSessionId)
            }
        }
        scope.launch {
            preferencesManager.isMusicAmoledDynamicColorEnabled.collect { enabled ->
                _amoledDynamicColorEnabled.value = enabled
            }
        }
    }

    private fun applyLoudnessEnhancer(enabled: Boolean, sessionId: Int) {
        if (!enabled) {
            releaseLoudnessEnhancer()
            return
        }
        if (sessionId <= 0) return
        if (loudnessEnhancer != null && loudnessSessionId == sessionId) {
            runCatching {
                loudnessEnhancer?.setTargetGain(LOUDNESS_NORMALIZATION_GAIN_MB)
                loudnessEnhancer?.enabled = true
            }
            return
        }
        releaseLoudnessEnhancer()
        runCatching {
            val enhancer = LoudnessEnhancer(sessionId)
            enhancer.setTargetGain(LOUDNESS_NORMALIZATION_GAIN_MB)
            enhancer.enabled = true
            loudnessEnhancer = enhancer
            loudnessSessionId = sessionId
        }.onFailure { e ->
            PTLog.w(TAG, "LoudnessEnhancer unavailable on this device: ${e.message}")
            releaseLoudnessEnhancer()
        }
    }

    private fun releaseLoudnessEnhancer() {
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null
        loudnessSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    /**
     * Proactively warms InnerTube TLS connections + resolves the stream URL for the #1 visible
     * candidate track when Music Home or an Album/Playlist screen opens, without starting playback
     * or touching ExoPlayer. Makes the first cold-start tap play near-instantly (<150ms).
     */
    fun warmCandidateTracks(tracks: List<MusicTrack>, maxCount: Int = 1) {
        // Never compete with an active foreground stream resolution
        if (isResolvingStream) return
        val candidates = tracks
            .asSequence()
            .filter { it.videoId.isNotBlank() && it.videoId != activeTrack?.videoId }
            .distinctBy { it.videoId }
            .take(maxCount.coerceIn(1, 2))
            .toList()

        musicRepository.prewarmConnections()
        if (candidates.isEmpty()) return

        warmCandidatesJob?.cancel()
        val quality = _audioQuality.value
        warmCandidatesJob = scope.launch(ioDispatcher) {
            for (candidate in candidates) {
                if (!isActive || isResolvingStream) break
                if (musicRepository.peekResolvedAudioStream(candidate.videoId, quality) != null) continue
                prefetchTrackArtwork(candidate.thumbnailUrl)
                musicRepository.prefetchAudioStream(candidate.videoId, quality)
            }
        }
    }

    fun playTrack(
        track: MusicTrack,
        queue: List<MusicTrack> = listOf(track),
        startIndex: Int = queue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0),
        expandPlayer: Boolean = false,
        startRadio: Boolean = queue.size <= 1,
        shuffle: Boolean = false
    ) {
        recordActiveTrackSignalIfNeeded()
        val chosen = queueManager.setQueue(queue, startIndex = startIndex, shuffle = shuffle) ?: return
        _isSuspendedForVideoMode.value = false
        _isMiniPlayerVisible.value = true
        if (expandPlayer) _isPlayerExpanded.value = true
        loadAndPlayTrack(chosen, forceRefresh = false, fetchRadioIfNeeded = startRadio)
    }

    fun startRadioFromTrack(track: MusicTrack, expandPlayer: Boolean = true) {
        playTrack(
            track = track,
            queue = listOf(track),
            startIndex = 0,
            expandPlayer = expandPlayer,
            startRadio = true
        )
    }

    fun jumpToQueueIndex(index: Int) {
        val currentIdx = queueManager.currentIndex.value
        if (index == currentIdx && activeTrack != null && !isResolvingStream) {
            seekTo(0L)
            if (!player.isPlaying) resume()
            return
        }
        recordActiveTrackSignalIfNeeded()
        val targetPreview = queueManager.queue.value.getOrNull(index)
        val canUseLookahead = !isResolvingStream &&
            targetPreview != null &&
            index == currentIdx + 1 &&
            canSeekDirectlyToArmedLookahead(targetPreview)

        val track = queueManager.jumpTo(index) ?: return
        _isSuspendedForVideoMode.value = false
        if (canUseLookahead) {
            transitionImmediatelyViaArmedLookahead(track)
        } else {
            loadAndPlayTrack(track, forceRefresh = false, fetchRadioIfNeeded = false)
        }
    }

    fun playNext(track: MusicTrack) {
        if (queueManager.queue.value.isEmpty()) {
            playTrack(track, expandPlayer = false)
        } else {
            queueManager.playNext(track)
            syncLookaheadAndSchedulePrefetch()
        }
    }

    fun addToQueue(track: MusicTrack) {
        if (queueManager.queue.value.isEmpty()) {
            playTrack(track, expandPlayer = false)
        } else {
            queueManager.addToQueue(track)
            syncLookaheadAndSchedulePrefetch()
        }
    }

    fun removeFromQueue(index: Int) {
        val wasPlaying = if (isResolvingStream) pendingAutoStart else (player.isPlaying || player.playWhenReady)
        val replacement = queueManager.removeAt(index)
        if (queueManager.queue.value.isEmpty()) {
            stopAndDismiss()
        } else if (replacement != null) {
            loadAndPlayTrack(
                track = replacement,
                forceRefresh = false,
                fetchRadioIfNeeded = false,
                autoStart = wasPlaying
            )
        } else {
            syncLookaheadAndSchedulePrefetch()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        queueManager.moveItem(fromIndex, toIndex)
        syncLookaheadAndSchedulePrefetch()
    }

    fun togglePlayPause() {
        if (isResolvingStream) {
            if (pendingAutoStart) pause() else resume()
            return
        }
        if (player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)) {
            pause()
        } else {
            resume()
        }
    }

    fun pause() {
        pendingAutoStart = false
        awaitingNetworkRecovery = false
        if (isResolvingStream) {
            // Immediate tactile feedback while stream is still resolving: switch spinner -> Play button
            _isPlaying.value = false
            _isBuffering.value = false
            return
        }
        player.playWhenReady = false
        player.pause()
        _isPlaying.value = false
        _isBuffering.value = false
    }

    fun resume() {
        _isSuspendedForVideoMode.value = false
        pendingAutoStart = true
        _errorMessage.value = null
        if (isResolvingStream) {
            // Immediate tactile feedback: re-engage buffering spinner and auto-start upon resolution
            mediaAudioCoordinator.onMusicPlaybackStarted()
            _isBuffering.value = true
            return
        }
        val current = activeTrack
        if (player.playbackState == Player.STATE_IDLE && current != null) {
            val resumeAt = _positionMs.value.coerceAtLeast(0L)
            loadAndPlayTrack(
                track = current,
                forceRefresh = awaitingNetworkRecovery || errorRetryAttempt > 0,
                fetchRadioIfNeeded = false,
                resumePositionMs = resumeAt,
                autoStart = true
            )
            return
        }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0, 0L)
            _positionMs.value = 0L
        }
        mediaAudioCoordinator.onMusicPlaybackStarted()
        if (player.playbackState == Player.STATE_BUFFERING) {
            _isBuffering.value = true
        }
        player.playWhenReady = true
        player.play()
    }

    fun seekTo(positionMs: Long) {
        val maxDur = _durationMs.value
        val clamped = if (maxDur > 0L) positionMs.coerceIn(0L, maxDur) else positionMs.coerceAtLeast(0L)
        if (isResolvingStream) {
            pendingSeekWhileResolvingMs = clamped
        } else {
            player.seekTo(0, clamped)
        }
        _positionMs.value = clamped
    }

    fun skipToNext(isAutoAdvance: Boolean = false) {
        recordActiveTrackSignalIfNeeded()
        val now = System.currentTimeMillis()
        val isRapidManualSkip = !isAutoAdvance && (now - lastSkipTimestampMs) < RAPID_SKIP_WINDOW_MS
        if (!isAutoAdvance) {
            lastSkipTimestampMs = now
        }

        val next = queueManager.next(isAutoAdvance)
        if (next != null) {
            // 0ms Fast Path: if the exact next track is already armed as ExoPlayer's index-1 MediaItem,
            // seek directly into the pre-buffered Media3 decoder pipeline without tearing down ExoPlayer!
            if (!isRapidManualSkip && !isResolvingStream && canSeekDirectlyToArmedLookahead(next)) {
                transitionImmediatelyViaArmedLookahead(next)
                return
            }

            loadAndPlayTrack(
                track = next,
                forceRefresh = false,
                fetchRadioIfNeeded = false,
                debounceUncachedMs = if (isRapidManualSkip) RAPID_SKIP_DEBOUNCE_MS else 0L
            )
        } else if (queueManager.isAutoplayEnabled.value && activeTrack != null) {
            fetchAndAppendAutoplay(activeTrack!!, autoPlayNext = true)
        }
    }

    fun skipToPrevious() {
        val currentPosition = if (isResolvingStream) _positionMs.value else player.currentPosition
        when (val action = queueManager.previous(currentPosition)) {
            MusicQueueManager.PreviousAction.RestartCurrent -> {
                seekTo(0L)
                if (!isResolvingStream && !player.isPlaying) {
                    resume()
                }
            }
            is MusicQueueManager.PreviousAction.SwitchTo -> {
                recordActiveTrackSignalIfNeeded()
                val now = System.currentTimeMillis()
                val isRapid = (now - lastSkipTimestampMs) < RAPID_SKIP_WINDOW_MS
                lastSkipTimestampMs = now
                loadAndPlayTrack(
                    track = action.track,
                    forceRefresh = false,
                    fetchRadioIfNeeded = false,
                    debounceUncachedMs = if (isRapid) RAPID_SKIP_DEBOUNCE_MS else 0L
                )
            }
            MusicQueueManager.PreviousAction.None -> Unit
        }
    }

    fun retryCurrent() {
        val current = activeTrack ?: return
        val resumeAt = _positionMs.value.coerceAtLeast(0L)
        errorRetryAttempt = 0
        awaitingNetworkRecovery = false
        loadAndPlayTrack(
            track = current,
            forceRefresh = true,
            fetchRadioIfNeeded = false,
            resumePositionMs = resumeAt,
            autoStart = true
        )
    }

    fun expandPlayer() {
        if (_isMiniPlayerVisible.value || activeTrack != null) {
            _isSuspendedForVideoMode.value = false
            _isPlayerExpanded.value = true
        }
    }

    fun minimizePlayer() {
        _isPlayerExpanded.value = false
    }

    /**
     * Suspends the Music overlay cleanly when switching from Audio -> Video mode (or when video playback starts).
     * Audio pauses and the Music bar disappears until the user closes the video player and returns to Music.
     */
    fun suspendForVideoMode() {
        pause()
        _isPlayerExpanded.value = false
        if (_isMiniPlayerVisible.value || activeTrack != null) {
            _isSuspendedForVideoMode.value = true
        }
    }

    /**
     * Restores the Music mini-bar when the user has closed the video player and entered the Music section.
     */
    fun restoreFromVideoMode() {
        if (_isSuspendedForVideoMode.value) {
            _isSuspendedForVideoMode.value = false
        }
    }

    fun stopAndDismiss() {
        recordActiveTrackSignalIfNeeded()
        loadGeneration++
        isResolvingStream = false
        pendingAutoStart = false
        pendingSeekWhileResolvingMs = null
        pendingAutoPlayAfterAutoplayFetch = false
        armedLookaheadVideoId = null
        errorRetryAttempt = 0
        awaitingNetworkRecovery = false
        stopPositionPolling()
        loadJob?.cancel()
        metadataJob?.cancel()
        autoplayJob?.cancel()
        prefetchJob?.cancel()
        cancelAllPrebufferWriters()
        cancelSleepTimer()
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
        queueManager.clear()
        activeTrack = null
        _isPlaying.value = false
        _isBuffering.value = false
        _isAutoplayLoading.value = false
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _durationMs.value = 0L
        _isPlayerExpanded.value = false
        _isMiniPlayerVisible.value = false
        _isSuspendedForVideoMode.value = false
        _lyrics.value = null
        _relatedShelves.value = emptyList()
        _errorMessage.value = null
        runCatching {
            context.stopService(Intent(context, MusicPlaybackService::class.java))
        }
    }

    fun toggleShuffle() {
        queueManager.toggleShuffle()
        syncLookaheadAndSchedulePrefetch()
    }

    fun cycleRepeatMode() {
        queueManager.cycleRepeatMode()
        syncExoPlayerRepeatMode()
        syncLookaheadAndSchedulePrefetch()
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        queueManager.setAutoplayEnabled(enabled)
        scope.launch { preferencesManager.setMusicAutoplayEnabled(enabled) }
        if (enabled && queueManager.remainingCount() <= 2) {
            activeTrack?.let { fetchAndAppendAutoplay(it, autoPlayNext = false) }
        }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        _skipSilenceEnabled.value = enabled
        runCatching { player.skipSilenceEnabled = enabled }
        scope.launch { preferencesManager.setMusicSkipSilenceEnabled(enabled) }
    }

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        _loudnessNormalizationEnabled.value = enabled
        applyLoudnessEnhancer(enabled = enabled, sessionId = player.audioSessionId)
        scope.launch { preferencesManager.setMusicLoudnessNormalizationEnabled(enabled) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _playbackSpeed.value = clamped
        player.playbackParameters = PlaybackParameters(clamped)
    }

    fun setAudioQuality(quality: MusicAudioQuality) {
        scope.launch { preferencesManager.setMusicStreamingQuality(quality.name) }
        if (_audioQuality.value == quality) return
        _audioQuality.value = quality
        prebufferedVideoIds.clear()
        val current = activeTrack ?: return
        val resumePos = if (isResolvingStream) _positionMs.value else player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = if (isResolvingStream) pendingAutoStart else (player.isPlaying || player.playWhenReady)
        loadAndPlayTrack(
            track = current,
            forceRefresh = false,
            fetchRadioIfNeeded = false,
            resumePositionMs = resumePos,
            autoStart = wasPlaying
        )
    }

    suspend fun getAudioCacheSizeBytes(): Long = withContext(ioDispatcher) {
        val cacheDir = File(context.cacheDir, MUSIC_CACHE_DIR_NAME)
        if (!cacheDir.exists()) return@withContext 0L
        cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    suspend fun clearAudioCache(): Long = withContext(ioDispatcher) {
        withContext(mainDispatcher) {
            prefetchJob?.cancel()
            prefetchJob = null
            cancelAllPrebufferWriters()
        }
        val beforeBytes = getAudioCacheSizeBytes()
        musicRepository.clearStreamCache()
        prebufferedVideoIds.clear()
        val cacheDir = File(context.cacheDir, MUSIC_CACHE_DIR_NAME)
        if (cacheDir.exists()) {
            runCatching {
                val cache = musicCacheProvider.get()
                cache.keys.toList().forEach { key ->
                    runCatching { cache.removeResource(key) }
                }
            }.onFailure { e ->
                PTLog.w(TAG, "Failed to evict @MusicCache keys: ${e.message}")
            }
        }
        val afterBytes = getAudioCacheSizeBytes()
        (beforeBytes - afterBytes).coerceAtLeast(0L)
    }

    fun toggleLikeCurrent() {
        val track = activeTrack ?: return
        val next = if (_currentLikeStatus.value == MusicLikeStatus.LIKED) MusicLikeStatus.NONE else MusicLikeStatus.LIKED
        setTrackLikeStatus(track, next)
    }

    fun toggleDislikeCurrent() {
        val track = activeTrack ?: return
        val next = if (_currentLikeStatus.value == MusicLikeStatus.DISLIKED) MusicLikeStatus.NONE else MusicLikeStatus.DISLIKED
        setTrackLikeStatus(track, next)
        if (next == MusicLikeStatus.DISLIKED) {
            skipToNext(isAutoAdvance = false)
        }
    }

    fun setTrackLikeStatus(track: MusicTrack, status: MusicLikeStatus) {
        scope.launch {
            val incognito = isMusicHistorySuppressed()
            recommendationEngine.recordLikeChange(track, status, isIncognito = incognito)
        }
    }

    private suspend fun isMusicHistorySuppressed(): Boolean {
        val globalDisabled = runCatching { !preferencesManager.isHistoryEnabled.first() }.getOrDefault(false)
        val musicPaused = runCatching { preferencesManager.isMusicHistoryPaused.first() }.getOrDefault(false)
        return globalDisabled || musicPaused
    }

    fun setSleepTimerMinutes(minutes: Int) {
        cancelSleepTimer()
        if (minutes <= 0) return
        val totalMs = minutes * 60_000L
        _sleepTimerRemainingMs.value = totalMs
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1_000L)
                remaining -= 1_000L
                _sleepTimerRemainingMs.value = remaining.coerceAtLeast(0L)
            }
            _sleepTimerRemainingMs.value = null
            pause()
        }
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        if (enabled) {
            sleepTimerJob?.cancel()
            _sleepTimerRemainingMs.value = null
        }
        _sleepAtEndOfTrack.value = enabled
        syncExoPlayerRepeatMode()
        syncLookaheadAndSchedulePrefetch()
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingMs.value = null
        val wasSleepAtEnd = _sleepAtEndOfTrack.value
        _sleepAtEndOfTrack.value = false
        if (wasSleepAtEnd) {
            syncExoPlayerRepeatMode()
            syncLookaheadAndSchedulePrefetch()
        }
    }

    fun getAudioSessionId(): Int = player.audioSessionId

    private fun buildMediaItem(track: MusicTrack, stream: ResolvedMusicStream): MediaItem {
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
            .build()

        return MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(stream.uri)
            .setMediaMetadata(mediaMetadata)
            .build()
    }

    private fun syncExoPlayerRepeatMode() {
        val desired = if (queueManager.repeatMode.value == MusicRepeatMode.ONE && !_sleepAtEndOfTrack.value) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        if (player.repeatMode != desired) {
            player.repeatMode = desired
        }
    }

    private fun canSeekDirectlyToArmedLookahead(targetTrack: MusicTrack): Boolean {
        if (armedLookaheadVideoId != targetTrack.videoId) return false
        if (player.mediaItemCount < 2) return false
        if (player.currentMediaItemIndex != 0) return false
        val itemAtOne = player.getMediaItemAt(1)
        return itemAtOne.mediaId == targetTrack.videoId
    }

    /**
     * Executes an instant 0ms skip into ExoPlayer's already pre-buffered index-1 MediaItem,
     * pruning index 0 so the active track stays normalized at index 0.
     */
    private fun transitionImmediatelyViaArmedLookahead(nextTrack: MusicTrack) {
        loadJob?.cancel()
        prefetchJob?.cancel()
        autoplayJob?.cancel()
        warmCandidatesJob?.cancel()
        pendingAutoPlayAfterAutoplayFetch = false
        _isAutoplayLoading.value = false

        loadGeneration++
        isResolvingStream = false
        errorRetryAttempt = 0
        awaitingNetworkRecovery = false
        pendingSeekWhileResolvingMs = null
        armedLookaheadVideoId = null
        activeTrack = nextTrack
        sessionPlayedIds.add(nextTrack.videoId)
        _errorMessage.value = null
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _durationMs.value = nextTrack.durationMs

        val shouldStart = pendingAutoStart || player.isPlaying || player.playWhenReady
        pendingAutoStart = shouldStart
        if (shouldStart) {
            mediaAudioCoordinator.onMusicPlaybackStarted()
        }

        // Jump to pre-buffered MediaItem 1, then remove completed MediaItem 0 so index 0 is always active
        player.seekTo(1, 0L)
        if (player.mediaItemCount > 1) {
            player.removeMediaItem(0)
        }
        syncExoPlayerRepeatMode()
        player.playWhenReady = shouldStart

        val dur = player.duration
        if (dur > 0L) {
            _durationMs.value = dur
        }
        _isPlaying.value = player.isPlaying
        _isBuffering.value = player.playbackState == Player.STATE_BUFFERING && shouldStart

        observeLikeStatusForTrack(nextTrack.videoId)
        ensureMusicServiceRunning()
        scheduleUpcomingPrefetch()
        fetchTrackCompanions(
            track = nextTrack,
            shouldPopulateRadio = queueManager.isAutoplayEnabled.value && queueManager.remainingCount() <= 2
        )
    }

    /**
     * Called by Media3 when ExoPlayer seamlessly transitions at the end of MediaItem 0 into
     * the pre-queued lookahead MediaItem 1 with zero audio gap.
     */
    private fun handleGaplessAutoTransition(newMediaItem: MediaItem) {
        recordActiveTrackSignalIfNeeded(forceCompleted = true)
        val transitionedId = newMediaItem.mediaId

        // Remove the finished MediaItem at index 0 so the newly playing item becomes index 0
        if (player.currentMediaItemIndex > 0 && player.mediaItemCount > 1) {
            player.removeMediaItem(0)
        }
        armedLookaheadVideoId = null

        val advancedTrack = queueManager.next(isAutoAdvance = true)
        if (advancedTrack == null) {
            pause()
            return
        }

        // Safety check: if the queue mutated asynchronously right before transition and IDs diverged,
        // reload the authoritative queue track cleanly.
        if (advancedTrack.videoId != transitionedId) {
            loadAndPlayTrack(advancedTrack, forceRefresh = false, fetchRadioIfNeeded = false)
            return
        }

        if (_sleepAtEndOfTrack.value) {
            _sleepAtEndOfTrack.value = false
            pause()
        }

        loadGeneration++
        errorRetryAttempt = 0
        awaitingNetworkRecovery = false
        activeTrack = advancedTrack
        sessionPlayedIds.add(advancedTrack.videoId)
        _errorMessage.value = null
        _positionMs.value = 0L
        _bufferedPositionMs.value = player.bufferedPosition.coerceAtLeast(0L)
        val dur = player.duration
        _durationMs.value = if (dur > 0L) dur else advancedTrack.durationMs
        syncExoPlayerRepeatMode()

        observeLikeStatusForTrack(advancedTrack.videoId)
        scheduleUpcomingPrefetch()
        fetchTrackCompanions(
            track = advancedTrack,
            shouldPopulateRadio = queueManager.isAutoplayEnabled.value && queueManager.remainingCount() <= 2
        )
    }

    private fun loadAndPlayTrack(
        track: MusicTrack,
        forceRefresh: Boolean,
        fetchRadioIfNeeded: Boolean,
        resumePositionMs: Long = 0L,
        autoStart: Boolean = true,
        preserveErrorRetryCount: Boolean = false,
        retryBackoffMs: Long = 0L,
        debounceUncachedMs: Long = 0L
    ) {
        loadJob?.cancel()
        prefetchJob?.cancel()
        autoplayJob?.cancel()
        warmCandidatesJob?.cancel()
        pendingAutoPlayAfterAutoplayFetch = false
        _isAutoplayLoading.value = false
        stopPositionPolling()

        val generation = ++loadGeneration
        pendingAutoStart = autoStart
        pendingSeekWhileResolvingMs = null
        armedLookaheadVideoId = null
        activeTrack = track
        if (!preserveErrorRetryCount) {
            errorRetryAttempt = 0
            awaitingNetworkRecovery = false
        }
        sessionPlayedIds.add(track.videoId)
        _errorMessage.value = null
        _positionMs.value = resumePositionMs
        _bufferedPositionMs.value = 0L
        _durationMs.value = track.durationMs

        observeLikeStatusForTrack(track.videoId)
        ensureMusicServiceRunning()

        // Synchronous Fast-Path: if the stream is already cached in memory or downloaded offline
        // (and no ActivePrebufferHandle is holding the SimpleCache lock for this videoId),
        // feed ExoPlayer immediately on the spot with zero coroutine suspension!
        val fastCachedStream = if (!forceRefresh && retryBackoffMs == 0L) {
            musicRepository.peekResolvedAudioStream(track.videoId, _audioQuality.value)
        } else {
            null
        }
        val activeWriterForTrack = activeCacheWriterHandles[track.videoId]

        if (fastCachedStream != null && activeWriterForTrack == null) {
            isResolvingStream = false
            startExoPlayerWithResolvedStream(
                track = track,
                stream = fastCachedStream,
                startPositionMs = resumePositionMs,
                shouldStart = autoStart,
                shouldPopulateRadio = fetchRadioIfNeeded ||
                    (queueManager.isAutoplayEnabled.value && queueManager.remainingCount() <= 2)
            )
            return
        }

        // Async resolution path: immediately silence previous track so old audio never bleeds
        isResolvingStream = true
        _isPlaying.value = false
        _isBuffering.value = autoStart
        player.playWhenReady = false
        player.pause()
        player.stop()
        player.clearMediaItems()

        loadJob = scope.launch {
            try {
                // Ensure any background CacheWriter writing to this exact SimpleCache key releases
                // its file lock before ExoPlayer opens the same cache key.
                awaitAndCancelPrebufferWriter(track.videoId)

                if (retryBackoffMs > 0L) {
                    delay(retryBackoffMs)
                } else if (debounceUncachedMs > 0L && fastCachedStream == null) {
                    // Micro-coalesce rapid back-to-back Next/Prev taps on uncached songs
                    delay(debounceUncachedMs)
                }
                if (!isActive || generation != loadGeneration) return@launch

                val stream = fastCachedStream ?: musicRepository.resolveAudioStream(
                    videoId = track.videoId,
                    quality = _audioQuality.value,
                    forceRefresh = forceRefresh
                )
                if (!isActive || generation != loadGeneration) return@launch
                if (stream == null) {
                    isResolvingStream = false
                    _isPlaying.value = false
                    _isBuffering.value = false
                    _errorMessage.value = "Could not load audio stream for ${track.title}"
                    return@launch
                }

                // Re-check in case another CacheWriter existed
                awaitAndCancelPrebufferWriter(track.videoId)
                if (!isActive || generation != loadGeneration) return@launch

                val effectiveStartPos = pendingSeekWhileResolvingMs ?: resumePositionMs
                pendingSeekWhileResolvingMs = null
                val shouldStart = pendingAutoStart
                isResolvingStream = false

                startExoPlayerWithResolvedStream(
                    track = track,
                    stream = stream,
                    startPositionMs = effectiveStartPos,
                    shouldStart = shouldStart,
                    shouldPopulateRadio = fetchRadioIfNeeded ||
                        (queueManager.isAutoplayEnabled.value && queueManager.remainingCount() <= 2)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to start music track ${track.videoId}: ${e.message}")
                if (generation == loadGeneration) {
                    isResolvingStream = false
                    _isPlaying.value = false
                    _isBuffering.value = false
                    _errorMessage.value = "Playback error: ${e.message ?: "Unknown error"}"
                }
            }
        }
    }

    private fun startExoPlayerWithResolvedStream(
        track: MusicTrack,
        stream: ResolvedMusicStream,
        startPositionMs: Long,
        shouldStart: Boolean,
        shouldPopulateRadio: Boolean
    ) {
        if (stream.durationMs > 0L) {
            _durationMs.value = stream.durationMs
            activeTrack = track.copy(durationMs = stream.durationMs)
        }
        val mediaItem = buildMediaItem(track, stream)
        if (shouldStart) {
            mediaAudioCoordinator.onMusicPlaybackStarted()
        }
        _isBuffering.value = shouldStart
        syncExoPlayerRepeatMode()
        player.setMediaItem(mediaItem, startPositionMs)
        player.playbackParameters = PlaybackParameters(_playbackSpeed.value)
        player.playWhenReady = shouldStart
        player.prepare()

        // Proactively arm native Media3 gapless lookahead + warm upcoming queue tracks
        scheduleUpcomingPrefetch()

        // Load Lyrics, Related & Smart Radio in parallel without delaying audio start
        fetchTrackCompanions(
            track = track,
            shouldPopulateRadio = shouldPopulateRadio
        )
    }

    /**
     * Synchronizes ExoPlayer's index-1 lookahead slot immediately on queue mutations
     * (e.g., Play Next, reorder, remove, shuffle, repeat mode change) and kicks off background
     * URL + audio pre-buffering for any newly surfaced upcoming tracks.
     */
    private fun syncLookaheadAndSchedulePrefetch() {
        if (!isResolvingStream && activeTrack != null && player.mediaItemCount >= 1) {
            val desiredNext = resolveDesiredLookaheadTrack()
            if (desiredNext == null) {
                clearArmedLookaheadSlot()
            } else if (armedLookaheadVideoId != desiredNext.videoId) {
                val cachedNext = musicRepository.peekResolvedAudioStream(desiredNext.videoId, _audioQuality.value)
                if (cachedNext != null && activeCacheWriterHandles[desiredNext.videoId] == null) {
                    armLookaheadMediaItem(desiredNext, cachedNext)
                } else {
                    // Clear stale lookahead item immediately so an old song can never auto-advance
                    // while the new "Play Next" song resolves in scheduleUpcomingPrefetch()
                    clearArmedLookaheadSlot()
                }
            }
        }
        scheduleUpcomingPrefetch()
    }

    private fun resolveDesiredLookaheadTrack(): MusicTrack? {
        if (_sleepAtEndOfTrack.value) return null
        if (queueManager.repeatMode.value == MusicRepeatMode.ONE) return null
        val current = activeTrack ?: return null
        val next = queueManager.peekNext(isAutoAdvance = true) ?: return null
        // When Repeat ALL wraps a 1-track queue onto itself, handle via single-item repeat/ended
        // rather than duplicating the identical MediaId at index 0 and index 1.
        if (next.videoId == current.videoId && queueManager.queue.value.size <= 1) return null
        return next
    }

    private fun clearArmedLookaheadSlot() {
        armedLookaheadVideoId = null
        if (!isResolvingStream && player.mediaItemCount > 1) {
            player.removeMediaItems(1, player.mediaItemCount)
        }
    }

    private fun armLookaheadMediaItem(nextTrack: MusicTrack, nextStream: ResolvedMusicStream) {
        if (isResolvingStream) return
        val current = activeTrack ?: return
        if (player.mediaItemCount == 0 || player.getMediaItemAt(0).mediaId != current.videoId) return
        if (armedLookaheadVideoId == nextTrack.videoId &&
            player.mediaItemCount >= 2 &&
            player.getMediaItemAt(1).mediaId == nextTrack.videoId
        ) {
            return
        }

        val nextItem = buildMediaItem(nextTrack, nextStream)
        if (player.mediaItemCount > 1) {
            player.replaceMediaItems(1, player.mediaItemCount, listOf(nextItem))
        } else {
            player.addMediaItem(nextItem)
        }
        armedLookaheadVideoId = nextTrack.videoId
    }

    /**
     * Background lookahead & prefetch pipeline so tapping Next / Auto-Advance starts in 0ms:
     * 1. Resolves `nextTrack` URL and arms it directly at index 1 in `ExoPlayer` so Media3 natively
     *    pre-buffers & pre-initializes the audio decoder for true gapless playback (zero CacheWriter contention).
     * 2. Warms TTL stream cache + opening audio bytes for `queue[i + 2]` and TTL URL cache for `queue[i - 1]`.
     */
    private fun scheduleUpcomingPrefetch() {
        prefetchJob?.cancel()
        val queue = queueManager.queue.value
        val idx = queueManager.currentIndex.value
        if (queue.isEmpty() || idx !in queue.indices) return

        val expectedGeneration = loadGeneration
        val quality = _audioQuality.value
        val lookaheadTrack = resolveDesiredLookaheadTrack()
        val manualNextTrack = queue.getOrNull(idx + 1)
        val primaryNextTrack = lookaheadTrack ?: manualNextTrack
        val afterNextTrack = queue.getOrNull(idx + 2)
        val prevTrack = queue.getOrNull(idx - 1)
        if (primaryNextTrack == null && afterNextTrack == null && prevTrack == null) return

        prefetchJob = scope.launch(ioDispatcher) {
            // Brief breather only while current track is still doing its initial startup buffer
            val needsBreather = withContext(mainDispatcher) {
                isResolvingStream || player.playbackState == Player.STATE_BUFFERING
            }
            if (needsBreather) {
                delay(280L)
            }

            if (primaryNextTrack != null && isActive) {
                prefetchTrackArtwork(primaryNextTrack.thumbnailUrl)
                val resolvedNext = musicRepository.prefetchAudioStream(primaryNextTrack.videoId, quality)
                if (resolvedNext != null && isActive) {
                    val armedNatively = withContext(mainDispatcher) {
                        if (expectedGeneration == loadGeneration &&
                            !isResolvingStream &&
                            resolveDesiredLookaheadTrack()?.videoId == primaryNextTrack.videoId
                        ) {
                            awaitAndCancelPrebufferWriter(primaryNextTrack.videoId)
                            armLookaheadMediaItem(primaryNextTrack, resolvedNext)
                            true
                        } else {
                            false
                        }
                    }
                    // Only run standalone CacheWriter if the track was NOT armed into ExoPlayer
                    // (e.g., Repeat ONE mode where manual skip still benefits from prebuffered bytes).
                    if (!armedNatively && !resolvedNext.isLocalFile && isActive) {
                        prebufferOpeningBytes(primaryNextTrack.videoId, resolvedNext.uri)
                    }
                }
            }

            if (afterNextTrack != null && afterNextTrack.videoId != primaryNextTrack?.videoId && isActive) {
                prefetchTrackArtwork(afterNextTrack.thumbnailUrl)
                val resolvedAfterNext = musicRepository.prefetchAudioStream(afterNextTrack.videoId, quality)
                if (resolvedAfterNext != null && !resolvedAfterNext.isLocalFile && isActive) {
                    prebufferOpeningBytes(afterNextTrack.videoId, resolvedAfterNext.uri)
                }
            }

            if (prevTrack != null &&
                prevTrack.videoId != primaryNextTrack?.videoId &&
                prevTrack.videoId != afterNextTrack?.videoId &&
                isActive
            ) {
                musicRepository.prefetchAudioStream(prevTrack.videoId, quality)
            }
        }
    }

    private fun prefetchTrackArtwork(url: String) {
        if (url.isBlank()) return
        runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .build()
            SingletonImageLoader.get(context).enqueue(request)
        }
    }

    private suspend fun awaitAndCancelPrebufferWriter(videoId: String) {
        val handle = activeCacheWriterHandles.remove(videoId) ?: return
        runCatching { handle.writer.cancel() }
        handle.job.cancel()
        withTimeoutOrNull(120L) {
            runCatching { handle.job.join() }
        }
    }

    private fun cancelAllPrebufferWriters() {
        val keys = activeCacheWriterHandles.keys.toList()
        for (key in keys) {
            val handle = activeCacheWriterHandles.remove(key) ?: continue
            runCatching { handle.writer.cancel() }
            handle.job.cancel()
        }
    }

    private suspend fun prebufferOpeningBytes(videoId: String, streamUrl: String) {
        if (prebufferedVideoIds.contains(videoId)) return
        if (videoId == activeTrack?.videoId || videoId == armedLookaheadVideoId) return

        withContext(ioDispatcher) {
            val currentJob = coroutineContext[Job] ?: return@withContext
            val cacheDataSource = runCatching {
                musicDataSourceFactory.createDataSource() as? CacheDataSource
            }.getOrNull() ?: return@withContext

            val dataSpec = DataSpec.Builder()
                .setUri(Uri.parse(streamUrl))
                .setPosition(0L)
                .setLength(PREBUFFER_HEAD_BYTES)
                .build()

            val writer = CacheWriter(cacheDataSource, dataSpec, null, null)
            val handle = ActivePrebufferHandle(writer = writer, job = currentJob)
            val existing = activeCacheWriterHandles.putIfAbsent(videoId, handle)
            if (existing != null) return@withContext

            val completionHandle = currentJob.invokeOnCompletion {
                writer.cancel()
                activeCacheWriterHandles.remove(videoId, handle)
            }
            try {
                writer.cache()
                synchronized(prebufferedVideoIds) {
                    if (prebufferedVideoIds.size >= MAX_PREBUFFERED_IDS) {
                        val first = prebufferedVideoIds.firstOrNull()
                        if (first != null) prebufferedVideoIds.remove(first)
                    }
                    prebufferedVideoIds.add(videoId)
                }
            } catch (e: CancellationException) {
                writer.cancel()
                throw e
            } catch (e: Exception) {
                // Non-fatal: stream URL is still cached in MusicRepositoryImpl
                PTLog.d(TAG, "Prebuffer skipped for $videoId: ${e.message}")
            } finally {
                activeCacheWriterHandles.remove(videoId, handle)
                completionHandle.dispose()
            }
        }
    }

    private fun fetchTrackCompanions(track: MusicTrack, shouldPopulateRadio: Boolean) {
        metadataJob?.cancel()
        _lyrics.value = null
        _relatedShelves.value = emptyList()
        _isLyricsLoading.value = true
        _isRelatedLoading.value = true

        metadataJob = scope.launch {
            try {
                val next = musicRepository.fetchNext(track.videoId)
                if (next.radioTracks.isNotEmpty()) {
                    recommendationEngine.recordCoPlaySuggestions(track.videoId, next.radioTracks)
                    if (shouldPopulateRadio) {
                        val filtered = next.radioTracks.filterNot { it.videoId == track.videoId }
                        queueManager.appendAutoplayTracks(filtered)
                        syncLookaheadAndSchedulePrefetch()
                    }
                } else if (shouldPopulateRadio) {
                    fetchAndAppendAutoplay(track, autoPlayNext = false)
                }

                // Fetch Lyrics
                val lyricsId = next.lyricsBrowseId
                if (!lyricsId.isNullOrBlank()) {
                    _lyrics.value = runCatching { musicRepository.fetchLyrics(lyricsId) }.getOrNull()
                }
                _isLyricsLoading.value = false

                // Fetch Related
                val relatedId = next.relatedBrowseId
                if (!relatedId.isNullOrBlank()) {
                    _relatedShelves.value = runCatching { musicRepository.fetchRelated(relatedId) }.getOrDefault(emptyList())
                }
                _isRelatedLoading.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Track companions fetch failed: ${e.message}")
                _isLyricsLoading.value = false
                _isRelatedLoading.value = false
            }
        }
    }

    private fun fetchAndAppendAutoplay(seedTrack: MusicTrack, autoPlayNext: Boolean) {
        if (autoPlayNext) {
            pendingAutoPlayAfterAutoplayFetch = true
        }
        if (_isAutoplayLoading.value) return
        autoplayJob?.cancel()
        _isAutoplayLoading.value = true
        val expectedGeneration = loadGeneration

        autoplayJob = scope.launch {
            try {
                val exclude = sessionPlayedIds + queueManager.queue.value.map { it.videoId }
                val suggestions = recommendationEngine.getAutoplaySuggestions(
                    seedTrack = seedTrack,
                    excludeVideoIds = exclude,
                    limit = 15
                )
                if (!isActive || expectedGeneration != loadGeneration) return@launch
                if (suggestions.isNotEmpty()) {
                    queueManager.appendAutoplayTracks(suggestions)
                    val shouldAdvance = pendingAutoPlayAfterAutoplayFetch
                    pendingAutoPlayAfterAutoplayFetch = false
                    if (shouldAdvance) {
                        val next = queueManager.next(isAutoAdvance = true)
                        if (next != null) {
                            loadAndPlayTrack(next, forceRefresh = false, fetchRadioIfNeeded = false)
                        }
                    } else {
                        syncLookaheadAndSchedulePrefetch()
                    }
                } else {
                    pendingAutoPlayAfterAutoplayFetch = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingAutoPlayAfterAutoplayFetch = false
                PTLog.w(TAG, "Autoplay fetch failed: ${e.message}")
            } finally {
                if (expectedGeneration == loadGeneration) {
                    _isAutoplayLoading.value = false
                }
            }
        }
    }

    private fun handleTrackEnded() {
        recordActiveTrackSignalIfNeeded(forceCompleted = true)
        if (_sleepAtEndOfTrack.value) {
            _sleepAtEndOfTrack.value = false
            syncExoPlayerRepeatMode()
            pause()
            return
        }
        skipToNext(isAutoAdvance = true)
    }

    private fun recordActiveTrackSignalIfNeeded(forceCompleted: Boolean = false) {
        if (isResolvingStream && !forceCompleted) return
        val track = activeTrack ?: return
        val duration = _durationMs.value.takeIf { it > 0L } ?: track.durationMs
        val pos = if (forceCompleted) duration else player.currentPosition.coerceAtLeast(0L)
        val completion = when {
            forceCompleted -> 1.0f
            duration > 0L -> (pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            pos >= 25_000L -> 0.5f
            else -> 0.1f
        }
        // Only record if user actually started playing or skipped after loading
        if (pos < 1_500L && !forceCompleted) return

        scope.launch {
            val isHistoryPaused = isMusicHistorySuppressed()
            recommendationEngine.recordPlaybackSignal(
                track = track,
                completionRatio = completion,
                isIncognito = isHistoryPaused
            )
        }
    }

    private fun observeLikeStatusForTrack(videoId: String) {
        likeObserverJob?.cancel()
        likeObserverJob = scope.launch {
            musicRepository.observeLikeStatus(videoId).collect { status ->
                _currentLikeStatus.value = status
            }
        }
    }

    private fun startPositionPolling() {
        if (positionJob?.isActive == true) return
        positionJob = scope.launch {
            while (isActive) {
                _positionMs.value = player.currentPosition.coerceAtLeast(0L)
                _bufferedPositionMs.value = player.bufferedPosition.coerceAtLeast(0L)
                val dur = player.duration
                if (dur > 0L) _durationMs.value = dur
                delay(500L)
            }
        }
    }

    private fun stopPositionPolling() {
        positionJob?.cancel()
        positionJob = null
    }

    private fun ensureMusicServiceRunning() {
        runCatching {
            val intent = Intent(context, MusicPlaybackService::class.java)
            context.startService(intent)
        }.onFailure { e ->
            PTLog.w(TAG, "Could not start MusicPlaybackService directly: ${e.message}")
        }
    }

    fun release() {
        stopPositionPolling()
        releaseLoudnessEnhancer()
        loadJob?.cancel()
        metadataJob?.cancel()
        autoplayJob?.cancel()
        prefetchJob?.cancel()
        warmCandidatesJob?.cancel()
        cancelAllPrebufferWriters()
        sleepTimerJob?.cancel()
        likeObserverJob?.cancel()
        player.removeListener(playerListener)
    }

    companion object {
        private const val TAG = "MusicPlaybackManager"
        private const val MUSIC_CACHE_DIR_NAME = "music_audio_cache"
        private const val PREBUFFER_HEAD_BYTES = 384L * 1024L // 384 KB (~18-24 seconds of audio)
        private const val MAX_PREBUFFERED_IDS = 24
        private const val LOUDNESS_NORMALIZATION_GAIN_MB = 300 // +3.0 dB clean headroom gain
        private const val MAX_AUTO_RECOVERY_ATTEMPTS = 2
        private const val RAPID_SKIP_WINDOW_MS = 260L
        private const val RAPID_SKIP_DEBOUNCE_MS = 65L
    }
}
