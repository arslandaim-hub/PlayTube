/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import com.arslandaim.playtube.domain.model.music.MusicRepeatMode
import com.arslandaim.playtube.domain.model.music.MusicTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `setQueue preserves intended track when duplicates appear before startIndex`() {
        val manager = MusicQueueManager()
        // History-like list with duplicate "a" before user's tapped track "c" at index 3
        val tracks = listOf(track("a"), track("b"), track("a"), track("c"), track("d"))
        val started = manager.setQueue(tracks, startIndex = 3)

        assertEquals("c", started?.videoId)
        assertEquals(listOf("a", "b", "c", "d"), manager.queue.value.map { it.videoId })
        assertEquals(2, manager.currentIndex.value)
        assertEquals("c", manager.currentTrack.value?.videoId)
    }

    @Test
    fun `setQueue resolves duplicate tapped at later index to its deduplicated track`() {
        val manager = MusicQueueManager()
        val tracks = listOf(track("a"), track("b"), track("a"), track("c"))
        val started = manager.setQueue(tracks, startIndex = 2)

        assertEquals("a", started?.videoId)
        assertEquals(0, manager.currentIndex.value)
        assertEquals("a", manager.currentTrack.value?.videoId)
    }

    @Test
    fun `hasNext and hasPrevious reflect queue bounds repeat mode and autoplay`() {
        val manager = MusicQueueManager()
        assertFalse(manager.hasNext())
        assertFalse(manager.hasPrevious())

        manager.setQueue(listOf(track("1"), track("2")), startIndex = 0)
        assertTrue(manager.hasNext())
        assertTrue(manager.hasPrevious()) // Previous restarts current track even at index 0

        manager.jumpTo(1) // last track
        manager.setAutoplayEnabled(false)
        assertFalse(manager.hasNext())

        // Enabling autoplay exposes next for radio continuation
        manager.setAutoplayEnabled(true)
        assertTrue(manager.hasNext())

        // With autoplay off, Repeat ALL wraps around so hasNext is true
        manager.setAutoplayEnabled(false)
        manager.cycleRepeatMode() // OFF -> ALL
        assertEquals(MusicRepeatMode.ALL, manager.repeatMode.value)
        assertTrue(manager.hasNext())

        // Repeat ONE at last track with autoplay off does not have a distinct next item
        manager.cycleRepeatMode() // ALL -> ONE
        assertEquals(MusicRepeatMode.ONE, manager.repeatMode.value)
        assertFalse(manager.hasNext())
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

    @Test
    fun `peekNext previews upcoming track across playNext and repeat modes without mutating queue`() {
        val manager = MusicQueueManager()
        manager.setQueue(listOf(track("a"), track("b")), startIndex = 0)

        assertEquals("b", manager.peekNext(isAutoAdvance = true)?.videoId)
        assertEquals(0, manager.currentIndex.value)

        // Inserting via playNext updates peekNext immediately without changing active index
        manager.playNext(track("urgent"))
        assertEquals("urgent", manager.peekNext(isAutoAdvance = true)?.videoId)
        assertEquals("urgent", manager.peekNext(isAutoAdvance = false)?.videoId)
        assertEquals(0, manager.currentIndex.value)

        // Jump to end of queue ("b" at index 2)
        manager.jumpTo(2)
        assertNull(manager.peekNext(isAutoAdvance = true))

        // Repeat ALL wraps peekNext to index 0
        manager.cycleRepeatMode() // OFF -> ALL
        assertEquals("a", manager.peekNext(isAutoAdvance = true)?.videoId)

        // Repeat ONE returns current track on auto-advance, null on manual skip at tail
        manager.cycleRepeatMode() // ALL -> ONE
        assertEquals("b", manager.peekNext(isAutoAdvance = true)?.videoId)
        assertNull(manager.peekNext(isAutoAdvance = false))
    }
}

