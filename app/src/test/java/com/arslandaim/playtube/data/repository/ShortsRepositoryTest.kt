/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.ShortsHistoryDao
import com.arslandaim.playtube.data.local.ShortsHistoryEntity
import com.arslandaim.playtube.data.local.ShortsInterestDao
import com.arslandaim.playtube.data.local.ShortsInterestEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.network.NewPipeInitializer
import com.arslandaim.playtube.data.network.YouTubeShortsSearchHelper
import com.arslandaim.playtube.domain.model.DurationFilter
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.model.UploadDateFilter
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.SearchRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.Page

class ShortsRepositoryTest {

    private lateinit var initializer: NewPipeInitializer
    private lateinit var shortsSearchHelper: YouTubeShortsSearchHelper
    private lateinit var searchRepository: SearchRepository
    private lateinit var videoRepository: VideoRepository
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var shortsHistoryDao: FakeShortsHistoryDao
    private lateinit var shortsInterestDao: FakeShortsInterestDao
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var repository: TestableShortsRepository

    private var channelShortsProvider: (String, Page?) -> PaginatedList<VideoItem> = { _, _ ->
        PaginatedList(emptyList(), null)
    }

    private class FakeShortsHistoryDao : ShortsHistoryDao {
        val entries = LinkedHashMap<String, ShortsHistoryEntity>()
        override fun getAllShortsHistory(): Flow<List<ShortsHistoryEntity>> =
            MutableStateFlow(entries.values.sortedByDescending { it.timestamp })

        override suspend fun getRecentShortsHistory(limit: Int): List<ShortsHistoryEntity> =
            entries.values.sortedByDescending { it.timestamp }.take(limit)

        override suspend fun insertShortsHistory(entry: ShortsHistoryEntity) {
            entries[entry.videoId] = entry
        }

        override suspend fun deleteShortsHistory(videoId: String) {
            entries.remove(videoId)
        }

        override suspend fun clearShortsHistory() {
            entries.clear()
        }
    }

    private class FakeShortsInterestDao : ShortsInterestDao {
        val interests = LinkedHashMap<String, ShortsInterestEntity>()
        override suspend fun getTopInterests(limit: Int): List<ShortsInterestEntity> =
            interests.values.sortedByDescending { it.weight }.take(limit)

        override fun getAllInterestsFlow(): Flow<List<ShortsInterestEntity>> =
            MutableStateFlow(interests.values.sortedByDescending { it.weight })

        override suspend fun insertOrUpdate(interest: ShortsInterestEntity) {
            interests[interest.keyword] = interest
        }

        override suspend fun getInterest(keyword: String): ShortsInterestEntity? = interests[keyword]

        override suspend fun applyDecay(decayFactor: Float) {
            interests.keys.toList().forEach { k ->
                val cur = interests[k] ?: return@forEach
                interests[k] = cur.copy(weight = cur.weight * decayFactor)
            }
        }

        override suspend fun purgeLowInterests(threshold: Float) {
            interests.entries.removeIf { it.value.weight < threshold }
        }

        override suspend fun clearInterests() {
            interests.clear()
        }
    }

    private inner class TestableShortsRepository : ShortsRepositoryImpl(
        initializer = initializer,
        shortsSearchHelper = shortsSearchHelper,
        searchRepository = searchRepository,
        videoRepository = videoRepository,
        libraryRepository = libraryRepository,
        shortsHistoryDao = shortsHistoryDao,
        shortsInterestDao = shortsInterestDao,
        preferencesManager = preferencesManager
    ) {
        override suspend fun fetchChannelShortsTab(
            channelUrl: String,
            page: Page?,
            fallbackAvatarUrl: String?
        ): PaginatedList<VideoItem> = channelShortsProvider(channelUrl, page)
    }

