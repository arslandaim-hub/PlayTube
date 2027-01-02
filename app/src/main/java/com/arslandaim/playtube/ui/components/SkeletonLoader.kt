/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.arslandaim.playtube.domain.model.SearchTypeFilter
import com.arslandaim.playtube.ui.theme.ButtonShape

/**
 * Shared infinite transition for all shimmer effects to ensure synchronization
 * and reduce CPU overhead from multiple independent animation timers.
 */
@Composable
fun rememberSyncShimmerTransition(): InfiniteTransition {
    return rememberInfiniteTransition(label = "shimmerSync")
}

fun Modifier.shimmerEffect(
    transition: InfiniteTransition? = null
): Modifier = composed {
    // Use provided transition or fallback to a local one
    val actualTransition = transition ?: rememberInfiniteTransition(label = "shimmerLocal")
    
    val progress by actualTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing)
        ),
        label = "shimmerTranslate"
    )

    val shimmerColors = listOf(
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
    )

    this.drawBehind {
        val width = this.size.width
        val height = this.size.height
        
        // Calculate offset based on progress: from -2*width to 2*width
        val startOffsetX = (progress * 4 * width) - (2 * width)
        
        drawRect(
            brush = Brush.linearGradient(
                colors = shimmerColors,
                start = Offset(startOffsetX, 0f),
                end = Offset(startOffsetX + width, height)
            )
        )
    }
}

@Composable
fun VideoCardSkeleton(transition: InfiniteTransition? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 8.dp)
    ) {
        // Thumbnail placeholder (matches VideoItemRow 16:9, 14.dp corners)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .shimmerEffect(transition)
        )
        
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Avatar placeholder (matches VideoItemRow 40.dp CircleShape)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .shimmerEffect(transition)
            )
            
            Spacer(modifier = Modifier.width(14.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        // Title line 1 (matches VideoItemRow titleMedium, 22.sp lineHeight)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.95f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .shimmerEffect(transition)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        // Title line 2
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.68f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .shimmerEffect(transition)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Trailing overflow menu slot (matches 24.dp MoreVert button)
                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 4.dp, height = 18.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .shimmerEffect(transition)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Metadata placeholder (Channel • Views • Date)
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(13.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(transition)
                )
            }
        }
    }
}

@Composable
fun VideoListSkeleton() {
    val transition = rememberSyncShimmerTransition()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        items(5) {
            VideoCardSkeleton(transition)
        }
    }
}

@Composable
fun ActionTabsSkeleton(
    modifier: Modifier = Modifier,
    transition: InfiniteTransition? = null
) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    val tabWidths = listOf(44.dp, 38.dp, 46.dp, 32.dp, 68.dp, 40.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            tabWidths.forEachIndexed { index, width ->
                Box(
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp, bottom = 11.5.dp)
                            .height(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(width)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .shimmerEffect(actualTransition)
                        )
                    }
                    if (index == 0) {
                        Box(
                            modifier = Modifier
                                .width(width)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .shimmerEffect(actualTransition)
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        )
    }
}

@Composable
fun ContinuePlayingSkeleton(
    modifier: Modifier = Modifier,
    transition: InfiniteTransition? = null
) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp)
    ) {
        // Section title placeholder ("Continue Playing")
        Box(
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                .width(140.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(4.dp))
                .shimmerEffect(actualTransition)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(3) {
                Column(modifier = Modifier.width(200.dp)) {
                    // Thumbnail placeholder (matches ContinueWatchingCard 200x112dp, 14dp corners)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .shimmerEffect(actualTransition)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    // 2-line title placeholder
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .height(13.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(actualTransition)
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(13.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(actualTransition)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    // Uploader name placeholder
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(actualTransition)
                    )
                }
            }
        }
    }
}

