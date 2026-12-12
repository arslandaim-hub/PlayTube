/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.recommendation

/**
 * Bridge over [CanonicalTopic] for hierarchical topic lookups and serendipitous graph traversal.
 */
object NeuroTopicCatalog {
    data class TopicNode(
        val name: String,
        val keywords: List<String>,
        val children: List<TopicNode> = emptyList(),
        val relatedTopics: List<String> = emptyList()
    )

    val TOPICS: List<TopicNode> = CanonicalTopic.entries.map { topic ->
        TopicNode(
            name = topic.displayName,
            keywords = (topic.strongSignals + topic.mediumSignals).toList(),
            relatedTopics = topic.adjacentTopicNames
        )
    }

    /**
     * Finds the most relevant canonical topic domain for a set of tokenized words.
     */
    fun findPrimaryTopic(tokens: Set<String>): String? {
        if (tokens.isEmpty()) return null
        return TopicClassifier.classifyVideo(
            title = tokens.joinToString(" "),
            maxTopics = 1
        ).firstOrNull()?.first?.displayName
    }

    /**
     * Returns adjacent canonical topics in the topic graph to enable serendipitous discovery.
     */
    fun getAdjacentTopics(topicName: String): List<String> {
        val canonical = CanonicalTopic.fromAliasOrName(topicName)
        return canonical?.adjacentTopicNames
            ?: CanonicalTopic.entries.shuffled().take(2).map { it.displayName }
    }
}
