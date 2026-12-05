package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

/** Timing of the two notices ahead of a monthly ring (#66). */
class MonthlyReminderPlannerTest {

    private val zone = ZoneId.of("America/New_York")

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private val due = millis(2026, 6, 15, 9)
    private val now = millis(2026, 6, 1, 0)

    private fun monthly(notice: Int, headsUp: Int, enabled: Boolean = true) = Alarm(
        id = 4L,
        hour = 9,
        minute = 0,
        isEnabled = enabled,
        monthlyDay = 15,
        monthlyNoticeDays = notice,
        monthlyHeadsUpDays = headsUp
    )

    @Test
    fun `a reminder goes off the chosen days ahead at the alarm's own time`() {
        assertEquals(millis(2026, 6, 12, 9), MonthlyReminderPlanner.reminderAt(due, 3, zone, now))
    }

    @Test
    fun `days ahead keep the wall clock across a daylight saving change`() {
        // March 10 is after the spring change, March 5 before it.
        assertEquals(
            millis(2026, 3, 5, 9),
            MonthlyReminderPlanner.reminderAt(millis(2026, 3, 10, 9), 5, zone, millis(2026, 3, 1, 0))
        )
    }

    @Test
    fun `a reminder whose time has passed is never posted late`() {
        assertNull(MonthlyReminderPlanner.reminderAt(due, 3, zone, millis(2026, 6, 13, 8)))
        assertNull(MonthlyReminderPlanner.reminderAt(due, 0, zone, now))
        assertNull(MonthlyReminderPlanner.reminderAt(0L, 3, zone, now))
    }

    @Test
    fun `an enabled monthly alarm plans both reminders`() {
        val plan = MonthlyReminderPlanner.plan(monthly(notice = 7, headsUp = 1), due, zone, now)

        assertEquals(millis(2026, 6, 8, 9), plan[MonthlyReminderTier.NOTICE])
        assertEquals(millis(2026, 6, 14, 9), plan[MonthlyReminderTier.HEADS_UP])
    }

    @Test
    fun `the same day for both keeps only the heads-up`() {
        val plan = MonthlyReminderPlanner.plan(monthly(notice = 3, headsUp = 3), due, zone, now)

        assertNull(plan[MonthlyReminderTier.NOTICE])
        assertEquals(millis(2026, 6, 12, 9), plan[MonthlyReminderTier.HEADS_UP])
    }

    @Test
    fun `weekly, one time and disabled alarms get no monthly reminders`() {
        val weekly = Alarm(
            hour = 9,
            isEnabled = true,
            repeatDays = setOf(DayOfWeek.MONDAY),
            monthlyNoticeDays = 2,
            monthlyHeadsUpDays = 1
        )
        val oneTime = weekly.copy(repeatDays = emptySet())

        listOf(weekly, oneTime, monthly(notice = 2, headsUp = 1, enabled = false)).forEach { alarm ->
            val plan = MonthlyReminderPlanner.plan(alarm, due, zone, now)
            assertTrue(plan.toString(), plan.values.all { it == null })
        }
    }

    @Test
    fun `a delivered reminder posts only while the ring is that close`() {
        assertTrue(MonthlyReminderPlanner.shouldPost(due, 3, millis(2026, 6, 12, 9)))
        // A late delivery still says something useful before the ring.
        assertTrue(MonthlyReminderPlanner.shouldPost(due, 3, millis(2026, 6, 14, 20)))
        // The ring moved a month out (skipped, edited): stay quiet.
        assertFalse(MonthlyReminderPlanner.shouldPost(due, 3, millis(2026, 5, 16, 9)))
        assertFalse(MonthlyReminderPlanner.shouldPost(due, 3, due + 1))
        assertFalse(MonthlyReminderPlanner.shouldPost(0L, 3, now))
        assertFalse(MonthlyReminderPlanner.shouldPost(due, 0, millis(2026, 6, 14, 9)))
    }
}
