package com.sysadmindoc.alarmclock.data.readiness

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.isPaused
import com.sysadmindoc.alarmclock.domain.VacationAlarmPolicy

enum class DoNotDisturb {
    OFF, PRIORITY_ONLY, ALARMS_ONLY, TOTAL_SILENCE, UNKNOWN;

    companion object {
        fun from(interruptionFilter: Int?): DoNotDisturb = when (interruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> OFF
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> PRIORITY_ONLY
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> ALARMS_ONLY
            NotificationManager.INTERRUPTION_FILTER_NONE -> TOTAL_SILENCE
            else -> UNKNOWN
        }
    }
}

/** What's switched on right now that stops or mutes an alarm without anything being broken. */
data class AlarmBlockers(
    /** 0 when alarms aren't paused. */
    val pausedUntil: Long = 0L,
    val vacationModeOn: Boolean = false,
    /** 0 unless today is one of the vacation days. */
    val awayUntil: Long = 0L,
    val doNotDisturb: DoNotDisturb = DoNotDisturb.UNKNOWN,
    /** Null when the phone wouldn't say. */
    val alarmVolume: Int? = null,
    val alarmVolumeMax: Int? = null
) {
    val volumeIsLow: Boolean get() = alarmVolume != null && alarmVolume <= 1

    companion object {
        fun read(
            context: Context,
            settings: AppSettings,
            now: Long = System.currentTimeMillis()
        ): AlarmBlockers {
            val audio = context.getSystemService(AudioManager::class.java)
            val filter = runCatching {
                context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            }.getOrNull()
            return AlarmBlockers(
                pausedUntil = if (settings.isPaused(now)) settings.pauseUntilMillis else 0L,
                vacationModeOn = settings.vacationModeEnabled,
                awayUntil = if (VacationAlarmPolicy.isActive(settings, now)) settings.vacationEndMillis else 0L,
                doNotDisturb = DoNotDisturb.from(filter),
                alarmVolume = runCatching { audio?.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrNull(),
                alarmVolumeMax = runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_ALARM) }.getOrNull()
            )
        }
    }
}
