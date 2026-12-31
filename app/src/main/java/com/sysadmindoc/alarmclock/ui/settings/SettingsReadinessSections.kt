@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.components.AppFeedbackCard
import com.sysadmindoc.alarmclock.ui.components.AppProgressBar
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppInlineNotice
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppTileGrid
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.adaptive.shouldUseTwoPaneLayout
import com.sysadmindoc.alarmclock.data.backup.BackupExportWarning
import com.sysadmindoc.alarmclock.data.backup.BackupImportMode
import com.sysadmindoc.alarmclock.data.backup.BackupImportOptions
import com.sysadmindoc.alarmclock.data.backup.BackupImportPreview
import com.sysadmindoc.alarmclock.data.backup.FossifyImportErrorKind
import com.sysadmindoc.alarmclock.data.backup.FossifyImportException
import com.sysadmindoc.alarmclock.data.backup.FossifyImportPreview
import com.sysadmindoc.alarmclock.data.health.HealthConnectAvailability
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.repository.ExitAlarmOutcome
import com.sysadmindoc.alarmclock.data.repository.ProcessExit
import com.sysadmindoc.alarmclock.data.repository.ProcessExitCause
import com.sysadmindoc.alarmclock.data.support.SupportExportFile
import com.sysadmindoc.alarmclock.domain.AlarmReason
import com.sysadmindoc.alarmclock.domain.OnCallDndOverride
import com.sysadmindoc.alarmclock.domain.VacationDates
import com.sysadmindoc.alarmclock.ui.permissions.PermissionRequestCard
import com.sysadmindoc.alarmclock.ui.theme.AccentBlue
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceLight
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.help.alarmReasonText
import com.sysadmindoc.alarmclock.ui.components.snoozeLengthShortLabel

private const val PROCESS_EXITS_SHOWN = 5

/** Android's own record of when and why it closed the app, next to the alarm it put at risk. */
@Composable
internal fun ProcessExitSection(exits: List<ProcessExit>, use24Hour: Boolean) {
    SettingsGroup(
        title = stringResource(R.string.settings_process_exits),
        description = stringResource(R.string.settings_process_exits_description)
    ) {
        if (exits.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_process_exits_empty),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            val locale = LocalConfiguration.current.locales[0]
            exits.take(PROCESS_EXITS_SHOWN).forEach { exit ->
                val alarmTime = AlarmTimeFormatter.format(exit.armedAlarmAt, use24Hour, locale = locale)
                val outcome = when (exit.alarmOutcome) {
                    ExitAlarmOutcome.UNKNOWN -> stringResource(R.string.settings_process_exit_alarm_unknown)
                    ExitAlarmOutcome.NO_ALARM_SET -> stringResource(R.string.settings_process_exit_no_alarm)
                    ExitAlarmOutcome.NOT_DUE_YET -> stringResource(R.string.settings_process_exit_not_due, alarmTime)
                    ExitAlarmOutcome.RANG -> stringResource(R.string.settings_process_exit_rang, alarmTime)
                    ExitAlarmOutcome.NO_RING_RECORDED -> stringResource(R.string.settings_process_exit_no_ring, alarmTime)
                    ExitAlarmOutcome.CHANGED -> stringResource(R.string.settings_process_exit_changed, alarmTime)
                    ExitAlarmOutcome.RINGING -> stringResource(R.string.settings_process_exit_ringing, alarmTime)
                }
                SettingsInfo(
                    label = stringResource(processExitCauseLabel(exit.cause)),
                    description = formatIncidentTimestamp(exit.timestamp, use24Hour) + "\n" + outcome
                )
            }
        }
    }
}

