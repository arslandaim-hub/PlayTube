/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.services

import android.content.Context
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.arslandaim.playtube.data.local.DownloadDao
import com.arslandaim.playtube.data.local.DownloadEntity
import com.arslandaim.playtube.data.local.DownloadMissionEntity
import com.arslandaim.playtube.data.local.DownloadStatus
import com.arslandaim.playtube.data.local.MissionDao
import com.arslandaim.playtube.data.local.MissionStatus
import com.arslandaim.playtube.data.repository.DownloadRepositoryImpl
import com.arslandaim.playtube.data.repository.VideoRepositoryImpl
import com.arslandaim.playtube.di.DatabaseModule
import com.arslandaim.playtube.utils.PTLog
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Phase1StabilityRegressionTest {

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
    fun `download notification IDs never collide with PlaybackService notification ID`() {
        for (missionId in listOf(-1L, 0L, 1L, 2L, 1001L, 99_999L)) {
            val downloadNotifId = VideoDownloadService.notificationIdForMission(missionId)
            assertNotEquals(
                "Mission $missionId notification ID must not collide with PlaybackService",
                PlaybackService.NOTIFICATION_ID,
                downloadNotifId
            )
            assertTrue(downloadNotifId >= VideoDownloadService.NOTIFICATION_ID_BASE)
        }
    }

    @Test
    fun `network pause marks active downloads WAITING and reconnect resume does not auto-resume user-PAUSED downloads`() = runBlocking {
        val context = mockk<Context>(relaxed = true)
        val downloadDao = mockk<DownloadDao>(relaxed = true)
        val missionDao = mockk<MissionDao>(relaxed = true)

        val activeDownload = DownloadEntity(
            videoId = "active_vid",
            title = "Active Video",
            thumbnailUrl = "",
            uploaderName = "Channel",
            filePath = "/tmp/active_vid.mp4",
            totalSize = 1000L,
            downloadedSize = 200L,
            status = DownloadStatus.DOWNLOADING,
            quality = "720p",
            format = "mp4",
            videoUrl = "https://example.com/v"
        )
        val activeMission = DownloadMissionEntity(
            id = 42L,
            videoId = "active_vid",
            title = "Active Video",
            quality = "720p",
            status = MissionStatus.DOWNLOADING
        )
        val waitingAfterLoss = activeDownload.copy(status = DownloadStatus.WAITING)

        coEvery { downloadDao.getActiveDownloads() } returns listOf(activeDownload)
        coEvery { downloadDao.getDownloadById("active_vid") } returns activeDownload
        coEvery { missionDao.getMissionByVideoId("active_vid") } returns activeMission

        val repo = DownloadRepositoryImpl(context, downloadDao, missionDao)

        // 1. Network drops -> active downloads transition to WAITING / QUEUED (not PAUSED)
        repo.pauseAllActiveDownloads()

        coVerify { missionDao.updateStatus(42L, MissionStatus.QUEUED) }
        coVerify { downloadDao.updateDownload(activeDownload.copy(status = DownloadStatus.WAITING)) }
        coVerify(exactly = 0) { missionDao.updateStatus(42L, MissionStatus.PAUSED) }

        // 2. Network returns -> only WAITING downloads are queried and resumed; user-PAUSED downloads are ignored
        coEvery { downloadDao.getWaitingDownloads() } returns listOf(waitingAfterLoss)
        coEvery { downloadDao.getDownloadById("active_vid") } returns waitingAfterLoss

        repo.resumeAllPausedDownloads()

        coVerify(exactly = 1) { downloadDao.getWaitingDownloads() }
        coVerify(exactly = 0) { downloadDao.getPausedDownloads() }
        coVerify { missionDao.updateMission(activeMission.copy(status = MissionStatus.QUEUED)) }
    }

    @Test
    fun `DatabaseModule addColumnIfMissing adds absent columns and skips existing ones`() {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        val cursor = mockk<Cursor>(relaxed = true)

        val existingColumns = listOf("videoId", "subtitlePath")
        var idx = -1
        every { cursor.getColumnIndex("name") } returns 1
        every { cursor.moveToNext() } answers {
            idx += 1
            idx < existingColumns.size
        }
        every { cursor.getString(1) } answers { existingColumns[idx] }
        every { db.query("PRAGMA table_info(`downloads`)") } returns cursor

        DatabaseModule.addColumnIfMissing(db, "downloads", "subtitlePath", "TEXT")
        verify(exactly = 0) {
            db.execSQL("ALTER TABLE `downloads` ADD COLUMN `subtitlePath` TEXT")
        }

        // Reset cursor iterator for second column check
        idx = -1
        DatabaseModule.addColumnIfMissing(db, "downloads", "subtitleLanguage", "TEXT")
        verify(exactly = 1) {
            db.execSQL("ALTER TABLE `downloads` ADD COLUMN `subtitleLanguage` TEXT")
        }
    }

    @Test
    fun `isUpcomingStream does not flag playable videos with hidden viewCount as upcoming`() {
        // Playable VOD with viewCount == -1 must NOT be treated as upcoming
        assertFalse(
            VideoRepositoryImpl.isUpcomingStream(
                isLive = false,
                hasPlayableStreams = true,
                viewCount = -1L
            )
        )
        // Active live stream with streams must NOT be treated as upcoming
        assertFalse(
            VideoRepositoryImpl.isUpcomingStream(
                isLive = true,
                hasPlayableStreams = true,
                viewCount = -1L
            )
        )
        // Scheduled premiere/livestream with no streams IS upcoming
        assertTrue(
            VideoRepositoryImpl.isUpcomingStream(
                isLive = true,
                hasPlayableStreams = false,
                viewCount = 0L
            )
        )
        assertTrue(
            VideoRepositoryImpl.isUpcomingStream(
                isLive = false,
                hasPlayableStreams = false,
                viewCount = -1L
            )
        )
    }
}
