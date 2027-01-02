/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
open class PreferencesManager @Inject constructor(@ApplicationContext context: Context) {
    private val dataStore = context.dataStore

    /**
     * Unified DataStore stream that recovers gracefully from IOException across every preference.
     */
    private val safeData: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    open val isHistoryEnabled: Flow<Boolean> = safeData.map { it[HISTORY_ENABLED] ?: true }
    open val isSearchHistoryPaused: Flow<Boolean> = safeData.map { it[SEARCH_HISTORY_PAUSED] ?: false }
    open val isPipEnabled: Flow<Boolean> = safeData.map { it[PIP_ENABLED] ?: false }
    open val isBackgroundPlayEnabled: Flow<Boolean> =
        safeData.map { it[BACKGROUND_PLAY_ENABLED] ?: false }.distinctUntilChanged()
    open val isSubtitlesEnabled: Flow<Boolean> = safeData.map { it[SUBTITLES_ENABLED] ?: false }
    open val isOnboardingCompleted: Flow<Boolean> = safeData.map { it[ONBOARDING_COMPLETED] ?: false }
    open val isSearchGridView: Flow<Boolean> = safeData.map { it[SEARCH_GRID_VIEW] ?: false }
    open val isRelatedVideosCompact: Flow<Boolean> = safeData.map { it[RELATED_VIDEOS_COMPACT] ?: true }
    open val isAutoUpdateEnabled: Flow<Boolean> = safeData.map { it[AUTO_UPDATE_ENABLED] ?: false }
    open val lastNotifiedUpdateVersion: Flow<String?> = safeData.map { it[LAST_NOTIFIED_UPDATE_VERSION] }
    open val isSubscriptionNotificationsEnabled: Flow<Boolean> =
        safeData.map { it[SUBSCRIPTION_NOTIFICATIONS_ENABLED] ?: true }
    open val subscriptionCheckIntervalMinutes: Flow<Int> =
        safeData.map { it[SUBSCRIPTION_CHECK_INTERVAL_MINUTES] ?: DEFAULT_SUBSCRIPTION_CHECK_INTERVAL_MINUTES }
    open val isDynamicColorEnabled: Flow<Boolean> = safeData.map { it[DYNAMIC_COLOR_ENABLED] ?: false }
    open val isBlockAiContentEnabled: Flow<Boolean> = safeData.map { it[BLOCK_AI_CONTENT_ENABLED] ?: false }
    open val isHideViewCountsEnabled: Flow<Boolean> = safeData.map { it[HIDE_VIEW_COUNTS] ?: false }
    open val isHideLikeCountsEnabled: Flow<Boolean> = safeData.map { it[HIDE_LIKE_COUNTS] ?: false }
    open val isHideSubscriberCountsEnabled: Flow<Boolean> = safeData.map { it[HIDE_SUBSCRIBER_COUNTS] ?: false }
    open val isHideCommentsEnabled: Flow<Boolean> = safeData.map { it[HIDE_COMMENTS] ?: false }
    open val isHideHomeShortsEnabled: Flow<Boolean> =
        safeData.map { it[HIDE_HOME_SHORTS] ?: false }.distinctUntilChanged()
    open val appThemeColor: Flow<String> = safeData.map { it[APP_THEME_COLOR] ?: "RED" }
    open val appThemeMode: Flow<String> = safeData.map { it[APP_THEME_MODE] ?: "SYSTEM" }
    open val isRecommendationsPaused: Flow<Boolean> = safeData.map { it[RECOMMENDATIONS_PAUSED] ?: false }
    open val isAutoplayEnabled: Flow<Boolean> = safeData.map { it[AUTOPLAY_ENABLED] ?: true }
    open val isIncognitoMode: Flow<Boolean> = safeData.map { it[INCOGNITO_MODE] ?: false }
    open val isPlayerGesturesEnabled: Flow<Boolean> = safeData.map { it[PLAYER_GESTURES_ENABLED] ?: true }
    open val isInlinePlaybackEnabled: Flow<Boolean> = safeData.map { it[INLINE_PLAYBACK_ENABLED] ?: true }
    open val isSponsorBlockSkipEnabled: Flow<Boolean> =
        safeData.map { it[SPONSOR_BLOCK_SKIP_ENABLED] ?: true }.distinctUntilChanged()
    open val isSponsorBlockFlagOnlyEnabled: Flow<Boolean> =
        safeData.map { it[SPONSOR_BLOCK_FLAG_ONLY_ENABLED] ?: false }.distinctUntilChanged()
    open val isSponsorBlockFlagPillVisible: Flow<Boolean> =
        safeData.map { it[SPONSOR_BLOCK_FLAG_PILL_VISIBLE] ?: true }.distinctUntilChanged()
    open val preferredSubtitleLanguage: Flow<String?> = safeData.map { it[PREFERRED_SUBTITLE_LANGUAGE] }
    open val preferredQuality: Flow<String> = safeData.map { it[PREFERRED_QUALITY] ?: "Auto" }
    open val subtitleFontSize: Flow<Float> = safeData.map { it[SUBTITLE_FONT_SIZE] ?: 16f }
    open val subtitleBackgroundOpacity: Flow<Float> = safeData.map { it[SUBTITLE_BACKGROUND_OPACITY] ?: 0.65f }
    open val appLanguage: Flow<String?> = safeData.map { it[APP_LANGUAGE] }
    open val contentCountry: Flow<String?> = safeData.map { it[CONTENT_COUNTRY] }
    open val lastAppVersion: Flow<Int> = safeData.map { it[LAST_APP_VERSION] ?: 0 }

