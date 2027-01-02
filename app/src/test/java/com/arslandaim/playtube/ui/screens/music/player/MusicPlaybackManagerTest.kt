/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.music.MediaAudioCoordinator
import com.arslandaim.playtube.domain.music.MusicRecommendationEngine
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.domain.repository.ResolvedMusicStream
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(UnstableApi::class)
class MusicPlaybackManagerTest {

    private lateinit var player: ExoPlayer
    private lateinit var playerListener: Player.Listener
    private lateinit var queueManager: MusicQueueManager
    private lateinit var musicRepository: MusicRepository
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var playbackManager: MusicPlaybackManager

    private val playlist = mutableListOf<MediaItem>()
    private var currentWindowIdx = 0
    private var currentPosMs = 0L
    private var currentPlayWhenReady = false
    private var currentPlaybackState = Player.STATE_READY

    private fun track(id: String, durationMs: Long = 200_000L) = MusicTrack(
        videoId = id,
        title = "Title $id",
        artist = "Artist $id",
        thumbnailUrl = "",
        durationMs = durationMs
    )

    private fun resolvedStream(id: String, durationMs: Long = 200_000L) = ResolvedMusicStream(
        uri = "https://cdn.googlevideo.com/audio/$id.webm",
        isLocalFile = false,
        mimeType = "audio/webm",
        bitrateKbps = 160,
        durationMs = durationMs,
        contentLength = 4_000_000L
    )

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.i(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers {
            val raw = firstArg<String>()
            mockk<Uri>(relaxed = true) {
                every { this@mockk.toString() } returns raw
            }
        }

        playlist.clear()
        currentWindowIdx = 0
        currentPosMs = 0L
        currentPlayWhenReady = false
        currentPlaybackState = Player.STATE_READY

        val listenerSlot = slot<Player.Listener>()
        player = mockk(relaxed = true)
        every { player.addListener(capture(listenerSlot)) } returns Unit
        every { player.audioSessionId } returns C.AUDIO_SESSION_ID_UNSET
        every { player.mediaItemCount } answers { playlist.size }
        every { player.currentMediaItemIndex } answers { currentWindowIdx }
        every { player.currentMediaItem } answers { playlist.getOrNull(currentWindowIdx) }
        every { player.getMediaItemAt(any()) } answers { playlist[firstArg()] }
        every { player.currentPosition } answers { currentPosMs }
        every { player.duration } returns 200_000L
        every { player.playbackState } answers { currentPlaybackState }
        every { player.playWhenReady } answers { currentPlayWhenReady }
        every { player.playWhenReady = any() } answers { currentPlayWhenReady = firstArg() }
        every { player.isPlaying } answers { currentPlayWhenReady && currentPlaybackState == Player.STATE_READY }

        every { player.setMediaItem(any(), any<Long>()) } answers {
            playlist.clear()
            playlist.add(firstArg())
            currentWindowIdx = 0
            currentPosMs = secondArg()
        }
        every { player.addMediaItem(any()) } answers {
            playlist.add(firstArg())
        }
        every { player.replaceMediaItems(any(), any(), any()) } answers {
            val from = firstArg<Int>().coerceIn(0, playlist.size)
            val to = secondArg<Int>().coerceIn(from, playlist.size)
            val items = thirdArg<List<MediaItem>>()
            playlist.subList(from, to).clear()
            playlist.addAll(from, items)
        }
        every { player.removeMediaItem(any()) } answers {
            val idx = firstArg<Int>()
            if (idx in playlist.indices) {
                playlist.removeAt(idx)
                if (idx < currentWindowIdx) {
                    currentWindowIdx = (currentWindowIdx - 1).coerceAtLeast(0)
                }
            }
        }
        every { player.removeMediaItems(any(), any()) } answers {
            val from = firstArg<Int>().coerceIn(0, playlist.size)
            val to = secondArg<Int>().coerceIn(from, playlist.size)
            playlist.subList(from, to).clear()
        }
        every { player.clearMediaItems() } answers {
            playlist.clear()
            currentWindowIdx = 0
        }
        every { player.seekTo(any<Int>(), any<Long>()) } answers {
            currentWindowIdx = firstArg()
            currentPosMs = secondArg()
        }
        every { player.seekTo(any<Long>()) } answers {
            currentPosMs = firstArg()
        }

        preferencesManager = mockk(relaxed = true) {
            every { musicStreamingQuality } returns flowOf(MusicAudioQuality.HIGH.name)
            every { isMusicAutoplayEnabled } returns flowOf(false)
            every { isMusicSkipSilenceEnabled } returns flowOf(false)
            every { isMusicLoudnessNormalizationEnabled } returns flowOf(false)
            every { isMusicAmoledDynamicColorEnabled } returns flowOf(true)
            every { isMusicHistoryPaused } returns flowOf(true)
        }

        musicRepository = mockk(relaxed = true) {
            every { peekResolvedAudioStream(any(), any()) } returns null
            every { observeLikeStatus(any()) } returns flowOf(MusicLikeStatus.NONE)
        }

        queueManager = MusicQueueManager()
        queueManager.setAutoplayEnabled(false)

        playbackManager = MusicPlaybackManager(
            context = mockk<Context>(relaxed = true),
            player = player,
            musicDataSourceFactory = mockk<DataSource.Factory>(relaxed = true),
            musicCacheProvider = { mockk<SimpleCache>(relaxed = true) },
            queueManager = queueManager,
            musicRepository = musicRepository,
            recommendationEngine = mockk<MusicRecommendationEngine>(relaxed = true),
            mediaAudioCoordinator = MediaAudioCoordinator(),
            preferencesManager = preferencesManager,
            connectivityObserver = null,
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined
        )
        playerListener = listenerSlot.captured
    }

