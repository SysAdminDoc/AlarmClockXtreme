package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.Instant
import java.time.ZoneId

/** The two heads-ups a monthly alarm can post ahead of its ring (#66). */
enum class MonthlyReminderTier { NOTICE, HEADS_UP }

object MonthlyReminderPlanner {
    // A day ahead across a daylight saving change is 23 or 25 hours, and a
    // Doze-delayed delivery can land a little late. An hour of slack covers both.
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
    private const val SLACK_MILLIS = 60L * 60 * 1000

    /**
     * [daysBefore] calendar days ahead of the ring, at the ring's own wall-clock
     * time, or null when that moment has passed or the reminder is off.
     */
    fun reminderAt(occurrenceMillis: Long, daysBefore: Int, zone: ZoneId, nowMillis: Long): Long? {
        if (daysBefore <= 0 || occurrenceMillis <= 0L) return null
        val at = Instant.ofEpochMilli(occurrenceMillis)
            .atZone(zone)
            .minusDays(daysBefore.toLong())
            .toInstant()
            .toEpochMilli()
        return at.takeIf { it > nowMillis }
    }

    /**
     * When each reminder should go off for the ring at [occurrenceMillis].
     * Weekly, one time and disabled alarms get none. When both are set to the
     * same day only the heads-up is kept, since it would replace the silent
     * one a moment later anyway.
     */
    fun plan(alarm: Alarm, occurrenceMillis: Long, zone: ZoneId, nowMillis: Long): Map<MonthlyReminderTier, Long?> {
        if (!alarm.isEnabled || !alarm.isMonthlySchedule) {
            return MonthlyReminderTier.entries.associateWith { null }
        }
        val headsUp = reminderAt(occurrenceMillis, alarm.monthlyHeadsUpDays, zone, nowMillis)
        val notice = if (alarm.monthlyNoticeDays == alarm.monthlyHeadsUpDays) {
            null
        } else {
            reminderAt(occurrenceMillis, alarm.monthlyNoticeDays, zone, nowMillis)
        }
        return mapOf(
            MonthlyReminderTier.NOTICE to notice,
            MonthlyReminderTier.HEADS_UP to headsUp
        )
    }

    /**
     * Whether a delivered reminder still makes sense: the ring is ahead and no
     * further away than the chosen days. A ring that moved (skipped, edited,
     * snoozed past) keeps the notification quiet.
     */
    fun shouldPost(nextTriggerMillis: Long, daysBefore: Int, nowMillis: Long): Boolean {
        if (daysBefore <= 0 || nextTriggerMillis <= nowMillis) return false
        return nextTriggerMillis - nowMillis <= daysBefore * DAY_MILLIS + SLACK_MILLIS
    }
}