@Composable
fun HomeFeedSkeleton(
    modifier: Modifier = Modifier,
    showContinuePlaying: Boolean = true,
    topPadding: androidx.compose.ui.unit.Dp = 0.dp
) {
    val transition = rememberSyncShimmerTransition()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        if (showContinuePlaying) {
            item(key = "continue_playing_skeleton") {
                ContinuePlayingSkeleton(transition = transition)
            }
        } else {
            item(key = "category_top_spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
        items(5) {
            VideoCardSkeleton(transition)
        }
    }
}

@Composable
fun SubscriptionFeedSkeleton() {
    val transition = rememberSyncShimmerTransition()
    Column(modifier = Modifier.fillMaxSize()) {
        // Redesigned Channel bubbles skeleton (More fluid, no divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            repeat(6) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .shimmerEffect(transition)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(transition)
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        // Video list skeleton
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            items(3) {
                VideoCardSkeleton(transition)
            }
        }
    }
}

@Composable
fun PlayerMetadataSkeleton(transition: InfiniteTransition? = null) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Title
        Box(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .height(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .shimmerEffect(actualTransition)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.4f)
                .height(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .shimmerEffect(actualTransition)
        )
        
        Spacer(modifier = Modifier.height(8.dp))

        // Micro-stats row
        Row {
            Box(
                modifier = Modifier
                    .width(100.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(actualTransition)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .width(80.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(actualTransition)
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        // Channel Section
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .shimmerEffect(actualTransition)
            )
            
            Spacer(modifier = Modifier.width(12.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .width(140.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(80.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
            }
            
            // Subscribe Button Placeholder
            Box(
                modifier = Modifier
                    .width(100.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .shimmerEffect(actualTransition)
            )
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        // Action Row
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .width(100.dp)
                        .height(36.dp)
                        .clip(CircleShape)
                        .shimmerEffect(actualTransition)
                )
            }
        }
    }
}

@Composable
fun ChannelMetadataSkeleton(transition: InfiniteTransition? = null) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    Column(modifier = Modifier.fillMaxWidth()) {
        // Banner Placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .shimmerEffect(actualTransition)
        )
        
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                // Avatar
                Box(
                    modifier = Modifier
                        .size(90.dp)
                        .clip(CircleShape)
                        .shimmerEffect(actualTransition)
                )
                
                Spacer(modifier = Modifier.width(20.dp))
                
                Column(modifier = Modifier.weight(1f)) {
                    // Name
                    Box(
                        modifier = Modifier
                            .width(180.dp)
                            .height(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .shimmerEffect(actualTransition)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    // Stats
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(actualTransition)
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(24.dp))
            
            // Subscribe Button Placeholder
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .shimmerEffect(actualTransition)
            )
            
            Spacer(modifier = Modifier.height(20.dp))
            
            // Description Placeholder
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
            }
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Tabs Placeholder
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Box(modifier = Modifier.width(70.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).shimmerEffect(actualTransition))
            Box(modifier = Modifier.width(90.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).shimmerEffect(actualTransition))
        }
        
        Spacer(modifier = Modifier.height(16.dp))

        // Content Placeholders (Videos)
        repeat(2) {
            VideoCardSkeleton(actualTransition)
        }
    }
}

@Composable
fun PlaylistMetadataSkeleton(transition: InfiniteTransition? = null) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    Column(modifier = Modifier.fillMaxWidth()) {
        // Banner Placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .shimmerEffect(actualTransition)
        )
        
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Title Placeholder
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .shimmerEffect(actualTransition)
            )
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // Uploader Placeholder
            Box(
                modifier = Modifier
                    .width(150.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(actualTransition)
            )
            
            Spacer(modifier = Modifier.height(32.dp))
            
            // Action Buttons Row Placeholder
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .shimmerEffect(actualTransition)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .shimmerEffect(actualTransition)
                )
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))

        // Content Placeholders (Videos matching VideoRow)
        repeat(5) {
            VideoRowSkeleton(actualTransition)
        }
    }
}

