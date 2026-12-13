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
import com.arslandaim.playtube.di.ApplicationScope
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.domain.repository.VideoRepository
import com.arslandaim.playtube.ui.screens.player.AutoQualityPolicy
import com.arslandaim.playtube.ui.screens.player.BandwidthSampleTracker
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.InstantPlaybackTracker
import com.arslandaim.playtube.utils.NetworkUtils
import com.arslandaim.playtube.utils.PTLog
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
    private val bandwidthSampleTracker: BandwidthSampleTracker,
    private val networkUtils: NetworkUtils,
    private val dashManifestGenerator: AdaptiveDashManifestGenerator,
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
        val dashVideoCandidates = if (dashManifestGenerator.canGenerateDashManifest(bundle)) {
            dashManifestGenerator.selectDashVideoStreams(bundle)
        } else {
            emptyList()
        }
        val videoStream = selectFastStartStream(dashVideoCandidates.ifEmpty { bundle.videoStreams }) ?: return
        if (videoStream.format == "m3u8" || videoStream.format == "mpd") return

        val cache = cacheProvider.get()
        val cacheDataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(YouTubeCacheKeyFactory)
            .setUpstreamDataSourceFactory(httpDataSourceFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()

        val videoPrewarmBytes = maxOf(
            PREWARM_VIDEO_BYTES,
            (maxOf(videoStream.initEnd, videoStream.indexEnd).toLong() + 1L).coerceAtLeast(0L)
        )
        ensureActive()
        cacheInitialRange(cacheDataSource, videoStream.url, videoPrewarmBytes)

        if (videoStream.isAdaptive) {
            val estimate = bandwidthSampleTracker.bitrateEstimate
            val audioUrl = if (dashVideoCandidates.isNotEmpty()) {
                dashManifestGenerator.selectDashAudioStream(bundle)?.url
                    ?: bundle.bestAudioStreamUrl
                    ?: bundle.lowBitrateAudioStreamUrl
            } else if (bandwidthSampleTracker.hasMeasuredBandwidth && estimate in 1 until Constants.QualityThresholds.P480) {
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
        return AutoQualityPolicy.selectInitialStream(
            streams = streams,
            bandwidthEstimateBps = bandwidthSampleTracker.bitrateEstimate,
            hasMeasuredBandwidth = bandwidthSampleTracker.hasMeasuredBandwidth,
            isMobileData = networkUtils.isMobileData()
        )
    }
}
