package com.sysadmindoc.alarmclock.data.share

import com.sysadmindoc.alarmclock.data.backup.toAlarmBackup
import com.sysadmindoc.alarmclock.data.backup.toAlarmOrNull
import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A "pause until a date" is the owner's own plan for that alarm. A backup
 * keeps it, but a shared alarm arrives ready to ring on its own schedule.
 */
class AlarmSharePauseTest {

    private val paused = Alarm(
        id = 9L,
        hour = 7,
        minute = 0,
        label = "Gym",
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
        pausedUntilMillis = 1_900_000_000_000L
    )

    @Test
    fun `a shared alarm never carries the sender's pause`() {
        val received = AlarmShareCodec.decodeJson(AlarmShareCodec.encodeJson(paused))

        assertEquals(0L, received.pausedUntilMillis)
        assertEquals("Gym", received.label)
        assertEquals(paused.repeatDays, received.repeatDays)
    }

    @Test
    fun `an imported alarm starts unpaused`() {
        val imported = AlarmShareCodec.prepareImportedAlarm(paused, defaultLabel = "Shared alarm")

        assertEquals(0L, imported.pausedUntilMillis)
    }

    @Test
    fun `a backup keeps the pause`() {
        val restored = requireNotNull(paused.toAlarmBackup().toAlarmOrNull())

        assertEquals(paused.pausedUntilMillis, restored.pausedUntilMillis)
    }
}
