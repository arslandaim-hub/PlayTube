/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.data.local.music.MusicArtistAffinityEntity
import com.arslandaim.playtube.data.local.music.MusicCoPlayEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.local.music.MusicHistoryEntity
import com.arslandaim.playtube.data.local.music.MusicLikeEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistEntity
import com.arslandaim.playtube.data.local.music.MusicPlaylistTrackEntity
import com.arslandaim.playtube.data.local.music.MusicSearchHistoryEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MusicBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writeBackupArchive and readBackupArchive round-trip metadata and audio files with path remapping`() {
        val sourceAudioDir = tempFolder.newFolder("source_audio")
        val audioBytes1 = ByteArray(4096) { (it % 251).toByte() }
        val audioBytes2 = ByteArray(2048) { ((it * 7) % 199).toByte() }
        val file1 = File(sourceAudioDir, "vid_one.m4a").apply { writeBytes(audioBytes1) }
        val file2 = File(sourceAudioDir, "vid_two.webm").apply { writeBytes(audioBytes2) }

        val originalBackup = PlayTubeMusicBackup(
            format = MusicBackupManager.FORMAT_IDENTIFIER,
            version = MusicBackupManager.CURRENT_BACKUP_VERSION,
            timestamp = 1_700_000_000_000L,
            includesAudioFiles = true,
            history = listOf(
                MusicHistoryEntity(
                    videoId = "vid_one",
                    title = "Song One",
                    artist = "Artist A",
                    thumbnailUrl = "https://img/1.jpg",
                    durationMs = 210_000L,
                    playCount = 5
                )
            ),
            likes = listOf(
                MusicLikeEntity(
                    videoId = "vid_one",
                    title = "Song One",
                    artist = "Artist A",
                    thumbnailUrl = "https://img/1.jpg",
                    isLiked = true
                )
            ),
            artistAffinities = listOf(
                MusicArtistAffinityEntity(
                    artistKey = "artist a",
                    artistName = "Artist A",
                    affinityScore = 9.5f,
                    playCount = 12
                )
            ),
            coPlayGraph = listOf(
                MusicCoPlayEntity(
                    edgeKey = "vid_one->vid_two",
                    sourceVideoId = "vid_one",
                    candidateVideoId = "vid_two",
                    title = "Song Two",
                    artist = "Artist B",
                    thumbnailUrl = "https://img/2.jpg",
                    weight = 3.2f
                )
            ),
            playlists = listOf(
                MusicPlaylistEntity(id = 7L, name = "Late Night", description = "Chill")
            ),
            playlistTracks = listOf(
                MusicPlaylistTrackEntity(
                    id = 1L,
                    playlistId = 7L,
                    videoId = "vid_one",
                    title = "Song One",
                    artist = "Artist A",
                    thumbnailUrl = "https://img/1.jpg",
                    position = 0
                )
            ),
            searchHistory = listOf(
                MusicSearchHistoryEntity(query = "lofi beats", timestamp = 1_700_000_000_000L)
            ),
            downloads = listOf(
                MusicBackupDownloadEntry(
                    videoId = "vid_one",
                    title = "Song One",
                    artist = "Artist A",
                    thumbnailUrl = "https://img/1.jpg",
                    durationMs = 210_000L,
                    archiveFileName = "vid_one.m4a",
                    mimeType = "audio/mp4",
                    bitrateKbps = 160,
                    totalBytes = audioBytes1.size.toLong()
                ),
                MusicBackupDownloadEntry(
                    videoId = "vid_two",
                    title = "Song Two",
                    artist = "Artist B",
                    thumbnailUrl = "https://img/2.jpg",
                    durationMs = 180_000L,
                    archiveFileName = "vid_two.webm",
                    mimeType = "audio/webm",
                    bitrateKbps = 128,
                    totalBytes = audioBytes2.size.toLong()
                )
            ),
            preferences = PlayTubeMusicPreferences(
                streamingQuality = "HIGH",
                downloadQuality = "HIGH",
                wifiOnlyDownloads = true,
                autoplayEnabled = true,
                skipSilenceEnabled = true,
                loudnessNormalizationEnabled = true,
                musicHistoryPaused = false,
                amoledDynamicColorEnabled = true
            )
        )

        val zipOut = ByteArrayOutputStream()
        MusicBackupManager.writeBackupArchive(
            outputStream = zipOut,
            backup = originalBackup,
            audioFiles = listOf("vid_one.m4a" to file1, "vid_two.webm" to file2)
        )
        val zipBytes = zipOut.toByteArray()

        val stagingDir = tempFolder.newFolder("staging")
        val extracted = MusicBackupManager.readBackupArchive(
            openStream = { ByteArrayInputStream(zipBytes) },
            stagingDir = stagingDir
        )

        assertEquals(originalBackup, extracted.backup)
        assertEquals(setOf("vid_one.m4a", "vid_two.webm"), extracted.extractedAudioFiles.keys)

        // Restore into a completely different device target directory + verify stale file pruning
        val targetDownloadsDir = tempFolder.newFolder("target_downloads")
        val orphanFile = File(targetDownloadsDir, "old_deleted_song.m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val restoredEntities = MusicBackupManager.resolveRestoredDownloads(
            entries = extracted.backup.downloads,
            targetDownloadsDir = targetDownloadsDir,
            extractedAudioFiles = extracted.extractedAudioFiles,
            pruneUnlistedAudioFiles = extracted.backup.includesAudioFiles
        )

        assertEquals(2, restoredEntities.size)
        assertFalse(orphanFile.exists())

        val restored1 = restoredEntities.first { it.videoId == "vid_one" }
        val restored2 = restoredEntities.first { it.videoId == "vid_two" }
        assertEquals(MusicDownloadStatus.COMPLETED, restored1.status)
        assertEquals(File(targetDownloadsDir, "vid_one.m4a").absolutePath, restored1.filePath)
        assertEquals(File(targetDownloadsDir, "vid_two.webm").absolutePath, restored2.filePath)
        assertArrayEquals(audioBytes1, File(restored1.filePath).readBytes())
        assertArrayEquals(audioBytes2, File(restored2.filePath).readBytes())
    }

    @Test
    fun `metadata-only restore skips nonexistent files and preserves existing local files`() {
        val targetDownloadsDir = tempFolder.newFolder("existing_downloads")
        val existingBytes = byteArrayOf(10, 20, 30, 40)
        File(targetDownloadsDir, "present.m4a").writeBytes(existingBytes)

        val entries = listOf(
            MusicBackupDownloadEntry(
                videoId = "present",
                title = "Already Here",
                artist = "Artist",
                thumbnailUrl = "",
                archiveFileName = "present.m4a"
            ),
            MusicBackupDownloadEntry(
                videoId = "missing",
                title = "Not On Device",
                artist = "Artist",
                thumbnailUrl = "",
                archiveFileName = "missing.m4a"
            )
        )

        val restored = MusicBackupManager.resolveRestoredDownloads(
            entries = entries,
            targetDownloadsDir = targetDownloadsDir,
            extractedAudioFiles = emptyMap(),
            pruneUnlistedAudioFiles = false
        )

        assertEquals(1, restored.size)
        assertEquals("present", restored.single().videoId)
        assertEquals(existingBytes.size.toLong(), restored.single().totalBytes)
    }

    @Test
    fun `sanitizeAudioFileName and readBackupArchive reject Zip Slip traversal paths`() {
        assertNull(MusicBackupManager.sanitizeAudioFileName("../escape.m4a"))
        assertNull(MusicBackupManager.sanitizeAudioFileName("sub/track.m4a"))
        assertNull(MusicBackupManager.sanitizeAudioFileName(".hidden.m4a"))
        assertNull(MusicBackupManager.sanitizeAudioFileName("malware.apk"))
        assertEquals("safe_track-1.m4a", MusicBackupManager.sanitizeAudioFileName("safe_track-1.m4a"))

        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry(MusicBackupManager.MANIFEST_ENTRY_NAME))
            zos.write(
                """{"format":"playtube_music_backup","version":1,"includesAudioFiles":true}"""
                    .toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("audio/../../evil.m4a"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("audio/good_song.m4a"))
            zos.write(byteArrayOf(5, 6, 7, 8))
            zos.closeEntry()
        }

        val stagingDir = tempFolder.newFolder("zip_slip_staging")
        val extracted = MusicBackupManager.readBackupArchive(
            openStream = { ByteArrayInputStream(zipOut.toByteArray()) },
            stagingDir = stagingDir
        )

        assertEquals(setOf("good_song.m4a"), extracted.extractedAudioFiles.keys)
        assertFalse(File(tempFolder.root, "evil.m4a").exists())
    }

    @Test(expected = IOException::class)
    fun `readBackupArchive rejects unrelated JSON so existing library is never wiped`() {
        val randomJson = """{"hello":"world","unrelated":123}""".toByteArray(Charsets.UTF_8)
        val stagingDir = tempFolder.newFolder("invalid_staging")

        MusicBackupManager.readBackupArchive(
            openStream = { ByteArrayInputStream(randomJson) },
            stagingDir = stagingDir
        )
    }

    @Test
    fun `readBackupArchive supports legacy PlayTubeBackup music fallback`() {
        val legacyJson = """
            {
              "version": 3,
              "timestamp": 1700000000000,
              "musicLikes": [
                {
                  "videoId": "legacy_vid",
                  "title": "Legacy Song",
                  "artist": "Legacy Artist",
                  "thumbnailUrl": "",
                  "isLiked": true
                }
              ]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val stagingDir = tempFolder.newFolder("legacy_staging")
        val extracted = MusicBackupManager.readBackupArchive(
            openStream = { ByteArrayInputStream(legacyJson) },
            stagingDir = stagingDir
        )

        assertEquals(1, extracted.backup.likes.size)
        assertEquals("legacy_vid", extracted.backup.likes.single().videoId)
        assertTrue(extracted.extractedAudioFiles.isEmpty())
    }
}