    private fun fakeShort(
        suffix: Int,
        creator: String = "Creator$suffix",
        title: String = "Short Video #$suffix #shorts",
        duration: Long = 35L,
        isShort: Boolean = true,
        isLive: Boolean = false
    ): VideoItem {
        val id = "SHRT" + suffix.toString().padStart(7, '0')
        return VideoItem(
            id = id,
            title = title,
            thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            uploaderName = creator,
            uploaderUrl = if (creator.isBlank()) "" else "https://www.youtube.com/channel/UC${creator.hashCode()}",
            viewCount = 10_000L + suffix,
            uploadDate = "1 day ago",
            duration = duration,
            isShort = isShort,
            isLive = isLive
        )
    }

    @Before
    fun setup() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit

        initializer = mockk(relaxed = true)
        shortsSearchHelper = mockk(relaxed = true)
        searchRepository = mockk(relaxed = true)
        videoRepository = mockk(relaxed = true)
        libraryRepository = mockk(relaxed = true)
        shortsHistoryDao = FakeShortsHistoryDao()
        shortsInterestDao = FakeShortsInterestDao()
        preferencesManager = mockk(relaxed = true)

        coEvery { shortsSearchHelper.searchShorts(any(), any(), any(), any()) } returns PaginatedList(emptyList(), null)
        coEvery { libraryRepository.getRecentHistory(any()) } returns emptyList()
        every { libraryRepository.getSubscriptions() } returns flowOf(emptyList())
        coEvery { libraryRepository.getTopInterests(any()) } returns emptyList()
        coEvery { libraryRepository.getBlacklistStatic() } returns emptyList()
        every { preferencesManager.isBlockAiContentEnabled } returns flowOf(false)
        every { preferencesManager.isIncognitoMode } returns flowOf(false)
        every { preferencesManager.isRecommendationsPaused } returns flowOf(false)
        every { preferencesManager.isShortsHistoryPaused } returns flowOf(false)

        repository = TestableShortsRepository()
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    @Test
    fun `multi-page pagination never emits duplicate video IDs even with overlapping search results`() = runBlocking {
        var callCounter = 0
        coEvery {
            searchRepository.search(
                query = any(),
                sort = any<SearchSort>(),
                uploadDate = any<UploadDateFilter>(),
                duration = any<DurationFilter>()
            )
        } answers {
            callCounter++
            val overlap = (1..5).map { SearchItem.Video(fakeShort(it, creator = "RepeatCreator$it")) }
            val fresh = (1..6).map {
                val n = callCounter * 100 + it
                SearchItem.Video(fakeShort(n, creator = "FreshCreator$n"))
            }
            PaginatedList(overlap + fresh, null)
        }

        val page1 = repository.loadInitialShorts()
        val page2 = repository.loadMoreShorts()
        val page3 = repository.loadMoreShorts()

        val allIds = (page1 + page2 + page3).map { it.id }
        assertTrue("Expected substantial non-empty feed", allIds.size >= 24)
        assertEquals("No duplicate Short IDs may ever be emitted in a session", allIds.size, allIds.toSet().size)
    }

    @Test
    fun `disliked or skipped short ID is never emitted subsequently`() = runBlocking {
        val blockedShort = fakeShort(42, creator = "BlockedCreator")
        val otherShorts = (1..15).map { fakeShort(it, creator = "Creator$it") }

        repository.markSkippedOrDisliked(blockedShort.id)

        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((listOf(blockedShort) + otherShorts).map { SearchItem.Video(it) }, null)

        val emitted = repository.loadInitialShorts()
        assertFalse(
            "Skipped/disliked Short must never appear in feed",
            emitted.any { it.id == blockedShort.id }
        )
    }

    @Test
    fun `diversifyByCreator avoids consecutive shorts from the same creator`() {
        val batch = listOf(
            fakeShort(1, creator = "SameCreator"),
            fakeShort(2, creator = "SameCreator"),
            fakeShort(3, creator = "SameCreator"),
            fakeShort(4, creator = "OtherCreatorA"),
            fakeShort(5, creator = "OtherCreatorB"),
            fakeShort(6, creator = "OtherCreatorC")
        )

        val diversified = repository.diversifyByCreator(batch, previousUploaderKey = null)
        assertEquals(batch.size, diversified.size)
        for (i in 1 until diversified.size) {
            assertNotEquals(
                "Adjacent Shorts at ${i - 1} and $i should not share the same creator",
                diversified[i - 1].uploaderName,
                diversified[i].uploaderName
            )
        }
    }

