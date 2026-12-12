/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.recommendation

import kotlin.math.ln
import kotlin.math.pow

/**
 * Implements candidate ranking using Flow's composite scoring formula.
 */
object NeuroScoring {

    /**
     * Score = (CosineSimilarity * AffinityWeight) + (FreshnessScore * TimeWeight) - FatiguePenalty
     */
    fun calculateScore(
        candidateVector: Map<String, Float>,
        userProfile: Map<String, Float>,
        uploadTimestamp: Long,
        channelId: String,
        recentChannelCounts: Map<String, Int>,
        isSubscription: Boolean,
        hourOfDay: Int = -1,
        isWeekend: Boolean = false
    ): Float {
        // 1. Vector Affinity
        val affinity = NeuroVectorMath.cosineSimilarity(candidateVector, userProfile)
        var affinityWeight = if (isSubscription) 1.2f else 1.0f

        // Phase 2: Time-of-Day Contextual weighting
        if (hourOfDay != -1) {
            val isMorning = hourOfDay in 6..11
            val isNight = hourOfDay in 22..23 || hourOfDay in 0..4
            
            // Adjust weights based on temporal affinity (Music/Relaxing more at night, etc)
            if (isNight && candidateVector.containsKey("relax")) affinityWeight += 0.2f
            if (isMorning && candidateVector.containsKey("music")) affinityWeight += 0.15f
            if (isWeekend) affinityWeight += 0.1f
        }

        // 2. Freshness Score (Exponential Decay)
        // Freshness drops by half every 7 days
        val ageDays = (System.currentTimeMillis() - uploadTimestamp).toFloat() / (1000 * 60 * 60 * 24)
        val freshness = 0.5f.pow(ageDays / 7f).coerceIn(0.1f, 1.0f)
        val timeWeight = 0.3f

        // 3. Fatigue Penalty (Logarithmic decay for channel saturation)
        val occurrences = recentChannelCounts[channelId] ?: 0
        val fatiguePenalty = if (occurrences > 0) {
            0.1f * ln(occurrences.toFloat() + 1f)
        } else 0f

        return (affinity * affinityWeight) + (freshness * timeWeight) - fatiguePenalty
    }

    /**
     * Calculates learning rate based on watch duration.
     */
    fun calculateLearningRate(watchRatio: Float): Float {
        return when {
            watchRatio < 0.1f -> 0.98f // Very slow learning for skips
            watchRatio > 0.8f -> 0.80f // Faster learning for complete watches
            else -> 0.85f // Default base alpha
        }
    }

    /**
     * Behavioral multi-signal ranker (v2) that ranks candidates without raw keyword matching:
     * - Co-watch graph consensus (number & strength of watched/liked seeds pointing to this video)
     * - Creator behavioral affinity (completion-weighted channel score + subscription - dismissals)
     * - Canonical topic alignment (closed taxonomy, normalized against user's topic profile)
     * - Freshness decay & duration fit
     * - Channel saturation fatigue penalty
     */
    fun calculateBehavioralScore(
        graphSeedCount: Int,
        graphTotalWeight: Float,
        graphLatestTimestamp: Long,
        channelAffinityScore: Float,
        channelDismissCount: Int,
        isSubscription: Boolean,
        canonicalTopicAffinity: Float,
        uploadTimestamp: Long,
        candidateDurationSec: Long,
        preferredDurationSec: Long?,
        recentChannelWatchCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Float {
        val dayMs = 24f * 60f * 60f * 1000f

        // 1. Co-Watch Graph Consensus (strongest non-keyword collaborative-filtering signal)
        val graphScore = if (graphSeedCount > 0) {
            val edgeAgeDays = ((nowMs - graphLatestTimestamp).coerceAtLeast(0L) / dayMs)
            val edgeRecency = 0.5f.pow(edgeAgeDays / 10f).coerceIn(0.25f, 1.0f)
            val consensusMultiplier = 1f + ln(graphSeedCount.toFloat()) * 1.15f
            val avgWeight = (graphTotalWeight / graphSeedCount).coerceIn(0.4f, 2.5f)
            (1.35f * consensusMultiplier * avgWeight * edgeRecency).coerceAtMost(4.5f)
        } else {
            0f
        }

        // 2. Creator Behavioral Affinity + Subscription signal
        val normalizedCreatorAffinity = if (channelAffinityScore > 0f) {
            (ln(1f + channelAffinityScore) * 0.65f).coerceAtMost(2.2f)
        } else {
            (channelAffinityScore * 0.35f).coerceAtLeast(-2.5f)
        }
        val subscriptionBonus = if (isSubscription) 0.95f else 0f
        val dismissPenalty = channelDismissCount * 0.85f

        // 3. Canonical Topic Alignment (normalized [0, 1] -> [0, 1.4])
        val topicScore = canonicalTopicAffinity.coerceIn(0f, 1f) * 1.4f

        // 4. Freshness Score (half-life = 10 days)
        val uploadAgeDays = ((nowMs - uploadTimestamp).coerceAtLeast(0L) / dayMs)
        val freshnessScore = 0.5f.pow(uploadAgeDays / 10f).coerceIn(0.1f, 1.0f) * 0.85f

        // 5. Mild Duration Fit (favors video lengths close to user's typical watch duration)
        val durationFitBonus = if (preferredDurationSec != null && preferredDurationSec > 60L && candidateDurationSec > 60L) {
            val ratio = candidateDurationSec.toFloat() / preferredDurationSec.toFloat()
            when {
                ratio in 0.45f..2.2f -> 0.25f
                ratio in 0.25f..3.5f -> 0.10f
                else -> 0f
            }
        } else {
            0f
        }

        // 6. Channel Fatigue Penalty (prevents the feed from collapsing into one creator)
        val fatiguePenalty = if (recentChannelWatchCount > 2) {
            0.12f * ln((recentChannelWatchCount - 1).toFloat())
        } else {
            0f
        }

        return graphScore +
            normalizedCreatorAffinity +
            subscriptionBonus +
            topicScore +
            freshnessScore +
            durationFitBonus -
            dismissPenalty -
            fatiguePenalty
    }
}
