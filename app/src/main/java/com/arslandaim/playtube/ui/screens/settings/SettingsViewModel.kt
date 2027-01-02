/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.domain.recommendation.CanonicalTopic
import com.arslandaim.playtube.domain.recommendation.TopicClassifier
import com.arslandaim.playtube.domain.repository.DownloadRepository
import com.arslandaim.playtube.domain.repository.LibraryRepository
import com.arslandaim.playtube.domain.usecase.GetRecommendationsUseCase
import com.arslandaim.playtube.domain.usecase.UpdateUserInterestsUseCase
import com.arslandaim.playtube.utils.LocaleUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChannelStat(
    val channelName: String,
    val count: Int,
    val percentage: Float,
    val avgCompletionPercent: Int? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val newPipeInitializer: com.arslandaim.playtube.data.network.NewPipeInitializer,
    private val downloadRepository: DownloadRepository,
    private val libraryRepository: LibraryRepository,
    private val notificationWorkScheduler: com.arslandaim.playtube.workers.NotificationWorkScheduler,
    private val updateUserInterestsUseCase: UpdateUserInterestsUseCase,
    private val getRecommendationsUseCase: GetRecommendationsUseCase
) : ViewModel() {

    init {
        viewModelScope.launch {
            runCatching { libraryRepository.normalizeLegacyInterestsIfNeeded() }
        }
    }

    val isHistoryEnabled: StateFlow<Boolean> = preferencesManager.isHistoryEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val isSearchHistoryPaused: StateFlow<Boolean> = preferencesManager.isSearchHistoryPaused
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isPipEnabled: StateFlow<Boolean> = preferencesManager.isPipEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isBackgroundPlayEnabled: StateFlow<Boolean> = preferencesManager.isBackgroundPlayEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isAutoUpdateEnabled: StateFlow<Boolean> = preferencesManager.isAutoUpdateEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isSubscriptionNotificationsEnabled: StateFlow<Boolean> =
        preferencesManager.isSubscriptionNotificationsEnabled
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val subscriptionCheckIntervalMinutes: StateFlow<Int> =
        preferencesManager.subscriptionCheckIntervalMinutes
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                PreferencesManager.DEFAULT_SUBSCRIPTION_CHECK_INTERVAL_MINUTES
            )

    val isDynamicColorEnabled: StateFlow<Boolean> = preferencesManager.isDynamicColorEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isBlockAiContentEnabled: StateFlow<Boolean> = preferencesManager.isBlockAiContentEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isHideViewCountsEnabled: StateFlow<Boolean> = preferencesManager.isHideViewCountsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isHideLikeCountsEnabled: StateFlow<Boolean> = preferencesManager.isHideLikeCountsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isHideSubscriberCountsEnabled: StateFlow<Boolean> = preferencesManager.isHideSubscriberCountsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isHideCommentsEnabled: StateFlow<Boolean> = preferencesManager.isHideCommentsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isHideHomeShortsEnabled: StateFlow<Boolean> = preferencesManager.isHideHomeShortsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val appThemeColor: StateFlow<String> = preferencesManager.appThemeColor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "RED")

    val appThemeMode: StateFlow<String> = preferencesManager.appThemeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "SYSTEM")

    val isPlayerGesturesEnabled: StateFlow<Boolean> = preferencesManager.isPlayerGesturesEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val isInlinePlaybackEnabled: StateFlow<Boolean> = preferencesManager.isInlinePlaybackEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val isSponsorBlockSkipEnabled: StateFlow<Boolean> = preferencesManager.isSponsorBlockSkipEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val isSponsorBlockFlagOnlyEnabled: StateFlow<Boolean> = preferencesManager.isSponsorBlockFlagOnlyEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isRecommendationsPaused: StateFlow<Boolean> = preferencesManager.isRecommendationsPaused
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val userInterests: StateFlow<List<com.arslandaim.playtube.data.local.UserInterestEntity>> = libraryRepository.getInterestsFlow()
        .map { list ->
            list.filter { TopicClassifier.isCanonicalTopicName(it.keyword) }
                .sortedByDescending { it.weight }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val relatedGraphCandidateCount: StateFlow<Int> = libraryRepository.getRelatedGraphCandidateCountFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val modeledCreatorsCount: StateFlow<Int> = libraryRepository.getChannelAffinitiesFlow()
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalWatchTimeFormatted: StateFlow<String> = libraryRepository.getHistory()
        .map { history ->
            val totalMs = history.sumOf { if (it.progressMs > 0) it.progressMs else 0L }
            val totalSec = totalMs / 1000
            val hours = totalSec / 3600
            val mins = (totalSec % 3600) / 60
            if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "0m")

    val totalVideosWatched: StateFlow<Int> = libraryRepository.getHistory()
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val topWatchedChannel: StateFlow<String?> = combine(
        libraryRepository.getChannelAffinitiesFlow(),
        libraryRepository.getHistory()
    ) { affinities, history ->
        affinities.firstOrNull()?.channelName
            ?: history.groupingBy { it.uploaderName }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val topChannelsList: StateFlow<List<ChannelStat>> = combine(
        libraryRepository.getChannelAffinitiesFlow(),
        libraryRepository.getHistory()
    ) { affinities, history ->
        if (affinities.isNotEmpty()) {
            val top = affinities.take(6)
            val maxScore = (top.maxOfOrNull { it.affinityScore } ?: 1f).coerceAtLeast(1f)
            top.map { entity ->
                val completionPct = if (entity.watchCount > 0 && entity.avgCompletionRatio > 0f) {
                    (entity.avgCompletionRatio * 100f).toInt().coerceIn(1, 100)
                } else null
                ChannelStat(
                    channelName = entity.channelName,
                    count = entity.watchCount,
                    percentage = (entity.affinityScore / maxScore).coerceIn(0.05f, 1f),
                    avgCompletionPercent = completionPct
                )
            }
        } else {
            val total = history.size
            if (total == 0) emptyList()
            else {
                history.groupingBy { it.uploaderName }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
                    .take(5)
                    .map { (channel, count) ->
                        ChannelStat(
                            channelName = channel,
                            count = count,
                            percentage = count.toFloat() / total
                        )
                    }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subtitleFontSize: StateFlow<Float> = preferencesManager.subtitleFontSize
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 16f)

    val subtitleBackgroundOpacity: StateFlow<Float> = preferencesManager.subtitleBackgroundOpacity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.65f)

    val appLanguage: StateFlow<String?> = preferencesManager.appLanguage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val contentCountry: StateFlow<String?> = preferencesManager.contentCountry
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val availableLocales = LocaleUtils.getAvailableLocales(context)

    fun setHistoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setHistoryEnabled(enabled)
        }
    }

    fun setSearchHistoryPaused(paused: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSearchHistoryPaused(paused)
        }
    }

    fun setPipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setPipEnabled(enabled)
        }
    }

    fun setBackgroundPlayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setBackgroundPlayEnabled(enabled)
        }
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoUpdateEnabled(enabled)
        }
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setDynamicColorEnabled(enabled)
        }
    }

    fun setBlockAiContentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setBlockAiContentEnabled(enabled)
        }
    }

    fun setHideViewCountsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setHideViewCountsEnabled(enabled)
        }
    }

    fun setHideLikeCountsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setHideLikeCountsEnabled(enabled)
        }
    }

    fun setHideSubscriberCountsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setHideSubscriberCountsEnabled(enabled)
        }
    }

    fun setHideCommentsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setHideCommentsEnabled(enabled)
        }
    }

    fun setHideHomeShortsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setHideHomeShortsEnabled(enabled)
        }
    }

    fun setAppThemeColor(colorName: String) {
        viewModelScope.launch {
            preferencesManager.setAppThemeColor(colorName)
        }
    }

    fun setAppThemeMode(mode: String) {
        viewModelScope.launch {
            preferencesManager.setAppThemeMode(mode)
        }
    }

    fun setPlayerGesturesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setPlayerGesturesEnabled(enabled)
        }
    }

    fun setInlinePlaybackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setInlinePlaybackEnabled(enabled)
        }
    }

    fun setSponsorBlockSkipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSponsorBlockSkipEnabled(enabled)
        }
    }

    fun setSponsorBlockFlagOnlyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSponsorBlockFlagOnlyEnabled(enabled)
        }
    }

    fun setRecommendationsPaused(paused: Boolean) {
        viewModelScope.launch {
            preferencesManager.setRecommendationsPaused(paused)
        }
    }

    fun setSubtitleFontSize(size: Float) {
        viewModelScope.launch {
            preferencesManager.setSubtitleFontSize(size)
        }
    }

    fun setSubtitleBackgroundOpacity(opacity: Float) {
        viewModelScope.launch {
            preferencesManager.setSubtitleBackgroundOpacity(opacity)
        }
    }

    fun setAppLanguage(tag: String?) {
        viewModelScope.launch {
            preferencesManager.setAppLanguage(tag)
            val appLocale: LocaleListCompat = if (tag == null) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(tag)
            }
            AppCompatDelegate.setApplicationLocales(appLocale)
        }
    }

    fun setContentCountry(countryCode: String?) {
        viewModelScope.launch {
            newPipeInitializer.updateContentCountry(countryCode)
            getRecommendationsUseCase.invalidateCache()
            preferencesManager.setContentCountry(countryCode)
        }
    }

    fun toggleManagedTopic(topic: CanonicalTopic, isSelected: Boolean) {
        viewModelScope.launch {
            if (isSelected) {
                updateUserInterestsUseCase.addExplicitTopic(topic, weight = 8.0f)
            } else {
                updateUserInterestsUseCase.removeTopic(topic.displayName)
            }
            getRecommendationsUseCase.invalidateCache()
        }
    }

    fun removeLearnedTopic(topicName: String) {
        viewModelScope.launch {
            updateUserInterestsUseCase.removeTopic(topicName)
            getRecommendationsUseCase.invalidateCache()
        }
    }

    fun clearLearnedInterests() {
        viewModelScope.launch {
            libraryRepository.clearAllInterests()
            getRecommendationsUseCase.invalidateCache()
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch {
            downloadRepository.clearAllDownloads()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepository.clearHistory()
        }
    }

    fun setSubscriptionNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSubscriptionNotificationsEnabled(enabled)
            val interval = preferencesManager.subscriptionCheckIntervalMinutes.first()
            notificationWorkScheduler.scheduleSubscriptionCheck(
                enabled = enabled,
                intervalMinutes = interval,
                updateExisting = false
            )
        }
    }

    fun setSubscriptionCheckIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            preferencesManager.setSubscriptionCheckIntervalMinutes(minutes)
            val enabled = preferencesManager.isSubscriptionNotificationsEnabled.first()
            if (enabled) {
                notificationWorkScheduler.scheduleSubscriptionCheck(
                    enabled = true,
                    intervalMinutes = minutes,
                    updateExisting = true
                )
            }
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            libraryRepository.clearSearchHistory()
        }
    }
}