    @After
    fun tearDown() {
        playbackManager.release()
        unmockkStatic(Uri::class)
        unmockkObject(PTLog)
    }

    @Test
    fun `synchronous peekResolvedAudioStream starts ExoPlayer immediately without intermediate stop stall`() {
        val t1 = track("cold_warmed_1")
        val warmedStream = resolvedStream("cold_warmed_1")
        every { musicRepository.peekResolvedAudioStream("cold_warmed_1", any()) } returns warmedStream

        playbackManager.playTrack(t1)

        assertEquals(1, playlist.size)
        assertEquals("cold_warmed_1", playlist[0].mediaId)
        assertTrue(currentPlayWhenReady)
        verify(exactly = 0) { player.stop() }
        verify(exactly = 1) { player.prepare() }
        coVerify(exactly = 0) { musicRepository.resolveAudioStream("cold_warmed_1", any(), any()) }
    }

    @Test
    fun `pause and resume while stream is resolving update buffering state responsively and honor final intent`() {
        val streamGate = CompletableDeferred<ResolvedMusicStream?>()
        coEvery { musicRepository.resolveAudioStream("slow_1", any(), any()) } coAnswers {
            streamGate.await()
        }

        playbackManager.playTrack(track("slow_1"))

        // While resolving, UI shows buffering spinner (isBuffering = true, isPlaying = false)
        assertTrue(playbackManager.isBuffering.value)
        assertFalse(playbackManager.isPlaying.value)

        // User taps Pause while still resolving -> immediate feedback (spinner clears)
        playbackManager.pause()
        assertFalse(playbackManager.isBuffering.value)
        assertFalse(playbackManager.isPlaying.value)

        // Stream finishes resolving while user intends Pause -> prepares paused without auto-starting audio!
        streamGate.complete(resolvedStream("slow_1"))
        assertEquals(1, playlist.size)
        assertEquals("slow_1", playlist[0].mediaId)
        assertFalse(currentPlayWhenReady)
        assertFalse(playbackManager.isBuffering.value)

        // Now test tapping Pause then Resume before resolution completes
        val streamGate2 = CompletableDeferred<ResolvedMusicStream?>()
        coEvery { musicRepository.resolveAudioStream("slow_2", any(), any()) } coAnswers {
            streamGate2.await()
        }
        playbackManager.playTrack(track("slow_2"))
        playbackManager.pause()
        assertFalse(playbackManager.isBuffering.value)

        playbackManager.resume()
        assertTrue(playbackManager.isBuffering.value)

        streamGate2.complete(resolvedStream("slow_2"))
        assertTrue(currentPlayWhenReady)
        assertEquals("slow_2", playlist[0].mediaId)
    }

