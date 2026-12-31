package com.sysadmindoc.alarmclock.ui.alarmedit

import java.time.DayOfWeek
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What picking "Every 3 days" or a shift preset does to the rest of the draft. */
class AlarmEditCycleDraftTest {

    private val noon = LocalDateTime.of(2026, 12, 31, 12, 0)

    @Test
    fun `a custom cycle replaces the weekday chips and monthly`() {
        val draft = AlarmEditUiState(
            hour = 18, monthlyDay = 15, repeatDays = setOf(DayOfWeek.MONDAY), repeatWeekInterval = 2,
            repeatWeekAnchorDate = "2026-12-28"
        ).withShiftPattern("CYCLE:1-2", noon)

        assertEquals("CYCLE:1-2", draft.shiftPattern)
        assertEquals("2026-12-31", draft.shiftPatternStartDate)
        assertTrue(draft.repeatDays.isEmpty())
        assertFalse(draft.isMonthlySchedule)
        assertEquals(1, draft.repeatWeekInterval)
        assertEquals("", draft.repeatWeekAnchorDate)
        assertTrue(draft.isRecurringSchedule)
        // A chip picked afterwards narrows the cycle.
        assertEquals("CYCLE:1-2", draft.withToggledDay(DayOfWeek.FRIDAY).shiftPattern)
    }

    @Test
    fun `a cycle starts tomorrow once today's time has passed`() {
        assertEquals(
            "2027-01-01",
            AlarmEditUiState(hour = 7, minute = 0).withShiftPattern("CYCLE:1-1", noon).shiftPatternStartDate
        )
        assertEquals(
            "2027-01-01",
            AlarmEditUiState(hour = 12, minute = 0).withShiftPattern("CYCLE:1-1", noon).shiftPatternStartDate
        )
    }

    @Test
    fun `changing the cycle keeps its start date`() {
        val draft = AlarmEditUiState(hour = 7, shiftPattern = "CYCLE:1-1", shiftPatternStartDate = "2026-12-20")

        assertEquals("2026-12-20", draft.withShiftPattern("CYCLE:2-2-3", noon).shiftPatternStartDate)
        assertEquals("", draft.withShiftPattern("", noon).shiftPatternStartDate)
    }

    @Test
    fun `a shift preset still starts today and keeps the weekday chips`() {
        val draft = AlarmEditUiState(hour = 7, repeatDays = setOf(DayOfWeek.MONDAY))
            .withShiftPattern("PANAMA", noon)

        assertEquals("2026-12-31", draft.shiftPatternStartDate)
        assertEquals(setOf(DayOfWeek.MONDAY), draft.repeatDays)
    }
}