    @Test
    fun `ingestRelatedShorts accepts genuine shortsLockupViewModel items with -1 duration while rejecting livestreams and long videos`() = runBlocking {
        val validShort = fakeShort(500, creator = "ShortCreator", duration = 28L, isShort = true)
        val lockupShort = fakeShort(
            503,
            creator = "",
            title = "Lockup Shelf Short",
            duration = -1L,
            isShort = true,
            isLive = false
        )
        val longVideo = fakeShort(
            501,
            creator = "LongCreator",
            title = "Full 10 Minute Documentary",
            duration = 620L,
            isShort = false
        )
        val livestream = fakeShort(
            502,
            creator = "LiveCreator",
            duration = -1L,
            isShort = true,
            isLive = true
        )

        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList(emptyList(), null)

        repository.ingestRelatedShorts(listOf(validShort, lockupShort, longVideo, livestream))
        val emitted = repository.loadMoreShorts()

        assertTrue("Valid related Short should be emitted", emitted.any { it.id == validShort.id })
        assertTrue("shortsLockupViewModel Short (duration = -1L, isLive = false) must be emitted", emitted.any { it.id == lockupShort.id })
        assertFalse("Long video must be rejected", emitted.any { it.id == longVideo.id })
        assertFalse("Livestream must be rejected", emitted.any { it.id == livestream.id })
    }

    @Test
    fun `subscription channel shorts tab contributes genuine shorts without repeating`() = runBlocking {
        every { libraryRepository.getSubscriptions() } returns flowOf(
            listOf(SubscriptionEntity(channelId = "UC1234567890123456789012", name = "SubChannel"))
        )
        channelShortsProvider = { _, page ->
            if (page == null) {
                PaginatedList(
                    items = listOf(fakeShort(901, creator = "SubChannel"), fakeShort(902, creator = "SubChannel")),
                    nextPage = null
                )
            } else {
                PaginatedList(emptyList(), null)
            }
        }
        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((1..12).map { SearchItem.Video(fakeShort(it, creator = "SearchCreator$it")) }, null)

        val first = repository.loadInitialShorts()
        val second = repository.loadMoreShorts()
        val all = first + second

        assertTrue("Should include subscribed channel Short", all.any { it.id == fakeShort(901).id })
        assertEquals("Should never repeat subscribed Shorts across pages", all.size, all.map { it.id }.toSet().size)
    }

    @Test
    fun `liking a short learns isolated shorts interests and surfaces related shorts without polluting normal recommendations`() = runBlocking {
        val likedShort = fakeShort(
            suffix = 700,
            creator = "RoboticsLab",
            title = "Autonomous Quadruped Robot Backflip #shorts"
        )
        val relatedShortA = fakeShort(
            suffix = 701,
            creator = "MechEngineer",
            title = "Quadruped Robot Walking Test #shorts"
        )
        val relatedShortB = fakeShort(
            suffix = 702,
            creator = "BotMaker",
            title = "Robot Servo Motor Build #shorts"
        )

        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((1..10).map { SearchItem.Video(fakeShort(it, creator = "Generic$it")) }, null)

        repository.onShortLiked(
            video = likedShort,
            relatedVideos = listOf(relatedShortA, relatedShortB),
            isLiked = true
        )

        // Learned into isolated shorts_interests
        assertTrue(
            "Shorts interests must record liked Short topics/creator",
            shortsInterestDao.interests.isNotEmpty()
        )
        assertTrue(
            "Liked creator should receive positive weight in shorts_interests",
            (shortsInterestDao.getInterest("RoboticsLab")?.weight ?: 0f) > 0f
        )

        // Related Shorts from liked item appear immediately in next batch
        val nextBatch = repository.loadMoreShorts()
        assertTrue("Related Short A should be surfaced", nextBatch.any { it.id == relatedShortA.id })
        assertTrue("Related Short B should be surfaced", nextBatch.any { it.id == relatedShortB.id })

        // Normal video recommendations tables must NEVER be mutated by Shorts likes
        coVerify(exactly = 0) { libraryRepository.updateInterest(any(), any()) }
        coVerify(exactly = 0) { libraryRepository.addToHistory(any()) }
    }