@StringRes
private fun processExitCauseLabel(cause: ProcessExitCause): Int = when (cause) {
    ProcessExitCause.MEMORY_LIMIT -> R.string.settings_process_exit_memory_limit
    ProcessExitCause.LOW_MEMORY -> R.string.settings_process_exit_low_memory
    ProcessExitCause.FORCE_STOPPED -> R.string.settings_process_exit_force_stopped
    ProcessExitCause.TASK_MANAGER -> R.string.settings_process_exit_task_manager
    ProcessExitCause.CRASH -> R.string.settings_process_exit_crash
    ProcessExitCause.NOT_RESPONDING -> R.string.settings_process_exit_not_responding
    ProcessExitCause.APP_UPDATED -> R.string.settings_process_exit_app_updated
    ProcessExitCause.PERMISSION_CHANGED -> R.string.settings_process_exit_permission_changed
    ProcessExitCause.RESOURCE_USE -> R.string.settings_process_exit_resource_use
    ProcessExitCause.FROZEN -> R.string.settings_process_exit_frozen
    ProcessExitCause.SELF_EXIT -> R.string.settings_process_exit_self_exit
    ProcessExitCause.START_FAILED -> R.string.settings_process_exit_start_failed
    ProcessExitCause.SYSTEM_KILLED -> R.string.settings_process_exit_system_killed
    ProcessExitCause.UNKNOWN -> R.string.settings_process_exit_unknown
}

