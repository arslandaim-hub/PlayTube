/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import android.net.Uri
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
    fun downloadWorker416RangeResetIsStrictlyBounded() {
        assertTrue(DownloadWorker.shouldResetRangeOn416(allowRangeReset = true, existingSize = 1024L))
        assertFalse(DownloadWorker.shouldResetRangeOn416(allowRangeReset = false, existingSize = 1024L))
        assertFalse(DownloadWorker.shouldResetRangeOn416(allowRangeReset = true, existingSize = 0L))
    }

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
}
