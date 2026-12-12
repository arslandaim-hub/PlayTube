/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.recommendation

import kotlin.random.Random

/**
 * Implements the epsilon-greedy serendipity engine for content discovery.
 */
object NeuroDiscovery {
    private const val EPSILON = 0.20f // 20% exploration threshold

    /**
     * Determines if the current recommendation slot should explore new topics.
     */
    fun shouldExplore(): Boolean {
        return Random.nextFloat() < EPSILON
    }

    /**
     * Selects adjacent canonical topics to explore based on current high-affinity canonical topics.
     */
    fun getDiscoverySeeds(topTopics: List<String>): List<String> {
        if (topTopics.isEmpty()) {
            return CanonicalTopic.entries.shuffled().take(3).map { it.displayName }
        }
        val topSet = topTopics.map { it.lowercase() }.toSet()
        val explorationSeeds = mutableListOf<String>()
        topTopics.forEach { topic ->
            explorationSeeds.addAll(NeuroTopicCatalog.getAdjacentTopics(topic))
        }
        return explorationSeeds
            .distinct()
            .filterNot { it.lowercase() in topSet }
            .shuffled()
            .take(3)
    }

    /**
     * Returns curated non-keyword discovery query for a canonical topic.
     */
    fun getDiscoveryQueryForTopic(topicName: String): String? {
        val canonical = CanonicalTopic.fromAliasOrName(topicName) ?: return null
        return canonical.discoveryQueries.randomOrNull()
    }

    /**
     * Applies a serendipity boost to candidates that belong to discovery clusters.
     */
    fun applySerendipityBoost(score: Float, isDiscoveryCandidate: Boolean): Float {
        return if (isDiscoveryCandidate) score + 0.35f else score
    }
}