@Composable
internal fun IncidentTimelineSection(
    timeline: SettingsIncidentTimelineState,
    use24Hour: Boolean,
    onOpenHelp: () -> Unit,
    onClearIncidentHistory: () -> Unit
) {
    var showClearDialog by remember { mutableStateOf(false) }
    SettingsGroup(
        title = stringResource(R.string.settings_diagnostics),
        description = stringResource(R.string.settings_diagnostics_description)
    ) {
        AppSectionTitle(
            title = stringResource(R.string.alarm_help_title),
            description = stringResource(R.string.alarm_help_subtitle),
            action = {
                OutlinedButton(onClick = onOpenHelp, shape = AppButtonShape) {
                    Text(stringResource(R.string.alarm_help_open))
                }
            }
        )
        if (!timeline.hasIncidents) {
            SettingsInfo(
                label = stringResource(R.string.settings_incident_history),
                description = stringResource(R.string.settings_incident_empty)
            )
            Text(
                text = stringResource(R.string.settings_incident_retention),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            AppSectionTitle(
                title = stringResource(
                    if (timeline.latestIsDegraded) R.string.settings_latest_degraded else R.string.settings_latest_incident
                ),
                description = pluralStringResource(
                    R.plurals.settings_recent_diagnostics,
                    timeline.recentCount,
                    timeline.recentCount
                ),
                action = {
                    AppStatusChip(
                        label = incidentStatusLabel(timeline.latestStatus),
                        icon = if (timeline.latestIsDegraded) Icons.Default.Warning else Icons.Default.CheckCircle,
                        color = if (timeline.latestIsDegraded) SnoozeYellow else DismissGreen
                    )
                }
            )
            val incidentTimestamp = formatIncidentTimestamp(timeline.latestEventAt, use24Hour)
            val incidentElapsed = formatIncidentElapsed(timeline.latestElapsedMs)
            SettingsInfo(
                label = incidentLabel(timeline.latestType),
                description = stringResource(
                    R.string.settings_incident_timing,
                    incidentTimestamp,
                    incidentElapsed
                )
            )
            val reason = AlarmReason.fromCode(timeline.latestReason)
            SettingsInfo(
                label = stringResource(
                    if (reason != null) R.string.settings_what_happened else R.string.settings_reason_code
                ),
                description = if (reason != null) {
                    alarmReasonText(reason, AlarmReason.minutesIn(timeline.latestReason))
                } else {
                    timeline.latestReason.orEmpty().ifBlank { stringResource(R.string.settings_none_code) }
                }
            )
            Text(
                text = stringResource(R.string.settings_clear_diagnostics_hint),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(
                onClick = { showClearDialog = true },
                shape = AppButtonShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentRed)
            ) {
                Text(stringResource(R.string.settings_clear_diagnostics))
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            icon = {
                Icon(Icons.Default.Warning, contentDescription = null, tint = SnoozeYellow)
            },
            title = { Text(stringResource(R.string.settings_clear_diagnostics_title)) },
            text = {
                Text(
                    text = stringResource(R.string.settings_clear_diagnostics_message),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                AppTextButton(
                    onClick = {
                        showClearDialog = false
                        onClearIncidentHistory()
                    }
                ) {
                    Text(stringResource(R.string.settings_clear_diagnostics), color = AccentRed)
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
internal fun SettingsOverviewRow(state: SettingsUiState) {
    val checks = readinessChecks(state)
    val problem = checks.firstOrNull { !it.ready }?.check
    val reliabilityReady = problem == null
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppSectionTitle(
            title = stringResource(R.string.settings_at_a_glance),
            description = stringResource(R.string.settings_at_a_glance_description)
        )
        // Two per row: three fixed-width tiles in a sideways list left the
        // last one off screen on every phone.
        AppTileGrid(
            tiles = listOf<@Composable (Modifier) -> Unit>(
                { tileModifier ->
                    SettingsOverviewTile(
                        title = stringResource(R.string.settings_reliability),
                        value = stringResource(
                            if (reliabilityReady) R.string.settings_ready else R.string.settings_needs_review
                        ),
                        supporting = problem?.let { readinessProblem(it) }
                            ?: stringResource(R.string.settings_ready_count, checks.size, checks.size),
                        icon = if (reliabilityReady) Icons.Default.CheckCircle else Icons.Default.BatteryAlert,
                        accent = if (reliabilityReady) DismissGreen else SnoozeYellow,
                        modifier = tileModifier
                    )
                },
                { tileModifier ->
                    SettingsOverviewTile(
                        title = stringResource(R.string.settings_dashboard),
                        value = dashboardSummary(state),
                        supporting = stringResource(R.string.settings_dashboard_overview_description),
                        icon = Icons.Default.Cloud,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = tileModifier
                    )
                },
                { tileModifier ->
                    SettingsOverviewTile(
                        title = stringResource(R.string.settings_wake_style),
                        value = stringResource(
                            if (state.settings.is24HourFormat) R.string.settings_24_hour else R.string.settings_12_hour
                        ),
                        supporting = stringResource(
                            R.string.settings_default_snooze_summary,
                            snoozeLengthShortLabel(state.settings.defaultSnoozeDuration)
                        ),
                        icon = Icons.Default.AutoAwesome,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = tileModifier
                    )
                }
            )
        )
    }
}

@Composable
internal fun SettingsOverviewTile(
    title: String,
    value: String,
    supporting: String,
    icon: ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    AppSurfaceCard(
        modifier = modifier.heightIn(min = 160.dp),
        highlighted = accent == DismissGreen || accent == SnoozeYellow
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = accent.copy(alpha = 0.14f)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            text = title,
            color = TextMuted,
            style = MaterialTheme.typography.labelMedium
        )
        Text(
            text = value,
            color = TextPrimary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = supporting,
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
internal fun WakeReadinessSection(
    state: SettingsUiState,
    onOpenOnboardingChecklist: () -> Unit,
    onFixBattery: () -> Unit,
    onShowStatusIcon: () -> Unit,
    onPermissionAnswered: () -> Unit,
    onClearUndecryptableSecrets: (() -> Unit)? = null,
    // Set on the phone Settings home, where this card is the only way into
    // the Readiness pane (pause, vacation, on-call, battery, incidents).
    onOpenReadiness: (() -> Unit)? = null
) {
    val checks = readinessChecks(state)
    val readyCount = checks.count { it.ready }
    val total = checks.size
    val allReady = readyCount == total

    AppSurfaceCard(highlighted = false, onClick = onOpenReadiness) {
        AppSectionTitle(
            title = stringResource(R.string.settings_wake_readiness),
            action = {
                AppTextButton(onClick = onOpenOnboardingChecklist) {
                    Text(stringResource(R.string.settings_review))
                }
            }
        )
        Text(
            text = stringResource(R.string.settings_ready_count, readyCount, total),
            color = if (allReady) DismissGreen else SnoozeYellow,
            style = MaterialTheme.typography.bodyMedium
        )
        AppProgressBar(
            progress = { if (total == 0) 1f else readyCount.toFloat() / total.toFloat() },
            modifier = Modifier.fillMaxWidth(),
            color = if (allReady) DismissGreen else SnoozeYellow
        )
        // The unreadable keys have a notice of their own below, which says which ones.
        checks.filter { !it.ready && it.check != ReadinessCheck.SAVED_KEYS }.forEach { result ->
            ReadinessProblemRow(
                check = result.check,
                state = state,
                onFixBattery = onFixBattery,
                onRunTestAlarm = onOpenOnboardingChecklist,
                onShowStatusIcon = onShowStatusIcon,
                onPermissionAnswered = onPermissionAnswered
            )
        }
        if (state.undecryptableSecrets.isNotEmpty()) {
            val affectedNames = state.undecryptableSecrets.map { kind ->
                when (kind) {
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.WEBHOOK_SIGNING_SECRET ->
                        stringResource(R.string.settings_secret_kind_webhook)
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.HUE_API_KEY ->
                        stringResource(R.string.settings_secret_kind_hue)
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.DIRIGERA_ACCESS_TOKEN ->
                        stringResource(R.string.settings_secret_kind_dirigera)
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.GOOGLE_ROUTES_API_KEY ->
                        stringResource(R.string.settings_secret_kind_google_routes)
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.HOME_ASSISTANT_TOKEN ->
                        stringResource(R.string.settings_secret_kind_home_assistant)
                }
            }.joinToString(", ")
            AppInlineNotice(
                title = stringResource(R.string.settings_undecryptable_secrets_title),
                message = stringResource(R.string.settings_undecryptable_secrets_message, affectedNames),
                icon = Icons.Default.Warning,
                color = SnoozeYellow
            )
            if (onClearUndecryptableSecrets != null) {
                AppTextButton(onClick = onClearUndecryptableSecrets) {
                    Text(stringResource(R.string.settings_clear_undecryptable_secrets))
                }
            }
        }
        if (onOpenReadiness != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_pane_readiness_description),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun OnCallModeSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val policyAccessGranted = OnCallDndOverride.isPolicyAccessGranted(context)
    // The switch shows on or off and the card highlights when on, so the
    // title carries no status chip, and the switch row doesn't repeat it.
    AppSurfaceCard(highlighted = state.settings.onCallModeEnabled) {
        AppSectionTitle(
            title = stringResource(R.string.settings_on_call_mode),
            description = stringResource(R.string.settings_on_call_mode_description)
        )
        SettingsToggle(
            label = stringResource(R.string.settings_on_call_ring_through),
            supportingText = stringResource(R.string.settings_on_call_mode_toggle_description),
            checked = state.settings.onCallModeEnabled,
            onToggle = viewModel::toggleOnCallMode
        )
        if (state.settings.onCallModeEnabled && !policyAccessGranted) {
            AppInlineNotice(
                title = stringResource(R.string.settings_on_call_access_needed),
                message = stringResource(R.string.settings_on_call_access_description),
                icon = Icons.Default.Warning,
                color = SnoozeYellow
            )
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                        )
                    }
                },
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.settings_open_dnd))
            }
        }
    }
}

/**
 * v1.11.6 (roadmap N6): "Pause alarms for N days" card. Distinct from
 * vacation: this is a single-tap hard-suspend for an unplanned interruption
 * (sickness, weekend visit, etc.) and applies to one-shots too. Each chip
 * resets the pause to "N days from now"; "Resume now" clears it.
 */
@Composable
internal fun PauseAlarmsSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val pauseUntil = state.settings.pauseUntilMillis
    val now = System.currentTimeMillis()
    val isPaused = pauseUntil > now
    val resumeAtLabel = if (isPaused) {
        java.time.Instant.ofEpochMilli(pauseUntil)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
    } else null

    AppSurfaceCard(highlighted = isPaused) {
        AppSectionTitle(
            title = stringResource(R.string.settings_pause_alarms),
            description = if (isPaused) {
                stringResource(R.string.settings_pause_until, resumeAtLabel.orEmpty())
            } else {
                stringResource(R.string.settings_pause_description)
            },
            action = {
                AppStatusChip(
                    label = stringResource(
                        if (isPaused) R.string.settings_paused else R.string.settings_off
                    ),
                    icon = Icons.Default.BeachAccess,
                    color = if (isPaused) SnoozeYellow else TextMuted
                )
            }
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(1, 3, 7, 14).forEach { days ->
                AppFilterChip(
                    label = if (days == 1) {
                        stringResource(R.string.settings_tonight)
                    } else {
                        pluralStringResource(R.plurals.settings_days, days, days)
                    },
                    selected = false,
                    onClick = { viewModel.pauseAlarmsForDays(days) }
                )
            }
            if (isPaused) {
                AppFilterChip(
                    label = stringResource(R.string.settings_resume_now),
                    selected = true,
                    onClick = { viewModel.resumeAlarms() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VacationModeSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val settings = state.settings
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }

    var lastDayRefused by remember { mutableStateOf(false) }

    val dateFormat = DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
    val firstDay = VacationDates.dayOf(settings.vacationStartMillis)
    val lastDay = VacationDates.dayOf(settings.vacationEndMillis)
    val startDate = firstDay?.format(dateFormat) ?: stringResource(R.string.settings_choose_start_date)
    val endDate = lastDay?.format(dateFormat) ?: stringResource(R.string.settings_choose_end_date)

    // Same as on-call: the switch below already shows the state.
    AppSurfaceCard(highlighted = settings.vacationModeEnabled) {
        AppSectionTitle(
            title = stringResource(R.string.vacation_mode),
            description = stringResource(R.string.settings_vacation_description)
        )

        SettingsToggle(
            label = stringResource(R.string.settings_enable_vacation),
            checked = settings.vacationModeEnabled,
            supportingText = stringResource(R.string.settings_enable_vacation_description),
            onToggle = { enabled ->
                if (enabled) {
                    val trip = VacationDates.forSwitchingOn(
                        settings.vacationStartMillis,
                        settings.vacationEndMillis
                    )
                    viewModel.setVacationMode(true, trip.startMillis, trip.endMillis)
                } else {
                    viewModel.setVacationMode(
                        false,
                        settings.vacationStartMillis,
                        settings.vacationEndMillis
                    )
                }
            }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.settings_starts),
                value = startDate,
                onClick = { showStartPicker = true }
            )
            DateField(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.settings_ends),
                value = endDate,
                onClick = { showEndPicker = true }
            )
        }

        if (lastDayRefused) {
            AppInlineNotice(
                message = stringResource(
                    R.string.settings_vacation_last_day_refused,
                    // With no first day picked yet, the trip would start today.
                    (firstDay ?: LocalDate.now()).format(dateFormat)
                ),
                icon = Icons.Default.Warning,
                color = SnoozeYellow
            )
        }
    }

    if (showStartPicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = VacationDates.toPicker(firstDay ?: LocalDate.now())
        )
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                AppTextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val trip = VacationDates.withFirstDay(
                            settings.vacationStartMillis,
                            settings.vacationEndMillis,
                            VacationDates.fromPicker(millis)
                        )
                        lastDayRefused = false
                        viewModel.setVacationMode(
                            settings.vacationModeEnabled,
                            trip.startMillis,
                            trip.endMillis
                        )
                    }
                    showStartPicker = false
                }) {
                    Text(stringResource(R.string.save), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showStartPicker = false }) {
                    Text(stringResource(R.string.cancel), color = TextSecondary)
                }
            },
            colors = DatePickerDefaults.colors(containerColor = SurfaceDark)
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showEndPicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = VacationDates.toPicker(
                lastDay ?: (firstDay ?: LocalDate.now()).plusDays(7)
            )
        )
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                AppTextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val trip = VacationDates.withLastDay(
                            settings.vacationStartMillis,
                            VacationDates.fromPicker(millis)
                        )
                        lastDayRefused = trip == null
                        if (trip != null) {
                            viewModel.setVacationMode(
                                settings.vacationModeEnabled,
                                trip.startMillis,
                                trip.endMillis
                            )
                        }
                    }
                    showEndPicker = false
                }) {
                    Text(stringResource(R.string.save), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showEndPicker = false }) {
                    Text(stringResource(R.string.cancel), color = TextSecondary)
                }
            },
            colors = DatePickerDefaults.colors(containerColor = SurfaceDark)
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

