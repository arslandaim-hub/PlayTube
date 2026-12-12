/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.BlacklistType
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.recommendation.TopicClassifier
import com.arslandaim.playtube.domain.repository.LibraryRepository
import javax.inject.Inject

class MarkNotInterestedUseCase @Inject constructor(
    private val libraryRepository: LibraryRepository
) {
    /**
     * Marks a video as "Not Interested":
     * 1. Blacklists the video ID.
     * 2. Removes cached co-watch graph edges for this video.
     * 3. Applies negative creator affinity in `channel_affinity`.
     * 4. Gently reduces the weight of the video's canonical topic (never raw title words).
     */
    suspend operator fun invoke(video: VideoItem) {
        // 1. Blacklist the video
        libraryRepository.addToBlacklist(video.id, BlacklistType.VIDEO)

        // 2. Purge any cached co-watch edges pointing to this video
        libraryRepository.removeRelatedEdgesForVideo(video.id)

        // 3. Penalize creator affinity so repeated dismissals suppress the channel
        if (video.uploaderName.isNotBlank()) {
            libraryRepository.recordChannelDismissal(
                channelId = video.uploaderUrl,
                channelName = video.uploaderName,
                penalty = 2.0f
            )
        }

        // 4. Gently nudge down the canonical topic without nuking unrelated topics
        val topics = TopicClassifier.classifyVideo(title = video.title, maxTopics = 1)
        topics.forEach { (topic, _) ->
            libraryRepository.updateInterest(topic.displayName, -1.2f)
        }

        libraryRepository.applyInterestDecay(1.0f)
    }
}
