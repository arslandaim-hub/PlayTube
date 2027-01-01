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
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.arslandaim.playtube.MainActivity
import com.arslandaim.playtube.R
import com.arslandaim.playtube.di.MusicPlayer
import com.arslandaim.playtube.ui.screens.music.player.MusicPlaybackManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Dedicated MediaSessionService for PlayTube Music background playback.
 * Completely independent from PlayTube's video [PlaybackService].
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class MusicPlaybackService : MediaSessionService() {

    @Inject
    @MusicPlayer
    lateinit var musicPlayer: ExoPlayer

    @Inject
    lateinit var musicPlaybackManager: MusicPlaybackManager

    private var mediaSession: MediaSession? = null

    companion object {
        const val CHANNEL_ID = "music_playback_channel"
        const val NOTIFICATION_ID = 1002
        const val EXTRA_OPEN_MUSIC_PLAYER = "OPEN_MUSIC_PLAYER"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.music_playback_channel)
            .setNotificationId(NOTIFICATION_ID)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_notification_playtube)
            }
        setMediaNotificationProvider(notificationProvider)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            putExtra(EXTRA_OPEN_MUSIC_PLAYER, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val forwardingPlayer = object : ForwardingPlayer(musicPlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .add(Player.COMMAND_STOP)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> musicPlaybackManager.queueManager.hasNext()
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> musicPlaybackManager.queueManager.hasPrevious()
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_STOP -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = musicPlaybackManager.queueManager.hasNext()

            override fun hasPreviousMediaItem(): Boolean = musicPlaybackManager.queueManager.hasPrevious()

            override fun seekToNext() {
                musicPlaybackManager.skipToNext(isAutoAdvance = false)
            }

            override fun seekToNextMediaItem() {
                musicPlaybackManager.skipToNext(isAutoAdvance = false)
            }

            override fun seekToPrevious() {
                musicPlaybackManager.skipToPrevious()
            }

            override fun seekToPreviousMediaItem() {
                musicPlaybackManager.skipToPrevious()
            }

            override fun play() {
                musicPlaybackManager.resume()
            }

            override fun pause() {
                musicPlaybackManager.pause()
            }

            override fun stop() {
                musicPlaybackManager.stopAndDismiss()
            }
        }

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setId("playtube_music_session")
            .setSessionActivity(pendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || (!player.isPlaying && player.playbackState != Player.STATE_BUFFERING)) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.music_playback_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.music_playback_channel_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
