package com.sysadmindoc.alarmclock.ui.alarmedit

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

/** Editor rules for the monthly repeat and the QR link switch (#66, #69). */
class AlarmEditMonthlyDraftTest {

    @Test
    fun `picking a monthly day clears weekday chips and the shift pattern`() {
        val draft = AlarmEditUiState(
            repeatDays = setOf(DayOfWeek.MONDAY),
            shiftPattern = "PANAMA",
            shiftPatternStartDate = "2026-01-01"
        ).withMonthlyDay(15)

        assertEquals(15, draft.monthlyDay)
        assertTrue(draft.repeatDays.isEmpty())
        assertEquals("", draft.shiftPattern)
        assertEquals("", draft.shiftPatternStartDate)
    }

    @Test
    fun `tapping a weekday turns monthly off`() {
        val draft = AlarmEditUiState(monthlyDay = 15).withToggledDay(DayOfWeek.MONDAY)

        assertEquals(0, draft.monthlyDay)
        assertEquals(setOf(DayOfWeek.MONDAY), draft.repeatDays)
        assertEquals(emptySet<DayOfWeek>(), draft.withToggledDay(DayOfWeek.MONDAY).repeatDays)
    }

    @Test
    fun `a monthly alarm lists a run of upcoming rings`() {
        assertEquals(7, forecastRingCount(Alarm(hour = 9, minute = 0, monthlyDay = 15)))
    }

    @Test
    fun `the open link switch is offered only for a saved web address`() {
        assertTrue(AlarmEditUiState(barcodeValue = "https://example.com/pay").canOpenBarcodeLink)
        assertFalse(AlarmEditUiState(barcodeValue = "KITCHEN-1").canOpenBarcodeLink)
        assertFalse(AlarmEditUiState(barcodeValue = "javascript:alert(1)").canOpenBarcodeLink)
        assertFalse(AlarmEditUiState(barcodeValue = "").canOpenBarcodeLink)
    }
}
