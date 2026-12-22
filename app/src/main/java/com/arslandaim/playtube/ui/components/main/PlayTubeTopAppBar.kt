/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.components.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.arslandaim.playtube.MainViewModel
import com.arslandaim.playtube.R
import com.arslandaim.playtube.ui.navigation.Destination
import com.arslandaim.playtube.ui.screens.settings.UpdateViewModel
import com.arslandaim.playtube.ui.theme.IncognitoPurple

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayTubeTopAppBar(
    isIncognitoMode: Boolean,
    currentRoute: String?,
    navController: NavHostController,
    mainViewModel: MainViewModel,
    updateViewModel: UpdateViewModel,
    modifier: Modifier = Modifier
) {
    val updateInfo by updateViewModel.updateInfo.collectAsStateWithLifecycle()
    val isAutoUpdateEnabled by updateViewModel.isAutoUpdateEnabled.collectAsStateWithLifecycle()

    TopAppBar(
        modifier = modifier,
        windowInsets = WindowInsets(0, 0, 0, 0),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Gradient Play Badge Logo
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            style = SpanStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        ) {
                            append("Play")
                        }
                        withStyle(
                            style = SpanStyle(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.ExtraBold
                            )
                        ) {
                            append("Tube")
                        }
                    },
                    style = MaterialTheme.typography.titleLarge.copy(
                        letterSpacing = (-0.5).sp
                    )
                )

                if (isIncognitoMode) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = IncognitoPurple.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.incognito_label),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            ),
                            color = Color.White
                        )
                    }
                }
            }
        },
        actions = {
            Row(
                modifier = Modifier.padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentRoute?.contains("Search") == false) {
                    TopBarActionChip(
                        icon = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.search),
                        onClick = {
                            navController.navigate(Destination.Search()) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                TopBarActionChip(
                    icon = if (isIncognitoMode) Icons.Rounded.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(R.string.incognito_label),
                    isActive = isIncognitoMode,
                    activeTint = IncognitoPurple,
                    onClick = { mainViewModel.toggleIncognitoMode() }
                )

                TopBarActionChip(
                    icon = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.settings),
                    showNotificationDot = isAutoUpdateEnabled && updateInfo.hasUpdate,
                    onClick = {
                        navController.navigate(Destination.Settings) {
                            launchSingleTop = true
                        }
                    }
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@Composable
private fun TopBarActionChip(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    isActive: Boolean = false,
    activeTint: Color = MaterialTheme.colorScheme.primary,
    showNotificationDot: Boolean = false
) {
    val containerColor = if (isActive) {
        activeTint.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    }
    val borderColor = if (isActive) {
        activeTint.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)
    }
    val iconTint = if (isActive) activeTint else MaterialTheme.colorScheme.onSurface

    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = containerColor,
            border = BorderStroke(0.5.dp, borderColor)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (showNotificationDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error)
                    .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
            )
        }
    }
}
