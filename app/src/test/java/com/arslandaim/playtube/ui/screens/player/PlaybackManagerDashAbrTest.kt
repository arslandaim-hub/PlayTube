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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator
import com.arslandaim.playtube.data.network.BuiltDashManifest
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(UnstableApi::class)
class PlaybackManagerDashAbrTest {

    private lateinit var player: ExoPlayer
    private lateinit var trackManager: PlayerTrackManager
    private lateinit var dashManifestGenerator: AdaptiveDashManifestGenerator
    private lateinit var playbackManager: PlaybackManager
    private lateinit var capturedListener: Player.Listener
    private lateinit var mockDashSource: DashMediaSource
    private lateinit var mockSingleSource: MediaSource

    private var activeMediaId: String? = "vid_dash_01"
    private var mockPlaybackState: Int = Player.STATE_READY

    private val stream360 = StreamItem(
        url = "https://rr1.googlevideo.com/v360",
        quality = "360p",
        format = "webm",
        isAdaptive = true,
        bitrate = 500_000,
        width = 640,
        height = 360,
        fps = 30,
        codec = "vp9",
        mimeType = "video/webm",
        itag = 243,
        initStart = 0,
        initEnd = 200,
        indexStart = 201,
        indexEnd = 900
    )

    private val stream720 = StreamItem(
        url = "https://rr1.googlevideo.com/v720",
        quality = "720p",
        format = "webm",
        isAdaptive = true,
        bitrate = 1_800_000,
        width = 1280,
        height = 720,
        fps = 30,
        codec = "vp9",
        mimeType = "video/webm",
        itag = 247,
        initStart = 0,
        initEnd = 210,
        indexStart = 211,
        indexEnd = 1000
    )

    private val stream1080 = StreamItem(
        url = "https://rr1.googlevideo.com/v1080",
        quality = "1080p",
        format = "webm",
        isAdaptive = true,
        bitrate = 3_800_000,
        width = 1920,
        height = 1080,
        fps = 30,
        codec = "vp9",
        mimeType = "video/webm",
        itag = 248,
        initStart = 0,
        initEnd = 220,
        indexStart = 221,
        indexEnd = 1200
    )

    private val audioStream = StreamItem(
        url = "https://rr1.googlevideo.com/a251",
        quality = "160kbps",
        format = "webm",
        isAdaptive = false,
        bitrate = 160_000,
        codec = "opus",
        mimeType = "audio/webm",
        itag = 251,
        initStart = 0,
        initEnd = 250,
        indexStart = 251,
        indexEnd = 850
    )

    private val dashStreams = listOf(stream360, stream720, stream1080)

