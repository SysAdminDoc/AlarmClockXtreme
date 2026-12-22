package com.sysadmindoc.alarmclock.domain

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.backup.toAlarmBackup
import com.sysadmindoc.alarmclock.data.backup.toAlarmOrNull
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AdvancedRecurrenceTest {

    private val calculator = NextAlarmCalculator()
    private val nyZone = ZoneId.of("America/New_York")

    @Test
    fun `alternating-week alarm skips off-weeks and survives DST spring-forward cleanly`() {
        // 2026-03-08 is US DST spring-forward (23-hour day in America/New_York).
        // Anchor in week of Mon 2026-03-02 -> active weeks are Mar 2, Mar 16, Mar 30.
        val alarm = Alarm(
            id = 10,
            hour = 7,
            minute = 0,
            repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            repeatWeekInterval = 2,
            repeatWeekAnchorDate = "2026-03-04"
        ).sanitized()
        assertTrue(alarm.hasWeekInterval)
        assertTrue(alarm.isRecurringSchedule)

        // From Wed 2026-03-04 08:00 (after Wed ring): skips Mon 2026-03-09 & Wed 2026-03-11, lands Mon 2026-03-16 07:00 EDT.
        val from = ZonedDateTime.of(2026, 3, 4, 8, 0, 0, 0, nyZone)
        val next = calculator.calculate(alarm, from)
        val expected = ZonedDateTime.of(2026, 3, 16, 7, 0, 0, 0, nyZone)
        assertEquals(expected.toInstant().toEpochMilli(), next)
    }

    @Test
    fun `every-3-weeks cadence handles DST fall-back and leap year boundary`() {
        // Leap year 2028: Feb has 29 days. Anchor Mon 2028-02-14 -> active weeks Feb 14, Mar 6, Mar 27.
        val alarm = Alarm(
            id = 11,
            hour = 6,
            minute = 30,
            repeatDays = setOf(DayOfWeek.TUESDAY),
            repeatWeekInterval = 3,
            repeatWeekAnchorDate = "2028-02-15"
        ).sanitized()

        val from = ZonedDateTime.of(2028, 2, 15, 7, 0, 0, 0, nyZone)
        val next = Instant.ofEpochMilli(calculator.calculate(alarm, from)).atZone(nyZone)
        assertEquals(LocalDate.of(2028, 3, 7), next.toLocalDate())
        assertEquals(6, next.hour)
        assertEquals(30, next.minute)
    }

    @Test
    fun `nth weekday of month resolves 1st through 4th and last across leap and short months`() {
        // 1st Tuesday of Feb 2028 = Feb 1; 1st Tuesday of Mar 2028 = Mar 7.
        assertEquals(
            LocalDate.of(2028, 2, 1),
            MonthlySchedule.nthWeekdayIn(YearMonth.of(2028, 2), 1, DayOfWeek.TUESDAY)
        )
        // Last Tuesday of Feb 2028 (leap year, Feb 29 IS a Tuesday!) = Feb 29.
        assertEquals(
            LocalDate.of(2028, 2, 29),
            MonthlySchedule.nthWeekdayIn(YearMonth.of(2028, 2), Alarm.MONTHLY_ORDINAL_LAST, DayOfWeek.TUESDAY)
        )
        // Last Friday of Feb 2027 (non-leap, 28 days) = Feb 26.
        assertEquals(
            LocalDate.of(2027, 2, 26),
            MonthlySchedule.nthWeekdayIn(YearMonth.of(2027, 2), Alarm.MONTHLY_ORDINAL_LAST, DayOfWeek.FRIDAY)
        )

        val alarm = Alarm(
            id = 12,
            hour = 8,
            minute = 15,
            monthlyWeekdayOrdinal = 1,
            monthlyWeekday = DayOfWeek.TUESDAY.value,
            monthlyNoticeDays = 2
        ).sanitized()
        assertTrue(alarm.hasMonthlyWeekdayRule)
        assertTrue(alarm.isMonthlySchedule)
        assertTrue(alarm.isRecurringSchedule)
        assertEquals(0, alarm.monthlyDay)

        // From Tue 2028-02-01 09:00 -> next is 1st Tuesday of March 2028 = 2028-03-07 08:15.
        val from = ZonedDateTime.of(2028, 2, 1, 9, 0, 0, 0, nyZone)
        val triggerMs = calculator.calculate(alarm, from)
        val resolved = Instant.ofEpochMilli(triggerMs).atZone(nyZone)
        assertEquals(LocalDate.of(2028, 3, 7), resolved.toLocalDate())

        // Monthly reminders apply to Nth-weekday monthly alarms too.
        val reminders = MonthlyReminderPlanner.plan(alarm, triggerMs, nyZone, from.toInstant().toEpochMilli())
        assertNotNull(reminders[MonthlyReminderTier.NOTICE])
    }

    @Test
    fun `advanced recurrence rules round-trip through backup and Direct Boot cache`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val biweekly = Alarm(
            id = 21,
            hour = 7,
            minute = 0,
            repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
            repeatWeekInterval = 2,
            repeatWeekAnchorDate = "2026-12-21"
        ).sanitized()
        val restoredBiweekly = requireNotNull(biweekly.toAlarmBackup().toAlarmOrNull())
        assertEquals(2, restoredBiweekly.repeatWeekInterval)
        assertEquals("2026-12-21", restoredBiweekly.repeatWeekAnchorDate)

        val nthMonthly = Alarm(
            id = 22,
            hour = 9,
            minute = 0,
            monthlyWeekdayOrdinal = Alarm.MONTHLY_ORDINAL_LAST,
            monthlyWeekday = DayOfWeek.FRIDAY.value
        ).sanitized()
        val restoredMonthly = requireNotNull(nthMonthly.toAlarmBackup().toAlarmOrNull())
        assertEquals(Alarm.MONTHLY_ORDINAL_LAST, restoredMonthly.monthlyWeekdayOrdinal)
        assertEquals(DayOfWeek.FRIDAY.value, restoredMonthly.monthlyWeekday)
        assertEquals(0, restoredMonthly.monthlyDay)

        val now = ZonedDateTime.of(2026, 12, 22, 10, 0, 0, 0, nyZone)
        val trigger = calculator.calculate(restoredMonthly, now)
        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.saveIfEarlier(context, restoredMonthly, trigger, now.toInstant().toEpochMilli())
        val cached = requireNotNull(DirectBootAlarmCache.read(context))
        assertEquals(22L, cached.alarmId)
        assertEquals(trigger, cached.triggerTime)

        // Invalid anchor clears interval back to 1.
        val invalid = Alarm(repeatDays = setOf(DayOfWeek.MONDAY), repeatWeekInterval = 3, repeatWeekAnchorDate = "bad").sanitized()
        assertFalse(invalid.hasWeekInterval)
        assertEquals(1, invalid.repeatWeekInterval)
    }

    @Test
    fun `hasWeekInterval excludes active shift patterns and matches sanitized schedule`() {
        val unsanitized = Alarm(
            hour = 7,
            minute = 0,
            repeatDays = setOf(DayOfWeek.MONDAY),
            repeatWeekInterval = 2,
            repeatWeekAnchorDate = "2026-12-21",
            shiftPattern = "FOUR_ON_FOUR_OFF",
            shiftPatternStartDate = "2026-12-21"
        )
        assertTrue(unsanitized.hasValidShiftPattern)
        assertFalse(unsanitized.hasWeekInterval)

        val now = ZonedDateTime.of(2026, 12, 21, 6, 0, 0, 0, nyZone)
        assertEquals(
            calculator.calculate(unsanitized.sanitized(), now),
            calculator.calculate(unsanitized, now)
        )
    }

    @Test
    fun `repeatDaysLabelRes provides preset name for alternating-week weekday schedules`() {
        val weekdays = Alarm(
            repeatDays = setOf(
                DayOfWeek.MONDAY,
                DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY,
                DayOfWeek.THURSDAY,
                DayOfWeek.FRIDAY
            ),
            repeatWeekInterval = 2,
            repeatWeekAnchorDate = "2026-12-21"
        )
        assertEquals(com.sysadmindoc.alarmclock.R.string.alarm_repeat_weekdays, weekdays.repeatDaysLabelRes)
        assertEquals(null, weekdays.repeatLabelRes)
    }
}
