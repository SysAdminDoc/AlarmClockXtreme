package com.sysadmindoc.alarmclock.domain

import android.content.Context

/**
 * The holiday that moved or silenced an alarm's next ring, for the note on its
 * card. Like [CalendarSkipMarks], [AlarmScheduler] clears an alarm's mark when
 * it works out a new ring and writes it only when the holiday step skipped one.
 */
object HolidaySkipMarks {
    data class Mark(val origin: Long, val holiday: String)

    private const val PREFS_NAME = "holiday_skip_marks"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun originKey(alarmId: Long) = "origin_$alarmId"
    private fun nameKey(alarmId: Long) = "name_$alarmId"

    fun find(context: Context, alarmId: Long): Mark? {
        val store = prefs(context)
        val name = store.getString(nameKey(alarmId), null) ?: return null
        return Mark(store.getLong(originKey(alarmId), 0L), name)
    }

    fun set(context: Context, alarmId: Long, mark: Mark) {
        if (alarmId <= 0L || mark.holiday.isBlank()) return
        prefs(context).edit()
            .putLong(originKey(alarmId), mark.origin)
            .putString(nameKey(alarmId), mark.holiday)
            .apply()
    }

    fun clear(context: Context, alarmId: Long) {
        val store = prefs(context)
        if (!store.contains(nameKey(alarmId))) return
        store.edit().remove(originKey(alarmId)).remove(nameKey(alarmId)).apply()
    }
}
