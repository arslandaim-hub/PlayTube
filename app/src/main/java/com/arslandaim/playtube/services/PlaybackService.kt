/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.arslandaim.playtube.MainActivity
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.PreferencesManager
import com.arslandaim.playtube.ui.screens.player.QueueManager
import com.arslandaim.playtube.ui.screens.player.shouldAllowBackgroundPlayback
import com.arslandaim.playtube.utils.PTLog
import com.google.common.collect.ImmutableList
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var player: ExoPlayer
    @Inject lateinit var preferencesManager: PreferencesManager
    @Inject lateinit var queueManager: QueueManager
    @Inject lateinit var playbackManager: com.arslandaim.playtube.ui.screens.player.PlaybackManager
    @Inject lateinit var shortsRepository: com.arslandaim.playtube.domain.repository.ShortsRepository
    
    private var mediaSession: MediaSession? = null
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    private var isBackgroundPlayEnabled = false

    companion object {
        const val CHANNEL_ID = "playback_channel"
        const val NOTIFICATION_ID = 1001 
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        
        isBackgroundPlayEnabled = playbackManager.isAudioOnlyMode.value
        createNotificationChannel()

        // Custom Notification Provider guarded so async artwork callbacks cannot post notifications
        // after background play / audio-only mode has been disabled.
        val baseNotificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.background_play)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        val notificationProvider = GuardedMediaNotificationProvider(
            delegate = baseNotificationProvider,
        ) { isBackgroundPlayEnabled }
        
        setMediaNotificationProvider(notificationProvider)

        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            putExtra("OPEN_PLAYER", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // We wrap the player in a ForwardingPlayer to handle Skip commands
        val forwardingPlayer = object : androidx.media3.common.ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .add(Player.COMMAND_STOP)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_STOP -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun seekToNext() {
                queueManager.skipToNext()
            }

            override fun seekToPrevious() {
                queueManager.skipToPrevious()
            }

            override fun play() {
                playbackManager.resume()
            }

            override fun pause() {
                playbackManager.pause()
            }

            override fun stop() {
                playbackManager.stop()
            }
        }

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(pendingIntent!!)
            .setCallback(MediaSessionCallback())
            .build()
            
        // Keep foreground playback active when Background Play is enabled OR Audio-Only mode is active
        serviceScope.launch {
            combine(
                preferencesManager.isBackgroundPlayEnabled,
                playbackManager.isAudioOnlyMode
            ) { backgroundPlaySetting, audioOnlyMode ->
                shouldAllowBackgroundPlayback(
                    isBackgroundPlaySettingEnabled = backgroundPlaySetting,
                    isAudioOnlyMode = audioOnlyMode
                )
            }
                .distinctUntilChanged()
                .collectLatest { enabled ->
                    isBackgroundPlayEnabled = enabled
                    if (enabled) {
                        triggerNotificationUpdate()
                    } else {
                        clearPlaybackNotification()
                    }
                }
        }
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (!isBackgroundPlayEnabled) {
            clearPlaybackNotification()
            return
        }
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    private fun clearPlaybackNotification() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
    }

    private inner class MediaSessionCallback : MediaSession.Callback {
        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            super.onPostConnect(session, controller)
            PTLog.d("PlaybackService", "Controller connected: ${controller.packageName}")
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        shortsRepository.markSessionStale()
        val player = mediaSession?.player
        // Only keep the service alive if background play is permitted and playback is active
        if (!isBackgroundPlayEnabled ||
            player == null ||
            (!player.isPlaying && player.playbackState != androidx.media3.common.Player.STATE_BUFFERING)
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        playbackManager.release()
        serviceJob.cancel()
        mediaSession?.run {
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = getString(R.string.background_play)
            val descriptionText = getString(R.string.background_play_desc)
            val importance = NotificationManager.IMPORTANCE_LOW 
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
}

/**
 * Wraps a [MediaNotification.Provider] so asynchronous notification refresh callbacks (such as
 * delayed artwork bitmap loads) are dropped whenever background playback is not permitted.
 */
@OptIn(UnstableApi::class)
internal class GuardedMediaNotificationProvider(
    private val delegate: MediaNotification.Provider,
    private val isNotificationAllowed: () -> Boolean
) : MediaNotification.Provider {

    override fun createNotification(
        mediaSession: MediaSession,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        return delegate.createNotification(
            mediaSession,
            mediaButtonPreferences,
            actionFactory
        ) { updatedNotification ->
            if (isNotificationAllowed()) {
                onNotificationChangedCallback.onNotificationChanged(updatedNotification)
            }
        }
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle
    ): Boolean = delegate.handleCustomCommand(session, action, extras)

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
        delegate.notificationChannelInfo
}
