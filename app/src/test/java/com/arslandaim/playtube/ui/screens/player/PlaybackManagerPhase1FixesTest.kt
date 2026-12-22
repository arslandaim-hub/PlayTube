/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.arslandaim.playtube.data.network.AdaptiveDashManifestGenerator
import com.arslandaim.playtube.domain.model.SponsorSegment
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(UnstableApi::class)
class PlaybackManagerPhase1FixesTest {

    private lateinit var player: ExoPlayer
    private lateinit var trackManager: PlayerTrackManager
    private lateinit var playbackManager: PlaybackManager

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        every { Uri.fromFile(any()) } returns mockk(relaxed = true)

        player = mockk(relaxed = true)
        trackManager = mockk(relaxed = true)
        every { player.audioSessionId } returns 0
        every { player.currentMediaItem } returns MediaItem.Builder().setMediaId("vid_1").build()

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
            dashManifestGenerator = mockk<AdaptiveDashManifestGenerator>(relaxed = true),
            mainDispatcher = Dispatchers.Unconfined
        )
    }

    @After
    fun tearDown() {
        playbackManager.cleanUp()
        unmockkStatic(Uri::class)
        unmockkObject(PTLog)
    }

    @Test
    fun `checkAndSkipSponsorSegment skips once, avoids infinite loop, and restores FAST_SEEK_PARAMETERS`() {
        val sponsor = SponsorSegment(
            category = "sponsor",
            segment = listOf(10.0f, 30.0f),
            UUID = "seg-uuid-1"
        )
        playbackManager.setSponsorSegments(listOf(sponsor))

        val firstSkip = playbackManager.checkAndSkipSponsorSegment(currentPos = 15_000L)
        assertNotNull(firstSkip)
        assertEquals("seg-uuid-1", firstSkip?.UUID)

        // Subsequent ticks inside the same segment (e.g. while buffering or if user seeks back) must NOT re-skip
        assertNull(playbackManager.checkAndSkipSponsorSegment(currentPos = 29_500L))
        assertNull(playbackManager.checkAndSkipSponsorSegment(currentPos = 12_000L))

        verifyOrder {
            player.setSeekParameters(SeekParameters.EXACT)
            player.seekTo(30_000L)
            player.setSeekParameters(PlaybackManager.FAST_SEEK_PARAMETERS)
        }
        verify(exactly = 1) { player.seekTo(30_000L) }
    }

    @Test
    fun `setSponsorSegments clears previously skipped segment tracking`() {
        val sponsor = SponsorSegment(
            category = "sponsor",
            segment = listOf(5.0f, 20.0f),
            UUID = "seg-uuid-reset"
        )
        playbackManager.setSponsorSegments(listOf(sponsor))
        assertNotNull(playbackManager.checkAndSkipSponsorSegment(10_000L))
        assertNull(playbackManager.checkAndSkipSponsorSegment(10_000L))

        // Setting segments again (e.g., new video load) allows skipping again
        playbackManager.setSponsorSegments(listOf(sponsor))
        assertNotNull(playbackManager.checkAndSkipSponsorSegment(10_000L))
    }

    @Test
    fun `playLocal respects disabled CC preference instead of forcing captions on`() {
        val offlineSub = SubtitleItem(
            id = "en:offline",
            url = "file:///offline_en.vtt",
            languageTag = "en",
            format = "vtt",
            isAutoGenerated = false,
            name = "English"
        )
        val bundle = StreamBundle(
            videoStreams = emptyList(),
            audioStreams = emptyList(),
            title = "Offline Video",
            uploaderName = "Channel",
            uploaderUrl = null,
            uploaderThumbnailUrl = null,
            uploaderSubscriberCount = null,
            description = "",
            viewCount = 0L,
            likeCount = 0L,
            uploadDate = null,
            thumbnailUrl = null,
            subtitles = listOf(offlineSub)
        )

        // User has CC turned OFF
        playbackManager.updateCcState(enabled = false, preferredLang = null, selectedSubtitle = null)

        playbackManager.playLocal(
            videoId = "offline_1",
            file = File("dummy.mp4"),
            title = "Offline Video",
            uploader = "Channel",
            thumbnail = null,
            bundle = bundle
        )

        verify { trackManager.updateCcState(player, false, offlineSub, "en") }
        verify(exactly = 0) { trackManager.updateCcState(player, true, any(), any()) }
    }

    @Test
    fun `playLocal enables subtitle track when user has CC enabled`() {
        val offlineSub = SubtitleItem(
            id = "en:offline",
            url = "file:///offline_en.vtt",
            languageTag = "en",
            format = "vtt",
            isAutoGenerated = false,
            name = "English"
        )
        val bundle = StreamBundle(
            videoStreams = emptyList(),
            audioStreams = emptyList(),
            title = "Offline Video",
            uploaderName = "Channel",
            uploaderUrl = null,
            uploaderThumbnailUrl = null,
            uploaderSubscriberCount = null,
            description = "",
            viewCount = 0L,
            likeCount = 0L,
            uploadDate = null,
            thumbnailUrl = null,
            subtitles = listOf(offlineSub)
        )

        // User has CC turned ON
        playbackManager.updateCcState(enabled = true, preferredLang = "en", selectedSubtitle = null)

        playbackManager.playLocal(
            videoId = "offline_2",
            file = File("dummy.mp4"),
            title = "Offline Video",
            uploader = "Channel",
            thumbnail = null,
            bundle = bundle
        )

        verify { trackManager.updateCcState(player, true, offlineSub, "en") }
    }
}
