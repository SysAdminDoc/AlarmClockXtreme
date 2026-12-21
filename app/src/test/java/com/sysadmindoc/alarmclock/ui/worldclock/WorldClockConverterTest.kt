package com.sysadmindoc.alarmclock.ui.worldclock

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class WorldClockConverterTest {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val dateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

    @Test
    fun `snaps offsets to 15 minute steps within plus or minus 24 hours`() {
        assertEquals(0, WorldClockViewModel.snapConverterOffsetMinutes(0))
        assertEquals(15, WorldClockViewModel.snapConverterOffsetMinutes(8))
        assertEquals(15, WorldClockViewModel.snapConverterOffsetMinutes(22))
        assertEquals(30, WorldClockViewModel.snapConverterOffsetMinutes(23))
        assertEquals(-15, WorldClockViewModel.snapConverterOffsetMinutes(-8))
        assertEquals(1440, WorldClockViewModel.snapConverterOffsetMinutes(2000))
        assertEquals(-1440, WorldClockViewModel.snapConverterOffsetMinutes(-2000))
    }

    @Test
    fun `updates day boundary badges for tomorrow and yesterday accurately`() {
        val localReference = ZonedDateTime.of(2026, 6, 15, 22, 0, 0, 0, ZoneId.of("America/New_York"))

        val tokyo = WorldClockViewModel.buildEntry(
            zoneId = "Asia/Tokyo",
            referenceNow = localReference,
            timeFormatter = timeFormatter,
            dateFormatter = dateFormatter
        )
        assertNotNull(tokyo)
        assertEquals("11:00", tokyo!!.time)
        assertEquals(WorldClockDayRelation.TOMORROW, tokyo.dayRelation)

        val localEarly = ZonedDateTime.of(2026, 6, 15, 1, 0, 0, 0, ZoneId.of("Asia/Tokyo"))
        val newYork = WorldClockViewModel.buildEntry(
            zoneId = "America/New_York",
            referenceNow = localEarly,
            timeFormatter = timeFormatter,
            dateFormatter = dateFormatter
        )
        assertNotNull(newYork)
        assertEquals("12:00", newYork!!.time)
        assertEquals(WorldClockDayRelation.YESTERDAY, newYork.dayRelation)

        val london = WorldClockViewModel.buildEntry(
            zoneId = "Europe/London",
            referenceNow = ZonedDateTime.of(2026, 6, 15, 12, 0, 0, 0, ZoneId.of("America/New_York")),
            timeFormatter = timeFormatter,
            dateFormatter = dateFormatter
        )
        assertNotNull(london)
        assertEquals(WorldClockDayRelation.TODAY, london!!.dayRelation)
    }

    @Test
    fun `scrubbing across a DST transition recomputes offset hours accurately`() {
        // US Eastern springs forward on 2026-03-08 at 02:00 EST -> 03:00 EDT;
        // UK stays on GMT until late March, so New York -> London narrows from +5h to +4h.
        val beforeDst = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, ZoneId.of("America/New_York"))
        val londonBefore = WorldClockViewModel.buildEntry(
            zoneId = "Europe/London",
            referenceNow = beforeDst,
            timeFormatter = timeFormatter,
            dateFormatter = dateFormatter
        )!!
        assertEquals(5.0, londonBefore.offsetHours, 0.001)
        assertEquals("06:30", londonBefore.time)

        val afterDst = beforeDst.plusMinutes(120)
        val londonAfter = WorldClockViewModel.buildEntry(
            zoneId = "Europe/London",
            referenceNow = afterDst,
            timeFormatter = timeFormatter,
            dateFormatter = dateFormatter
        )!!
        assertEquals(4.0, londonAfter.offsetHours, 0.001)
        assertEquals("08:30", londonAfter.time)
        assertEquals(WorldClockDayRelation.TODAY, londonAfter.dayRelation)
    }
}
