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
        val host = url.host

        cookieStore.compute(host) { _, existing ->
            val merged = LinkedHashMap<String, Cookie>()
            existing?.forEach { c ->
                if (c.expiresAt > now) {
                    merged["${c.name}|${c.domain}|${c.path}"] = c
                }
            }
            cookies.forEach { c ->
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
                if (candidate != host) {
                    cookieStore.remove(candidate)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = url.host
        val stored = cookieStore[host] ?: return emptyList()
        val now = clockMs()
        val valid = stored.filter { it.expiresAt > now && it.matches(url) }
        if (valid.size != stored.size) {
            val nonExpired = stored.filter { it.expiresAt > now }
            if (nonExpired.isEmpty()) {
                cookieStore.remove(host, stored)
            } else {
                cookieStore.replace(host, stored, nonExpired)
            }
        }
        return valid
    }

    /**
     * Clears stored cookies for [domainSuffix] and any of its subdomains (e.g., "youtube.com").
     */
    fun clearCookiesForDomain(domainSuffix: String) {
        val normalized = domainSuffix.trim().lowercase().trimStart('.')
        if (normalized.isBlank()) return
        cookieStore.keys.removeIf { host ->
            val lowerHost = host.lowercase()
            lowerHost == normalized || lowerHost.endsWith(".$normalized")
        }
    }

    internal fun trackedHostCount(): Int = cookieStore.size
}
