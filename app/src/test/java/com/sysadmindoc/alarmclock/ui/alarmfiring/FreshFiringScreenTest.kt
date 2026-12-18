package com.sysadmindoc.alarmclock.ui.alarmfiring

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshFiringScreenTest {

    private fun decide(
        incomingAlarmId: Long = 7L,
        incomingIsTest: Boolean = false,
        incomingFireId: String = "7:1000",
        currentIsEarlyDismiss: Boolean = false,
        incomingIsEarlyDismiss: Boolean = false
    ) = needsFreshFiringScreen(
        currentAlarmId = 7L,
        currentIsTest = false,
        currentFireId = "7:1000",
        incomingAlarmId = incomingAlarmId,
        incomingIsTest = incomingIsTest,
        incomingFireId = incomingFireId,
        currentIsEarlyDismiss = currentIsEarlyDismiss,
        incomingIsEarlyDismiss = incomingIsEarlyDismiss
    )

    @Test
    fun `the snoozed ring takes over the silent screen it was opened early on (#84)`() {
        // Same alarm, same snoozed occurrence, so the same fire id.
        assertTrue(decide(currentIsEarlyDismiss = true))
    }

    @Test
    fun `a silent early screen never replaces one that is ringing (#84)`() {
        assertFalse(decide(incomingIsEarlyDismiss = true))
        assertFalse(decide(incomingAlarmId = 8L, incomingFireId = "8:1000", incomingIsEarlyDismiss = true))
    }

    @Test
    fun `another snoozed alarm opened early replaces a silent screen (#84)`() {
        assertTrue(
            decide(
                incomingAlarmId = 8L,
                incomingFireId = "8:1000",
                currentIsEarlyDismiss = true,
                incomingIsEarlyDismiss = true
            )
        )
    }

    @Test
    fun `the same fire coming back keeps the screen`() {
        assertFalse(decide())
    }

    @Test
    fun `a snooze of the same alarm firing again gets a fresh screen`() {
        assertTrue(decide(incomingFireId = "7:1600"))
    }

    @Test
    fun `a different alarm gets a fresh screen`() {
        assertTrue(decide(incomingAlarmId = 8L, incomingFireId = "8:1000"))
    }

    @Test
    fun `a real alarm replacing a test gets a fresh screen`() {
        assertTrue(decide(incomingIsTest = true))
    }

    @Test
    fun `a launch without a fire id keeps the screen`() {
        assertFalse(decide(incomingFireId = ""))
    }

    @Test
    fun `a launch without an alarm id keeps the screen`() {
        assertFalse(decide(incomingAlarmId = -1L, incomingFireId = "other"))
    }
}
