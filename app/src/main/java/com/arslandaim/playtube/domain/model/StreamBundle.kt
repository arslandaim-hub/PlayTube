/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.model

import androidx.compose.runtime.Immutable
import org.schabi.newpipe.extractor.Page
import androidx.annotation.Keep

@Keep
@Immutable
data class StreamBundle(
    val videoStreams: List<StreamItem>,
    val audioStreams: List<StreamItem>,
    val title: String,
    val uploaderName: String,
    val uploaderUrl: String?,
    val uploaderThumbnailUrl: String?,
    val uploaderSubscriberCount: Long? = null,
    val description: String?,
    val viewCount: Long,
    val likeCount: Long = -1L,
    val uploadDate: String?,
    val thumbnailUrl: String?,
    val isLive: Boolean = false,
    val isUpcoming: Boolean = false,
    val scheduledStartTime: String? = null,
    val relatedVideos: List<VideoItem> = emptyList(),
    val nextRelatedVideosPage: Page? = null,
    val bestAudioStreamUrl: String? = null,
    val lowBitrateAudioStreamUrl: String? = null,
    val subtitles: List<SubtitleItem> = emptyList(),
    val clientUserAgent: String? = null,
    val extractedAt: Long = System.currentTimeMillis(),
    val durationMs: Long = 0L,
    val dashVideoStreams: List<StreamItem> = emptyList(),
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val isMetadataEnriched: Boolean = true
) {
    fun isExpired(): Boolean {
        // YouTube stream URLs typically expire in 6 hours. We use 5.5 hours to be safe.
        val expiryTimeMs = 5.5 * 60 * 60 * 1000
        return System.currentTimeMillis() - extractedAt > expiryTimeMs
    }

    /**
     * Merges full `/next` metadata (related videos, channel avatar, subscriber count, likes,
     * subtitles, tags, chapters/description) into a fast-started `/player`-only bundle while
     * preserving the actively playing stream URLs and client User-Agent so ExoPlayer never resets.
     */
    fun mergeEnrichedMetadata(enriched: StreamBundle): StreamBundle {
        return copy(
            title = enriched.title.takeIf { it.isNotBlank() && it != "Unknown" } ?: title,
            uploaderName = enriched.uploaderName.takeIf { it.isNotBlank() && it != "Unknown" } ?: uploaderName,
            uploaderUrl = enriched.uploaderUrl ?: uploaderUrl,
            uploaderThumbnailUrl = enriched.uploaderThumbnailUrl ?: uploaderThumbnailUrl,
            uploaderSubscriberCount = enriched.uploaderSubscriberCount ?: uploaderSubscriberCount,
            description = enriched.description?.takeIf { it.isNotBlank() } ?: description,
            viewCount = if (enriched.viewCount >= 0L) enriched.viewCount else viewCount,
            likeCount = if (enriched.likeCount >= 0L) enriched.likeCount else likeCount,
            uploadDate = enriched.uploadDate ?: uploadDate,
            thumbnailUrl = enriched.thumbnailUrl ?: thumbnailUrl,
            relatedVideos = enriched.relatedVideos.ifEmpty { relatedVideos },
            nextRelatedVideosPage = enriched.nextRelatedVideosPage ?: nextRelatedVideosPage,
            subtitles = enriched.subtitles.ifEmpty { subtitles },
            durationMs = if (durationMs > 0L) durationMs else enriched.durationMs,
            category = enriched.category ?: category,
            tags = enriched.tags.ifEmpty { tags },
            isMetadataEnriched = true
        )
    }
}
