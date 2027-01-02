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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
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
import java.util.IdentityHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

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
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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

        val forwardingPlayer = QueueForwardingPlayer(musicPlayer, musicPlaybackManager)

        val queueManager = musicPlaybackManager.queueManager
        serviceScope.launch {
            combine(
                queueManager.queue,
                queueManager.currentIndex,
                queueManager.repeatMode,
                queueManager.isAutoplayEnabled
            ) { _, _, _, _ ->
                queueManager.hasNext() to queueManager.hasPrevious()
            }
                .distinctUntilChanged()
                .collect {
                    forwardingPlayer.notifyQueueCommandsChanged()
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
        serviceScope.cancel()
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

    private class QueueForwardingPlayer(
        delegate: ExoPlayer,
        private val musicPlaybackManager: MusicPlaybackManager
    ) : ForwardingPlayer(delegate) {

        private val wrappedListeners = IdentityHashMap<Player.Listener, Player.Listener>()

        override fun addListener(listener: Player.Listener) {
            val wrapper = synchronized(wrappedListeners) {
                wrappedListeners.getOrPut(listener) {
                    QueueAwarePlayerListener(this, listener)
                }
            }
            super.addListener(wrapper)
        }

        override fun removeListener(listener: Player.Listener) {
            val wrapper = synchronized(wrappedListeners) {
                wrappedListeners.remove(listener)
            }
            super.removeListener(wrapper ?: listener)
        }

        fun notifyQueueCommandsChanged() {
            val snapshot = synchronized(wrappedListeners) {
                wrappedListeners.keys.toList()
            }
            if (snapshot.isEmpty()) return
            val commands = availableCommands
            val events = Player.Events(
                FlagSet.Builder().add(Player.EVENT_AVAILABLE_COMMANDS_CHANGED).build()
            )
            snapshot.forEach { listener ->
                listener.onAvailableCommandsChanged(commands)
                listener.onEvents(this, events)
            }
        }

        override fun getAvailableCommands(): Player.Commands {
            val canNext = musicPlaybackManager.queueManager.hasNext()
            val canPrev = musicPlaybackManager.queueManager.hasPrevious()
            return super.getAvailableCommands().buildUpon()
                .apply {
                    if (canNext) {
                        add(Player.COMMAND_SEEK_TO_NEXT)
                        add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    } else {
                        remove(Player.COMMAND_SEEK_TO_NEXT)
                        remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    }
                    if (canPrev) {
                        add(Player.COMMAND_SEEK_TO_PREVIOUS)
                        add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    } else {
                        remove(Player.COMMAND_SEEK_TO_PREVIOUS)
                        remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    }
                }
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

        override fun seekTo(positionMs: Long) {
            musicPlaybackManager.seekTo(positionMs)
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (mediaItemIndex > 0) {
                musicPlaybackManager.skipToNext(isAutoAdvance = false)
            } else {
                musicPlaybackManager.seekTo(positionMs)
            }
        }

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

    private class QueueAwarePlayerListener(
        private val forwardingPlayer: Player,
        private val delegate: Player.Listener
    ) : Player.Listener {

        override fun onEvents(player: Player, events: Player.Events) {
            delegate.onEvents(forwardingPlayer, events)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            delegate.onTimelineChanged(timeline, reason)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            delegate.onMediaItemTransition(mediaItem, reason)
        }

        override fun onTracksChanged(tracks: Tracks) {
            delegate.onTracksChanged(tracks)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            delegate.onMediaMetadataChanged(mediaMetadata)
        }

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
            delegate.onPlaylistMetadataChanged(mediaMetadata)
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            delegate.onIsLoadingChanged(isLoading)
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Media3")
        override fun onLoadingChanged(isLoading: Boolean) {
            delegate.onLoadingChanged(isLoading)
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            delegate.onAvailableCommandsChanged(forwardingPlayer.availableCommands)
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            delegate.onTrackSelectionParametersChanged(parameters)
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Media3")
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) {
            delegate.onPlayerStateChanged(playWhenReady, playbackState)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            delegate.onPlaybackStateChanged(playbackState)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            delegate.onPlayWhenReadyChanged(playWhenReady, reason)
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            delegate.onIsPlayingChanged(isPlaying)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            delegate.onRepeatModeChanged(repeatMode)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)
        }

        override fun onPlayerError(error: PlaybackException) {
            delegate.onPlayerError(error)
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            delegate.onPlayerErrorChanged(error)
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Media3")
        override fun onPositionDiscontinuity(reason: Int) {
            delegate.onPositionDiscontinuity(reason)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            delegate.onPlaybackParametersChanged(playbackParameters)
        }

        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
            delegate.onSeekBackIncrementChanged(seekBackIncrementMs)
        }

        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
            delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)
        }

        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) {
            delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            delegate.onVideoSizeChanged(videoSize)
        }

        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            delegate.onSurfaceSizeChanged(width, height)
        }

        override fun onRenderedFirstFrame() {
            delegate.onRenderedFirstFrame()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            delegate.onAudioSessionIdChanged(audioSessionId)
        }

        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) {
            delegate.onAudioAttributesChanged(audioAttributes)
        }

        override fun onVolumeChanged(volume: Float) {
            delegate.onVolumeChanged(volume)
        }

        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {
            delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Media3")
        override fun onCues(cues: List<Cue>) {
            delegate.onCues(cues)
        }

        override fun onCues(cueGroup: CueGroup) {
            delegate.onCues(cueGroup)
        }

        override fun onMetadata(metadata: Metadata) {
            delegate.onMetadata(metadata)
        }

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            delegate.onDeviceInfoChanged(deviceInfo)
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            delegate.onDeviceVolumeChanged(volume, muted)
        }
    }
}
