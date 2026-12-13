/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import java.net.URI

/**
 * Deterministic Media3 [CacheKeyFactory] for YouTube `googlevideo.com/videoplayback` streams.
 *
 * YouTube stream URLs embed ephemeral query parameters (`expire`, `ei`, `sig`, `s`, `n`, `ip`,
 * `pot`, `rn`, `rbuf`) and rotate CDN hostnames (`rr1---sn-...`, `rr5---sn-...`). Using the raw
 * URL as a cache key causes SimpleCache misses across stream refreshes, prefetcher handoffs,
 * inline-to-fullscreen transitions, and re-opens.
 *
 * Normalizing the key to `(id, itag, lmt, sq, range, mime)` maximizes SimpleCache hit rates
 * while preserving strict isolation across resolutions, codecs, revisions, and live segments.
 */
@OptIn(UnstableApi::class)
object YouTubeCacheKeyFactory : CacheKeyFactory {

    override fun buildCacheKey(dataSpec: DataSpec): String {
        val explicitKey = dataSpec.key
        if (!explicitKey.isNullOrEmpty()) {
            return explicitKey
        }
        val rawUrl = dataSpec.uri.toString()
        return buildCanonicalKey(rawUrl) ?: rawUrl
    }

    /**
     * Pure-JVM canonicalizer (unit-testable without Android Uri) that returns a stable cache key
     * for YouTube googlevideo playback URLs, or `null` when the URL should fall back to its raw
     * string representation.
     */
    internal fun buildCanonicalKey(rawUrl: String): String? {
        if (rawUrl.isBlank()) return null
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return null
        }

        val host = uri.host?.lowercase() ?: return null
        if (!host.endsWith("googlevideo.com")) return null

        val path = uri.path ?: return null
        if (!path.contains("videoplayback")) return null

        val query = uri.rawQuery ?: return null
        if (query.isEmpty()) return null

        var id: String? = null
        var itag: String? = null
        var lmt: String? = null
        var sq: String? = null
        var range: String? = null
        var mime: String? = null

        for (pair in query.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx)
            val value = pair.substring(eqIdx + 1)
            when (key) {
                "id" -> id = value
                "itag" -> itag = value
                "lmt" -> lmt = value
                "sq" -> sq = value
                "range" -> range = value
                "mime" -> mime = value
            }
        }

        if (id.isNullOrBlank() || itag.isNullOrBlank()) return null

        return buildString(64) {
            append("yt:")
            append(id)
            append(':')
            append(itag)
            if (!lmt.isNullOrBlank()) {
                append(":lmt=")
                append(lmt)
            }
            if (!sq.isNullOrBlank()) {
                append(":sq=")
                append(sq)
            }
            if (!range.isNullOrBlank()) {
                append(":r=")
                append(range)
            }
            if (!mime.isNullOrBlank()) {
                append(":m=")
                append(mime)
            }
        }
    }
}
