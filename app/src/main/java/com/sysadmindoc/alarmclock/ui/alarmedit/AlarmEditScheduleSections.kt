package com.sysadmindoc.alarmclock.ui.alarmedit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.ui.alarmlist.shortLabel
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest
import com.sysadmindoc.alarmclock.ui.ringtone.RingtonePickerSheet
import com.sysadmindoc.alarmclock.ui.theme.*
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.util.LocationHelper
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import java.time.DayOfWeek

@OptIn(ExperimentalMaterial3Api::class)
internal fun LazyListScope.alarmEditScheduleSections(
    editorPage: AlarmEditorPage,
    state: AlarmEditUiState,
    viewModel: AlarmEditViewModel
) {
    // Custom cycles, then monthly and alternating-week recurrence (#66 + advanced cadence)
    SettingsSection(editorPage, AlarmEditorSection.MONTHLY) {
        CustomCycleRows(state, viewModel)
        if (state.repeatDays.isNotEmpty() && !state.isMonthlySchedule && state.shiftPattern.isBlank()) {
            var showIntervalMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_week_interval)) {
                Box {
                    SettingsValueButton(
                        label = weekIntervalLabel(state.repeatWeekInterval),
                        onClick = { showIntervalMenu = true }
                    )
                    DropdownMenu(
                        expanded = showIntervalMenu,
                        onDismissRequest = { showIntervalMenu = false }
                    ) {
                        (Alarm.MIN_WEEK_INTERVAL..Alarm.MAX_WEEK_INTERVAL).forEach { interval ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        weekIntervalLabel(interval),
                                        color = if (interval == state.repeatWeekInterval) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            TextPrimary
                                        }
                                    )
                                },
                                onClick = {
                                    viewModel.updateRepeatWeekInterval(interval)
                                    showIntervalMenu = false
                                }
                            )
                        }
                    }
                }
            }
            if (state.repeatWeekInterval > 1) {
                var showAnchorMenu by remember { mutableStateOf(false) }
                SettingsRow(label = stringResource(R.string.alarm_edit_week_interval_start)) {
                    Box {
                        SettingsValueButton(
                            label = state.repeatWeekAnchorDate.ifBlank {
                                java.time.LocalDate.now().toString()
                            },
                            onClick = { showAnchorMenu = true }
                        )
                        DropdownMenu(
                            expanded = showAnchorMenu,
                            onDismissRequest = { showAnchorMenu = false }
                        ) {
                            (0 until state.repeatWeekInterval).forEach { offsetWeeks ->
                                val label = when (offsetWeeks) {
                                    0 -> stringResource(R.string.alarm_edit_week_start_this)
                                    1 -> stringResource(R.string.alarm_edit_week_start_next)
                                    else -> pluralStringResource(
                                        R.plurals.alarm_edit_week_start_in_weeks,
                                        offsetWeeks,
                                        offsetWeeks
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(label, color = TextPrimary) },
                                    onClick = {
                                        viewModel.updateRepeatWeekAnchorOffset(offsetWeeks)
                                        showAnchorMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        var showDayMenu by remember { mutableStateOf(false) }
        SettingsRow(label = stringResource(R.string.alarm_edit_monthly_day)) {
            Box {
                SettingsValueButton(
                    label = monthlyDayLabel(state.monthlyDay),
                    onClick = { showDayMenu = true }
                )
                DropdownMenu(
                    expanded = showDayMenu,
                    onDismissRequest = { showDayMenu = false }
                ) {
                    MONTHLY_DAY_CHOICES.forEach { day ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    monthlyDayLabel(day),
                                    color = if (day == state.monthlyDay) MaterialTheme.colorScheme.primary else TextPrimary
                                )
                            },
                            onClick = { viewModel.updateMonthlyDay(day); showDayMenu = false }
                        )
                    }
                }
            }
        }
        var showOrdinalMenu by remember { mutableStateOf(false) }
        SettingsRow(label = stringResource(R.string.alarm_edit_monthly_weekday)) {
            Box {
                SettingsValueButton(
                    label = monthlyWeekdayRuleLabel(state.monthlyWeekdayOrdinal, state.monthlyWeekday),
                    onClick = { showOrdinalMenu = true }
                )
                DropdownMenu(
                    expanded = showOrdinalMenu,
                    onDismissRequest = { showOrdinalMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.alarm_edit_off),
                                color = if (!state.hasMonthlyWeekdayRule) MaterialTheme.colorScheme.primary else TextPrimary
                            )
                        },
                        onClick = { viewModel.updateMonthlyWeekday(0, 0); showOrdinalMenu = false }
                    )
                    val targetWeekday = state.monthlyWeekday.takeIf { it in 1..7 }
                        ?: java.time.LocalDate.now().dayOfWeek.value
                    (1..Alarm.MONTHLY_ORDINAL_LAST).forEach { ordinal ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    monthlyOrdinalLabel(ordinal),
                                    color = if (state.monthlyWeekdayOrdinal == ordinal) MaterialTheme.colorScheme.primary else TextPrimary
                                )
                            },
                            onClick = {
                                viewModel.updateMonthlyWeekday(ordinal, targetWeekday)
                                showOrdinalMenu = false
                            }
                        )
                    }
                }
            }
        }
        if (state.hasMonthlyWeekdayRule) {
            var showWeekdayMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_monthly_weekday_day)) {
                Box {
                    val locale = LocalConfiguration.current.locales[0]
                    val currentDow = DayOfWeek.of(state.monthlyWeekday)
                    SettingsValueButton(
                        label = currentDow.getDisplayName(java.time.format.TextStyle.FULL, locale),
                        onClick = { showWeekdayMenu = true }
                    )
                    DropdownMenu(
                        expanded = showWeekdayMenu,
                        onDismissRequest = { showWeekdayMenu = false }
                    ) {
                        DayOfWeek.entries.forEach { dow ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        dow.getDisplayName(java.time.format.TextStyle.FULL, locale),
                                        color = if (dow.value == state.monthlyWeekday) MaterialTheme.colorScheme.primary else TextPrimary
                                    )
                                },
                                onClick = {
                                    viewModel.updateMonthlyWeekday(state.monthlyWeekdayOrdinal, dow.value)
                                    showWeekdayMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }
        if (state.isMonthlySchedule) {
            MonthlyReminderRow(
                label = stringResource(R.string.alarm_edit_monthly_notice),
                days = state.monthlyNoticeDays,
                onPick = viewModel::updateMonthlyNoticeDays
            )
            MonthlyReminderRow(
                label = stringResource(R.string.alarm_edit_monthly_heads_up),
                days = state.monthlyHeadsUpDays,
                onPick = viewModel::updateMonthlyHeadsUpDays
            )
            SettingsHint(
                stringResource(R.string.alarm_edit_monthly_hint),
                tone = HintTone.Neutral
            )
        }
    }

    // Schedule forecast
    SettingsSection(editorPage, AlarmEditorSection.UPCOMING) {
        if (state.forecastDates.isNotEmpty()) {
            state.forecastDates.forEach { entry ->
                val instant = java.time.Instant.ofEpochMilli(entry.timeMillis)
                val dt = instant.atZone(java.time.ZoneId.systemDefault())
                val dateStr = dt.format(
                    java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                )
                val timeStr = dt.format(AlarmTimeFormatter.formatter(state.is24HourFormat))
                if (entry.skippedByVacation) {
                    SettingsHint(
                        stringResource(R.string.alarm_edit_vacation_skip_date, dateStr, timeStr),
                        tone = HintTone.Warning
                    )
                } else {
                    // A plain line per date. A hint box each stacked seven
                    // bordered cards whose info icon had nothing to explain.
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Event,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.alarm_edit_fire_date, dateStr, timeStr),
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        } else {
            SettingsHint(stringResource(R.string.alarm_edit_will_not_ring), tone = HintTone.Warning)
        }
    }

    // Smart Alarm
    SettingsSection(editorPage, AlarmEditorSection.SMART_ALARM) {
        SettingsRow(
            label = stringResource(R.string.alarm_edit_light_sleep),
            trailing = {
                Switch(
                    checked = state.smartAlarmEnabled,
                    onCheckedChange = { viewModel.updateSmartAlarm(it) },
                    colors = appSwitchColors()
                )
            }
        )
        if (state.smartAlarmEnabled) {
            var showWindowMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_detection_window)) {
                Box {
                    SettingsValueButton(
                        label = stringResource(R.string.alarm_edit_minutes_before_short, state.smartAlarmWindowMinutes),
                        onClick = { showWindowMenu = true }
                    )
                    DropdownMenu(
                        expanded = showWindowMenu,
                        onDismissRequest = { showWindowMenu = false }
                    ) {
                        listOf(15, 20, 30, 45, 60).forEach { mins ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        pluralStringResource(R.plurals.alarm_edit_minutes_before_alarm, mins, mins),
                                        color = if (mins == state.smartAlarmWindowMinutes) MaterialTheme.colorScheme.primary else TextPrimary
                                    )
                                },
                                onClick = { viewModel.updateSmartAlarm(true, mins); showWindowMenu = false }
                            )
                        }
                    }
                }
            }
            SettingsHint(
                stringResource(R.string.alarm_edit_smart_alarm_hint),
                tone = HintTone.Neutral
            )
        }
    }

    // Holiday Skip
    SettingsSection(editorPage, AlarmEditorSection.HOLIDAYS) {
        SettingsRow(
            label = stringResource(R.string.alarm_edit_skip_holidays),
            trailing = {
                Switch(
                    checked = state.skipOnHolidays,
                    onCheckedChange = viewModel::updateSkipOnHolidays,
                    colors = appSwitchColors()
                )
            }
        )
        SettingsHint(
            stringResource(R.string.alarm_edit_holidays_hint),
            tone = HintTone.Warning
        )
        CalendarTagSkipField(state = state, viewModel = viewModel)
    }

    SettingsSection(editorPage, AlarmEditorSection.SKIP_PLACE) {
        SkipPlaceControls(state = state, viewModel = viewModel)
    }
}

