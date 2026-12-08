/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.domain.repository.UpdateInfo
import com.arslandaim.playtube.workers.UpdateCheckWorker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepositoryTest {

    // Helper to test the private version comparison logic via a testable version of the method
    private fun isVersionNewer(current: String, latest: String): Boolean {
        val currentParts = current.split(".").mapNotNull { it.toIntOrNull() }
        val latestParts = latest.split(".").mapNotNull { it.toIntOrNull() }

        val size = maxOf(currentParts.size, latestParts.size)
        for (i in 0 until size) {
            val currentPart = currentParts.getOrElse(i) { 0 }
            val latestPart = latestParts.getOrElse(i) { 0 }
            if (latestPart > currentPart) return true
            if (latestPart < currentPart) return false
        }
        return false
    }

    @Test
    fun testVersionComparison() {
        // Newer versions
        assertTrue(isVersionNewer("1.3.3", "1.3.4"))
        assertTrue(isVersionNewer("1.3.3", "1.4.0"))
        assertTrue(isVersionNewer("1.3.3", "2.0.0"))
        assertTrue(isVersionNewer("1.3.3", "1.3.3.1"))
        
        // Same versions
        assertFalse(isVersionNewer("1.3.3", "1.3.3"))
        
        // Older versions
        assertFalse(isVersionNewer("1.3.3", "1.3.2"))
        assertFalse(isVersionNewer("1.3.3", "1.2.9"))
        assertFalse(isVersionNewer("1.3.3", "0.9.9"))
    }

    @Test
    fun testShouldNotifyForUpdate() {
        val availableUpdate = UpdateInfo(
            hasUpdate = true,
            latestVersion = "2.1.0",
            releaseNotes = "Bug fixes",
            updateUrl = "https://github.com/arslandaim-hub/PlayTube/releases/tag/v2.1.0"
        )
        val noUpdate = UpdateInfo(
            hasUpdate = false,
            latestVersion = "2.0.0",
            releaseNotes = "",
            updateUrl = ""
        )
        val blankVersionUpdate = UpdateInfo(
            hasUpdate = true,
            latestVersion = "   ",
            releaseNotes = "",
            updateUrl = ""
        )

        // Auto-update enabled + new version not yet notified
        assertTrue(
            UpdateCheckWorker.shouldNotifyForUpdate(
                isAutoUpdateEnabled = true,
                updateInfo = availableUpdate,
                lastNotifiedVersion = null
            )
        )
        assertTrue(
            UpdateCheckWorker.shouldNotifyForUpdate(
                isAutoUpdateEnabled = true,
                updateInfo = availableUpdate,
                lastNotifiedVersion = "2.0.9"
            )
        )

        // Already notified for this exact version
        assertFalse(
            UpdateCheckWorker.shouldNotifyForUpdate(
                isAutoUpdateEnabled = true,
                updateInfo = availableUpdate,
                lastNotifiedVersion = "2.1.0"
            )
        )

        // Auto-update disabled
        assertFalse(
            UpdateCheckWorker.shouldNotifyForUpdate(
                isAutoUpdateEnabled = false,
                updateInfo = availableUpdate,
                lastNotifiedVersion = null
            )
        )

        // No update available
        assertFalse(
            UpdateCheckWorker.shouldNotifyForUpdate(
                isAutoUpdateEnabled = true,
                updateInfo = noUpdate,
                lastNotifiedVersion = null
            )
        )

        // Blank latest version
        assertFalse(
            UpdateCheckWorker.shouldNotifyForUpdate(
                isAutoUpdateEnabled = true,
                updateInfo = blankVersionUpdate,
                lastNotifiedVersion = null
            )
        )
    }
}
