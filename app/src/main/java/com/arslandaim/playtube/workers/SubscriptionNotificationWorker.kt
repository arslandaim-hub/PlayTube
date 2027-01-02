/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.arslandaim.playtube.data.local.ChannelNotificationStateEntity
import com.arslandaim.playtube.data.local.HistoryDao
import com.arslandaim.playtube.data.local.NotificationStateDao
import com.arslandaim.playtube.data.local.NotifiedVideoEntity
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.SubscriptionDao
import com.arslandaim.playtube.data.local.SubscriptionEntity
import com.arslandaim.playtube.data.network.ChannelRssParser
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.PlayTubeNotificationManager
import com.arslandaim.playtube.utils.VideoUtils
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

@HiltWorker
class SubscriptionNotificationWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val subscriptionDao: SubscriptionDao,
    private val notificationStateDao: NotificationStateDao,
    private val historyDao: HistoryDao,
    private val channelRssParser: ChannelRssParser,
    private val videoRepository: VideoRepository,
    private val preferencesManager: PreferencesManager,
    private val notificationManager: PlayTubeNotificationManager
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val MAX_CONCURRENT_RSS_REQUESTS = 6
        private const val MAX_NOTIFICATIONS_PER_CHANNEL = 3
        private const val MAX_NOTIFICATIONS_PER_CYCLE = 5
        private val MAX_VIDEO_AGE_MS = TimeUnit.HOURS.toMillis(48)
        private val PRUNE_RETENTION_MS = TimeUnit.DAYS.toMillis(30)

        internal fun isEligibleVideoForNotification(
            video: VideoItem,
            isKnownShort: (String) -> Boolean = { false }
        ): Boolean {
            if (video.isLive) return true
            return !VideoUtils.isShort(video) && !isKnownShort(video.id)
        }

        internal data class ChannelEvaluationResult(
            val newVideosToNotify: List<VideoItem>,
            val updatedState: ChannelNotificationStateEntity,
            val videoIdsToRecord: List<String>
        )

        internal suspend fun evaluateChannelFeed(
            channelId: String,
            feedVideos: List<VideoItem>,
            previousState: ChannelNotificationStateEntity?,
            nowMs: Long,
            maxVideoAgeMs: Long = MAX_VIDEO_AGE_MS,
            maxPerChannel: Int = MAX_NOTIFICATIONS_PER_CHANNEL,
            isKnownShort: (String) -> Boolean = { false },
            isAlreadyNotified: suspend (String) -> Boolean,
            isAlreadyWatched: suspend (String) -> Boolean
        ): ChannelEvaluationResult {
            val eligibleVideos = feedVideos.filter { video ->
                isEligibleVideoForNotification(video, isKnownShort)
            }
            val newestEntry = eligibleVideos.maxByOrNull { it.rawUploadDate ?: 0L }
            val newestPublishedAt = newestEntry?.rawUploadDate?.takeIf { it > 0L }

            // First-run / newly-subscribed silent baseline seeding to prevent notification flood
            if (previousState == null) {
                val baselineTimestamp = newestPublishedAt ?: nowMs
                return ChannelEvaluationResult(
                    newVideosToNotify = emptyList(),
                    updatedState = ChannelNotificationStateEntity(
                        channelId = channelId,
                        lastSeenPublishedAt = baselineTimestamp,
                        lastSeenVideoId = newestEntry?.id,
                        lastCheckedAt = nowMs
                    ),
                    videoIdsToRecord = eligibleVideos.map { it.id }
                )
            }

            val minEligibleTimestamp = nowMs - maxVideoAgeMs
            val candidates = eligibleVideos
                .filter { video ->
                    val publishedAt = video.rawUploadDate ?: 0L
                    publishedAt > previousState.lastSeenPublishedAt &&
                        publishedAt >= minEligibleTimestamp
                }
                .sortedByDescending { it.rawUploadDate ?: 0L }

            val toNotify = mutableListOf<VideoItem>()
            for (video in candidates) {
                if (toNotify.size >= maxPerChannel) break
                if (isAlreadyNotified(video.id)) continue
                if (isAlreadyWatched(video.id)) continue
                toNotify.add(video)
            }

            val newHighWaterMark = maxOf(
                previousState.lastSeenPublishedAt,
                newestPublishedAt ?: previousState.lastSeenPublishedAt
            )

            return ChannelEvaluationResult(
                newVideosToNotify = toNotify,
                updatedState = ChannelNotificationStateEntity(
                    channelId = channelId,
                    lastSeenPublishedAt = newHighWaterMark,
                    lastSeenVideoId = newestEntry?.id ?: previousState.lastSeenVideoId,
                    lastCheckedAt = nowMs
                ),
                videoIdsToRecord = toNotify.map { it.id }
            )
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val globalEnabled = preferencesManager.isSubscriptionNotificationsEnabled.first()
            if (!globalEnabled) {
                return@withContext Result.success()
            }

            val enabledSubscriptions = subscriptionDao.getNotificationEnabledSubscriptionsStatic()
            if (enabledSubscriptions.isEmpty()) {
                return@withContext Result.success()
            }

            val nowMs = System.currentTimeMillis()
            val semaphore = Semaphore(MAX_CONCURRENT_RSS_REQUESTS)

            val discoveredVideos: List<Pair<SubscriptionEntity, VideoItem>> = coroutineScope {
                enabledSubscriptions.map { sub ->
                    async {
                        if (isStopped) return@async emptyList()
                        semaphore.withPermit {
                            if (isStopped) return@withPermit emptyList()
                            checkChannel(sub, nowMs)
                        }
                    }
                }.awaitAll().flatten()
            }

            if (discoveredVideos.isNotEmpty()) {
                val sorted = discoveredVideos
                    .distinctBy { it.second.id }
                    .sortedByDescending { it.second.rawUploadDate ?: 0L }

                val toPost = sorted.take(MAX_NOTIFICATIONS_PER_CYCLE)
                for ((sub, video) in toPost) {
                    notificationManager.showNewVideoNotification(sub, video)
                }
                if (toPost.size >= 2) {
                    notificationManager.showNewVideosSummaryNotification(toPost)
                }
                PTLog.i("SubNotifWorker", "Posted ${toPost.size} new video notification(s)")
            }

            notificationStateDao.pruneOldNotifiedVideos(nowMs - PRUNE_RETENTION_MS)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PTLog.e("SubNotifWorker", "Subscription notification check failed", e)
            Result.retry()
        }
    }

    private suspend fun checkChannel(
        subscription: SubscriptionEntity,
        nowMs: Long
    ): List<Pair<SubscriptionEntity, VideoItem>> {
        return try {
            val feedVideos = channelRssParser.fetchChannelFeed(subscription.channelId)
            val previousState = notificationStateDao.getChannelState(subscription.channelId)

            if (feedVideos.isEmpty() && previousState != null) {
                return emptyList()
            }

            // Only if there is at least one brand-new unverified RSS upload that passed RSS Short checks,
            // verify against the channel's UUSH/UU enrichment so untagged 1-3 min Shorts never trigger notifications.
            var verifiedFeedVideos = feedVideos
            val suppressedUntaggedShortIds = HashSet<String>()
            if (previousState != null) {
                val minEligibleTimestamp = nowMs - MAX_VIDEO_AGE_MS
                val pendingCandidates = feedVideos.filter { video ->
                    val publishedAt = video.rawUploadDate ?: 0L
                    publishedAt > previousState.lastSeenPublishedAt &&
                        publishedAt >= minEligibleTimestamp &&
                        isEligibleVideoForNotification(video, videoRepository::isKnownShort) &&
                        !video.isLive &&
                        video.duration <= 0L &&
                        !notificationStateDao.isVideoNotified(video.id) &&
                        historyDao.getHistoryById(video.id) == null
                }

                if (pendingCandidates.isNotEmpty()) {
                    val enrichment = try {
                        videoRepository.getChannelSubscriptionEnrichment(subscription.channelId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (enrichment != null) {
                        for (candidate in pendingCandidates) {
                            val dur = enrichment.durations[candidate.id]
                            val hydrated = if (dur != null && dur > 0L) candidate.copy(duration = dur) else candidate
                            if (candidate.id in enrichment.shortVideoIds || VideoUtils.isShort(hydrated)) {
                                suppressedUntaggedShortIds.add(candidate.id)
                            }
                        }
                        verifiedFeedVideos = feedVideos.map { video ->
                            val dur = enrichment.durations[video.id]
                            if (dur != null && dur > 0L && video.duration <= 0L && !video.isLive) {
                                video.copy(duration = dur)
                            } else {
                                video
                            }
                        }
                    }
                }
            }

            val evaluation = evaluateChannelFeed(
                channelId = subscription.channelId,
                feedVideos = verifiedFeedVideos,
                previousState = previousState,
                nowMs = nowMs,
                isKnownShort = { id ->
                    id in suppressedUntaggedShortIds || videoRepository.isKnownShort(id)
                },
                isAlreadyNotified = { videoId -> notificationStateDao.isVideoNotified(videoId) },
                isAlreadyWatched = { videoId -> historyDao.getHistoryById(videoId) != null }
            )

            notificationStateDao.upsertChannelState(evaluation.updatedState)
            val allIdsToRecord = (evaluation.videoIdsToRecord + suppressedUntaggedShortIds).distinct()
            if (allIdsToRecord.isNotEmpty()) {
                notificationStateDao.insertNotifiedVideos(
                    allIdsToRecord.map { id ->
                        NotifiedVideoEntity(
                            videoId = id,
                            channelId = subscription.channelId,
                            notifiedAt = nowMs
                        )
                    }
                )
            }

            evaluation.newVideosToNotify.map { video -> subscription to video }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PTLog.w("SubNotifWorker", "Failed RSS check for ${subscription.name}: ${e.message}")
            emptyList()
        }
    }
}
