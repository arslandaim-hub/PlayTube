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
data class ChannelDetails(
    val id: String,
    val name: String,
    val description: String?,
    val bannerUrl: String?,
    val avatarUrl: String?,
    val subscriberCount: Long?,
    val videos: List<VideoItem>,
    val nextVideosPage: Page? = null,
    val playlists: List<PlaylistItem> = emptyList(),
    val nextPlaylistsPage: Page? = null
)

@Keep
@Immutable
data class ChannelInfoBasic(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val subscriberCount: Long?
)
