/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.repository

import com.arslandaim.playtube.domain.model.SponsorSegment
import com.arslandaim.playtube.domain.repository.SponsorBlockRepository
import com.arslandaim.playtube.utils.PTLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

class SponsorBlockRepositoryImpl @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json
) : SponsorBlockRepository {

    private val baseUrl = "https://sponsor.ajay.app/api/skipSegments"

    override suspend fun getSponsorSegments(videoId: String): Result<List<SponsorSegment>> = withContext(Dispatchers.IO) {
        try {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("videoID", videoId)
                .build()

            val request = Request.Builder()
                .url(url)
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val bodyText = response.body.string()
                        val segments = json.decodeFromString<List<SponsorSegment>>(bodyText)
                        Result.success(segments)
                    }
                    404 -> Result.success(emptyList())
                    else -> Result.failure(Exception("Failed to fetch segments: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            PTLog.e("SponsorBlock", "Error fetching segments for $videoId", e)
            Result.failure(e)
        }
    }
}
