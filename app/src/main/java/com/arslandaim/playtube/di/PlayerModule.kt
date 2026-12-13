/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.di

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.arslandaim.playtube.data.network.ClientGateTracker
import com.arslandaim.playtube.data.network.PoTokenProvider
import com.arslandaim.playtube.data.network.YouTubeCacheKeyFactory
import com.arslandaim.playtube.data.network.YouTubeHttpDataSource
import com.arslandaim.playtube.utils.Constants
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PlayerModule {

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    fun provideBandwidthMeter(@ApplicationContext context: Context): BandwidthMeter {
        return DefaultBandwidthMeter.getSingletonInstance(context)
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    fun provideVideoCache(@ApplicationContext context: Context): SimpleCache {
        val cacheDirectory = File(context.cacheDir, "video_cache")
        val evictor = LeastRecentlyUsedCacheEvictor(Constants.VIDEO_CACHE_SIZE)
        val databaseProvider = StandaloneDatabaseProvider(context)
        return SimpleCache(cacheDirectory, evictor, databaseProvider)
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    @Named("HttpDataSourceFactory")
    fun provideHttpDataSourceFactory(
        okHttpClient: OkHttpClient,
        poTokenProvider: PoTokenProvider,
        clientGateTracker: ClientGateTracker
    ): DataSource.Factory {
        val userAgent = Constants.DEFAULT_USER_AGENT
        return DataSource.Factory {
            YouTubeHttpDataSource(
                client = okHttpClient,
                userAgent = userAgent,
                poTokenProvider = poTokenProvider,
                clientGateTracker = clientGateTracker
            )
        }
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    fun provideDataSourceFactory(
        @ApplicationContext context: Context,
        @Named("HttpDataSourceFactory") httpDataSourceFactory: DataSource.Factory,
        bandwidthMeter: BandwidthMeter,
        cacheProvider: javax.inject.Provider<SimpleCache>,
        networkUtils: com.arslandaim.playtube.utils.NetworkUtils
    ): DataSource.Factory {
        return DataSource.Factory {
            val cache = cacheProvider.get()
            val defaultDataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)

            val sabrFactory = com.arslandaim.playtube.ui.screens.player.SABRDataSourceFactory(
                defaultDataSourceFactory,
                bandwidthMeter,
                networkUtils::isNetworkAvailable
            )

            CacheDataSource.Factory()
                .setCache(cache)
                .setCacheKeyFactory(YouTubeCacheKeyFactory)
                .setUpstreamDataSourceFactory(sabrFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    fun provideExoPlayer(
        @ApplicationContext context: Context,
        dataSourceFactory: DataSource.Factory,
        bandwidthMeter: BandwidthMeter
    ): ExoPlayer {
        // RAM-aware Media3 LoadControl tuning: fast first frame + instant backward seek without excessive heap churn
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = activityManager?.isLowRamDevice == true
        val memoryClassMb = activityManager?.memoryClass ?: 256

        val minBufferMs: Int
        val maxBufferMs: Int
        val backBufferMs: Int
        val retainBackBufferFromKeyframe: Boolean
        val targetBufferBytes: Int

        when {
            isLowRam || memoryClassMb <= 192 -> {
                minBufferMs = 12_000
                maxBufferMs = 30_000
                backBufferMs = 30_000
                retainBackBufferFromKeyframe = false
                targetBufferBytes = 16 * 1024 * 1024
            }
            memoryClassMb <= 384 -> {
                minBufferMs = 15_000
                maxBufferMs = 45_000
                backBufferMs = 60_000
                retainBackBufferFromKeyframe = true
                targetBufferBytes = 32 * 1024 * 1024
            }
            else -> {
                minBufferMs = 15_000
                maxBufferMs = 50_000
                backBufferMs = 90_000
                retainBackBufferFromKeyframe = true
                targetBufferBytes = C.LENGTH_UNSET
            }
        }

        // Trim allocator segments aggressively on reset/video change to prevent heap bloat
        val allocator = DefaultAllocator(/* trimOnReset = */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE)

        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(allocator)
            .setBufferDurationsMs(
                minBufferMs,
                maxBufferMs,
                450,    // Buffer for playback: 450ms fast first frame
                1200    // Buffer for playback after rebuffer: 1.2s smooth resume
            )
            .setTargetBufferBytes(targetBufferBytes)
            .setBackBuffer(backBufferMs, retainBackBufferFromKeyframe)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = androidx.media3.exoplayer.DefaultRenderersFactory(context)
            .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .forceEnableMediaCodecAsynchronousQueueing()

        val adaptiveTrackSelectionFactory = androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 5_000,
            /* maxDurationForQualityDecreaseMs = */ 20_000,
            /* minDurationToRetainAfterDiscardMs = */ 10_000,
            /* maxWidthToDiscard = */ 1920,
            /* maxHeightToDiscard = */ 1080,
            /* bandwidthFraction = */ 0.75f
        )
        val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(
            context,
            adaptiveTrackSelectionFactory
        )

        return ExoPlayer.Builder(context, renderersFactory)
            .setLooper(android.os.Looper.getMainLooper())
            .setBandwidthMeter(bandwidthMeter)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setDeviceVolumeControlEnabled(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
    }
}
