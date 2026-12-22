/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe, bounded in-memory [CookieJar] that filters expired cookies
 * and caps the number of tracked hosts to prevent unbounded memory growth.
 */
class BoundedMemoryCookieJar(
    private val maxHosts: Int = 64,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : CookieJar {

    private val cookieStore = ConcurrentHashMap<String, List<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = clockMs()

        // Group incoming cookies by their normalized cookie domain so domain-scoped cookies
        // (e.g. .youtube.com) are shared across www.youtube.com / m.youtube.com / music.youtube.com.
        val groupedByDomain = cookies.groupBy { normalizeDomain(it.domain.ifBlank { url.host }) }

        for ((domainKey, domainCookies) in groupedByDomain) {
            cookieStore.compute(domainKey) { _, existing ->
                val merged = LinkedHashMap<String, Cookie>()
                existing?.forEach { c ->
                    if (c.expiresAt > now) {
                        merged["${c.name}|${c.domain}|${c.path}"] = c
                    }
                }
                domainCookies.forEach { c ->
                    val key = "${c.name}|${c.domain}|${c.path}"
                    if (c.expiresAt > now) {
                        merged[key] = c
                    } else {
                        merged.remove(key)
                    }
                }
                if (merged.isEmpty()) null else merged.values.toList()
            }

            if (cookieStore.size > maxHosts) {
                val iterator = cookieStore.keys.iterator()
                while (cookieStore.size > maxHosts && iterator.hasNext()) {
                    val candidate = iterator.next()
                    if (candidate != domainKey) {
                        cookieStore.remove(candidate)
                    }
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = clockMs()
        val candidateDomains = buildCandidateDomains(url.host)
        val matched = mutableListOf<Cookie>()

        for (domainKey in candidateDomains) {
            val stored = cookieStore[domainKey] ?: continue
            var hasExpired = false
            for (cookie in stored) {
                if (cookie.expiresAt <= now) {
                    hasExpired = true
                } else if (cookie.matches(url)) {
                    matched.add(cookie)
                }
            }
            if (hasExpired) {
                val nonExpired = stored.filter { it.expiresAt > now }
                if (nonExpired.isEmpty()) {
                    cookieStore.remove(domainKey, stored)
                } else {
                    cookieStore.replace(domainKey, stored, nonExpired)
                }
            }
        }
        return matched
    }

    /**
     * Clears stored cookies for [domainSuffix] and any of its subdomains (e.g., "youtube.com").
     */
    fun clearCookiesForDomain(domainSuffix: String) {
        val normalized = normalizeDomain(domainSuffix)
        if (normalized.isBlank()) return
        cookieStore.keys.removeIf { host ->
            val lowerHost = host.lowercase()
            lowerHost == normalized || lowerHost.endsWith(".$normalized")
        }
    }

    /**
     * Clears cookies across all YouTube and Google API domains after bot-check / 429 recovery
     * so stale session or consent cookies cannot keep poisoning subsequent requests.
     */
    fun clearAllYouTubeCookies() {
        clearCookiesForDomain("youtube.com")
        clearCookiesForDomain("googleapis.com")
        clearCookiesForDomain("google.com")
        clearCookiesForDomain("youtu.be")
        clearCookiesForDomain("googlevideo.com")
    }

    internal fun trackedHostCount(): Int = cookieStore.size

    private fun normalizeDomain(domain: String): String =
        domain.trim().lowercase().trimStart('.')

    private fun buildCandidateDomains(host: String): List<String> {
        val normalized = normalizeDomain(host)
        if (normalized.isBlank()) return emptyList()
        val result = mutableListOf(normalized)
        var dotIdx = normalized.indexOf('.')
        while (dotIdx != -1) {
            val parent = normalized.substring(dotIdx + 1)
            if (parent.contains('.')) {
                result.add(parent)
            }
            dotIdx = normalized.indexOf('.', dotIdx + 1)
        }
        return result
    }
}
