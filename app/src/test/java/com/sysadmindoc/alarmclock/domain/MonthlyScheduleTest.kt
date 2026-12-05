package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Monthly repeats (#66): a chosen day of the month, or the month's last day.
 * A day past a short month's end rings on that month's last day instead of
 * skipping the month.
 */
class MonthlyScheduleTest {

    private val zone = ZoneId.of("America/Chicago")
    private val calculator = NextAlarmCalculator()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): ZonedDateTime =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone)

    private fun ringAfter(alarm: Alarm, from: ZonedDateTime): LocalDateTime =
        Instant.ofEpochMilli(calculator.calculate(alarm, from)).atZone(from.zone).toLocalDateTime()

    @Test
    fun `a monthly alarm rings on its day later this month`() {
        val alarm = Alarm(hour = 9, minute = 0, monthlyDay = 15)

        assertEquals(LocalDateTime.of(2026, 1, 15, 9, 0), ringAfter(alarm, at(2026, 1, 10, 12)))
    }

    @Test
    fun `the ring day itself counts until its time has passed`() {
        val alarm = Alarm(hour = 9, minute = 0, monthlyDay = 15)

        assertEquals(LocalDateTime.of(2026, 1, 15, 9, 0), ringAfter(alarm, at(2026, 1, 15, 8, 59)))
        assertEquals(LocalDateTime.of(2026, 2, 15, 9, 0), ringAfter(alarm, at(2026, 1, 15, 9, 0)))
    }

    @Test
    fun `day 31 falls on the last day of a shorter month and comes back after`() {
        val alarm = Alarm(hour = 9, minute = 0, monthlyDay = 31)

        assertEquals(LocalDateTime.of(2026, 2, 28, 9, 0), ringAfter(alarm, at(2026, 2, 1, 0)))
        assertEquals(LocalDateTime.of(2028, 2, 29, 9, 0), ringAfter(alarm, at(2028, 2, 1, 0)))
        assertEquals(LocalDateTime.of(2026, 4, 30, 9, 0), ringAfter(alarm, at(2026, 4, 2, 0)))
        assertEquals(LocalDateTime.of(2026, 3, 31, 9, 0), ringAfter(alarm, at(2026, 2, 28, 10)))
    }

    @Test
    fun `the last day choice follows every month's length`() {
        val alarm = Alarm(hour = 18, minute = 30, monthlyDay = Alarm.MONTHLY_LAST_DAY)

        assertEquals(LocalDateTime.of(2026, 2, 28, 18, 30), ringAfter(alarm, at(2026, 2, 1, 0)))
        assertEquals(LocalDateTime.of(2026, 4, 30, 18, 30), ringAfter(alarm, at(2026, 3, 31, 19)))
        assertEquals(LocalDateTime.of(2027, 1, 31, 18, 30), ringAfter(alarm, at(2026, 12, 31, 19)))
    }

    @Test
    fun `the ring date for a month clamps to its length`() {
        assertEquals(LocalDate.of(2026, 2, 28), MonthlySchedule.dateIn(YearMonth.of(2026, 2), 30))
        assertEquals(LocalDate.of(2026, 6, 30), MonthlySchedule.dateIn(YearMonth.of(2026, 6), Alarm.MONTHLY_LAST_DAY))
        assertEquals(LocalDate.of(2026, 6, 1), MonthlySchedule.dateIn(YearMonth.of(2026, 6), 1))
    }

    @Test
    fun `a future specific date still comes first and the monthly day takes over after it`() {
        val alarm = Alarm(hour = 9, minute = 0, monthlyDay = 15, specificDate = "2026-01-20")

        assertEquals(LocalDateTime.of(2026, 1, 20, 9, 0), ringAfter(alarm, at(2026, 1, 10, 12)))
        assertEquals(LocalDateTime.of(2026, 2, 15, 9, 0), ringAfter(alarm, at(2026, 1, 21, 12)))
    }

    @Test
    fun `the monthly day wins over weekday chips that slipped past sanitizing`() {
        // January 12, 2026 is a Monday and comes before the 15th.
        val alarm = Alarm(hour = 9, minute = 0, monthlyDay = 15, repeatDays = setOf(DayOfWeek.MONDAY))

        assertEquals(LocalDateTime.of(2026, 1, 15, 9, 0), ringAfter(alarm, at(2026, 1, 10, 12)))
    }

    @Test
    fun `skip next and holiday skip land on next month's ring`() {
        val alarm = Alarm(hour = 9, minute = 0, monthlyDay = 15)
        val first = calculator.calculate(alarm, at(2026, 1, 10, 12))

        // Skip next recomputes from a minute past the ring, the holiday and
        // calendar skips from the start of the following day.
        assertEquals(
            LocalDateTime.of(2026, 2, 15, 9, 0),
            ringAfter(alarm, Instant.ofEpochMilli(first + 60_000L).atZone(zone))
        )
        assertEquals(LocalDateTime.of(2026, 2, 15, 9, 0), ringAfter(alarm, at(2026, 1, 16, 0)))
    }

    @Test
    fun `a monthly ring inside the spring forward gap fires when the clock jumps`() {
        val newYork = ZoneId.of("America/New_York")
        val alarm = Alarm(hour = 2, minute = 30, monthlyDay = 8)

        val trigger = calculator.calculate(alarm, ZonedDateTime.of(2026, 3, 1, 12, 0, 0, 0, newYork))

        assertEquals(
            LocalDateTime.of(2026, 3, 8, 3, 0),
            Instant.ofEpochMilli(trigger).atZone(newYork).toLocalDateTime()
        )
    }

    @Test
    fun `a fixed zone monthly alarm keeps its home wall clock`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val alarm = Alarm(
            hour = 9,
            minute = 0,
            monthlyDay = 1,
            timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED,
            fixedTimezoneId = tokyo.id
        )

        val trigger = calculator.calculate(alarm, at(2026, 5, 20, 12))

        assertEquals(LocalDateTime.of(2026, 6, 1, 9, 0), Instant.ofEpochMilli(trigger).atZone(tokyo).toLocalDateTime())
    }

    @Test
    fun `monthly counts as a repeating schedule with its own wire label`() {
        assertTrue(Alarm(monthlyDay = 3).isRecurringSchedule)
        assertEquals("MONTHLY_15", Alarm(monthlyDay = 15).repeatWireLabel)
        assertEquals("MONTHLY_LAST", Alarm(monthlyDay = Alarm.MONTHLY_LAST_DAY).repeatWireLabel)
        // Not "Once": callers name a monthly schedule themselves.
        assertNull(Alarm(monthlyDay = 15).repeatLabelRes)
    }
}