    @Test
    fun `pausing shorts watch history stops saving shorts history and watch learning`() = runBlocking {
        every { preferencesManager.isShortsHistoryPaused } returns flowOf(true)

        val watchedShort = fakeShort(
            suffix = 800,
            creator = "CookingMaster",
            title = "Quick Ramen Recipe #shorts"
        )

        repository.onShortWatched(watchedShort, watchTimeMs = 28_000L, durationMs = 30_000L)

        assertTrue("Shorts history must stay empty when paused", shortsHistoryDao.entries.isEmpty())
        assertTrue("Shorts interests must not update from watch when paused", shortsInterestDao.interests.isEmpty())
        coVerify(exactly = 0) { libraryRepository.addToHistory(any()) }
        coVerify(exactly = 0) { libraryRepository.updateInterest(any(), any()) }
    }

    @Test
    fun `resumed shorts watch history writes only to isolated shorts table and never normal history`() = runBlocking {
        every { preferencesManager.isShortsHistoryPaused } returns flowOf(false)

        val watchedShort = fakeShort(
            suffix = 810,
            creator = "AstronomyDaily",
            title = "Jupiter Great Red Spot Facts #shorts"
        )

        repository.onShortWatched(watchedShort, watchTimeMs = 29_000L, durationMs = 30_000L)

        // Saved to isolated shorts_history + reinforced shorts_interests
        assertTrue("Watched Short should be saved in shorts_history", shortsHistoryDao.entries.containsKey(watchedShort.id))
        assertTrue("Completed watch should mark completed=true", shortsHistoryDao.entries[watchedShort.id]?.completed == true)
        assertTrue("Completed watch should update shorts_interests", shortsInterestDao.interests.isNotEmpty())

        // Normal video history & interests must remain completely untouched
        coVerify(exactly = 0) { libraryRepository.addToHistory(any()) }
        coVerify(exactly = 0) { libraryRepository.updateInterest(any(), any()) }

        // Next session avoids repeating the watched Short from shorts_history
        repository.resetSession(preserveHistoryAvoidance = true)
        val freshShorts = (1..14).map { fakeShort(it, creator = "Fresh$it") }
        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((listOf(watchedShort) + freshShorts).map { SearchItem.Video(it) }, null)

        val nextSessionBatch = repository.loadInitialShorts()
        assertFalse(
            "Previously watched Short in shorts_history should be avoided in next session",
            nextSessionBatch.any { it.id == watchedShort.id }
        )
    }

    @Test
    fun `disliking a short penalizes only shorts interests gently without mutating normal user interests`() = runBlocking {
        val dislikedShort = fakeShort(
            suffix = 850,
            creator = "AnnoyingPranks",
            title = "Loud Prank Compilation #shorts"
        )
        shortsInterestDao.insertOrUpdate(ShortsInterestEntity("AnnoyingPranks", 5.0f))

        repository.onShortDisliked(dislikedShort)

        val remainingWeight = shortsInterestDao.getInterest("AnnoyingPranks")?.weight ?: 0f
        assertTrue(
            "Disliked creator should be gently penalized in shorts_interests (5.0 -> ~3.0, not wiped)",
            remainingWeight in 2.5f..3.5f
        )
        coVerify(exactly = 0) { libraryRepository.updateInterest(any(), any()) }
    }

