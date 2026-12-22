/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import com.arslandaim.playtube.domain.model.VideoItem

/**
 * High-precision opt-in detector for identifying explicitly AI-generated / synthetic slop videos
 * and channels without hiding legitimate tech tutorials, coding videos, or AI news/reviews.
 */
object AiContentDetector {

    private val AI_TITLE_REGEX = Regex(
        "(?i)\\b(" +
            "ai\\s+generated|a\\.i\\.\\s+generated|ai-generated|a\\.i\\.-generated|" +
            "generated\\s+by\\s+ai|generated\\s+with\\s+ai|" +
            "created\\s+with\\s+ai|created\\s+by\\s+ai|" +
            "made\\s+by\\s+ai|made\\s+with\\s+ai|" +
            "ai\\s+created|ai-created|" +
            "ai\\s+cover|a\\.i\\.\\s+cover|ai\\s+voice\\s+cover|" +
            "ai\\s+song|a\\.i\\.\\s+song|ai\\s+music|a\\.i\\.\\s+music|" +
            "ai\\s+voiceover|a\\.i\\.\\s+voiceover|" +
            "ai\\s+slop|ai-slop" +
            ")\\b|" +
            "(?i)#(aigenerated|aigeneratedcontent|aicover|aimusic|aishorts|aislop|madewithai|sunoai|udioai)\\b"
    )

    private val AI_CHANNEL_REGEX = Regex(
        "(?i)\\b(" +
            "ai\\s+generated|a\\.i\\.\\s+generated|ai-generated|" +
            "ai\\s+covers?|a\\.i\\.\\s+covers?|" +
            "ai\\s+music|ai\\s+songs?|" +
            "ai\\s+stories|ai\\s+shorts|" +
            "ai\\s+voiceovers?|ai\\s+slop" +
            ")\\b"
    )

    fun isAiContent(video: VideoItem): Boolean {
        return isAiTitle(video.title) || isAiChannel(video.uploaderName)
    }

    fun isAiTitle(title: String): Boolean {
        return AI_TITLE_REGEX.containsMatchIn(title)
    }

    fun isAiChannel(uploaderName: String): Boolean {
        return AI_CHANNEL_REGEX.containsMatchIn(uploaderName)
    }
}
