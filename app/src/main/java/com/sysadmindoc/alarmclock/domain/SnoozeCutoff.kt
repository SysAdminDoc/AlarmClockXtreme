package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** The clock time an alarm can't be snoozed past ("No snoozing after 7:30"). */
object SnoozeCutoff {
    /** The shortest snooze worth arming. With less time than this left, the cutoff has arrived. */
    const val MIN_SNOOZE_MS = 1_000L

    /**
     * When [alarm]'s cutoff falls for the ring that first went off at
     * [firstRingAt], or null when it has none.
     *
     * It follows the alarm's own time, on the day that time is closest to the
     * ring: a ring moved to 7:40 is already past a 7:30 cutoff, and one that
     * went off early for snow keeps the same one. A cutoff earlier in the day
     * than the alarm (23:50 and 00:30) is on the next day. A sunrise or sunset
     * alarm has no fixed time, so its ring stands in for it.
     */
    fun at(alarm: Alarm, firstRingAt: Long, deviceZone: ZoneId = ZoneId.systemDefault()): Long? {
        if (alarm.snoozeCutoffMinute !in 0 until MINUTES_PER_DAY) return null
        val zone = alarm.schedulingZone(deviceZone)
        val ring = Instant.ofEpochMilli(firstRingAt).atZone(zone).toLocalDateTime()
        val alarmTime = if (alarm.solarOffsetMinutes != 0) {
            ring.toLocalTime()
        } else {
            LocalTime.of(alarm.hour.coerceIn(0, 23), alarm.minute.coerceIn(0, 59))
        }
        val due = (-1L..1L)
            .map { day -> ring.toLocalDate().plusDays(day).atTime(alarmTime) }
            .minBy { Duration.between(it, ring).abs() }
        val cutoff = LocalTime.of(alarm.snoozeCutoffMinute / 60, alarm.snoozeCutoffMinute % 60)
        val day = if (cutoff < alarmTime) due.toLocalDate().plusDays(1) else due.toLocalDate()
        return day.atTime(cutoff).atZone(zone).toInstant().toEpochMilli()
    }

    /** True once a snooze pressed at [now] has no time left before [cutoffAt]. */
    fun reached(cutoffAt: Long?, now: Long): Boolean = cutoffAt != null && now > cutoffAt - MIN_SNOOZE_MS

    /** Whole minutes a snooze pressed at [now] can last, or null without a cutoff. */
    fun minutesLeft(cutoffAt: Long?, now: Long): Int? =
        cutoffAt?.let { ((it - now) / 60_000L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() }

    /**
     * When a snooze pressed at [now] rings again: at [untilMillis], after
     * [customMinutes], or after the alarm's own length, which a progressive
     * snooze shortens by [snoozeNumber] (the first is 1). Never past [cutoffAt].
     */
    fun snoozeEnd(
        alarm: Alarm,
        snoozeNumber: Int,
        now: Long,
        cutoffAt: Long?,
        customMinutes: Int? = null,
        untilMillis: Long? = null
    ): Long {
        val minutes = customMinutes ?: if (alarm.progressiveSnooze) {
            SnoozeLength.progressiveMinutes(alarm.snoozeDurationMinutes, snoozeNumber)
        } else {
            alarm.snoozeDurationMinutes
        }
        val wanted = untilMillis ?: (now + minutes.coerceAtLeast(1) * 60_000L)
        return minOf(wanted, cutoffAt ?: Long.MAX_VALUE).coerceAtLeast(now + MIN_SNOOZE_MS)
    }

    private const val MINUTES_PER_DAY = 1_440
}
