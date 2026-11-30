package com.sysadmindoc.alarmclock.domain

import android.content.Context
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState

/**
 * A snoozed alarm that needs a challenge to stop can only be ended by that
 * challenge. Skip next, switching it off or deleting it from a notification
 * or the list would end it without one, so those ways out are closed until it
 * rings again. An alarm without a challenge keeps its skip, and a planned skip
 * before the first ring is still allowed since nothing was snoozed yet.
 */
object SnoozedAlarmLock {

    fun isLocked(context: Context, alarm: Alarm, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!SnoozeCapPolicy.hasDismissGate(alarm)) return false
        return AlarmRuntimeState.snoozeCount(context, alarm.id) > 0 ||
            AlarmRuntimeState.snoozedUntil(context, alarm.id) > nowMillis
    }
}
