/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.domain.model.ChannelInfoBasic
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test

class SyncSubscriptionMetadataUseCaseTest {

    @Before
    fun setUp() {
        mockkObject(PTLog)
        every { PTLog.d(any(), any()) } returns Unit
        every { PTLog.w(any(), any()) } returns Unit
        every { PTLog.e(any(), any(), any()) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(PTLog)
    }

    @Test
    fun `uses lightweight getChannelInfo, skips already-synced channels including hidden sub counts, and preserves CSV title`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)

        val subs = listOf(
            // Already has avatar and subscriberCount == 0L (or -1L for hidden) -> must be skipped
            SubscriptionEntity(
                channelId = "UC_ALREADY_SYNCED_000001",
                name = "Complete Channel",
                thumbnailUrl = "https://img/avatar1.jpg",
                subscriberCount = 0L
            ),
            SubscriptionEntity(
                channelId = "UC_HIDDEN_SUBS_000000002",
                name = "Hidden Subs Channel",
                thumbnailUrl = "https://img/avatar2.jpg",
                subscriberCount = -1L
            ),
            // Freshly imported from CSV: has good title, missing avatar + subscriberCount -> needs sync
            SubscriptionEntity(
                channelId = "UC_NEEDS_SYNC_0000000003",
                name = "Imported CSV Title",
                thumbnailUrl = null,
                subscriberCount = null
            )
        )

        every { libraryRepository.getSubscriptions() } returns flowOf(subs)
        coEvery { videoRepository.getChannelInfo("UC_NEEDS_SYNC_0000000003") } returns ChannelInfoBasic(
            id = "UC_NEEDS_SYNC_0000000003",
            name = "Unknown",
            avatarUrl = "https://img/avatar3.jpg",
            subscriberCount = 123_456L
        )

        val useCase = SyncSubscriptionMetadataUseCase(libraryRepository, videoRepository)
        useCase()

        coVerify(exactly = 1) { videoRepository.getChannelInfo("UC_NEEDS_SYNC_0000000003") }
        coVerify(exactly = 0) { videoRepository.getChannelInfo("UC_ALREADY_SYNCED_000001") }
        coVerify(exactly = 0) { videoRepository.getChannelInfo("UC_HIDDEN_SUBS_000000002") }
        coVerify(exactly = 0) { videoRepository.getChannelDetails(any()) }

        // Preserves Imported CSV Title when API returns "Unknown" and commits in a single batch write
        coVerify(exactly = 1) {
            libraryRepository.updateSubscriptionMetadataBatch(
                listOf(
                    com.arslandaim.playtube.data.local.SubscriptionMetadataUpdate(
                        channelId = "UC_NEEDS_SYNC_0000000003",
                        name = "Imported CSV Title",
                        thumbnailUrl = "https://img/avatar3.jpg",
                        subscriberCount = 123_456L
                    )
                )
            )
        }
    }

    @Test
    fun `single-flight guard drops concurrent invocations while sync is active`() = runBlocking {
        val libraryRepository = mockk<LibraryRepository>(relaxed = true)
        val videoRepository = mockk<VideoRepository>(relaxed = true)

        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()

        every { libraryRepository.getSubscriptions() } returns flowOf(
            listOf(
                SubscriptionEntity(
                    channelId = "UC_SINGLE_FLIGHT_0000001",
                    name = "Channel 1",
                    thumbnailUrl = null,
                    subscriberCount = null
                )
            )
        )
        coEvery { videoRepository.getChannelInfo("UC_SINGLE_FLIGHT_0000001") } coAnswers {
            started.complete(Unit)
            gate.await()
            ChannelInfoBasic(
                id = "UC_SINGLE_FLIGHT_0000001",
                name = "Channel 1",
                avatarUrl = "https://img/a.jpg",
                subscriberCount = 10L
            )
        }

        val useCase = SyncSubscriptionMetadataUseCase(libraryRepository, videoRepository)
        val firstRun = async { useCase() }
        started.await()

        // Second concurrent call should return immediately without calling getChannelInfo again
        useCase()

        gate.complete(Unit)
        firstRun.await()

        coVerify(exactly = 1) { videoRepository.getChannelInfo("UC_SINGLE_FLIGHT_0000001") }
    }
}
