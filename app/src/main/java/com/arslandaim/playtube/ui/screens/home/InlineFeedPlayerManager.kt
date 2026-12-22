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
import com.arslandaim.playtube.data.network.ClientGateTracker
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.ui.screens.player.MiniPlayerManager
import com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility
import com.arslandaim.playtube.utils.CaptionTrackResolver
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.SubtitleCue
import com.arslandaim.playtube.utils.SubtitleSanitizer
import com.arslandaim.playtube.utils.VideoUtils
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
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
class InlineFeedPlayerManager internal constructor(
    private val context: Context,
    private val videoRepository: VideoRepository,
    private val dataSourceFactory: DataSource.Factory,
    private val bandwidthMeter: BandwidthMeter,
    private val preferencesManager: PreferencesManager,
    private val miniPlayerManager: MiniPlayerManager,
    private val connectivityObserver: ConnectivityObserver,
    private val okHttpClient: OkHttpClient,
    mainDispatcher: CoroutineDispatcher,
    private val clientGateTracker: ClientGateTracker = ClientGateTracker()
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        videoRepository: VideoRepository,
        dataSourceFactory: DataSource.Factory,
        bandwidthMeter: BandwidthMeter,
        preferencesManager: PreferencesManager,
        miniPlayerManager: MiniPlayerManager,
        connectivityObserver: ConnectivityObserver,
        okHttpClient: OkHttpClient,
        clientGateTracker: ClientGateTracker
    ) : this(
        context = context,
        videoRepository = videoRepository,
        dataSourceFactory = dataSourceFactory,
        bandwidthMeter = bandwidthMeter,
        preferencesManager = preferencesManager,
        miniPlayerManager = miniPlayerManager,
        connectivityObserver = connectivityObserver,
        okHttpClient = okHttpClient,
        mainDispatcher = Dispatchers.Main.immediate,
        clientGateTracker = clientGateTracker
    )

    companion object {
        private const val TAG = "InlineFeedPlayer"

        internal fun selectSubtitleTrack(
            subtitles: List<SubtitleItem>,
            preferredLang: String?
        ): SubtitleItem? {
            if (subtitles.isEmpty()) return null
            if (!preferredLang.isNullOrBlank()) {
                val exactManual = subtitles.find {
                    it.languageTag.equals(preferredLang, ignoreCase = true) && !it.isAutoGenerated
                }
                if (exactManual != null) return exactManual
                val exactAny = subtitles.find {
                    it.languageTag.equals(preferredLang, ignoreCase = true)
                }
                if (exactAny != null) return exactAny
                val prefixManual = subtitles.find {
                    it.languageTag.startsWith(preferredLang, ignoreCase = true) && !it.isAutoGenerated
                }
                if (prefixManual != null) return prefixManual
                val prefixAny = subtitles.find {
                    it.languageTag.startsWith(preferredLang, ignoreCase = true)
                }
                if (prefixAny != null) return prefixAny
            }
            return subtitles.find { it.languageTag.startsWith("en", ignoreCase = true) && !it.isAutoGenerated }
                ?: subtitles.find { it.languageTag.startsWith("en", ignoreCase = true) }
                ?: subtitles.find { !it.isAutoGenerated }
                ?: subtitles.first()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false

    private var internalPlayer: ExoPlayer? = null
    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var subtitleLoadJob: Job? = null

    private val _activeVideoId = MutableStateFlow<String?>(null)
    val activeVideoId: StateFlow<String?> = _activeVideoId.asStateFlow()

    private val _isFirstFrameRendered = MutableStateFlow(false)
    val isFirstFrameRendered: StateFlow<Boolean> = _isFirstFrameRendered.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isMuted = MutableStateFlow(true)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _hasSubtitles = MutableStateFlow(false)
    val hasSubtitles: StateFlow<Boolean> = _hasSubtitles.asStateFlow()

    private val _isSubtitlesEnabled = MutableStateFlow(false)
    val isSubtitlesEnabled: StateFlow<Boolean> = _isSubtitlesEnabled.asStateFlow()

    private val _activeSubtitleText = MutableStateFlow<String?>(null)
    val activeSubtitleText: StateFlow<String?> = _activeSubtitleText.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _bufferedProgress = MutableStateFlow(0f)
    val bufferedProgress: StateFlow<Float> = _bufferedProgress.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    private val _isHostResumed = MutableStateFlow(false)
    private val _isForegroundEligible = MutableStateFlow(false)
    val isForegroundEligible: StateFlow<Boolean> = _isForegroundEligible.asStateFlow()

    @Volatile
    private var isInlineEnabled: Boolean = true

    @Volatile
    private var isNetworkAvailable: Boolean = true

    @Volatile
    private var preferredSubtitleLanguage: String? = "en"

    private var currentSubtitles: List<SubtitleItem> = emptyList()
    private var activeSubtitleCues: List<SubtitleCue> = emptyList()
    private var loadedSubtitleVideoId: String? = null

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
            if (_activeVideoId.value != null && _isForegroundEligible.value) {
                _isFirstFrameRendered.value = true
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying && _activeVideoId.value != null && _isForegroundEligible.value
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> startProgressLoop()
                Player.STATE_ENDED -> stopInlinePlayback()
                Player.STATE_IDLE -> {
                    _isPlaying.value = false
                    stopProgressLoop()
                }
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
            preferencesManager.preferredSubtitleLanguage.collectLatest { lang ->
                preferredSubtitleLanguage = lang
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

    fun setAppInForeground(inForeground: Boolean) {
        if (_isAppInForeground.value == inForeground && !inForeground && _activeVideoId.value == null) return
        _isAppInForeground.value = inForeground
        updateForegroundEligibility()
    }

    fun setHostResumed(resumed: Boolean) {
        if (_isHostResumed.value == resumed && !resumed && _activeVideoId.value == null) return
        _isHostResumed.value = resumed
        updateForegroundEligibility()
    }

    private fun updateForegroundEligibility() {
        val eligible = _isAppInForeground.value && _isHostResumed.value
        _isForegroundEligible.value = eligible
        if (!eligible) {
            stopInlinePlayback()
        }
    }

    fun getPlayerForActivePlayback(): ExoPlayer? {
        if (!_isForegroundEligible.value || _activeVideoId.value == null) return null
        return getOrCreatePlayer()
    }

    fun getOrCreatePlayer(): ExoPlayer {
        internalPlayer?.let { return it }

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

        return ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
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
        if (!isInlineEnabled || !isNetworkAvailable || !_isForegroundEligible.value) return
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
                    val cached = videoRepository.getCachedStreamBundle(videoId)
                    if (cached != null) {
                        cached
                    } else if (clientGateTracker.isBotCheckCooldownActive()) {
                        PTLog.d(TAG, "Skipping inline playback stream fetch during bot-check cooldown for $videoId")
                        null
                    } else {
                        videoRepository.getStreamBundle(videoId, forceRefresh = false)
                    }
                } ?: run {
                    stopInlinePlayback()
                    return@launch
                }
                if (
                    _activeVideoId.value != videoId ||
                    !_isForegroundEligible.value ||
                    !isInlineEnabled ||
                    !isNetworkAvailable ||
                    miniPlayerManager.visibilityState.value != MiniPlayerVisibility.Hidden
                ) {
                    if (_activeVideoId.value == videoId) {
                        stopInlinePlayback()
                    }
                    return@launch
                }
                if (bundle.isLive || bundle.isUpcoming || bundle.videoStreams.isEmpty()) {
                    stopInlinePlayback()
                    return@launch
                }

                val stream = selectInlineStream(bundle.videoStreams)
                if (stream == null || stream.format == "m3u8" || stream.format == "mpd") {
                    stopInlinePlayback()
                    return@launch
                }

                currentSubtitles = bundle.subtitles
                _hasSubtitles.value = bundle.subtitles.isNotEmpty()
                if (_isSubtitlesEnabled.value && bundle.subtitles.isNotEmpty()) {
                    loadSubtitlesForActiveVideo(videoId, bundle.subtitles)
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

    fun toggleSubtitles() {
        val newEnabled = !_isSubtitlesEnabled.value
        _isSubtitlesEnabled.value = newEnabled
        if (!newEnabled) {
            subtitleLoadJob?.cancel()
            subtitleLoadJob = null
            _activeSubtitleText.value = null
            return
        }

        val videoId = _activeVideoId.value ?: return
        if (loadedSubtitleVideoId == videoId && activeSubtitleCues.isNotEmpty()) {
            val pos = internalPlayer?.currentPosition?.coerceAtLeast(0L) ?: _positionMs.value
            _activeSubtitleText.value = SubtitleSanitizer.findActiveCueText(activeSubtitleCues, pos)
        } else if (currentSubtitles.isNotEmpty()) {
            loadSubtitlesForActiveVideo(videoId, currentSubtitles)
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
        _activeSubtitleText.value = if (_isSubtitlesEnabled.value) {
            SubtitleSanitizer.findActiveCueText(activeSubtitleCues, targetMs)
        } else {
            null
        }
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
        subtitleLoadJob?.cancel()
        subtitleLoadJob = null
        stopProgressLoop()
        abandonAudioFocus()
        currentSubtitles = emptyList()
        activeSubtitleCues = emptyList()
        loadedSubtitleVideoId = null
        _activeVideoId.value = null
        _isFirstFrameRendered.value = false
        _isPlaying.value = false
        _hasSubtitles.value = false
        _activeSubtitleText.value = null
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

    private fun loadSubtitlesForActiveVideo(videoId: String, subtitles: List<SubtitleItem>) {
        val targetSub = selectSubtitleTrack(subtitles, preferredSubtitleLanguage) ?: return
        subtitleLoadJob?.cancel()
        subtitleLoadJob = scope.launch {
            val cues = withContext(Dispatchers.IO) {
                fetchAndParseSubtitleCues(videoId, targetSub)
            }
            if (
                _activeVideoId.value != videoId ||
                !_isForegroundEligible.value ||
                !_isSubtitlesEnabled.value
            ) {
                return@launch
            }
            activeSubtitleCues = cues
            loadedSubtitleVideoId = videoId
            val pos = internalPlayer?.currentPosition?.coerceAtLeast(0L) ?: _positionMs.value
            _activeSubtitleText.value = SubtitleSanitizer.findActiveCueText(cues, pos)
        }
    }

    private fun fetchAndParseSubtitleCues(videoId: String, sub: SubtitleItem): List<SubtitleCue> {
        val lang = sub.languageTag
        val safeId = sub.id.ifBlank { lang }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val cacheFile = File(context.cacheDir, "sub_v2_${videoId}_$safeId.vtt")

        if (cacheFile.exists() && cacheFile.length() > 15) {
            runCatching {
                val cached = cacheFile.readText(Charsets.UTF_8)
                val parsed = SubtitleSanitizer.parseWebVttCues(cached)
                if (parsed.isNotEmpty()) return parsed
            }
        }

        if (sub.url.startsWith("file:")) {
            runCatching {
                val file = File(android.net.Uri.parse(sub.url).path ?: return emptyList())
                if (file.exists()) {
                    return SubtitleSanitizer.parseWebVttCues(
                        SubtitleSanitizer.sanitizeWebVtt(file.readText(Charsets.UTF_8))
                    )
                }
            }
            return emptyList()
        }

        val (normalizedUrl, _) = CaptionTrackResolver.normalizeSubtitleUrl(sub.url, sub.format)
        val candidateUrls = listOf(normalizedUrl, sub.url).filter { it.isNotBlank() }.distinct()

        for (targetUrl in candidateUrls) {
            try {
                val requestBuilder = Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", Constants.DEFAULT_USER_AGENT)
                    .header("Accept-Language", "en-US,en;q=0.9")

                okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val rawText = response.body.string()
                        if (rawText.isNotBlank()) {
                            val cleanWebVtt = SubtitleSanitizer.sanitizeWebVtt(rawText)
                            if (cleanWebVtt.length > 15) {
                                runCatching { cacheFile.writeText(cleanWebVtt, Charsets.UTF_8) }
                                val cues = SubtitleSanitizer.parseWebVttCues(cleanWebVtt)
                                if (cues.isNotEmpty()) return cues
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w(TAG, "Inline subtitle fetch failed for $videoId ($lang): ${e.message}")
            }
        }

        return emptyList()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive && _activeVideoId.value != null && _isForegroundEligible.value) {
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
                _activeSubtitleText.value = if (_isSubtitlesEnabled.value && activeSubtitleCues.isNotEmpty()) {
                    SubtitleSanitizer.findActiveCueText(activeSubtitleCues, pos)
                } else {
                    null
                }
                delay(200L)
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
