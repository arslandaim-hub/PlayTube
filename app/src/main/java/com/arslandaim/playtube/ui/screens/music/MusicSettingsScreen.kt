/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music

import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.ui.components.GlassSurface
import com.arslandaim.playtube.ui.screens.settings.ConfirmationDialog
import com.arslandaim.playtube.ui.screens.settings.SettingsGroup
import com.arslandaim.playtube.ui.screens.settings.SettingsItem
import com.arslandaim.playtube.ui.screens.settings.SettingsSwitchItem
import com.arslandaim.playtube.ui.theme.LocalIsAmoledDisplay

private enum class MusicSettingsDialog {
    NONE,
    STREAMING_QUALITY,
    DOWNLOAD_QUALITY,
    CONFIRM_CLEAR_CACHE,
    CONFIRM_CLEAR_HISTORY,
    CONFIRM_CLEAR_SEARCH,
    CONFIRM_RESET_TASTE
}

/**
 * Dedicated PlayTube Music Settings screen.
 * Mirrors PlayTube's main SettingsScreen visual language while staying completely isolated
 * from video settings: every control maps to a persisted music preference or audio/storage action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicSettingsScreen(
    streamingQuality: MusicAudioQuality,
    downloadQuality: MusicAudioQuality,
    wifiOnlyDownloads: Boolean,
    autoplayEnabled: Boolean,
    skipSilenceEnabled: Boolean,
    loudnessNormalizationEnabled: Boolean,
    musicHistoryPaused: Boolean,
    amoledDynamicColorEnabled: Boolean,
    audioCacheSizeBytes: Long,
    downloadedStorageBytes: Long,
    downloadedTrackCount: Int,
    audioSessionId: Int,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSelectStreamingQuality: (MusicAudioQuality) -> Unit,
    onSelectDownloadQuality: (MusicAudioQuality) -> Unit,
    onToggleWifiOnlyDownloads: (Boolean) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onToggleSkipSilence: (Boolean) -> Unit,
    onToggleLoudnessNormalization: (Boolean) -> Unit,
    onToggleMusicHistoryPaused: (Boolean) -> Unit,
    onToggleAmoledDynamicColor: (Boolean) -> Unit,
    onOpenDownloadedSongs: () -> Unit,
    onClearAudioCache: () -> Unit,
    onClearMusicHistory: () -> Unit,
    onClearMusicSearchHistory: () -> Unit,
    onResetTasteProfile: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isAmoledDisplay = LocalIsAmoledDisplay.current
    var activeDialog by remember { mutableStateOf(MusicSettingsDialog.NONE) }
    val formattedCache = remember(audioCacheSizeBytes) {
        MusicViewModel.formatStorageSize(audioCacheSizeBytes)
    }
    val equalizerUnavailableMsg = stringResource(R.string.music_equalizer_unavailable)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            GlassSurface(tonalElevation = 0.dp) {
                LargeTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.music_settings_title),
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // --- 1. Playback & Audio ---
            item(key = "section_playback") {
                SettingsGroup(title = stringResource(R.string.music_settings_section_playback)) {
                    SettingsItem(
                        title = stringResource(R.string.music_settings_streaming_quality),
                        subtitle = "${streamingQuality.label} • ${stringResource(R.string.music_settings_streaming_quality_desc)}",
                        icon = Icons.Rounded.HighQuality,
                        onClick = { activeDialog = MusicSettingsDialog.STREAMING_QUALITY },
                        trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight
                    )
                    SettingsSectionDivider()
                    SettingsSwitchItem(
                        title = stringResource(R.string.music_settings_skip_silence),
                        subtitle = stringResource(R.string.music_settings_skip_silence_desc),
                        icon = Icons.Rounded.FastForward,
                        checked = skipSilenceEnabled,
                        onCheckedChange = onToggleSkipSilence
                    )
                    SettingsSectionDivider()
                    SettingsSwitchItem(
                        title = stringResource(R.string.music_settings_loudness_norm),
                        subtitle = stringResource(R.string.music_settings_loudness_norm_desc),
                        icon = Icons.Rounded.GraphicEq,
                        checked = loudnessNormalizationEnabled,
                        onCheckedChange = onToggleLoudnessNormalization
                    )
                    SettingsSectionDivider()
                    SettingsSwitchItem(
                        title = stringResource(R.string.music_settings_autoplay_radio),
                        subtitle = stringResource(R.string.music_settings_autoplay_radio_desc),
                        icon = Icons.Rounded.Radio,
                        checked = autoplayEnabled,
                        onCheckedChange = onToggleAutoplay
                    )
                    SettingsSectionDivider()
                    SettingsItem(
                        title = stringResource(R.string.music_equalizer),
                        subtitle = stringResource(R.string.music_settings_equalizer_desc),
                        icon = Icons.Rounded.Equalizer,
                        onClick = {
                            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                            }
                            runCatching { context.startActivity(intent) }.onFailure {
                                onShowMessage(equalizerUnavailableMsg)
                            }
                        },
                        trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight
                    )
                }
            }

            // --- 2. Downloads & Storage ---
            item(key = "section_downloads") {
                val formattedDownloads = MusicViewModel.formatStorageSize(downloadedStorageBytes)
                SettingsGroup(title = stringResource(R.string.music_settings_section_downloads)) {
                    SettingsItem(
                        title = stringResource(R.string.music_settings_download_quality),
                        subtitle = "${downloadQuality.label} • ${stringResource(R.string.music_settings_download_quality_desc)}",
                        icon = Icons.Rounded.HighQuality,
                        onClick = { activeDialog = MusicSettingsDialog.DOWNLOAD_QUALITY },
                        trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight
                    )
                    SettingsSectionDivider()
                    SettingsSwitchItem(
                        title = stringResource(R.string.music_settings_wifi_only),
                        subtitle = stringResource(R.string.music_settings_wifi_only_desc),
                        icon = Icons.Rounded.Wifi,
                        checked = wifiOnlyDownloads,
                        onCheckedChange = onToggleWifiOnlyDownloads
                    )
                    SettingsSectionDivider()
                    SettingsItem(
                        title = stringResource(R.string.music_downloaded_songs),
                        subtitle = "$downloadedTrackCount • $formattedDownloads • ${stringResource(R.string.music_settings_downloads_desc)}",
                        icon = Icons.Rounded.DownloadDone,
                        onClick = onOpenDownloadedSongs,
                        trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight
                    )
                    SettingsSectionDivider()
                    SettingsItem(
                        title = stringResource(R.string.music_settings_clear_cache),
                        subtitle = "$formattedCache • ${stringResource(R.string.music_settings_clear_cache_desc)}",
                        icon = Icons.Rounded.CleaningServices,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_CLEAR_CACHE },
                        titleColor = MaterialTheme.colorScheme.error
                    )
                }
            }

            // --- 3. Recommendations & Privacy ---
            item(key = "section_privacy") {
                SettingsGroup(title = stringResource(R.string.music_settings_section_privacy)) {
                    SettingsSwitchItem(
                        title = stringResource(R.string.music_settings_pause_history),
                        subtitle = stringResource(R.string.music_settings_pause_history_desc),
                        icon = Icons.Rounded.PauseCircleOutline,
                        checked = musicHistoryPaused,
                        onCheckedChange = onToggleMusicHistoryPaused
                    )
                    SettingsSectionDivider()
                    SettingsItem(
                        title = stringResource(R.string.music_settings_clear_history),
                        subtitle = stringResource(R.string.music_settings_clear_history_desc),
                        icon = Icons.Rounded.History,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_CLEAR_HISTORY },
                        titleColor = MaterialTheme.colorScheme.error
                    )
                    SettingsSectionDivider()
                    SettingsItem(
                        title = stringResource(R.string.music_settings_clear_search_history),
                        subtitle = stringResource(R.string.music_settings_clear_search_history_desc),
                        icon = Icons.Rounded.SearchOff,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_CLEAR_SEARCH },
                        titleColor = MaterialTheme.colorScheme.error
                    )
                    SettingsSectionDivider()
                    SettingsItem(
                        title = stringResource(R.string.music_settings_reset_taste),
                        subtitle = stringResource(R.string.music_settings_reset_taste_desc),
                        icon = Icons.Rounded.RestartAlt,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_RESET_TASTE },
                        titleColor = MaterialTheme.colorScheme.error
                    )
                }
            }

            // --- 4. Display ---
            item(key = "section_display") {
                SettingsGroup(title = stringResource(R.string.music_settings_section_display)) {
                    SettingsSwitchItem(
                        title = stringResource(R.string.music_settings_amoled_color),
                        subtitle = if (isAmoledDisplay) {
                            stringResource(R.string.music_settings_amoled_color_desc)
                        } else {
                            stringResource(R.string.music_settings_amoled_unavailable)
                        },
                        icon = if (isAmoledDisplay) Icons.Rounded.Palette else Icons.Rounded.AutoAwesome,
                        checked = isAmoledDisplay && amoledDynamicColorEnabled,
                        enabled = isAmoledDisplay,
                        onCheckedChange = onToggleAmoledDynamicColor
                    )
                }
            }

            item(key = "section_footer_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Quality Picker & Confirmation Dialogs ---
    when (activeDialog) {
        MusicSettingsDialog.STREAMING_QUALITY -> {
            QualityPickerDialog(
                title = stringResource(R.string.music_settings_streaming_quality),
                selected = streamingQuality,
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onSelect = {
                    onSelectStreamingQuality(it)
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.DOWNLOAD_QUALITY -> {
            QualityPickerDialog(
                title = stringResource(R.string.music_settings_download_quality),
                selected = downloadQuality,
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onSelect = {
                    onSelectDownloadQuality(it)
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_CLEAR_CACHE -> {
            ConfirmationDialog(
                title = stringResource(R.string.music_settings_clear_cache),
                message = stringResource(R.string.music_settings_clear_cache_confirm, formattedCache),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onClearAudioCache()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_CLEAR_HISTORY -> {
            ConfirmationDialog(
                title = stringResource(R.string.music_settings_clear_history),
                message = stringResource(R.string.music_settings_clear_history_confirm),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onClearMusicHistory()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_CLEAR_SEARCH -> {
            ConfirmationDialog(
                title = stringResource(R.string.music_settings_clear_search_history),
                message = stringResource(R.string.music_settings_clear_search_confirm),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onClearMusicSearchHistory()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_RESET_TASTE -> {
            ConfirmationDialog(
                title = stringResource(R.string.music_settings_reset_taste),
                message = stringResource(R.string.music_settings_reset_taste_confirm),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onResetTasteProfile()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.NONE -> Unit
    }
}

@Composable
private fun SettingsSectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun QualityPickerDialog(
    title: String,
    selected: MusicAudioQuality,
    onDismiss: () -> Unit,
    onSelect: (MusicAudioQuality) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                MusicAudioQuality.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = option == selected,
                            onClick = { onSelect(option) }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}
