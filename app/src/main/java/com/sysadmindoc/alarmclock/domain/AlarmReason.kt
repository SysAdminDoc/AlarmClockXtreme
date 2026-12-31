package com.sysadmindoc.alarmclock.domain

import androidx.annotation.StringRes
import com.sysadmindoc.alarmclock.R

/** The incident log's reason codes in words, for whoever's alarm it was. */
enum class AlarmReason(@StringRes val textRes: Int) {
    STOPPED_UNANSWERED(R.string.alarm_reason_unanswered),
    SNOOZED_UNANSWERED(R.string.alarm_reason_snoozed_unanswered),
    PHONE_OFF(R.string.alarm_reason_phone_off),
    CUT_OFF_BY_RESTART(R.string.alarm_reason_cut_off),
    OVERLAPPED(R.string.alarm_reason_overlapped),
    APP_CLOSED(R.string.alarm_reason_app_closed),
    START_REFUSED(R.string.alarm_reason_start_refused),
    RANG_LATE(R.string.alarm_reason_late),
    INEXACT(R.string.alarm_reason_inexact),
    SCREEN_FAILED(R.string.alarm_reason_screen_failed),
    NOTIFICATION_FAILED(R.string.alarm_reason_notification_failed),
    BACKUP_SOUND(R.string.alarm_reason_backup_sound),
    SOUND_BUSY(R.string.alarm_reason_sound_busy),
    SET_TO_SILENT(R.string.alarm_reason_set_to_silent),
    SOUND_DELAYED(R.string.alarm_reason_sound_delayed),
    WAKE_CHECK_UNANSWERED(R.string.alarm_reason_wake_check),
    ALARM_GONE(R.string.alarm_reason_gone),
    TURNED_OFF(R.string.alarm_reason_turned_off),
    SKIPPED(R.string.alarm_reason_skipped),
    SKIPPED_AT_PLACE(R.string.alarm_reason_skipped_at_place),
    SNOOZED(R.string.alarm_reason_snoozed),
    DISMISSED(R.string.alarm_reason_dismissed),
    MISSED(R.string.alarm_reason_missed);

    companion object {
        private val minutesInCode = Regex("^AUTO_(?:SILENCED|SNOOZED)_AFTER_(\\d+)_MINUTES$")

        private val refusedStarts = listOf(
            "START_FOREGROUND_SERVICE_FAILED_",
            "PLACEHOLDER_FOREGROUND_FAILED_",
            "ALARM_POSTED_WITHOUT_FOREGROUND_",
            "MISSED_REPLAY_START_FAILED_",
            "FIRE_WATCHDOG_REFIRE_START_FAILED",
            "WAKE_CONFIRM_REFIRE_START_FAILED"
        )
        private val brokenSounds = listOf("PLAYER_FAILED", "SETUP_FAILED", "STALL_TIMEOUT", "DEFAULT_FALLBACK", "BUNDLED_FALLBACK")

        /** Null for a code that only means something to a developer. */
        fun fromCode(code: String?): AlarmReason? = when {
            code.isNullOrBlank() -> null
            code.startsWith("AUTO_SILENCED_AFTER_") || code == "DIRECT_BOOT_AUTO_STOPPED" -> STOPPED_UNANSWERED
            code.startsWith("AUTO_SNOOZED_AFTER_") -> SNOOZED_UNANSWERED
            code == "MISSED_WHILE_PHONE_OFF" -> PHONE_OFF
            code == "RING_CUT_OFF_BY_RESTART" -> CUT_OFF_BY_RESTART
            code == "PREEMPTED_BY_OVERLAPPING_ALARM" -> OVERLAPPED
            code == "FIRE_WATCHDOG_REFIRE" -> RANG_LATE
            "FSI_FALLBACK" in code || refusedStarts.any(code::startsWith) -> START_REFUSED
            "INEXACT" in code || code.startsWith("SET_AND_ALLOW_WHILE_IDLE") ||
                code.startsWith("SET_ALARM_CLOCK_FAILED_") -> INEXACT
            code == "FIRING_SCREEN_NOT_SHOWN" || code.startsWith("FIRING_ACTIVITY_FAILED_") -> SCREEN_FAILED
            code.startsWith("ALARM_NOTIFICATION_FAILED_") -> NOTIFICATION_FAILED
            code == "SPOTIFY_FALLBACK" || brokenSounds.any { it in code } -> BACKUP_SOUND
            code.startsWith("AUDIO_FOCUS_DENIED_") -> SOUND_BUSY
            code == "SILENT_OR_HAPTIC_ONLY" -> SET_TO_SILENT
            code == "SOUND_DELAYED" -> SOUND_DELAYED
            code == "WAKE_CONFIRM_TIMED_OUT" -> WAKE_CHECK_UNANSWERED
            code.endsWith("ROW_MISSING") || code.endsWith("ALARM_DISABLED") -> ALARM_GONE
            code == "CANCELLED" -> TURNED_OFF
            code == "SKIPPED_AT_PLACE" -> SKIPPED_AT_PLACE
            code == "SNOOZED" -> SNOOZED
            code == "DISMISSED" || code == "MAX_SNOOZE_DISMISSED" -> DISMISSED
            else -> null
        }

        /** How long it rang before it stopped or snoozed by itself, when the code says. */
        fun minutesIn(code: String?): Int? =
            code?.let { minutesInCode.find(it) }?.groupValues?.get(1)?.toIntOrNull()
    }
}
