package com.sysadmindoc.alarmclock.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.permissions.PermissionRequestButton
import com.sysadmindoc.alarmclock.ui.permissions.openAppSettings
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission

/** What can keep an alarm from ringing, showing or being on time, worst first. */
internal enum class ReadinessCheck(@StringRes val problemRes: Int) {
    DO_NOT_DISTURB(R.string.readiness_dnd),
    NOTIFICATIONS(R.string.readiness_notifications),
    ALARM_CATEGORY(R.string.readiness_alarm_category),
    EXACT_ALARMS(R.string.readiness_exact_alarms),
    FULL_SCREEN(R.string.readiness_full_screen),
    STATUS_ICON(R.string.readiness_status_icon),
    BATTERY(R.string.readiness_battery),
    STANDBY(R.string.readiness_standby),
    GUARDIAN(R.string.readiness_guardian),
    LOCAL_NETWORK(R.string.settings_local_network_needed),
    SAVED_KEYS(R.string.settings_undecryptable_secrets_title),
    TEST_ALARM(R.string.readiness_test_alarm)
}

internal data class ReadinessResult(val check: ReadinessCheck, val ready: Boolean)

/**
 * The one list behind the "7 of 9 ready" count, the rows that name what's
 * wrong and the tile that sums it up. A check that doesn't apply to this phone
 * or these settings is left out.
 */
internal fun readinessChecks(
    state: SettingsUiState,
    asksForFullScreen: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
): List<ReadinessResult> = buildList {
    fun check(check: ReadinessCheck, ready: Boolean) = add(ReadinessResult(check, ready))

    check(ReadinessCheck.DO_NOT_DISTURB, !state.alarmMutedByDnd)
    check(ReadinessCheck.NOTIFICATIONS, state.hasNotificationPermission)
    check(ReadinessCheck.ALARM_CATEGORY, state.alarmCategoryOn)
    check(ReadinessCheck.EXACT_ALARMS, state.canScheduleExactAlarms)
    if (asksForFullScreen) check(ReadinessCheck.FULL_SCREEN, state.canUseFullScreenIntent == true)
    check(ReadinessCheck.STATUS_ICON, state.settings.showAlarmClockIcon)
    check(ReadinessCheck.BATTERY, state.isIgnoringBatteryOptimizations)
    if (state.appStandbyBucket != AppStandbyBucket.UNKNOWN) {
        check(ReadinessCheck.STANDBY, !AppStandbyBucket.isDegraded(state.appStandbyBucket))
    }
    if (state.guardianReadiness.hasEnabledAlarms) {
        check(ReadinessCheck.GUARDIAN, !state.guardianReadiness.needsUserAction)
    }
    if (requiresLocalNetworkAccess(state)) {
        check(ReadinessCheck.LOCAL_NETWORK, state.hasLocalNetworkPermission)
    }
    if (state.undecryptableSecrets.isNotEmpty()) check(ReadinessCheck.SAVED_KEYS, false)
    check(ReadinessCheck.TEST_ALARM, state.testAlarmProof.hasDetailedCompletion)
}

@Composable
internal fun readinessProblem(check: ReadinessCheck): String =
    if (check == ReadinessCheck.ALARM_CATEGORY) {
        stringResource(check.problemRes, stringResource(R.string.alarm_notification_channel))
    } else {
        stringResource(check.problemRes)
    }

/** One failing check with the button that leads to its fix. */
@Composable
internal fun ReadinessProblemRow(
    check: ReadinessCheck,
    state: SettingsUiState,
    onFixBattery: () -> Unit,
    onRunTestAlarm: () -> Unit,
    onShowStatusIcon: () -> Unit,
    onPermissionAnswered: () -> Unit
) {
    val context = LocalContext.current
    val problem = readinessProblem(check)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            tint = SnoozeYellow,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = problem,
            color = TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        val label = stringResource(
            if (check == ReadinessCheck.TEST_ALARM) R.string.readiness_run_test else R.string.readiness_fix
        )
        // Every row says "Fix", so a screen reader hears what it fixes too.
        val named = stringResource(R.string.readiness_fix_named, label, problem)
        val modifier = Modifier.semantics { contentDescription = named }
        val permission = when (check) {
            ReadinessCheck.GUARDIAN -> state.guardianReadiness.missingPermissions.firstOrNull()
            ReadinessCheck.LOCAL_NETWORK -> LocalNetworkPermission.ACCESS_LOCAL_NETWORK
            else -> null
        }
        if (permission != null) {
            PermissionRequestButton(
                permission = permission,
                label = label,
                onResult = onPermissionAnswered,
                modifier = modifier
            )
        } else {
            AppTextButton(
                onClick = {
                    when (check) {
                        ReadinessCheck.BATTERY, ReadinessCheck.STANDBY -> onFixBattery()
                        ReadinessCheck.TEST_ALARM -> onRunTestAlarm()
                        ReadinessCheck.STATUS_ICON -> onShowStatusIcon()
                        else -> openReadinessFix(context, check)
                    }
                },
                modifier = modifier
            ) {
                Text(label)
            }
        }
    }
}

private fun openReadinessFix(context: Context, check: ReadinessCheck) {
    val app = Uri.parse("package:${context.packageName}")
    val intent = when (check) {
        ReadinessCheck.DO_NOT_DISTURB -> Intent(ACTION_DO_NOT_DISTURB)
        ReadinessCheck.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        ReadinessCheck.ALARM_CATEGORY -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, AlarmService.CHANNEL_ALARM)
        ReadinessCheck.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)
        } else {
            null
        }
        ReadinessCheck.FULL_SCREEN -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)
        } else {
            null
        }
        else -> null
    }
    try {
        if (intent != null) context.startActivity(intent) else openAppSettings(context)
    } catch (_: ActivityNotFoundException) {
        // Some builds drop these pages; the app's own page still has most of the switches.
        openAppSettings(context)
    }
}

// Settings has this page on every version but no public name for it.
private const val ACTION_DO_NOT_DISTURB = "android.settings.ZEN_MODE_SETTINGS"