/** "Every 3 days" and typed on/off cycles, which share the shift pattern's fields. */
@Composable
private fun CustomCycleRows(state: AlarmEditUiState, viewModel: AlarmEditViewModel) {
    val context = LocalContext.current
    val cycle = ShiftPattern.fromKey(state.shiftPattern)?.takeIf { it.isCustom }
    var showMenu by remember { mutableStateOf(false) }
    var showDialog by rememberSaveable { mutableStateOf(false) }
    SettingsRow(label = stringResource(R.string.alarm_edit_cycle)) {
        Box {
            SettingsValueButton(
                label = cycle?.shortLabel(context) ?: stringResource(R.string.alarm_edit_off),
                onClick = { showMenu = true }
            )
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.alarm_edit_off),
                            color = if (cycle == null) MaterialTheme.colorScheme.primary else TextPrimary
                        )
                    },
                    onClick = {
                        // A shift preset set on the Advanced page isn't this row's to clear.
                        if (cycle != null) viewModel.updateShiftPattern("")
                        showMenu = false
                    }
                )
                EVERY_N_DAYS_CHOICES.mapNotNull(ShiftPattern::everyDays).forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                choice.shortLabel(context),
                                color = if (choice == cycle) MaterialTheme.colorScheme.primary else TextPrimary
                            )
                        },
                        onClick = { viewModel.updateShiftPattern(choice.key); showMenu = false }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.alarm_edit_cycle_custom), color = TextPrimary) },
                    onClick = { showMenu = false; showDialog = true }
                )
            }
        }
    }
    if (cycle != null) {
        EditorDateField(
            value = state.shiftPatternStartDate,
            onValueChange = viewModel::updateShiftPatternStartDate,
            label = stringResource(R.string.alarm_edit_cycle_start)
        )
        if (!state.isRecurringSchedule) {
            // Without a readable date the cycle is dropped on save.
            SettingsHint(stringResource(R.string.alarm_edit_cycle_start_invalid), tone = HintTone.Danger)
        } else if (state.forecastDates.isEmpty()) {
            // Weekday picks the cycle never lands on, every 7 days say.
            SettingsHint(stringResource(R.string.alarm_edit_will_not_ring), tone = HintTone.Warning)
        } else {
            SettingsHint(stringResource(R.string.alarm_edit_cycle_hint), tone = HintTone.Neutral)
        }
    }
    if (showDialog) {
        CustomCycleDialog(
            initial = cycle?.runs?.joinToString("-").orEmpty(),
            onPick = { viewModel.updateShiftPattern(it.key); showDialog = false },
            onDismiss = { showDialog = false }
        )
    }
}

