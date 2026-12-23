package com.sysadmindoc.alarmclock.domain

import android.content.Context
import java.time.LocalDateTime

/**
 * The ring of each repeating alarm that must not come back: one the user
 * skipped, or one that already rang ahead of its time.
 *
 * Moving on used to be only a later stored trigger, so any pass that worked
 * the alarm out again (a clock correction, a pause or vacation change, exact
 * alarms granted back) armed the skipped day again. [AlarmScheduler] now
 * starts looking after this time whenever it works an alarm out.
 *
 * Kept as a local date and time in the alarm's own zone, so a skipped "7:00 AM
 * tomorrow" is still tomorrow's after a flight. Switching the alarm off or
 * changing when it rings forgets it, and so does the time passing.
 */
object SkippedOccurrences {
    private const val PREFS_NAME = "skipped_occurrences"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(alarmId: Long) = "through_$alarmId"

    fun find(context: Context, alarmId: Long): LocalDateTime? {
        if (alarmId <= 0L) return null
        val stored = prefs(context).getString(key(alarmId), null) ?: return null
        return runCatching { LocalDateTime.parse(stored) }.getOrNull()
    }

    fun set(context: Context, alarmId: Long, occurrence: LocalDateTime) {
        if (alarmId <= 0L) return
        prefs(context).edit().putString(key(alarmId), occurrence.toString()).apply()
    }

    fun clear(context: Context, alarmId: Long) {
        if (alarmId <= 0L) return
        val store = prefs(context)
        if (store.contains(key(alarmId))) store.edit().remove(key(alarmId)).apply()
    }
}
