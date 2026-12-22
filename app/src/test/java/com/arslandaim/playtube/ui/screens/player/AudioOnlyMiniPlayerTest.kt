/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.InstantPlaybackTracker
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(UnstableApi::class)
class AudioOnlyMiniPlayerTest {

    private lateinit var player: ExoPlayer
    private lateinit var playbackManager: PlaybackManager
    private lateinit var capturedListener: Player.Listener
    private lateinit var mockSingleSource: MediaSource

    private var activeMediaId: String? = null
    private var mockPositionMs: Long = 0L
    private var mockIsPlaying: Boolean = false
    private var mockPlayWhenReady: Boolean = false
    private var mockPlaybackState: Int = Player.STATE_READY
    private var currentTrackParams: TrackSelectionParameters = TrackSelectionParameters.DEFAULT

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkObject(InstantPlaybackTracker)
        every { InstantPlaybackTracker.onFirstFrameRendered(any()) } returns Unit

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers { mockk(relaxed = true) }

        mockSingleSource = mockk(relaxed = true)
        mockkConstructor(DefaultMediaSourceFactory::class)
        every {
            anyConstructed<DefaultMediaSourceFactory>().setLoadOnlySelectedTracks(any())
        } answers { self as DefaultMediaSourceFactory }
        every {
            anyConstructed<DefaultMediaSourceFactory>().createMediaSource(any<MediaItem>())
        } returns mockSingleSource

        player = mockk(relaxed = true)
        val listenerSlot = slot<Player.Listener>()
        every { player.addListener(capture(listenerSlot)) } returns Unit
        every { player.audioSessionId } returns 0
        every { player.currentPosition } answers { mockPositionMs }
        every { player.isPlaying } answers { mockIsPlaying }
        every { player.playWhenReady } answers { mockPlayWhenReady }
        every { player.playWhenReady = any() } answers { mockPlayWhenReady = firstArg() }
        every { player.playbackState } answers { mockPlaybackState }
        every { player.trackSelectionParameters } answers { currentTrackParams }
        every { player.trackSelectionParameters = any() } answers { currentTrackParams = firstArg() }
        every { player.currentMediaItem } answers {
            activeMediaId?.let { MediaItem.Builder().setMediaId(it).build() }
        }

        val dashGenerator = mockk<AdaptiveDashManifestGenerator>(relaxed = true)
        every { dashGenerator.canGenerateDashManifest(any()) } returns false

        playbackManager = PlaybackManager(
            context = mockk<Context>(relaxed = true),
            player = player,
            libraryRepository = mockk<LibraryRepository>(relaxed = true),
            bandwidthSampleTracker = mockk<BandwidthSampleTracker>(relaxed = true),
            networkUtils = mockk<NetworkUtils>(relaxed = true),
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            httpDataSourceFactory = mockk(relaxed = true),
            dataSourceFactory = mockk(relaxed = true),
            trackManager = mockk(relaxed = true),
            dashManifestGenerator = dashGenerator,
            mainDispatcher = Dispatchers.Unconfined
        )

