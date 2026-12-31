package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * "Change only the next ring": a repeating alarm rings at [at] in place of its
 * normal time on [replaces], then goes back to normal. Both are read on the
 * clock the alarm follows, so they mean the same after a flight.
 */
data class OneOffRing(val at: LocalDateTime, val replaces: LocalDate) {

    /** When that is, on the clock [alarm] follows. */
    fun millis(alarm: Alarm, deviceZone: ZoneId = ZoneId.systemDefault()): Long =
        resolveZoned(at.toLocalDate(), at.toLocalTime(), alarm.schedulingZone(deviceZone))
            .toInstant().toEpochMilli()

    /** True while [alarm] is set to ring at this changed time. */
    fun isNextRingOf(alarm: Alarm): Boolean = alarm.isEnabled && alarm.nextTriggerTime == millis(alarm)

    companion object {
        /** This close to the normal ring, a clock time can only mean the date nearest to it. */
        private val NEAR: Duration = Duration.ofHours(6)

        /** How far past the normal ring a time may be read as the next day's. */
        private const val NEXT_DAY_HOURS = 12L

        /** The change [alarm] carries, or null. Only a repeating alarm has a normal time to go back to. */
        fun of(alarm: Alarm): OneOffRing? {
            if (!alarm.isRecurringSchedule || alarm.oneOffRingAt.isBlank()) return null
            return runCatching {
                OneOffRing(
                    at = LocalDateTime.parse(alarm.oneOffRingAt.trim()),
                    replaces = LocalDate.parse(alarm.oneOffReplacesDate.trim())
                )
            }.getOrNull()
        }

        /**
         * The date that goes with [time] for a ring normally due at [normal].
         * 23:50 for a 0:20 alarm is the evening before. A time further off is
         * the same day's, or the next day's once that one has passed.
         */
        fun near(normal: LocalDateTime, time: LocalTime, now: LocalDateTime): LocalDateTime {
            val sameDay = normal.toLocalDate().atTime(time)
            val nextDay = sameDay.plusDays(1)
            val closest = listOf(sameDay.minusDays(1), sameDay, nextDay)
                .minBy { Duration.between(it, normal).abs() }
            return when {
                Duration.between(closest, normal).abs() <= NEAR -> closest
                !sameDay.isAfter(now) && !nextDay.isAfter(normal.plusHours(NEXT_DAY_HOURS)) -> nextDay
                else -> sameDay
            }
        }

        /** The clock time [alarm] rings at next, for a line that has no date. */
        fun nextRingTime(alarm: Alarm): LocalTime =
            of(alarm)?.takeIf { it.isNextRingOf(alarm) }?.at?.toLocalTime() ?: alarm.time
    }
}

/** What came of changing an alarm's next ring. */
enum class NextRingChange {
    CHANGED,

    /** The time picked is the normal one, so nothing is changed any more. */
    NORMAL,

    /** The time picked is behind us. */
    PASSED,
    REFUSED
}
