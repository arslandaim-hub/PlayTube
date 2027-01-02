/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.components.main

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.arslandaim.playtube.R
import com.arslandaim.playtube.ui.theme.PlayTubeTheme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

const val ACTION_TAB_HOME_INDEX = 0
const val ACTION_TAB_SUBS_INDEX = 1
const val ACTION_TAB_MORE_INDEX = 5

sealed class ActionTabItem {
    data object Home : ActionTabItem()
    data object Subs : ActionTabItem()
    data class Category(
        val key: String,
        @StringRes val labelRes: Int
    ) : ActionTabItem()
    data object More : ActionTabItem()
}

data class OverflowCategory(
    val key: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector
)

val PrimaryActionTabs: List<ActionTabItem> = listOf(
    ActionTabItem.Home,
    ActionTabItem.Subs,
    ActionTabItem.Category(key = "Music", labelRes = R.string.action_tab_music),
    ActionTabItem.Category(key = "Live", labelRes = R.string.action_tab_live),
    ActionTabItem.Category(key = "Podcasts", labelRes = R.string.action_tab_podcasts),
    ActionTabItem.More
)

val OverflowCategories: List<OverflowCategory> = listOf(
    OverflowCategory(key = "Trending", labelRes = R.string.action_tab_trending, icon = Icons.AutoMirrored.Filled.TrendingUp),
    OverflowCategory(key = "Gaming", labelRes = R.string.action_tab_gaming, icon = Icons.Default.SportsEsports),
    OverflowCategory(key = "Tech", labelRes = R.string.action_tab_tech, icon = Icons.Default.Devices),
    OverflowCategory(key = "News", labelRes = R.string.action_tab_news, icon = Icons.Default.Newspaper),
    OverflowCategory(key = "Learning", labelRes = R.string.action_tab_learning, icon = Icons.Default.School)
)

@Composable
fun PlayTubeActionTabs(
    pagerState: PagerState,
    activeOverflowCategoryKey: String?,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val activeOverflowCategory = remember(activeOverflowCategoryKey) {
        activeOverflowCategoryKey?.let { key ->
            OverflowCategories.find { it.key.equals(key, ignoreCase = true) }
        }
    }

    PlayTubeActionTabsBar(
        currentPage = pagerState.currentPage,
        currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
        activeOverflowCategory = activeOverflowCategory,
        onTabClick = { index ->
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onTabSelected(index)
        },
        modifier = modifier
    )
}

