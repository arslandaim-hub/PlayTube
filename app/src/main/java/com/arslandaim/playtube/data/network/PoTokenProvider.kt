/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PoTokenProvider @Inject constructor() {
    companion object {
        private const val MAX_CACHE_ENTRIES = 16
    }

    private val tokenCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var visitorData: String? = null

    /**
     * Returns a stable VisitorData ID for the session, or empty if not set.
     */
    fun getVisitorData(): String {
        return visitorData ?: ""
    }

    fun setVisitorData(data: String) {
        visitorData = data
    }

    /**
     * Generates a Proof of Origin (PoToken) to legitimize streaming sessions.
     * Uses a cached token for the same sessionId to ensure session stability.
     */
    fun generatePoToken(sessionId: String? = null): String {
        if (sessionId != null) {
            tokenCache[sessionId]?.let { return it }
        }
        return ""
    }

    fun setPoToken(sessionId: String, token: String) {
        if (tokenCache.size >= MAX_CACHE_ENTRIES && !tokenCache.containsKey(sessionId)) {
            tokenCache.keys.firstOrNull()?.let { tokenCache.remove(it) }
        }
        tokenCache[sessionId] = token
    }
}
