/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import com.arslandaim.playtube.domain.model.music.MusicRepeatMode
import com.arslandaim.playtube.domain.model.music.MusicTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MusicQueueManagerTest {

    private fun track(id: String) = MusicTrack(
        videoId = id,
        title = "Track $id",
        artist = "Artist $id",
        thumbnailUrl = ""
    )

    @Test
    fun `setQueue playNext and addToQueue maintain exact queue ordering`() {
        val manager = MusicQueueManager()
        val tracks = listOf(track("a"), track("b"), track("c"))
        val started = manager.setQueue(tracks, startIndex = 0)

        assertEquals("a", started?.videoId)
        manager.playNext(track("next1"))
        manager.addToQueue(track("tail1"))

        assertEquals(
            listOf("a", "next1", "b", "c", "tail1"),
            manager.queue.value.map { it.videoId }
        )
        assertEquals("next1", manager.next(isAutoAdvance = false)?.videoId)
    }

    @Test
    fun `toggleShuffle keeps current track active and restores original order when turned off`() {
        val manager = MusicQueueManager()
        val original = (1..6).map { track("t$it") }
        manager.setQueue(original, startIndex = 2) // t3 active

        manager.toggleShuffle(Random(42))
        assertTrue(manager.isShuffled.value)
        assertEquals("t3", manager.currentTrack.value?.videoId)
        assertEquals(0, manager.currentIndex.value)
        assertEquals(6, manager.queue.value.size)

        manager.toggleShuffle(Random(42))
        assertEquals(false, manager.isShuffled.value)
        assertEquals(original.map { it.videoId }, manager.queue.value.map { it.videoId })
        assertEquals("t3", manager.currentTrack.value?.videoId)
        assertEquals(2, manager.currentIndex.value)
    }

    @Test
    fun `repeat modes and previous threshold behave like YouTube Music`() {
        val manager = MusicQueueManager()
        manager.setQueue(listOf(track("1"), track("2")), startIndex = 1)

        // Repeat OFF at end of queue returns null
        assertNull(manager.next(isAutoAdvance = true))

        // Cycle OFF -> ALL -> wraps to start
        manager.cycleRepeatMode()
        assertEquals(MusicRepeatMode.ALL, manager.repeatMode.value)
        assertEquals("1", manager.next(isAutoAdvance = true)?.videoId)

        // Cycle ALL -> ONE -> stays on same track on auto-advance
        manager.cycleRepeatMode()
        assertEquals(MusicRepeatMode.ONE, manager.repeatMode.value)
        assertEquals("1", manager.next(isAutoAdvance = true)?.videoId)

        // Previous restarts current track when past threshold
        assertEquals(
            MusicQueueManager.PreviousAction.RestartCurrent,
            manager.previous(currentPositionMs = 5_000L)
        )
    }

    @Test
    fun `moveItem and removeAt keep currentIndex tracking the playing song`() {
        val manager = MusicQueueManager()
        manager.setQueue(listOf(track("1"), track("2"), track("3")), startIndex = 1)

        // Move active item "2" from index 1 to index 2
        manager.moveItem(1, 2)
        assertEquals(listOf("1", "3", "2"), manager.queue.value.map { it.videoId })
        assertEquals(2, manager.currentIndex.value)
        assertEquals("2", manager.currentTrack.value?.videoId)

        // Remove item before active ("1") -> active index shifts down to 1
        manager.removeAt(0)
        assertEquals(listOf("3", "2"), manager.queue.value.map { it.videoId })
        assertEquals(1, manager.currentIndex.value)
        assertEquals("2", manager.currentTrack.value?.videoId)
    }
}