    open val lastPlayedVideoId: Flow<String?> = safeData.map { it[LAST_PLAYED_VIDEO_ID] }
    open val lastPlayedPosition: Flow<Long> = safeData.map { it[LAST_PLAYED_POSITION] ?: 0L }
    open val lastPlayedIsLocal: Flow<Boolean> = safeData.map { it[LAST_PLAYED_IS_LOCAL] ?: false }

    open val playbackSpeed: Flow<Float> = safeData.map { it[PLAYBACK_SPEED] ?: 1.0f }
    open val playbackPitch: Flow<Float> = safeData.map { it[PLAYBACK_PITCH] ?: 1.0f }
    open val repeatMode: Flow<String> = safeData.map { it[REPEAT_MODE] ?: "OFF" }

    // --- PlayTube Music Preferences (isolated from video playback settings) ---
    open val musicStreamingQuality: Flow<String> =
        safeData.map { it[MUSIC_STREAMING_QUALITY] ?: "HIGH" }.distinctUntilChanged()
    open val musicDownloadQuality: Flow<String> =
        safeData.map { it[MUSIC_DOWNLOAD_QUALITY] ?: "HIGH" }.distinctUntilChanged()
    open val isMusicWifiOnlyDownloads: Flow<Boolean> =
        safeData.map { it[MUSIC_WIFI_ONLY_DOWNLOADS] ?: false }.distinctUntilChanged()
    open val isMusicAutoplayEnabled: Flow<Boolean> =
        safeData.map { it[MUSIC_AUTOPLAY_ENABLED] ?: true }.distinctUntilChanged()
    open val isMusicSkipSilenceEnabled: Flow<Boolean> =
        safeData.map { it[MUSIC_SKIP_SILENCE] ?: false }.distinctUntilChanged()
    open val isMusicLoudnessNormalizationEnabled: Flow<Boolean> =
        safeData.map { it[MUSIC_LOUDNESS_NORMALIZATION] ?: false }.distinctUntilChanged()
    open val isMusicHistoryPaused: Flow<Boolean> =
        safeData.map { it[MUSIC_HISTORY_PAUSED] ?: false }.distinctUntilChanged()
    open val isMusicAmoledDynamicColorEnabled: Flow<Boolean> =
        safeData.map { it[MUSIC_AMOLED_DYNAMIC_COLOR] ?: true }.distinctUntilChanged()

