/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.SimpleCache
import com.arslandaim.playtube.di.ApplicationScope
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.ui.screens.player.BandwidthSampleTracker
import com.arslandaim.playtube.utils.InstantPlaybackTracker
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class PlaybackPrefetcher @Inject constructor(
    private val videoRepository: VideoRepository,
    @Suppress("UNUSED_PARAMETER") cacheProvider: Provider<SimpleCache>,
    @Suppress("UNUSED_PARAMETER") @Named("HttpDataSourceFactory") httpDataSourceFactory: DataSource.Factory,
    @Suppress("UNUSED_PARAMETER") bandwidthSampleTracker: BandwidthSampleTracker,
    @Suppress("UNUSED_PARAMETER") networkUtils: NetworkUtils,
    @Suppress("UNUSED_PARAMETER") dashManifestGenerator: AdaptiveDashManifestGenerator,
    private val clientGateTracker: ClientGateTracker,
    @ApplicationScope private val externalScope: CoroutineScope
) {
    private val activePrefetchJobs = ConcurrentHashMap<String, Job>()

    /**
     * Immediate Tap Intercept: starts stream metadata/URL resolution as soon as a video is selected.
     * Intentionally does NOT run a background CacheWriter on the same SimpleCache key because
     * ExoPlayer opens that key immediately after resolution and concurrent CacheWriter writes
     * cause SimpleCache lock contention and duplicate startup bandwidth usage.
     */
    fun onVideoTapped(videoId: String) {
        if (videoId.isBlank()) return
        InstantPlaybackTracker.onVideoTapped(videoId)
        if (clientGateTracker.isBotCheckCooldownActive()) {
            PTLog.d("PlaybackPrefetcher", "Skipping tap prefetch for $videoId (bot-check cooldown active)")
            return
        }
        // Cancel any stale prefetch for other videos so startup bandwidth stays focused on the tapped video
        cancelAllExcept(videoId)
        if (activePrefetchJobs[videoId]?.isActive == true) return

        val job = externalScope.launch(Dispatchers.IO) {
            try {
                PTLog.d("PlaybackPrefetcher", "Immediate tap intercept fast stream resolve for video $videoId")
                videoRepository.getFastPlayableStreamBundle(videoId, forceRefresh = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("PlaybackPrefetcher", "Tap intercept prefetch failed for $videoId: ${e.message}")
            }
        }
        activePrefetchJobs[videoId] = job
        job.invokeOnCompletion {
            activePrefetchJobs.remove(videoId, job)
        }
    }

    fun cancelPrefetch(videoId: String) {
        activePrefetchJobs.remove(videoId)?.cancel()
    }

    private fun cancelAllExcept(keepVideoId: String) {
        val iterator = activePrefetchJobs.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key != keepVideoId) {
                entry.value.cancel()
                iterator.remove()
            }
        }
    }

    /**
     * Viewport prefetching is intentionally disabled to avoid bursts of unsolicited anonymous
     * StreamInfo.getInfo calls during feed scrolling that trigger YouTube bot-check IP limits.
     * Stream resolution begins only when the user explicitly selects a video via [onVideoTapped].
     */
    fun prefetchViewport(@Suppress("UNUSED_PARAMETER") videoIds: List<String>) {
        // Intentional no-op to prevent YouTube anti-bot throttling on scroll/feed loads.
    }
}
