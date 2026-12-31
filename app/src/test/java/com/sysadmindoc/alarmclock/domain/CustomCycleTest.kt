package com.sysadmindoc.alarmclock.domain

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** "Every N days" and typed on/off cycles ring on the right dates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CustomCycleTest {

    private val newYork = ZoneId.of("America/New_York")
    private val calculator = NextAlarmCalculator()

    private fun cycle(runs: String, start: String, hour: Int = 7, minute: Int = 0) = Alarm(
        id = 71L, hour = hour, minute = minute,
        shiftPattern = ShiftPattern.fromTyped(runs)!!.key, shiftPatternStartDate = start
    ).sanitized()

    /** The next [count] rings after [from], as local times in New York. */
    private fun rings(alarm: Alarm, from: String, count: Int): List<LocalDateTime> {
        var at = LocalDateTime.parse(from).atZone(newYork)
        return List(count) {
            at = Instant.ofEpochMilli(calculator.calculate(alarm, at)).atZone(newYork)
            at.toLocalDateTime()
        }
    }

    private fun days(vararg dates: String, time: String = "07:00") =
        dates.map { LocalDateTime.parse("${it}T$time") }

    @Test
    fun `every 2 days keeps its days and clock time when the clocks go back`() {
        val alarm = cycle("1-1", start = "2026-10-30")

        assertEquals(
            days("2026-10-30", "2026-11-01", "2026-11-03", "2026-11-05"),
            rings(alarm, from = "2026-10-29T12:00", count = 4)
        )
    }

    @Test
    fun `every 2 days carries on over the year end`() {
        val alarm = cycle("1-1", start = "2026-12-27")

        assertEquals(
            days("2026-12-29", "2026-12-31", "2027-01-02", "2027-01-04"),
            rings(alarm, from = "2026-12-27T07:00", count = 4)
        )
    }

    @Test
    fun `2-2-3 trades places on the second pass and survives the spring clock change`() {
        // 2:30 doesn't exist on March 14, so that ring is when the hour ends.
        val alarm = cycle("2-2-3", start = "2027-03-08", hour = 2, minute = 30)

        assertEquals(
            days("2027-03-08", "2027-03-09", "2027-03-12", "2027-03-13", time = "02:30") +
                days("2027-03-14", time = "03:00") +
                days("2027-03-17", "2027-03-18", "2027-03-22", time = "02:30"),
            rings(alarm, from = "2027-03-07T12:00", count = 8)
        )
    }

    @Test
    fun `nothing rings before the first day, however far off it is`() {
        val alarm = cycle("1-2", start = "2028-06-01")
        assertEquals(days("2028-06-01", "2028-06-04"), rings(alarm, from = "2026-12-26T00:00", count = 2))

        // A preset's date only marks where its days fall, as before.
        val preset = Alarm(hour = 7, shiftPattern = "FOUR_ON_FOUR_OFF", shiftPatternStartDate = "2026-12-31")
        assertEquals(
            days("2026-12-25", "2026-12-26", "2026-12-31"),
            rings(preset, from = "2026-12-24T12:00", count = 3)
        )

        val absurd = alarm.copy(shiftPatternStartDate = "+999999999-12-31")
        assertEquals(0L, calculator.calculate(absurd, LocalDateTime.parse("2026-12-26T00:00").atZone(newYork)))
    }

    @Test
    fun `vacation resumes on the cycle's own next day`() {
        val alarm = cycle("1-1", start = "2026-12-20")
        fun millis(text: String) = LocalDateTime.parse(text).atZone(newYork).toInstant().toEpochMilli()

        val adjusted = VacationAlarmPolicy.adjustTrigger(
            alarm = alarm,
            initialTriggerTime = millis("2026-12-24T07:00"),
            settings = AppSettings(
                vacationModeEnabled = true,
                vacationStartMillis = millis("2026-12-23T00:00"),
                vacationEndMillis = millis("2026-12-30T23:59")
            ),
            zone = newYork,
            calculateFrom = calculator::calculate
        )

        assertTrue(adjusted.skippedByVacation)
        assertEquals(millis("2027-01-01T07:00"), adjusted.triggerTime)
    }

    @Test
    fun `a holiday moves the ring to the next day of the cycle`() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val harness = SchedulerHarness(ApplicationProvider.getApplicationContext())
        try {
            val first = LocalDate.now().plusDays(1)
            harness.settings = AppSettings(holidayAutoSkipEnabled = true, holidayCountryCode = "US")
            harness.holidays += first

            harness.save(cycle("1-2", start = first.toString()).copy(skipOnHolidays = true))

            assertEquals(first.plusDays(3).atTime(7, 0), harness.ring(71L))
        } finally {
            harness.close()
        }
    }

    @Test
    fun `weekday picks narrow even a long cycle, and one it never lands on gives no ring`() {
        // Day 0 is a Tuesday and 365 days move it on by one weekday, so it
        // takes six rounds to come back to a Monday.
        val yearly = cycle("1-364", start = "2026-12-29")
        val monday = yearly.copy(repeatDays = setOf(DayOfWeek.MONDAY))
        assertEquals(
            LocalDate.parse("2026-12-29").plusDays(6 * 365L).atTime(7, 0),
            rings(monday, from = "2026-12-29T08:00", count = 1).single()
        )

        val weekly = cycle("1-6", start = "2026-12-29").copy(repeatDays = setOf(DayOfWeek.MONDAY))
        assertEquals(0L, calculator.calculate(weekly, LocalDateTime.parse("2026-12-29T08:00").atZone(newYork)))
    }

    @Test
    fun `the key survives sanitizing in one spelling`() {
        val stored = Alarm(shiftPattern = " cycle:02-2-3 ", shiftPatternStartDate = "2026-12-28").sanitized()

        assertEquals("CYCLE:2-2-3", stored.shiftPattern)
        assertEquals("2026-12-28", stored.shiftPatternStartDate)
        assertTrue(stored.isRecurringSchedule)
        assertEquals("CYCLE:2-2-3", stored.repeatWireLabel)
        assertEquals(stored, stored.sanitized())
    }

    @Test
    fun `out of bounds keys are dropped`() {
        listOf(
            "CYCLE:", "CYCLE:3", "CYCLE:0-2", "CYCLE:1-0", "CYCLE:-1-2", "CYCLE:1--2", "CYCLE:1-2-",
            "CYCLE:1-365", "CYCLE:999-1", "CYCLE:99999999999-1", "CYCLE:1-X",
            "CYCLE:" + List(15) { 1 }.joinToString("-")
        ).forEach { key -> assertEquals(key, "", ShiftPattern.normalizedKey(key)) }
        assertEquals(365, ShiftPattern.fromKey("CYCLE:1-364")!!.cycleLength)
    }

    @Test
    fun `typed cycles take any separator and full-width digits`() {
        listOf("2-2-3", "2 2 3", "2 on, 2 off, 3 on", "２－２－３").forEach {
            assertEquals(it, "CYCLE:2-2-3", ShiftPattern.fromTyped(it)?.key)
        }
        listOf("", "2", "two", "0-3", "300-300", "99999999999999-1").forEach {
            assertNull(it, ShiftPattern.fromTyped(it))
        }
    }

    @Test
    fun `an app that only knows the presets reads the row as a one-time alarm`() {
        val alarm = cycle("1-1", start = "2026-12-20")
        // What versions up to 1.17.0 do with the key.
        val oldKey = ShiftPattern.presets.firstOrNull { it.key == alarm.shiftPattern.trim().uppercase() }?.key.orEmpty()

        val old = alarm.copy(shiftPattern = oldKey).sanitized()

        assertEquals("", old.shiftPattern)
        assertEquals("", old.shiftPatternStartDate)
        assertFalse(old.isRecurringSchedule)
    }
}
