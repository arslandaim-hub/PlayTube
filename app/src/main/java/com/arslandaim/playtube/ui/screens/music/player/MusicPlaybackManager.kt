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
import com.arslandaim.playtube.domain.music.MediaAudioCoordinator
import com.arslandaim.playtube.domain.music.MusicRecommendationEngine
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicLyrics
import com.arslandaim.playtube.domain.model.music.MusicShelf
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.services.MusicPlaybackService
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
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
import java.io.File
import java.util.Collections
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Isolated audio playback manager for PlayTube Music.
 * Owns its own @MusicPlayer ExoPlayer, MusicQueueManager, lyrics/related loading,
 * endless radio autoplay, proactive queue prefetching & pre-buffering,
 * sleep timer, and behavioral taste signals.
 */
@OptIn(UnstableApi::class)
@Singleton
class MusicPlaybackManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @MusicPlayer val player: ExoPlayer,
    @MusicDataSource private val musicDataSourceFactory: DataSource.Factory,
    @MusicCache private val musicCacheProvider: Provider<SimpleCache>,
    val queueManager: MusicQueueManager,
    private val musicRepository: MusicRepository,
    private val recommendationEngine: MusicRecommendationEngine,
    private val mediaAudioCoordinator: MediaAudioCoordinator,
    private val preferencesManager: PreferencesManager
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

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
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var likeObserverJob: Job? = null

    private var activeTrack: MusicTrack? = null
    private var retriedExpiredStream = false
    private var loadGeneration: Long = 0L
    private var isResolvingStream: Boolean = false
    private var pendingAutoStart: Boolean = true
    private var pendingAutoPlayAfterAutoplayFetch: Boolean = false
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var loudnessSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private val sessionPlayedIds = LinkedHashSet<String>()
    private val prebufferedVideoIds = Collections.synchronizedSet(LinkedHashSet<String>())

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isResolvingStream && isPlaying) return
            _isPlaying.value = isPlaying
            if (isPlaying) {
                mediaAudioCoordinator.onMusicPlaybackStarted()
                startPositionPolling()
            } else {
                stopPositionPolling()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isResolvingStream) {
                // Keep buffering indicator active while stopping the previous track and resolving the next stream
                _isBuffering.value = true
                return
            }
            _isBuffering.value = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_READY) {
                val dur = player.duration
                if (dur > 0L) _durationMs.value = dur
                _errorMessage.value = null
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
            val track = activeTrack
            if (track != null && !retriedExpiredStream) {
                retriedExpiredStream = true
                loadAndPlayTrack(track, forceRefresh = true, fetchRadioIfNeeded = false)
            } else {
                _isBuffering.value = false
                _errorMessage.value = "Playback failed. Tap retry or skip to next track."
            }
        }
    }

    init {
        player.addListener(playerListener)
        mediaAudioCoordinator.registerMusicPauser {
            scope.launch(Dispatchers.Main.immediate) {
                if (player.isPlaying) {
                    player.pause()
                }
            }
        }
        observePersistedMusicSettings()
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
        recordActiveTrackSignalIfNeeded()
        val track = queueManager.jumpTo(index) ?: return
        _isSuspendedForVideoMode.value = false
        loadAndPlayTrack(track, forceRefresh = false, fetchRadioIfNeeded = false)
    }

    fun playNext(track: MusicTrack) {
        if (queueManager.queue.value.isEmpty()) {
            playTrack(track, expandPlayer = false)
        } else {
            queueManager.playNext(track)
            scheduleUpcomingPrefetch()
        }
    }

    fun addToQueue(track: MusicTrack) {
        if (queueManager.queue.value.isEmpty()) {
            playTrack(track, expandPlayer = false)
        } else {
            queueManager.addToQueue(track)
            scheduleUpcomingPrefetch()
        }
    }

    fun removeFromQueue(index: Int) {
        val wasPlaying = if (isResolvingStream) pendingAutoStart else player.isPlaying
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
            scheduleUpcomingPrefetch()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        queueManager.moveItem(fromIndex, toIndex)
        scheduleUpcomingPrefetch()
    }

    fun togglePlayPause() {
        if (isResolvingStream) {
            if (pendingAutoStart) pause() else resume()
            return
        }
        if (player.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun pause() {
        pendingAutoStart = false
        player.pause()
    }

    fun resume() {
        _isSuspendedForVideoMode.value = false
        pendingAutoStart = true
        if (isResolvingStream) {
            return
        }
        if (player.playbackState == Player.STATE_IDLE && activeTrack != null) {
            loadAndPlayTrack(activeTrack!!, forceRefresh = false, fetchRadioIfNeeded = false)
            return
        }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            _positionMs.value = 0L
        }
        mediaAudioCoordinator.onMusicPlaybackStarted()
        player.play()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _durationMs.value.coerceAtLeast(0L))
        if (!isResolvingStream) {
            player.seekTo(clamped)
        }
        _positionMs.value = clamped
    }

    fun skipToNext(isAutoAdvance: Boolean = false) {
        recordActiveTrackSignalIfNeeded()
        val next = queueManager.next(isAutoAdvance)
        if (next != null) {
            loadAndPlayTrack(next, forceRefresh = false, fetchRadioIfNeeded = false)
        } else if (queueManager.isAutoplayEnabled.value && activeTrack != null) {
            fetchAndAppendAutoplay(activeTrack!!, autoPlayNext = true)
        }
    }

    fun skipToPrevious() {
        val currentPosition = if (isResolvingStream) 0L else player.currentPosition
        when (val action = queueManager.previous(currentPosition)) {
            MusicQueueManager.PreviousAction.RestartCurrent -> {
                if (!isResolvingStream) {
                    seekTo(0L)
                    if (!player.isPlaying) resume()
                }
            }
            is MusicQueueManager.PreviousAction.SwitchTo -> {
                recordActiveTrackSignalIfNeeded()
                loadAndPlayTrack(action.track, forceRefresh = false, fetchRadioIfNeeded = false)
            }
            MusicQueueManager.PreviousAction.None -> Unit
        }
    }

    fun retryCurrent() {
        activeTrack?.let { loadAndPlayTrack(it, forceRefresh = true, fetchRadioIfNeeded = false) }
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
        pendingAutoStart = false
        if (player.isPlaying) {
            player.pause()
        }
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
        pendingAutoPlayAfterAutoplayFetch = false
        stopPositionPolling()
        loadJob?.cancel()
        metadataJob?.cancel()
        autoplayJob?.cancel()
        prefetchJob?.cancel()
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
        scheduleUpcomingPrefetch()
    }
    fun cycleRepeatMode() = queueManager.cycleRepeatMode()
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
        val current = activeTrack ?: return
        val resumePos = player.currentPosition
        val wasPlaying = player.isPlaying
        loadAndPlayTrack(
            track = current,
            forceRefresh = false,
            fetchRadioIfNeeded = false,
            resumePositionMs = resumePos,
            autoStart = wasPlaying
        )
    }

    suspend fun getAudioCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, MUSIC_CACHE_DIR_NAME)
        if (!cacheDir.exists()) return@withContext 0L
        cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    suspend fun clearAudioCache(): Long = withContext(Dispatchers.IO) {
        withContext(Dispatchers.Main) {
            prefetchJob?.cancel()
            prefetchJob = null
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
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingMs.value = null
        _sleepAtEndOfTrack.value = false
    }

    fun getAudioSessionId(): Int = player.audioSessionId

    private fun loadAndPlayTrack(
        track: MusicTrack,
        forceRefresh: Boolean,
        fetchRadioIfNeeded: Boolean,
        resumePositionMs: Long = 0L,
        autoStart: Boolean = true
    ) {
        loadJob?.cancel()
        prefetchJob?.cancel()
        autoplayJob?.cancel()
        pendingAutoPlayAfterAutoplayFetch = false
        _isAutoplayLoading.value = false
        stopPositionPolling()

        val generation = ++loadGeneration
        isResolvingStream = true
        pendingAutoStart = autoStart
        activeTrack = track
        retriedExpiredStream = forceRefresh
        sessionPlayedIds.add(track.videoId)
        _errorMessage.value = null
        _isPlaying.value = false
        _isBuffering.value = true
        _positionMs.value = resumePositionMs
        _bufferedPositionMs.value = 0L
        _durationMs.value = track.durationMs

        // Immediately silence & clear previous track so old audio never keeps playing while the next stream resolves
        player.playWhenReady = false
        player.pause()
        player.stop()
        player.clearMediaItems()

        observeLikeStatusForTrack(track.videoId)
        ensureMusicServiceRunning()

        loadJob = scope.launch {
            try {
                val stream = musicRepository.resolveAudioStream(
                    videoId = track.videoId,
                    quality = _audioQuality.value,
                    forceRefresh = forceRefresh
                )
                if (!isActive || generation != loadGeneration) return@launch
                if (stream == null) {
                    isResolvingStream = false
                    _isBuffering.value = false
                    _errorMessage.value = "Could not load audio stream for ${track.title}"
                    return@launch
                }

                if (stream.durationMs > 0L) {
                    _durationMs.value = stream.durationMs
                    activeTrack = track.copy(durationMs = stream.durationMs)
                }

                val mediaMetadata = MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setArtworkUri(track.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
                    .build()

                val mediaItem = MediaItem.Builder()
                    .setMediaId(track.videoId)
                    .setUri(stream.uri)
                    .setMediaMetadata(mediaMetadata)
                    .build()

                if (!isActive || generation != loadGeneration) return@launch
                val shouldStart = pendingAutoStart
                if (shouldStart) {
                    mediaAudioCoordinator.onMusicPlaybackStarted()
                }
                isResolvingStream = false
                player.setMediaItem(mediaItem, resumePositionMs)
                player.playbackParameters = PlaybackParameters(_playbackSpeed.value)
                player.playWhenReady = shouldStart
                player.prepare()

                // Proactively warm upcoming tracks (stream URL + opening audio bytes into @MusicCache)
                scheduleUpcomingPrefetch()

                // Load Lyrics, Related & Smart Radio in parallel without delaying audio start
                fetchTrackCompanions(
                    track = track,
                    shouldPopulateRadio = fetchRadioIfNeeded || (queueManager.isAutoplayEnabled.value && queueManager.remainingCount() <= 2)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to start music track ${track.videoId}: ${e.message}")
                if (generation == loadGeneration) {
                    isResolvingStream = false
                    _isBuffering.value = false
                    _errorMessage.value = "Playback error: ${e.message ?: "Unknown error"}"
                }
            }
        }
    }

    /**
     * Background prefetch pipeline so tapping Next / Auto-Advance starts near-instantly:
     * 1. Resolves next track URL + pre-buffers opening 384 KB into @MusicCache via CacheWriter.
     * 2. Warms TTL stream cache for queue[i + 2] and queue[i - 1].
     */
    private fun scheduleUpcomingPrefetch() {
        prefetchJob?.cancel()
        val queue = queueManager.queue.value
        val idx = queueManager.currentIndex.value
        if (queue.isEmpty() || idx !in queue.indices) return

        val quality = _audioQuality.value
        val nextTrack = queue.getOrNull(idx + 1)
        val afterNextTrack = queue.getOrNull(idx + 2)
        val prevTrack = queue.getOrNull(idx - 1)
        if (nextTrack == null && afterNextTrack == null && prevTrack == null) return

        prefetchJob = scope.launch(Dispatchers.IO) {
            // Brief breather so current track's initial audio handshake gets full bandwidth
            delay(350L)

            if (nextTrack != null && isActive) {
                prefetchTrackArtwork(nextTrack.thumbnailUrl)
                val resolvedNext = musicRepository.prefetchAudioStream(nextTrack.videoId, quality)
                if (resolvedNext != null && !resolvedNext.isLocalFile && isActive) {
                    prebufferOpeningBytes(nextTrack.videoId, resolvedNext.uri)
                }
            }

            if (afterNextTrack != null && isActive) {
                prefetchTrackArtwork(afterNextTrack.thumbnailUrl)
                musicRepository.prefetchAudioStream(afterNextTrack.videoId, quality)
            }
            if (prevTrack != null && isActive) {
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

    private suspend fun prebufferOpeningBytes(videoId: String, streamUrl: String) {
        if (prebufferedVideoIds.contains(videoId)) return
        withContext(Dispatchers.IO) {
            val cacheDataSource = runCatching {
                musicDataSourceFactory.createDataSource() as? CacheDataSource
            }.getOrNull() ?: return@withContext

            val dataSpec = DataSpec.Builder()
                .setUri(Uri.parse(streamUrl))
                .setPosition(0L)
                .setLength(PREBUFFER_HEAD_BYTES)
                .build()

            val writer = CacheWriter(cacheDataSource, dataSpec, null, null)
            val completionHandle = coroutineContext[Job]?.invokeOnCompletion {
                writer.cancel()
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
                completionHandle?.dispose()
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
                        scheduleUpcomingPrefetch()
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
                        scheduleUpcomingPrefetch()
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
    }
}