    private val dashBundle = StreamBundle(
        videoStreams = dashStreams,
        audioStreams = listOf(audioStream),
        bestAudioStreamUrl = audioStream.url,
        title = "DASH ABR Test Video",
        description = "Test",
        uploaderName = "Test Channel",
        uploaderUrl = "https://www.youtube.com/@Test",
        uploaderThumbnailUrl = null,
        thumbnailUrl = "https://i.ytimg.com/vi/vid_dash_01/hqdefault.jpg",
        viewCount = 5_000L,
        uploadDate = "1 day ago",
        durationMs = 240_000L,
        dashVideoStreams = dashStreams
    )

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } returns 1_000L

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)

        mockDashSource = mockk(relaxed = true)
        mockSingleSource = mockk(relaxed = true)

        mockkConstructor(DashMediaSource.Factory::class)
        every {
            anyConstructed<DashMediaSource.Factory>().createMediaSource(
                any<DashManifest>(),
                any<MediaItem>()
            )
        } returns mockDashSource

        mockkConstructor(DefaultMediaSourceFactory::class)
        every {
            anyConstructed<DefaultMediaSourceFactory>().setLoadOnlySelectedTracks(any())
        } answers { self as DefaultMediaSourceFactory }
        every {
            anyConstructed<DefaultMediaSourceFactory>().createMediaSource(any<MediaItem>())
        } returns mockSingleSource

        player = mockk(relaxed = true)
        trackManager = mockk(relaxed = true)
        dashManifestGenerator = mockk(relaxed = true)

        val listenerSlot = slot<Player.Listener>()
        every { player.addListener(capture(listenerSlot)) } returns Unit
        every { player.audioSessionId } returns 0
        every { player.playbackState } answers { mockPlaybackState }
        every { player.currentPosition } returns 12_000L
        every { player.currentMediaItem } answers {
            activeMediaId?.let { id -> MediaItem.Builder().setMediaId(id).build() }
        }
        every { trackManager.applyManualVideoSelection(any(), any(), any()) } returns true

        val builtDash = BuiltDashManifest(
            manifest = mockk(relaxed = true),
            videoStreams = dashStreams,
            audioStream = audioStream,
            durationMs = 240_000L
        )
        every { dashManifestGenerator.canGenerateDashManifest(dashBundle) } returns true
        every { dashManifestGenerator.selectDashVideoStreams(dashBundle) } returns dashStreams
        every {
            dashManifestGenerator.buildDashManifest(
                bundle = dashBundle,
                preferredAudioUrl = any(),
                durationMsOverride = any(),
                baseUri = any()
            )
        } returns builtDash

        playbackManager = PlaybackManager(
            context = mockk<Context>(relaxed = true),
            player = player,
            libraryRepository = mockk<LibraryRepository>(relaxed = true),
            bandwidthSampleTracker = mockk<BandwidthSampleTracker>(relaxed = true),
            networkUtils = mockk<NetworkUtils>(relaxed = true),
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            httpDataSourceFactory = mockk(relaxed = true),
            dataSourceFactory = mockk(relaxed = true),
            trackManager = trackManager,
            dashManifestGenerator = dashManifestGenerator,
            mainDispatcher = Dispatchers.Unconfined
        )

        capturedListener = listenerSlot.captured
    }

    @After
    fun tearDown() {
        playbackManager.cleanUp()
        unmockkConstructor(DashMediaSource.Factory::class)
        unmockkConstructor(DefaultMediaSourceFactory::class)
        unmockkStatic(Uri::class)
        unmockkStatic(SystemClock::class)
        unmockkObject(PTLog)
    }

    @Test
    fun `play activates native DASH ABR with fast-start cap and lifts to 1080p on first frame`() {
        playbackManager.setAutoQualityEnabled(true)
        playbackManager.play("vid_dash_01", dashBundle, stream360, startPosition = 0L)

        assertTrue(playbackManager.isUsingNativeDashAbr)
        verify(exactly = 1) { player.setMediaSource(mockDashSource, 0L) }
        verify(exactly = 1) { player.prepare() }
        verify(exactly = 1) {
            trackManager.applyAutoVideoSelection(player, 720)
        }

        // First frame rendered -> cap lifts seamlessly to AUTO_MAX_HEIGHT (1080p) without reloading
        capturedListener.onRenderedFirstFrame()
        verify(exactly = 1) {
            trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
        }
        verify(exactly = 1) { player.setMediaSource(any<MediaSource>(), any<Long>()) }
    }

    @Test
    fun `manual and auto quality switching inside active DASH never rebuilds MediaSource or calls prepare`() {
        playbackManager.setAutoQualityEnabled(true)
        playbackManager.play("vid_dash_01", dashBundle, stream360, startPosition = 0L)

        // Switch manually from Auto -> 1080p inside the active DASH source
        playbackManager.setAutoQualityEnabled(false)
        playbackManager.switchQualitySeamlessly("vid_dash_01", dashBundle, stream1080)

        assertEquals("1080p", playbackManager.activeStreamQuality.value)
        verify(exactly = 1) { trackManager.applyManualVideoSelection(player, 1080, false) }
        // Still only the initial play() called setMediaSource / prepare!
        verify(exactly = 1) { player.setMediaSource(any<MediaSource>(), any<Long>()) }
        verify(exactly = 1) { player.prepare() }

        // Switch back to Auto -> updates TrackSelectionParameters in-place, zero reload
        playbackManager.setAutoQualityEnabled(true)
        verify(exactly = 1) {
            trackManager.applyAutoVideoSelection(player, AutoQualityPolicy.AUTO_MAX_HEIGHT)
        }
        verify(exactly = 1) { player.setMediaSource(any<MediaSource>(), any<Long>()) }
        verify(exactly = 1) { player.prepare() }
    }

    @Test
    fun `HTTP 416 on active DASH falls back to single-stream source when online`() {
        val onlineNetwork = mockk<NetworkUtils>(relaxed = true)
        every { onlineNetwork.isNetworkAvailable() } returns true
        every { onlineNetwork.isMobileData() } returns false

        val localListenerSlot = slot<Player.Listener>()
        val localPlayer = mockk<ExoPlayer>(relaxed = true)
        every { localPlayer.addListener(capture(localListenerSlot)) } returns Unit
        every { localPlayer.audioSessionId } returns 0
        every { localPlayer.playbackState } returns Player.STATE_BUFFERING
        every { localPlayer.currentPosition } returns 0L
        every { localPlayer.playWhenReady } returns true
        every { localPlayer.currentMediaItem } returns MediaItem.Builder().setMediaId("vid_dash_01").build()

        val localManager = PlaybackManager(
            context = mockk<Context>(relaxed = true),
            player = localPlayer,
            libraryRepository = mockk<LibraryRepository>(relaxed = true),
            bandwidthSampleTracker = mockk<BandwidthSampleTracker>(relaxed = true),
            networkUtils = onlineNetwork,
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            httpDataSourceFactory = mockk(relaxed = true),
            dataSourceFactory = mockk(relaxed = true),
            trackManager = trackManager,
            dashManifestGenerator = dashManifestGenerator,
            mainDispatcher = Dispatchers.Unconfined
        )

        try {
            localManager.setAutoQualityEnabled(true)
            localManager.play("vid_dash_01", dashBundle, stream720, startPosition = 0L)
            assertTrue(localManager.isUsingNativeDashAbr)

            val http416 = HttpDataSource.InvalidResponseCodeException(
                416,
                "Range Not Satisfiable",
                null,
                emptyMap(),
                DataSpec.Builder().setUri("https://rr1.googlevideo.com/v720").build(),
                ByteArray(0)
            )
            val playbackError = PlaybackException(
                "Bad range",
                http416,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )
            localListenerSlot.captured.onPlayerError(playbackError)

            assertFalse(localManager.isUsingNativeDashAbr)
            verify(exactly = 1) { trackManager.clearVideoTrackConstraints(localPlayer) }
            verify(exactly = 2) { localPlayer.setMediaSource(any<MediaSource>(), any<Long>()) }
        } finally {
            localManager.cleanUp()
        }
    }

    @Test
    fun `onVideoSizeChanged dynamically syncs activeStreamQuality as DASH ABR upgrades resolution`() {
        playbackManager.setAutoQualityEnabled(true)
        playbackManager.play("vid_dash_01", dashBundle, stream360, startPosition = 0L)
        assertEquals("360p", playbackManager.activeStreamQuality.value)

        // ExoPlayer ABR silently upgrades to 720p then 1080p behind the scenes
        capturedListener.onVideoSizeChanged(VideoSize(1280, 720))
        assertEquals("720p", playbackManager.activeStreamQuality.value)

        capturedListener.onVideoSizeChanged(VideoSize(1920, 1080))
        assertEquals("1080p", playbackManager.activeStreamQuality.value)
    }

    @Test
    fun `non-DASH bundle falls back to single-stream source and clears video track constraints`() {
        val nonDashBundle = dashBundle.copy(dashVideoStreams = emptyList(), durationMs = 0L)
        every { dashManifestGenerator.canGenerateDashManifest(nonDashBundle) } returns false

        playbackManager.setAutoQualityEnabled(true)
        playbackManager.play("vid_dash_01", nonDashBundle, stream720, startPosition = 0L)

        assertFalse(playbackManager.isUsingNativeDashAbr)
        verify(exactly = 1) { trackManager.clearVideoTrackConstraints(player) }
        verify(exactly = 1) { player.setMediaSource(any<MediaSource>(), 0L) }
    }
}
