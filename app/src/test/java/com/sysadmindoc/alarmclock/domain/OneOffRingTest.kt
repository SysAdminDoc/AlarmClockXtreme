package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import io.mockk.coEvery
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** "Change only the next ring": once at the new time, then the normal one again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class OneOffRingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val phone = SchedulerHarness(context)

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        DirectBootAlarmCache.clear(context)
        phone.close()
    }

    @Test
    fun `earlier or later, it rings once and then at its normal time`() = runTest {
        for ((id, hours) in listOf(1L to -2L, 2L to 2L)) {
            val normal = phone.save(daily(id)).let { phone.ring(id) }

            assertEquals(NextRingChange.CHANGED, change(id, normal.plusHours(hours)))
            assertEquals(normal.plusHours(hours), phone.ring(id))
            end(id)

            assertEquals(normal.plusDays(1), phone.ring(id))
            assertBackToNormal(id)
            phone.scheduler.rescheduleAll(forceRecalculate = true)
            assertEquals(normal.plusDays(1), phone.ring(id))
        }
    }

    @Test
    fun `a restart, an update and a full reschedule keep it`() = runTest {
        val changed = saveChanged(3L, hours = -2)

        phone.scheduler.rescheduleAll()
        assertEquals(changed, phone.ring(3L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(changed, phone.ring(3L))
        // What rings if the phone restarts and nobody has unlocked it yet.
        assertEquals(phone.rows.getValue(3L).nextTriggerTime, DirectBootAlarmCache.read(context)?.triggerTime)
    }

    @Test
    fun `it keeps its clock time after a flight, and so does the ring after it`() = runTest {
        phone.moveTo(ZoneId.of("America/New_York"))
        val changed = saveChanged(4L, hours = -2)

        phone.moveTo(ZoneId.of("America/Los_Angeles"))
        phone.scheduler.rescheduleAll()

        assertEquals(changed, phone.ring(4L))
        end(4L)
        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(4L))
    }

    @Test
    fun `a pause over the changed time only leaves the normal ring that day`() = runTest {
        val changed = saveChanged(5L, hours = -2)

        phone.settings = phone.settings.copy(pauseUntilMillis = millis(changed.plusHours(1)))
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed.plusHours(2), phone.ring(5L))

        // Ended early, so the change counts again.
        phone.settings = phone.settings.copy(pauseUntilMillis = 0L)
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed, phone.ring(5L))
    }

    @Test
    fun `a pause over both leaves the next day's ring`() = runTest {
        val changed = saveChanged(6L, hours = -2)

        phone.settings = phone.settings.copy(pauseUntilMillis = millis(changed.plusHours(3)))
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(6L))
    }

    @Test
    fun `a pause over the normal time leaves a later changed ring`() = runTest {
        val changed = saveChanged(7L, hours = 2)

        phone.settings = phone.settings.copy(pauseUntilMillis = millis(changed.minusHours(1)))
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(changed, phone.ring(7L))
    }

    @Test
    fun `time away holds it back and gives it back when it ends early`() = runTest {
        val changed = saveChanged(8L, hours = -2)

        phone.settings = phone.settings.copy(
            vacationModeEnabled = true,
            vacationStartMillis = System.currentTimeMillis() - 60_000L,
            vacationEndMillis = millis(changed.plusHours(3))
        )
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(8L))

        phone.settings = phone.settings.copy(vacationModeEnabled = false)
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed, phone.ring(8L))
    }

    @Test
    fun `a holiday that turns up on the day it stands in for skips it`() = runTest {
        phone.settings = phone.settings.copy(holidayAutoSkipEnabled = true)
        val changed = saveChanged(9L, hours = -2) { it.copy(skipOnHolidays = true) }
        val day = changed.plusHours(2).toLocalDate()

        phone.holidays += day
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(9L))

        phone.holidays -= day
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed, phone.ring(9L))
    }

    @Test
    fun `so does a day that gets the calendar tag`() = runTest {
        phone.readsCalendar = true
        val changed = saveChanged(10L, hours = -2) { it.copy(skipCalendarTag = "off") }
        val day = changed.plusHours(2).toLocalDate()

        phone.scheduler.rescheduleCalendarTaggedAlarms()
        assertEquals("nothing is tagged", changed, phone.ring(10L))

        phone.offDays += day
        phone.scheduler.rescheduleCalendarTaggedAlarms()
        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(10L))

        phone.offDays -= day
        phone.scheduler.rescheduleCalendarTaggedAlarms()
        assertEquals(changed, phone.ring(10L))
    }

    @Test
    fun `skipping it skips the ring it stands in for too`() = runTest {
        val changed = saveChanged(11L, hours = -2)

        phone.skip(11L)

        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(11L))
        assertBackToNormal(11L)
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(11L))
    }

    @Test
    fun `snoozed past the normal time, it keeps the snooze and ends both`() = runTest {
        val normal = rangAt(12L, minutesAgo = 1)
        val until = System.currentTimeMillis() + 50 * 60_000L
        AlarmRuntimeState.rememberOccurrence(context, 12L, phone.rows.getValue(12L).nextTriggerTime)
        AlarmRuntimeState.setSnoozeCount(context, 12L, 1)
        assertTrue(phone.scheduler.scheduleSnoozeAt(phone.rows.getValue(12L), until))

        phone.scheduler.rescheduleAll(forceRecalculate = true)
        phone.scheduler.rescheduleAll()
        assertEquals(until, phone.rows.getValue(12L).nextTriggerTime)
        AlarmRuntimeState.clear(context, 12L)
        phone.scheduler.handleAlarmFired(12L, firedScheduledAt = until)

        assertEquals(normal.plusDays(1), phone.ring(12L))
        assertBackToNormal(12L)
    }

    @Test
    fun `stopped before the normal time, the alarm is done for the day`() = runTest {
        val normal = rangAt(13L, minutesAgo = 1)

        end(13L)

        assertEquals(normal.plusDays(1), phone.ring(13L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(normal.plusDays(1), phone.ring(13L))
    }

    @Test
    fun `a reschedule while it rings doesn't bring the normal time back`() = runTest {
        val normal = rangAt(14L, minutesAgo = 1)
        val rang = phone.rows.getValue(14L).nextTriggerTime
        coEvery { phone.incidents.firedCount(14L, rang) } returns 1

        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(normal.plusDays(1), phone.ring(14L))
        assertBackToNormal(14L)
    }

    @Test
    fun `one that rang before the first unlock counts as rung`() = runTest {
        val normal = rangAt(15L, minutesAgo = 5)
        val rang = phone.rows.getValue(15L).nextTriggerTime
        DirectBootAlarmCache.recordFired(context, 15L, rang, rang)

        phone.scheduler.rescheduleAll()

        assertEquals(normal.plusDays(1), phone.ring(15L))
    }

    @Test
    fun `one that never rang leaves the normal ring to wake the user`() = runTest {
        val normal = rangAt(16L, minutesAgo = 20)

        phone.scheduler.rescheduleAll()

        assertEquals(normal, phone.ring(16L))
        assertBackToNormal(16L)
    }

    @Test
    fun `reported as missed with the phone off, it does too`() = runTest {
        val normal = rangAt(17L, minutesAgo = 20)

        phone.scheduler.handleAlarmFired(17L, phone.rows.getValue(17L).nextTriggerTime, rang = false)

        assertEquals(normal, phone.ring(17L))
        assertBackToNormal(17L)
    }

    @Test
    fun `switching the alarm off and on again keeps it`() = runTest {
        val changed = saveChanged(18L, hours = -2)

        phone.scheduler.cancel(18L)
        phone.rows.computeIfPresent(18L) { _, row -> row.copy(isEnabled = false, nextTriggerTime = 0L) }
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(0L, phone.rows.getValue(18L).nextTriggerTime)
        phone.save(phone.rows.getValue(18L).copy(isEnabled = true))

        assertEquals(changed, phone.ring(18L))
    }

    @Test
    fun `a normal ring that comes first still rings`() = runTest {
        val normal = phone.save(daily(19L)).let { phone.ring(19L) }
        val changed = normal.plusDays(1).minusHours(2)
        phone.scheduler.restoreNextRing(
            phone.rows.getValue(19L).withOneOffRing(changed, normal.toLocalDate().plusDays(1))
        )

        assertEquals(normal, phone.ring(19L))
        end(19L)
        assertEquals(changed, phone.ring(19L))
        end(19L)
        assertEquals(normal.plusDays(2), phone.ring(19L))
    }

    @Test
    fun `it goes next when a holiday takes that normal ring away`() = runTest {
        phone.settings = phone.settings.copy(holidayAutoSkipEnabled = true)
        val normal = phone.save(daily(20L).copy(skipOnHolidays = true)).let { phone.ring(20L) }
        val changed = normal.plusDays(1).plusHours(1)
        phone.holidays += normal.toLocalDate()

        phone.scheduler.restoreNextRing(
            phone.rows.getValue(20L).withOneOffRing(changed, normal.toLocalDate().plusDays(1))
        )

        assertEquals(changed, phone.ring(20L))
    }

    @Test
    fun `snow doesn't move the time that was picked`() = runTest {
        val changed = saveChanged(21L, hours = -2) { it.copy(weatherEarlyMinutes = 15) }
        phone.snowDays += listOf(changed.toLocalDate(), changed.plusHours(2).toLocalDate())

        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(changed, phone.ring(21L))
    }

    @Test
    fun `picking the normal time again takes the change back`() = runTest {
        val changed = saveChanged(22L, hours = -2)

        assertEquals(NextRingChange.NORMAL, change(22L, changed.plusHours(2)))

        assertEquals(changed.plusHours(2), phone.ring(22L))
        assertBackToNormal(22L)
    }

    @Test
    fun `changing it twice still stands in for the same ring`() = runTest {
        val changed = saveChanged(23L, hours = -2)

        assertEquals(NextRingChange.CHANGED, change(23L, changed.plusHours(3)))

        assertEquals(changed.plusHours(3), phone.ring(23L))
        end(23L)
        assertEquals(changed.plusHours(2).plusDays(1), phone.ring(23L))
    }

    @Test
    fun `a time behind us changes nothing`() = runTest {
        val at = LocalTime.now().plusMinutes(30)
        val before = phone.save(daily(24L, at))

        assertEquals(NextRingChange.PASSED, phone.scheduler.changeNextRing(before, at.minusMinutes(45)))

        assertEquals(before, phone.rows.getValue(24L))
    }

    @Test
    fun `an alarm that is ringing, snoozed, off or rings once can't be changed`() = runTest {
        val time = LocalTime.now().plusHours(10)
        val ringing = phone.save(daily(25L))
        AlarmService.activeAlarm.set(
            AlarmService.Companion.ActiveAlarmSnapshot(25L, System.currentTimeMillis(), "fire-1")
        )
        assertEquals(NextRingChange.REFUSED, phone.scheduler.changeNextRing(ringing, time))
        AlarmService.activeAlarm.set(null)

        AlarmRuntimeState.setSnoozedUntil(context, 25L, System.currentTimeMillis() + 60_000L)
        assertEquals(NextRingChange.REFUSED, phone.scheduler.changeNextRing(ringing, time))
        AlarmRuntimeState.clear(context, 25L)

        assertEquals(NextRingChange.REFUSED, phone.scheduler.changeNextRing(ringing.copy(isEnabled = false), time))
        val once = phone.save(daily(26L).copy(repeatDays = emptySet()))
        assertEquals(NextRingChange.REFUSED, phone.scheduler.changeNextRing(once, time))
        assertBackToNormal(25L)
        assertBackToNormal(26L)
    }

    @Test
    fun `a change that a pause would swallow is refused and leaves nothing behind`() = runTest {
        val normal = phone.save(daily(27L)).let { phone.ring(27L) }
        phone.settings = phone.settings.copy(pauseUntilMillis = millis(normal.minusHours(1)))
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(normal, phone.ring(27L))

        assertEquals(NextRingChange.REFUSED, change(27L, normal.minusHours(2)))

        assertEquals(normal, phone.ring(27L))
        assertBackToNormal(27L)
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun `with exact alarms taken away it is refused and leaves nothing behind`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val normal = phone.save(daily(28L)).let { phone.ring(28L) }

        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertEquals(NextRingChange.REFUSED, change(28L, normal.minusHours(2)))

        assertBackToNormal(28L)
    }

    @Test
    fun `the widget's step is remembered`() = runTest {
        val normal = phone.save(daily(29L)).let { phone.ring(29L) }
        val row = phone.rows.getValue(29L)

        assertTrue(phone.scheduler.moveNextRing(row, row.nextTriggerTime + 10 * 60_000L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(normal.plusMinutes(10), phone.ring(29L))
        end(29L)
        assertEquals(normal.plusDays(1), phone.ring(29L))
        assertFalse(phone.scheduler.moveNextRing(phone.rows.getValue(29L), System.currentTimeMillis() - 1L))
    }

    @Test
    fun `a time belongs to the date nearest the normal ring`() {
        val today = LocalDate.of(2026, 6, 10)
        val evening = today.minusDays(1).atTime(20, 0)
        fun near(normal: LocalDateTime, time: String, now: LocalDateTime = evening) =
            OneOffRing.near(normal, LocalTime.parse(time), now)

        assertEquals(today.atTime(6, 15), near(today.atTime(7, 0), "06:15"))
        assertEquals(today.atTime(8, 30), near(today.atTime(7, 0), "08:30"))
        assertEquals("the evening before", today.minusDays(1).atTime(23, 50), near(today.atTime(0, 20), "23:50"))
        assertEquals("after midnight", today.plusDays(1).atTime(0, 30), near(today.atTime(23, 45), "00:30"))
        assertEquals("far off, the same day", today.atTime(20, 0), near(today.atTime(7, 0), "20:00"))
        assertEquals(
            "already past today",
            today.plusDays(1).atTime(5, 30),
            near(today.atTime(18, 0), "05:30", now = today.atTime(17, 0))
        )
        assertEquals(
            "too long after it",
            today.atTime(8, 0),
            near(today.atTime(18, 0), "08:00", now = today.atTime(17, 0))
        )
    }

    @Test
    fun `the next ring's clock time is the changed one only while it is set`() = runTest {
        val changed = saveChanged(30L, hours = -2)
        val row = phone.rows.getValue(30L)

        assertEquals(changed.toLocalTime(), OneOffRing.nextRingTime(row))
        assertEquals(row.time, OneOffRing.nextRingTime(row.copy(nextTriggerTime = 1L)))
        assertNull(OneOffRing.of(row.copy(repeatDays = emptySet())))
        assertNull(OneOffRing.of(row.copy(oneOffRingAt = "soon")))
    }

    private suspend fun change(id: Long, to: LocalDateTime): NextRingChange =
        phone.scheduler.changeNextRing(phone.rows.getValue(id), to.toLocalTime())

    /** Saves a daily alarm and moves its next ring by [hours]. Returns when it rings then. */
    private suspend fun saveChanged(id: Long, hours: Long, edit: (Alarm) -> Alarm = { it }): LocalDateTime {
        phone.save(edit(daily(id)))
        val changed = phone.ring(id).plusHours(hours)
        assertEquals(NextRingChange.CHANGED, change(id, changed))
        assertEquals(changed, phone.ring(id))
        return changed
    }

    /**
     * An alarm whose normal ring is half an hour off and whose changed one was
     * [minutesAgo]. Returns the normal one.
     */
    private suspend fun rangAt(id: Long, minutesAgo: Long): LocalDateTime {
        val normal = phone.save(daily(id, LocalTime.now().plusMinutes(30))).let { phone.ring(id) }
        val at = LocalDateTime.now().minusMinutes(minutesAgo).withSecond(0).withNano(0)
        val row = phone.rows.getValue(id).withOneOffRing(at, normal.toLocalDate()).copy(nextTriggerTime = millis(at))
        phone.rows[id] = row
        ArmedOccurrences.set(
            context, id, ArmedOccurrences.Record(millis(at), millis(normal), ZoneId.systemDefault().id)
        )
        return normal
    }

    /** The ring [id] is set for rang and was stopped. */
    private suspend fun end(id: Long) {
        phone.scheduler.handleAlarmFired(id, firedScheduledAt = phone.rows.getValue(id).nextTriggerTime)
    }

    private fun assertBackToNormal(id: Long) {
        assertEquals("" to "", phone.rows.getValue(id).let { it.oneOffRingAt to it.oneOffReplacesDate })
    }

    private fun millis(at: LocalDateTime): Long = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // Twelve hours out, so a move of a few hours stays ahead of now whenever
    // the suite runs.
    private fun daily(id: Long, at: LocalTime = LocalTime.now().plusHours(12)) =
        Alarm(id = id, hour = at.hour, minute = at.minute, repeatDays = DayOfWeek.entries.toSet())
}
