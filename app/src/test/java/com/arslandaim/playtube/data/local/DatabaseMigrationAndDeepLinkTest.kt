/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.arslandaim.playtube.MainActivity
import com.arslandaim.playtube.di.DatabaseModule
import com.arslandaim.playtube.utils.Constants
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseMigrationAndDeepLinkTest {

    private fun fakeTableInfoCursor(columns: List<String>): Cursor {
        var idx = -1
        return mockk<Cursor>(relaxed = true).apply {
            every { getColumnIndex("name") } returns 1
            every { moveToNext() } answers {
                idx += 1
                idx < columns.size
            }
            every { getString(1) } answers { columns[idx] }
        }
    }

    @Test
    fun `buildAllMigrations covers every schema version from 1 through 21 to 22`() {
        val migrations = DatabaseModule.buildAllMigrations()
        val legacyTargets = migrations.filter { it.startVersion in 1..14 }
        assertEquals(14, legacyTargets.size)
        assertTrue(legacyTargets.all { it.endVersion == 21 })

        val stepPairs = migrations
            .filter { it.startVersion >= 15 }
            .map { it.startVersion to it.endVersion }
            .toSet()
        assertEquals(
            setOf(15 to 16, 16 to 17, 17 to 18, 18 to 19, 19 to 20, 20 to 21, 21 to 22),
            stepPairs
        )
    }

    @Test
    fun `migration 21 to 22 creates all isolated music tables without touching video tables`() {
        val executedSql = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>()
        every { db.execSQL(any()) } answers {
            executedSql.add(firstArg())
        }

        val v21To22 = DatabaseModule.buildAllMigrations().first { it.startVersion == 21 && it.endVersion == 22 }
        v21To22.migrate(db)

        val expectedTables = listOf(
            "music_history",
            "music_likes",
            "music_artist_affinity",
            "music_co_play_graph",
            "music_playlists",
            "music_playlist_tracks",
            "music_downloads",
            "music_search_history"
        )
        expectedTables.forEach { table ->
            assertTrue(
                "Expected migration 21->22 to create table $table",
                executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `$table`") }
            )
        }
        assertTrue(
            "Migration 21->22 must never DROP or ALTER existing video tables",
            executedSql.none { it.contains("DROP TABLE", ignoreCase = true) }
        )
    }

    @Test
    fun `legacy migration deduplicates playlist rows before unique index and adds missing columns`() {
        val executedSql = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>()

        every { db.execSQL(any()) } answers {
            executedSql.add(firstArg())
        }
        // Simulate an ancient v1 table missing newer columns
        every { db.query(any<String>()) } answers {
            fakeTableInfoCursor(listOf("videoId"))
        }

        val v1To21 = DatabaseModule.buildAllMigrations().first { it.startVersion == 1 && it.endVersion == 21 }
        v1To21.migrate(db)

        val dedupeIndex = executedSql.indexOfFirst { it.contains("DELETE FROM `local_playlist_videos`") }
        val uniqueIndex = executedSql.indexOfFirst { it.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_local_playlist_videos_playlistId_videoId`") }
        assertTrue("Expected duplicate cleanup before creating unique index", dedupeIndex in 0 until uniqueIndex)

        assertTrue(executedSql.any { it.contains("ALTER TABLE `downloads` ADD COLUMN `playlistId`") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `downloads` ADD COLUMN `subtitlePath`") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `history` ADD COLUMN `progressMs`") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `favorites` ADD COLUMN `duration`") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `subscriptions` ADD COLUMN `notificationsEnabled`") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `download_chunks` ADD COLUMN `type`") })
    }

    @Test
    fun `converters fall back safely on unknown enum names`() {
        val converters = Converters()
        assertEquals(MissionStatus.FAILED, converters.toMissionStatus("UNKNOWN_FUTURE_STATUS"))
        assertEquals(MissionStatus.COMPLETED, converters.toMissionStatus("COMPLETED"))
        assertEquals(ChunkType.VIDEO, converters.toChunkType("UNKNOWN_CHUNK"))
        assertEquals(ChunkType.AUDIO, converters.toChunkType("AUDIO"))
    }

    @Test
    fun `resolveDeepLinkTarget routes watch URLs with list parameter to Video with playlistId`() {
        val watchWithList = MainActivity.resolveDeepLinkTarget(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890"
        )
        assertEquals(
            MainActivity.Companion.DeepLinkTarget.Video(
                videoId = "dQw4w9WgXcQ",
                playlistId = "PL1234567890"
            ),
            watchWithList
        )

        val shortUrlWithList = MainActivity.resolveDeepLinkTarget(
            "https://youtu.be/dQw4w9WgXcQ?list=PL1234567890"
        )
        assertEquals(
            MainActivity.Companion.DeepLinkTarget.Video(
                videoId = "dQw4w9WgXcQ",
                playlistId = "PL1234567890"
            ),
            shortUrlWithList
        )

        val purePlaylist = MainActivity.resolveDeepLinkTarget(
            "https://www.youtube.com/playlist?list=PL1234567890"
        )
        assertEquals(
            MainActivity.Companion.DeepLinkTarget.Playlist("PL1234567890"),
            purePlaylist
        )

        val shortLink = MainActivity.resolveDeepLinkTarget(
            "https://www.youtube.com/shorts/abcdefghijk"
        )
        assertEquals(
            MainActivity.Companion.DeepLinkTarget.Short("abcdefghijk"),
            shortLink
        )
    }

    @Test
    fun `resolveStreamUserAgent aligns CDN user agent with signed client parameter`() {
        val expectedVisionOsUa = Constants.resolveVisionOsUserAgent()
        assertTrue(expectedVisionOsUa.startsWith("com.google.visionos.youtube/"))

        assertEquals(
            expectedVisionOsUa,
            Constants.resolveStreamUserAgent("https://rr1.googlevideo.com/videoplayback?c=IOS&id=1")
        )
        assertEquals(
            expectedVisionOsUa,
            Constants.resolveStreamUserAgent("https://rr1.googlevideo.com/videoplayback?id=1&c=VISIONOS")
        )
        assertEquals(
            expectedVisionOsUa,
            Constants.resolveStreamUserAgent("https://rr1.googlevideo.com/videoplayback/c/IOS/id/1")
        )
        assertEquals(
            Constants.DESKTOP_USER_AGENT,
            Constants.resolveStreamUserAgent("https://rr1.googlevideo.com/videoplayback?c=WEB&id=1")
        )
        assertEquals(
            Constants.DEFAULT_USER_AGENT,
            Constants.resolveStreamUserAgent("https://rr1.googlevideo.com/videoplayback?c=ANDROID&id=1")
        )
    }
}