/**
 * Shown on a phone with a cover display. [allowedApps] is Motorola's own list
 * from [ManufacturerCompat.coverDisplaySettings], null on other phones.
 */
@Composable
internal fun CoverDisplaySection(allowedApps: Intent?) {
    val context = LocalContext.current
    var canOpenThere by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        canOpenThere = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    AppSurfaceCard {
        AppSectionTitle(
            title = stringResource(R.string.settings_cover_display),
            description = stringResource(
                if (canOpenThere) R.string.settings_cover_display_ring_on else R.string.settings_cover_display_ring_off
            )
        )
        if (!canOpenThere) {
            OpenSettingsButton(
                label = R.string.settings_cover_display_allow,
                cannotOpen = R.string.settings_cover_display_cannot_allow,
                settings = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.fromParts("package", context.packageName, null)
                )
            )
        }
        if (allowedApps != null) {
            Text(
                text = stringResource(R.string.settings_cover_display_description),
                color = TextSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
            OpenSettingsButton(
                label = R.string.settings_cover_display_open,
                cannotOpen = R.string.settings_cover_display_cannot_open,
                settings = allowedApps
            )
        }
    }
}

@Composable
private fun OpenSettingsButton(@StringRes label: Int, @StringRes cannotOpen: Int, settings: Intent) {
    val context = LocalContext.current
    Button(
        onClick = {
            runCatching { context.startActivity(settings) }
                .onFailure { Toast.makeText(context, cannotOpen, Toast.LENGTH_LONG).show() }
        },
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        shape = AppButtonShape
    ) {
        Text(stringResource(label))
    }
}

