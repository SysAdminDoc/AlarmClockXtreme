package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipPlacePolicyTest {
    private val alarm = Alarm(
        id = 4L, hour = 7, minute = 0, nextTriggerTime = RING,
        skipPlaceEnabled = true, skipPlaceLat = 51.5, skipPlaceLng = -0.125, skipPlaceRadius = 200
    )

    @Test
    fun `only a fresh fix whose whole circle lies inside counts as there`() {
        assertEquals(Verdict.INSIDE, verdict(metersNorth = 0, accuracy = 30f))
        assertEquals(Verdict.INSIDE, verdict(metersNorth = 150, accuracy = 40f))
        assertEquals("the edge of the circle is outside", Verdict.UNSURE, verdict(metersNorth = 150, accuracy = 60f))
        assertEquals("an approximate fix", Verdict.UNSURE, verdict(metersNorth = 0, accuracy = 2_000f))
        assertEquals("no accuracy given", Verdict.UNSURE, verdict(metersNorth = 0, accuracy = null))
        assertEquals("a nonsense accuracy", Verdict.UNSURE, verdict(metersNorth = 0, accuracy = 0f))
        assertEquals("an old fix", Verdict.UNSURE, verdict(metersNorth = 0, accuracy = 30f, ageMinutes = 6))
        assertEquals("a fix from the future", Verdict.UNSURE, verdict(metersNorth = 0, accuracy = 30f, ageMinutes = -1))
        assertEquals(Verdict.UNSURE, verdict(metersNorth = 210, accuracy = 30f))
        assertEquals(Verdict.OUTSIDE, verdict(metersNorth = 400, accuracy = 30f))
    }

    @Test
    fun `a place too small to confirm is widened`() {
        assertEquals(SkipPlacePolicy.MIN_RADIUS_METERS, alarm.copy(skipPlaceRadius = 10).sanitized().skipPlaceRadius)
    }

    @Test
    fun `the check comes before anything of the alarm starts`() {
        val now = RING - 10 * HOUR
        assertEquals(RING - 3 * MINUTE, SkipPlacePolicy.checkAt(alarm, RING, now))
        assertEquals(
            RING - 33 * MINUTE,
            SkipPlacePolicy.checkAt(alarm.copy(hueEnabled = true, huePreWakeMinutes = 30), RING, now)
        )
        assertEquals(
            RING - 48 * MINUTE,
            SkipPlacePolicy.checkAt(
                alarm.copy(
                    hueEnabled = true, huePreWakeMinutes = 30, smartAlarmEnabled = true, smartAlarmWindowMinutes = 45
                ),
                RING,
                now
            )
        )
        assertEquals(
            "lamps that are off need no head start",
            RING - 3 * MINUTE,
            SkipPlacePolicy.checkAt(alarm.copy(hueEnabled = false, huePreWakeMinutes = 30), RING, now)
        )
    }

    @Test
    fun `an alarm set late is looked at now, or not at all when it's about to ring`() {
        assertEquals(RING - 2 * MINUTE, SkipPlacePolicy.checkAt(alarm, RING, RING - 2 * MINUTE))
        assertNull(SkipPlacePolicy.checkAt(alarm, RING, RING - 59_000L))
    }

    @Test
    fun `an alarm that changed since the check was set keeps its ring`() {
        val now = RING - 2 * MINUTE
        assertTrue(SkipPlacePolicy.stillDue(alarm, RING, now))
        assertFalse("moved", SkipPlacePolicy.stillDue(alarm.copy(nextTriggerTime = RING + MINUTE), RING, now))
        assertFalse("off", SkipPlacePolicy.stillDue(alarm.copy(isEnabled = false), RING, now))
        assertFalse("setting off", SkipPlacePolicy.stillDue(alarm.copy(skipPlaceEnabled = false), RING, now))
        assertFalse(
            "no place", SkipPlacePolicy.stillDue(alarm.copy(skipPlaceLat = 0.0, skipPlaceLng = 0.0), RING, now)
        )
        assertFalse("seconds away", SkipPlacePolicy.stillDue(alarm, RING, RING - 14_000L))
    }

    private fun verdict(metersNorth: Int, accuracy: Float?, ageMinutes: Int = 0) = SkipPlacePolicy.verdict(
        alarm,
        PlaceFix(51.5 + metersNorth / 111_195.0, -0.125, accuracy, ageMinutes * MINUTE)
    )

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val RING = 1_800_000_000_000L
    }
}
