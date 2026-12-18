package com.sysadmindoc.alarmclock.domain

import android.content.Context
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService

/**
 * Ending a snoozed alarm before it rings again (#84). The ringing screen opens
 * without a sound and with every challenge the alarm has, so a solved
 * challenge ends the alarm the same way it would at the snoozed ring.
 * [SnoozedAlarmLock] still closes every way out that skips the challenge.
 */
object SnoozedEarlyDismiss {

    /**
     * When [alarmId]'s snooze ends, while it can still be ended early, or 0.
     * Not while it is ringing: the ringing screen is already up for that.
     */
    fun snoozedUntil(
        context: Context,
        alarmId: Long,
        nowMillis: Long = System.currentTimeMillis(),
        ringingAlarmId: Long = AlarmService.activeAlarmId
    ): Long {
        if (alarmId <= 0L || ringingAlarmId == alarmId) return 0L
        val until = AlarmRuntimeState.snoozedUntil(context, alarmId)
        return until.takeIf { it > nowMillis } ?: 0L
    }
}
