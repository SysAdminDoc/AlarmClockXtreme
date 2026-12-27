package com.sysadmindoc.alarmclock.worker

import android.content.Context
import com.sysadmindoc.alarmclock.data.preferences.AppSettings

/** The background checks a setting switches on or off, for when no switch was tapped. */
object SettingsWork {

    /** Run at app start and after a restore. [source] says which, for the calendar check's log. */
    fun sync(context: Context, settings: AppSettings, source: String) {
        LowBatteryFailsafeWorker.syncSchedule(context, settings.lowBatteryFailsafeEnabled)
        if (settings.calendarAutoAlarmEnabled) {
            CalendarAutoAlarmWorker.schedulePeriodic(context)
        } else {
            CalendarAutoAlarmWorker.cancelPeriodic(context)
        }
        CalendarAutoAlarmWorker.enqueueRefresh(context, source)
        if (settings.updateCheckEnabled) UpdateCheckWorker.schedule(context) else UpdateCheckWorker.cancel(context)
    }
}
