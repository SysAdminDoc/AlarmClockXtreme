@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.alarmedit

import androidx.compose.ui.platform.LocalConfiguration
import com.sysadmindoc.alarmclock.ui.components.BesideOrBelow
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.BundledAlarmTones
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.ui.alarmlist.shortLabel
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppSheetDragHandle
import com.sysadmindoc.alarmclock.ui.components.rememberAppSheetState
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.components.touchExplorationOn
import com.sysadmindoc.alarmclock.ui.ringtone.RingtonePickerSheet
import com.sysadmindoc.alarmclock.ui.theme.*
import com.sysadmindoc.alarmclock.util.LocationHelper
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import java.time.DayOfWeek
import java.util.Locale
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

/** For Wi-Fi names, codes and tag ids: one corrected letter and the alarm can't be dismissed with them. */
internal val ExactTextKeyboard = KeyboardOptions(autoCorrectEnabled = false)

@Composable
internal fun AlarmTimeNumpad(
    digits: String,
    is24Hour: Boolean,
    isPm: Boolean,
    onPeriodChange: (Boolean) -> Unit,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit
) {
    val displayDigits = digits.padEnd(4, '–')
    val parsedTime = parseAlarmNumpadTime(digits, is24Hour, isPm)
    val keys = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', 'C', '0', '⌫')
    // v1.13.15: TalkBack reads the en-dash placeholder as dash fragments — describe
    // the entry state explicitly and announce updates politely.
    val entryDescription = if (digits.isEmpty()) {
        stringResource(R.string.alarm_edit_numpad_entry_empty_desc)
    } else {
        stringResource(
            R.string.alarm_edit_numpad_entry_desc,
            if (digits.length > 2) "${digits.take(2)}:${digits.drop(2)}" else digits
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "${displayDigits.take(2)}:${displayDigits.takeLast(2)}",
            style = ClockTimeLarge,
            color = if (digits.length == 4 && parsedTime == null) AccentRed else TextPrimary,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .semantics {
                    contentDescription = entryDescription
                    liveRegion = LiveRegionMode.Polite
                }
        )
        Text(
            text = if (digits.length == 4 && parsedTime == null) {
                stringResource(
                    if (is24Hour) R.string.alarm_edit_numpad_invalid_24
                    else R.string.alarm_edit_numpad_invalid_12
                )
            } else {
                stringResource(R.string.alarm_edit_numpad_hint)
            },
            color = if (digits.length == 4 && parsedTime == null) AccentRed else TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
        if (!is24Hour) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppFilterChip(
                    label = stringResource(R.string.alarm_edit_am),
                    selected = !isPm,
                    onClick = { onPeriodChange(false) },
                    modifier = Modifier.weight(1f)
                )
                AppFilterChip(
                    label = stringResource(R.string.alarm_edit_pm),
                    selected = isPm,
                    onClick = { onPeriodChange(true) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        // Digit pads stay 1 2 3 left to right in RTL languages, as the
        // dialer and calculator do. The AM/PM chips above still mirror.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            keys.chunked(3).forEach { rowKeys ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowKeys.forEach { key ->
                        OutlinedButton(
                            onClick = {
                                when (key) {
                                    'C' -> onClear()
                                    '⌫' -> onDelete()
                                    else -> onDigit(key)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = AppButtonShape,
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            when (key) {
                                'C' -> Text(stringResource(R.string.alarm_edit_clear_short))
                                '⌫' -> Icon(
                                    Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = stringResource(R.string.alarm_edit_delete_digit)
                                )
                                else -> Text(key.toString(), fontSize = 22.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DaySelector(
    selectedDays: Set<DayOfWeek>,
    onToggleDay: (DayOfWeek) -> Unit
) {
    val days = listOf(
        DayOfWeek.MONDAY to stringResource(R.string.alarm_edit_day_monday_short),
        DayOfWeek.TUESDAY to stringResource(R.string.alarm_edit_day_tuesday_short),
        DayOfWeek.WEDNESDAY to stringResource(R.string.alarm_edit_day_wednesday_short),
        DayOfWeek.THURSDAY to stringResource(R.string.alarm_edit_day_thursday_short),
        DayOfWeek.FRIDAY to stringResource(R.string.alarm_edit_day_friday_short),
        DayOfWeek.SATURDAY to stringResource(R.string.alarm_edit_day_saturday_short),
        DayOfWeek.SUNDAY to stringResource(R.string.alarm_edit_day_sunday_short)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        days.forEach { (day, label) ->
            val isSelected = day in selectedDays
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.Checkbox,
                        onClick = { onToggleDay(day) }
                    ),
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    SurfaceCard.copy(alpha = 0.86f)
                },
                border = BorderStroke(
                    1.dp,
                    if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                    } else {
                        TextMuted.copy(alpha = 0.14f)
                    }
                )
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) TextPrimary else TextSecondary,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        // At the largest font sizes "Mo" broke in two and only the M showed.
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp, stepSize = 0.5.sp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun AlarmEditorCategoryOverview(
    state: AlarmEditUiState,
    onSelect: (AlarmEditorPage) -> Unit
) {
    val repeatSummary = state.repeatSummary()
    val baseScheduleSummary = when {
        state.specificDate.isNotBlank() -> stringResource(R.string.alarm_edit_schedule_specific, repeatSummary)
        state.smartAlarmEnabled -> stringResource(
            R.string.alarm_edit_schedule_smart,
            repeatSummary,
            state.smartAlarmWindowMinutes
        )
        else -> stringResource(R.string.alarm_edit_schedule_fixed, repeatSummary)
    }
    val scheduleSummary = if (state.timezonePolicy == Alarm.TIMEZONE_POLICY_FIXED) {
        stringResource(
            R.string.alarm_edit_schedule_zone,
            baseScheduleSummary,
            state.fixedTimezoneId.ifBlank { stringResource(R.string.alarm_edit_invalid_fixed_zone) }
        )
    } else {
        stringResource(R.string.alarm_edit_schedule_device_zone, baseScheduleSummary)
    }
    val wakeFeatures = listOfNotNull(
        stringResource(R.string.alarm_edit_feature_flash).takeIf { state.flashWake || state.flashlightStrobe },
        stringResource(R.string.alarm_edit_feature_sunrise).takeIf { state.sunriseSimulation },
        stringResource(R.string.alarm_edit_feature_announcement)
            .takeIf { state.ttsEnabled || state.speakLabelWhileRinging },
        stringResource(R.string.alarm_edit_feature_routine).takeIf { state.morningRoutine.isNotBlank() }
    )
    val integrationCount = listOf(
        state.spotifyUri.isNotBlank(),
        state.hueEnabled,
        state.guardianEnabled
    ).count { it }
    val advancedFeatures = listOfNotNull(
        stringResource(R.string.alarm_edit_feature_profile).takeIf { state.profileName.isNotBlank() },
        stringResource(R.string.alarm_edit_feature_shift)
            .takeIf { ShiftPattern.fromKey(state.shiftPattern)?.isCustom == false },
        stringResource(R.string.alarm_edit_feature_solar).takeIf { state.solarOffsetMinutes != 0 },
        stringResource(R.string.alarm_edit_feature_wifi).takeIf { state.wifiDismissSsid.isNotBlank() }
    )
    val categories = listOf(
        AlarmEditorCategory(
            page = AlarmEditorPage.SOUND,
            title = stringResource(R.string.alarm_edit_page_sound),
            summary = stringResource(
                R.string.alarm_edit_sound_category_summary,
                state.soundSummary(),
                stringResource(
                    if (state.vibrationEnabled) R.string.alarm_edit_vibration_on else R.string.alarm_edit_vibration_off
                )
            ),
            icon = Icons.AutoMirrored.Filled.VolumeUp
        ),
        AlarmEditorCategory(
            page = AlarmEditorPage.DISMISS,
            title = stringResource(R.string.alarm_edit_page_dismiss),
            summary = if (state.snoozeEnabled) {
                val snoozeHours = SnoozeLength.wholeHours(state.snoozeDurationMinutes)
                if (snoozeHours != null) {
                    stringResource(
                        R.string.alarm_edit_dismiss_category_summary_hours,
                        state.challengeSummary(),
                        snoozeHours
                    )
                } else {
                    stringResource(
                        R.string.alarm_edit_dismiss_category_summary,
                        state.challengeSummary(),
                        state.snoozeDurationMinutes
                    )
                }
            } else {
                stringResource(
                    R.string.alarm_edit_dismiss_category_summary_no_snooze,
                    state.challengeSummary()
                )
            },
            icon = Icons.Default.TaskAlt
        ),
        AlarmEditorCategory(
            page = AlarmEditorPage.SCHEDULE,
            title = stringResource(R.string.alarm_edit_page_schedule),
            summary = scheduleSummary,
            icon = Icons.Default.CalendarMonth
        ),
        AlarmEditorCategory(
            page = AlarmEditorPage.WAKE,
            title = stringResource(R.string.alarm_edit_page_wake),
            summary = wakeFeatures.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                ?: stringResource(R.string.alarm_edit_standard_wake),
            icon = Icons.Default.WbSunny
        ),
        AlarmEditorCategory(
            page = AlarmEditorPage.INTEGRATIONS,
            title = stringResource(R.string.alarm_edit_page_integrations),
            summary = if (integrationCount == 0) {
                stringResource(R.string.alarm_edit_no_integrations)
            } else {
                pluralStringResource(R.plurals.alarm_edit_active_integrations, integrationCount, integrationCount)
            },
            icon = Icons.Default.Hub
        ),
        AlarmEditorCategory(
            page = AlarmEditorPage.ADVANCED,
            title = stringResource(R.string.alarm_edit_page_advanced),
            summary = advancedFeatures.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                ?: stringResource(R.string.alarm_edit_using_defaults),
            icon = Icons.Default.Tune
        )
    )

    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppSectionTitle(
            title = stringResource(R.string.alarm_edit_settings_title),
            description = stringResource(R.string.alarm_edit_settings_description)
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = alarmEditorCategoryColumns(maxWidth.value.toInt())
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                categories.chunked(columns).forEach { rowCategories ->
                    Row(
                        // Cards wrap their content now, so a multi-column row
                        // has to equalise heights itself or a two-line summary
                        // next to a one-line one leaves the shorter card short.
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowCategories.forEach { category ->
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                AlarmEditorCategoryCard(category, onSelect)
                            }
                        }
                        repeat(columns - rowCategories.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private data class AlarmEditorCategory(
    val page: AlarmEditorPage,
    val title: String,
    val summary: String,
    val icon: ImageVector
)

@Composable
private fun AlarmEditorCategoryCard(
    category: AlarmEditorCategory,
    onSelect: (AlarmEditorPage) -> Unit
) {
    AppSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                contentDescription = "${category.title}. ${category.summary}"
            }
            .clickable(role = Role.Button) { onSelect(category.page) },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = category.title,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = category.summary,
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TextMuted
            )
        }
    }
}

internal fun LazyListScope.SettingsSection(
    activePage: AlarmEditorPage,
    section: AlarmEditorSection,
    content: @Composable ColumnScope.() -> Unit
) {
    if (section.page != activePage) return
    item(key = "alarm-editor-${section.name.lowercase()}") {
        SettingsSectionContent(section, content)
    }
}

@Composable
internal fun SettingsSectionContent(
    section: AlarmEditorSection,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppSectionTitle(
            title = stringResource(section.titleRes),
            description = stringResource(section.descriptionRes)
        )
        AppSurfaceCard(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
            content()
        }
    }
}

@Composable
internal fun SettingsRow(
    label: String,
    trailing: @Composable (() -> Unit)? = null
) {
    // A plain row: the section card is already the container, and a bordered
    // tile per row stacked a second frame inside it. The value sits beside the
    // label while the label keeps its longest word and about a third of the
    // row, and goes under it otherwise. At font size 200% the label used to be
    // cut to two lines and an ellipsis.
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .padding(vertical = 2.dp)
    val labelText: @Composable () -> Unit = {
        Text(
            text = label,
            color = TextPrimary,
            style = MaterialTheme.typography.titleSmall
        )
    }
    if (trailing == null) {
        Box(modifier = rowModifier, contentAlignment = Alignment.CenterStart) { labelText() }
        return
    }
    BesideOrBelow(
        fixedFirst = false,
        modifier = rowModifier,
        minFlexibleFraction = 0.35f,
        besideAlignment = Alignment.CenterVertically,
        fixed = trailing,
        flexible = labelText
    )
}

@Composable
internal fun SettingsValueButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 40.dp),
        shape = shape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

internal enum class HintTone {
    Neutral,
    Warning,
    Danger
}

@Composable
internal fun SettingsHint(
    text: String,
    tone: HintTone = HintTone.Neutral
) {
    val accentColor = when (tone) {
        HintTone.Neutral -> MaterialTheme.colorScheme.primary
        HintTone.Warning -> SnoozeYellow
        HintTone.Danger -> AccentRed
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accentColor.copy(alpha = 0.10f))
            .border(
                width = 1.dp,
                color = accentColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = when (tone) {
                    HintTone.Neutral -> Icons.Default.Info
                    HintTone.Warning -> Icons.Default.WarningAmber
                    HintTone.Danger -> Icons.Default.PriorityHigh
                },
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.padding(top = 1.dp)
            )
            Text(
                text = text,
                color = if (tone == HintTone.Neutral) TextSecondary else accentColor,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Start,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChallengeChainPickerSheet(
    currentChain: List<String>,
    onApply: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var draftChain by remember(currentChain) { mutableStateOf(currentChain) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberAppSheetState(),
        containerColor = SurfaceMedium,
        dragHandle = { AppSheetDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AppSectionTitle(
                title = stringResource(R.string.alarm_edit_challenge_chain),
                description = stringResource(R.string.alarm_edit_chain_picker_description)
            )

            if (draftChain.isEmpty()) {
                SettingsHint(
                    stringResource(R.string.alarm_edit_chain_picker_empty_hint),
                    tone = HintTone.Neutral
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    draftChain.forEachIndexed { index, challenge ->
                        AppStatusChip(
                            label = "${index + 1}. ${challenge.toAlarmChallengeSummary()}",
                            color = SnoozeYellow
                        )
                    }
                }
            }

            alarmChallengeOptions()
                .filter { (type, _) -> type != "NONE" }
                .forEach { (type, label) ->
                    val index = draftChain.indexOfFirst { it.challengePickerKey() == type }
                    val isSelected = index >= 0

                    AppSurfaceCard(
                        modifier = Modifier.fillMaxWidth(),
                        highlighted = isSelected,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (type == MATH_PICKER_KEY) {
                                        stringResource(R.string.alarm_edit_challenge_math_description)
                                    } else {
                                        type.toAlarmChallengeDescription()
                                    },
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                ScreenReaderNote(type)
                            }

                            if (isSelected) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    AppStatusChip(
                                        label = "#${index + 1}",
                                        color = SnoozeYellow
                                    )
                                    IconButton(
                                        onClick = { draftChain = draftChain.moveItem(index, index - 1) },
                                        enabled = index > 0
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.alarm_edit_move_earlier, label),
                                            tint = if (index > 0) TextPrimary else TextMuted
                                        )
                                    }
                                    IconButton(
                                        onClick = { draftChain = draftChain.moveItem(index, index + 1) },
                                        enabled = index < draftChain.lastIndex
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.alarm_edit_move_later, label),
                                            tint = if (index < draftChain.lastIndex) TextPrimary else TextMuted
                                        )
                                    }
                                    IconButton(
                                        onClick = { draftChain = draftChain.filterNot { it.challengePickerKey() == type } }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.alarm_edit_remove_challenge, label),
                                            tint = AccentRed
                                        )
                                    }
                                }
                            } else {
                                AppTextButton(onClick = { draftChain = draftChain + type }) {
                                    Text(stringResource(R.string.alarm_edit_add), color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        // A math step picks its own level (#80).
                        if (isSelected && type == MATH_PICKER_KEY) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MATH_CHALLENGE_TYPES.forEach { level ->
                                    AppFilterChip(
                                        selected = draftChain[index] == level,
                                        onClick = {
                                            draftChain = draftChain.toMutableList().also { it[index] = level }
                                        },
                                        label = level.mathDifficultyLabel()
                                    )
                                }
                            }
                        }
                    }
                }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppTextButton(
                    onClick = { draftChain = emptyList() },
                    enabled = draftChain.isNotEmpty()
                ) {
                    Text(
                        stringResource(R.string.alarm_edit_clear_chain),
                        color = if (draftChain.isNotEmpty()) AccentRed else TextMuted
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel), color = TextSecondary)
                    }
                    Button(
                        onClick = { onApply(draftChain) },
                        shape = AppButtonShape,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(
                            stringResource(
                                if (draftChain.isEmpty()) R.string.alarm_edit_disable_chain else R.string.alarm_edit_use_chain
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/** The schedule in words: monthly (#66 / Nth-weekday) wins, then a cycle, otherwise weekday chips + cadence. */
@Composable
internal fun AlarmEditUiState.repeatSummary(): String = when {
    hasMonthlyWeekdayRule -> {
        val ordinal = when (monthlyWeekdayOrdinal) {
            1 -> stringResource(R.string.alarm_monthly_ordinal_1)
            2 -> stringResource(R.string.alarm_monthly_ordinal_2)
            3 -> stringResource(R.string.alarm_monthly_ordinal_3)
            4 -> stringResource(R.string.alarm_monthly_ordinal_4)
            else -> stringResource(R.string.alarm_monthly_ordinal_last)
        }
        val day = DayOfWeek.of(monthlyWeekday)
            .getDisplayName(java.time.format.TextStyle.SHORT, LocalConfiguration.current.locales[0])
        stringResource(R.string.alarm_repeat_monthly_weekday, ordinal, day)
    }
    monthlyDay >= Alarm.MONTHLY_LAST_DAY -> stringResource(R.string.alarm_repeat_monthly_last)
    monthlyDay > 0 -> stringResource(R.string.alarm_repeat_monthly_day, monthlyDay)
    ShiftPattern.fromKey(shiftPattern) != null -> listOfNotNull(
        ShiftPattern.fromKey(shiftPattern)?.shortLabel(LocalContext.current),
        repeatDays.takeIf { it.isNotEmpty() }?.toAlarmRepeatSummary()
    ).joinToString(" · ")
    shiftPattern.isBlank() &&
        repeatDays.isNotEmpty() &&
        repeatWeekInterval in 2..Alarm.MAX_WEEK_INTERVAL &&
        runCatching { java.time.LocalDate.parse(repeatWeekAnchorDate) }.isSuccess -> stringResource(
        R.string.alarm_repeat_every_n_weeks,
        repeatWeekInterval,
        repeatDays.toAlarmRepeatSummary()
    )
    else -> repeatDays.toAlarmRepeatSummary()
}

@Composable
internal fun Set<DayOfWeek>.toAlarmRepeatSummary(): String {
    val orderedDays = listOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
        DayOfWeek.SATURDAY,
        DayOfWeek.SUNDAY
    )

    val weekdaySet = orderedDays.take(5).toSet()
    val weekendSet = orderedDays.takeLast(2).toSet()

    return when {
        isEmpty() -> stringResource(R.string.alarm_edit_repeat_once)
        size == orderedDays.size -> stringResource(R.string.alarm_edit_repeat_daily)
        this == weekdaySet -> stringResource(R.string.alarm_edit_repeat_weekdays)
        this == weekendSet -> stringResource(R.string.alarm_repeat_weekend)
        else -> orderedDays
            .filter { it in this }
            .joinToString(", ") { day ->
                day.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
            }
    }
}

@Composable
internal fun String.toAlarmChallengeSummary(): String {
    val resource = when (this) {
        "NONE" -> R.string.alarm_edit_challenge_none
        "MATH_EASY" -> R.string.alarm_edit_challenge_math_easy
        "MATH_MEDIUM" -> R.string.alarm_edit_challenge_math_medium
        "MATH_HARD" -> R.string.alarm_edit_challenge_math_hard
        "SHAKE" -> R.string.alarm_edit_challenge_shake
        "SEQUENCE" -> R.string.alarm_edit_challenge_sequence
        "MEMORY_PATTERN" -> R.string.alarm_edit_challenge_memory
        "TYPING" -> R.string.alarm_edit_challenge_typing
        "VOICE_PHRASE" -> R.string.alarm_edit_challenge_voice
        "HANDWRITING" -> R.string.alarm_edit_challenge_handwriting
        "WALK_STEPS" -> R.string.alarm_edit_challenge_walk
        "NFC_SCAN" -> R.string.alarm_edit_challenge_nfc
        "BARCODE_SCAN" -> R.string.alarm_edit_challenge_barcode
        "PHOTO_MATCH" -> R.string.alarm_edit_challenge_photo
        "SQUAT" -> R.string.alarm_edit_challenge_squat
        "PUSH_UP" -> R.string.alarm_edit_challenge_pushup
        "PLANK_HOLD" -> R.string.alarm_edit_challenge_plank
        "WIFI_CONNECT" -> R.string.alarm_edit_challenge_wifi
        "MAZE" -> R.string.alarm_edit_challenge_maze
        "COUNT_SHEEP" -> R.string.alarm_edit_challenge_sheep
        "SIMON_SAYS" -> R.string.alarm_edit_challenge_simon
        "DATE_BACKWARDS" -> R.string.alarm_edit_challenge_date
        "STROOP" -> R.string.alarm_edit_challenge_stroop
        "ROCK_PAPER_SCISSORS" -> R.string.alarm_edit_challenge_rps
        "EMOJI_MEMORY" -> R.string.alarm_edit_challenge_emoji
        "TYPING_SPEED" -> R.string.alarm_edit_challenge_speed
        "WORDLE" -> R.string.alarm_edit_challenge_wordle
        "PVT" -> R.string.alarm_edit_challenge_pvt
        "SPOT_DIFFERENCE" -> R.string.alarm_edit_challenge_difference
        "CHESS_MATE" -> R.string.alarm_edit_challenge_chess
        "RSVP_READING" -> R.string.alarm_edit_challenge_rsvp
        else -> null
    }
    if (resource != null) return stringResource(resource)
    val readableCode = replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    return stringResource(R.string.alarm_edit_challenge_unknown, readableCode)
}

@Composable
internal fun String.toAlarmChallengeDescription(): String = stringResource(
    when (this) {
        "MATH_EASY" -> R.string.alarm_edit_challenge_math_easy_description
        "MATH_MEDIUM" -> R.string.alarm_edit_challenge_math_medium_description
        "MATH_HARD" -> R.string.alarm_edit_challenge_math_hard_description
        "SHAKE" -> R.string.alarm_edit_challenge_shake_description
        "SEQUENCE" -> R.string.alarm_edit_challenge_sequence_description
        "MEMORY_PATTERN" -> R.string.alarm_edit_challenge_memory_description
        "TYPING" -> R.string.alarm_edit_challenge_typing_description
        "VOICE_PHRASE" -> R.string.alarm_edit_challenge_voice_description
        "HANDWRITING" -> R.string.alarm_edit_challenge_handwriting_description
        "WALK_STEPS" -> R.string.alarm_edit_challenge_walk_description
        "NFC_SCAN" -> R.string.alarm_edit_challenge_nfc_description
        "BARCODE_SCAN" -> R.string.alarm_edit_challenge_barcode_description
        "PHOTO_MATCH" -> R.string.alarm_edit_challenge_photo_description
        "SQUAT" -> R.string.alarm_edit_challenge_squat_description
        "PUSH_UP" -> R.string.alarm_edit_challenge_pushup_description
        "PLANK_HOLD" -> R.string.alarm_edit_challenge_plank_description
        "WIFI_CONNECT" -> R.string.alarm_edit_challenge_wifi_description
        "MAZE" -> R.string.alarm_edit_challenge_maze_description
        "COUNT_SHEEP" -> R.string.alarm_edit_challenge_sheep_description
        "SIMON_SAYS" -> R.string.alarm_edit_challenge_simon_description
        "DATE_BACKWARDS" -> R.string.alarm_edit_challenge_date_description
        "STROOP" -> R.string.alarm_edit_challenge_stroop_description
        "ROCK_PAPER_SCISSORS" -> R.string.alarm_edit_challenge_rps_description
        "EMOJI_MEMORY" -> R.string.alarm_edit_challenge_emoji_description
        "TYPING_SPEED" -> R.string.alarm_edit_challenge_speed_description
        "WORDLE" -> R.string.alarm_edit_challenge_wordle_description
        "PVT" -> R.string.alarm_edit_challenge_pvt_description
        "SPOT_DIFFERENCE" -> R.string.alarm_edit_challenge_difference_description
        "CHESS_MATE" -> R.string.alarm_edit_challenge_chess_description
        "RSVP_READING" -> R.string.alarm_edit_challenge_rsvp_description
        else -> R.string.alarm_edit_challenge_default_description
    }
)

internal fun formatLocationDismissTarget(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.5f, %.5f", latitude, longitude)

@Composable
internal fun AlarmEditUiState.challengeSummary(): String {
    if (challengeChain.isNotBlank()) {
        val count = challengeChain.split(",")
            .map { it.trim() }
            .count { it.isNotEmpty() }
        if (count > 0) return pluralStringResource(R.plurals.alarm_edit_step_chain, count, count)
    }
    return challengeType.toAlarmChallengeSummary()
}

@Composable
internal fun AlarmEditUiState.soundSummary(): String {
    val packageName = LocalContext.current.packageName
    return stringResource(
        when {
            internetRadioUrl.isNotBlank() -> R.string.alarm_edit_internet_radio
            spotifyUri.isNotBlank() -> R.string.alarm_edit_spotify_short
            ringtoneUri == "silent" -> R.string.alarm_edit_silent_wake
            ringtoneUri.isBlank() -> R.string.alarm_edit_default_sound
            BundledAlarmTones.isBuiltIn(packageName, ringtoneUri) -> R.string.alarm_edit_built_in_tone
            else -> R.string.alarm_edit_custom_tone
        }
    )
}

@Composable
internal fun shiftPatternDescription(pattern: ShiftPattern): String = stringResource(
    when (pattern.key) {
        "DDNNO" -> R.string.alarm_edit_shift_ddnno_description
        "FOUR_ON_FOUR_OFF" -> R.string.alarm_edit_shift_four_description
        "PANAMA" -> R.string.alarm_edit_shift_panama_description
        "DUPONT" -> R.string.alarm_edit_shift_dupont_description
        "PITMAN" -> R.string.alarm_edit_shift_pitman_description
        else -> R.string.alarm_edit_shift_default_description
    }
)

@Composable
internal fun guardianEditHint(readiness: GuardianReadiness): String {
    val callPath = if (readiness.hasCallPhonePermission) {
        stringResource(R.string.alarm_edit_guardian_call_granted)
    } else {
        stringResource(R.string.alarm_edit_guardian_call_dialer)
    }
    return when (readiness.smsPath) {
        GuardianSmsPath.INACTIVE -> stringResource(R.string.alarm_edit_guardian_inactive)
        GuardianSmsPath.DIRECT_SMS ->
            stringResource(R.string.alarm_edit_guardian_direct_sms, callPath)
        GuardianSmsPath.NEEDS_SEND_SMS_PERMISSION ->
            stringResource(R.string.alarm_edit_guardian_needs_sms, callPath)
        GuardianSmsPath.SMS_COMPOSER ->
            stringResource(R.string.alarm_edit_guardian_composer, callPath)
    }
}

/**
 * The picker rows, in enum order.
 *
 * This used to be a hand-written list of all 31 keys paired with their own
 * `stringResource` call, which is the shape that let ROCK_PAPER_SCISSORS,
 * EMOJI_MEMORY, TYPING_SPEED and WORDLE ship in v1.6.0 while being unreachable
 * from a list that had not been updated. Reading [ChallengeType] directly means
 * a new challenge appears here the moment it is added, and taking the labels
 * from [toAlarmChallengeSummary] means the picker and the alarm card cannot
 * name the same challenge differently. The one exception is math (#80): its
 * three levels are one "Math" entry with a difficulty row under it.
 */
@Composable
internal fun alarmChallengeOptions(): List<Pair<String, String>> =
    challengePickerTypes().map { type ->
        type to if (type == MATH_PICKER_KEY) {
            stringResource(R.string.alarm_edit_challenge_math)
        } else {
            type.toAlarmChallengeSummary()
        }
    }

/** With a screen reader on, says which challenges in the picker it can finish. */
@Composable
internal fun ScreenReaderNote(type: String) {
    if (!touchExplorationOn() || !ChallengeType.valueOf(type).worksWithScreenReader) return
    Text(
        text = stringResource(R.string.alarm_edit_challenge_works_with_talkback),
        color = TextSecondary,
        style = MaterialTheme.typography.bodySmall
    )
}

internal val MATH_CHALLENGE_TYPES = listOf("MATH_EASY", "MATH_MEDIUM", "MATH_HARD")

/** The math entry in the picker is stored under the medium level. */
internal const val MATH_PICKER_KEY = "MATH_MEDIUM"

internal fun challengePickerTypes(): List<String> = ChallengeType.entries
    .map { it.name }
    .filter { it == MATH_PICKER_KEY || it !in MATH_CHALLENGE_TYPES }

/** The picker entry a saved challenge type sits under. */
internal fun String.challengePickerKey(): String =
    if (this in MATH_CHALLENGE_TYPES) MATH_PICKER_KEY else this

/** Picking Math while math is already chosen keeps the level. */
internal fun pickedChallengeType(current: String, pickerKey: String): String =
    if (pickerKey == MATH_PICKER_KEY && current in MATH_CHALLENGE_TYPES) current else pickerKey

@Composable
internal fun String.mathDifficultyLabel(): String = stringResource(
    when (this) {
        "MATH_EASY" -> R.string.alarm_edit_difficulty_easy
        "MATH_HARD" -> R.string.alarm_edit_difficulty_hard
        else -> R.string.alarm_edit_difficulty_medium
    }
)

internal fun String.toChallengeChainList(): List<String> = split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }

internal fun List<String>.toChallengeChainValue(): String = joinToString(",")

internal fun List<String>.moveItem(fromIndex: Int, toIndex: Int): List<String> {
    if (fromIndex !in indices || toIndex !in indices) return this
    val updated = toMutableList()
    val item = updated.removeAt(fromIndex)
    updated.add(toIndex, item)
    return updated
}

/**
 * v1.12.2 (roadmap N9): pick a short, human-friendly label for a ringtone
 * pool entry. We can't resolve content:// URIs to track titles without
 * touching ContentResolver per-render, so we trim aggressively at the
 * structural boundary instead:
 *   - "content://media/external/audio/media/12345" → "audio/12345"
 *   - "file:///storage/emulated/0/Music/sun.mp3" → "sun.mp3"
 * Anything pathologically long gets truncated with an ellipsis.
 */
internal fun ringtoneShortName(uri: String, emptyLabel: String): String {
    val trimmed = uri.trim()
    if (trimmed.isEmpty()) return emptyLabel
    val fileName = trimmed
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .ifBlank { trimmed }
    val safe = fileName.take(28)
    return if (fileName.length > 28) "$safe…" else safe
}

// "30 sec", "1 min", "1 min 30 sec" for the editor's value buttons. The old
// "1m 0s" read like a typo next to the "10 min" buttons around it.
@Composable
internal fun editorDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return when {
        minutes == 0 -> stringResource(R.string.alarm_edit_seconds_short, seconds)
        seconds == 0 -> stringResource(R.string.alarm_edit_minutes_short, minutes)
        else -> stringResource(R.string.alarm_edit_minutes_seconds_short, minutes, seconds)
    }
}

// A typed ISO date field with a calendar button. Typing still works for
// pasting, but nobody should have to know the YYYY-MM-DD format by heart.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorDateField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    supportingText: String? = null
) {
    var showPicker by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = TextMuted) },
        placeholder = { Text(stringResource(R.string.alarm_edit_date_placeholder), color = TextMuted) },
        supportingText = supportingText?.let { { Text(it) } },
        trailingIcon = {
            IconButton(onClick = { showPicker = true }) {
                Icon(
                    Icons.Default.CalendarMonth,
                    contentDescription = stringResource(R.string.alarm_edit_pick_date),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        },
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        singleLine = true
    )
    if (showPicker) {
        // The picker speaks UTC midnight millis; the field stores a plain
        // LocalDate, so convert through UTC both ways to avoid an off-by-one.
        val initial = runCatching {
            java.time.LocalDate.parse(value.trim())
        }.getOrNull() ?: java.time.LocalDate.now()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                AppTextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onValueChange(
                            java.time.Instant.ofEpochMilli(millis)
                                .atZone(java.time.ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                        )
                    }
                    showPicker = false
                }) {
                    Text(stringResource(R.string.save), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.cancel), color = TextSecondary)
                }
            },
            colors = DatePickerDefaults.colors(containerColor = SurfaceDark)
        ) {
            DatePicker(state = pickerState)
        }
    }
}
