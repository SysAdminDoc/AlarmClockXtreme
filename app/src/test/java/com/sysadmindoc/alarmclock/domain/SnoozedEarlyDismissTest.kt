package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.receiver.SnoozeCountdownReceiver
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #84: a snoozed alarm can be ended before it rings again, through its
 * challenge and without a sound.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SnoozedEarlyDismissTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        AlarmService.activeAlarm.set(null)
        SnoozeCountdownReceiver.cancel(context)
    }

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clear(context, 7L)
        SnoozeCountdownReceiver.cancel(context)
    }

    @Test
    fun `a snoozed alarm can be ended early until its snooze runs out`() {
        AlarmRuntimeState.setSnoozedUntil(context, 7L, now + 600_000L)

        assertEquals(now + 600_000L, SnoozedEarlyDismiss.snoozedUntil(context, 7L, now))
        assertEquals(0L, SnoozedEarlyDismiss.snoozedUntil(context, 7L, now + 600_000L))
    }

    @Test
    fun `an alarm that isn't snoozed has nothing to end early`() {
        assertEquals(0L, SnoozedEarlyDismiss.snoozedUntil(context, 7L, now))
    }

    @Test
    fun `once its snooze rings, the ringing screen takes over`() {
        AlarmRuntimeState.setSnoozedUntil(context, 7L, now + 600_000L)

        assertEquals(0L, SnoozedEarlyDismiss.snoozedUntil(context, 7L, now, ringingAlarmId = 7L))
    }

    @Test
    fun `the service never stops another alarm or a test for an early dismiss`() {
        assertTrue(SnoozedEarlyDismiss.serviceMayDismiss(ringingAlarmId = -1L, ringingIsTest = false, alarmId = 7L))
        assertTrue(SnoozedEarlyDismiss.serviceMayDismiss(ringingAlarmId = 7L, ringingIsTest = false, alarmId = 7L))
        assertFalse(SnoozedEarlyDismiss.serviceMayDismiss(ringingAlarmId = 8L, ringingIsTest = false, alarmId = 7L))
        assertFalse(SnoozedEarlyDismiss.serviceMayDismiss(ringingAlarmId = 7L, ringingIsTest = true, alarmId = 7L))
    }

    @Test
    fun `the early screen opens on the snoozed ring and is marked as early`() {
        val until = now + 600_000L
        val intent = AlarmFireDismissContract.earlyDismissActivityIntent(context, 7L, until)

        assertEquals(AlarmFiringActivity::class.java.name, intent.component?.className)
        assertEquals(7L, intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L))
        assertEquals(until, intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L))
        assertEquals(
            AlarmFireDismissContract.fireId(7L, until),
            intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
        )
        assertTrue(AlarmFireDismissContract.isEarlyDismiss(intent))
        assertFalse(
            "a ring is never early",
            AlarmFireDismissContract.isEarlyDismiss(
                AlarmFireDismissContract.firingActivityIntent(context, 7L, until)
            )
        )
    }

    @Test
    fun `the snooze countdown offers Dismiss now`() {
        val until = now + 600_000L
        SnoozeCountdownReceiver.schedule(context, now, until, alarmId = 7L)

        val action = countdown().actions?.singleOrNull()
        assertNotNull("one action on the countdown", action)
        assertEquals("Dismiss now", action!!.title.toString())
        val opened = shadowOf(action.actionIntent).savedIntent
        assertEquals(AlarmFiringActivity::class.java.name, opened.component?.className)
        assertTrue(AlarmFireDismissContract.isEarlyDismiss(opened))
        assertEquals(7L, opened.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L))
    }

    @Test
    fun `a countdown with no alarm id has no Dismiss now`() {
        SnoozeCountdownReceiver.schedule(context, now, now + 600_000L)

        assertTrue(countdown().actions.isNullOrEmpty())
    }

    private fun countdown(): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        return requireNotNull(shadowOf(manager).getNotification(SnoozeCountdownReceiver.NOTIFICATION_ID))
    }
}
