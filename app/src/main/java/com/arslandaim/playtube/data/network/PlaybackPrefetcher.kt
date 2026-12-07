/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.arslandaim.playtube.di.ApplicationScope
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.InstantPlaybackTracker
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class PlaybackPrefetcher @Inject constructor(
    private val videoRepository: VideoRepository,
    private val cacheProvider: Provider<SimpleCache>,
    @Named("HttpDataSourceFactory") private val httpDataSourceFactory: DataSource.Factory,
    private val bandwidthMeter: BandwidthMeter,
    @ApplicationScope private val externalScope: CoroutineScope
) {
    companion object {
        private const val PREWARM_VIDEO_BYTES = 256 * 1024L // 256 KB initial video header + keyframe
        private const val PREWARM_AUDIO_BYTES = 96 * 1024L  // 96 KB initial audio clusters
    }

    private val prefetchSemaphore = Semaphore(2)
    private val prewarmedVideoIds: MutableSet<String> =
        Collections.synchronizedSet(object : LinkedHashSet<String>() {
            override fun add(element: String): Boolean {
                if (size >= 40) {
                    val first = iterator().next()
                    remove(first)
                }
                return super.add(element)
            }
        })

    @Volatile
    private var activeBytePrewarmJob: Job? = null

    /**
     * Immediate Tap Intercept: Triggered the exact millisecond user taps a video card
     * BEFORE navigation or player sheet animation completes.
     */
    fun onVideoTapped(videoId: String) {
        if (videoId.isBlank()) return
        InstantPlaybackTracker.onVideoTapped(videoId)
        externalScope.launch(Dispatchers.IO) {
            try {
                PTLog.d("PlaybackPrefetcher", "Immediate tap intercept prefetch for video $videoId")
                val bundle = videoRepository.getStreamBundle(videoId, forceRefresh = false)
                prewarmStreamBytesInternal(videoId, bundle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("PlaybackPrefetcher", "Tap intercept prefetch failed for $videoId: ${e.message}")
            }
        }
    }

    /**
     * Viewport / Top-Items Prefetch: Automatically pre-fetches stream URLs for top visible items
     * and pre-warms initial media bytes of the primary visible item into SimpleCache.
     */
    fun prefetchViewport(videoIds: List<String>) {
        if (videoIds.isEmpty()) return
        val topIds = videoIds.filter { it.isNotBlank() }.take(3)
        if (topIds.isEmpty()) return

        val primaryId = topIds.first()
        externalScope.launch(Dispatchers.IO) {
            for ((index, id) in topIds.withIndex()) {
                launch {
                    prefetchSemaphore.withPermit {
                        try {
                            PTLog.d("PlaybackPrefetcher", "Viewport pre-fetching top feed video $id")
                            val bundle = videoRepository.getStreamBundle(id, forceRefresh = false)
                            if (index == 0 && id == primaryId) {
                                prewarmPrimaryCandidateBytes(id, bundle)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            PTLog.w("PlaybackPrefetcher", "Viewport prefetch failed for $id: ${e.message}")
                        }
                    }
                }
            }
        }
    }

    private fun prewarmPrimaryCandidateBytes(videoId: String, bundle: StreamBundle) {
        if (videoId in prewarmedVideoIds || bundle.isLive || bundle.isUpcoming) return
        activeBytePrewarmJob?.cancel()
        activeBytePrewarmJob = externalScope.launch(Dispatchers.IO) {
            try {
                ensureActive()
                prewarmStreamBytesInternal(videoId, bundle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PTLog.w("PlaybackPrefetcher", "Byte prewarm skipped for $videoId: ${e.message}")
            }
        }
    }

    private fun CoroutineScope.prewarmStreamBytesInternal(videoId: String, bundle: StreamBundle) {
        if (videoId in prewarmedVideoIds || bundle.isLive || bundle.isUpcoming) return
        val videoStream = selectFastStartStream(bundle.videoStreams) ?: return
        if (videoStream.format == "m3u8" || videoStream.format == "mpd") return

        val cache = cacheProvider.get()
        val cacheDataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(httpDataSourceFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()

        ensureActive()
        cacheInitialRange(cacheDataSource, videoStream.url, PREWARM_VIDEO_BYTES)

        if (videoStream.isAdaptive) {
            val estimate = bandwidthMeter.bitrateEstimate
            val audioUrl = if (estimate in 1 until Constants.QualityThresholds.P480) {
                bundle.lowBitrateAudioStreamUrl ?: bundle.bestAudioStreamUrl
            } else {
                bundle.bestAudioStreamUrl ?: bundle.lowBitrateAudioStreamUrl
            }
            if (!audioUrl.isNullOrBlank()) {
                ensureActive()
                cacheInitialRange(cacheDataSource, audioUrl, PREWARM_AUDIO_BYTES)
            }
        }
        prewarmedVideoIds.add(videoId)
    }

    private fun CoroutineScope.cacheInitialRange(
        cacheDataSource: CacheDataSource,
        url: String,
        byteCount: Long
    ) {
        if (url.isBlank()) return
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(url))
            .setPosition(0L)
            .setLength(byteCount)
            .build()
        val writer = CacheWriter(cacheDataSource, spec, ByteArray(32 * 1024)) { _, _, _ ->
            ensureActive()
        }
        writer.cache()
    }

    private fun selectFastStartStream(streams: List<StreamItem>): StreamItem? {
        if (streams.isEmpty()) return null
        val estimate = bandwidthMeter.bitrateEstimate
        val sortedAsc = streams.sortedBy { VideoUtils.parseResolutionHeight(it.quality) }
        val targetMaxHeight = when {
            estimate in 1 until 650_000L -> 240
            estimate in 650_000L until 2_200_000L -> 360
            else -> 360
        }
        return sortedAsc.lastOrNull { VideoUtils.parseResolutionHeight(it.quality) in 1..targetMaxHeight }
            ?: sortedAsc.firstOrNull()
    }
}
