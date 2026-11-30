package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Issue #71: the next bedtime reminder was the last one plus 24 hours of
 * epoch time. It comes from the bedtime settings on the wall clock now.
 */
class BedtimeReminderScheduleTest {

    private val zone = ZoneId.of("America/New_York")

    private val bedtime = AppSettings(
        bedtimeEnabled = true,
        bedtimeHour = 22,
        bedtimeMinute = 30,
        bedtimeReminderMinutes = 30
    )

    private fun at(text: String): Long =
        LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun next(settings: AppSettings, now: String) =
        BedtimeReminderScheduler.nextReminderAt(settings, at(now), zone)

    @Test
    fun `the reminder comes the set time before tonight's bedtime`() {
        assertEquals(at("2026-06-10T22:00"), next(bedtime, "2026-06-10T18:00"))
    }

    @Test
    fun `once tonight's reminder is due or gone the next one is tomorrow's`() {
        assertEquals(at("2026-06-11T22:00"), next(bedtime, "2026-06-10T22:00"))
        assertEquals(at("2026-06-11T22:00"), next(bedtime, "2026-06-10T23:15"))
    }

    @Test
    fun `it stays on the wall clock across both clock changes`() {
        // 23 hours apart in March, 25 in November.
        assertEquals(at("2026-03-08T22:00"), next(bedtime, "2026-03-07T22:00:30"))
        assertEquals(at("2026-11-01T22:00"), next(bedtime, "2026-10-31T22:00:30"))
    }

    @Test
    fun `stay up late moves tonight's reminder to the end of the override`() {
        val late = bedtime.copy(bedtimeStayUpLateUntilMillis = at("2026-06-11T00:30"))

        assertEquals(at("2026-06-11T00:30"), next(late, "2026-06-10T21:00"))
    }

    @Test
    fun `after the late reminder the next one is back on time`() {
        val late = bedtime.copy(bedtimeStayUpLateUntilMillis = at("2026-06-11T00:30"))

        assertEquals(at("2026-06-11T22:00"), next(late, "2026-06-11T00:30"))
    }

    @Test
    fun `a bedtime after midnight is reminded the evening before`() {
        val afterMidnight = bedtime.copy(bedtimeHour = 0, bedtimeMinute = 30, bedtimeReminderMinutes = 60)

        assertEquals(at("2026-06-10T23:30"), next(afterMidnight, "2026-06-10T20:00"))
    }

    @Test
    fun `with bedtime off there is no reminder`() {
        assertNull(next(bedtime.copy(bedtimeEnabled = false), "2026-06-10T18:00"))
    }

    @Test
    fun `bedtime from the next alarm is the alarm minus the sleep goal`() {
        assertEquals(
            LocalTime.of(22, 30),
            BedtimeReminderScheduler.derivedBedtime(at("2026-06-11T06:30"), 8 * 60, zone)
        )
        assertEquals(
            LocalTime.of(23, 15),
            BedtimeReminderScheduler.derivedBedtime(at("2026-06-11T07:00"), 7 * 60 + 45, zone)
        )
    }

    @Test
    fun `the derived bedtime gives real hours of sleep across a clock change`() {
        // The night the clocks go forward, 8 hours before 07:00 is 22:00.
        assertEquals(
            LocalTime.of(22, 0),
            BedtimeReminderScheduler.derivedBedtime(at("2026-03-08T07:00"), 8 * 60, zone)
        )
    }
}
