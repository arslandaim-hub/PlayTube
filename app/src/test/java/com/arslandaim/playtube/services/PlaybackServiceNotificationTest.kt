/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.services

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.arslandaim.playtube.ui.screens.player.shouldAllowBackgroundPlayback
import com.google.common.collect.ImmutableList
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(UnstableApi::class)
class PlaybackServiceNotificationTest {

    @Test
    fun `GuardedMediaNotificationProvider forwards async callbacks only when allowed`() {
        val delegate = mockk<MediaNotification.Provider>()
        val session = mockk<MediaSession>(relaxed = true)
        val actionFactory = mockk<MediaNotification.ActionFactory>(relaxed = true)
        val outerCallback = mockk<MediaNotification.Provider.Callback>(relaxed = true)
        val initialNotification = mockk<MediaNotification>(relaxed = true)
        val updatedNotification = mockk<MediaNotification>(relaxed = true)
        val innerCallbackSlot = slot<MediaNotification.Provider.Callback>()

        every {
            delegate.createNotification(
                session,
                ImmutableList.of(),
                actionFactory,
                capture(innerCallbackSlot),
            )
        } returns initialNotification

        var allowed = true
        val provider = GuardedMediaNotificationProvider(delegate = delegate) { allowed }

        val result = provider.createNotification(
            session,
            ImmutableList.of(),
            actionFactory,
            outerCallback,
        )
        assertSame(initialNotification, result)

        // While background playback is allowed, delayed artwork callback updates the notification.
        innerCallbackSlot.captured.onNotificationChanged(updatedNotification)
        verify(exactly = 1) { outerCallback.onNotificationChanged(updatedNotification) }

        // Once background playback is disabled (e.g., Audio-Only exited), late callbacks are dropped.
        allowed = false
        innerCallbackSlot.captured.onNotificationChanged(updatedNotification)
        verify(exactly = 1) { outerCallback.onNotificationChanged(updatedNotification) }
    }

    @Test
    fun `GuardedMediaNotificationProvider blocks async callbacks when initially disallowed`() {
        val delegate = mockk<MediaNotification.Provider>()
        val session = mockk<MediaSession>(relaxed = true)
        val actionFactory = mockk<MediaNotification.ActionFactory>(relaxed = true)
        val outerCallback = mockk<MediaNotification.Provider.Callback>(relaxed = true)
        val initialNotification = mockk<MediaNotification>(relaxed = true)
        val updatedNotification = mockk<MediaNotification>(relaxed = true)
        val innerCallbackSlot = slot<MediaNotification.Provider.Callback>()

        every {
            delegate.createNotification(
                session,
                ImmutableList.of(),
                actionFactory,
                capture(innerCallbackSlot),
            )
        } returns initialNotification

        val provider = GuardedMediaNotificationProvider(delegate = delegate) { false }

        provider.createNotification(session, ImmutableList.of(), actionFactory, outerCallback)
        innerCallbackSlot.captured.onNotificationChanged(updatedNotification)

        verify(exactly = 0) { outerCallback.onNotificationChanged(any()) }
    }

    @Test
    fun `GuardedMediaNotificationProvider delegates channel info and custom commands`() {
        val delegate = mockk<MediaNotification.Provider>()
        val session = mockk<MediaSession>(relaxed = true)
        val extras = mockk<Bundle>(relaxed = true)
        val channelInfo = MediaNotification.Provider.NotificationChannelInfo(
            PlaybackService.CHANNEL_ID,
            "Background Play",
        )

        every { delegate.notificationChannelInfo } returns channelInfo
        every { delegate.handleCustomCommand(session, "CUSTOM_ACTION", extras) } returns true

        val provider = GuardedMediaNotificationProvider(delegate = delegate) { false }

        assertSame(channelInfo, provider.notificationChannelInfo)
        assertTrue(provider.handleCustomCommand(session, "CUSTOM_ACTION", extras))
    }

    @Test
    fun `distinct combined background playback flow ignores repeated DataStore emissions`() = runBlocking {
        // Simulate raw DataStore (replay = 1) re-emitting false whenever unrelated keys change
        val rawSettingEmissions = MutableSharedFlow<Boolean>(replay = 1, extraBufferCapacity = 8)
        val audioOnlyMode = MutableStateFlow(value = false)

        val observed = mutableListOf<Boolean>()
        val stepSignals = List(4) { CompletableDeferred<Unit>() }
        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            combine(
                rawSettingEmissions.distinctUntilChanged(),
                audioOnlyMode,
            ) { settingEnabled, audioOnly ->
                shouldAllowBackgroundPlayback(
                    isBackgroundPlaySettingEnabled = settingEnabled,
                    isAudioOnlyMode = audioOnly,
                )
            }
                .distinctUntilChanged()
                .collect { value ->
                    observed.add(value)
                    stepSignals.getOrNull(observed.lastIndex)?.complete(Unit)
                }
        }

        withTimeout(2.seconds) {
            rawSettingEmissions.emit(false) // initial setting: OFF
            stepSignals[0].await()

            rawSettingEmissions.emit(false) // simulated saveWatchProgress() write at 5s
            rawSettingEmissions.emit(false) // simulated saveWatchProgress() write at 10s

            // Enter Audio-Only -> transitions to true
            audioOnlyMode.value = true
            stepSignals[1].await()

            rawSettingEmissions.emit(false) // watch progress write while Audio-Only active

            // Exit Audio-Only back to full-screen video -> transitions back to false
            audioOnlyMode.value = false
            stepSignals[2].await()

            // Enable Background Play in settings -> transitions to true
            rawSettingEmissions.emit(true)
            stepSignals[3].await()
        }

        collectJob.cancel()

        assertEquals(listOf(false, true, false, true), observed)
    }
}
