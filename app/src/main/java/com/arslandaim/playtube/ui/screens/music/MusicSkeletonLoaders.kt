/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music

import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arslandaim.playtube.domain.model.music.MusicSearchFilter
import com.arslandaim.playtube.ui.components.rememberSyncShimmerTransition
import com.arslandaim.playtube.ui.components.shimmerEffect

/**
 * Layout-accurate shimmer skeleton for Music Home:
 * 1. Quick picks 4-row paged track columns
 * 2. For you horizontal square track carousel
 * 3. Listen again / Mixed for you collection carousel
 */
@Composable
internal fun MusicHomeSkeleton(
    modifier: Modifier = Modifier
) {
    val shimmer = rememberSyncShimmerTransition()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // 1. Quick Picks 4-row paged skeleton
        Column(modifier = Modifier.fillMaxWidth()) {
            MusicSkeletonShelfHeader(
                titleWidth = 132.dp,
                showTrailingPill = true,
                transition = shimmer
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false
            ) {
                items(2) {
                    Column(
                        modifier = Modifier.width(316.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        repeat(4) { rowIdx ->
                            MusicCompactTrackRowSkeleton(
                                titleFraction = when (rowIdx % 3) {
                                    0 -> 0.78f
                                    1 -> 0.62f
                                    else -> 0.85f
                                },
                                subtitleFraction = when (rowIdx % 2) {
                                    0 -> 0.48f
                                    else -> 0.38f
                                },
                                transition = shimmer
                            )
                        }
                    }
                }
            }
        }

        // 2. For You horizontal square track carousel skeleton
        Column(modifier = Modifier.fillMaxWidth()) {
            MusicSkeletonShelfHeader(
                titleWidth = 96.dp,
                showTrailingPill = true,
                transition = shimmer
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false
            ) {
                items(4) { idx ->
                    MusicSquareTileSkeleton(
                        tileSize = 148.dp,
                        titleFraction = if (idx % 2 == 0) 0.82f else 0.68f,
                        subtitleFraction = if (idx % 2 == 0) 0.54f else 0.46f,
                        transition = shimmer
                    )
                }
            }
        }

        // 3. Curated collections carousel skeleton
        Column(modifier = Modifier.fillMaxWidth()) {
            MusicSkeletonShelfHeader(
                titleWidth = 148.dp,
                showTrailingPill = false,
                transition = shimmer
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                userScrollEnabled = false
            ) {
                items(4) { idx ->
                    MusicSquareTileSkeleton(
                        tileSize = 148.dp,
                        cornerRadius = 10.dp,
                        titleFraction = if (idx % 2 == 0) 0.74f else 0.88f,
                        subtitleFraction = 0.52f,
                        transition = shimmer
                    )
                }
            }
        }
    }
}

/**
 * Layout-accurate shimmer skeleton for Music Explore:
 * 1. Top charts 4-row track shelf
 * 2. New albums & singles carousel
 * 3. Moods & genres 2-column strip grid
 */
@Composable
internal fun MusicExploreSkeleton(
    modifier: Modifier = Modifier
) {
    val shimmer = rememberSyncShimmerTransition()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // 1. New Albums & Singles carousel
        Column(modifier = Modifier.fillMaxWidth()) {
            MusicSkeletonShelfHeader(
                titleWidth = 168.dp,
                showTrailingPill = false,
                transition = shimmer
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                userScrollEnabled = false
            ) {
                items(4) { idx ->
                    MusicSquareTileSkeleton(
                        tileSize = 148.dp,
                        cornerRadius = 10.dp,
                        titleFraction = if (idx % 2 == 0) 0.80f else 0.66f,
                        subtitleFraction = 0.50f,
                        transition = shimmer
                    )
                }
            }
        }

        // 2. Top Songs / Charts 4-row paged track column
        Column(modifier = Modifier.fillMaxWidth()) {
            MusicSkeletonShelfHeader(
                titleWidth = 124.dp,
                showTrailingPill = true,
                transition = shimmer
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false
            ) {
                items(2) {
                    Column(
                        modifier = Modifier.width(316.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        repeat(4) { rowIdx ->
                            MusicCompactTrackRowSkeleton(
                                titleFraction = if (rowIdx % 2 == 0) 0.76f else 0.64f,
                                subtitleFraction = 0.44f,
                                transition = shimmer
                            )
                        }
                    }
                }
            }
        }

        // 3. Moods & Genres 2-column strip placeholders
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(152.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .shimmerEffect(shimmer)
            )
            Spacer(modifier = Modifier.height(12.dp))
            repeat(4) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .shimmerEffect(shimmer)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .shimmerEffect(shimmer)
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicSkeletonShelfHeader(
    titleWidth: Dp,
    showTrailingPill: Boolean,
    transition: InfiniteTransition
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(titleWidth)
                .height(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .shimmerEffect(transition)
        )
        if (showTrailingPill) {
            Box(
                modifier = Modifier
                    .width(64.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(50))
                    .shimmerEffect(transition)
            )
        }
    }
}

@Composable
private fun MusicCompactTrackRowSkeleton(
    titleFraction: Float,
    subtitleFraction: Float,
    transition: InfiniteTransition
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(6.dp))
                .shimmerEffect(transition)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(titleFraction)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(transition)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(subtitleFraction)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(transition)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .shimmerEffect(transition)
        )
    }
}

