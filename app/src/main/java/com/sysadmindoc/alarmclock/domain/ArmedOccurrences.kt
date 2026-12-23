package com.sysadmindoc.alarmclock.domain

import android.content.Context
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * What an alarm's stored next ring stands for.
 *
 * The row keeps only an instant. That isn't enough to tell a live snooze from
 * a 7:00 AM worked out in the time zone the phone just left, or a ring moved
 * ahead for snow from the 7:00 AM it belongs to. [AlarmScheduler] writes one
 * record per alarm as it arms it, and a record only ever answers for the exact
 * trigger it was written with, so a leftover one can't be mistaken for news.
 */
object ArmedOccurrences {
    private const val PREFS_NAME = "armed_occurrences"
    private const val SEPARATOR = '|'

    /**
     * @param trigger when it rings
     * @param occurrence the alarm's own time that ring belongs to
     * @param zoneId the zone its clock time was read in, or empty when the ring
     * is a plain instant (a quick alarm, a meeting) that no zone change moves
     */
    data class Record(val trigger: Long, val occurrence: Long, val zoneId: String)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(alarmId: Long) = "armed_$alarmId"

    /** The record for [alarmId] if it describes [trigger], or null. */
    fun find(context: Context, alarmId: Long, trigger: Long): Record? {
        if (alarmId <= 0L || trigger <= 0L) return null
        val parts = prefs(context).getString(key(alarmId), null)?.split(SEPARATOR, limit = 3) ?: return null
        val recordedTrigger = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val occurrence = parts.getOrNull(1)?.toLongOrNull() ?: return null
        if (recordedTrigger != trigger) return null
        return Record(recordedTrigger, occurrence, parts.getOrElse(2) { "" })
    }

    fun set(context: Context, alarmId: Long, record: Record) {
        if (alarmId <= 0L || record.trigger <= 0L) return
        prefs(context).edit()
            .putString(
                key(alarmId),
                listOf(record.trigger, record.occurrence, record.zoneId).joinToString(SEPARATOR.toString())
            )
            .apply()
    }

    /** The zone a ring worked out from [alarm]'s clock time is read in. */
    fun zoneIdFor(alarm: Alarm, deviceZone: ZoneId = ZoneId.systemDefault()): String =
        // The calendar row's clock time is copied from a meeting's instant.
        if (alarm.profileName == CalendarAutoAlarmWorker.AUTO_PROFILE) "" else alarm.schedulingZone(deviceZone).id

    /**
     * The record for a trigger armed as given. One moved from
     * [Alarm.nextTriggerTime] still belongs to that ring's occurrence. A
     * trigger nobody recorded (armed by an older version, or a quick alarm)
     * counts as clock time only when it falls exactly on the alarm's.
     */
    fun forGivenTrigger(context: Context, alarm: Alarm, trigger: Long): Record {
        find(context, alarm.id, trigger)?.let { return it }
        find(context, alarm.id, alarm.nextTriggerTime)?.let { return it.copy(trigger = trigger) }
        val zoneId = zoneIdFor(alarm)
        val onClockTime = zoneId.isNotEmpty() &&
            Instant.ofEpochMilli(trigger).atZone(ZoneId.of(zoneId)).toLocalTime() ==
            LocalTime.of(alarm.hour, alarm.minute)
        return Record(trigger, occurrence = trigger, zoneId = if (onClockTime) zoneId else "")
    }

    /** True when [trigger] was worked out in a zone whose clock no longer applies to [alarm]. */
    fun isFromAnotherZone(context: Context, alarm: Alarm, trigger: Long): Boolean {
        val recorded = find(context, alarm.id, trigger)?.zoneId.orEmpty()
        val current = alarm.schedulingZone(ZoneId.systemDefault())
        if (recorded.isEmpty() || recorded == current.id) return false
        val old = runCatching { ZoneId.of(recorded) }.getOrNull() ?: return true
        return old.rules != current.rules
    }
}
