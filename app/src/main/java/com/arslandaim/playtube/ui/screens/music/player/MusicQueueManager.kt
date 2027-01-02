/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import com.arslandaim.playtube.domain.model.music.MusicRepeatMode
import com.arslandaim.playtube.domain.model.music.MusicTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Pure, self-contained Music Queue state machine (shuffle, repeat, play-next,
 * reorder, remove, and endless autoplay append).
 */
@Singleton
class MusicQueueManager @Inject constructor() {

    sealed interface PreviousAction {
        data object RestartCurrent : PreviousAction
        data class SwitchTo(val track: MusicTrack) : PreviousAction
        data object None : PreviousAction
    }

    private val _queue = MutableStateFlow<List<MusicTrack>>(emptyList())
    val queue: StateFlow<List<MusicTrack>> = _queue.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _currentTrack = MutableStateFlow<MusicTrack?>(null)
    val currentTrack: StateFlow<MusicTrack?> = _currentTrack.asStateFlow()

    private val _isShuffled = MutableStateFlow(false)
    val isShuffled: StateFlow<Boolean> = _isShuffled.asStateFlow()

    private val _repeatMode = MutableStateFlow(MusicRepeatMode.OFF)
    val repeatMode: StateFlow<MusicRepeatMode> = _repeatMode.asStateFlow()

    private val _isAutoplayEnabled = MutableStateFlow(true)
    val isAutoplayEnabled: StateFlow<Boolean> = _isAutoplayEnabled.asStateFlow()

    private var unshuffledQueue: List<MusicTrack> = emptyList()

    fun setQueue(tracks: List<MusicTrack>, startIndex: Int = 0, shuffle: Boolean = false): MusicTrack? {
        if (tracks.isEmpty()) {
            clear()
            return null
        }
        val targetVideoId = tracks.getOrNull(startIndex)?.videoId
        val deduped = tracks.distinctBy { it.videoId }
        val safeIndex = if (targetVideoId != null) {
            deduped.indexOfFirst { it.videoId == targetVideoId }
                .takeIf { it >= 0 }
                ?: startIndex.coerceIn(0, deduped.lastIndex)
        } else {
            startIndex.coerceIn(0, deduped.lastIndex)
        }
        unshuffledQueue = deduped

        if (shuffle) {
            val selected = deduped[safeIndex]
            val rest = deduped.filterIndexed { i, _ -> i != safeIndex }.shuffled(Random.Default)
            _isShuffled.value = true
            _queue.value = listOf(selected) + rest
            _currentIndex.value = 0
            _currentTrack.value = selected
            return selected
        } else {
            _isShuffled.value = false
            _queue.value = deduped
            _currentIndex.value = safeIndex
            _currentTrack.value = deduped[safeIndex]
            return deduped[safeIndex]
        }
    }