@Composable
private fun MusicSquareTileSkeleton(
    tileSize: Dp,
    titleFraction: Float,
    subtitleFraction: Float,
    transition: InfiniteTransition,
    cornerRadius: Dp = 8.dp
) {
    Column(modifier = Modifier.width(tileSize)) {
        Box(
            modifier = Modifier
                .size(tileSize)
                .clip(RoundedCornerShape(cornerRadius))
                .shimmerEffect(transition)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(titleFraction)
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmerEffect(transition)
        )
        Spacer(modifier = Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(subtitleFraction)
                .height(12.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmerEffect(transition)
        )
    }
}

/**
 * Filter-aware shimmer skeleton for Music Search.
 * Adapts its structure 1:1 to the active [MusicSearchFilter]:
 * - [MusicSearchFilter.ALL]: Top Result hero card + vertical Songs list + horizontal Collections row.
 * - [MusicSearchFilter.ALBUMS] / [MusicSearchFilter.PLAYLISTS]: Vertical square-art collection rows.
 * - [MusicSearchFilter.ARTISTS]: Vertical circular-avatar artist rows.
 * - [MusicSearchFilter.VIDEOS]: Vertical 16:9 widescreen thumbnail video rows.
 */
@Composable
internal fun MusicSearchSkeleton(
    filter: MusicSearchFilter,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberSyncShimmerTransition()

    when (filter) {
        MusicSearchFilter.ALL, MusicSearchFilter.SONGS -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Top Result hero card placeholder
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Box(
                        modifier = Modifier
                            .width(92.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .shimmerEffect(shimmer)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .shimmerEffect(shimmer)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.72f)
                                            .height(16.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .shimmerEffect(shimmer)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.45f)
                                            .height(13.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .shimmerEffect(shimmer)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(50))
                                        .shimmerEffect(shimmer)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(50))
                                        .shimmerEffect(shimmer)
                                )
                            }
                        }
                    }
                }

                // Songs section placeholder
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .width(74.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .shimmerEffect(shimmer)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        repeat(4) { idx ->
                            MusicCompactTrackRowSkeleton(
                                titleFraction = when (idx % 3) {
                                    0 -> 0.78f
                                    1 -> 0.62f
                                    else -> 0.84f
                                },
                                subtitleFraction = if ((idx % 2) == 0) 0.46f else 0.38f,
                                transition = shimmer
                            )
                        }
                    }
                }

                // Albums, artists & playlists carousel placeholder
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .width(184.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .shimmerEffect(shimmer)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        userScrollEnabled = false
                    ) {
                        items(4) { idx ->
                            MusicSquareTileSkeleton(
                                tileSize = 148.dp,
                                cornerRadius = 10.dp,
                                titleFraction = if ((idx % 2) == 0) 0.76f else 0.64f,
                                subtitleFraction = 0.48f,
                                transition = shimmer
                            )
                        }
                    }
                }
            }
        }

        MusicSearchFilter.ALBUMS, MusicSearchFilter.PLAYLISTS -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                repeat(8) { idx ->
                    MusicSearchCollectionRowSkeleton(
                        isCircle = false,
                        titleFraction = when (idx % 3) {
                            0 -> 0.74f
                            1 -> 0.58f
                            else -> 0.82f
                        },
                        subtitleFraction = if ((idx % 2) == 0) 0.46f else 0.36f,
                        transition = shimmer
                    )
                }
            }
        }

        MusicSearchFilter.ARTISTS -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                repeat(8) { idx ->
                    MusicSearchCollectionRowSkeleton(
                        isCircle = true,
                        titleFraction = when (idx % 3) {
                            0 -> 0.52f
                            1 -> 0.64f
                            else -> 0.44f
                        },
                        subtitleFraction = if ((idx % 2) == 0) 0.34f else 0.28f,
                        transition = shimmer
                    )
                }
            }
        }

        MusicSearchFilter.VIDEOS -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                repeat(7) { idx ->
                    MusicSearchVideoRowSkeleton(
                        titleFraction = when (idx % 3) {
                            0 -> 0.82f
                            1 -> 0.68f
                            else -> 0.76f
                        },
                        subtitleFraction = if ((idx % 2) == 0) 0.50f else 0.40f,
                        transition = shimmer
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicSearchCollectionRowSkeleton(
    isCircle: Boolean,
    titleFraction: Float,
    subtitleFraction: Float,
    transition: InfiniteTransition
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(if (isCircle) CircleShape else RoundedCornerShape(8.dp))
                .shimmerEffect(transition)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(titleFraction)
                    .height(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(transition)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(subtitleFraction)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(transition)
            )
        }
    }
}

@Composable
private fun MusicSearchVideoRowSkeleton(
    titleFraction: Float,
    subtitleFraction: Float,
    transition: InfiniteTransition
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(96.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(6.dp))
                .shimmerEffect(transition)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(titleFraction)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(transition)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(subtitleFraction)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(transition)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .shimmerEffect(transition)
        )
    }
}