@Composable
internal fun BatteryOptimizationSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val accent = if (state.isIgnoringBatteryOptimizations) DismissGreen else SnoozeYellow

    AppSurfaceCard(highlighted = !state.isIgnoringBatteryOptimizations) {
        AppSectionTitle(
            title = stringResource(R.string.settings_battery_optimization),
            description = if (state.isIgnoringBatteryOptimizations) {
                stringResource(R.string.settings_battery_ready_description)
            } else {
                stringResource(R.string.settings_battery_risk_description)
            },
            action = {
                AppStatusChip(
                    label = stringResource(
                        if (state.isIgnoringBatteryOptimizations) R.string.settings_ready
                        else R.string.settings_action_recommended
                    ),
                    icon = if (state.isIgnoringBatteryOptimizations) Icons.Default.CheckCircle else Icons.Default.Warning,
                    color = accent
                )
            }
        )

        if (!state.isIgnoringBatteryOptimizations || state.needsBatteryGuidance) {
            Button(
                onClick = viewModel::requestBatteryExemption,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = AppButtonShape
            ) {
                Text(
                    if (state.needsBatteryGuidance) {
                        stringResource(
                            R.string.settings_open_manufacturer_battery,
                            state.manufacturerName
                        )
                    } else {
                        stringResource(R.string.settings_open_battery)
                    }
                )
            }
        }

        if (state.needsBatteryGuidance && state.batteryGuidanceSteps.isNotEmpty()) {
            HorizontalDivider(color = TextMuted.copy(alpha = 0.18f))
            Text(
                text = state.batteryGuidanceTitle.ifBlank {
                    stringResource(R.string.settings_manufacturer_battery_steps, state.manufacturerName)
                },
                color = accent,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            state.batteryGuidanceSteps.forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppStatusChip(
                        label = "${index + 1}",
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = step,
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (state.batteryGuidanceUrl.isNotBlank()) {
                val uriHandler = LocalUriHandler.current
                AppTextButton(
                    onClick = { runCatching { uriHandler.openUri(state.batteryGuidanceUrl) } }
                ) {
                    Text(stringResource(R.string.settings_battery_guide_link, state.manufacturerName))
                }
            }
        }
    }
}
