package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSnoozeOnTimeoutTest {

    @Test
    fun `disabled global opt-in never auto-snoozes on timeout`() {
        val alarm = Alarm(id = 1, snoozeEnabled = true, maxSnoozeCount = 3)
        assertFalse(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 0, autoSnoozeOnTimeoutEnabled = false))
    }

    @Test
    fun `enabled opt-in auto-snoozes while snoozes remain then falls back to missed at cap`() {
        val alarm = Alarm(id = 2, snoozeEnabled = true, maxSnoozeCount = 2)
        assertTrue(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 0, autoSnoozeOnTimeoutEnabled = true))
        assertTrue(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 1, autoSnoozeOnTimeoutEnabled = true))
        assertFalse(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 2, autoSnoozeOnTimeoutEnabled = true))
    }

    @Test
    fun `unlimited snoozes keep auto-snoozing while snooze is enabled`() {
        val alarm = Alarm(id = 3, snoozeEnabled = true, maxSnoozeCount = 0)
        assertTrue(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 5, autoSnoozeOnTimeoutEnabled = true))
    }

    @Test
    fun `alarm with snooze disabled falls back to missed even when opt-in is on`() {
        val alarm = Alarm(id = 4, snoozeEnabled = false, maxSnoozeCount = 3)
        assertFalse(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 0, autoSnoozeOnTimeoutEnabled = true))
    }

    @Test
    fun `challenge alarm respects max snooze cap before falling back to missed`() {
        val alarm = Alarm(id = 5, snoozeEnabled = true, maxSnoozeCount = 1, challengeType = "MATH_EASY")
        assertTrue(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 0, autoSnoozeOnTimeoutEnabled = true))
        assertFalse(SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(alarm, snoozeCount = 1, autoSnoozeOnTimeoutEnabled = true))
    }
}
