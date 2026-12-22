/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

object Constants {
    const val DOWNLOAD_CHANNEL_ID = "download_channel"
    const val PLAYBACK_CHANNEL_ID = "playback_channel"
    const val UPDATE_CHANNEL_ID = "app_update_channel"
    const val SUBSCRIPTION_NOTIFICATION_CHANNEL_ID = "subscription_videos_channel"

    const val EXTRA_OPEN_UPDATE_DIALOG = "com.arslandaim.playtube.EXTRA_OPEN_UPDATE_DIALOG"
    const val EXTRA_NOTIFICATION_VIDEO_ID = "com.arslandaim.playtube.EXTRA_NOTIFICATION_VIDEO_ID"
    const val EXTRA_NOTIFICATION_VIDEO_TITLE = "com.arslandaim.playtube.EXTRA_NOTIFICATION_VIDEO_TITLE"
    const val EXTRA_NOTIFICATION_VIDEO_THUMBNAIL = "com.arslandaim.playtube.EXTRA_NOTIFICATION_VIDEO_THUMBNAIL"
    const val EXTRA_NOTIFICATION_VIDEO_UPLOADER = "com.arslandaim.playtube.EXTRA_NOTIFICATION_VIDEO_UPLOADER"
    const val EXTRA_NOTIFICATION_VIDEO_UPLOADER_URL = "com.arslandaim.playtube.EXTRA_NOTIFICATION_VIDEO_UPLOADER_URL"
    const val EXTRA_NOTIFICATION_IS_SHORT = "com.arslandaim.playtube.EXTRA_NOTIFICATION_IS_SHORT"
    
    const val VIDEO_CACHE_SIZE = 200L * 1024L * 1024L // 200MB
    const val STREAM_CACHE_SIZE = 50
    
    fun calculateGridColumns(screenWidthDp: Int): Int {
        return when {
            screenWidthDp >= 1200 -> 4
            screenWidthDp >= 900 -> 3
            screenWidthDp >= 600 -> 2
            else -> 1
        }
    }

    const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36"
    const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
    const val VISIONOS_USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"

    private val IOS_CLIENT_PARAM_REGEX = Regex("[?&/]c[=/](ios|visionos)(?:[&/]|$)")
    private val WEB_CLIENT_PARAM_REGEX = Regex("[?&/]c[=/](web(?:_[^&/]*)?|mweb)(?:[&/]|$)")
    private val ANDROID_CLIENT_PARAM_REGEX = Regex("[?&/]c[=/]android(?:_[^&/]*)?(?:[&/]|$)")

    /**
     * Resolves a client-aligned User-Agent for googlevideo CDN stream URLs so the HTTP header
     * matches the InnerTube client that generated the signed URL (`c=WEB`, `c=IOS`, `c=VISIONOS`, etc.).
     */
    fun resolveStreamUserAgent(url: String, fallback: String = DESKTOP_USER_AGENT): String {
        val lower = url.lowercase()
        return when {
            IOS_CLIENT_PARAM_REGEX.containsMatchIn(lower) -> VISIONOS_USER_AGENT
            WEB_CLIENT_PARAM_REGEX.containsMatchIn(lower) -> DESKTOP_USER_AGENT
            ANDROID_CLIENT_PARAM_REGEX.containsMatchIn(lower) -> DEFAULT_USER_AGENT
            else -> fallback
        }
    }

    object QualityThresholds {
        const val P144 = 0L
        const val P360 = 500_000L
        const val P480 = 1_000_000L
        const val P720 = 2_500_000L
        const val P1080 = 5_000_000L
        const val P1440 = 10_000_000L
        const val P2160 = 20_000_000L
    }

    object YouTube {
        const val BASE_URL = "https://www.youtube.com"
        const val VIDEO_URL_PREFIX = "https://www.youtube.com/watch?v="
        const val CHANNEL_URL_PREFIX = "https://www.youtube.com/channel/"
        const val TRENDING_URL = "https://www.youtube.com/feed/trending"
        
        val SEARCH_FILTERS = listOf("all")
        val SEARCH_FILTERS_UPLOAD_DATE = listOf("videos")
        
        // Matches NewPipeExtractor's accepted GDPR consent token (YoutubeParsingHelper.setConsentAccepted(true))
        const val CONSENT_COOKIE = "SOCS=CAISAiAD"
    }
}
