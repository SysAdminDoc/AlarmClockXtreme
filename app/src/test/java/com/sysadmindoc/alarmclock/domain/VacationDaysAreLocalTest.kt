package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The date picker answers in UTC midnights, which used to be stored as they
 * came. In New York a trip from Dec 24 to 28 then ran from Dec 23, 7 PM to
 * Dec 27, 7 PM; in Tokyo it started at 9 AM on the 24th.
 */
class VacationDaysAreLocalTest {
    private val calculator = NextAlarmCalculator()
    private val first = LocalDate.of(2026, 12, 24)
    private val last = LocalDate.of(2026, 12, 28)

    @Test
    fun `the first and last day are off and the days around them aren't`() {
        for (zone in ZONES) {
            val trip = picked(zone)

            assertEquals("$zone, evening before", first.minusDays(1).atTime(21, 0), ring(trip, first.minusDays(1).atTime(21, 0), zone))
            assertEquals("$zone, first morning", last.plusDays(1).atTime(7, 0), ring(trip, first.atTime(7, 0), zone))
            assertEquals("$zone, last morning", last.plusDays(1).atTime(7, 0), ring(trip, last.atTime(7, 0), zone))
            assertEquals("$zone, last evening", last.plusDays(1).atTime(21, 0), ring(trip, last.atTime(21, 0), zone))
            assertEquals("$zone, morning after", last.plusDays(1).atTime(7, 0), ring(trip, last.plusDays(1).atTime(7, 0), zone))
        }
    }

    @Test
    fun `a midnight alarm rings on the first night back`() {
        for (zone in ZONES) {
            assertEquals("$zone", last.plusDays(1).atStartOfDay(), ring(picked(zone), last.atStartOfDay(), zone))
        }
    }

    @Test
    fun `the days shown are the days picked`() {
        for (zone in ZONES) {
            val trip = picked(zone)
            assertEquals(first, VacationDates.dayOf(trip.startMillis, zone))
            assertEquals(last, VacationDates.dayOf(trip.endMillis, zone))
        }
    }

    @Test
    fun `values saved straight from the picker become the days that were picked`() {
        for (zone in ZONES) {
            val repaired = VacationDates.repair(VacationDates.toPicker(first), VacationDates.toPicker(last), zone)
            assertEquals("$zone", picked(zone), repaired)
            assertEquals("$zone, read twice", repaired, VacationDates.repair(repaired.startMillis, repaired.endMillis, zone))
        }
    }

    @Test
    fun `an unset window and one the switch started stay as they are`() {
        assertEquals(VacationDates.Window(0L, 0L), VacationDates.repair(0L, 0L, NEW_YORK))
        val start = first.atTime(8, 12).atZone(NEW_YORK).toInstant().toEpochMilli()
        val end = start + 7 * 24 * 60 * 60 * 1000L
        assertEquals(VacationDates.Window(start, end), VacationDates.repair(start, end, NEW_YORK))
    }

    @Test
    fun `a new first day moves the trip and keeps its length`() {
        val trip = picked(NEW_YORK)
        val moved = VacationDates.withFirstDay(trip.startMillis, trip.endMillis, LocalDate.of(2027, 1, 10), NEW_YORK)
        assertEquals(LocalDate.of(2027, 1, 10), VacationDates.dayOf(moved.startMillis, NEW_YORK))
        assertEquals(LocalDate.of(2027, 1, 14), VacationDates.dayOf(moved.endMillis, NEW_YORK))
    }

    @Test
    fun `a last day before the first is refused and the same day is a one day trip`() {
        val trip = picked(TOKYO)
        assertNull(VacationDates.withLastDay(trip.startMillis, first.minusDays(1), TOKYO))
        assertEquals(VacationDates.window(first, first, TOKYO), VacationDates.withLastDay(trip.startMillis, first, TOKYO))
        assertNull(VacationDates.withLastDay(0L, first.minusDays(1), TOKYO, today = first))
    }

    @Test
    fun `switching on after an old trip starts a week today`() {
        val trip = picked(NEW_YORK)
        val during = first.plusDays(1).atTime(12, 0).atZone(NEW_YORK).toInstant().toEpochMilli()
        assertEquals(trip, VacationDates.forSwitchingOn(trip.startMillis, trip.endMillis, NEW_YORK, during))

        val today = LocalDate.of(2027, 6, 1)
        val now = today.atTime(9, 30).atZone(NEW_YORK).toInstant().toEpochMilli()
        assertEquals(
            VacationDates.window(today, today.plusDays(7), NEW_YORK),
            VacationDates.forSwitchingOn(trip.startMillis, trip.endMillis, NEW_YORK, now)
        )
    }

    private fun picked(zone: ZoneId) = VacationDates.window(
        VacationDates.fromPicker(VacationDates.toPicker(first)),
        VacationDates.fromPicker(VacationDates.toPicker(last)),
        zone
    )

    /** When a daily alarm due at [due] really rings with vacation on. */
    private fun ring(trip: VacationDates.Window, due: LocalDateTime, zone: ZoneId): LocalDateTime {
        val time: LocalTime = due.toLocalTime()
        val alarm = Alarm(id = 1, hour = time.hour, minute = time.minute, repeatDays = DayOfWeek.entries.toSet())
        val adjusted = VacationAlarmPolicy.adjustTrigger(
            alarm = alarm,
            initialTriggerTime = due.atZone(zone).toInstant().toEpochMilli(),
            settings = AppSettings(
                vacationModeEnabled = true,
                vacationStartMillis = trip.startMillis,
                vacationEndMillis = trip.endMillis
            ),
            zone = zone,
            calculateFrom = calculator::calculate
        )
        return ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(adjusted.triggerTime), zone).toLocalDateTime()
    }

    private companion object {
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
        val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
        val ZONES = listOf(NEW_YORK, TOKYO)
    }
}
