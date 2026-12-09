/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.home

import android.content.Context
import android.media.AudioManager
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.network.PoTokenProvider
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.model.SubtitleItem
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.ui.screens.player.MiniPlayerManager
import com.arslandaim.playtube.ui.screens.player.MiniPlayerVisibility
import com.arslandaim.playtube.utils.ConnectivityObserver
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.SubtitleSanitizer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InlineFeedPlayerManagerTest {

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private lateinit var videoRepository: VideoRepository
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var miniPlayerManager: MiniPlayerManager
    private lateinit var connectivityObserver: ConnectivityObserver
    private lateinit var manager: InlineFeedPlayerManager

    private val inlineEnabledFlow = MutableStateFlow(true)
    private val preferredSubtitleLangFlow = MutableStateFlow<String?>("en")
    private val miniPlayerVisibilityFlow = MutableStateFlow<MiniPlayerVisibility>(MiniPlayerVisibility.Hidden)
    private val connectivityFlow = MutableStateFlow(ConnectivityObserver.Status.Available)

    private fun sampleVideo(id: String = "vid12345678") = VideoItem(
        id = id,
        title = "Sample Video",
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        uploaderName = "Channel",
        uploaderUrl = "https://www.youtube.com/@Channel",
        viewCount = 1_000L,
        uploadDate = "1 day ago",
        duration = 120L,
        isShort = false
    )

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        context = mockk(relaxed = true)
        audioManager = mockk(relaxed = true)
        every { context.getSystemService(Context.AUDIO_SERVICE) } returns audioManager

        videoRepository = mockk(relaxed = true)
        preferencesManager = mockk(relaxed = true)
        miniPlayerManager = mockk(relaxed = true)
        connectivityObserver = mockk(relaxed = true)

        every { preferencesManager.isInlinePlaybackEnabled } returns inlineEnabledFlow
        every { preferencesManager.preferredSubtitleLanguage } returns preferredSubtitleLangFlow
        every { miniPlayerManager.visibilityState } returns miniPlayerVisibilityFlow
        every { connectivityObserver.observe() } returns connectivityFlow

        manager = InlineFeedPlayerManager(
            context = context,
            videoRepository = videoRepository,
            dataSourceFactory = mockk<DataSource.Factory>(relaxed = true),
            bandwidthMeter = mockk<BandwidthMeter>(relaxed = true),
            preferencesManager = preferencesManager,
            miniPlayerManager = miniPlayerManager,
            connectivityObserver = connectivityObserver,
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            poTokenProvider = PoTokenProvider(),
            mainDispatcher = Dispatchers.Unconfined
        )
    }

    @After
    fun tearDown() {
        manager.releasePlayer()
        unmockkObject(PTLog)
    }

    @Test
    fun `foreground eligibility requires both app foreground and Home host resumed`() {
        // Starts false until HomeScreen resumes
        assertFalse(manager.isForegroundEligible.value)

        manager.setHostResumed(true)
        assertTrue(manager.isForegroundEligible.value)

        // Minimizing app immediately disables eligibility
        manager.setAppInForeground(false)
        assertFalse(manager.isForegroundEligible.value)

        // Returning to app restores eligibility while HomeScreen is still resumed
        manager.setAppInForeground(true)
        assertTrue(manager.isForegroundEligible.value)

        // Navigating away from HomeScreen disables eligibility
        manager.setHostResumed(false)
        assertFalse(manager.isForegroundEligible.value)
    }

    @Test
    fun `startInlinePlayback is blocked when app is backgrounded or Home host is not resumed`() = runBlocking {
        manager.setAppInForeground(false)
        manager.setHostResumed(true)
        manager.startInlinePlayback(sampleVideo())

        assertNull(manager.activeVideoId.value)
        assertNull(manager.getPlayerForActivePlayback())
        assertFalse(manager.isPlaying.value)
        coVerify(exactly = 0) { videoRepository.getStreamBundle(any(), any()) }

        manager.setAppInForeground(true)
        manager.setHostResumed(false)
        manager.startInlinePlayback(sampleVideo())

        assertNull(manager.activeVideoId.value)
        assertNull(manager.getPlayerForActivePlayback())
        coVerify(exactly = 0) { videoRepository.getStreamBundle(any(), any()) }
    }

    @Test
    fun `minimizing app while stream bundle fetch is in flight cancels playback cleanly`() = runBlocking {
        val gate = CompletableDeferred<StreamBundle>()
        val video = sampleVideo("vid_inflight")
        coEvery { videoRepository.getStreamBundle(video.id, false) } coAnswers { gate.await() }

        manager.setAppInForeground(true)
        manager.setHostResumed(true)
        manager.startInlinePlayback(video)
        assertEquals(video.id, manager.activeVideoId.value)

        // User minimizes app before stream resolution returns
        manager.setAppInForeground(false)
        assertNull(manager.activeVideoId.value)
        assertFalse(manager.isPlaying.value)
        assertFalse(manager.hasSubtitles.value)
        assertNull(manager.getPlayerForActivePlayback())

        // Stream bundle resolves late in the background -> must not start or retain active state
        gate.complete(
            StreamBundle(
                videoStreams = listOf(StreamItem(url = "https://example.com/360.mp4", quality = "360p", format = "mp4")),
                audioStreams = emptyList(),
                title = video.title,
                uploaderName = video.uploaderName,
                uploaderUrl = video.uploaderUrl,
                uploaderThumbnailUrl = null,
                description = null,
                viewCount = video.viewCount,
                uploadDate = video.uploadDate,
                thumbnailUrl = video.thumbnailUrl,
                subtitles = listOf(SubtitleItem(url = "https://example.com/en.vtt", languageTag = "en", format = "vtt"))
            )
        )
        delay(50)

        assertNull(manager.activeVideoId.value)
        assertFalse(manager.isPlaying.value)
        assertFalse(manager.hasSubtitles.value)
        assertNull(manager.getPlayerForActivePlayback())
    }

    @Test
    fun `toggleSubtitles flips enabled state and clears active subtitle text when disabled`() {
        assertFalse(manager.isSubtitlesEnabled.value)

        manager.toggleSubtitles()
        assertTrue(manager.isSubtitlesEnabled.value)

        manager.toggleSubtitles()
        assertFalse(manager.isSubtitlesEnabled.value)
        assertNull(manager.activeSubtitleText.value)
    }

    @Test
    fun `selectSubtitleTrack prefers manual matching language over auto-generated and falls back to English`() {
        val enAsr = SubtitleItem(url = "u1", languageTag = "en", format = "vtt", isAutoGenerated = true)
        val enManual = SubtitleItem(url = "u2", languageTag = "en", format = "vtt", isAutoGenerated = false)
        val esManual = SubtitleItem(url = "u3", languageTag = "es", format = "vtt", isAutoGenerated = false)

        assertEquals(enManual, InlineFeedPlayerManager.selectSubtitleTrack(listOf(enAsr, enManual, esManual), "en"))
        assertEquals(esManual, InlineFeedPlayerManager.selectSubtitleTrack(listOf(enAsr, enManual, esManual), "es"))
        assertEquals(enManual, InlineFeedPlayerManager.selectSubtitleTrack(listOf(enAsr, enManual, esManual), "fr"))
        assertNull(InlineFeedPlayerManager.selectSubtitleTrack(emptyList(), "en"))
    }

    @Test
    fun `SubtitleSanitizer parses WebVTT cues and finds active caption text accurately`() {
        val rawVtt = """
            WEBVTT

            1
            00:00:01.000 --> 00:00:03.500
            Hello <b>world</b>

            2
            00:00:05.000 --> 00:00:08.000
            Second caption line
        """.trimIndent()

        val sanitized = SubtitleSanitizer.sanitizeWebVtt(rawVtt)
        val cues = SubtitleSanitizer.parseWebVttCues(sanitized)

        assertEquals(2, cues.size)
        assertNull(SubtitleSanitizer.findActiveCueText(cues, 500L))
        assertEquals("Hello world", SubtitleSanitizer.findActiveCueText(cues, 1_000L))
        assertEquals("Hello world", SubtitleSanitizer.findActiveCueText(cues, 2_500L))
        assertNull(SubtitleSanitizer.findActiveCueText(cues, 4_200L))
        assertEquals("Second caption line", SubtitleSanitizer.findActiveCueText(cues, 6_000L))
        assertNull(SubtitleSanitizer.findActiveCueText(cues, 9_500L))
    }
}
