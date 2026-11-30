package com.sysadmindoc.alarmclock.ui.bedtime

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.BedtimeReminderScheduler.BlockReason
import com.sysadmindoc.alarmclock.receiver.BedtimeReceiver
import com.sysadmindoc.alarmclock.ui.components.AppInlineNotice
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.permissions.PermissionRequestButton
import com.sysadmindoc.alarmclock.ui.permissions.openAppSettings
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary

/**
 * Says why the bedtime reminder may not show, or may come late, with a button
 * that goes straight to the switch that fixes it. [onRecheck] runs after a
 * permission answer; a trip to system settings is re-read when the screen
 * resumes.
 */
@Composable
internal fun BedtimeReminderBlockNotice(
    block: BlockReason,
    onRecheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppInlineNotice(
            message = stringResource(
                when (block) {
                    BlockReason.EXACT_ALARM -> R.string.bedtime_reminder_blocked_exact
                    BlockReason.NOTIFICATIONS_OFF -> R.string.bedtime_reminder_blocked_notifications
                    BlockReason.CHANNEL_BLOCKED -> R.string.bedtime_reminder_blocked_channel
                }
            ),
            icon = Icons.Default.Warning,
            color = SnoozeYellow
        )
        val fixLabel = stringResource(
            if (block == BlockReason.EXACT_ALARM) {
                R.string.bedtime_reminder_fix_exact
            } else {
                R.string.bedtime_reminder_fix_notifications
            }
        )
        if (block == BlockReason.NOTIFICATIONS_OFF && needsNotificationPermission(context)) {
            PermissionRequestButton(
                permission = Manifest.permission.POST_NOTIFICATIONS,
                label = fixLabel,
                onResult = onRecheck
            )
        } else {
            AppTextButton(onClick = { openFix(context, block) }) {
                Text(fixLabel)
            }
        }
    }
}

/** The "Set bedtime from my next alarm" switch for the sleep window card. */
@Composable
internal fun BedtimeFromNextAlarmRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(R.string.bedtime_from_next_alarm)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.bedtime_from_next_alarm_description),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = appSwitchColors(),
            modifier = Modifier.semantics { contentDescription = label }
        )
    }
}

private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

private fun openFix(context: Context, block: BlockReason) {
    val intent = when (block) {
        BlockReason.EXACT_ALARM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        } else {
            null
        }
        BlockReason.NOTIFICATIONS_OFF -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        BlockReason.CHANNEL_BLOCKED -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, BedtimeReceiver.CHANNEL_BEDTIME)
    }
    try {
        if (intent != null) context.startActivity(intent) else openAppSettings(context)
    } catch (_: ActivityNotFoundException) {
        // Some builds drop these pages; the app's own page still has the switches.
        openAppSettings(context)
    }
}
