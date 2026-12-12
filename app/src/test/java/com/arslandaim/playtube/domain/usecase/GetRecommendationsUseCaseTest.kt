/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.BlacklistEntity
import com.arslandaim.playtube.data.local.BlacklistType
import com.arslandaim.playtube.data.local.ChannelAffinityEntity
import com.arslandaim.playtube.data.local.HistoryEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.RelatedGraphEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.local.UserInterestEntity
import com.arslandaim.playtube.data.network.ChannelRssParser
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.recommendation.CanonicalTopic
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class GetRecommendationsUseCaseTest {

    private fun video(
        id: String,
        title: String = "Video $id",
        uploader: String = "Channel $id",
        uploaderUrl: String? = "https://www.youtube.com/channel/UC${id.padEnd(22, '0').take(22)}",
        isShort: Boolean = false
    ): VideoItem {
        return VideoItem(
            id = id,
            title = title,
            thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            uploaderName = uploader,
            uploaderUrl = uploaderUrl,
            viewCount = 10_000L,
            uploadDate = "2 days ago",
            duration = if (isShort) 25L else 420L,
            isShort = isShort
        )
    }

    private fun bundleWithRelated(related: List<VideoItem>): StreamBundle {
        return StreamBundle(
            videoStreams = emptyList(),
            audioStreams = emptyList(),
            bestAudioStreamUrl = null,
            title = "Seed Video",
            description = "",
            uploaderName = "Seed Channel",
            uploaderUrl = null,
            uploaderThumbnailUrl = null,
            thumbnailUrl = null,
            viewCount = 100L,
            uploadDate = "1 day ago",
            relatedVideos = related
        )
    }

    @Test
    fun `co-watch graph consensus ranks multi-seed video ahead of single-seed without keyword search`() = runBlocking {
        val searchRepository = mockk<SearchRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        val channelRssParser = mockk<ChannelRssParser>(relaxed = true)

        val now = System.currentTimeMillis()
        // 20 local graph edges so live related backfill & cold-start search are not needed
        val graphEdges = mutableListOf<RelatedGraphEntity>()
        // Consensus candidate recommended by 3 distinct watched seeds
        listOf("seed_a", "seed_b", "seed_c").forEach { seed ->
            graphEdges.add(
                RelatedGraphEntity(
                    edgeKey = "${seed}_consensus_vid",
                    sourceVideoId = seed,
                    candidateVideoId = "consensus_vid",
                    title = "Deep Systems Architecture Talk",
                    thumbnailUrl = "https://i.ytimg.com/vi/consensus_vid/hqdefault.jpg",
                    uploaderName = "ConsensusCreator",
                    duration = 900L,
                    inferredTopic = CanonicalTopic.PROGRAMMING_DEV.displayName,
                    edgeWeight = 1.6f,
                    timestamp = now
                )
            )
        }
        // Single-edge filler candidates
        for (i in 1..18) {
            graphEdges.add(
                RelatedGraphEntity(
                    edgeKey = "seed_a_single_$i",
                    sourceVideoId = "seed_a",
                    candidateVideoId = "single_$i",
                    title = "Single Edge Video $i",
                    thumbnailUrl = "https://i.ytimg.com/vi/single_$i/hqdefault.jpg",
                    uploaderName = "SingleCreator$i",
                    duration = 600L,
                    inferredTopic = CanonicalTopic.LIFESTYLE.displayName,
                    edgeWeight = 0.8f,
                    timestamp = now - 5L * 24 * 60 * 60 * 1000
                )
            )
        }

        coEvery { libraryRepository.getTopInterests(any()) } returns listOf(
            UserInterestEntity(CanonicalTopic.PROGRAMMING_DEV.displayName, 12f)
        )
        every { libraryRepository.getSubscriptions() } returns flowOf(emptyList())
        every { libraryRepository.getFavorites() } returns flowOf(emptyList())
        coEvery { libraryRepository.getRecentHistory(any()) } returns emptyList()
        coEvery { libraryRepository.getRecentRelatedGraphEdges(any()) } returns graphEdges
        coEvery { libraryRepository.getAllChannelAffinitiesStatic() } returns emptyList()
        coEvery { libraryRepository.getBlacklistStatic() } returns emptyList()
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        coEvery { channelRssParser.fetchChannelFeed(any()) } returns emptyList()
        coEvery { searchRepository.search(any(), any(), any(), any(), any()) } returns PaginatedList(emptyList(), null)
        coEvery { videoRepository.getTrendingVideos() } returns PaginatedList(emptyList(), null)

        val useCase = GetRecommendationsUseCase(
            searchRepository = searchRepository,
            videoRepository = videoRepository,
            libraryRepository = libraryRepository,
            preferencesManager = preferencesManager,
            channelRssParser = channelRssParser
        )

        val result = useCase(forceRefresh = true)
        assertTrue(result.isSuccess)
        val videos = result.getOrThrow()

        assertTrue("Expected recommendations from local co-watch graph", videos.size >= 15)
        assertTrue(
            "3-seed co-watch consensus video must rank at the very top, got ${videos.first().id}",
            videos.first().id == "consensus_vid"
        )
    }

    @Test
    fun `invoke fetches creator RSS uploads and live related seeds concurrently in a single parallel wave`() = runBlocking {
        val searchRepository = mockk<SearchRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>()
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val preferencesManager = mockk<PreferencesManager>()
        val channelRssParser = mockk<ChannelRssParser>()

        coEvery { libraryRepository.getTopInterests(any()) } returns listOf(
            UserInterestEntity(CanonicalTopic.PROGRAMMING_DEV.displayName, 10f)
        )
        every { libraryRepository.getSubscriptions() } returns flowOf(
            listOf(
                SubscriptionEntity("UC1111111111111111111111", "SubOne"),
                SubscriptionEntity("UC2222222222222222222222", "SubTwo")
            )
        )
        every { libraryRepository.getFavorites() } returns flowOf(emptyList())
        coEvery { libraryRepository.getRecentHistory(any()) } returns listOf(
            HistoryEntity("watched_1", "Watched 1", "", "Ch1"),
            HistoryEntity("watched_2", "Watched 2", "", "Ch2")
        )
        coEvery { libraryRepository.getRecentRelatedGraphEdges(any()) } returns emptyList()
        coEvery { libraryRepository.getAllChannelAffinitiesStatic() } returns listOf(
            ChannelAffinityEntity(
                channelKey = "UC3333333333333333333333",
                channelId = "UC3333333333333333333333",
                channelName = "TopCreator",
                affinityScore = 15f
            )
        )
        coEvery { libraryRepository.getBlacklistStatic() } returns emptyList()
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)

        val inFlight = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)

        coEvery { channelRssParser.fetchChannelFeed(any()) } coAnswers {
            val cid = firstArg<String>()
            val active = inFlight.incrementAndGet()
            maxConcurrent.accumulateAndGet(active, ::maxOf)
            delay(120L)
            inFlight.decrementAndGet()
            (1..3).map { idx -> video("rss_${cid.takeLast(4)}_$idx", "Upload $idx", uploader = "Creator_$cid") }
        }
        coEvery { videoRepository.getStreamBundle(any()) } coAnswers {
            val seedId = firstArg<String>()
            val active = inFlight.incrementAndGet()
            maxConcurrent.accumulateAndGet(active, ::maxOf)
            delay(120L)
            inFlight.decrementAndGet()
            bundleWithRelated((1..3).map { idx -> video("r_${seedId}_$idx", "Related to $seedId #$idx") })
        }
        coEvery { searchRepository.search(any(), any(), any(), any(), any()) } returns PaginatedList(emptyList(), null)
        coEvery { videoRepository.getTrendingVideos() } returns PaginatedList(emptyList(), null)

        val useCase = GetRecommendationsUseCase(
            searchRepository = searchRepository,
            videoRepository = videoRepository,
            libraryRepository = libraryRepository,
            preferencesManager = preferencesManager,
            channelRssParser = channelRssParser
        )

        val result = useCase(forceRefresh = true)

        assertTrue(result.isSuccess)
        val videos = result.getOrThrow()
        assertTrue("Expected candidates from RSS uploads and related seeds", videos.size >= 12)
        assertTrue(
            "Expected >= 3 concurrent source fetches, got ${maxConcurrent.get()}",
            maxConcurrent.get() >= 3
        )
        // Must NEVER run keyword search on subscription names
        coVerify(exactly = 0) { searchRepository.search(eq("SubOne"), any(), any(), any(), any()) }
        coVerify(exactly = 0) { searchRepository.search(eq("SubTwo"), any(), any(), any(), any()) }
    }

    @Test
    fun `invoke isolates failing sources and filters watched, blacklisted, suppressed, and short videos`() = runBlocking {
        val searchRepository = mockk<SearchRepository>()
        val videoRepository = mockk<VideoRepository>()
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val preferencesManager = mockk<PreferencesManager>()
        val channelRssParser = mockk<ChannelRssParser>()

        coEvery { libraryRepository.getTopInterests(any()) } returns listOf(
            UserInterestEntity(CanonicalTopic.SCIENCE_SPACE.displayName, 10f)
        )
        every { libraryRepository.getSubscriptions() } returns flowOf(emptyList())
        every { libraryRepository.getFavorites() } returns flowOf(emptyList())
        coEvery { libraryRepository.getRecentHistory(any()) } returns listOf(
            HistoryEntity("watched_vid", "Watched", "", "Ch")
        )
        coEvery { libraryRepository.getRecentRelatedGraphEdges(any()) } returns emptyList()
        coEvery { libraryRepository.getAllChannelAffinitiesStatic() } returns listOf(
            ChannelAffinityEntity(
                channelKey = "name:annoyingchannel",
                channelName = "AnnoyingChannel",
                affinityScore = -6f,
                dismissCount = 3
            )
        )
        coEvery { libraryRepository.getBlacklistStatic() } returns listOf(
            BlacklistEntity("blocked_vid", BlacklistType.VIDEO)
        )
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        coEvery { channelRssParser.fetchChannelFeed(any()) } throws RuntimeException("RSS error")
        coEvery { searchRepository.search(any(), any(), any(), any(), any()) } returns PaginatedList(
            items = listOf(
                SearchItem.Video(video("watched_vid", "Already Watched")),
                SearchItem.Video(video("blocked_vid", "Blocked Video")),
                SearchItem.Video(video("suppressed_vid", "Suppressed Creator Video", uploader = "AnnoyingChannel")),
                SearchItem.Video(video("short_vid", "Short clip #shorts", isShort = true)),
                SearchItem.Video(video("fresh_good_1", "Fresh Space Documentary 1")),
                SearchItem.Video(video("fresh_good_2", "Fresh Space Documentary 2"))
            ),
            nextPage = null
        )
        coEvery { videoRepository.getStreamBundle(any()) } throws RuntimeException("Related fetch failed")
        coEvery { videoRepository.getTrendingVideos() } returns PaginatedList(
            items = listOf(video("trend_1", "Trending Backup")),
            nextPage = null
        )

        val useCase = GetRecommendationsUseCase(
            searchRepository = searchRepository,
            videoRepository = videoRepository,
            libraryRepository = libraryRepository,
            preferencesManager = preferencesManager,
            channelRssParser = channelRssParser
        )

        val result = useCase(forceRefresh = true)
        assertTrue(result.isSuccess)
        val ids = result.getOrThrow().map { it.id }.toSet()

        assertTrue("fresh_good_1" in ids)
        assertTrue("fresh_good_2" in ids)
        assertTrue("trend_1" in ids)
        assertFalse("watched_vid" in ids)
        assertFalse("blocked_vid" in ids)
        assertFalse("suppressed_vid" in ids)
        assertFalse("short_vid" in ids)
    }
}
