/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.music

import java.util.concurrent.CopyOnWriteArraySet
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates mutually exclusive audio playback between PlayTube's Video/Shorts engines
 * and the isolated PlayTube Music engine without coupling their implementations or losing state.
 */
@Singleton
class MediaAudioCoordinator @Inject constructor() {

    private val videoPausers = CopyOnWriteArraySet<() -> Unit>()
    private val musicPausers = CopyOnWriteArraySet<() -> Unit>()

    fun registerVideoPauser(pauser: () -> Unit): () -> Unit {
        videoPausers.add(pauser)
        return { videoPausers.remove(pauser) }
    }

    fun registerMusicPauser(pauser: () -> Unit): () -> Unit {
        musicPausers.add(pauser)
        return { musicPausers.remove(pauser) }
    }

    fun onMusicPlaybackStarted() {
        videoPausers.forEach { pauser ->
            runCatching { pauser() }
        }
    }

    fun onVideoPlaybackStarted() {
        musicPausers.forEach { pauser ->
            runCatching { pauser() }
        }
    }
}
