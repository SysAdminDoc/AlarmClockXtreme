package com.sysadmindoc.alarmclock.wear

import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayWearNextAlarmBridgeTest {

    private val now = 1_700_000_000_000L

    @Test
    fun resolvePublishableAlarmKeepsFiringAlarmWhenTriggerTimeHasPassed() {
        val firing = Alarm(
            id = 42L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            nextTriggerTime = now - 5_000L
        )

        val resolved = PlayWearNextAlarmBridge.resolvePublishableAlarm(
            alarm = firing,
            firingAlarmId = 42L,
            nowMillis = now
        )

        assertEquals(firing, resolved)
    }

    @Test
    fun resolvePublishableAlarmFiltersPastIdleAlarm() {
        val pastIdle = Alarm(
            id = 42L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            nextTriggerTime = now - 5_000L
        )

        val resolved = PlayWearNextAlarmBridge.resolvePublishableAlarm(
            alarm = pastIdle,
            firingAlarmId = -1L,
            nowMillis = now
        )

        assertNull(resolved)
    }

    @Test
    fun resolvePublishableAlarmKeepsEnabledFutureAlarm() {
        val future = Alarm(
            id = 7L,
            hour = 8,
            minute = 30,
            isEnabled = true,
            nextTriggerTime = now + 3_600_000L
        )

        val resolved = PlayWearNextAlarmBridge.resolvePublishableAlarm(
            alarm = future,
            firingAlarmId = -1L,
            nowMillis = now
        )

        assertEquals(future, resolved)
    }
}
