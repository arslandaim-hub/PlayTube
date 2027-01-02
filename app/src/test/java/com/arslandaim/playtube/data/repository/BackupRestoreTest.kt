/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.local.HistoryEntity
import com.arslandaim.playtube.data.local.LocalPlaylistEntity
import com.arslandaim.playtube.data.local.LocalPlaylistVideoEntity
import com.arslandaim.playtube.data.local.SubscriptionEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class BackupRestoreTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        isLenient = true
    }

    @Test
    fun testPlayTubeBackupSerialization() {
        val backup = PlayTubeBackup(
            version = 3,
            timestamp = 123456789L,
            history = listOf(
                HistoryEntity("v1", "Test Video", "https://img", "Test Channel")
            ),
            subscriptions = listOf(
                SubscriptionEntity("ch1", "Channel One", "https://avatar1", notificationsEnabled = true),
                SubscriptionEntity("ch2", "Channel Two", "https://avatar2", notificationsEnabled = false)
            ),
            localPlaylists = listOf(
                LocalPlaylistEntity(1, "My Playlist", "Description")
            ),
            localPlaylistVideos = listOf(
                LocalPlaylistVideoEntity(1, 1, "v1", "Test Video", "https://img", "Test Channel", 180L)
            ),
            preferences = PlayTubePreferences(
                isHistoryEnabled = true,
                isPlayerGesturesEnabled = false,
                isHideViewCountsEnabled = true,
                isHideLikeCountsEnabled = true,
                isHideSubscriberCountsEnabled = true,
                isHideCommentsEnabled = true,
                isHideHomeShortsEnabled = true,
                isSubscriptionNotificationsEnabled = false,
                subscriptionCheckIntervalMinutes = 60,
                isSponsorBlockSkipEnabled = false,
                isSponsorBlockFlagOnlyEnabled = true,
                isSponsorBlockFlagPillVisible = false
            )
        )

        val encoded = json.encodeToString(backup)
        assertNotNull(encoded)

        val deserialized = json.decodeFromString<PlayTubeBackup>(encoded)
        assertNotNull(deserialized)
        assertEquals(3, deserialized.version)
        assertEquals(1, deserialized.history?.size)
        assertEquals("v1", deserialized.history?.first()?.videoId)
        assertEquals(2, deserialized.subscriptions?.size)
        assertEquals(true, deserialized.subscriptions?.get(0)?.notificationsEnabled)
        assertEquals(false, deserialized.subscriptions?.get(1)?.notificationsEnabled)
        assertEquals(1, deserialized.localPlaylists?.size)
        assertEquals("My Playlist", deserialized.localPlaylists?.first()?.name)
        assertEquals(false, deserialized.preferences?.isPlayerGesturesEnabled)
        assertEquals(true, deserialized.preferences?.isHideViewCountsEnabled)
        assertEquals(true, deserialized.preferences?.isHideLikeCountsEnabled)
        assertEquals(true, deserialized.preferences?.isHideSubscriberCountsEnabled)
        assertEquals(true, deserialized.preferences?.isHideCommentsEnabled)
        assertEquals(true, deserialized.preferences?.isHideHomeShortsEnabled)
        assertEquals(false, deserialized.preferences?.isSubscriptionNotificationsEnabled)
        assertEquals(60, deserialized.preferences?.subscriptionCheckIntervalMinutes)
        assertEquals(false, deserialized.preferences?.isSponsorBlockSkipEnabled)
        assertEquals(true, deserialized.preferences?.isSponsorBlockFlagOnlyEnabled)
        assertEquals(false, deserialized.preferences?.isSponsorBlockFlagPillVisible)
    }

    @Test
    fun testLegacyBackupDeserializationWithoutLocalPlaylists() {
        // Simulates an older backup JSON missing localPlaylists or new preference fields
        val legacyJson = """
            {
                "version": 1,
                "timestamp": 1000000,
                "history": [{"videoId": "old1", "title": "Old Video", "thumbnailUrl": "url", "uploaderName": "Channel"}],
                "favorites": [],
                "playlistFavorites": [],
                "subscriptions": [],
                "searchHistory": [],
                "userInterests": [],
                "preferences": {
                    "isHistoryEnabled": true,
                    "isPipEnabled": false
                }
            }
        """.trimIndent()

        val parsed = json.decodeFromString<PlayTubeBackup>(legacyJson)
        assertNotNull(parsed)
        assertEquals("old1", parsed.history?.first()?.videoId)
        assertNotNull(parsed.localPlaylists) // Defaulted to emptyList or null
        assertNotNull(parsed.localPlaylistVideos)
        assertEquals(true, parsed.preferences?.isHistoryEnabled)
        assertNull(parsed.preferences?.isHideHomeShortsEnabled)
        assertNull(parsed.preferences?.isSubscriptionNotificationsEnabled)
        assertNull(parsed.preferences?.subscriptionCheckIntervalMinutes)
        assertNull(parsed.preferences?.isSponsorBlockSkipEnabled)
        assertNull(parsed.preferences?.isSponsorBlockFlagOnlyEnabled)
        assertNull(parsed.preferences?.isSponsorBlockFlagPillVisible)
    }
}
