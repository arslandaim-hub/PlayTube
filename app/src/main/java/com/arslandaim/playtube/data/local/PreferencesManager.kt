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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
open class PreferencesManager @Inject constructor(@ApplicationContext context: Context) {
    private val dataStore = context.dataStore

    open val isHistoryEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[HISTORY_ENABLED] ?: true
        }

    open val isSearchHistoryPaused: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[SEARCH_HISTORY_PAUSED] ?: false
        }

    open val isShortsHistoryPaused: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[SHORTS_HISTORY_PAUSED] ?: false
        }

    open val isPipEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[PIP_ENABLED] ?: false
        }

    open val isBackgroundPlayEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[BACKGROUND_PLAY_ENABLED] ?: false
        }

    open val isSubtitlesEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[SUBTITLES_ENABLED] ?: false
        }

    open val isOnboardingCompleted: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[ONBOARDING_COMPLETED] ?: false
        }

    open val isSearchGridView: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[SEARCH_GRID_VIEW] ?: false
        }

    open val isAutoUpdateEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[AUTO_UPDATE_ENABLED] ?: false
        }

    open val lastNotifiedUpdateVersion: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[LAST_NOTIFIED_UPDATE_VERSION]
        }

    open val isSubscriptionNotificationsEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[SUBSCRIPTION_NOTIFICATIONS_ENABLED] ?: true
        }

    open val subscriptionCheckIntervalMinutes: Flow<Int> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[SUBSCRIPTION_CHECK_INTERVAL_MINUTES] ?: DEFAULT_SUBSCRIPTION_CHECK_INTERVAL_MINUTES
        }

    open val isDynamicColorEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[DYNAMIC_COLOR_ENABLED] ?: false
        }

    open val isBlockAiContentEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[BLOCK_AI_CONTENT_ENABLED] ?: true
        }

    open val isHideViewCountsEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[HIDE_VIEW_COUNTS] ?: false
        }

    open val isHideLikeCountsEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[HIDE_LIKE_COUNTS] ?: false
        }

    open val isHideSubscriberCountsEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[HIDE_SUBSCRIBER_COUNTS] ?: false
        }

    open val isHideCommentsEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[HIDE_COMMENTS] ?: false
        }

    open val appThemeColor: Flow<String> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[APP_THEME_COLOR] ?: "RED"
        }

    open val appThemeMode: Flow<String> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[APP_THEME_MODE] ?: "SYSTEM"
        }

    open val isRecommendationsPaused: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[RECOMMENDATIONS_PAUSED] ?: false
        }

    open val isAutoplayEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[AUTOPLAY_ENABLED] ?: true
        }

    open val isIncognitoMode: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[INCOGNITO_MODE] ?: false
        }

    open val isPlayerGesturesEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[PLAYER_GESTURES_ENABLED] ?: true
        }

    open val isInlinePlaybackEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[INLINE_PLAYBACK_ENABLED] ?: true
        }

    open val preferredSubtitleLanguage: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[PREFERRED_SUBTITLE_LANGUAGE]
        }

    open val preferredQuality: Flow<String> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }.map { preferences ->
            preferences[PREFERRED_QUALITY] ?: "Auto"
        }

    open val subtitleFontSize: Flow<Float> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[SUBTITLE_FONT_SIZE] ?: 16f
        }

    open val subtitleBackgroundOpacity: Flow<Float> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[SUBTITLE_BACKGROUND_OPACITY] ?: 0.65f
        }

    open val appLanguage: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[APP_LANGUAGE]
        }

    open val lastAppVersion: Flow<Int> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }.map { preferences ->
            preferences[LAST_APP_VERSION] ?: 0
        }

    open val lastPlayedVideoId: Flow<String?> = dataStore.data.map { it[LAST_PLAYED_VIDEO_ID] }
    open val lastPlayedPosition: Flow<Long> = dataStore.data.map { it[LAST_PLAYED_POSITION] ?: 0L }
    open val lastPlayedIsLocal: Flow<Boolean> = dataStore.data.map { it[LAST_PLAYED_IS_LOCAL] ?: false }

    open val playbackSpeed: Flow<Float> = dataStore.data.map { it[PLAYBACK_SPEED] ?: 1.0f }
    open val playbackPitch: Flow<Float> = dataStore.data.map { it[PLAYBACK_PITCH] ?: 1.0f }

    open val isProxyEnabled: Flow<Boolean> = dataStore.data.map { it[PROXY_ENABLED] ?: false }
    open val proxyHost: Flow<String> = dataStore.data.map { it[PROXY_HOST] ?: "" }
    open val proxyPort: Flow<Int> = dataStore.data.map { it[PROXY_PORT] ?: 8080 }
    open val repeatMode: Flow<String> = dataStore.data.map { it[REPEAT_MODE] ?: "OFF" }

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

    suspend fun setShortsHistoryPaused(paused: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHORTS_HISTORY_PAUSED] = paused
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

    suspend fun setProxySettings(enabled: Boolean, host: String, port: Int) {
        dataStore.edit { preferences ->
            preferences[PROXY_ENABLED] = enabled
            preferences[PROXY_HOST] = host
            preferences[PROXY_PORT] = port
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

    companion object {
        val HISTORY_ENABLED = booleanPreferencesKey("history_enabled")
        val SEARCH_HISTORY_PAUSED = booleanPreferencesKey("search_history_paused")
        val SHORTS_HISTORY_PAUSED = booleanPreferencesKey("shorts_history_paused")
        val PIP_ENABLED = booleanPreferencesKey("pip_enabled")
        val BACKGROUND_PLAY_ENABLED = booleanPreferencesKey("background_play_enabled")
        val SUBTITLES_ENABLED = booleanPreferencesKey("subtitles_enabled")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val SEARCH_GRID_VIEW = booleanPreferencesKey("search_grid_view")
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
        val APP_THEME_COLOR = stringPreferencesKey("app_theme_color")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val RECOMMENDATIONS_PAUSED = booleanPreferencesKey("recommendations_paused")
        val AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
        val INCOGNITO_MODE = booleanPreferencesKey("incognito_mode")
        val PLAYER_GESTURES_ENABLED = booleanPreferencesKey("player_gestures_enabled")
        val INLINE_PLAYBACK_ENABLED = booleanPreferencesKey("inline_playback_enabled")
        val PREFERRED_SUBTITLE_LANGUAGE = stringPreferencesKey("preferred_subtitle_language")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val SUBTITLE_FONT_SIZE = floatPreferencesKey("subtitle_font_size")
        val SUBTITLE_BACKGROUND_OPACITY = floatPreferencesKey("subtitle_background_opacity")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val LAST_APP_VERSION = intPreferencesKey("last_app_version")
        
        val LAST_PLAYED_VIDEO_ID = stringPreferencesKey("last_played_video_id")
        val LAST_PLAYED_POSITION = longPreferencesKey("last_played_position")
        val LAST_PLAYED_IS_LOCAL = booleanPreferencesKey("last_played_is_local")

        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val PLAYBACK_PITCH = floatPreferencesKey("playback_pitch")
        val REPEAT_MODE = stringPreferencesKey("repeat_mode")

        val PROXY_ENABLED = booleanPreferencesKey("proxy_enabled")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
    }
}