private val EVERY_N_DAYS_CHOICES = listOf(2, 3, 4, 5, 6, 7, 10, 14, 21, 28, 30)

/** One field for any cycle, "2-2-3", with the days it makes spelled out below. */
@Composable
private fun CustomCycleDialog(initial: String, onPick: (ShiftPattern) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(initial) }
    val cycle = ShiftPattern.fromTyped(typed)
    // Half a cycle isn't a mistake yet, so it only turns red once it can't be one.
    val wrong = cycle == null && typed.count { it.isDigit() } > 1
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alarm_edit_cycle_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.alarm_edit_cycle_dialog_help),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(MAX_TYPED_CYCLE_CHARS) },
                    label = { Text(stringResource(R.string.alarm_edit_cycle_dialog_field), color = TextMuted) },
                    supportingText = {
                        Text(
                            when {
                                cycle != null -> ShiftPattern.wholeCycle(cycle.runs).chunked(2)
                                    .map { (on, off) -> stringResource(R.string.alarm_repeat_on_off, on, off) }
                                    .joinToString(", ")
                                wrong -> stringResource(
                                    R.string.alarm_edit_cycle_dialog_error,
                                    ShiftPattern.MAX_CYCLE_RUNS,
                                    ShiftPattern.MAX_CYCLE_DAYS
                                )
                                else -> ""
                            }
                        )
                    },
                    isError = wrong,
                    colors = appOutlinedTextFieldColors(),
                    shape = AppInputShape,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            AppTextButton(onClick = { cycle?.let(onPick) }, enabled = cycle != null) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private const val MAX_TYPED_CYCLE_CHARS = 60

