package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.app.Notification
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.SleepNoisePreset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SleepSoundServiceTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val controller = Robolectric.buildService(SleepSoundService::class.java).create()

    @After
    fun tearDown() {
        controller.destroy()
    }

    @Test
    fun `start promotes to foreground with sleep icon, stop action, and active preset`() {
        val start = Intent(context, SleepSoundService::class.java)
            .setAction(SleepSoundService.ACTION_START)
            .putExtra(SleepSoundService.EXTRA_PRESET_KEY, SleepNoisePreset.RAIN.key)
            .putExtra(SleepSoundService.EXTRA_FADE_MINUTES, 30)
            .putExtra(SleepSoundService.EXTRA_FADE_SECONDS, 60)

        controller.get().onStartCommand(start, 0, 1)

        val shadowService = shadowOf(controller.get())
        val notification = shadowService.lastForegroundNotification
        assertNotNull(notification)
        assertEquals(SleepSoundService.NOTIFICATION_ID, shadowService.lastForegroundNotificationId)
        assertEquals(R.drawable.ic_notif_sleep_sound, notification.smallIcon.resId)
        assertEquals("Rain", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(1, notification.actions.size)
        val stopIntent = shadowOf(notification.actions.single().actionIntent).savedIntent
        assertEquals(SleepSoundService.ACTION_STOP, stopIntent.action)
        assertEquals(SleepNoisePreset.RAIN.key, SleepSoundService.activePresetKey.value)
    }

    @Test
    fun `stop clears active preset and stops the foreground service`() {
        val start = Intent(context, SleepSoundService::class.java)
            .setAction(SleepSoundService.ACTION_START)
            .putExtra(SleepSoundService.EXTRA_PRESET_KEY, SleepNoisePreset.OCEAN.key)
            .putExtra(SleepSoundService.EXTRA_FADE_MINUTES, 0)
            .putExtra(SleepSoundService.EXTRA_FADE_SECONDS, 60)
        controller.get().onStartCommand(start, 0, 1)

        val stop = Intent(context, SleepSoundService::class.java)
            .setAction(SleepSoundService.ACTION_STOP)
        controller.get().onStartCommand(stop, 0, 2)

        assertEquals("", SleepSoundService.activePresetKey.value)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `missing preset stops cleanly without foreground crash`() {
        val badStart = Intent(context, SleepSoundService::class.java)
            .setAction(SleepSoundService.ACTION_START)

        controller.get().onStartCommand(badStart, 0, 1)

        assertEquals("", SleepSoundService.activePresetKey.value)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `audio track startup failure stops service and clears active preset`() {
        val service = controller.get()
        service.player = SleepSoundPlayer(trackFactory = { throw IllegalStateException("AudioTrack init failed") })
        val start = Intent(context, SleepSoundService::class.java)
            .setAction(SleepSoundService.ACTION_START)
            .putExtra(SleepSoundService.EXTRA_PRESET_KEY, SleepNoisePreset.WHITE.key)
            .putExtra(SleepSoundService.EXTRA_FADE_MINUTES, 0)
            .putExtra(SleepSoundService.EXTRA_FADE_SECONDS, 60)

        service.onStartCommand(start, 0, 1)

        assertEquals("", SleepSoundService.activePresetKey.value)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}