    @Test
    fun `liking a short stays smooth and never hijacks an entire batch`() = runBlocking {
        val likedShort = fakeShort(
            suffix = 920,
            creator = "OrigamiArtist",
            title = "Paper Dragon Folding Tutorial #shorts #fyp #trending"
        )
        val manyRelated = (1..8).map { i ->
            fakeShort(
                suffix = 930 + i,
                creator = "OrigamiFriend$i",
                title = "Origami Crane Guide #$i #shorts"
            )
        }
        val diverseGeneral = (1..15).map { i ->
            fakeShort(
                suffix = 100 + i,
                creator = "DiverseCreator$i",
                title = "Diverse Topic Video #$i #shorts"
            )
        }

        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList(diverseGeneral.map { SearchItem.Video(it) }, null)

        repository.onShortLiked(
            video = likedShort,
            relatedVideos = manyRelated,
            isLiked = true
        )

        // Hashtag noise must NOT be learned as Shorts interests
        assertFalse("Noise tag #shorts must not be stored", shortsInterestDao.interests.keys.any { it.equals("shorts", ignoreCase = true) })
        assertFalse("Noise tag #fyp must not be stored", shortsInterestDao.interests.keys.any { it.equals("fyp", ignoreCase = true) })
        assertFalse("Noise tag #trending must not be stored", shortsInterestDao.interests.keys.any { it.equals("trending", ignoreCase = true) })

        val nextBatch = repository.loadMoreShorts()
        val relatedIds = manyRelated.mapTo(HashSet()) { it.id }
        val relatedCountInBatch = nextBatch.count { it.id in relatedIds }
        assertTrue(
            "At most 2 liked-related Shorts should weave into a single batch (was $relatedCountInBatch)",
            relatedCountInBatch in 1..2
        )
        assertFalse(
            "Liked-related Short should not hijack slot 0 when diverse candidates exist",
            nextBatch.first().id in relatedIds
        )
    }

    @Test
    fun `markSessionStale triggers fresh session reset on next loadInitialShorts while preserving history avoidance`() = runBlocking {
        val firstWatched = fakeShort(401, creator = "CreatorA")
        val freshPool = (402..420).map { fakeShort(it, creator = "FreshCreator$it") }

        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((listOf(firstWatched) + freshPool).map { SearchItem.Video(it) }, null)

        repository.loadInitialShorts()
        repository.onShortWatched(firstWatched, watchTimeMs = 15_000L, durationMs = 20_000L)

        // Simulate app close & reopen
        repository.markSessionStale()
        assertTrue("Repository should report session stale before reload", repository.isSessionStale())

        val reloaded = repository.loadInitialShorts()
        assertFalse("Session stale flag should clear after reload", repository.isSessionStale())
        assertTrue("Reloaded feed should be non-empty", reloaded.isNotEmpty())
        assertFalse(
            "Previously watched Short should still be avoided after reopen",
            reloaded.any { it.id == firstWatched.id }
        )
    }

    @Test
    fun `repeated likes apply diminishing returns and stay capped cleanly`() = runBlocking {
        val short = fakeShort(950, creator = "SpaceFacts", title = "Black Hole Gravity Explained #shorts")
        repeat(30) {
            repository.onShortLiked(short, emptyList(), isLiked = true)
        }
        val creatorWeight = shortsInterestDao.getInterest("SpaceFacts")?.weight ?: 0f
        assertTrue(
            "Interest weights must remain bounded (<= 20f) to prevent runaway dominance, was $creatorWeight",
            creatorWeight in 5f..20f
        )
    }

