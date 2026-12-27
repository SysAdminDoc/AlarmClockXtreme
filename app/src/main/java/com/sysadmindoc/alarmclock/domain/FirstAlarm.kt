package com.sysadmindoc.alarmclock.domain

import android.content.Context
import android.content.SharedPreferences
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import java.time.DayOfWeek
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * The alarm a new install starts with. It is off, because somebody who only
 * looks around on a Sunday evening shouldn't be woken at 6:00 AM by an app
 * that never said it would. The last setup step offers to turn it on.
 */
object FirstAlarm {
    const val PREFS_NAME = "app_prefs"
    const val SEEDED_KEY = "default_alarm_seeded"
    private const val ID_KEY = "first_alarm_id"

    fun isSeeded(context: Context): Boolean = prefs(context).getBoolean(SEEDED_KEY, false)

    suspend fun seed(context: Context, repository: AlarmRepository, label: String) {
        val id = repository.save(
            Alarm(
                hour = 6,
                minute = 0,
                label = label,
                isEnabled = false,
                repeatDays = DayOfWeek.entries.toSet() - setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                vibrationEnabled = true,
                snoozeDurationMinutes = 10,
                challengeType = "NONE"
            )
        )
        prefs(context).edit().putLong(ID_KEY, id).putBoolean(SEEDED_KEY, true).apply()
    }

    /** The row's id, or 0 on an install from before the alarm started switched off. */
    fun id(context: Context): Flow<Long> = callbackFlow {
        val prefs = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, key ->
            if (key == ID_KEY) trySend(changed.getLong(ID_KEY, 0L))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(prefs.getLong(ID_KEY, 0L))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