    @Test
    fun `native lookahead arms index 1 re-arms on playNext and executes 0ms skipToNext`() {
        val t1 = track("s1")
        val t2 = track("s2")
        val tUrgent = track("urgent_next")

        every { musicRepository.peekResolvedAudioStream("s1", any()) } returns resolvedStream("s1")
        coEvery { musicRepository.prefetchAudioStream("s2", any()) } returns resolvedStream("s2")
        coEvery { musicRepository.prefetchAudioStream("urgent_next", any()) } returns resolvedStream("urgent_next")

        playbackManager.playTrack(track = t1, queue = listOf(t1, t2), startIndex = 0)

        // Active track at index 0 + armed lookahead track s2 at index 1!
        assertEquals(listOf("s1", "s2"), playlist.map { it.mediaId })

        // User queues tUrgent via "Play Next" -> lookahead slot 1 immediately updates to urgent_next!
        playbackManager.playNext(tUrgent)
        assertEquals(listOf("s1", "urgent_next"), playlist.map { it.mediaId })

        // User taps Next -> 0ms direct transition into armed index 1 without tearing down ExoPlayer!
        playbackManager.skipToNext(isAutoAdvance = false)
        assertEquals("urgent_next", queueManager.currentTrack.value?.videoId)
        assertEquals("urgent_next", playlist[0].mediaId)
        // And s2 is now armed as the new index-1 lookahead!
        assertEquals(listOf("urgent_next", "s2"), playlist.map { it.mediaId })
        verify(exactly = 0) { player.stop() }
    }

    @Test
    fun `gapless onMediaItemTransition AUTO advances queue prunes finished item and arms next track`() {
        val t1 = track("g1")
        val t2 = track("g2")
        val t3 = track("g3")

        every { musicRepository.peekResolvedAudioStream("g1", any()) } returns resolvedStream("g1")
        coEvery { musicRepository.prefetchAudioStream("g2", any()) } returns resolvedStream("g2")
        coEvery { musicRepository.prefetchAudioStream("g3", any()) } returns resolvedStream("g3")

        playbackManager.playTrack(track = t1, queue = listOf(t1, t2, t3), startIndex = 0)
        assertEquals(listOf("g1", "g2"), playlist.map { it.mediaId })

        // Simulate Media3 seamlessly auto-advancing at end of g1 into index 1 (g2)
        currentWindowIdx = 1
        val transitionedItem = playlist[1]
        playerListener.onMediaItemTransition(transitionedItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)

        // Queue advanced to g2, finished g1 was pruned from index 0, and g3 is now armed at index 1!
        assertEquals("g2", queueManager.currentTrack.value?.videoId)
        assertEquals(1, queueManager.currentIndex.value)
        assertEquals(listOf("g2", "g3"), playlist.map { it.mediaId })
    }

    @Test
    fun `onPlayerError retries with forceRefresh at exact interrupted currentPosition`() {
        val t1 = track("err_track")
        every { musicRepository.peekResolvedAudioStream("err_track", any()) } returns resolvedStream("err_track")
        coEvery {
            musicRepository.resolveAudioStream("err_track", any(), forceRefresh = true)
        } returns resolvedStream("err_track")

        playbackManager.playTrack(t1)
        currentPosMs = 74_500L

        mockkStatic(android.os.SystemClock::class)
        try {
            every { android.os.SystemClock.elapsedRealtime() } returns 1_000L
            val ioError = PlaybackException(
                "Expired stream URL",
                null,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )
            playerListener.onPlayerError(ioError)

            coVerify(exactly = 1) {
                musicRepository.resolveAudioStream("err_track", any(), forceRefresh = true)
            }
            assertEquals(74_500L, currentPosMs)
            assertEquals(74_500L, playbackManager.positionMs.value)
            assertTrue(currentPlayWhenReady)
        } finally {
            unmockkStatic(android.os.SystemClock::class)
        }
    }
}
