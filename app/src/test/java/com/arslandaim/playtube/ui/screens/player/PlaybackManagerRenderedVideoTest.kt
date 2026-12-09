/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.InstantPlaybackTracker
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class PlaybackManagerRenderedVideoTest {

    private lateinit var player: ExoPlayer
    private lateinit var playbackManager: PlaybackManager
    private lateinit var capturedListener: Player.Listener

    private var activeMediaId: String? = null
    private var mockPlaybackState: Int = Player.STATE_IDLE

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkObject(InstantPlaybackTracker)
        every { InstantPlaybackTracker.onFirstFrameRendered(any()) } returns Unit

        player = mockk(relaxed = true)
        val listenerSlot = slot<Player.Listener>()
        every { player.addListener(capture(listenerSlot)) } returns Unit
        every { player.audioSessionId } returns 0
        every { player.playbackState } answers { mockPlaybackState }
        every { player.currentMediaItem } answers {
            activeMediaId?.let { id ->
                MediaItem.Builder().setMediaId(id).build()
            }
        }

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
            dashManifestGenerator = mockk<AdaptiveDashManifestGenerator>(relaxed = true),
            mainDispatcher = Dispatchers.Unconfined
        )

        capturedListener = listenerSlot.captured
    }

    @After
    fun tearDown() {
        playbackManager.cleanUp()
        unmockkObject(InstantPlaybackTracker)
        unmockkObject(PTLog)
    }

    @Test
    fun `renderedVideoId is null initially and updates when first frame renders`() {
        assertNull(playbackManager.renderedVideoId.value)

        activeMediaId = "vid_A"
        mockPlaybackState = Player.STATE_READY
        capturedListener.onRenderedFirstFrame()

        assertEquals("vid_A", playbackManager.renderedVideoId.value)
    }

    @Test
    fun `stop clears renderedVideoId and waits for new first frame before clearing thumbnail`() {
        activeMediaId = "vid_A"
        mockPlaybackState = Player.STATE_READY
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_A", playbackManager.renderedVideoId.value)

        // Related video tapped -> PlaybackManager.stop() is called immediately
        playbackManager.stop()
        assertNull(playbackManager.renderedVideoId.value)

        // New video source is set and enters buffering, then READY before first video frame hits surface
        activeMediaId = "vid_B"
        mockPlaybackState = Player.STATE_BUFFERING
        capturedListener.onMediaItemTransition(
            MediaItem.Builder().setMediaId("vid_B").build(),
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
        )
        assertNull(playbackManager.renderedVideoId.value)

        mockPlaybackState = Player.STATE_READY
        capturedListener.onPlaybackStateChanged(Player.STATE_READY)
        assertNull(playbackManager.renderedVideoId.value)

        // First decoded frame of vid_B renders -> thumbnail overlay hides
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_B", playbackManager.renderedVideoId.value)
    }

    @Test
    fun `same-video media transition preserves renderedVideoId during seamless quality switch`() {
        activeMediaId = "vid_A"
        mockPlaybackState = Player.STATE_READY
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_A", playbackManager.renderedVideoId.value)

        // Quality/audio switch replaces MediaSource for the same videoId without calling stop()
        mockPlaybackState = Player.STATE_BUFFERING
        capturedListener.onMediaItemTransition(
            MediaItem.Builder().setMediaId("vid_A").build(),
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
        )

        assertEquals("vid_A", playbackManager.renderedVideoId.value)
    }

    @Test
    fun `gapless auto transition updates renderedVideoId without waiting for redundant first-frame callback`() {
        activeMediaId = "vid_A"
        mockPlaybackState = Player.STATE_READY
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_A", playbackManager.renderedVideoId.value)

        activeMediaId = "vid_C"
        capturedListener.onMediaItemTransition(
            MediaItem.Builder().setMediaId("vid_C").build(),
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        )

        assertEquals("vid_C", playbackManager.renderedVideoId.value)
    }

    @Test
    fun `seek transition to preloaded next item hides stale frame while buffering and reveals on READY`() {
        activeMediaId = "vid_A"
        mockPlaybackState = Player.STATE_READY
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_A", playbackManager.renderedVideoId.value)

        activeMediaId = "vid_C"
        mockPlaybackState = Player.STATE_BUFFERING
        capturedListener.onMediaItemTransition(
            MediaItem.Builder().setMediaId("vid_C").build(),
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
        )
        assertNull(playbackManager.renderedVideoId.value)

        mockPlaybackState = Player.STATE_READY
        capturedListener.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals("vid_C", playbackManager.renderedVideoId.value)
    }

    @Test
    fun `null media item transition clears renderedVideoId`() {
        activeMediaId = "vid_A"
        mockPlaybackState = Player.STATE_READY
        capturedListener.onRenderedFirstFrame()
        assertEquals("vid_A", playbackManager.renderedVideoId.value)

        activeMediaId = null
        capturedListener.onMediaItemTransition(
            null,
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
        )
        assertNull(playbackManager.renderedVideoId.value)
    }
}
