/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.model

import androidx.compose.runtime.Immutable

/**
 * Enriched per-Short metadata resolved asynchronously from StreamBundle.
 * Kept in a map keyed by videoId so prefetching n+2 never recomposes page n.
 */
@Immutable
data class ShortMetadata(
    val videoId: String,
    val title: String = "",
    val uploaderName: String = "",
    val uploaderUrl: String? = null,
    val uploaderThumbnailUrl: String? = null,
    val uploaderSubscriberCount: Long? = null,
    val description: String? = null,
    val viewCount: Long = -1L,
    val likeCount: Long = -1L,
    val uploadDate: String? = null,
    val isStreamReady: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)
