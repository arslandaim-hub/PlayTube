/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.shorts

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.utils.PTLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named

/**
 * Dual-player ring pool purpose-built for zero-delay vertical Shorts scrolling.
 *
 * Design highlights:
 * - Uses exactly 2 lightweight ExoPlayer instances (slot 0 and slot 1) so at most 2 hardware
 *   MediaCodec decoders are ever active (safe on API 24..37 including budget/low-RAM devices).
 * - Active slot plays page `n` (`playWhenReady = true`, `volume = 1f`, `REPEAT_MODE_ONE`).
 * - Standby slot pre-buffers and decodes frame 0 of page `n + 1` (`playWhenReady = false`, `volume = 0f`)
 *   into PlayTube's shared 200MB Media3 SimpleCache.
 * - Single centralized AudioFocusRequest prevents standby preloading from fighting active audio.
 * - Exposes isolated progress and first-frame StateFlows so UI recomposition stays strictly scoped.
 */
@OptIn(UnstableApi::class)
class ShortsPlayerPool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataSourceFactory: DataSource.Factory,
    @Named("HttpDataSourceFactory") private val httpDataSourceFactory: DataSource.Factory,
    private val bandwidthMeter: BandwidthMeter
) {
    companion object {
        private const val TAG = "ShortsPlayerPool"
        private const val POOL_SIZE = 2
        private val RESOLUTION_HEIGHT_REGEX = Regex("^(\\d+)")

        /**
         * Extracts vertical video height from quality labels like "1080p", "1080p60", "720p60 HDR".
         * Avoids concatenating framerate digits ("720p60" -> 720, NOT 72060).
         */
        internal fun parseStreamHeight(quality: String): Int {
            val trimmed = quality.trim()
            val leading = RESOLUTION_HEIGHT_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (leading != null) return leading
            return trimmed.substringBefore('p', missingDelimiterValue = trimmed)
                .filter { it.isDigit() }
                .toIntOrNull() ?: 0
        }

        internal fun isHighFrameRate(quality: String): Boolean {
            return quality.contains("p60", ignoreCase = true) || quality.contains("60fps", ignoreCase = true)
        }
    }

    private data class Slot(
        val index: Int,
        val player: ExoPlayer,
        var boundVideoId: String? = null,
        var isPrepared: Boolean = false
    )

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var isReleased = false

    private val poolScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    private var allocatedSlots: List<Slot>? = null

    internal val isPoolAllocated: Boolean
        get() = allocatedSlots != null

    private fun ensureSlots(): List<Slot> {
        allocatedSlots?.let { return it }
        val created = List(POOL_SIZE) { slotIndex ->
            val slot = Slot(index = slotIndex, player = createLightweightPlayer())
            slot.player.addListener(createSlotListener(slot))
            slot
        }
        allocatedSlots = created
        return created
    }

    private var activeSlotIndex: Int = 0
    private var activeVideoId: String? = null
    private var userPaused: Boolean = false
    private var isScreenVisible: Boolean = true
    private var wasPlayingBeforeScrub: Boolean = false

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _firstFrameRenderedIds = MutableStateFlow<Set<String>>(emptySet())
    val firstFrameRenderedIds: StateFlow<Set<String>> = _firstFrameRenderedIds.asStateFlow()

    // Track per-video aspect ratio so portrait Shorts use ZOOM and unexpected landscape videos use FIT
    private val _videoAspectRatios = MutableStateFlow<Map<String, Float>>(emptyMap())
    val videoAspectRatios: StateFlow<Map<String, Float>> = _videoAspectRatios.asStateFlow()

    private val _playbackErrors = MutableSharedFlow<Pair<String, PlaybackException>>(extraBufferCapacity = 4)
    val playbackErrors: SharedFlow<Pair<String, PlaybackException>> = _playbackErrors.asSharedFlow()

    // Bumps whenever slot bindings change so PlayerView pages can re-query their bound player cleanly
    private val _bindingVersion = MutableStateFlow(0L)
    val bindingVersion: StateFlow<Long> = _bindingVersion.asStateFlow()

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                getActiveSlot()?.player?.let {
                    it.playWhenReady = false
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                getActiveSlot()?.player?.let {
                    it.playWhenReady = false
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                getActiveSlot()?.player?.volume = 0.25f
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                getActiveSlot()?.player?.let {
                    it.volume = 1f
                    if (isScreenVisible && !userPaused) {
                        it.playWhenReady = true
                    }
                }
            }
        }
    }

    private fun createLightweightPlayer(): ExoPlayer {
        val allocator = androidx.media3.exoplayer.upstream.DefaultAllocator(
            /* trimOnReset = */ true,
            C.DEFAULT_BUFFER_SEGMENT_SIZE
        )

        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(allocator)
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

        // handleAudioFocus = false: audio focus is managed centrally for the active slot only
        return ExoPlayer.Builder(context, renderersFactory)
            .setLooper(Looper.getMainLooper())
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }

    private fun createSlotListener(slot: Slot): Player.Listener {
        return object : Player.Listener {
            override fun onRenderedFirstFrame() {
                val id = slot.boundVideoId ?: return
                _firstFrameRenderedIds.update { it + id }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val id = slot.boundVideoId ?: return
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val ratio = videoSize.width.toFloat() / videoSize.height.toFloat()
                    _videoAspectRatios.update { it + (id to ratio) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (slot.index != activeSlotIndex) return
                _isBuffering.value = playbackState == Player.STATE_BUFFERING
                val dur = slot.player.duration
                if (dur != C.TIME_UNSET && dur > 0L) {
                    _durationMs.value = dur
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (slot.index != activeSlotIndex) return
                _isPlaying.value = isPlaying
                if (isPlaying) {
                    startProgressTicker()
                } else {
                    stopProgressTicker()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val id = slot.boundVideoId ?: return
                PTLog.w(TAG, "Player error on slot ${slot.index} ($id): ${error.errorCodeName}")
                _playbackErrors.tryEmit(id to error)
            }
        }
    }

    /**
     * Returns the ExoPlayer currently bound to [videoId], or null if this page is neither
     * the active nor standby preloaded page.
     */
    fun getPlayerForVideo(videoId: String): ExoPlayer? {
        if (isReleased) return null
        return allocatedSlots?.firstOrNull { it.boundVideoId == videoId }?.player
    }

    /**
     * Activates playback for [videoId].
     * If the standby slot already pre-buffered [videoId], we simply promote that slot to active
     * (zero re-buffering, instant frame-1 playback!).
     */
    fun activate(videoId: String, bundle: StreamBundle?) {
        if (isReleased) return
        val poolSlots = ensureSlots()
        activeVideoId = videoId
        userPaused = false
        _progress.value = 0f
        _positionMs.value = 0L
        _durationMs.value = 0L

        // Check if a slot already has this video prepared!
        val existingSlot = poolSlots.firstOrNull { it.boundVideoId == videoId }
        val targetSlot = if (existingSlot != null) {
            existingSlot
        } else {
            // Reuse the slot that is NOT currently holding activeVideoId (prefer current active slot if free)
            poolSlots[activeSlotIndex]
        }

        // Mute & pause the other slot immediately
        poolSlots.forEach { slot ->
            if (slot.index != targetSlot.index) {
                slot.player.volume = 0f
                slot.player.playWhenReady = false
                slot.player.setPlaybackParameters(PlaybackParameters(1f))
            }
        }

        activeSlotIndex = targetSlot.index
        targetSlot.player.setPlaybackParameters(PlaybackParameters(1f))
        targetSlot.player.volume = 1f

        if (existingSlot != null && targetSlot.isPrepared) {
            // Instant handoff from preloaded standby slot!
            if (targetSlot.player.playbackState == Player.STATE_IDLE ||
                targetSlot.player.playbackState == Player.STATE_ENDED
            ) {
                targetSlot.player.prepare()
            }
            if (isScreenVisible) {
                requestAudioFocus()
                targetSlot.player.playWhenReady = true
            }
            val dur = targetSlot.player.duration
            _durationMs.value = if (dur != C.TIME_UNSET && dur > 0L) dur else 0L
            _isBuffering.value = targetSlot.player.playbackState == Player.STATE_BUFFERING
            _isPlaying.value = targetSlot.player.isPlaying
            if (targetSlot.player.isPlaying) startProgressTicker()
            _bindingVersion.update { it + 1 }
            return
        }

        // Not preloaded yet: bind and prepare immediately if bundle is ready
        if (bundle != null) {
            prepareSlot(targetSlot, videoId, bundle, autoPlay = isScreenVisible)
        } else {
            // Clear stale playback while waiting for StreamBundle resolution
            targetSlot.player.stop()
            targetSlot.player.clearMediaItems()
            targetSlot.boundVideoId = videoId
            targetSlot.isPrepared = false
            _isBuffering.value = true
            _isPlaying.value = false
            _bindingVersion.update { it + 1 }
        }
    }

    /**
     * Preloads [videoId] into the standby slot (muted, paused, first keyframe decoded).
     */
    fun preloadNext(videoId: String, bundle: StreamBundle) {
        if (isReleased || videoId == activeVideoId) return
        val poolSlots = ensureSlots()
        val standbySlot = poolSlots.firstOrNull { it.index != activeSlotIndex } ?: return
        if (standbySlot.boundVideoId == videoId && standbySlot.isPrepared) return

        prepareSlot(standbySlot, videoId, bundle, autoPlay = false)
    }

    /**
     * Called when an active or standby Short finishes resolving its StreamBundle after initial activation,
     * or during 403/network hot-swap recovery.
     */
    fun onStreamResolved(videoId: String, bundle: StreamBundle, forceReload: Boolean = false) {
        if (isReleased) return
        if (videoId == activeVideoId) {
            val activeSlot = ensureSlots().getOrNull(activeSlotIndex) ?: return
            if (!forceReload && activeSlot.boundVideoId == videoId && activeSlot.isPrepared) return
            prepareSlot(activeSlot, videoId, bundle, autoPlay = isScreenVisible && !userPaused)
        }
    }

    private fun prepareSlot(slot: Slot, videoId: String, bundle: StreamBundle, autoPlay: Boolean) {
        val selectedStream = selectBestShortStream(bundle)
        if (selectedStream == null) {
            slot.player.stop()
            slot.player.clearMediaItems()
            slot.boundVideoId = videoId
            slot.isPrepared = false
            if (slot.index == activeSlotIndex) {
                _isBuffering.value = false
                _isPlaying.value = false
            }
            _bindingVersion.update { it + 1 }
            return
        }
        val mediaSource = buildMediaSource(videoId, bundle, selectedStream)

        slot.boundVideoId = videoId
        slot.isPrepared = true
        _firstFrameRenderedIds.update { it - videoId }

        slot.player.stop()
        slot.player.clearMediaItems()
        slot.player.repeatMode = Player.REPEAT_MODE_ONE
        slot.player.setPlaybackParameters(PlaybackParameters(1f))
        slot.player.volume = if (slot.index == activeSlotIndex) 1f else 0f
        slot.player.setMediaSource(mediaSource)
        slot.player.prepare()

        if (autoPlay && slot.index == activeSlotIndex) {
            requestAudioFocus()
            slot.player.playWhenReady = true
        } else {
            slot.player.playWhenReady = false
        }

        if (slot.index == activeSlotIndex) {
            _isBuffering.value = true
        }
        _bindingVersion.update { it + 1 }
    }

    private fun selectBestShortStream(bundle: StreamBundle): StreamItem? {
        val streams = bundle.videoStreams
        if (streams.isEmpty()) return null

        val estimatedBitrate = bandwidthMeter.bitrateEstimate
        val maxPreferredHeight = when {
            estimatedBitrate in 1L..1_500_000L -> 480
            estimatedBitrate in 1_500_001L..4_500_000L -> 720
            else -> 1080
        }
        val allowHighFps = estimatedBitrate <= 0L || estimatedBitrate >= 2_500_000L

        // Prefer adaptive VP9/AVC1 <= maxPreferredHeight, correctly parsing 60fps labels like "1080p60"
        val withinCap = streams
            .filter { parseStreamHeight(it.quality) in 360..maxPreferredHeight }
            .maxWithOrNull(
                compareBy<StreamItem> { parseStreamHeight(it.quality) }
                    .thenBy { if (allowHighFps && isHighFrameRate(it.quality)) 1 else 0 }
                    .thenBy { if (it.isAdaptive) 1 else 0 }
            )

        return withinCap
            ?: streams.minByOrNull { kotlin.math.abs(parseStreamHeight(it.quality) - 720) }
            ?: streams.firstOrNull()
    }

    private fun buildMediaSource(
        videoId: String,
        bundle: StreamBundle,
        stream: StreamItem
    ): MediaSource {
        val isManifest = stream.format == "m3u8" || stream.format == "mpd"
        val factory = if (isManifest) {
            DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpDataSourceFactory))
        } else {
            DefaultMediaSourceFactory(dataSourceFactory)
        }

        val videoBuilder = MediaItem.Builder()
            .setUri(stream.url)
            .setMediaId(videoId)

        if (isManifest) {
            videoBuilder.setMimeType(
                if (stream.format == "mpd") MimeTypes.APPLICATION_MPD else MimeTypes.APPLICATION_M3U8
            )
        }

        val videoSource = factory.createMediaSource(videoBuilder.build())
        val audioUrl = if (stream.isAdaptive) bundle.bestAudioStreamUrl else null
        return if (!audioUrl.isNullOrBlank()) {
            val audioSource = factory.createMediaSource(MediaItem.fromUri(audioUrl))
            MergingMediaSource(/* adjustPeriodTimeOffsets = */ true, /* clipDurations = */ true, videoSource, audioSource)
        } else {
            videoSource
        }
    }

    fun togglePlayPause(): Boolean {
        val activeSlot = getActiveSlot() ?: return false
        val player = activeSlot.player
        return if (player.isPlaying || player.playWhenReady) {
            userPaused = true
            player.playWhenReady = false
            false
        } else {
            userPaused = false
            requestAudioFocus()
            player.volume = 1f
            player.playWhenReady = true
            true
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        getActiveSlot()?.player?.setPlaybackParameters(PlaybackParameters(speed))
    }

    fun setScrubbing(scrubbing: Boolean) {
        if (isReleased) return
        val player = getActiveSlot()?.player ?: return
        if (scrubbing) {
            wasPlayingBeforeScrub = player.isPlaying || player.playWhenReady
            if (wasPlayingBeforeScrub) {
                player.playWhenReady = false
            }
        } else {
            if (wasPlayingBeforeScrub && isScreenVisible && !userPaused) {
                requestAudioFocus()
                player.volume = 1f
                player.playWhenReady = true
            }
            wasPlayingBeforeScrub = false
        }
    }

    fun seekToFraction(fraction: Float) {
        val player = getActiveSlot()?.player ?: return
        val dur = player.duration
        if (dur != C.TIME_UNSET && dur > 0L) {
            val targetMs = (dur * fraction.coerceIn(0f, 1f)).toLong()
            player.seekTo(targetMs)
            _positionMs.value = targetMs
            _progress.value = fraction.coerceIn(0f, 1f)
        }
    }

    /**
     * Clears all slot bindings and per-video tracking maps on full feed refresh.
     */
    fun reset() {
        if (isReleased) return
        stopProgressTicker()
        abandonAudioFocus()
        activeVideoId = null
        userPaused = false
        wasPlayingBeforeScrub = false
        allocatedSlots?.forEach { slot ->
            slot.player.stop()
            slot.player.clearMediaItems()
            slot.player.setPlaybackParameters(PlaybackParameters(1f))
            slot.player.volume = 0f
            slot.boundVideoId = null
            slot.isPrepared = false
        }
        _isPlaying.value = false
        _isBuffering.value = false
        _progress.value = 0f
        _positionMs.value = 0L
        _durationMs.value = 0L
        _firstFrameRenderedIds.value = emptySet()
        _videoAspectRatios.value = emptyMap()
        _bindingVersion.update { it + 1 }
    }

    /**
     * Prunes per-video UI caches to a sliding window so long Shorts sessions never bloat RAM.
     */
    fun pruneTrackingCaches(retainIds: Set<String>) {
        if (isReleased) return
        _firstFrameRenderedIds.update { ids -> ids.filterTo(HashSet()) { it in retainIds } }
        _videoAspectRatios.update { map -> map.filterKeys { it in retainIds } }
    }

    fun setScreenVisible(visible: Boolean, resumeImmediately: Boolean = true) {
        if (isReleased) return
        isScreenVisible = visible
        if (!visible) {
            pauseAll()
        } else if (resumeImmediately) {
            resumeActiveIfAllowed()
        }
    }

    fun pauseAll() {
        stopProgressTicker()
        allocatedSlots?.forEach { slot ->
            slot.player.playWhenReady = false
        }
        abandonAudioFocus()
        _isPlaying.value = false
    }

    fun resumeActiveIfAllowed() {
        if (isReleased || !isScreenVisible || userPaused) return
        val activeSlot = getActiveSlot() ?: return
        if (activeSlot.isPrepared) {
            requestAudioFocus()
            activeSlot.player.volume = 1f
            activeSlot.player.playWhenReady = true
        }
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        stopProgressTicker()
        abandonAudioFocus()
        allocatedSlots?.forEach { slot ->
            try {
                slot.player.stop()
                slot.player.clearMediaItems()
                slot.player.release()
            } catch (e: Exception) {
                PTLog.w(TAG, "Error releasing slot ${slot.index}: ${e.message}")
            }
        }
        allocatedSlots = null
        poolScope.cancel()
    }

    private fun getActiveSlot(): Slot? = allocatedSlots?.getOrNull(activeSlotIndex)

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = poolScope.launch {
            while (isActive) {
                val player = getActiveSlot()?.player
                if (player != null) {
                    val dur = player.duration
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    if (dur != C.TIME_UNSET && dur > 0L) {
                        _durationMs.value = dur
                        _positionMs.value = pos
                        _progress.value = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                }
                delay(80L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun requestAudioFocus() {
        if (hasAudioFocus) return
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
        hasAudioFocus = false
    }
}
