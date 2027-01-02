/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import androidx.annotation.Keep

@Keep
@Immutable
@Serializable
data class SponsorSegment(
    val category: String,
    val segment: List<Float>, // [start, end]
    val UUID: String
) {
    val startMs: Long get() = (segment.getOrNull(0) ?: 0f).times(1000).toLong()
    val endMs: Long get() = (segment.getOrNull(1) ?: 0f).times(1000).toLong()

    fun displayLabel(): String = when (category.lowercase()) {
        "sponsor" -> "Sponsored"
        "selfpromo" -> "Self-Promo"
        "intro" -> "Intro"
        "outro" -> "Outro"
        "interaction" -> "Interaction"
        "music_offtopic" -> "Off-Topic Music"
        "preview" -> "Preview"
        "filler" -> "Filler"
        else -> category.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

enum class SponsorBlockMode {
    DISABLED,
    SKIP,
    FLAG_ONLY
}

fun resolveSponsorBlockMode(
    skipEnabled: Boolean,
    flagOnlyEnabled: Boolean
): SponsorBlockMode = when {
    flagOnlyEnabled -> SponsorBlockMode.FLAG_ONLY
    skipEnabled -> SponsorBlockMode.SKIP
    else -> SponsorBlockMode.DISABLED
}
