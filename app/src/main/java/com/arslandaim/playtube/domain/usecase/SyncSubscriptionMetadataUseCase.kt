/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncSubscriptionMetadataUseCase @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val videoRepository: VideoRepository
) {
    companion object {
        private const val TAG = "SyncSubscriptionMetadata"
        private const val MAX_CONCURRENCY = 6
        private const val BATCH_SIZE = 12
        private const val PER_CHANNEL_TIMEOUT_MS = 8_000L
        private const val INTER_BATCH_DELAY_MS = 100L
    }

    private val isSyncing = AtomicBoolean(false)

    suspend operator fun invoke() {
        if (!isSyncing.compareAndSet(false, true)) return

        try {
            val subscriptions = libraryRepository.getSubscriptions().first()

            // Sync only channels missing avatar/subscriber metadata or holding placeholder names
            val pending = subscriptions.filter { sub ->
                sub.thumbnailUrl.isNullOrBlank() ||
                    sub.subscriberCount == null ||
                    sub.name.isBlank() ||
                    sub.name == "Unknown Channel" ||
                    sub.name.startsWith("UC")
            }

            if (pending.isEmpty()) return

            val semaphore = Semaphore(MAX_CONCURRENCY)
            val batches = pending.chunked(BATCH_SIZE)

            batches.forEachIndexed { batchIndex, batch ->
                val resolvedUpdates = coroutineScope {
                    batch.map { sub ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                try {
                                    // Lightweight getChannelInfo (1 request) instead of full getChannelDetails (3+ requests)
                                    val details = withTimeoutOrNull(PER_CHANNEL_TIMEOUT_MS) {
                                        videoRepository.getChannelInfo(sub.channelId)
                                    } ?: return@withPermit null

                                    val resolvedName = details.name
                                        .takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }
                                        ?: sub.name
                                    val resolvedAvatar = details.avatarUrl?.takeIf { it.isNotBlank() } ?: sub.thumbnailUrl
                                    // Store non-null subscriberCount (even -1L for hidden counts) to avoid endless re-sync loops
                                    val resolvedSubCount = details.subscriberCount

                                    com.arslandaim.playtube.data.local.SubscriptionMetadataUpdate(
                                        channelId = sub.channelId,
                                        name = resolvedName,
                                        thumbnailUrl = resolvedAvatar,
                                        subscriberCount = resolvedSubCount
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    PTLog.w(TAG, "Skipped metadata sync for ${sub.channelId}: ${e.message}")
                                    null
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }

                if (resolvedUpdates.isNotEmpty()) {
                    libraryRepository.updateSubscriptionMetadataBatch(resolvedUpdates)
                }

                if (batchIndex < batches.lastIndex) {
                    delay(INTER_BATCH_DELAY_MS)
                }
            }
        } finally {
            isSyncing.set(false)
        }
    }
}
