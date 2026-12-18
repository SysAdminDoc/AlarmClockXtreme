package com.sysadmindoc.alarmclock.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.SnoozeLength

/** "10 minutes", or "3 hours" once the snooze is a whole number of hours (#66). */
@Composable
internal fun snoozeLengthLabel(minutes: Int): String {
    val hours = SnoozeLength.wholeHours(minutes)
    return if (hours != null) {
        pluralStringResource(R.plurals.alarm_edit_hours, hours, hours)
    } else {
        pluralStringResource(R.plurals.alarm_edit_minutes, minutes, minutes)
    }
}

/** "10 min", or "3 hr" once the snooze is a whole number of hours. */
@Composable
internal fun snoozeLengthShortLabel(minutes: Int): String {
    val hours = SnoozeLength.wholeHours(minutes)
    return if (hours != null) {
        stringResource(R.string.alarm_edit_hours_short, hours)
    } else {
        stringResource(R.string.alarm_edit_minutes_short, minutes)
    }
}