@Composable
fun VideoRowSkeleton(
    transition: InfiniteTransition? = null,
    showTrailingAction: Boolean = true
) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail Placeholder (matches VideoRow 150.dp x 84.dp, 14.dp corners)
        Box(
            modifier = Modifier
                .size(width = 150.dp, height = 84.dp)
                .clip(RoundedCornerShape(14.dp))
                .shimmerEffect(actualTransition)
        )
        
        Spacer(modifier = Modifier.width(16.dp))
        
        Column(modifier = Modifier.weight(1f)) {
            // Title line 1 (matches VideoRow titleSmall, maxLines = 2)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .height(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(actualTransition)
            )
            Spacer(modifier = Modifier.height(6.dp))
            // Title line 2
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(actualTransition)
            )
            Spacer(modifier = Modifier.height(6.dp))
            // Metadata placeholder (Uploader • Views • Date)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .shimmerEffect(actualTransition)
            )
        }

        if (showTrailingAction) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 4.dp, height = 18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .shimmerEffect(actualTransition)
                )
            }
        }
    }
}

@Composable
fun ChannelRowSkeleton(transition: InfiniteTransition? = null) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .shimmerEffect(actualTransition)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.42f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(36.dp)
                    .clip(ButtonShape)
                    .shimmerEffect(actualTransition)
            )
        }
    }
}

@Composable
fun PlaylistRowSkeleton(transition: InfiniteTransition? = null) {
    val actualTransition = transition ?: rememberSyncShimmerTransition()
    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 130.dp, height = 74.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .shimmerEffect(actualTransition)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .shimmerEffect(actualTransition)
                )
            }
        }
    }
}

@Composable
fun LibraryDashboardSkeleton() {
    val transition = rememberSyncShimmerTransition()
    Column(modifier = Modifier.fillMaxSize()) {
        // Fluid Profile Header Placeholder
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .shimmerEffect(transition)
            )
            Spacer(modifier = Modifier.width(24.dp))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                repeat(3) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .width(40.dp)
                                .height(24.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .shimmerEffect(transition)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(60.dp)
                                .height(12.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .shimmerEffect(transition)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Section Carousels Placeholder
        repeat(3) {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(24.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(transition)
                    )
                    Box(
                        modifier = Modifier
                            .width(60.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .shimmerEffect(transition)
                    )
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Carousel
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    repeat(2) {
                        Column(modifier = Modifier.width(180.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .shimmerEffect(transition)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.8f)
                                    .height(16.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .shimmerEffect(transition)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchSkeleton(
    isGridView: Boolean,
    modifier: Modifier = Modifier,
    gridColumns: Int = 1,
    searchTypeFilter: SearchTypeFilter = SearchTypeFilter.ALL,
    contentPadding: PaddingValues = PaddingValues(bottom = 100.dp)
) {
    val transition = rememberSyncShimmerTransition()

    when (searchTypeFilter) {
        SearchTypeFilter.CHANNELS -> {
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = contentPadding,
                userScrollEnabled = false
            ) {
                items(8) {
                    ChannelRowSkeleton(transition)
                }
            }
        }
        SearchTypeFilter.PLAYLISTS -> {
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = contentPadding,
                userScrollEnabled = false
            ) {
                items(8) {
                    PlaylistRowSkeleton(transition)
                }
            }
        }
        SearchTypeFilter.ALL, SearchTypeFilter.VIDEOS -> {
            val finalColumns = if (isGridView) gridColumns else 1
            if (finalColumns > 1) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(finalColumns),
                    modifier = modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    userScrollEnabled = false
                ) {
                    items(finalColumns * 4) {
                        VideoCardSkeleton(transition)
                    }
                }
            } else {
                LazyColumn(
                    modifier = modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    userScrollEnabled = false
                ) {
                    if (isGridView) {
                        items(4) {
                            VideoCardSkeleton(transition)
                        }
                    } else {
                        items(8) {
                            VideoRowSkeleton(transition)
                        }
                    }
                }
            }
        }
    }
}
