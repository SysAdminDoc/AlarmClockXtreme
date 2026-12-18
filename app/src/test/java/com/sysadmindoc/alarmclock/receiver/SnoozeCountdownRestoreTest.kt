package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The snooze countdown for long snoozes and after a reboot (#66). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SnoozeCountdownRestoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notificationManager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    private fun countdownText(): String? = shadowOf(notificationManager)
        .getNotification(SnoozeCountdownReceiver.NOTIFICATION_ID)
        ?.extras
        ?.getCharSequence(Notification.EXTRA_TEXT)
        ?.toString()

    @Before
    fun clear() {
        SnoozeCountdownReceiver.cancel(context)
    }

    @Test
    fun `a long snooze names the clock time it rings again`() {
        val now = System.currentTimeMillis()
        SnoozeCountdownReceiver.schedule(context, now, now + 24 * 3_600_000L)

        val text = countdownText()
        assertTrue(text, text!!.startsWith("Rings again at "))
    }

    // "Rings again in 10 minutes" stayed up until the snooze ended, since the
    // text only refreshes at the end (or in the last two minutes on Android
    // 16). A clock time never goes stale; the chronometer does the counting.
    @Test
    fun `a short snooze names the clock time too`() {
        val now = System.currentTimeMillis()
        SnoozeCountdownReceiver.schedule(context, now, now + 10 * 60_000L)

        val text = countdownText()
        assertTrue(text, text!!.startsWith("Rings again at "))
    }

    @Test
    fun `the countdown comes back after a reboot while the snooze is still armed`() {
        val now = System.currentTimeMillis()
        SnoozeCountdownReceiver.schedule(context, now, now + 6 * 3_600_000L)
        // A reboot takes the notification and its update alarm with it.
        notificationManager.cancelAll()
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.toList().forEach {
            it.operation?.let { op -> context.getSystemService(AlarmManager::class.java).cancel(op) }
        }

        SnoozeCountdownReceiver.restore(context, snoozeStillArmed = true)

        assertNotNull(countdownText())
        assertTrue(shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.isNotEmpty())
    }

    @Test
    fun `nothing comes back for a snooze that's gone or already over`() {
        val now = System.currentTimeMillis()
        SnoozeCountdownReceiver.schedule(context, now, now + 6 * 3_600_000L)
        notificationManager.cancelAll()

        SnoozeCountdownReceiver.restore(context, snoozeStillArmed = false)

        assertNull(countdownText())
        assertEquals(0L, SnoozeCountdownReceiver.pendingEndAt(context))

        SnoozeCountdownReceiver.schedule(context, now, now + 60_000L)
        notificationManager.cancelAll()
        SnoozeCountdownReceiver.restore(context, snoozeStillArmed = true, nowMillis = now + 120_000L)

        assertNull(countdownText())
        assertEquals(0L, SnoozeCountdownReceiver.pendingEndAt(context))
    }
}
