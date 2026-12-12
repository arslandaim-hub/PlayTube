/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.data.local.RelatedGraphEntity
import com.arslandaim.playtube.domain.model.VideoItem
import com.arslandaim.playtube.domain.recommendation.CanonicalTopic
import com.arslandaim.playtube.domain.recommendation.NeuroScoring
import com.arslandaim.playtube.domain.recommendation.TopicClassifier
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.utils.VideoUtils
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Structured behavioral engagement payload captured when the user watches or favorites a video.
 */
data class VideoEngagementSignal(
    val videoId: String,
    val title: String,
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val description: String? = null,
    val uploaderName: String = "",
    val uploaderUrl: String? = null,
    val uploaderThumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val watchRatio: Float? = null,
    val relatedVideos: List<VideoItem> = emptyList(),
    val isFavoriteBoost: Boolean = false
)

class UpdateUserInterestsUseCase @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val preferencesManager: PreferencesManager
) {
    companion object {
        private const val MAX_GRAPH_EDGES_PER_VIDEO = 15
    }

    /**
     * Records a full behavioral engagement signal (watch completion or favorite):
     * 1. Classifies the video into closed [CanonicalTopic] entries (NEVER raw title words).
     * 2. Updates creator behavioral affinity in `channel_affinity`.
     * 3. Persists top non-Short `relatedVideos` into the local co-watch graph (`related_graph_edges`).
     */
    suspend fun recordVideoEngagement(signal: VideoEngagementSignal) {
        if (preferencesManager.isRecommendationsPaused.first() ||
            preferencesManager.isIncognitoMode.first()
        ) {
            return
        }

        libraryRepository.normalizeLegacyInterestsIfNeeded()

        val effectiveRatio = signal.watchRatio?.coerceIn(0f, 1f)
        val learningMultiplier = when {
            signal.isFavoriteBoost -> 1.8f
            effectiveRatio != null -> {
                val alpha = NeuroScoring.calculateLearningRate(effectiveRatio)
                ((1f - alpha) * 4.0f).coerceIn(0.15f, 1.25f)
            }
            else -> 0.6f
        }

        // 1. Canonical topic classification using structured YouTube category + tags + bounded title cues
        val classifiedTopics = TopicClassifier.classifyVideo(
            category = signal.category,
            tags = signal.tags,
            title = signal.title,
            description = signal.description,
            maxTopics = 2
        )
        classifiedTopics.forEach { (topic, confidence) ->
            libraryRepository.updateInterest(topic.displayName, learningMultiplier * confidence)
        }

        val dominantTopic = classifiedTopics.firstOrNull()?.first?.displayName

        // 2. Creator behavioral affinity
        if (signal.uploaderName.isNotBlank()) {
            val channelDelta = when {
                signal.isFavoriteBoost -> 2.5f
                effectiveRatio != null -> (0.5f + effectiveRatio * 1.5f)
                else -> 0.8f
            }
            libraryRepository.recordChannelEngagement(
                channelId = signal.uploaderUrl,
                channelName = signal.uploaderName,
                thumbnailUrl = signal.uploaderThumbnailUrl,
                affinityDelta = channelDelta,
                completionRatio = if (signal.isFavoriteBoost) null else effectiveRatio,
                dominantTopic = dominantTopic
            )
        }

        // 3. Local co-watch collaborative-filtering graph (zero extra network calls on Home startup)
        if (signal.videoId.isNotBlank() && signal.relatedVideos.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val edgeWeight = when {
                signal.isFavoriteBoost -> 2.2f
                effectiveRatio != null -> (0.7f + effectiveRatio * 1.1f).coerceIn(0.6f, 2.0f)
                else -> 1.0f
            }
            val edges = signal.relatedVideos
                .asSequence()
                .filter { candidate ->
                    candidate.id.isNotBlank() &&
                        candidate.id != signal.videoId &&
                        !VideoUtils.isShort(candidate)
                }
                .distinctBy { it.id }
                .take(MAX_GRAPH_EDGES_PER_VIDEO)
                .map { candidate ->
                    val candidateTopic = TopicClassifier.classifyVideo(
                        title = candidate.title,
                        maxTopics = 1
                    ).firstOrNull()?.first?.displayName ?: dominantTopic
                    RelatedGraphEntity(
                        edgeKey = "${signal.videoId}_${candidate.id}",
                        sourceVideoId = signal.videoId,
                        candidateVideoId = candidate.id,
                        title = candidate.title,
                        thumbnailUrl = candidate.thumbnailUrl,
                        uploaderName = candidate.uploaderName,
                        uploaderUrl = candidate.uploaderUrl,
                        uploaderThumbnailUrl = candidate.uploaderThumbnailUrl,
                        viewCount = candidate.viewCount,
                        uploadDate = candidate.uploadDate,
                        duration = candidate.duration,
                        inferredTopic = candidateTopic,
                        edgeWeight = edgeWeight,
                        timestamp = now
                    )
                }
                .toList()

            if (edges.isNotEmpty()) {
                libraryRepository.saveRelatedGraphEdges(edges)
            }
        }

        // Gentle periodic decay so older taste shifts naturally fade over time
        if (!signal.isFavoriteBoost && System.currentTimeMillis() % 40L == 0L) {
            libraryRepository.applyInterestDecay(0.96f)
        }
    }

    /**
     * Explicit topic selection / legacy text entry point (e.g. Onboarding chips).
     * Strictly maps [text] to a closed [CanonicalTopic] — never writes raw keywords.
     */
    suspend operator fun invoke(text: String, baseWeight: Float = 1.0f, watchRatio: Float? = null) {
        if (preferencesManager.isRecommendationsPaused.first() ||
            preferencesManager.isIncognitoMode.first()
        ) {
            return
        }

        val alpha = NeuroScoring.calculateLearningRate(watchRatio ?: 0.5f)
        val learningRate = 1f - alpha
        val finalWeight = baseWeight * learningRate

        val direct = CanonicalTopic.fromAliasOrName(text)
        if (direct != null) {
            libraryRepository.updateInterest(direct.displayName, finalWeight * 1.5f)
            return
        }

        val classified = TopicClassifier.classifyVideo(title = text, maxTopics = 2)
        classified.forEach { (topic, confidence) ->
            libraryRepository.updateInterest(topic.displayName, finalWeight * 1.5f * confidence)
        }

        if (System.currentTimeMillis() % 50L == 0L) {
            libraryRepository.applyInterestDecay(0.95f)
        }
    }

    suspend fun addExplicitTopic(topic: CanonicalTopic, weight: Float = 8.0f) {
        libraryRepository.normalizeLegacyInterestsIfNeeded()
        libraryRepository.setInterestWeight(topic.displayName, weight)
    }

    suspend fun removeTopic(topicName: String) {
        libraryRepository.removeInterest(topicName)
    }
}
