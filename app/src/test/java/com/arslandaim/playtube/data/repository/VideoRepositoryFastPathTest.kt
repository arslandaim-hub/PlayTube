/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.network.BoundedMemoryCookieJar
import com.arslandaim.playtube.data.network.ClientGateTracker
import com.arslandaim.playtube.data.network.InFlightRequestCoalescer
import com.arslandaim.playtube.data.network.InnerTubeFallbackClient
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.data.network.ResolvedStreamCache
import com.arslandaim.playtube.data.network.YouTubeChannelPostsHelper
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VideoRepositoryFastPathTest {

    private lateinit var preferencesManager: PreferencesManager
    private lateinit var initializer: NewPipeInitializer
    private lateinit var resolvedStreamCache: ResolvedStreamCache
    private lateinit var coalescer: InFlightRequestCoalescer
    private lateinit var clientGateTracker: ClientGateTracker
    private lateinit var cookieJar: BoundedMemoryCookieJar
    private lateinit var httpClient: OkHttpClient
    private lateinit var fallbackClient: InnerTubeFallbackClient
    private lateinit var postsHelper: YouTubeChannelPostsHelper
    private lateinit var repository: VideoRepositoryImpl

    private val fastBundle = StreamBundle(
        videoStreams = listOf(
            StreamItem(
                url = "https://rr1.googlevideo.com/videoplayback?itag=136&c=IOS_PRODUCER",
                quality = "720p",
                format = "mp4",
                isAdaptive = true
            )
        ),
        audioStreams = emptyList(),
        title = "Fast Video",
        uploaderName = "Fast Channel",
        uploaderUrl = null,
        uploaderThumbnailUrl = null,
        description = null,
        viewCount = 100L,
        uploadDate = null,
        thumbnailUrl = null,
        isMetadataEnriched = false
    )

    private val fullBundle = fastBundle.copy(
        title = "Full Enriched Video",
        isMetadataEnriched = true
    )

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        preferencesManager = mockk(relaxed = true)
        every { preferencesManager.isIncognitoMode } returns flowOf(false)
        initializer = mockk(relaxed = true)
        resolvedStreamCache = mockk(relaxed = true)
        every { resolvedStreamCache.get(any()) } returns null
        coalescer = InFlightRequestCoalescer()
        clientGateTracker = ClientGateTracker()
        cookieJar = mockk(relaxed = true)
        httpClient = mockk(relaxed = true)
        fallbackClient = mockk(relaxed = true)
        postsHelper = mockk(relaxed = true)

        repository = spyk(
            VideoRepositoryImpl(
                preferencesManager = preferencesManager,
                initializer = initializer,
                resolvedStreamCache = resolvedStreamCache,
                inFlightRequestCoalescer = coalescer,
                clientGateTracker = clientGateTracker,
                cookieJar = cookieJar,
                extractorHttpClient = httpClient,
                innerTubeFallbackClient = fallbackClient,
                channelPostsHelper = postsHelper
            )
        )
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    @Test
    fun `getFastPlayableStreamBundle uses IOS_PRODUCER player-only fast path without calling full getStreamBundle`() = runBlocking {
        every { fallbackClient.fetchStreamBundle("vid123") } returns fastBundle

        val result = repository.getFastPlayableStreamBundle("vid123", forceRefresh = false)

        assertEquals("Fast Video", result.title)
        assertFalse(result.isMetadataEnriched)
        verify(exactly = 1) { fallbackClient.fetchStreamBundle("vid123") }
        coVerify(exactly = 0) { repository.getStreamBundle("vid123", any()) }
    }

    @Test
    fun `getFastPlayableStreamBundle returns cached enriched bundle without network calls`() = runBlocking {
        every { resolvedStreamCache.get("cachedVid") } returns fullBundle

        val result = repository.getFastPlayableStreamBundle("cachedVid", forceRefresh = false)

        assertEquals("Full Enriched Video", result.title)
        assertTrue(result.isMetadataEnriched)
        verify(exactly = 0) { fallbackClient.fetchStreamBundle(any()) }
        coVerify(exactly = 0) { repository.getStreamBundle(any(), any()) }
    }

    @Test
    fun `getFastPlayableStreamBundle falls back to full getStreamBundle when IOS_PRODUCER is demoted or forceRefresh is true`() = runBlocking {
        coEvery { repository.getStreamBundle("vidDemoted", false) } returns fullBundle
        coEvery { repository.getStreamBundle("vidRefresh", true) } returns fullBundle

        // Force refresh must bypass fast path
        val refreshed = repository.getFastPlayableStreamBundle("vidRefresh", forceRefresh = true)
        assertEquals("Full Enriched Video", refreshed.title)
        verify(exactly = 0) { fallbackClient.fetchStreamBundle("vidRefresh") }
        coVerify(exactly = 1) { repository.getStreamBundle("vidRefresh", true) }

        // Demoted IOS_PRODUCER must fall back cleanly
        clientGateTracker.recordFailure("IOS_PRODUCER", 403)
        val demoted = repository.getFastPlayableStreamBundle("vidDemoted", forceRefresh = false)
        assertEquals("Full Enriched Video", demoted.title)
        verify(exactly = 0) { fallbackClient.fetchStreamBundle("vidDemoted") }
        coVerify(exactly = 1) { repository.getStreamBundle("vidDemoted", false) }
    }
}
