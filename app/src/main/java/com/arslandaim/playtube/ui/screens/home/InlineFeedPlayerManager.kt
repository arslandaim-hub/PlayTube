/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.ui.screens.player.MiniPlayerManager
import com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight, single-decoder inline video playback controller for the Home feed.
 *
 * - Shares PlayTube's 200 MB Media3 SimpleCache + adaptive SABRDataSource so bytes pre-warmed
 *   by PlaybackPrefetcher play immediately without extra network round-trips.
 * - Starts muted by default (`volume = 0f`, zero audio focus contention) and requests platform
 *   AudioFocus only when explicitly unmuted by the user.
 * - Immediately releases media buffers and hardware decoders (`stop() + clearMediaItems()`)
 *   whenever the card scrolls away, the user switches tabs, or the full/mini player opens.
 */
@OptIn(UnstableApi::class)
@Singleton
class InlineFeedPlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val videoRepository: VideoRepository,
    private val dataSourceFactory: DataSource.Factory,
    private val bandwidthMeter: BandwidthMeter,
    private val preferencesManager: PreferencesManager,
    private val miniPlayerManager: MiniPlayerManager,
    private val connectivityObserver: ConnectivityObserver
) {
    companion object {
        private const val TAG = "InlineFeedPlayer"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false

    private var internalPlayer: ExoPlayer? = null
    private var loadJob: Job? = null
    private var progressJob: Job? = null

    private val _activeVideoId = MutableStateFlow<String?>(null)
    val activeVideoId: StateFlow<String?> = _activeVideoId.asStateFlow()

    private val _isFirstFrameRendered = MutableStateFlow(false)
    val isFirstFrameRendered: StateFlow<Boolean> = _isFirstFrameRendered.asStateFlow()

    private val _isMuted = MutableStateFlow(true)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _bufferedProgress = MutableStateFlow(0f)
    val bufferedProgress: StateFlow<Float> = _bufferedProgress.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    @Volatile
    private var isInlineEnabled: Boolean = true

    @Volatile
    private var isNetworkAvailable: Boolean = true

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                _isMuted.value = true
                internalPlayer?.volume = 0f
                hasAudioFocus = false
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!_isMuted.value) {
                    internalPlayer?.volume = 0.25f
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (!_isMuted.value) {
                    internalPlayer?.volume = 1f
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (_activeVideoId.value != null) {
                _isFirstFrameRendered.value = true
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> startProgressLoop()
                Player.STATE_ENDED -> stopInlinePlayback()
                Player.STATE_IDLE -> stopProgressLoop()
                else -> {}
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            PTLog.w(TAG, "Inline feed playback error (${error.errorCode}): ${error.message}")
            stopInlinePlayback()
        }
    }

    init {
        scope.launch {
            preferencesManager.isInlinePlaybackEnabled.collectLatest { enabled ->
                isInlineEnabled = enabled
                if (!enabled) {
                    stopInlinePlayback()
                }
            }
        }
        scope.launch {
            miniPlayerManager.visibilityState.collectLatest { visibility ->
                if (visibility != MiniPlayerVisibility.Hidden) {
                    stopInlinePlayback()
                }
            }
        }
        scope.launch {
            connectivityObserver.observe().collectLatest { status ->
                isNetworkAvailable = status == ConnectivityObserver.Status.Available
                if (!isNetworkAvailable) {
                    stopInlinePlayback()
                }
            }
        }
    }

    fun getOrCreatePlayer(): ExoPlayer {
        internalPlayer?.let { return it }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 10_000,
                /* bufferForPlaybackMs = */ 350,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .setBackBuffer(0, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .forceEnableMediaCodecAsynchronousQueueing()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                volume = if (_isMuted.value) 0f else 1f
                addListener(playerListener)
                internalPlayer = this
            }
    }

    fun startInlinePlayback(video: VideoItem) {
        val videoId = video.id
        if (videoId.isBlank() || video.isShort) return
        if (!isInlineEnabled || !isNetworkAvailable) return
        if (miniPlayerManager.visibilityState.value != MiniPlayerVisibility.Hidden) return
        if (_activeVideoId.value == videoId && internalPlayer?.playbackState != Player.STATE_IDLE) {
            return
        }

        val initialDurationMs = video.duration.coerceAtLeast(0L) * 1_000L
        val resumeRatio = (video.watchProgress ?: 0f).coerceIn(0f, 1f)
        val startPositionMs = if (resumeRatio in 0.02f..0.90f && video.duration > 10) {
            (initialDurationMs * resumeRatio).toLong()
        } else {
            0L
        }

        stopInlinePlayback()
        _activeVideoId.value = videoId
        _isFirstFrameRendered.value = false
        _durationMs.value = initialDurationMs
        _positionMs.value = startPositionMs
        _progress.value = if (initialDurationMs > 0L) {
            (startPositionMs.toFloat() / initialDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        _bufferedProgress.value = _progress.value

        loadJob = scope.launch {
            try {
                val bundle = withContext(Dispatchers.IO) {
                    videoRepository.getStreamBundle(videoId, forceRefresh = false)
                }
                if (_activeVideoId.value != videoId) return@launch
                if (bundle.isLive || bundle.isUpcoming || bundle.videoStreams.isEmpty()) {
                    stopInlinePlayback()
                    return@launch
                }

                val stream = selectInlineStream(bundle.videoStreams)
                if (stream == null || stream.format == "m3u8" || stream.format == "mpd") {
                    stopInlinePlayback()
                    return@launch
                }

                val exoPlayer = getOrCreatePlayer()
                val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
                    .setLoadOnlySelectedTracks(true)

                val videoSource = mediaSourceFactory.createMediaSource(
                    MediaItem.Builder()
                        .setUri(stream.url)
                        .setMediaId(videoId)
                        .build()
                )

                val audioUrl = bundle.lowBitrateAudioStreamUrl ?: bundle.bestAudioStreamUrl
                val finalSource = if (stream.isAdaptive && !audioUrl.isNullOrBlank()) {
                    val audioSource = mediaSourceFactory.createMediaSource(MediaItem.fromUri(audioUrl))
                    MergingMediaSource(/* adjustPeriodTimeOffsets = */ true, /* clipDurations = */ true, videoSource, audioSource)
                } else {
                    videoSource
                }

                if (!_isMuted.value) {
                    if (requestAudioFocus()) {
                        exoPlayer.volume = 1f
                    } else {
                        _isMuted.value = true
                        exoPlayer.volume = 0f
                    }
                } else {
                    exoPlayer.volume = 0f
                }

                exoPlayer.setMediaSource(finalSource, startPositionMs)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Failed to start inline playback for $videoId: ${e.message}")
                if (_activeVideoId.value == videoId) {
                    stopInlinePlayback()
                }
            }
        }
    }

    fun toggleMute() {
        val newMuted = !_isMuted.value
        _isMuted.value = newMuted
        val exoPlayer = internalPlayer
        if (newMuted) {
            exoPlayer?.volume = 0f
            abandonAudioFocus()
        } else {
            if (requestAudioFocus()) {
                exoPlayer?.volume = 1f
            } else {
                _isMuted.value = true
                exoPlayer?.volume = 0f
            }
        }
    }

    fun seekToFraction(fraction: Float) {
        val exoPlayer = internalPlayer ?: return
        if (_activeVideoId.value == null) return
        val clamped = fraction.coerceIn(0f, 1f)
        val rawDur = exoPlayer.duration
        val effectiveDur = if (rawDur > 0L) rawDur else _durationMs.value
        if (effectiveDur <= 0L) return

        val targetMs = (effectiveDur * clamped).toLong().coerceIn(0L, effectiveDur)
        _durationMs.value = effectiveDur
        _positionMs.value = targetMs
        _progress.value = clamped
        exoPlayer.seekTo(targetMs)
    }

    /**
     * Captures the exact inline playback timestamp for seamless handoff to the main player
     * and immediately releases the inline decoder/audio focus so there is zero overlap.
     */
    fun consumeHandoffPosition(videoId: String): Long? {
        if (_activeVideoId.value != videoId) {
            stopInlinePlayback()
            return null
        }
        val currentPos = internalPlayer?.currentPosition?.coerceAtLeast(0L) ?: _positionMs.value
        val hadRendered = _isFirstFrameRendered.value
        stopInlinePlayback()
        return if (hadRendered && currentPos > 500L) currentPos else null
    }

    fun stopInlinePlayback() {
        loadJob?.cancel()
        loadJob = null
        stopProgressLoop()
        abandonAudioFocus()
        _activeVideoId.value = null
        _isFirstFrameRendered.value = false
        _progress.value = 0f
        _bufferedProgress.value = 0f
        _positionMs.value = 0L
        _durationMs.value = 0L
        internalPlayer?.let { player ->
            player.playWhenReady = false
            player.stop()
            player.clearMediaItems()
        }
    }

    /**
     * Releases the underlying ExoPlayer and hardware decoders when the app is backgrounded
     * or under memory pressure. A new player is lazily created if inline playback resumes later.
     */
    fun releasePlayer() {
        stopInlinePlayback()
        val player = internalPlayer ?: return
        internalPlayer = null
        runCatching {
            player.removeListener(playerListener)
            player.release()
        }.onFailure {
            PTLog.w(TAG, "Error releasing inline ExoPlayer: ${it.message}")
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive && _activeVideoId.value != null) {
                val player = internalPlayer ?: break
                val rawDur = player.duration
                val dur = if (rawDur > 0L) rawDur else _durationMs.value
                val pos = player.currentPosition.coerceAtLeast(0L)
                val bufPos = player.bufferedPosition.coerceAtLeast(pos)
                if (dur > 0L) {
                    _durationMs.value = dur
                    _positionMs.value = pos.coerceAtMost(dur)
                    _progress.value = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    _bufferedProgress.value = (bufPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                }
                delay(250L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun selectInlineStream(streams: List<StreamItem>): StreamItem? {
        if (streams.isEmpty()) return null
        val estimate = bandwidthMeter.bitrateEstimate
        val sortedAsc = streams.sortedWith(
            compareBy<StreamItem> { VideoUtils.parseResolutionHeight(it.quality) }
                .thenBy { if (VideoUtils.isHighFrameRate(it.quality)) 1 else 0 }
        )
        // Match PlaybackPrefetcher's exact tier selection so pre-warmed SimpleCache bytes hit 100%
        val targetMaxHeight = when {
            estimate in 1 until 650_000L -> 240
            else -> 360
        }
        return sortedAsc.lastOrNull { VideoUtils.parseResolutionHeight(it.quality) in 1..targetMaxHeight }
            ?: sortedAsc.firstOrNull()
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
                .also { audioFocusRequest = it }
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            )
        }
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
        hasAudioFocus = false
    }
}
