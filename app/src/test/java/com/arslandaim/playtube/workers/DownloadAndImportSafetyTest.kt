/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.net.Uri
import com.arslandaim.playtube.data.local.ChunkType
import com.arslandaim.playtube.data.network.ParallelDownloader
import com.arslandaim.playtube.data.repository.ImportManager
import com.arslandaim.playtube.domain.repository.DataManagerRepository
import com.arslandaim.playtube.domain.repository.ImportProgress
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadAndImportSafetyTest {

    @Test
    fun importManagerResetsProcessingFlagEvenWithNoSnackbarCollector() = runBlocking {
        val repo = mockk<DataManagerRepository>()
        val uri = mockk<Uri>()
        every { repo.importTakeoutHistory(uri) } returns flow {
            emit(ImportProgress.Loading(0.5f, "Importing"))
            emit(ImportProgress.Success(10))
        }

        val manager = ImportManager(repo, Dispatchers.Default)
        manager.importHistory(uri)

        // Wait up to 2 seconds for completion; previously this deadlocked forever when nobody collected snackbarMessage
        val deadline = System.currentTimeMillis() + 2_000L
        while (manager.isProcessing.value && System.currentTimeMillis() < deadline) {
            delay(10)
        }

        assertFalse("ImportManager stayed locked in isProcessing=true", manager.isProcessing.value)
        assertEquals(ImportProgress.Success(10), manager.importProgress.value)
    }

    @Test
    fun importManagerResetsProcessingFlagOnUnhandledException() = runBlocking {
        val repo = mockk<DataManagerRepository>()
        val uri = mockk<Uri>()
        every { repo.importTakeoutSubscriptions(uri) } returns flow {
            throw IllegalStateException("Corrupt archive")
        }

        val manager = ImportManager(repo, Dispatchers.Default)
        manager.importSubscriptions(uri)

        val deadline = System.currentTimeMillis() + 2_000L
        while (manager.isProcessing.value && System.currentTimeMillis() < deadline) {
            delay(10)
        }

        assertFalse("ImportManager failed to reset isProcessing after exception", manager.isProcessing.value)
        assertTrue(manager.importProgress.value is ImportProgress.Error)
    }

    @Test
    fun importManagerHandlesNewPipeSubscriptionsAndResetsProcessingFlag() = runBlocking {
        val repo = mockk<DataManagerRepository>()
        val uri = mockk<Uri>()
        every { repo.importNewPipeSubscriptions(uri) } returns flow {
            emit(ImportProgress.Loading(0.5f, "Saving 25 channels..."))
            emit(ImportProgress.Success(25))
        }

        val manager = ImportManager(repo, Dispatchers.Default)
        manager.importNewPipeSubscriptions(uri)

        val deadline = System.currentTimeMillis() + 2_000L
        while (manager.isProcessing.value && System.currentTimeMillis() < deadline) {
            delay(10)
        }

        assertFalse("ImportManager stayed locked in isProcessing=true for NewPipe import", manager.isProcessing.value)
        assertEquals(ImportProgress.Success(25), manager.importProgress.value)
    }

    @Test
    fun computeAudioByteRangesHandlesInvalidAndSmallSizes() {
        assertTrue(MusicDownloadWorker.computeAudioByteRanges(0L).isEmpty())
        assertTrue(MusicDownloadWorker.computeAudioByteRanges(-100L).isEmpty())

        val smallBytes = 128L * 1024
        val smallRanges = MusicDownloadWorker.computeAudioByteRanges(smallBytes)
        assertEquals(1, smallRanges.size)
        assertEquals(0L..(smallBytes - 1L), smallRanges.first())
    }

    @Test
    fun computeAudioByteRangesSplitsTypicalTrackIntoFourContiguousChunks() {
        val totalBytes = 3_774_873L // ~3.6 MB typical M4A track
        val ranges = MusicDownloadWorker.computeAudioByteRanges(totalBytes)

        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(totalBytes - 1L, ranges.last().last)

        var expectedStart = 0L
        var coveredBytes = 0L
        ranges.forEach { range ->
            assertEquals(expectedStart, range.first)
            assertTrue("Range must be non-empty", range.last >= range.first)
            val chunkSize = (range.last - range.first) + 1L
            assertTrue("Chunk size $chunkSize should not exceed 1 MB", chunkSize <= 1024L * 1024L)
            coveredBytes += chunkSize
            expectedStart = range.last + 1L
        }
        assertEquals(totalBytes, coveredBytes)
    }

    @Test
    fun computeAudioByteRangesCapsLargeAudioChunksAtOneMegabyte() {
        val totalBytes = 12L * 1024L * 1024L + 123L
        val ranges = MusicDownloadWorker.computeAudioByteRanges(totalBytes)

        assertEquals(13, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(totalBytes - 1L, ranges.last().last)

        var expectedStart = 0L
        ranges.forEach { range ->
            assertEquals(expectedStart, range.first)
            val chunkSize = (range.last - range.first) + 1L
            assertTrue(chunkSize in 1L..(1024L * 1024L))
            expectedStart = range.last + 1L
        }
        assertEquals(totalBytes, expectedStart)
    }

    @Test
    fun decorateStreamUrlAppendsRnOnlyToUnannotatedGoogleVideoUrls() {
        val gvWithQuery = "https://rr3---sn-abc.googlevideo.com/videoplayback?expire=12345&itag=140"
        assertEquals(
            "$gvWithQuery&rn=2",
            MusicDownloadWorker.decorateStreamUrl(gvWithQuery, 2)
        )

        val gvNoQuery = "https://rr3---sn-abc.googlevideo.com/videoplayback"
        assertEquals(
            "$gvNoQuery?rn=5",
            MusicDownloadWorker.decorateStreamUrl(gvNoQuery, 5)
        )

        val gvAlreadyHasRn = "$gvWithQuery&rn=1"
        assertEquals(gvAlreadyHasRn, MusicDownloadWorker.decorateStreamUrl(gvAlreadyHasRn, 9))

        val thirdPartyUrl = "https://cdn.example.com/audio/track.m4a?token=abc"
        assertEquals(thirdPartyUrl, MusicDownloadWorker.decorateStreamUrl(thirdPartyUrl, 3))
    }

    @Test
    fun parseTotalLengthFromContentRangeParsesValidAndRejectsInvalidHeaders() {
        assertEquals(3_842_190L, MusicDownloadWorker.parseTotalLengthFromContentRange("bytes 0-0/3842190"))
        assertEquals(512_000L, MusicDownloadWorker.parseTotalLengthFromContentRange("bytes 0-262143/512000"))
        assertEquals(-1L, MusicDownloadWorker.parseTotalLengthFromContentRange("bytes 0-0/*"))
        assertEquals(-1L, MusicDownloadWorker.parseTotalLengthFromContentRange(null))
        assertEquals(-1L, MusicDownloadWorker.parseTotalLengthFromContentRange("invalid"))
    }

    @Test
    fun parallelDownloaderUsesAdaptiveChunksForAudioAndPreservesVideoChunkSize() {
        assertEquals(
            ParallelDownloader.VIDEO_CHUNK_SIZE,
            ParallelDownloader.computeChunkSize(3_774_873L, ChunkType.VIDEO)
        )
        assertEquals(
            ParallelDownloader.VIDEO_CHUNK_SIZE,
            ParallelDownloader.computeChunkSize(100L * 1024L * 1024L, ChunkType.VIDEO)
        )

        val typicalAudioChunk = ParallelDownloader.computeChunkSize(3_774_873L, ChunkType.AUDIO)
        assertTrue(
            "Expected typical audio chunk size between 256 KB and 1 MB, got $typicalAudioChunk",
            typicalAudioChunk in ParallelDownloader.AUDIO_MIN_CHUNK_SIZE..ParallelDownloader.AUDIO_MAX_CHUNK_SIZE
        )
        assertEquals(943_719L, typicalAudioChunk)

        assertEquals(
            ParallelDownloader.AUDIO_MIN_CHUNK_SIZE,
            ParallelDownloader.computeChunkSize(400L * 1024L, ChunkType.AUDIO)
        )
        assertEquals(
            ParallelDownloader.AUDIO_MAX_CHUNK_SIZE,
            ParallelDownloader.computeChunkSize(12L * 1024L * 1024L, ChunkType.AUDIO)
        )

        val gvUrl = "https://rr1---sn-xyz.googlevideo.com/videoplayback?itag=251"
        assertEquals("$gvUrl&rn=4", ParallelDownloader.decorateRangeUrl(gvUrl, 4))
        assertEquals("$gvUrl&rn=1", ParallelDownloader.decorateRangeUrl("$gvUrl&rn=1", 4))
        assertEquals("https://example.com/a.m4a", ParallelDownloader.decorateRangeUrl("https://example.com/a.m4a", 4))
    }
}
