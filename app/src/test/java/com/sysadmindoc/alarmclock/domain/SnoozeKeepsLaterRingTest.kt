package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A snooze on a row that had already moved on to tomorrow was counted as
 * tomorrow's ring, so ending the snooze marked tomorrow done and it never rang.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SnoozeKeepsLaterRingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val phone = SchedulerHarness(context)

    @After
    fun tearDown() = phone.close()

    @Test
    fun `snoozing the ring after an unanswered wake check keeps tomorrow's`() = runTest {
        // It rang ten minutes ago and was stopped, so the row holds the next one.
        val next = phone.save(daily(1L, LocalTime.now().minusMinutes(10))).nextTriggerTime
        val rang = next - DAY

        val snoozedTo = snooze(1L, firstRingAt = rang)
        assertEquals(snoozedTo, phone.rows.getValue(1L).nextTriggerTime)
        end(1L, snoozedTo)

        assertEquals(next, phone.rows.getValue(1L).nextTriggerTime)
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(next, phone.rows.getValue(1L).nextTriggerTime)
    }

    @Test
    fun `snoozing it twice does too`() = runTest {
        val next = phone.save(daily(2L, LocalTime.now().minusMinutes(10))).nextTriggerTime

        snooze(2L, firstRingAt = next - DAY)
        val snoozedTo = snooze(2L, firstRingAt = next - DAY, count = 2, minutes = 9)
        end(2L, snoozedTo)

        assertEquals(next, phone.rows.getValue(2L).nextTriggerTime)
    }

    @Test
    fun `a smart wake ring snoozed ahead of its time still ends that day's ring`() = runTest {
        val ring = phone.save(daily(3L, LocalTime.now().plusMinutes(30))).nextTriggerTime
        val day = phone.ring(3L)

        val snoozedTo = snooze(3L, firstRingAt = ring)
        end(3L, snoozedTo)

        assertEquals(day.plusDays(1), phone.ring(3L))
    }

    /** What AlarmService does to snooze the ring that began at [firstRingAt]. */
    private suspend fun snooze(id: Long, firstRingAt: Long, count: Int = 1, minutes: Long = 5): Long {
        val until = System.currentTimeMillis() + minutes * 60_000L
        AlarmRuntimeState.rememberOccurrence(context, id, firstRingAt)
        AlarmRuntimeState.setSnoozeCount(context, id, count)
        phone.scheduler.scheduleSnoozeAt(phone.rows.getValue(id), until)
        return until
    }

    private suspend fun end(id: Long, ringAt: Long) {
        AlarmRuntimeState.clear(context, id)
        phone.scheduler.handleAlarmFired(id, firedScheduledAt = ringAt)
    }

    private fun daily(id: Long, at: LocalTime) =
        Alarm(id = id, hour = at.hour, minute = at.minute, repeatDays = DayOfWeek.entries.toSet())

    private companion object {
        const val DAY = 24 * 60 * 60_000L
    }
}