@Composable
private fun PlayTubeActionTabsBar(
    currentPage: Int,
    currentPageOffsetFraction: Float,
    activeOverflowCategory: OverflowCategory?,
    onTabClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    val tabBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }

    val rawPosition = (currentPage + currentPageOffsetFraction)
        .coerceIn(0f, PrimaryActionTabs.lastIndex.toFloat())
    val indicatorColor = MaterialTheme.colorScheme.primary
    val indicatorHeightPx = with(density) { 2.5.dp.toPx() }
    val cornerRadiusPx = with(density) { 2.dp.toPx() }

    LaunchedEffect(currentPage, tabBounds.size, viewportWidthPx) {
        val bounds = tabBounds[currentPage] ?: return@LaunchedEffect
        if (viewportWidthPx <= 0) return@LaunchedEffect
        val (left, width) = bounds
        val targetScroll = (left + width / 2f - viewportWidthPx / 2f)
            .toInt()
            .coerceIn(0, scrollState.maxValue)
        scrollState.animateScrollTo(targetScroll)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { viewportWidthPx = it.width }
                .horizontalScroll(scrollState)
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .drawBehind {
                        val lowerIndex = floor(rawPosition).toInt()
                        val upperIndex = ceil(rawPosition).toInt().coerceAtMost(PrimaryActionTabs.lastIndex)
                        val fraction = rawPosition - lowerIndex
                        val lowerBounds = tabBounds[lowerIndex]
                        val upperBounds = tabBounds[upperIndex] ?: lowerBounds
                        if (lowerBounds != null && upperBounds != null) {
                            val indicatorLeftPx = lerp(lowerBounds.first, upperBounds.first, fraction)
                            val indicatorWidthPx = lerp(lowerBounds.second, upperBounds.second, fraction)
                            drawRoundRect(
                                color = indicatorColor,
                                topLeft = Offset(indicatorLeftPx, size.height - indicatorHeightPx),
                                size = Size(indicatorWidthPx, indicatorHeightPx),
                                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                            )
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                PrimaryActionTabs.forEachIndexed { index, tab ->
                    val isSelected = abs(rawPosition - index) < 0.5f
                    val label = when (tab) {
                        ActionTabItem.Home -> stringResource(R.string.tab_home)
                        ActionTabItem.Subs -> stringResource(R.string.action_tab_subs)
                        is ActionTabItem.Category -> stringResource(tab.labelRes)
                        ActionTabItem.More -> activeOverflowCategory?.let {
                            stringResource(it.labelRes)
                        } ?: stringResource(R.string.more)
                    }

                    ActionTabLabel(
                        label = label,
                        isSelected = isSelected,
                        onClick = { onTabClick(index) },
                        modifier = Modifier.onGloballyPositioned { coords ->
                            val x = coords.positionInParent().x
                            val w = coords.size.width.toFloat()
                            val previous = tabBounds[index]
                            if (previous == null || previous.first != x || previous.second != w) {
                                tabBounds[index] = x to w
                            }
                        }
                    )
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
private fun ActionTabLabel(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val textColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "actionTabTextColor"
    )

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .semantics { selected = isSelected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(top = 8.dp, bottom = 11.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                letterSpacing = (-0.1).sp
            ),
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun MoreTabOptionsPage(
    activeCategoryKey: String?,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val topChromeHeight = com.arslandaim.playtube.ui.theme.LocalTopChromeHeight.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topChromeHeight + 16.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            Text(
                text = stringResource(R.string.more_categories),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        items(OverflowCategories, key = { it.key }) { category ->
            val isSelected = activeCategoryKey.equals(category.key, ignoreCase = true)
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCategorySelected(category.key)
                },
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = category.icon,
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Text(
                        text = stringResource(category.labelRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f)
                    )

                    Icon(
                        imageVector = if (isSelected) {
                            Icons.Default.Check
                        } else {
                            Icons.AutoMirrored.Filled.KeyboardArrowRight
                        },
                        contentDescription = null,
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Preview(name = "Action Tabs (Light - Home)")
@Composable
private fun PlayTubeActionTabsLightPreview() {
    PlayTubeTheme(darkTheme = false) {
        PlayTubeActionTabsBar(
            currentPage = 0,
            currentPageOffsetFraction = 0f,
            activeOverflowCategory = null,
            onTabClick = {}
        )
    }
}

@Preview(name = "Action Tabs (Light - Mid Swipe)")
@Composable
private fun PlayTubeActionTabsMidSwipePreview() {
    PlayTubeTheme(darkTheme = false) {
        PlayTubeActionTabsBar(
            currentPage = 0,
            currentPageOffsetFraction = 0.45f,
            activeOverflowCategory = null,
            onTabClick = {}
        )
    }
}

@Preview(name = "Action Tabs (Dark - More Selected)")
@Composable
private fun PlayTubeActionTabsDarkMorePreview() {
    PlayTubeTheme(darkTheme = true) {
        PlayTubeActionTabsBar(
            currentPage = ACTION_TAB_MORE_INDEX,
            currentPageOffsetFraction = 0f,
            activeOverflowCategory = OverflowCategories[1],
            onTabClick = {}
        )
    }
}

@Preview(name = "More Tab Options Page (Light)")
@Composable
private fun MoreTabOptionsPageLightPreview() {
    PlayTubeTheme(darkTheme = false) {
        MoreTabOptionsPage(
            activeCategoryKey = "Gaming",
            onCategorySelected = {}
        )
    }
}
