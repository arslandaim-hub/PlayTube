/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.di

import android.content.Context
import com.arslandaim.playtube.data.network.BoundedMemoryCookieJar
import com.arslandaim.playtube.data.network.IPv4OnlyDns
import com.arslandaim.playtube.utils.Constants
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/**
 * Qualifier for the stateless, cookie-free [OkHttpClient] dedicated to NewPipeExtractor.
 * Matches official NewPipe's DownloaderImpl (no CookieJar, no HTTP disk cache, isolated ConnectionPool)
 * so desktop browser cookies never pollute InnerTube/VISIONOS `/visitor_id` or `/player` calls,
 * and stale HTTP/2 connections can be evicted on bot-check without impacting image/media downloads.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ExtractorHttpClient

/**
 * Qualifier for the dedicated media streaming [OkHttpClient] used by [com.arslandaim.playtube.data.network.YouTubeHttpDataSource].
 * Keeps googlevideo CDN sockets isolated from Coil/downloads, skips redundant OkHttp disk caching
 * (ExoPlayer manages its own 200MB SimpleCache), omits cookies, and enforces fast fail timeouts.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MediaHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideCookieJar(): BoundedMemoryCookieJar = BoundedMemoryCookieJar()

    @Provides
    @Singleton
    fun provideOkHttpClient(
        @ApplicationContext context: Context,
        cookieJar: BoundedMemoryCookieJar
    ): OkHttpClient {
        val cacheSize = 50L * 1024L * 1024L // 50MB
        val cacheDirectory = File(context.cacheDir, "http_cache")
        val cache = Cache(cacheDirectory, cacheSize)

        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 128
            maxRequestsPerHost = 40
        }

        val pool = ConnectionPool(30, 5, TimeUnit.MINUTES)

        return OkHttpClient.Builder()
            .cache(cache)
            .cookieJar(cookieJar)
            .connectionPool(pool)
            .dispatcher(dispatcher)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val requestBuilder = originalRequest.newBuilder()
                // Preserve client-specific User-Agent headers set by callers
                if (originalRequest.header("User-Agent") == null) {
                    requestBuilder.header("User-Agent", Constants.DEFAULT_USER_AGENT)
                }

                chain.proceed(requestBuilder.build())
            }
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .fastFallback(true)
            .dns(IPv4OnlyDns())
            .build()
    }

    @Provides
    @Singleton
    @ExtractorHttpClient
    fun provideExtractorOkHttpClient(): OkHttpClient {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 12
        }
        // Shorter idle keep-alive prevents stale flagged HTTP/2 sessions on YouTube GFE edges,
        // and isolates eviction from Coil / ExoPlayer / download sockets.
        val pool = ConnectionPool(8, 60, TimeUnit.SECONDS)

        return OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionPool(pool)
            .dispatcher(dispatcher)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .fastFallback(true)
            .dns(IPv4OnlyDns())
            .build()
    }

    @Provides
    @Singleton
    @MediaHttpClient
    fun provideMediaOkHttpClient(): OkHttpClient {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 16
        }
        val pool = ConnectionPool(16, 2, TimeUnit.MINUTES)

        return OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionPool(pool)
            .dispatcher(dispatcher)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .fastFallback(true)
            .dns(IPv4OnlyDns())
            .build()
    }

    @Provides
    @Singleton
    fun provideJson(): Json {
        return Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            isLenient = true
        }
    }
}