        capturedListener = listenerSlot.captured
    }

    @After
    fun tearDown() {
        playbackManager.cleanUp()
        unmockkConstructor(DefaultMediaSourceFactory::class)
        unmockkStatic(Uri::class)
        unmockkObject(InstantPlaybackTracker)
        unmockkObject(PTLog)
    }

    private fun sampleBundle(title: String, stream: StreamItem): StreamBundle = StreamBundle(
        videoStreams = listOf(stream),
        audioStreams = listOf(
            StreamItem(url = "https://example.com/audio.m4a", quality = "128kbps", format = "m4a")
        ),
        bestAudioStreamUrl = "https://example.com/audio.m4a",
        title = title,
        description = "Sample description",
        uploaderName = "Sample Channel",
        uploaderUrl = "https://www.youtube.com/@Sample",
        uploaderThumbnailUrl = null,
        thumbnailUrl = "https://i.ytimg.com/vi/sample/hqdefault.jpg",
        viewCount = 12_000L,
        uploadDate = "2 days ago",
        durationMs = 600_000L
    )

    @Test
    fun `switching audio-only on and back to video continues from exact audio timestamp and clears stale frame`() {
        val stream = StreamItem(
            url = "https://example.com/video.mp4",
            quality = "720p",
            format = "mp4",
            height = 720,
            isAdaptive = true
        )
        val bundle = sampleBundle("Sample Video", stream)

        activeMediaId = "vid_1"
        mockIsPlaying = true
        mockPlayWhenReady = true
        playbackManager.play("vid_1", bundle, stream, startPosition = 0L)
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_1", playbackManager.renderedVideoId.value)

        // User taps Audio-Only button at 42.5s
        mockPositionMs = 42_500L
        playbackManager.setAudioOnlyMode(true)
        assertTrue(playbackManager.isAudioOnlyMode.value)
        verify { player.setMediaSource(any(), 42_500L) }
        assertTrue(mockPlayWhenReady)
        assertNull(playbackManager.renderedVideoId.value)

        // Audio advances to 95s while minimized, briefly buffering (isPlaying=false, playWhenReady=true)
        mockPositionMs = 95_000L
        mockIsPlaying = false
        mockPlayWhenReady = true
        playbackManager.setAudioOnlyMode(false)

        assertFalse(playbackManager.isAudioOnlyMode.value)
        verify { player.setMediaSource(any(), 95_000L) }
        assertTrue(mockPlayWhenReady)
        assertNull(playbackManager.renderedVideoId.value)

        // First video frame renders at 95s -> thumbnail overlay clears
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_1", playbackManager.renderedVideoId.value)
    }

    @Test
    fun `expanding from paused audio mini-player keeps video paused at exact timestamp`() {
        val stream = StreamItem(
            url = "https://example.com/video.mp4",
            quality = "720p",
            format = "mp4",
            height = 720,
            isAdaptive = true
        )
        val bundle = sampleBundle("Paused Video", stream)

        activeMediaId = "vid_2"
        playbackManager.play("vid_2", bundle, stream, startPosition = 0L)

        mockPositionMs = 30_000L
        mockIsPlaying = true
        mockPlayWhenReady = true
        playbackManager.setAudioOnlyMode(true)

        // User pauses inside the audio mini-player bar, then expands back to video
        mockPositionMs = 51_200L
        mockIsPlaying = false
        mockPlayWhenReady = false
        playbackManager.setAudioOnlyMode(false)

        verify { player.setMediaSource(any(), 51_200L) }
        assertFalse(mockPlayWhenReady)
    }

    @Test
    fun `local or live stream toggles video track disabled in-place without reloading media source`() {
        activeMediaId = "local_vid"
        capturedListener.onRenderedFirstFrame()
        assertEquals("local_vid", playbackManager.renderedVideoId.value)

        playbackManager.setAudioOnlyMode(true)
        assertTrue(playbackManager.isAudioOnlyMode.value)
        assertTrue(currentTrackParams.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))

        playbackManager.setAudioOnlyMode(false)
        assertFalse(playbackManager.isAudioOnlyMode.value)
        assertFalse(currentTrackParams.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
        assertNull(playbackManager.renderedVideoId.value)
    }

    @Test
    fun `background playback policy stays disabled by default for videos and enables automatically for audio-only`() {
        // Default video playback (setting OFF, audio-only OFF) -> background play disabled
        assertFalse(
            shouldAllowBackgroundPlayback(
                isBackgroundPlaySettingEnabled = false,
                isAudioOnlyMode = false
            )
        )

        // Audio-Only active with default setting OFF -> background play automatically enabled
        assertTrue(
            shouldAllowBackgroundPlayback(
                isBackgroundPlaySettingEnabled = false,
                isAudioOnlyMode = true
            )
        )

        // Normal video playback with Settings toggle explicitly ON -> background play enabled
        assertTrue(
            shouldAllowBackgroundPlayback(
                isBackgroundPlaySettingEnabled = true,
                isAudioOnlyMode = false
            )
        )

        // Both ON -> background play enabled
        assertTrue(
            shouldAllowBackgroundPlayback(
                isBackgroundPlaySettingEnabled = true,
                isAudioOnlyMode = true
            )
        )
    }
}
