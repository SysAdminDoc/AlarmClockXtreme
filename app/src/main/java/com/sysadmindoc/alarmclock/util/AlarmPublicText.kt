package com.sysadmindoc.alarmclock.util

import android.content.Context
import com.sysadmindoc.alarmclock.R

/**
 * Copy for the lock screen, notifications, the Quick Settings tile and the
 * widget. Each call takes a Context so the neutral fallbacks ("Alarm", "Next
 * alarm") read in the phone's language instead of English.
 */
object AlarmPublicText {
    private fun genericAlarmLabel(context: Context): String =
        context.getString(R.string.notif_alarm_title)

    fun requiredAlarmLabel(context: Context, label: String, hideLabel: Boolean): String {
        return if (hideLabel) genericAlarmLabel(context) else label.ifBlank { genericAlarmLabel(context) }
    }

    fun optionalAlarmLabel(context: Context, label: String, hideLabel: Boolean): String {
        return if (hideLabel) genericAlarmLabel(context) else label
    }

    fun firingNotificationText(
        context: Context,
        label: String,
        fallbackTime: String,
        hideLabel: Boolean
    ): String {
        return if (hideLabel) genericAlarmLabel(context) else label.ifBlank { fallbackTime }
    }

    fun wakeConfirmTitle(context: Context, label: String, hideLabel: Boolean): String {
        return if (hideLabel || label.isBlank()) {
            context.getString(R.string.wake_confirm_public_title)
        } else {
            context.getString(R.string.wake_confirm_labeled_title, label)
        }
    }

    /** The wake-check notification's line: how long to confirm, and how many re-rings are left. */
    fun wakeConfirmText(context: Context, waitSeconds: Int, remainingAttempts: Int): String {
        val inMinutes = waitSeconds > 60 && waitSeconds % 60 == 0
        val wait = if (inMinutes) waitSeconds / 60 else waitSeconds
        return if (remainingAttempts > 0) {
            context.getString(
                if (inMinutes) R.string.wake_confirm_notif_text_minutes else R.string.wake_confirm_notif_text,
                wait,
                remainingAttempts
            )
        } else {
            context.getString(
                if (inMinutes) R.string.wake_confirm_notif_final_minutes else R.string.wake_confirm_notif_final,
                wait
            )
        }
    }

    fun quickSettingsSubtitle(context: Context, label: String, hideLabel: Boolean): String {
        return if (hideLabel || label.isBlank()) context.getString(R.string.public_next_alarm_label) else label
    }
}