    @Test
    fun `loadHomeShortsShelf returns filtered vertical shorts without clearing sessionStale or exhausting seen ledger`() = runBlocking {
        val validShorts = (601..612).map { i ->
            fakeShort(i, creator = "HomeCreator$i", title = "Awesome Clip #$i #shorts")
        }
        val longFormVideo = VideoItem(
            id = "longvid9999",
            title = "Full 1 Hour Documentary",
            thumbnailUrl = "https://i.ytimg.com/vi/longvid9999/hqdefault.jpg",
            uploaderName = "DocChannel",
            uploaderUrl = "https://www.youtube.com/@DocChannel",
            viewCount = 100_000L,
            uploadDate = "1 day ago",
            duration = 3600L,
            isShort = false
        )
        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((listOf(longFormVideo) + validShorts).map { SearchItem.Video(it) }, null)

        // Simulate app close & reopen: Shorts tab should STILL know its session is stale after Home loads shelf
        repository.markSessionStale()

        val shelf = repository.loadHomeShortsShelf(count = 8)

        assertEquals("Home shelf should return up to requested 8 Shorts", 8, shelf.size)
        assertTrue("All Home shelf items must be marked as Shorts", shelf.all { it.isShort })
        assertFalse("Long-form videos must never appear in Home Shorts shelf", shelf.any { it.id == longFormVideo.id })
        assertEquals("Home shelf IDs must be strictly unique", shelf.size, shelf.map { it.id }.toSet().size)
        assertTrue(
            "Loading Home Shorts shelf must NOT clear Shorts tab sessionStale flag",
            repository.isSessionStale()
        )

        // Subsequent Shorts tab load should still succeed and clear sessionStale cleanly
        val shortsTabBatch = repository.loadInitialShorts()
        assertFalse("Shorts tab loadInitialShorts should clear sessionStale", repository.isSessionStale())
        assertTrue("Shorts tab should still receive Shorts after Home shelf load", shortsTabBatch.isNotEmpty())
    }

    @Test
    fun `stageShortForPlayback hands off normalized short once and markVideoSeen prevents repeats`() = runBlocking {
        val tapped = fakeShort(701, creator = "TappedCreator").copy(isShort = false)
        val others = (702..715).map { fakeShort(it, creator = "OtherCreator$it") }
        coEvery {
            searchRepository.search(any(), any(), any(), any())
        } returns PaginatedList((listOf(tapped.copy(isShort = true)) + others).map { SearchItem.Video(it) }, null)

        repository.stageShortForPlayback(tapped)
        val consumed = repository.consumeStagedShort()
        assertNotNull("Staged Short should be returned on first consume", consumed)
        assertEquals(tapped.id, consumed?.id)
        assertTrue("Staged Short should be normalized with isShort = true", consumed?.isShort == true)
        assertNull("Second consume must return null (one-shot handoff)", repository.consumeStagedShort())

        repository.markVideoSeen(tapped.id)
        val initialBatch = repository.loadInitialShorts()
        assertFalse(
            "Video marked seen from Home tap should not repeat in loadInitialShorts",
            initialBatch.any { it.id == tapped.id }
        )
    }

    @Test
    fun `loadHomeShortsShelf rotates fresh unseen shorts across consecutive refreshes and accepts lockup -1 duration items`() = runBlocking {
        var callBatch = 0
        coEvery {
            shortsSearchHelper.searchShorts(any(), any(), any(), any())
        } answers {
            callBatch++
            val items = (1..6).map { offset ->
                val idNum = callBatch * 100 + offset
                fakeShort(
                    suffix = idNum,
                    creator = "",
                    title = "Shelf Lockup Short #$idNum",
                    duration = -1L,
                    isShort = true,
                    isLive = false
                )
            }
            PaginatedList(items, null)
        }

        val firstShelf = repository.loadHomeShortsShelf(count = 8)
        val secondShelf = repository.loadHomeShortsShelf(count = 8)

        assertEquals(8, firstShelf.size)
        assertEquals(8, secondShelf.size)
        val overlap = firstShelf.map { it.id }.intersect(secondShelf.map { it.id }.toSet())
        assertTrue(
            "Consecutive Home pull-to-refreshes should emit brand-new Shorts when fresh candidates exist, overlap=$overlap",
            overlap.isEmpty()
        )
    }
}
