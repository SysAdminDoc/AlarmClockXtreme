package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.domain.BedtimeReminderScheduler
import com.sysadmindoc.alarmclock.domain.BedtimeReminderScheduler.BlockReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * Issue #71: without exact alarm access the reminder was dropped without a
 * word, and nothing on the Bedtime screen said why it never came.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BedtimeReminderBlockTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After
    fun tearDown() {
        BedtimeReceiver.cancelScheduled(context)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private fun reminderTriggers(): List<Long> =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .filter { it.operation?.let { op -> shadowOf(op).savedIntent.action } == BedtimeReceiver.ACTION_BEDTIME_REMINDER }
            .map { it.triggerAtMs }

    @Test
    fun `without exact alarm access the reminder is still armed and the screen hears why`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val at = System.currentTimeMillis() + 3 * 60 * 60_000L

        BedtimeReceiver.schedule(context, at)

        assertEquals(listOf(at), reminderTriggers())
        assertEquals(BlockReason.EXACT_ALARM, BedtimeReminderScheduler.blockReason(context))
    }

    @Test
    fun `notifications turned off for the app are reported`() {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)

        assertEquals(BlockReason.NOTIFICATIONS_OFF, BedtimeReminderScheduler.blockReason(context))
    }

    @Test
    fun `a blocked reminder channel is reported`() {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(BedtimeReceiver.CHANNEL_BEDTIME, "Bedtime", NotificationManager.IMPORTANCE_NONE)
        )

        assertEquals(BlockReason.CHANNEL_BLOCKED, BedtimeReminderScheduler.blockReason(context))
    }

    @Test
    fun `nothing to warn about when the reminder can come on time`() {
        assertNull(BedtimeReminderScheduler.blockReason(context))
    }
}
