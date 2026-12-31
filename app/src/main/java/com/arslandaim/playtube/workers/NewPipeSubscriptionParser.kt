/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.workers

import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI

/**
 * Parser for NewPipe subscription JSON exports (`newpipe_subscriptions_*.json`).
 *
 * Official NewPipe format:
 * ```json
 * {
 *   "app_version": "0.27.4",
 *   "app_version_int": 1001,
 *   "subscriptions": [
 *     {
 *       "service_id": 0,
 *       "url": "https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw",
 *       "name": "Google for Developers"
 *     }
 *   ]
 * }
 * ```
 *
 * - Strips UTF-8 BOM if present
 * - Enforces a safe upper size bound to avoid OOM on unrelated files
 * - Keeps only YouTube subscriptions (`service_id == 0`, or omitted `service_id` with a YouTube URL)
 * - Skips other NewPipe services (SoundCloud, PeerTube, Bandcamp, media.ccc.de) cleanly
 * - Deduplicates channels by `channelId` while preserving file order
 */
object NewPipeSubscriptionParser {

    const val YOUTUBE_SERVICE_ID = 0
    internal const val MAX_JSON_BYTES = 16 * 1024 * 1024 // 16 MB (~100k+ subscriptions)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(inputStream: InputStream, maxBytes: Int = MAX_JSON_BYTES): List<ParsedSubscription> {
        val rawBytes = readBoundedBytes(inputStream, maxBytes)
        val content = rawBytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        if (content.isEmpty()) {
            throw IllegalArgumentException("Empty NewPipe subscriptions JSON")
        }

        val rootElement = json.parseToJsonElement(content)
        val rootObject = rootElement as? JsonObject
            ?: throw IllegalArgumentException("Expected JSON object for NewPipe subscriptions")

        val subscriptionsArray = rootObject["subscriptions"] as? JsonArray
            ?: throw IllegalArgumentException("Missing 'subscriptions' array in NewPipe export")

        // Guard against PlayTube native backup.json being mistakenly selected as NewPipe export
        if (
            rootObject.containsKey("history") &&
            rootObject.containsKey("preferences") &&
            !rootObject.containsKey("app_version") &&
            !rootObject.containsKey("app_version_int")
        ) {
            throw IllegalArgumentException("Selected file is a PlayTube backup, not a NewPipe export")
        }

        if (subscriptionsArray.isEmpty()) {
            return emptyList()
        }

        val byChannelId = LinkedHashMap<String, ParsedSubscription>(subscriptionsArray.size)
        var recognizedNewPipeEntryCount = 0

        for (element in subscriptionsArray) {
            val item = element as? JsonObject ?: continue

            val hasUrlField = item.containsKey("url")
            val hasServiceIdField = item.containsKey("service_id")
            if (hasUrlField || hasServiceIdField) {
                recognizedNewPipeEntryCount++
            } else {
                continue
            }

            val serviceIdElement = item["service_id"]
            val serviceId: Int? = when (serviceIdElement) {
                null, is JsonNull -> null
                is JsonPrimitive -> serviceIdElement.intOrNull ?: continue
                else -> continue
            }

            val url = (item["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val name = (item["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()

            val channelId = extractYouTubeChannelId(url = url, serviceId = serviceId) ?: continue
            addDeduplicated(
                target = byChannelId,
                candidate = ParsedSubscription(
                    channelId = channelId,
                    title = name
                )
            )
        }

        if (recognizedNewPipeEntryCount == 0) {
            throw IllegalArgumentException("No valid NewPipe subscription entries found")
        }

        return byChannelId.values.toList()
    }

    internal fun extractYouTubeChannelId(url: String?, serviceId: Int?): String? {
        if (serviceId != null && serviceId != YOUTUBE_SERVICE_ID) return null
        if (url.isNullOrBlank()) return null

        val cleanUrl = url.trim().substringBefore("?").substringBefore("#")
        if (cleanUrl.isEmpty()) return null

        // When service_id is omitted, verify that the URL is a YouTube URL or a bare UC... ID
        if (serviceId == null && !isBareChannelId(cleanUrl) && !isYouTubeUrl(cleanUrl)) {
            return null
        }

        val extracted = VideoUtils.extractChannelId(cleanUrl) ?: return null
        return extracted.takeIf { isBareChannelId(it) }
    }

    internal fun addDeduplicated(
        target: LinkedHashMap<String, ParsedSubscription>,
        candidate: ParsedSubscription
    ) {
        val existing = target[candidate.channelId]
        if (existing == null) {
            target[candidate.channelId] = candidate
            return
        }

        val mergedTitle = if (existing.title.isBlank() && candidate.title.isNotBlank()) {
            candidate.title
        } else {
            existing.title
        }
        val mergedThumbnail = existing.thumbnailUrl ?: candidate.thumbnailUrl
        val mergedSubscriberCount = existing.subscriberCount ?: candidate.subscriberCount

        if (
            mergedTitle != existing.title ||
            mergedThumbnail != existing.thumbnailUrl ||
            mergedSubscriberCount != existing.subscriberCount
        ) {
            target[candidate.channelId] = existing.copy(
                title = mergedTitle,
                thumbnailUrl = mergedThumbnail,
                subscriberCount = mergedSubscriberCount
            )
        }
    }

    internal fun normalizeThumbnailUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
    }

    internal fun normalizeSubscriberCount(raw: Long?): Long? {
        return raw?.takeIf { it > 0L }
    }

    private fun isBareChannelId(value: String): Boolean {
        return value.startsWith("UC") &&
            value.length == 24 &&
            value.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }

    private fun isYouTubeUrl(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    private fun readBoundedBytes(inputStream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("NewPipe subscriptions file exceeds size limit")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
