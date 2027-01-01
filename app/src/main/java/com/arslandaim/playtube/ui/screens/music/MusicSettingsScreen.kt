/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music

import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arslandaim.playtube.R
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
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
 * Isolated from PlayTube's video settings: every control maps to a real persisted preference
 * or native audio/storage operation.
 */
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.music_settings_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // --- 1. Playback & Audio ---
            item(key = "section_playback") {
                MusicSettingsGroup(title = stringResource(R.string.music_settings_section_playback)) {
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.HighQuality,
                        title = stringResource(R.string.music_settings_streaming_quality),
                        subtitle = stringResource(R.string.music_settings_streaming_quality_desc),
                        trailingValue = streamingQuality.label,
                        onClick = { activeDialog = MusicSettingsDialog.STREAMING_QUALITY }
                    )
                    SettingsRowDivider()
                    MusicSettingsSwitchRow(
                        icon = Icons.Rounded.FastForward,
                        title = stringResource(R.string.music_settings_skip_silence),
                        subtitle = stringResource(R.string.music_settings_skip_silence_desc),
                        checked = skipSilenceEnabled,
                        onCheckedChange = onToggleSkipSilence
                    )
                    SettingsRowDivider()
                    MusicSettingsSwitchRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = stringResource(R.string.music_settings_loudness_norm),
                        subtitle = stringResource(R.string.music_settings_loudness_norm_desc),
                        checked = loudnessNormalizationEnabled,
                        onCheckedChange = onToggleLoudnessNormalization
                    )
                    SettingsRowDivider()
                    MusicSettingsSwitchRow(
                        icon = Icons.Rounded.Radio,
                        title = stringResource(R.string.music_settings_autoplay_radio),
                        subtitle = stringResource(R.string.music_settings_autoplay_radio_desc),
                        checked = autoplayEnabled,
                        onCheckedChange = onToggleAutoplay
                    )
                    SettingsRowDivider()
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.Equalizer,
                        title = stringResource(R.string.music_equalizer),
                        subtitle = stringResource(R.string.music_settings_equalizer_desc),
                        onClick = {
                            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                            }
                            runCatching { context.startActivity(intent) }.onFailure {
                                onShowMessage(equalizerUnavailableMsg)
                            }
                        }
                    )
                }
            }

            // --- 2. Downloads & Storage ---
            item(key = "section_downloads") {
                val formattedDownloads = MusicViewModel.formatStorageSize(downloadedStorageBytes)
                MusicSettingsGroup(title = stringResource(R.string.music_settings_section_downloads)) {
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.HighQuality,
                        title = stringResource(R.string.music_settings_download_quality),
                        subtitle = stringResource(R.string.music_settings_download_quality_desc),
                        trailingValue = downloadQuality.label,
                        onClick = { activeDialog = MusicSettingsDialog.DOWNLOAD_QUALITY }
                    )
                    SettingsRowDivider()
                    MusicSettingsSwitchRow(
                        icon = Icons.Rounded.Wifi,
                        title = stringResource(R.string.music_settings_wifi_only),
                        subtitle = stringResource(R.string.music_settings_wifi_only_desc),
                        checked = wifiOnlyDownloads,
                        onCheckedChange = onToggleWifiOnlyDownloads
                    )
                    SettingsRowDivider()
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.DownloadDone,
                        title = stringResource(R.string.music_downloaded_songs),
                        subtitle = stringResource(R.string.music_settings_downloads_desc),
                        trailingValue = "$downloadedTrackCount • $formattedDownloads",
                        onClick = onOpenDownloadedSongs
                    )
                    SettingsRowDivider()
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.CleaningServices,
                        title = stringResource(R.string.music_settings_clear_cache),
                        subtitle = stringResource(R.string.music_settings_clear_cache_desc),
                        trailingValue = formattedCache,
                        showChevron = false,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_CLEAR_CACHE }
                    )
                }
            }

            // --- 3. Recommendations & Privacy ---
            item(key = "section_privacy") {
                MusicSettingsGroup(title = stringResource(R.string.music_settings_section_privacy)) {
                    MusicSettingsSwitchRow(
                        icon = Icons.Rounded.PauseCircleOutline,
                        title = stringResource(R.string.music_settings_pause_history),
                        subtitle = stringResource(R.string.music_settings_pause_history_desc),
                        checked = musicHistoryPaused,
                        onCheckedChange = onToggleMusicHistoryPaused
                    )
                    SettingsRowDivider()
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.History,
                        title = stringResource(R.string.music_settings_clear_history),
                        subtitle = stringResource(R.string.music_settings_clear_history_desc),
                        showChevron = false,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_CLEAR_HISTORY }
                    )
                    SettingsRowDivider()
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.SearchOff,
                        title = stringResource(R.string.music_settings_clear_search_history),
                        subtitle = stringResource(R.string.music_settings_clear_search_history_desc),
                        showChevron = false,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_CLEAR_SEARCH }
                    )
                    SettingsRowDivider()
                    MusicSettingsClickableRow(
                        icon = Icons.Rounded.RestartAlt,
                        title = stringResource(R.string.music_settings_reset_taste),
                        subtitle = stringResource(R.string.music_settings_reset_taste_desc),
                        showChevron = false,
                        onClick = { activeDialog = MusicSettingsDialog.CONFIRM_RESET_TASTE }
                    )
                }
            }

            // --- 4. Display ---
            item(key = "section_display") {
                MusicSettingsGroup(title = stringResource(R.string.music_settings_section_display)) {
                    MusicSettingsSwitchRow(
                        icon = if (isAmoledDisplay) Icons.Rounded.Palette else Icons.Rounded.AutoAwesome,
                        title = stringResource(R.string.music_settings_amoled_color),
                        subtitle = if (isAmoledDisplay) {
                            stringResource(R.string.music_settings_amoled_color_desc)
                        } else {
                            stringResource(R.string.music_settings_amoled_unavailable)
                        },
                        checked = isAmoledDisplay && amoledDynamicColorEnabled,
                        enabled = isAmoledDisplay,
                        onCheckedChange = onToggleAmoledDynamicColor
                    )
                }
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
            MusicConfirmDialog(
                title = stringResource(R.string.music_settings_clear_cache),
                message = stringResource(R.string.music_settings_clear_cache_confirm, formattedCache),
                confirmLabel = stringResource(R.string.clear),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onClearAudioCache()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_CLEAR_HISTORY -> {
            MusicConfirmDialog(
                title = stringResource(R.string.music_settings_clear_history),
                message = stringResource(R.string.music_settings_clear_history_confirm),
                confirmLabel = stringResource(R.string.clear_all),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onClearMusicHistory()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_CLEAR_SEARCH -> {
            MusicConfirmDialog(
                title = stringResource(R.string.music_settings_clear_search_history),
                message = stringResource(R.string.music_settings_clear_search_confirm),
                confirmLabel = stringResource(R.string.clear_all),
                onDismiss = { activeDialog = MusicSettingsDialog.NONE },
                onConfirm = {
                    onClearMusicSearchHistory()
                    activeDialog = MusicSettingsDialog.NONE
                }
            )
        }

        MusicSettingsDialog.CONFIRM_RESET_TASTE -> {
            MusicConfirmDialog(
                title = stringResource(R.string.music_settings_reset_taste),
                message = stringResource(R.string.music_settings_reset_taste_confirm),
                confirmLabel = stringResource(R.string.music_settings_reset_action),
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
private fun MusicSettingsGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 54.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    )
}

@Composable
private fun MusicSettingsClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailingValue: String? = null,
    showChevron: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(15.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!trailingValue.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChevron) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MusicSettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(15.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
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
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MusicAudioQuality.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 8.dp),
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
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
