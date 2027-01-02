/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.SimpleCache
import com.arslandaim.playtube.di.MusicCache
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class StartupWarmups @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val newPipeInitializer: NewPipeInitializer,
    private val homeFeedPreloader: HomeFeedPreloader,
    private val networkUtils: com.arslandaim.playtube.utils.NetworkUtils,
    private val videoCacheProvider: Provider<SimpleCache>,
    @MusicCache private val musicCacheProvider: Provider<SimpleCache>
) {

    fun initiate(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            PTLog.d("StartupWarmups", "Initiating Application Cold-Start Warmups...")

            // 1. HTTP / TLS Pre-warming (non-blocking enqueue)
            prewarmNetwork()

            // 2. Eagerly initialize Media3 SimpleCache SQLite indices off the main thread
            // so the very first song or video tap never stalls on cache directory scan / DB open.
            launch(Dispatchers.IO) {
                prewarmMediaCaches()
            }

            // 3. Extractor / Cipher Pre-warming
            prewarmExtractor()

            // 4. Kick off fresh Home feed & Shorts shelf preload immediately when online
            if (networkUtils.isNetworkAvailable()) {
                homeFeedPreloader.startPreload(scope)
            }

            // 5. MediaCodec Hardware Decoder Warmup (in parallel so it never delays feed fetch)
            launch(Dispatchers.IO) {
                prewarmCodecs()
            }

            PTLog.d("StartupWarmups", "Application Cold-Start Warmups initiated successfully")
        }
    }

    private fun prewarmMediaCaches() {
        runCatching {
            val start = System.currentTimeMillis()
            musicCacheProvider.get()
            videoCacheProvider.get()
            val elapsed = System.currentTimeMillis() - start
            PTLog.d("StartupWarmups", "Media3 SimpleCaches pre-warmed on IO in ${elapsed}ms")
        }.onFailure { e ->
            PTLog.w("StartupWarmups", "Media3 cache pre-warm non-fatal error: ${e.message}")
        }
    }

    private fun prewarmNetwork() {
        // Warm only thumbnail CDN TLS so we never send unprompted anonymous HEAD probes
        // to www.youtube.com / youtubei.googleapis.com on cold start.
        val targets = listOf(
            "https://i.ytimg.com"
        )

        for (target in targets) {
            val request = Request.Builder()
                .url(target)
                .head()
                .build()

            okHttpClient.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    PTLog.w("StartupWarmups", "Pre-warm TLS handshake failed for $target: ${e.message}")
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    PTLog.d("StartupWarmups", "Pre-warmed connection pool & TLS for $target")
                }
            })
        }
    }

    private suspend fun prewarmExtractor() {
        try {
            newPipeInitializer.ensureInitialized()
            PTLog.d("StartupWarmups", "Extractor pre-warmed")
        } catch (e: Exception) {
            PTLog.w("StartupWarmups", "Extractor pre-warming non-fatal error: ${e.message}")
        }
    }

    private fun prewarmCodecs() {
        try {
            val startTime = System.currentTimeMillis()
            val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
            val infoCount = codecList.codecInfos.size
            val duration = System.currentTimeMillis() - startTime
            PTLog.d("StartupWarmups", "MediaCodec pre-query completed ($infoCount codecs found in ${duration}ms)")
        } catch (e: Exception) {
            PTLog.w("StartupWarmups", "MediaCodec pre-query failed: ${e.message}")
        }
    }
}
