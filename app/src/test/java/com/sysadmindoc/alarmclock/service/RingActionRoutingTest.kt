package com.sysadmindoc.alarmclock.service

import com.sysadmindoc.alarmclock.service.RingActionRouting.Target
import org.junit.Assert.assertEquals
import org.junit.Test

/** A dismiss or snooze acts on the alarm it names and never stops a different one that is ringing. */
class RingActionRoutingTest {

    private fun route(
        ringing: Long,
        ringingIsTest: Boolean = false,
        alarm: Long,
        testRun: Boolean = false,
        early: Boolean = false
    ) = RingActionRouting.target(ringing, ringingIsTest, alarm, testRun, early)

    @Test
    fun `with nothing ringing the action ends the alarm it names`() {
        assertEquals(Target.RINGING, route(ringing = -1L, alarm = 7L))
        assertEquals(Target.RINGING, route(ringing = -1L, alarm = 7L, early = true))
        assertEquals(Target.RINGING, route(ringing = -1L, alarm = 7L, testRun = true))
    }

    @Test
    fun `an action for the ringing alarm ends that ring`() {
        assertEquals(Target.RINGING, route(ringing = 7L, alarm = 7L))
        assertEquals(Target.RINGING, route(ringing = 7L, alarm = 7L, early = true))
    }

    @Test
    fun `an action for another alarm leaves the ringing one alone`() {
        assertEquals(Target.OTHER_ALARM, route(ringing = 8L, alarm = 7L))
        assertEquals(Target.OTHER_ALARM, route(ringing = 8L, alarm = 7L, early = true))
        assertEquals(Target.OTHER_ALARM, route(ringing = 8L, ringingIsTest = true, alarm = 7L))
    }

    @Test
    fun `a test action never ends a real ring or another test`() {
        assertEquals(Target.REFUSED, route(ringing = 7L, alarm = 7L, testRun = true))
        assertEquals(Target.REFUSED, route(ringing = 8L, alarm = 7L, testRun = true))
        assertEquals(Target.REFUSED, route(ringing = 8L, ringingIsTest = true, alarm = 7L, testRun = true))
        assertEquals(Target.RINGING, route(ringing = 7L, ringingIsTest = true, alarm = 7L, testRun = true))
    }

    @Test
    fun `ending a snoozed alarm early never ends a test of it`() {
        assertEquals(Target.REFUSED, route(ringing = 7L, ringingIsTest = true, alarm = 7L, early = true))
    }

    @Test
    fun `an action with no alarm id never ends another ring`() {
        assertEquals(Target.REFUSED, route(ringing = 8L, alarm = -1L))
        assertEquals(Target.REFUSED, route(ringing = 8L, alarm = 0L))
    }

    @Test
    fun `a snoozed alarm ended early is placed when its quiet screen opened`() {
        val now = 1_000_000L
        assertEquals(now - 45_000L, RingActionRouting.firedAtForAction(now + 300_000L, now, earlyDismiss = true, challengeSolveTimeMs = 45_000L))
        assertEquals(now, RingActionRouting.firedAtForAction(now + 300_000L, now, earlyDismiss = true, challengeSolveTimeMs = -5L))
    }

    @Test
    fun `any other ring is placed at its scheduled time once that has passed`() {
        val now = 1_000_000L
        assertEquals(now - 60_000L, RingActionRouting.firedAtForAction(now - 60_000L, now, earlyDismiss = false, challengeSolveTimeMs = 0L))
        assertEquals(now, RingActionRouting.firedAtForAction(now + 60_000L, now, earlyDismiss = false, challengeSolveTimeMs = 0L))
        assertEquals(now, RingActionRouting.firedAtForAction(0L, now, earlyDismiss = false, challengeSolveTimeMs = 0L))
    }
}
