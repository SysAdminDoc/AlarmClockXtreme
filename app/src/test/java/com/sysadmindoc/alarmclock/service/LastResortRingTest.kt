package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioAttributes
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringActivity
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * When Android refused the ring service, the fallback lit the screen and made
 * no sound: its notification sits on the channel that is silent because the
 * service rings, and the screen it opened never started that service.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LastResortRingTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AlarmService.activeAlarm.set(null)
        AlarmService.createNotificationChannels(app)
        while (shadowOf(app).nextStartedService != null) Unit
    }

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        notifications.cancelAll()
    }

    @Test
    fun `the screen the fallback opens starts the ring`() {
        val screen = postAndOpen(refires = 1)

        val activity = Robolectric.buildActivity(AlarmFiringActivity::class.java, screen).create()

        val ring = startedRings().single()
        assertEquals(77L, ring.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L))
        assertEquals(1_000L, ring.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L))
        assertEquals("fire-77", ring.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID))
        assertEquals(1, ring.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, 0))
        activity.destroy()
    }

    @Test
    fun `one notification rings once`() {
        val screen = postAndOpen()

        assertTrue(AlarmFullScreenFallback.startMissingRing(app, screen))
        assertFalse(AlarmFullScreenFallback.startMissingRing(app, screen))
        assertEquals(1, startedRings().size)
    }

    @Test
    fun `a screen opened any other way, or over a live ring, starts nothing`() {
        assertFalse(
            AlarmFullScreenFallback.startMissingRing(
                app, AlarmFireDismissContract.firingActivityIntent(app, 77L, 1_000L, "fire-77")
            )
        )
        AlarmService.activeAlarm.set(AlarmService.Companion.ActiveAlarmSnapshot(5L, 1L, "fire-5", false))
        assertFalse(AlarmFullScreenFallback.startMissingRing(app, postAndOpen()))
        assertEquals(emptyList<Intent>(), startedRings())
    }

    @Test
    fun `until then a tone repeats on the alarm stream`() {
        postAndOpen()

        val tone = shadowOf(notifications).getNotification(AlarmFullScreenFallback.TONE_NOTIFICATION_ID)
        assertNotNull(tone)
        assertTrue(tone.flags and Notification.FLAG_INSISTENT != 0)
        assertTrue("it would never stop", tone.timeoutAfter > 0)
        val channel = notifications.getNotificationChannel(tone.channelId)
        assertEquals(AlarmToneFallback.bundledToneByName(app.packageName), channel.sound)
        assertEquals(AudioAttributes.USAGE_ALARM, channel.audioAttributes.usage)
        assertTrue(channel.shouldVibrate())
        app.contentResolver.openInputStream(channel.sound)!!.use { assertTrue(it.read() == 'O'.code) }

        AlarmFullScreenFallback.stopTone(app)
        assertNull(shadowOf(notifications).getNotification(AlarmFullScreenFallback.TONE_NOTIFICATION_ID))
        assertNotNull(shadowOf(notifications).getNotification(AlarmService.NOTIFICATION_ID))
    }

    @Test
    fun `an alarm set to be silent gets no tone`() {
        postAndOpen(alarm.copy(ringtoneUri = "silent"))
        assertNull(shadowOf(notifications).getNotification(AlarmFullScreenFallback.TONE_NOTIFICATION_ID))
    }

    private val alarm = Alarm(id = 77L, hour = 6, minute = 30, label = "Train")

    /** Left ringing, MainActivity opened the screen again each time it closed, about five times a second. */
    @Test
    fun `the ring of a deleted alarm ends when its screen opens`() {
        AlarmService.activeAlarm.set(AlarmService.Companion.ActiveAlarmSnapshot(990_077L, 1_000L, "fire-gone"))
        val screen = AlarmFireDismissContract.firingActivityIntent(app, 990_077L, 1_000L, "fire-gone")

        val activity = Robolectric.buildActivity(AlarmFiringActivity::class.java, screen).create()
        idleUntil { activity.get().isFinishing }

        assertTrue("the screen stayed open", activity.get().isFinishing)
        val sent = generateSequence { shadowOf(app).nextStartedService }.first { it.action == AlarmService.ACTION_DISMISS }
        assertEquals(990_077L, sent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L))
        assertNull(AlarmService.activeAlarm.get())
        activity.destroy()
    }

    /** Snoozed from its notification, the alarm left its screen open and lit, Snooze button and all. */
    @Test
    fun `the screen closes with its own ring, not with another's`() {
        val repository = EntryPointAccessors.fromApplication(app, AlarmClockApp.AppEntryPoint::class.java).alarmRepository()
        val saved = CoroutineScope(Dispatchers.IO).launch { repository.save(Alarm(id = 990_078L, hour = 6, minute = 30)) }
        idleUntil { saved.isCompleted }
        AlarmService.activeAlarm.set(AlarmService.Companion.ActiveAlarmSnapshot(990_078L, 1_000L, "fire-mine"))
        val activity = Robolectric.buildActivity(
            AlarmFiringActivity::class.java,
            AlarmFireDismissContract.firingActivityIntent(app, 990_078L, 1_000L, "fire-mine")
        ).create()

        FiringScreenPresence.ringEnded("fire-other")
        idleUntil(1_500) { activity.get().isFinishing }
        assertFalse("another alarm's end closed it", activity.get().isFinishing)

        FiringScreenPresence.ringEnded("fire-mine")
        idleUntil { activity.get().isFinishing }
        assertTrue("the screen stayed open", activity.get().isFinishing)
        activity.destroy()
    }

    private fun idleUntil(millis: Long = 10_000, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + millis
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun postAndOpen(which: Alarm = alarm, refires: Int = 0): Intent {
        assertTrue(
            AlarmFullScreenFallback.post(
                context = app,
                alarm = which,
                scheduledAt = 1_000L,
                fireId = "fire-77",
                hideLabel = false,
                wakeConfirmRefireCount = refires
            )
        )
        val posted = shadowOf(notifications).getNotification(AlarmService.NOTIFICATION_ID)
        assertEquals(app.getString(R.string.notif_alarm_title), posted.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        return Intent(shadowOf(posted.fullScreenIntent).savedIntent)
    }

    private fun startedRings(): List<Intent> = generateSequence { shadowOf(app).nextStartedService }
        .filter { it.action == AlarmService.ACTION_START_ALARM }
        .toList()
}
