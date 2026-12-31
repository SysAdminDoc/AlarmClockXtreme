package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "No snoozing after 7:30": the last snooze ends at the cutoff, and then there are none. */
class SnoozeCutoffTest {
    private val zone = ZoneId.of("America/New_York")

    private fun alarm(time: String, cutoff: String?) = Alarm(
        id = 1L,
        hour = time.substringBefore(':').toInt(),
        minute = time.substringAfter(':').toInt(),
        snoozeDurationMinutes = 10,
        maxSnoozeCount = 0,
        snoozeCutoffMinute = cutoff
            ?.let { it.substringBefore(':').toInt() * 60 + it.substringAfter(':').toInt() }
            ?: Alarm.NO_SNOOZE_CUTOFF
    )

    private fun at(text: String): Long = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun cutoff(alarm: Alarm, ring: String) = SnoozeCutoff.at(alarm, at(ring), zone)

    @Test
    fun `an alarm without a cutoff snoozes as before`() {
        val plain = alarm("07:00", null)

        assertNull(cutoff(plain, "2026-12-31T07:00"))
        assertFalse(SnoozeCutoff.reached(null, at("2026-12-31T23:59")))
        assertNull(SnoozeCutoff.minutesLeft(null, 0L))
        assertEquals(
            at("2026-12-31T07:10"),
            SnoozeCutoff.snoozeEnd(plain, 1, at("2026-12-31T07:00"), null)
        )
    }

    @Test
    fun `the last snooze is trimmed to the cutoff and then there are none`() {
        val alarm = alarm("07:00", "07:30")
        val cutoffAt = cutoff(alarm, "2026-12-31T07:00")

        assertEquals(at("2026-12-31T07:30"), cutoffAt)
        assertEquals(
            at("2026-12-31T07:25"),
            SnoozeCutoff.snoozeEnd(alarm, 2, at("2026-12-31T07:15"), cutoffAt)
        )
        assertEquals(cutoffAt, SnoozeCutoff.snoozeEnd(alarm, 3, at("2026-12-31T07:26"), cutoffAt))
        assertFalse(SnoozeCutoff.reached(cutoffAt, at("2026-12-31T07:29:50")))
        assertTrue(SnoozeCutoff.reached(cutoffAt, at("2026-12-31T07:30")))
        assertTrue(SnoozeCutoff.reached(cutoffAt, at("2026-12-31T09:00")))
    }

    @Test
    fun `a cutoff after midnight belongs to the day after the ring`() {
        val alarm = alarm("23:50", "00:30")
        // The second ring is after midnight; the cutoff still counts from the first.
        val cutoffAt = cutoff(alarm, "2026-12-31T23:50")

        assertEquals(at("2027-01-01T00:30"), cutoffAt)
        assertFalse(SnoozeCutoff.reached(cutoffAt, at("2027-01-01T00:20")))
        assertEquals(cutoffAt, SnoozeCutoff.snoozeEnd(alarm, 4, at("2027-01-01T00:25"), cutoffAt))
        assertTrue(SnoozeCutoff.reached(cutoffAt, at("2027-01-01T00:30")))
    }

    @Test
    fun `a ring moved past the cutoff or brought forward keeps the alarm's own one`() {
        val alarm = alarm("07:00", "07:30")

        assertEquals(at("2026-12-31T07:30"), cutoff(alarm, "2026-12-31T07:40"))
        assertEquals(at("2026-12-31T07:30"), cutoff(alarm, "2026-12-31T05:30"))
        assertEquals(at("2027-01-01T00:20"), cutoff(alarm("00:10", "00:20"), "2026-12-31T23:40"))
    }

    @Test
    fun `an alarm kept on another time zone has its cutoff there`() {
        val alarm = alarm("07:00", "07:30").copy(
            timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED,
            fixedTimezoneId = "Europe/London"
        )

        assertEquals(at("2026-12-31T02:30"), cutoff(alarm, "2026-12-31T02:00"))
    }

    @Test
    fun `the cutoff stays on the clock across a clock change`() {
        // 2:00 to 3:00 doesn't exist on 2027-03-14 in New York.
        val alarm = alarm("01:30", "03:30")

        val cutoffAt = cutoff(alarm, "2027-03-14T01:30")

        assertEquals(at("2027-03-14T03:30"), cutoffAt)
        assertEquals(60, SnoozeCutoff.minutesLeft(cutoffAt, at("2027-03-14T01:30")))
    }

    @Test
    fun `progressive, exact and until-a-time snoozes all stop at the cutoff`() {
        val alarm = alarm("07:00", "07:30").copy(progressiveSnooze = true)
        val cutoffAt = cutoff(alarm, "2026-12-31T07:00")

        // The third progressive snooze is 7 minutes, so it still fits at 7:20.
        assertEquals(
            at("2026-12-31T07:27"),
            SnoozeCutoff.snoozeEnd(alarm, 3, at("2026-12-31T07:20"), cutoffAt)
        )
        assertEquals(cutoffAt, SnoozeCutoff.snoozeEnd(alarm, 3, at("2026-12-31T07:25"), cutoffAt))
        assertEquals(
            cutoffAt,
            SnoozeCutoff.snoozeEnd(alarm, 1, at("2026-12-31T07:00"), cutoffAt, customMinutes = 60)
        )
        assertEquals(
            cutoffAt,
            SnoozeCutoff.snoozeEnd(
                alarm, 1, at("2026-12-31T07:00"), cutoffAt, untilMillis = at("2026-12-31T08:15")
            )
        )
        assertEquals(
            at("2026-12-31T07:12"),
            SnoozeCutoff.snoozeEnd(
                alarm, 1, at("2026-12-31T07:00"), cutoffAt, untilMillis = at("2026-12-31T07:12")
            )
        )
    }

    @Test
    fun `the choices left on screen are the ones that fit`() {
        val cutoffAt = at("2026-12-31T07:30")

        assertEquals(30, SnoozeCutoff.minutesLeft(cutoffAt, at("2026-12-31T07:00")))
        assertEquals(9, SnoozeCutoff.minutesLeft(cutoffAt, at("2026-12-31T07:20:30")))
        assertEquals(0, SnoozeCutoff.minutesLeft(cutoffAt, at("2026-12-31T07:45")))
    }

    @Test
    fun `past the cutoff a snooze goes the way of a used-up cap`() {
        val plain = alarm("07:00", "07:30")
        val gated = plain.copy(challengeType = "MATH_EASY")

        assertEquals(SnoozeCapOutcome.AUTO_DISMISS, SnoozeCapPolicy.outcomeFor(plain, 0, pastCutoff = true))
        assertEquals(SnoozeCapOutcome.REFUSE, SnoozeCapPolicy.outcomeFor(gated, 0, pastCutoff = true))
        assertFalse(SnoozeCapPolicy.canSnooze(gated, 0, pastCutoff = true))
        assertEquals(SnoozeCapOutcome.SNOOZE, SnoozeCapPolicy.outcomeFor(gated, 0, pastCutoff = false))
    }

    @Test
    fun `an unanswered alarm past its cutoff ends as missed instead of snoozing itself`() {
        val alarm = alarm("07:00", "07:30")

        fun snoozesItself(pastCutoff: Boolean) = SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(
            alarm = alarm,
            snoozeCount = 1,
            autoSnoozeOnTimeoutEnabled = true,
            unansweredRounds = 1,
            pastCutoff = pastCutoff
        )

        assertTrue(snoozesItself(pastCutoff = false))
        assertFalse(snoozesItself(pastCutoff = true))
    }
}
