/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.arslandaim.playtube.data.local.PreferencesManager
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Isolated audio playback manager for PlayTube Music.
 * Owns its own @MusicPlayer ExoPlayer, MusicQueueManager, lyrics/related loading,
 * endless radio autoplay, sleep timer, and behavioral taste signals.
 */
@OptIn(UnstableApi::class)
@Singleton
class MusicPlaybackManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @MusicPlayer val player: ExoPlayer,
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

    private var loadJob: Job? = null
    private var metadataJob: Job? = null
    private var autoplayJob: Job? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var likeObserverJob: Job? = null

    private var activeTrack: MusicTrack? = null
    private var retriedExpiredStream = false
    private val sessionPlayedIds = LinkedHashSet<String>()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            if (isPlaying) {
                mediaAudioCoordinator.onMusicPlaybackStarted()
                startPositionPolling()
            } else {
                stopPositionPolling()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _isBuffering.value = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_READY) {
                val dur = player.duration
                if (dur > 0L) _durationMs.value = dur
                _errorMessage.value = null
            } else if (playbackState == Player.STATE_ENDED) {
                handleTrackEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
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
        loadAndPlayTrack(track, forceRefresh = false, fetchRadioIfNeeded = false)
    }

    fun playNext(track: MusicTrack) {
        if (queueManager.queue.value.isEmpty()) {
            playTrack(track, expandPlayer = false)
        } else {
            queueManager.playNext(track)
        }
    }

    fun addToQueue(track: MusicTrack) {
        if (queueManager.queue.value.isEmpty()) {
            playTrack(track, expandPlayer = false)
        } else {
            queueManager.addToQueue(track)
        }
    }

    fun removeFromQueue(index: Int) {
        val replacement = queueManager.removeAt(index)
        if (queueManager.queue.value.isEmpty()) {
            stopAndDismiss()
        } else if (replacement != null) {
            loadAndPlayTrack(replacement, forceRefresh = false, fetchRadioIfNeeded = false)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        queueManager.moveItem(fromIndex, toIndex)
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun pause() {
        player.pause()
    }

    fun resume() {
        if (player.playbackState == Player.STATE_IDLE && activeTrack != null) {
            loadAndPlayTrack(activeTrack!!, forceRefresh = false, fetchRadioIfNeeded = false)
            return
        }
        mediaAudioCoordinator.onMusicPlaybackStarted()
        player.play()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _durationMs.value.coerceAtLeast(0L))
        player.seekTo(clamped)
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
        when (val action = queueManager.previous(player.currentPosition)) {
            MusicQueueManager.PreviousAction.RestartCurrent -> {
                seekTo(0L)
                if (!player.isPlaying) resume()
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
            _isPlayerExpanded.value = true
        }
    }

    fun minimizePlayer() {
        _isPlayerExpanded.value = false
    }

    fun stopAndDismiss() {
        recordActiveTrackSignalIfNeeded()
        loadJob?.cancel()
        metadataJob?.cancel()
        autoplayJob?.cancel()
        cancelSleepTimer()
        player.stop()
        player.clearMediaItems()
        queueManager.clear()
        activeTrack = null
        _isPlaying.value = false
        _isBuffering.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        _isPlayerExpanded.value = false
        _isMiniPlayerVisible.value = false
        _lyrics.value = null
        _relatedShelves.value = emptyList()
        _errorMessage.value = null
        runCatching {
            context.stopService(Intent(context, MusicPlaybackService::class.java))
        }
    }

    fun toggleShuffle() = queueManager.toggleShuffle()
    fun cycleRepeatMode() = queueManager.cycleRepeatMode()
    fun setAutoplayEnabled(enabled: Boolean) {
        queueManager.setAutoplayEnabled(enabled)
        if (enabled && queueManager.remainingCount() <= 2) {
            activeTrack?.let { fetchAndAppendAutoplay(it, autoPlayNext = false) }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _playbackSpeed.value = clamped
        player.playbackParameters = PlaybackParameters(clamped)
    }

    fun setAudioQuality(quality: MusicAudioQuality) {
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
            val incognito = runCatching { preferencesManager.isHistoryEnabled.first().not() }.getOrDefault(false)
            recommendationEngine.recordLikeChange(track, status, isIncognito = incognito)
        }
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
        activeTrack = track
        retriedExpiredStream = forceRefresh
        sessionPlayedIds.add(track.videoId)
        _errorMessage.value = null
        _isBuffering.value = true
        _positionMs.value = resumePositionMs
        _durationMs.value = track.durationMs

        observeLikeStatusForTrack(track.videoId)
        ensureMusicServiceRunning()

        loadJob = scope.launch {
            try {
                val stream = musicRepository.resolveAudioStream(
                    videoId = track.videoId,
                    quality = _audioQuality.value,
                    forceRefresh = forceRefresh
                )
                if (stream == null) {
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

                mediaAudioCoordinator.onMusicPlaybackStarted()
                player.setMediaItem(mediaItem, resumePositionMs)
                player.playbackParameters = PlaybackParameters(_playbackSpeed.value)
                player.prepare()
                player.playWhenReady = autoStart

                // Load Lyrics, Related & Smart Radio in parallel without delaying audio start
                fetchTrackCompanions(track, shouldPopulateRadio = fetchRadioIfNeeded || (queueManager.isAutoplayEnabled.value && queueManager.remainingCount() <= 2))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to start music track ${track.videoId}: ${e.message}")
                _isBuffering.value = false
                _errorMessage.value = "Playback error: ${e.message ?: "Unknown error"}"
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
        if (_isAutoplayLoading.value) return
        autoplayJob?.cancel()
        _isAutoplayLoading.value = true

        autoplayJob = scope.launch {
            try {
                val exclude = sessionPlayedIds + queueManager.queue.value.map { it.videoId }
                val suggestions = recommendationEngine.getAutoplaySuggestions(
                    seedTrack = seedTrack,
                    excludeVideoIds = exclude,
                    limit = 15
                )
                if (suggestions.isNotEmpty()) {
                    queueManager.appendAutoplayTracks(suggestions)
                    if (autoPlayNext) {
                        val next = queueManager.next(isAutoAdvance = true)
                        if (next != null) {
                            loadAndPlayTrack(next, forceRefresh = false, fetchRadioIfNeeded = false)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Autoplay fetch failed: ${e.message}")
            } finally {
                _isAutoplayLoading.value = false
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
            val isHistoryPaused = runCatching { !preferencesManager.isHistoryEnabled.first() }.getOrDefault(false)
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
        loadJob?.cancel()
        metadataJob?.cancel()
        autoplayJob?.cancel()
        sleepTimerJob?.cancel()
        likeObserverJob?.cancel()
        player.removeListener(playerListener)
    }

    companion object {
        private const val TAG = "MusicPlaybackManager"
    }
}
