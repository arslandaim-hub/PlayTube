/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.model

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable

@Keep
@Immutable
data class ChannelPostItem(
    val id: String,
    val authorName: String,
    val authorAvatarUrl: String? = null,
    val authorChannelId: String? = null,
    val publishedTime: String? = null,
    val contentText: String = "",
    val likeCountText: String? = null,
    val replyCountText: String? = null,
    val attachment: ChannelPostAttachment? = null,
    val sharedPost: ChannelPostItem? = null
)

@Keep
@Immutable
data class PostPollChoice(
    val text: String,
    val imageUrl: String? = null,
    val votePercentageText: String? = null,
    val voteRatio: Float? = null,
    val isCorrect: Boolean? = null,
    val explanation: String? = null
)

@Keep
@Immutable
sealed interface ChannelPostAttachment {
    @Keep
    @Immutable
    data class Images(
        val urls: List<String>,
        val aspectRatio: Float = 1f
    ) : ChannelPostAttachment

    @Keep
    @Immutable
    data class Video(
        val video: VideoItem
    ) : ChannelPostAttachment

    @Keep
    @Immutable
    data class Playlist(
        val playlist: PlaylistItem
    ) : ChannelPostAttachment

    @Keep
    @Immutable
    data class Poll(
        val choices: List<PostPollChoice>,
        val totalVotesText: String? = null,
        val isQuiz: Boolean = false
    ) : ChannelPostAttachment
}
