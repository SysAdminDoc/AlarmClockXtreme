package com.sysadmindoc.alarmclock.wear

object WearAlarmData {
    const val PATH_NEXT_ALARM = "/alarmclockxtreme/next_alarm"
    const val PATH_ACTION_SKIP = "/alarmclockxtreme/action/skip"
    const val PATH_ACTION_SNOOZE = "/alarmclockxtreme/action/snooze"
    const val PATH_ACTION_DISMISS = "/alarmclockxtreme/action/dismiss"
    const val PATH_ACTION_SYNC = "/alarmclockxtreme/action/sync"

    const val KEY_HAS_ALARM = "has_alarm"
    const val KEY_ALARM_ID = "alarm_id"
    const val KEY_LABEL = "label"
    const val KEY_TIME_LABEL = "time_label"
    const val KEY_TRIGGER_TIME = "trigger_time"
    const val KEY_IS_FIRING = "is_firing"
    const val KEY_UPDATED_AT = "updated_at"
    const val KEY_TIMEZONE_POLICY = "timezone_policy"
    const val KEY_FIXED_TIMEZONE_ID = "fixed_timezone_id"
}