@Composable
private fun CalendarTagSkipField(state: AlarmEditUiState, viewModel: AlarmEditViewModel) {
    val context = LocalContext.current
    fun calendarAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED
    var hasCalendarAccess by remember { mutableStateOf(calendarAllowed()) }
    val calendarRequest = rememberPermissionRequest(
        Manifest.permission.READ_CALENDAR,
        onAllowedInSettings = { hasCalendarAccess = true }
    ) { hasCalendarAccess = calendarAllowed() }

    OutlinedTextField(
        value = state.skipCalendarTag,
        onValueChange = viewModel::updateSkipCalendarTag,
        label = { Text(stringResource(R.string.alarm_edit_skip_calendar_tag), color = TextMuted) },
        placeholder = { Text(stringResource(R.string.alarm_edit_skip_calendar_tag_placeholder)) },
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        singleLine = true
    )
    SettingsHint(
        stringResource(R.string.alarm_edit_skip_calendar_tag_hint),
        tone = HintTone.Neutral
    )
    if (state.skipCalendarTag.isNotBlank() && !hasCalendarAccess) {
        SettingsHint(
            stringResource(R.string.alarm_edit_skip_calendar_no_permission),
            tone = HintTone.Warning
        )
        AppTextButton(
            onClick = { calendarRequest() },
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(stringResource(R.string.alarm_edit_skip_calendar_allow))
        }
    }
}

/** Off, day 1 through 31, then the last day of every month. */
private val MONTHLY_DAY_CHOICES: List<Int> = listOf(0) + (1..31) + Alarm.MONTHLY_LAST_DAY

@Composable
private fun monthlyDayLabel(day: Int): String = when {
    day <= 0 -> stringResource(R.string.alarm_edit_off)
    day >= Alarm.MONTHLY_LAST_DAY -> stringResource(R.string.alarm_edit_monthly_last_day)
    else -> stringResource(R.string.alarm_edit_monthly_day_value, day)
}

@Composable
private fun weekIntervalLabel(interval: Int): String =
    if (interval <= 1) {
        stringResource(R.string.alarm_edit_week_interval_every)
    } else {
        stringResource(R.string.alarm_edit_week_interval_n, interval)
    }

@Composable
private fun monthlyOrdinalLabel(ordinal: Int): String = when (ordinal) {
    1 -> stringResource(R.string.alarm_monthly_ordinal_1)
    2 -> stringResource(R.string.alarm_monthly_ordinal_2)
    3 -> stringResource(R.string.alarm_monthly_ordinal_3)
    4 -> stringResource(R.string.alarm_monthly_ordinal_4)
    else -> stringResource(R.string.alarm_monthly_ordinal_last)
}

@Composable
private fun monthlyWeekdayRuleLabel(ordinal: Int, weekday: Int): String {
    if (ordinal !in 1..Alarm.MONTHLY_ORDINAL_LAST || weekday !in 1..7) {
        return stringResource(R.string.alarm_edit_off)
    }
    val locale = LocalConfiguration.current.locales[0]
    val dowName = DayOfWeek.of(weekday).getDisplayName(java.time.format.TextStyle.SHORT, locale)
    return stringResource(R.string.alarm_repeat_monthly_weekday, monthlyOrdinalLabel(ordinal), dowName)
}

@Composable
private fun MonthlyReminderRow(label: String, days: Int, onPick: (Int) -> Unit) {
    var showMenu by remember { mutableStateOf(false) }
    SettingsRow(label = label) {
        Box {
            SettingsValueButton(
                label = monthlyReminderLabel(days),
                onClick = { showMenu = true }
            )
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                (0..Alarm.MAX_MONTHLY_REMINDER_DAYS).forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                monthlyReminderLabel(choice),
                                color = if (choice == days) MaterialTheme.colorScheme.primary else TextPrimary
                            )
                        },
                        onClick = { onPick(choice); showMenu = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun monthlyReminderLabel(days: Int): String =
    if (days <= 0) {
        stringResource(R.string.alarm_edit_off)
    } else {
        pluralStringResource(R.plurals.alarm_edit_monthly_days_before, days, days)
    }
