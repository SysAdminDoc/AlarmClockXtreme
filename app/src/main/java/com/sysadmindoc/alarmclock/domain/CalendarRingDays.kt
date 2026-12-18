package com.sysadmindoc.alarmclock.domain

import android.annotation.SuppressLint
import android.content.Context
import java.time.LocalDate

/**
 * The meeting day each calendar auto-alarm ring was armed for.
 *
 * History rows carry the time a ring was set for, and the calendar worker
 * reads them back to decide which days are done. A commute-aware or
 * weather-early ring can come hours before its meeting, so a ring for a 00:30
 * meeting can land before that day's lead-shifted window and count for the
 * wrong day. Recording the day at arm time also spares a second paid route
 * lookup to work the lead out again.
 */
object CalendarRingDays {
    private const val PREFS_NAME = "calendar_ring_days"
    private const val KEEP = 6

    data class Ring(val ringAt: Long, val day: LocalDate)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(alarmId: Long) = "rings_$alarmId"

    fun read(context: Context, alarmId: Long): List<Ring> {
        if (alarmId <= 0L) return emptyList()
        return decode(prefs(context).getString(key(alarmId), null).orEmpty())
    }

    /** Keeps the newest few rings, one per ring time. */
    @SuppressLint("ApplySharedPref")
    fun record(context: Context, alarmId: Long, ringAt: Long, day: LocalDate) {
        if (alarmId <= 0L || ringAt <= 0L) return
        val current = read(context, alarmId)
        if (current.any { it.ringAt == ringAt && it.day == day }) return
        val kept = (current.filter { it.ringAt != ringAt } + Ring(ringAt, day))
            .sortedBy { it.ringAt }
            .takeLast(KEEP)
        prefs(context).edit().putString(key(alarmId), encode(kept)).commit()
    }

    internal fun encode(rings: List<Ring>): String = rings.joinToString(",") { "${it.ringAt}|${it.day}" }

    internal fun decode(raw: String): List<Ring> = raw.split(',').mapNotNull { entry ->
        val parts = entry.split('|')
        if (parts.size != 2) return@mapNotNull null
        val ringAt = parts[0].toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
        val day = runCatching { LocalDate.parse(parts[1]) }.getOrNull() ?: return@mapNotNull null
        Ring(ringAt, day)
    }
}
