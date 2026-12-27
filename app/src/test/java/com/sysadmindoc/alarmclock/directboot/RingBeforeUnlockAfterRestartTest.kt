package com.sysadmindoc.alarmclock.directboot

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.DayOfWeek
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A phone that restarts overnight can sit at its lock screen for hours. A ring
 * the restart cut off, or an alarm that came due while the phone was off,
 * stayed silent there until somebody unlocked it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = RingBeforeUnlockAfterRestartTest.OneBootSafeContext::class)
class RingBeforeUnlockAfterRestartTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val alarmManager = context.createDeviceProtectedStorageContext().getSystemService(AlarmManager::class.java)
    private val now = 1_700_000_000_000L

    @After
    fun tearDown() {
        DirectBootAlarmCache.clear(context)
        listOf(1L, 2L).forEach { DirectBootAlarmCache.clearRinging(context, it) }
    }

    @Test
    fun `a ring the restart cut off comes back within half a minute`() {
        ringing(1L, startedAt = now - 20 * MINUTE)

        assertTrue(lockedBoot())

        val (at, ring) = armed().single()
        assertTrue("in ${at - now} ms", at - now in 1..30_000L)
        assertEquals(1L, ring.getLongExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, 0L))
        assertEquals(now - 20 * MINUTE, ring.getLongExtra(DirectBootAlarmReceiver.EXTRA_TRIGGER_TIME, 0L))
    }

    @Test
    fun `its alarm starts the ring service`() {
        ringing(1L, startedAt = now - MINUTE)
        lockedBoot()

        DirectBootAlarmReceiver().onReceive(context, armed().single().second)

        val started = shadowOf(context).nextStartedService
        assertEquals(DirectBootAlarmService::class.java.name, started.component?.className)
        assertEquals(DirectBootAlarmService.ACTION_START, started.action)
        assertEquals(1L, started.getLongExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, 0L))
    }

    @Test
    fun `an alarm due while the phone was off rings up to a quarter of an hour late`() {
        due(1L, now - 14 * MINUTE)
        assertTrue(lockedBoot())
        assertEquals(now - 14 * MINUTE, armed().single().second.getLongExtra(DirectBootAlarmReceiver.EXTRA_TRIGGER_TIME, 0L))
        cancelAll()

        due(2L, now - 16 * MINUTE)
        assertFalse(lockedBoot())
        assertEquals(emptyList<Any>(), armed())
    }

    @Test
    fun `a ring that ended, or began over an hour ago, stays quiet`() {
        ringing(1L, startedAt = now - 5 * MINUTE)
        DirectBootAlarmCache.recordFiredEnded(context, 1L, endedAt = now - MINUTE, autoStopped = false)
        assertFalse("stopped", lockedBoot())

        ringing(1L, startedAt = now - 61 * MINUTE)
        assertFalse("too long ago", lockedBoot())

        ringing(1L, startedAt = now - 5 * MINUTE)
        DirectBootAlarmCache.clearRinging(context, 1L)
        assertFalse("dismissed after the unlock", lockedBoot())
        assertEquals(emptyList<Any>(), armed())
    }

    @Test
    fun `the next day of the same alarm is armed beside it and outlives it`() {
        val tomorrow = now + 24 * 60 * MINUTE
        ringing(1L, startedAt = now - 5 * MINUTE)
        due(1L, tomorrow)

        assertTrue(lockedBoot())
        assertEquals(2, armed().size)
        assertEquals(tomorrow, armed().last().first)

        DirectBootAlarmCache.recordFired(context, 1L, now - 5 * MINUTE, firedAt = now)
        assertEquals("a second restart still knows it", tomorrow, DirectBootAlarmCache.read(context)?.triggerTime)

        DirectBootAlarmCache.cancelRingAfterRestart(context)
        assertEquals("the unlock takes back only the late one", listOf(tomorrow), armed().map { it.first })
    }

    @Test
    fun `two overdue alarms give one ring, the later one`() {
        ringing(1L, startedAt = now - 10 * MINUTE)
        due(2L, now - 3 * MINUTE)

        lockedBoot()

        assertEquals(2L, armed().single().second.getLongExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, 0L))
    }

    @Test
    fun `restarting over and over doesn't stretch the hour`() {
        due(1L, now - 5 * MINUTE)
        lockedBoot()
        DirectBootAlarmCache.recordFired(context, 1L, now - 5 * MINUTE, firedAt = now)
        assertNull(DirectBootAlarmCache.read(context))
        assertEquals(now, DirectBootAlarmCache.readRinging(context)?.startedAt)
        cancelAll()

        assertTrue(lockedBoot(now + 30 * MINUTE))
        DirectBootAlarmCache.recordFired(context, 1L, now - 5 * MINUTE, firedAt = now + 31 * MINUTE)
        cancelAll()

        assertFalse(lockedBoot(now + 61 * MINUTE))
        assertEquals(emptyList<Any>(), armed())
    }

    private fun alarm(id: Long) = Alarm(id = id, hour = 7, minute = 0, repeatDays = DayOfWeek.entries.toSet())

    private fun ringing(id: Long, startedAt: Long) =
        DirectBootAlarmCache.saveRinging(context, alarm(id), startedAt, startedAt, now)

    /** The cache as the alarm left it, before the phone went off. */
    private fun due(id: Long, at: Long) {
        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.saveIfEarlier(context, alarm(id), at, now = at - MINUTE)
    }

    private fun lockedBoot(at: Long = now) = DirectBootAlarmCache.scheduleCachedAlarm(context, at)

    private fun armed(): List<Pair<Long, Intent>> = shadowOf(alarmManager).scheduledAlarms
        .map { it.triggerAtMs to shadowOf(it.operation).savedIntent }
        .sortedBy { it.first }

    private fun cancelAll() = shadowOf(alarmManager).scheduledAlarms.toList()
        .forEach { alarmManager.cancel(it.operation!!) }

    /** Robolectric keeps a list of alarms per context, and Android hands out a new context per call. */
    class OneBootSafeContext : Application() {
        private val bootSafe: Context by lazy { super.createDeviceProtectedStorageContext() }

        override fun createDeviceProtectedStorageContext(): Context = bootSafe
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
