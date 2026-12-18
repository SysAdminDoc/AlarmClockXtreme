package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.MonthlyReminderTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** Arming and posting the two notices ahead of a monthly ring (#66). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MonthlyReminderReceiverTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarmManager: AlarmManager
        get() = context.getSystemService(AlarmManager::class.java)
    private val notificationManager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)
    private val now = System.currentTimeMillis()

    private fun daysFromNow(days: Long): Long =
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).plusDays(days).toInstant().toEpochMilli()

    private fun monthly(notice: Int = 5, headsUp: Int = 2, nextTrigger: Long = 0L) = Alarm(
        id = 7L,
        hour = 9,
        minute = 0,
        label = "Rent",
        isEnabled = true,
        monthlyDay = 15,
        monthlyNoticeDays = notice,
        monthlyHeadsUpDays = headsUp,
        nextTriggerTime = nextTrigger
    )

    private fun armedTimes(): List<Long> =
        shadowOf(alarmManager).scheduledAlarms.map { it.triggerAtMs }.sorted()

    @Test
    fun `both reminders are armed ahead of the next ring and go with a cancel`() {
        MonthlyReminderReceiver.sync(context, monthly(), daysFromNow(10), now)

        assertEquals(listOf(daysFromNow(5), daysFromNow(8)), armedTimes())
        assertTrue(shadowOf(alarmManager).scheduledAlarms.all { it.isAllowWhileIdle })

        MonthlyReminderReceiver.cancel(context, 7L)

        assertTrue(armedTimes().isEmpty())
    }

    @Test
    fun `a move to a closer ring drops reminders that would already be late`() {
        MonthlyReminderReceiver.sync(context, monthly(), daysFromNow(10), now)
        MonthlyReminderReceiver.sync(context, monthly(), daysFromNow(3), now)

        // Five days ahead of a ring three days out is gone, two days ahead stays.
        assertEquals(listOf(daysFromNow(1)), armedTimes())
    }

    @Test
    fun `switching both reminders off disarms them`() {
        MonthlyReminderReceiver.sync(context, monthly(), daysFromNow(10), now)
        MonthlyReminderReceiver.sync(context, monthly(notice = 0, headsUp = 0), daysFromNow(10), now)

        assertTrue(armedTimes().isEmpty())
    }

    @Test
    fun `the heads-up floats on its own channel with the label and a way back to the alarm`() {
        val posted = MonthlyReminderReceiver.postIfDue(
            context,
            monthly(nextTrigger = daysFromNow(2)),
            MonthlyReminderTier.HEADS_UP,
            now
        )

        assertTrue(posted)
        val notification = requireNotNull(
            shadowOf(notificationManager).getNotification(MonthlyReminderReceiver.notificationId(7L))
        )
        assertEquals(MonthlyReminderReceiver.CHANNEL_HEADS_UP, notification.channelId)
        assertEquals(com.sysadmindoc.alarmclock.R.drawable.ic_notif_monthly, notification.smallIcon.resId)
        assertEquals("Rent", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertFalse(notification.extras.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank())
        assertNotNull(notification.contentIntent)
        assertNull("never a full screen takeover", notification.fullScreenIntent)
        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            notificationManager.getNotificationChannel(MonthlyReminderReceiver.CHANNEL_HEADS_UP).importance
        )
    }

    @Test
    fun `the notice is quiet`() {
        assertTrue(
            MonthlyReminderReceiver.postIfDue(
                context,
                monthly(nextTrigger = daysFromNow(5)),
                MonthlyReminderTier.NOTICE,
                now
            )
        )

        val notification = requireNotNull(
            shadowOf(notificationManager).getNotification(MonthlyReminderReceiver.notificationId(7L))
        )
        assertEquals(MonthlyReminderReceiver.CHANNEL_NOTICE, notification.channelId)
        assertEquals(
            NotificationManager.IMPORTANCE_LOW,
            notificationManager.getNotificationChannel(MonthlyReminderReceiver.CHANNEL_NOTICE).importance
        )
    }

    @Test
    fun `a ring that moved away, an alarm turned off or a reminder switched off stays quiet`() {
        assertFalse(
            MonthlyReminderReceiver.postIfDue(
                context, monthly(nextTrigger = daysFromNow(30)), MonthlyReminderTier.HEADS_UP, now
            )
        )
        assertFalse(
            MonthlyReminderReceiver.postIfDue(
                context,
                monthly(nextTrigger = daysFromNow(2)).copy(isEnabled = false),
                MonthlyReminderTier.HEADS_UP,
                now
            )
        )
        assertFalse(
            MonthlyReminderReceiver.postIfDue(
                context, monthly(headsUp = 0, nextTrigger = daysFromNow(2)), MonthlyReminderTier.HEADS_UP, now
            )
        )
        assertNull(shadowOf(notificationManager).getNotification(MonthlyReminderReceiver.notificationId(7L)))
    }

    @Test
    fun `notification ids sit in their own band`() {
        assertEquals(600_007, MonthlyReminderReceiver.notificationId(7L))
        assertEquals(623_456, MonthlyReminderReceiver.notificationId(123_456L))
    }
}
