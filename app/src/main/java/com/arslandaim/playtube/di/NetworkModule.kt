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
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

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

        val pool = okhttp3.ConnectionPool(30, 5, TimeUnit.MINUTES)

        return OkHttpClient.Builder()
            .cache(cache)
            .cookieJar(cookieJar)
            .connectionPool(pool)
            .dispatcher(dispatcher)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val requestBuilder = originalRequest.newBuilder()
                // Preserve client-specific User-Agent headers set by NewPipeExtractor (e.g., WEB, VISIONOS)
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
    fun provideJson(): Json {
        return Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            isLenient = true
        }
    }
}
