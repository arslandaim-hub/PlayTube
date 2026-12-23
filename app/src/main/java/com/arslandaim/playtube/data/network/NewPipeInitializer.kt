/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.di.ExtractorHttpClient
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NewPipeInitializer @Inject constructor(
    @ExtractorHttpClient private val extractorOkHttpClient: OkHttpClient,
    private val clientGateTracker: ClientGateTracker,
    private val preferencesManager: PreferencesManager
) {
    private val initializationDeferred = CompletableDeferred<Unit>()
    private val mutex = Mutex()
    @Volatile
    private var isInitialized = false

    suspend fun ensureInitialized() {
        if (isInitialized) return

        mutex.withLock {
            if (isInitialized) return

            try {
                val savedCountry = runCatching { preferencesManager.contentCountry.first() }.getOrNull()
                val countryCode = PreferencesManager.resolveContentCountryCode(savedCountry)
                withContext(Dispatchers.IO) {
                    // Accept YouTube consent cookies (SOCS=CAISAiAD) so EU/EEA/UK users are not
                    // blocked or served empty feeds due to NewPipeExtractor's default SOCS=CAE=.
                    YoutubeParsingHelper.setConsentAccepted(true)
                    NewPipe.init(
                        YouTubeDownloader(extractorOkHttpClient, clientGateTracker),
                        Localization.DEFAULT,
                        ContentCountry(countryCode)
                    )
                }
                isInitialized = true
                initializationDeferred.complete(Unit)
                PTLog.d("NewPipeInitializer", "NewPipe initialized successfully (country=$countryCode, consentAccepted=true)")
            } catch (e: Exception) {
                PTLog.e("NewPipeInitializer", "NewPipe initialization failed", e)
                throw e
            }
        }
    }

    suspend fun updateContentCountry(countryCode: String?) {
        val resolved = PreferencesManager.resolveContentCountryCode(countryCode)
        mutex.withLock {
            if (!isInitialized) return
            withContext(Dispatchers.IO) {
                runCatching {
                    NewPipe.setPreferredContentCountry(ContentCountry(resolved))
                    PTLog.d("NewPipeInitializer", "Updated NewPipe content country to $resolved")
                }.onFailure { e ->
                    PTLog.w("NewPipeInitializer", "Failed to update content country: ${e.message}")
                }
            }
        }
    }
}
