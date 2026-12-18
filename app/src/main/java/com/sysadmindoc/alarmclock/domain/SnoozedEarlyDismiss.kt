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

    /**
     * Whether the service may act on an early dismiss of [alarmId]. Nothing
     * ringing, or this very alarm ringing for real (its snooze ran out while
     * the challenge was being solved), both end it. Another alarm, or a test,
     * ringing meanwhile is left alone, and the snooze stays.
     */
    fun serviceMayDismiss(ringingAlarmId: Long, ringingIsTest: Boolean, alarmId: Long): Boolean =
        ringingAlarmId == -1L || (ringingAlarmId == alarmId && !ringingIsTest)
}
