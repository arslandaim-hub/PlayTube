/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import com.arslandaim.playtube.data.local.ChannelNotificationStateEntity
import com.arslandaim.playtube.domain.model.VideoItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class SubscriptionNotificationWorkerTest {

    private val channelId = "UC_TEST_CHANNEL"
    private val nowMs = 1_700_000_000_000L

    private fun makeVideo(id: String, publishedAt: Long): VideoItem = VideoItem(
        id = id,
        title = "Title $id",
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        uploaderName = "Test Channel",
        uploaderUrl = "https://www.youtube.com/channel/$channelId",
        viewCount = 100L,
        uploadDate = null,
        rawUploadDate = publishedAt,
        duration = 120L
    )

    @Test
    fun firstRunSeedsBaselineSilentlyWithoutNotifications() = runBlocking {
        val videos = listOf(
            makeVideo("v2", nowMs - TimeUnit.HOURS.toMillis(1)),
            makeVideo("v1", nowMs - TimeUnit.HOURS.toMillis(5))
        )

        val result = SubscriptionNotificationWorker.evaluateChannelFeed(
            channelId = channelId,
            feedVideos = videos,
            previousState = null,
            nowMs = nowMs,
            isAlreadyNotified = { false },
            isAlreadyWatched = { false }
        )

        assertTrue(result.newVideosToNotify.isEmpty())
        assertEquals(nowMs - TimeUnit.HOURS.toMillis(1), result.updatedState.lastSeenPublishedAt)
        assertEquals("v2", result.updatedState.lastSeenVideoId)
        assertEquals(listOf("v2", "v1"), result.videoIdsToRecord)
    }

    @Test
    fun subsequentRunNotifiesOnlyStrictlyNewerFreshVideos() = runBlocking {
        val lastSeen = nowMs - TimeUnit.HOURS.toMillis(3)
        val previousState = ChannelNotificationStateEntity(
            channelId = channelId,
            lastSeenPublishedAt = lastSeen,
            lastSeenVideoId = "v1",
            lastCheckedAt = lastSeen
        )

        val videos = listOf(
            makeVideo("v3", nowMs - TimeUnit.MINUTES.toMillis(10)),
            makeVideo("v2", nowMs - TimeUnit.HOURS.toMillis(1)),
            makeVideo("v1", lastSeen),
            makeVideo("v0", nowMs - TimeUnit.HOURS.toMillis(10))
        )

        val result = SubscriptionNotificationWorker.evaluateChannelFeed(
            channelId = channelId,
            feedVideos = videos,
            previousState = previousState,
            nowMs = nowMs,
            isAlreadyNotified = { false },
            isAlreadyWatched = { false }
        )

        assertEquals(listOf("v3", "v2"), result.newVideosToNotify.map { it.id })
        assertEquals(nowMs - TimeUnit.MINUTES.toMillis(10), result.updatedState.lastSeenPublishedAt)
        assertEquals(listOf("v3", "v2"), result.videoIdsToRecord)
    }

    @Test
    fun skipsAlreadyNotifiedWatchedAndStaleVideos() = runBlocking {
        val previousState = ChannelNotificationStateEntity(
            channelId = channelId,
            lastSeenPublishedAt = nowMs - TimeUnit.DAYS.toMillis(10),
            lastSeenVideoId = "old",
            lastCheckedAt = nowMs - TimeUnit.DAYS.toMillis(5)
        )

        val videos = listOf(
            makeVideo("fresh_new", nowMs - TimeUnit.HOURS.toMillis(2)),
            makeVideo("already_notified", nowMs - TimeUnit.HOURS.toMillis(3)),
            makeVideo("already_watched", nowMs - TimeUnit.HOURS.toMillis(4)),
            makeVideo("too_old", nowMs - TimeUnit.HOURS.toMillis(72))
        )

        val result = SubscriptionNotificationWorker.evaluateChannelFeed(
            channelId = channelId,
            feedVideos = videos,
            previousState = previousState,
            nowMs = nowMs,
            isAlreadyNotified = { it == "already_notified" },
            isAlreadyWatched = { it == "already_watched" }
        )

        assertEquals(listOf("fresh_new"), result.newVideosToNotify.map { it.id })
        assertEquals(listOf("fresh_new"), result.videoIdsToRecord)
    }

    @Test
    fun respectsMaxNotificationsPerChannelCap() = runBlocking {
        val previousState = ChannelNotificationStateEntity(
            channelId = channelId,
            lastSeenPublishedAt = nowMs - TimeUnit.HOURS.toMillis(10),
            lastSeenVideoId = "v0",
            lastCheckedAt = nowMs - TimeUnit.HOURS.toMillis(10)
        )

        val videos = (1..5).map { idx ->
            makeVideo("v$idx", nowMs - TimeUnit.MINUTES.toMillis(idx * 10L))
        }

        val result = SubscriptionNotificationWorker.evaluateChannelFeed(
            channelId = channelId,
            feedVideos = videos,
            previousState = previousState,
            nowMs = nowMs,
            maxPerChannel = 3,
            isAlreadyNotified = { false },
            isAlreadyWatched = { false }
        )

        assertEquals(listOf("v1", "v2", "v3"), result.newVideosToNotify.map { it.id })
        assertEquals(nowMs - TimeUnit.MINUTES.toMillis(10), result.updatedState.lastSeenPublishedAt)
    }

    @Test
    fun skipsShortsAndNotifiesOnlyRegularVideosAndLivestreams() = runBlocking {
        val lastSeen = nowMs - TimeUnit.HOURS.toMillis(4)
        val previousState = ChannelNotificationStateEntity(
            channelId = channelId,
            lastSeenPublishedAt = lastSeen,
            lastSeenVideoId = "v0",
            lastCheckedAt = lastSeen
        )

        val regularNewTime = nowMs - TimeUnit.HOURS.toMillis(1)
        val liveNewTime = nowMs - TimeUnit.MINUTES.toMillis(30)
        val shortNewestTime = nowMs - TimeUnit.MINUTES.toMillis(5)

        val videos = listOf(
            makeVideo("short_flagged", shortNewestTime).copy(isShort = true, duration = 45L),
            makeVideo("short_hashtag", nowMs - TimeUnit.MINUTES.toMillis(10)).copy(title = "Quick update #shorts", duration = 0L),
            makeVideo("short_uush", nowMs - TimeUnit.MINUTES.toMillis(15)).copy(duration = 130L),
            makeVideo("live_stream", liveNewTime).copy(title = "Live Stream #shorts", isLive = true, duration = 0L),
            makeVideo("regular_video", regularNewTime)
        )

        val result = SubscriptionNotificationWorker.evaluateChannelFeed(
            channelId = channelId,
            feedVideos = videos,
            previousState = previousState,
            nowMs = nowMs,
            isKnownShort = { it == "short_uush" },
            isAlreadyNotified = { false },
            isAlreadyWatched = { false }
        )

        assertEquals(listOf("live_stream", "regular_video"), result.newVideosToNotify.map { it.id })
        assertEquals(liveNewTime, result.updatedState.lastSeenPublishedAt)
        assertEquals("live_stream", result.updatedState.lastSeenVideoId)
        assertEquals(listOf("live_stream", "regular_video"), result.videoIdsToRecord)
    }

    @Test
    fun channelUploadingOnlyShortsProducesZeroNotificationsAndPreservesHighWaterMark() = runBlocking {
        val lastSeen = nowMs - TimeUnit.HOURS.toMillis(2)
        val previousState = ChannelNotificationStateEntity(
            channelId = channelId,
            lastSeenPublishedAt = lastSeen,
            lastSeenVideoId = "last_regular_vid",
            lastCheckedAt = lastSeen
        )

        val onlyShorts = listOf(
            makeVideo("s1", nowMs - TimeUnit.MINUTES.toMillis(10)).copy(isShort = true),
            makeVideo("s2", nowMs - TimeUnit.MINUTES.toMillis(20)).copy(title = "Teaser #ytshorts")
        )

        val result = SubscriptionNotificationWorker.evaluateChannelFeed(
            channelId = channelId,
            feedVideos = onlyShorts,
            previousState = previousState,
            nowMs = nowMs,
            isAlreadyNotified = { false },
            isAlreadyWatched = { false }
        )

        assertTrue(result.newVideosToNotify.isEmpty())
        assertTrue(result.videoIdsToRecord.isEmpty())
        assertEquals(lastSeen, result.updatedState.lastSeenPublishedAt)
        assertEquals("last_regular_vid", result.updatedState.lastSeenVideoId)
    }
}