    fun playNext(track: MusicTrack) {
        val current = _queue.value.toMutableList()
        if (current.isEmpty() || _currentIndex.value !in current.indices) {
            setQueue(listOf(track), 0)
            return
        }
        val existingIdx = current.indexOfFirst { it.videoId == track.videoId }
        var curIdx = _currentIndex.value
        if (existingIdx == curIdx) return
        if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            if (existingIdx < curIdx) curIdx -= 1
        }
        val insertAt = (curIdx + 1).coerceIn(0, current.size)
        current.add(insertAt, track)
        _queue.value = current
        _currentIndex.value = curIdx
        if (!unshuffledQueue.any { it.videoId == track.videoId }) {
            unshuffledQueue = unshuffledQueue + track
        }
    }

    fun addToQueue(track: MusicTrack) {
        val current = _queue.value
        if (current.isEmpty()) {
            setQueue(listOf(track), 0)
            return
        }
        if (current.any { it.videoId == track.videoId }) return
        _queue.value = current + track
        unshuffledQueue = unshuffledQueue + track
    }

    fun appendAutoplayTracks(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        val existingIds = _queue.value.map { it.videoId }.toSet()
        val fresh = tracks.filterNot { it.videoId in existingIds }.distinctBy { it.videoId }
        if (fresh.isEmpty()) return
        _queue.value = _queue.value + fresh
        unshuffledQueue = unshuffledQueue + fresh
    }

    fun removeAt(index: Int): MusicTrack? {
        val current = _queue.value.toMutableList()
        if (index !in current.indices) return null
        val removed = current.removeAt(index)
        unshuffledQueue = unshuffledQueue.filterNot { it.videoId == removed.videoId }

        if (current.isEmpty()) {
            clear()
            return null
        }

        val oldCur = _currentIndex.value
        val newCur = when {
            index < oldCur -> oldCur - 1
            index == oldCur -> oldCur.coerceAtMost(current.lastIndex)
            else -> oldCur
        }
        _queue.value = current
        _currentIndex.value = newCur
        _currentTrack.value = current.getOrNull(newCur)
        return if (index == oldCur) _currentTrack.value else null
    }

    fun moveItem(fromIndex: Int, toIndex: Int) {
        val current = _queue.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)

        val cur = _currentIndex.value
        val newCur = when {
            cur == fromIndex -> toIndex
            fromIndex < cur && toIndex >= cur -> cur - 1
            fromIndex > cur && toIndex <= cur -> cur + 1
            else -> cur
        }
        _queue.value = current
        _currentIndex.value = newCur
        _currentTrack.value = current.getOrNull(newCur)
        if (!_isShuffled.value) {
            unshuffledQueue = current
        }
    }

    fun jumpTo(index: Int): MusicTrack? {
        val list = _queue.value
        if (index !in list.indices) return null
        _currentIndex.value = index
        val target = list[index]
        _currentTrack.value = target
        return target
    }

    /**
     * Pure lookahead without mutating queue position.
     * Returns the track that will play next on auto-advance (or manual skip when [isAutoAdvance] is false),
     * or `null` when at the end of the queue without wrap-around.
     */
    fun peekNext(isAutoAdvance: Boolean = false): MusicTrack? {
        val list = _queue.value
        val idx = _currentIndex.value
        if (list.isEmpty() || idx !in list.indices) return null

        if (isAutoAdvance && _repeatMode.value == MusicRepeatMode.ONE) {
            return list[idx]
        }

        val nextIdx = idx + 1
        return when {
            nextIdx < list.size -> list[nextIdx]
            _repeatMode.value == MusicRepeatMode.ALL -> list[0]
            else -> null
        }
    }

    fun next(isAutoAdvance: Boolean): MusicTrack? {
        val list = _queue.value
        val idx = _currentIndex.value
        if (list.isEmpty() || idx !in list.indices) return null

        if (isAutoAdvance && _repeatMode.value == MusicRepeatMode.ONE) {
            return list[idx]
        }

        val nextIdx = idx + 1
        return when {
            nextIdx < list.size -> {
                _currentIndex.value = nextIdx
                list[nextIdx].also { _currentTrack.value = it }
            }
            _repeatMode.value == MusicRepeatMode.ALL -> {
                _currentIndex.value = 0
                list[0].also { _currentTrack.value = it }
            }
            else -> null
        }
    }

    fun previous(currentPositionMs: Long): PreviousAction {
        val list = _queue.value
        val idx = _currentIndex.value
        if (list.isEmpty() || idx !in list.indices) return PreviousAction.None

        if (currentPositionMs > RESTART_THRESHOLD_MS) {
            return PreviousAction.RestartCurrent
        }

        return when {
            idx > 0 -> {
                val prevIdx = idx - 1
                _currentIndex.value = prevIdx
                val track = list[prevIdx]
                _currentTrack.value = track
                PreviousAction.SwitchTo(track)
            }
            _repeatMode.value == MusicRepeatMode.ALL -> {
                val lastIdx = list.lastIndex
                _currentIndex.value = lastIdx
                val track = list[lastIdx]
                _currentTrack.value = track
                PreviousAction.SwitchTo(track)
            }
            else -> PreviousAction.RestartCurrent
        }
    }

    fun toggleShuffle(random: Random = Random.Default) {
        val list = _queue.value
        val curTrack = _currentTrack.value ?: return
        if (list.size <= 1) {
            _isShuffled.value = !_isShuffled.value
            return
        }

        if (!_isShuffled.value) {
            unshuffledQueue = list
            val rest = list.filter { it.videoId != curTrack.videoId }.shuffled(random)
            _queue.value = listOf(curTrack) + rest
            _currentIndex.value = 0
            _isShuffled.value = true
        } else {
            val restored = if (unshuffledQueue.isNotEmpty()) unshuffledQueue else list
            val idx = restored.indexOfFirst { it.videoId == curTrack.videoId }.coerceAtLeast(0)
            _queue.value = restored
            _currentIndex.value = idx
            _isShuffled.value = false
        }
    }

    fun cycleRepeatMode() {
        _repeatMode.value = when (_repeatMode.value) {
            MusicRepeatMode.OFF -> MusicRepeatMode.ALL
            MusicRepeatMode.ALL -> MusicRepeatMode.ONE
            MusicRepeatMode.ONE -> MusicRepeatMode.OFF
        }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        _isAutoplayEnabled.value = enabled
    }

    fun remainingCount(): Int {
        val list = _queue.value
        val idx = _currentIndex.value
        if (list.isEmpty() || idx !in list.indices) return 0
        return (list.lastIndex - idx).coerceAtLeast(0)
    }

    fun hasNext(): Boolean {
        val list = _queue.value
        val idx = _currentIndex.value
        if (list.isEmpty() || idx !in list.indices) return false
        return idx < list.lastIndex || _repeatMode.value == MusicRepeatMode.ALL || _isAutoplayEnabled.value
    }

    fun hasPrevious(): Boolean {
        val list = _queue.value
        val idx = _currentIndex.value
        return list.isNotEmpty() && idx in list.indices
    }

    fun clear() {
        _queue.value = emptyList()
        _currentIndex.value = -1
        _currentTrack.value = null
        _isShuffled.value = false
        unshuffledQueue = emptyList()
    }

    companion object {
        private const val RESTART_THRESHOLD_MS = 3_000L
    }
}