    suspend fun setHistoryEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HISTORY_ENABLED] = enabled
        }
    }

    suspend fun setSearchHistoryPaused(paused: Boolean) {
        dataStore.edit { preferences ->
            preferences[SEARCH_HISTORY_PAUSED] = paused
        }
    }

    suspend fun setPipEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PIP_ENABLED] = enabled
        }
    }

    suspend fun setBackgroundPlayEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[BACKGROUND_PLAY_ENABLED] = enabled
        }
    }

    suspend fun setSubtitlesEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SUBTITLES_ENABLED] = enabled
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { preferences ->
            preferences[ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setSearchGridView(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SEARCH_GRID_VIEW] = enabled
        }
    }

    suspend fun setRelatedVideosCompact(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[RELATED_VIDEOS_COMPACT] = enabled
        }
    }

    suspend fun setAutoUpdateEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[AUTO_UPDATE_ENABLED] = enabled
        }
    }

    suspend fun setLastNotifiedUpdateVersion(version: String) {
        dataStore.edit { preferences ->
            preferences[LAST_NOTIFIED_UPDATE_VERSION] = version
        }
    }

    suspend fun setSubscriptionNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SUBSCRIPTION_NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setSubscriptionCheckIntervalMinutes(minutes: Int) {
        dataStore.edit { preferences ->
            preferences[SUBSCRIPTION_CHECK_INTERVAL_MINUTES] = minutes.coerceAtLeast(15)
        }
    }

    suspend fun setDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[DYNAMIC_COLOR_ENABLED] = enabled
        }
    }

    suspend fun setBlockAiContentEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[BLOCK_AI_CONTENT_ENABLED] = enabled
        }
    }

    suspend fun setAppThemeColor(colorName: String) {
        dataStore.edit { preferences ->
            preferences[APP_THEME_COLOR] = colorName
        }
    }

    suspend fun setAppThemeMode(mode: String) {
        dataStore.edit { preferences ->
            preferences[APP_THEME_MODE] = mode
        }
    }

    suspend fun setRecommendationsPaused(paused: Boolean) {
        dataStore.edit { preferences ->
            preferences[RECOMMENDATIONS_PAUSED] = paused
        }
    }

    suspend fun setAutoplayEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[AUTOPLAY_ENABLED] = enabled
        }
    }

    suspend fun setIncognitoMode(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[INCOGNITO_MODE] = enabled
        }
    }

    suspend fun setPlayerGesturesEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PLAYER_GESTURES_ENABLED] = enabled
        }
    }

    suspend fun setInlinePlaybackEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[INLINE_PLAYBACK_ENABLED] = enabled
        }
    }

    suspend fun setPreferredSubtitleLanguage(language: String?) {
        dataStore.edit { preferences ->
            if (language == null) preferences.remove(PREFERRED_SUBTITLE_LANGUAGE)
            else preferences[PREFERRED_SUBTITLE_LANGUAGE] = language
        }
    }

    suspend fun setPreferredQuality(quality: String) {
        dataStore.edit { preferences ->
            preferences[PREFERRED_QUALITY] = quality
        }
    }

    suspend fun setSubtitleFontSize(size: Float) {
        dataStore.edit { preferences ->
            preferences[SUBTITLE_FONT_SIZE] = size
        }
    }

    suspend fun setSubtitleBackgroundOpacity(opacity: Float) {
        dataStore.edit { preferences ->
            preferences[SUBTITLE_BACKGROUND_OPACITY] = opacity
        }
    }

    suspend fun setAppLanguage(tag: String?) {
        dataStore.edit { preferences ->
            if (tag == null) preferences.remove(APP_LANGUAGE)
            else preferences[APP_LANGUAGE] = tag
        }
    }

    suspend fun setContentCountry(countryCode: String?) {
        val normalized = normalizeCountryCode(countryCode)
        dataStore.edit { preferences ->
            if (normalized == null) preferences.remove(CONTENT_COUNTRY)
            else preferences[CONTENT_COUNTRY] = normalized
        }
    }

    suspend fun setLastAppVersion(version: Int) {
        dataStore.edit { preferences ->
            preferences[LAST_APP_VERSION] = version
        }
    }

    suspend fun setLastPlayedSession(videoId: String, position: Long, isLocal: Boolean) {
        dataStore.edit { preferences ->
            preferences[LAST_PLAYED_VIDEO_ID] = videoId
            preferences[LAST_PLAYED_POSITION] = position
            preferences[LAST_PLAYED_IS_LOCAL] = isLocal
        }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        dataStore.edit { preferences ->
            preferences[PLAYBACK_SPEED] = speed
        }
    }

    suspend fun setPlaybackPitch(pitch: Float) {
        dataStore.edit { preferences ->
            preferences[PLAYBACK_PITCH] = pitch
        }
    }

    suspend fun setRepeatMode(mode: String) {
        dataStore.edit { preferences ->
            preferences[REPEAT_MODE] = mode
        }
    }

    suspend fun setHideViewCountsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HIDE_VIEW_COUNTS] = enabled
        }
    }

    suspend fun setHideLikeCountsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HIDE_LIKE_COUNTS] = enabled
        }
    }

    suspend fun setHideSubscriberCountsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HIDE_SUBSCRIBER_COUNTS] = enabled
        }
    }

    suspend fun setHideCommentsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HIDE_COMMENTS] = enabled
        }
    }

    suspend fun setHideHomeShortsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[HIDE_HOME_SHORTS] = enabled
        }
    }

    suspend fun setMusicStreamingQuality(quality: String) {
        dataStore.edit { preferences ->
            preferences[MUSIC_STREAMING_QUALITY] = quality
        }
    }

    suspend fun setMusicDownloadQuality(quality: String) {
        dataStore.edit { preferences ->
            preferences[MUSIC_DOWNLOAD_QUALITY] = quality
        }
    }

    suspend fun setMusicWifiOnlyDownloads(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[MUSIC_WIFI_ONLY_DOWNLOADS] = enabled
        }
    }

    suspend fun setMusicAutoplayEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[MUSIC_AUTOPLAY_ENABLED] = enabled
        }
    }

    suspend fun setMusicSkipSilenceEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[MUSIC_SKIP_SILENCE] = enabled
        }
    }

    suspend fun setMusicLoudnessNormalizationEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[MUSIC_LOUDNESS_NORMALIZATION] = enabled
        }
    }

    suspend fun setMusicHistoryPaused(paused: Boolean) {
        dataStore.edit { preferences ->
            preferences[MUSIC_HISTORY_PAUSED] = paused
        }
    }

    suspend fun setMusicAmoledDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[MUSIC_AMOLED_DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun setSponsorBlockSkipEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SPONSOR_BLOCK_SKIP_ENABLED] = enabled
            if (enabled) {
                preferences[SPONSOR_BLOCK_FLAG_ONLY_ENABLED] = false
            }
        }
    }

    suspend fun setSponsorBlockFlagOnlyEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SPONSOR_BLOCK_FLAG_ONLY_ENABLED] = enabled
            if (enabled) {
                preferences[SPONSOR_BLOCK_SKIP_ENABLED] = false
            }
        }
    }

    suspend fun setSponsorBlockFlagPillVisible(visible: Boolean) {
        dataStore.edit { preferences ->
            preferences[SPONSOR_BLOCK_FLAG_PILL_VISIBLE] = visible
        }
    }

    companion object {
        val HISTORY_ENABLED = booleanPreferencesKey("history_enabled")
        val SEARCH_HISTORY_PAUSED = booleanPreferencesKey("search_history_paused")
        val PIP_ENABLED = booleanPreferencesKey("pip_enabled")
        val BACKGROUND_PLAY_ENABLED = booleanPreferencesKey("background_play_enabled")
        val SUBTITLES_ENABLED = booleanPreferencesKey("subtitles_enabled")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val SEARCH_GRID_VIEW = booleanPreferencesKey("search_grid_view")
        val RELATED_VIDEOS_COMPACT = booleanPreferencesKey("related_videos_compact")
        val AUTO_UPDATE_ENABLED = booleanPreferencesKey("auto_update_enabled")
        val LAST_NOTIFIED_UPDATE_VERSION = stringPreferencesKey("last_notified_update_version")
        val SUBSCRIPTION_NOTIFICATIONS_ENABLED = booleanPreferencesKey("subscription_notifications_enabled")
        val SUBSCRIPTION_CHECK_INTERVAL_MINUTES = intPreferencesKey("subscription_check_interval_minutes")
        const val DEFAULT_SUBSCRIPTION_CHECK_INTERVAL_MINUTES = 30
        val DYNAMIC_COLOR_ENABLED = booleanPreferencesKey("dynamic_color_enabled")
        val BLOCK_AI_CONTENT_ENABLED = booleanPreferencesKey("block_ai_content_enabled")
        val HIDE_VIEW_COUNTS = booleanPreferencesKey("hide_view_counts")
        val HIDE_LIKE_COUNTS = booleanPreferencesKey("hide_like_counts")
        val HIDE_SUBSCRIBER_COUNTS = booleanPreferencesKey("hide_subscriber_counts")
        val HIDE_COMMENTS = booleanPreferencesKey("hide_comments")
        val HIDE_HOME_SHORTS = booleanPreferencesKey("hide_home_shorts")
        val APP_THEME_COLOR = stringPreferencesKey("app_theme_color")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val RECOMMENDATIONS_PAUSED = booleanPreferencesKey("recommendations_paused")
        val AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
        val INCOGNITO_MODE = booleanPreferencesKey("incognito_mode")
        val PLAYER_GESTURES_ENABLED = booleanPreferencesKey("player_gestures_enabled")
        val INLINE_PLAYBACK_ENABLED = booleanPreferencesKey("inline_playback_enabled")
        val SPONSOR_BLOCK_SKIP_ENABLED = booleanPreferencesKey("sponsor_block_skip_enabled")
        val SPONSOR_BLOCK_FLAG_ONLY_ENABLED = booleanPreferencesKey("sponsor_block_flag_only_enabled")
        val SPONSOR_BLOCK_FLAG_PILL_VISIBLE = booleanPreferencesKey("sponsor_block_flag_pill_visible")
        val PREFERRED_SUBTITLE_LANGUAGE = stringPreferencesKey("preferred_subtitle_language")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val SUBTITLE_FONT_SIZE = floatPreferencesKey("subtitle_font_size")
        val SUBTITLE_BACKGROUND_OPACITY = floatPreferencesKey("subtitle_background_opacity")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val CONTENT_COUNTRY = stringPreferencesKey("content_country")
        val LAST_APP_VERSION = intPreferencesKey("last_app_version")

        val LAST_PLAYED_VIDEO_ID = stringPreferencesKey("last_played_video_id")
        val LAST_PLAYED_POSITION = longPreferencesKey("last_played_position")
        val LAST_PLAYED_IS_LOCAL = booleanPreferencesKey("last_played_is_local")

        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val PLAYBACK_PITCH = floatPreferencesKey("playback_pitch")
        val REPEAT_MODE = stringPreferencesKey("repeat_mode")

        val MUSIC_STREAMING_QUALITY = stringPreferencesKey("music_streaming_quality")
        val MUSIC_DOWNLOAD_QUALITY = stringPreferencesKey("music_download_quality")
        val MUSIC_WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("music_wifi_only_downloads")
        val MUSIC_AUTOPLAY_ENABLED = booleanPreferencesKey("music_autoplay_enabled")
        val MUSIC_SKIP_SILENCE = booleanPreferencesKey("music_skip_silence")
        val MUSIC_LOUDNESS_NORMALIZATION = booleanPreferencesKey("music_loudness_normalization")
        val MUSIC_HISTORY_PAUSED = booleanPreferencesKey("music_history_paused")
        val MUSIC_AMOLED_DYNAMIC_COLOR = booleanPreferencesKey("music_amoled_dynamic_color")

        const val FALLBACK_CONTENT_COUNTRY = "US"

        fun normalizeCountryCode(code: String?): String? {
            val trimmed = code?.trim()?.uppercase(Locale.ROOT) ?: return null
            return if (trimmed.length == 2 && trimmed.all { it in 'A'..'Z' }) trimmed else null
        }

        fun resolveContentCountryCode(
            savedCode: String?,
            defaultLocaleCountry: String = Locale.getDefault().country
        ): String {
            return normalizeCountryCode(savedCode)
                ?: normalizeCountryCode(defaultLocaleCountry)
                ?: FALLBACK_CONTENT_COUNTRY
        }
    }
}
