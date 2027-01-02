/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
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
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.arslandaim.playtube.data.network.YouTubeCacheKeyFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Named
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MusicPlayer

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MusicCache

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MusicDataSource

@Module
@InstallIn(SingletonComponent::class)
object MusicModule {

    private const val MUSIC_CACHE_SIZE_BYTES = 64L * 1024L * 1024L // 64 MB dedicated audio cache

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    @MusicCache
    fun provideMusicCache(@ApplicationContext context: Context): SimpleCache {
        val cacheDir = File(context.cacheDir, "music_audio_cache")
        val evictor = LeastRecentlyUsedCacheEvictor(MUSIC_CACHE_SIZE_BYTES)
        val dbProvider = StandaloneDatabaseProvider(context)
        return SimpleCache(cacheDir, evictor, dbProvider)
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    @MusicDataSource
    fun provideMusicDataSourceFactory(
        @ApplicationContext context: Context,
        @Named("HttpDataSourceFactory") httpDataSourceFactory: DataSource.Factory,
        bandwidthMeter: androidx.media3.exoplayer.upstream.BandwidthMeter,
        @MusicCache musicCacheProvider: javax.inject.Provider<SimpleCache>,
        networkUtils: com.arslandaim.playtube.utils.NetworkUtils
    ): DataSource.Factory {
        return DataSource.Factory {
            val defaultDataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
            val sabrFactory = com.arslandaim.playtube.ui.screens.player.SABRDataSourceFactory(
                defaultDataSourceFactory,
                bandwidthMeter,
                networkUtils::isNetworkAvailable
            )
            CacheDataSource.Factory()
                .setCache(musicCacheProvider.get())
                .setCacheKeyFactory(YouTubeCacheKeyFactory)
                .setUpstreamDataSourceFactory(sabrFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    @MusicPlayer
    fun provideMusicExoPlayer(
        @ApplicationContext context: Context,
        @MusicDataSource dataSourceFactory: DataSource.Factory,
        bandwidthMeter: androidx.media3.exoplayer.upstream.BandwidthMeter
    ): ExoPlayer {
        val allocator = DefaultAllocator(/* trimOnReset = */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(allocator)
            .setBufferDurationsMs(
                15_000, // minBufferMs
                45_000, // maxBufferMs
                150,    // ultra-low 150ms audio startup threshold
                500     // fast 500ms rebuffer resume
            )
            .setTargetBufferBytes(12 * 1024 * 1024)
            .setBackBuffer(30_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = androidx.media3.exoplayer.DefaultRenderersFactory(context)
            .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .forceEnableMediaCodecAsynchronousQueueing()

        return ExoPlayer.Builder(context, renderersFactory)
            .setLooper(android.os.Looper.getMainLooper())
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setDeviceVolumeControlEnabled(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
    }
}
