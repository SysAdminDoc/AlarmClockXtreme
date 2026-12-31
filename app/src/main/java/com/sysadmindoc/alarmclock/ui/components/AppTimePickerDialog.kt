package com.sysadmindoc.alarmclock.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceMedium
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary

/** Asks for one clock time, starting at [hour]:[minute]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppTimePickerDialog(
    title: String,
    hour: Int,
    minute: Int,
    is24Hour: Boolean,
    onPick: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val timePickerState = rememberTimePickerState(
        initialHour = hour,
        initialMinute = minute,
        is24Hour = is24Hour
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            AppTextButton(onClick = { onPick(timePickerState.hour, timePickerState.minute) }) {
                Text(stringResource(R.string.alarm_edit_save_time), color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.alarm_edit_keep_current), color = TextSecondary)
            }
        },
        title = { Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge) },
        text = {
            TimePicker(
                state = timePickerState,
                colors = TimePickerDefaults.colors(containerColor = SurfaceCard)
            )
        },
        containerColor = SurfaceMedium,
        shape = RoundedCornerShape(12.dp)
    )
}
