package com.sysadmindoc.alarmclock.data

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

/** sanitized() for the monthly repeat, its reminders, long snoozes and the QR link (#66, #69). */
class AlarmMonthlyAndLinkSanitizeTest {

    @Test
    fun `the monthly day is off, a day of the month or the last day`() {
        assertEquals(0, Alarm(monthlyDay = -4).sanitized().monthlyDay)
        assertEquals(0, Alarm(monthlyDay = 0).sanitized().monthlyDay)
        assertEquals(12, Alarm(monthlyDay = 12).sanitized().monthlyDay)
        assertEquals(31, Alarm(monthlyDay = 31).sanitized().monthlyDay)
        assertEquals(Alarm.MONTHLY_LAST_DAY, Alarm(monthlyDay = 99).sanitized().monthlyDay)
    }

    @Test
    fun `a monthly alarm drops weekday chips and shift patterns`() {
        val alarm = Alarm(
            monthlyDay = 5,
            repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
            shiftPattern = "PANAMA",
            shiftPatternStartDate = "2026-01-01"
        ).sanitized()

        assertTrue(alarm.repeatDays.isEmpty())
        assertEquals("", alarm.shiftPattern)
        assertEquals("", alarm.shiftPatternStartDate)
    }

    @Test
    fun `reminder days are clamped and dropped when the alarm isn't monthly`() {
        val monthly = Alarm(monthlyDay = 5, monthlyNoticeDays = 40, monthlyHeadsUpDays = -2).sanitized()
        assertEquals(Alarm.MAX_MONTHLY_REMINDER_DAYS, monthly.monthlyNoticeDays)
        assertEquals(0, monthly.monthlyHeadsUpDays)

        val weekly = Alarm(
            repeatDays = setOf(DayOfWeek.MONDAY),
            monthlyNoticeDays = 3,
            monthlyHeadsUpDays = 1
        ).sanitized()
        assertEquals(0, weekly.monthlyNoticeDays)
        assertEquals(0, weekly.monthlyHeadsUpDays)
    }

    @Test
    fun `a snooze can be as long as a day`() {
        assertEquals(1_440, Alarm(snoozeDurationMinutes = 1_440).sanitized().snoozeDurationMinutes)
        assertEquals(360, Alarm(snoozeDurationMinutes = 360).sanitized().snoozeDurationMinutes)
        assertEquals(1_440, Alarm(snoozeDurationMinutes = 5_000).sanitized().snoozeDurationMinutes)
        assertEquals(1, Alarm(snoozeDurationMinutes = 0).sanitized().snoozeDurationMinutes)
    }

    @Test
    fun `open link stays on only while a web address is saved`() {
        assertTrue(
            Alarm(barcodeValue = " https://example.com/morning ", barcodeOpenLink = true)
                .sanitized()
                .barcodeOpenLink
        )
        listOf(
            "KITCHEN-1",
            "javascript:alert(1)",
            "intent://scan/#Intent;scheme=https;end",
            "file:///sdcard/page.html",
            "content://com.example/item",
            ""
        ).forEach { value ->
            assertFalse(value, Alarm(barcodeValue = value, barcodeOpenLink = true).sanitized().barcodeOpenLink)
        }
    }
}
