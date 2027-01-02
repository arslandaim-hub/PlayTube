/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import com.arslandaim.playtube.di.ExtractorHttpClient
import com.arslandaim.playtube.domain.model.StreamBundle
import com.arslandaim.playtube.domain.model.StreamItem
import com.arslandaim.playtube.utils.Constants
import com.arslandaim.playtube.utils.PTLog
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight no-JS / no-PO-token InnerTube `/youtubei/v1/player` fallback using `IOS_PRODUCER`.
 * Used only when NewPipeExtractor's primary `VISIONOS` client rejects a playable video
 * (for example, Made-for-Kids videos or transient VISIONOS UNPLAYABLE responses).
 */
@Singleton
class InnerTubeFallbackClient @Inject constructor(
    @ExtractorHttpClient private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun fetchStreamBundle(videoId: String): StreamBundle? {
        if (videoId.isBlank()) return null
        val payload = buildJsonObject {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("deviceMake", "Apple")
                    put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone")
                    put("osVersion", "18.3.2.22D82")
                    put("hl", "en")
                    put("gl", "US")
                }
            }
        }.toString()

        val request = Request.Builder()
            .url(PLAYER_ENDPOINT)
            .header("User-Agent", Constants.IOS_PRODUCER_USER_AGENT)
            .header("X-YouTube-Client-Name", CLIENT_NAME_ID)
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    PTLog.w(TAG, "IOS_PRODUCER fallback HTTP ${response.code} for $videoId")
                    return null
                }
                val body = response.body.string()
                parsePlayerResponse(videoId, body)
            }
        }.onFailure { e ->
            PTLog.w(TAG, "IOS_PRODUCER fallback failed for $videoId: ${e.message}")
        }.getOrNull()
    }

    internal fun parsePlayerResponse(videoId: String, jsonBody: String): StreamBundle? {
        if (jsonBody.isBlank()) return null
        val root = runCatching { json.parseToJsonElement(jsonBody).jsonObject }.getOrNull() ?: return null

        val playabilityStatus = root["playabilityStatus"] as? JsonObject
        val status = playabilityStatus?.string("status")
        if (status != "OK") {
            PTLog.d(TAG, "IOS_PRODUCER playabilityStatus=$status for $videoId")
            return null
        }

        val streamingData = root["streamingData"] as? JsonObject ?: return null
        val videoDetails = root["videoDetails"] as? JsonObject
        val returnedVideoId = videoDetails?.string("videoId")
        if (!returnedVideoId.isNullOrBlank() && returnedVideoId != videoId) {
            PTLog.w(TAG, "IOS_PRODUCER mismatched videoId: expected=$videoId got=$returnedVideoId")
            return null
        }

        val isLive = videoDetails?.bool("isLive") == true ||
            (videoDetails?.bool("isLiveContent") == true && streamingData.string("hlsManifestUrl") != null &&
                (streamingData["adaptiveFormats"] as? JsonArray).isNullOrEmpty())

        val hlsManifestUrl = streamingData.string("hlsManifestUrl")
        val muxedFormats = (streamingData["formats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val adaptiveFormats = (streamingData["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        val videoStreamsMap = LinkedHashMap<String, StreamItem>()
        val dashVideoStreams = mutableListOf<StreamItem>()
        val audioStreams = mutableListOf<StreamItem>()

        var approxDurationMs = 0L

        if (isLive && !hlsManifestUrl.isNullOrBlank()) {
            videoStreamsMap["Auto (Live)"] = StreamItem(
                url = hlsManifestUrl,
                quality = "Auto (Live)",
                format = "m3u8",
                isAdaptive = false,
                clientUserAgent = Constants.IOS_PRODUCER_USER_AGENT
            )
        } else {
            // 1. Progressive muxed fallback streams
            for (fmt in muxedFormats) {
                val url = fmt.string("url") ?: continue
                val (mimeType, codec) = parseMimeAndCodec(fmt.string("mimeType"))
                if (!mimeType.startsWith("video/")) continue
                val height = fmt.int("height").coerceAtLeast(0)
                val fps = fmt.int("fps").coerceAtLeast(0)
                val quality = fmt.string("qualityLabel")
                    ?: if (height > 0) "${height}p" else continue
                approxDurationMs = maxOf(approxDurationMs, fmt.long("approxDurationMs"))
                videoStreamsMap[quality] = StreamItem(
                    url = url,
                    quality = quality,
                    format = mimeToSuffix(mimeType),
                    isAdaptive = false,
                    clientUserAgent = Constants.IOS_PRODUCER_USER_AGENT,
                    bitrate = fmt.int("bitrate").coerceAtLeast(0),
                    width = fmt.int("width").coerceAtLeast(0),
                    height = height,
                    fps = fps,
                    codec = codec,
                    mimeType = mimeType,
                    itag = fmt.int("itag", -1)
                )
            }

            // 2. Adaptive video & audio streams
            val adaptiveVideoByQuality = LinkedHashMap<String, MutableList<StreamItem>>()
            for (fmt in adaptiveFormats) {
                val url = fmt.string("url") ?: continue
                val (mimeType, codec) = parseMimeAndCodec(fmt.string("mimeType"))
                approxDurationMs = maxOf(approxDurationMs, fmt.long("approxDurationMs"))
                val initRange = fmt["initRange"] as? JsonObject
                val indexRange = fmt["indexRange"] as? JsonObject
                val initStart = initRange?.int("start", -1) ?: -1
                val initEnd = initRange?.int("end", -1) ?: -1
                val indexStart = indexRange?.int("start", -1) ?: -1
                val indexEnd = indexRange?.int("end", -1) ?: -1
                val bitrate = fmt.int("averageBitrate").takeIf { it > 0 } ?: fmt.int("bitrate").coerceAtLeast(0)

                if (mimeType.startsWith("video/")) {
                    val height = fmt.int("height").coerceAtLeast(0)
                    val fps = fmt.int("fps").coerceAtLeast(0)
                    val quality = fmt.string("qualityLabel")
                        ?: if (height > 0) "${height}p" else continue
                    val item = StreamItem(
                        url = url,
                        quality = quality,
                        format = mimeToSuffix(mimeType),
                        isAdaptive = true,
                        clientUserAgent = Constants.IOS_PRODUCER_USER_AGENT,
                        bitrate = bitrate,
                        width = fmt.int("width").coerceAtLeast(0),
                        height = height,
                        fps = fps,
                        codec = codec,
                        mimeType = mimeType,
                        itag = fmt.int("itag", -1),
                        initStart = initStart,
                        initEnd = initEnd,
                        indexStart = indexStart,
                        indexEnd = indexEnd
                    )
                    adaptiveVideoByQuality.getOrPut(quality) { mutableListOf() }.add(item)
                    if (item.hasDashByteRanges) {
                        dashVideoStreams.add(item)
                    }
                } else if (mimeType.startsWith("audio/")) {
                    val kbps = (bitrate / 1000).takeIf { it > 0 } ?: 128
                    val audioTrack = fmt["audioTrack"] as? JsonObject
                    val isDefault = audioTrack?.bool("audioIsDefault") ?: true
                    val trackId = audioTrack?.string("id")
                    val lang = trackId?.substringBefore(".")?.takeIf { it.isNotBlank() }
                    val trackType = if (isDefault) "ORIGINAL" else (audioTrack.string("displayName") ?: "ALTERNATE")
                    audioStreams.add(
                        StreamItem(
                            url = url,
                            quality = "${kbps}kbps",
                            format = mimeToSuffix(mimeType),
                            isAdaptive = true,
                            languageTag = lang,
                            trackType = trackType,
                            clientUserAgent = Constants.IOS_PRODUCER_USER_AGENT,
                            bitrate = bitrate.coerceAtLeast(kbps * 1000),
                            codec = codec,
                            mimeType = mimeType,
                            itag = fmt.int("itag", -1),
                            initStart = initStart,
                            initEnd = initEnd,
                            indexStart = indexStart,
                            indexEnd = indexEnd
                        )
                    )
                }
            }

            for ((quality, candidates) in adaptiveVideoByQuality) {
                val height = VideoUtils.parseResolutionHeight(quality)
                val nonOtf = candidates.filter { !it.url.contains("source=yt_otf") }.ifEmpty { candidates }
                val best = nonOtf.maxWithOrNull(
                    compareBy<StreamItem> { s ->
                        val c = s.codec?.lowercase().orEmpty()
                        when {
                            c.startsWith("vp9") || c.startsWith("vp09") || s.format == "webm" -> 3
                            c.startsWith("avc1") || (s.format == "mp4" && !c.startsWith("av01")) -> 2
                            else -> 1
                        }
                    }.thenBy { s ->
                        if (height in 1..480 && s.bitrate > 0) -s.bitrate else s.bitrate
                    }
                )
                if (best != null) {
                    videoStreamsMap[quality] = best
                }
            }

            if (videoStreamsMap.isEmpty() && !hlsManifestUrl.isNullOrBlank()) {
                videoStreamsMap["Auto"] = StreamItem(
                    url = hlsManifestUrl,
                    quality = "Auto",
                    format = "m3u8",
                    isAdaptive = false,
                    clientUserAgent = Constants.IOS_PRODUCER_USER_AGENT
                )
            }
        }

        val sortedVideoStreams = videoStreamsMap.values.toMutableList().apply {
            if (!isLive) {
                sortWith(
                    compareByDescending<StreamItem> { VideoUtils.parseResolutionHeight(it.quality) }
                        .thenByDescending { VideoUtils.isHighFrameRate(it.quality) }
                )
            }
        }
        if (sortedVideoStreams.isEmpty()) return null

        val sortedDashStreams = dashVideoStreams.sortedWith(
            compareByDescending<StreamItem> { VideoUtils.parseResolutionHeight(it.quality) }
                .thenByDescending { it.fps }
                .thenByDescending { it.bitrate }
        )

        val sortedAudioStreams = audioStreams.sortedWith(
            compareByDescending<StreamItem> { it.trackType == "ORIGINAL" }
                .thenByDescending { it.bitrate }
        )
        val bestAudioUrl = sortedAudioStreams.firstOrNull()?.url
        val lowBitrateAudioUrl = sortedAudioStreams
            .filter { it.trackType == "ORIGINAL" }
            .ifEmpty { sortedAudioStreams }
            .minByOrNull { it.bitrate.takeIf { b -> b > 0 } ?: Int.MAX_VALUE }
            ?.url ?: bestAudioUrl

        val lengthSeconds = videoDetails?.long("lengthSeconds") ?: 0L
        val durationMs = if (approxDurationMs > 0L) approxDurationMs else lengthSeconds * 1000L

        val channelId = videoDetails?.string("channelId")
        val thumbnails = ((videoDetails?.get("thumbnail") as? JsonObject)
            ?.get("thumbnails") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
        val bestThumbnail = thumbnails.maxByOrNull { it.int("width") }?.string("url")
            ?: VideoUtils.getBestThumbnailUrl(videoId)

        return StreamBundle(
            videoStreams = sortedVideoStreams,
            audioStreams = sortedAudioStreams,
            title = videoDetails?.string("title") ?: "Unknown",
            uploaderName = videoDetails?.string("author") ?: "Unknown",
            uploaderUrl = channelId?.let { Constants.YouTube.CHANNEL_URL_PREFIX + it },
            uploaderThumbnailUrl = null,
            description = VideoUtils.sanitizeDescription(videoDetails?.string("shortDescription")),
            viewCount = videoDetails?.long("viewCount") ?: -1L,
            uploadDate = null,
            thumbnailUrl = bestThumbnail,
            isLive = isLive,
            bestAudioStreamUrl = bestAudioUrl,
            lowBitrateAudioStreamUrl = lowBitrateAudioUrl,
            clientUserAgent = Constants.IOS_PRODUCER_USER_AGENT,
            durationMs = durationMs,
            dashVideoStreams = sortedDashStreams,
            isMetadataEnriched = false
        )
    }

    private fun parseMimeAndCodec(rawMimeType: String?): Pair<String, String?> {
        if (rawMimeType.isNullOrBlank()) return "" to null
        val mime = rawMimeType.substringBefore(";").trim().lowercase()
        val codecMatch = CODEC_REGEX.find(rawMimeType)
        val codec = codecMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        return mime to codec
    }

    private fun mimeToSuffix(mimeType: String): String = when {
        mimeType.contains("webm") -> "webm"
        mimeType.contains("audio/mp4") -> "m4a"
        mimeType.contains("mp4") -> "mp4"
        else -> "mp4"
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String, default: Int = 0): Int =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: default

    private fun JsonObject.long(key: String, default: Long = 0L): Long =
        (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } ?: default

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        private const val TAG = "InnerTubeFallback"
        private const val PLAYER_ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private const val CLIENT_NAME = "IOS_PRODUCER"
        private const val CLIENT_NAME_ID = "92"
        private const val CLIENT_VERSION = "0.147.945"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val CODEC_REGEX = Regex("""codecs="([^"]+)"""")
    }
}
