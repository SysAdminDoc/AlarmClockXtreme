package com.sysadmindoc.alarmclock.ui.alarmedit

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** The editor's list of coming rings follows "Change only the next ring". */
class ForecastOneOffRingTest {
    private val monday = LocalDate.of(2026, 6, 8)
    private val normal = List(3) { ForecastEntry(millis(monday.plusDays(it.toLong()).atTime(7, 0))) }
    private val changedTo = LocalDateTime.of(2026, 6, 8, 6, 15)
    private val stored = Alarm(id = 1L, hour = 7, minute = 0, repeatDays = DayOfWeek.entries.toSet())
        .withOneOffRing(changedTo, monday)

    @Test
    fun `the changed ring takes the place of that day's normal one`() {
        val shown = normal.withOneOffRing(stored.copy(nextTriggerTime = millis(changedTo)))

        assertEquals(listOf(millis(changedTo), normal[1].timeMillis, normal[2].timeMillis), shown.map { it.timeMillis })
    }

    @Test
    fun `one that isn't set to ring leaves the list alone`() {
        assertEquals(normal, normal.withOneOffRing(stored.copy(nextTriggerTime = normal[0].timeMillis)))
        assertEquals(normal, normal.withOneOffRing(stored.withoutOneOffRing()))
    }

    private fun millis(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
