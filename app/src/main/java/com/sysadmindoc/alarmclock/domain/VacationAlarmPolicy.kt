package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure vacation-mode scheduling rules.
 *
 * Vacation mode is intentionally scoped to recurring schedules: one-shot
 * alarms are often deliberate travel/reminder alarms and should not be
 * swallowed by a broad "time away" setting.
 */
object VacationAlarmPolicy {

    data class Adjustment(
        val triggerTime: Long,
        val skippedByVacation: Boolean
    )

    fun adjustTrigger(
        alarm: Alarm,
        initialTriggerTime: Long,
        settings: AppSettings,
        zone: ZoneId = ZoneId.systemDefault(),
        calculateFrom: (Alarm, ZonedDateTime) -> Long
    ): Adjustment {
        if (!alarm.isRecurringSchedule || !isInsideVacationWindow(settings, initialTriggerTime)) {
            return Adjustment(initialTriggerTime, skippedByVacation = false)
        }

        // The window includes its last moment and the calculator looks past the
        // time it's given, so a midnight alarm on the day after still counts.
        val resumeFrom = Instant.ofEpochMilli(settings.vacationEndMillis).atZone(zone)
        val resumedTrigger = calculateFrom(alarm, resumeFrom)
        return Adjustment(resumedTrigger, skippedByVacation = true)
    }

    /** True when vacation mode moved [alarm]'s next ring past the end of the time away. */
    fun isHeldBack(
        alarm: Alarm,
        settings: AppSettings,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        calculateFrom: (Alarm, ZonedDateTime) -> Long
    ): Boolean {
        if (!alarm.isEnabled || !alarm.isRecurringSchedule || !hasEnabledWindow(settings)) return false
        if (nowMillis > settings.vacationEndMillis || alarm.nextTriggerTime <= settings.vacationEndMillis) return false
        // From the window's first moment, since a ring before it may have been skipped by hand.
        val from = Instant.ofEpochMilli(maxOf(nowMillis, settings.vacationStartMillis - 1L)).atZone(zone)
        return isInsideVacationWindow(settings, calculateFrom(alarm, from))
    }

    fun isActive(settings: AppSettings, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return hasEnabledWindow(settings) && nowMillis in settings.vacationStartMillis..settings.vacationEndMillis
    }

    fun isInsideVacationWindow(settings: AppSettings, triggerTime: Long): Boolean {
        return hasEnabledWindow(settings) &&
            triggerTime in settings.vacationStartMillis..settings.vacationEndMillis
    }

    fun hasConfiguredWindow(settings: AppSettings): Boolean {
        return settings.vacationStartMillis > 0 &&
            settings.vacationEndMillis > settings.vacationStartMillis
    }

    private fun hasEnabledWindow(settings: AppSettings): Boolean {
        return settings.vacationModeEnabled && hasConfiguredWindow(settings)
    }
}
