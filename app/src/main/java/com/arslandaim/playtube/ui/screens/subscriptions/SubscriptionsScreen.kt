/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.subscriptions

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.arslandaim.playtube.R
import com.arslandaim.playtube.ui.components.EmptyState
import com.arslandaim.playtube.ui.components.GlassSurface
import com.arslandaim.playtube.ui.screens.library.LibraryViewModel
import com.arslandaim.playtube.ui.screens.library.SubscriptionItemRow
import com.arslandaim.playtube.utils.rememberScrollVisibilityConnection

@Composable
fun SubscriptionsScreen(
    viewModel: LibraryViewModel,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onBackClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    showTopAppBar: Boolean = true
) {
    val subscriptions by viewModel.filteredSubscriptions.collectAsStateWithLifecycle()
    val allSubscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val searchQuery by viewModel.subscriptionSearchQuery.collectAsStateWithLifecycle()
    val isNotificationsEnabled by viewModel.isSubscriptionNotificationsEnabled.collectAsStateWithLifecycle()

    SubscriptionsContent(
        subscriptions = subscriptions,
        totalSubscriptionCount = allSubscriptions.size,
        enabledNotificationsCount = remember(allSubscriptions) { allSubscriptions.count { it.notificationsEnabled } },
        searchQuery = searchQuery,
        isNotificationsEnabled = isNotificationsEnabled,
        snackbarMessage = viewModel.snackbarMessage,
        showTopAppBar = showTopAppBar,
        onSearchQueryChange = viewModel::onSubscriptionSearchQueryChange,
        onToggleSubscription = viewModel::toggleSubscription,
        onSetNotificationsEnabled = viewModel::setSubscriptionNotificationsEnabled,
        onToggleChannelNotifications = viewModel::toggleChannelNotifications,
        onBarsVisibilityChange = onBarsVisibilityChange,
        onBackClick = onBackClick,
        onChannelClick = onChannelClick
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubscriptionsContent(
    subscriptions: List<com.arslandaim.playtube.data.local.SubscriptionEntity>,
    totalSubscriptionCount: Int,
    enabledNotificationsCount: Int,
    searchQuery: String,
    isNotificationsEnabled: Boolean,
    snackbarMessage: kotlinx.coroutines.flow.SharedFlow<String>,
    showTopAppBar: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onToggleSubscription: (com.arslandaim.playtube.data.local.SubscriptionEntity) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onToggleChannelNotifications: (com.arslandaim.playtube.data.local.SubscriptionEntity) -> Unit,
    onBarsVisibilityChange: (Boolean) -> Unit,
    onBackClick: () -> Unit,
    onChannelClick: (String) -> Unit
) {
    var isSearchActive by remember { mutableStateOf(false) }
    var channelToUnsubscribe by remember { mutableStateOf<com.arslandaim.playtube.data.local.SubscriptionEntity?>(null) }
    val focusManager = LocalFocusManager.current
    val scrollVisibilityConnection = rememberScrollVisibilityConnection(onBarsVisibilityChange)
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    var pendingEnableAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingEnableAction?.invoke()
        }
        pendingEnableAction = null
    }

    val runWithNotificationPermission: (() -> Unit) -> Unit = remember(context) {
        { action ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingEnableAction = action
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                action()
            }
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snackbarMessage.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    if (channelToUnsubscribe != null) {
        AlertDialog(
            onDismissRequest = { channelToUnsubscribe = null },
            title = {
                Text(
                    text = stringResource(R.string.unsubscribe_confirm_title),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.unsubscribe_confirm_message, channelToUnsubscribe?.name ?: ""),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        channelToUnsubscribe?.let { onToggleSubscription(it) }
                        channelToUnsubscribe = null
                    }
                ) {
                    Text(stringResource(R.string.unsubscribe), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { channelToUnsubscribe = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollVisibilityConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (showTopAppBar) {
                GlassSurface(tonalElevation = 0.dp) {
                    TopAppBar(
                        title = {
                            if (isSearchActive) {
                                TextField(
                                    value = searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text(stringResource(R.string.search_subscriptions)) },
                                    singleLine = true,
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent
                                    ),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                                )
                            } else {
                                Text(text = stringResource(R.string.subscriptions), fontWeight = FontWeight.Bold)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = {
                                if (isSearchActive) {
                                    isSearchActive = false
                                    onSearchQueryChange("")
                                    focusManager.clearFocus()
                                } else {
                                    onBackClick()
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        },
                        actions = {
                            if (!isSearchActive) {
                                IconButton(onClick = { isSearchActive = true }) {
                                    Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
                                }
                            } else if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear))
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (totalSubscriptionCount > 0) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !isNotificationsEnabled
                                if (next) {
                                    runWithNotificationPermission { onSetNotificationsEnabled(true) }
                                } else {
                                    onSetNotificationsEnabled(false)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isNotificationsEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                            contentDescription = null,
                            tint = if (isNotificationsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.subscription_notifications),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isNotificationsEnabled) {
                                    stringResource(
                                        R.string.subscription_notifications_active_count,
                                        enabledNotificationsCount,
                                        totalSubscriptionCount
                                    )
                                } else {
                                    stringResource(R.string.subscription_notifications_paused)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isNotificationsEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    runWithNotificationPermission { onSetNotificationsEnabled(true) }
                                } else {
                                    onSetNotificationsEnabled(false)
                                }
                            },
                            colors = com.arslandaim.playtube.ui.theme.settingsSwitchColors()
                        )
                    }
                }
            }

            if (subscriptions.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.People,
                    title = if (searchQuery.isEmpty()) stringResource(R.string.no_subscriptions) else stringResource(R.string.no_matching_channels),
                    description = if (searchQuery.isEmpty()) stringResource(R.string.no_subscriptions_desc) else stringResource(R.string.try_different_search)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(
                        items = subscriptions,
                        key = { it.channelId },
                        contentType = { "subscription" }
                    ) { sub ->
                        SubscriptionItemRow(
                            sub = sub,
                            onClick = { onChannelClick(sub.channelId) },
                            onUnsubscribeClick = { channelToUnsubscribe = sub },
                            globalNotificationsEnabled = isNotificationsEnabled,
                            onToggleNotifications = {
                                if (!sub.notificationsEnabled || !isNotificationsEnabled) {
                                    runWithNotificationPermission { onToggleChannelNotifications(sub) }
                                } else {
                                    onToggleChannelNotifications(sub)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
