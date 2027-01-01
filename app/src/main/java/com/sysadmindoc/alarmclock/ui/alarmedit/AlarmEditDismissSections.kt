@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.alarmedit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.references.SurpriseTargets
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.domain.NfcTag
import com.sysadmindoc.alarmclock.domain.NfcTagIds
import com.sysadmindoc.alarmclock.domain.NfcTagList
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.BarcodeCameraView
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AppTimePickerDialog
import com.sysadmindoc.alarmclock.ui.components.NfcTagScanButton
import com.sysadmindoc.alarmclock.ui.components.snoozeLengthLabel
import com.sysadmindoc.alarmclock.ui.components.snoozeLengthShortLabel
import com.sysadmindoc.alarmclock.ui.permissions.openAppSettings
import com.sysadmindoc.alarmclock.ui.permissions.permissionDialogBlocked
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.references.savedReferenceTitle
import com.sysadmindoc.alarmclock.ui.references.savedReferenceValueLabel
import com.sysadmindoc.alarmclock.ui.ringtone.RingtonePickerSheet
import com.sysadmindoc.alarmclock.ui.theme.*
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.util.DistanceText
import com.sysadmindoc.alarmclock.util.LocationHelper
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import java.time.DayOfWeek
import java.util.Locale
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
internal fun LazyListScope.alarmEditDismissSections(
    editorPage: AlarmEditorPage,
    state: AlarmEditUiState,
    viewModel: AlarmEditViewModel,
    context: Context,
    onCaptureReferencePhoto: () -> Unit,
    onPickReferencePhoto: () -> Unit,
    photoReferenceStatus: String,
    requestLocationDismissTarget: () -> Unit,
    locationDismissStatus: String,
    onOpenChainPicker: () -> Unit
) {
    // Snooze - interactive picker
    SettingsSection(editorPage, AlarmEditorSection.SNOOZE) {
        SettingsRow(
            label = stringResource(R.string.alarm_edit_snooze_enabled),
            trailing = {
                Switch(
                    checked = state.snoozeEnabled,
                    onCheckedChange = viewModel::updateSnoozeEnabled,
                    colors = appSwitchColors()
                )
            }
        )
        if (state.snoozeEnabled) {
            var showSnoozeMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.snooze_duration)) {
                Box {
                    SettingsValueButton(
                        label = snoozeLengthShortLabel(state.snoozeDurationMinutes),
                        onClick = { showSnoozeMenu = true }
                    )
                    DropdownMenu(
                        expanded = showSnoozeMenu,
                        onDismissRequest = { showSnoozeMenu = false }
                    ) {
                        SnoozeLength.EDITOR_CHOICES.forEach { mins ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        snoozeLengthLabel(mins),
                                        color = if (mins == state.snoozeDurationMinutes) MaterialTheme.colorScheme.primary else TextPrimary
                                    )
                                },
                                onClick = {
                                    viewModel.updateSnoozeDuration(mins)
                                    showSnoozeMenu = false
                                }
                            )
                        }
                    }
                }
            }

            SettingsRow(
                label = stringResource(R.string.alarm_edit_progressive_snooze),
                trailing = {
                    Switch(
                        checked = state.progressiveSnooze,
                        onCheckedChange = viewModel::updateProgressiveSnooze,
                        colors = appSwitchColors()
                    )
                }
            )
            SettingsHint(
                stringResource(R.string.alarm_edit_progressive_snooze_hint),
                tone = HintTone.Neutral
            )

            var showSnoozeLimitMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_snooze_limit)) {
                Box {
                    SettingsValueButton(
                        label = snoozeLimitLabel(state.maxSnoozeCount),
                        onClick = { showSnoozeLimitMenu = true }
                    )
                    DropdownMenu(
                        expanded = showSnoozeLimitMenu,
                        onDismissRequest = { showSnoozeLimitMenu = false }
                    ) {
                        listOf(0, 1, 2, 3, 5, 10).forEach { limit ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        snoozeLimitLabel(limit),
                                        color = if (limit == state.maxSnoozeCount) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            TextPrimary
                                        }
                                    )
                                },
                                onClick = {
                                    viewModel.updateMaxSnoozeCount(limit)
                                    showSnoozeLimitMenu = false
                                }
                            )
                        }
                    }
                }
            }
            SettingsHint(
                stringResource(R.string.alarm_edit_snooze_limit_hint),
                tone = HintTone.Neutral
            )

            SnoozeCutoffRows(state = state, onCutoffChange = viewModel::updateSnoozeCutoff)
        } else {
            SettingsHint(
                stringResource(R.string.alarm_edit_snooze_off_hint),
                tone = HintTone.Neutral
            )
        }
    }

    // v1.2.0: Anti-Snooze Features
    SettingsSection(editorPage, AlarmEditorSection.ANTI_SNOOZE) {
        SettingsRow(
            label = stringResource(R.string.alarm_edit_flashlight_strobe),
            trailing = {
                Switch(
                    checked = state.flashlightStrobe,
                    onCheckedChange = viewModel::updateFlashlightStrobe,
                    colors = appSwitchColors()
                )
            }
        )
        if (state.flashlightStrobe) {
            SettingsHint(
                stringResource(R.string.alarm_edit_flashlight_warning),
                tone = HintTone.Warning
            )
        }
    }

    // Dismiss Challenge
    SettingsSection(editorPage, AlarmEditorSection.DISMISS_CHALLENGE) {
        val challengeOptions = alarmChallengeOptions()
        var expanded by remember { mutableStateOf(false) }

        SettingsRow(label = stringResource(R.string.alarm_edit_challenge_type)) {
            Box {
                SettingsValueButton(
                    label = challengeOptions.find { it.first == state.challengeType.challengePickerKey() }?.second
                        ?: stringResource(R.string.alarm_edit_none),
                    onClick = { expanded = true }
                )
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    challengeOptions.forEach { (type, label) ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        label,
                                        color = if (type == state.challengeType.challengePickerKey()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            TextPrimary
                                        }
                                    )
                                    ScreenReaderNote(type)
                                }
                            },
                            onClick = {
                                viewModel.updateChallengeType(pickedChallengeType(state.challengeType, type))
                                expanded = false
                            }
                        )
                    }
                }
            }
        }

        if (state.challengeType != "NONE") {
            SettingsHint(
                text = state.challengeType.toAlarmChallengeDescription()
            )
        }

        // Physical-challenge readiness preflight: surface whether the device
        // has the required hardware, runtime permission, and registered
        // reference for the active challenge (and any chained challenges).
        val challengeReadiness = evaluateActiveChallengeReadiness(
            challengeType = state.challengeType,
            challengeChain = state.challengeChain,
            capabilities = deviceChallengeCapabilities(context),
            references = ChallengeReferences(
                nfcTagId = state.nfcTagId,
                barcodeValue = state.barcodeValue,
                photoMatchUri = state.photoMatchUri,
                wifiDismissSsid = state.wifiDismissSsid
            )
        )
        if (challengeReadiness != null) {
            if (challengeReadiness.status == ChallengeReadinessStatus.READY) {
                SettingsHint(
                    stringResource(R.string.alarm_edit_challenge_ready),
                    tone = HintTone.Neutral
                )
            } else {
                SettingsHint(
                    stringResource(challengeReadiness.messageRes),
                    tone = HintTone.Warning
                )
            }
        }

        // Each setting below shows for the main challenge and for a chain step
        // of the same type, which reads the same value and had nowhere to set it.
        val chainTypes = state.challengeChain.toChallengeChainList()
        fun needs(type: String) = state.challengeType == type || type in chainTypes

        // WALK_STEPS: step count config
        if (needs("WALK_STEPS")) {
            var showStepsMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_steps_required)) {
                Box {
                    SettingsValueButton(
                        label = pluralStringResource(
                            R.plurals.alarm_edit_steps,
                            state.walkStepsRequired,
                            state.walkStepsRequired
                        ),
                        onClick = { showStepsMenu = true }
                    )
                    DropdownMenu(
                        expanded = showStepsMenu,
                        onDismissRequest = { showStepsMenu = false }
                    ) {
                        listOf(10, 20, 30, 50, 100).forEach { steps ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        pluralStringResource(R.plurals.alarm_edit_steps, steps, steps),
                                        color = if (steps == state.walkStepsRequired) MaterialTheme.colorScheme.primary else TextPrimary
                                    )
                                },
                                onClick = { viewModel.updateWalkSteps(steps); showStepsMenu = false }
                            )
                        }
                    }
                }
            }
        }

        // SQUAT: squat count config
        if (needs("SQUAT")) {
            var showSquatsMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_squats_required)) {
                Box {
                    SettingsValueButton(
                        label = pluralStringResource(
                            R.plurals.alarm_edit_squats,
                            state.requiredSquats,
                            state.requiredSquats
                        ),
                        onClick = { showSquatsMenu = true }
                    )
                    DropdownMenu(
                        expanded = showSquatsMenu,
                        onDismissRequest = { showSquatsMenu = false }
                    ) {
                        listOf(5, 10, 15, 20, 30, 50).forEach { count ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        pluralStringResource(R.plurals.alarm_edit_squats, count, count),
                                        color = if (count == state.requiredSquats) MaterialTheme.colorScheme.primary else TextPrimary
                                    )
                                },
                                onClick = { viewModel.updateRequiredSquats(count); showSquatsMenu = false }
                            )
                        }
                    }
                }
            }
        }

        // Math is one picker entry; its level is chosen here (#80).
        if (state.challengeType in MATH_CHALLENGE_TYPES) {
            ChallengeChoiceRow(
                label = stringResource(R.string.alarm_edit_math_difficulty),
                options = MATH_CHALLENGE_TYPES,
                selected = state.challengeType,
                optionLabel = { it.mathDifficultyLabel() },
                onPick = viewModel::updateChallengeType
            )
        }

        // #80: sizes for the memory, Simon Says and emoji memory challenges.
        if (needs("MEMORY_PATTERN")) {
            ChallengeChoiceRow(
                label = stringResource(R.string.alarm_edit_memory_grid),
                options = (Alarm.MIN_MEMORY_GRID..Alarm.MAX_MEMORY_GRID).toList(),
                selected = state.memoryGridSize,
                optionLabel = { stringResource(R.string.alarm_edit_grid_size, it) },
                onPick = viewModel::updateMemoryGridSize
            )
            ChallengeChoiceRow(
                label = stringResource(R.string.alarm_edit_memory_tiles),
                options = listOf(3, 4, 5, 6, 8, 10).filter { it <= state.memoryGridSize * state.memoryGridSize },
                selected = state.memoryPatternLength,
                optionLabel = { it.toString() },
                onPick = viewModel::updateMemoryPatternLength
            )
        }
        if (needs("SIMON_SAYS")) {
            ChallengeChoiceRow(
                label = stringResource(R.string.alarm_edit_simon_length),
                options = listOf(0, 3, 5, 7, 9),
                selected = state.simonSequenceLength,
                optionLabel = {
                    if (it == 0) stringResource(R.string.alarm_edit_simon_length_random) else it.toString()
                },
                onPick = viewModel::updateSimonSequenceLength
            )
        }
        if (needs("EMOJI_MEMORY")) {
            ChallengeChoiceRow(
                label = stringResource(R.string.alarm_edit_emoji_pairs),
                options = listOf(4, 6, 8, 10),
                selected = state.emojiPairs,
                optionLabel = { it.toString() },
                onPick = viewModel::updateEmojiPairs
            )
        }

        // NFC_SCAN: the tags to scan, in order. A chain step reads the same list.
        if (needs("NFC_SCAN")) {
            NfcTagListEditor(state = state, viewModel = viewModel)
        }

        // BARCODE_SCAN: barcode value field
        if (needs("BARCODE_SCAN")) {
            OutlinedTextField(
                value = state.barcodeValue,
                onValueChange = viewModel::updateBarcodeValue,
                label = { Text(stringResource(R.string.alarm_edit_barcode_value), color = TextMuted) },
                colors = appOutlinedTextFieldColors(),
                shape = AppInputShape,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                singleLine = true,
                keyboardOptions = ExactTextKeyboard
            )
            BarcodeRegisterButton(onCodeRead = viewModel::updateBarcodeValue)
            SavedReferenceControls(SavedReferenceType.BARCODE, listOf(state.barcodeValue to ""), viewModel)
            if (state.barcodeValue.isBlank()) {
                SettingsHint(
                    stringResource(R.string.alarm_edit_barcode_missing),
                    tone = HintTone.Warning
                )
            }
            // #69: a QR code holding a web address can open it once the alarm is dismissed.
            SettingsRow(
                label = stringResource(R.string.alarm_edit_barcode_open_link),
                trailing = {
                    Switch(
                        checked = state.barcodeOpenLink && state.canOpenBarcodeLink,
                        onCheckedChange = viewModel::updateBarcodeOpenLink,
                        enabled = state.canOpenBarcodeLink,
                        colors = appSwitchColors()
                    )
                }
            )
            SettingsHint(
                stringResource(R.string.alarm_edit_barcode_open_link_hint),
                tone = HintTone.Neutral
            )
        }

        // WIFI_CONNECT: surface SSID field in context
        if (needs("WIFI_CONNECT")) {
            OutlinedTextField(
                value = state.wifiDismissSsid,
                onValueChange = viewModel::updateWifiDismissSsid,
                label = { Text(stringResource(R.string.alarm_edit_wifi_name), color = TextMuted) },
                colors = appOutlinedTextFieldColors(),
                shape = AppInputShape,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                singleLine = true,
                keyboardOptions = ExactTextKeyboard
            )
            SavedReferenceControls(SavedReferenceType.WIFI, listOf(state.wifiDismissSsid to ""), viewModel)
            if (state.wifiDismissSsid.isBlank()) {
                SettingsHint(
                    stringResource(R.string.alarm_edit_wifi_missing),
                    tone = HintTone.Warning
                )
            }
        }

        // PHOTO_MATCH: reference photo URI field
        if (needs("PHOTO_MATCH")) {
            SettingsRow(label = stringResource(R.string.alarm_edit_reference_photo))
            // FlowRow so the gallery button drops to its own line on a
            // narrow screen or a large font instead of cutting either label.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCaptureReferencePhoto,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (state.photoMatchUri.isBlank()) R.string.alarm_edit_capture else R.string.alarm_edit_replace
                        )
                    )
                }
                OutlinedButton(
                    onClick = onPickReferencePhoto,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.alarm_edit_photo_from_gallery))
                }
            }
            SavedReferenceControls(SavedReferenceType.PHOTO, listOf(state.photoMatchUri to ""), viewModel)
            // The last capture or pick result stands in for the standing hint, so a fresh
            // save doesn't show "saved" twice. Anything but a save (a failed replace, the
            // camera permission) is a warning even when the alarm keeps its photo.
            val photoSavedMessage = stringResource(R.string.alarm_edit_photo_saved)
            val photoHintIsCalm = state.photoMatchUri.isNotBlank() &&
                (photoReferenceStatus.isBlank() || photoReferenceStatus == photoSavedMessage)
            SettingsHint(
                when {
                    photoReferenceStatus.isNotBlank() -> photoReferenceStatus
                    state.photoMatchUri.isBlank() -> stringResource(R.string.alarm_edit_capture_photo_hint)
                    else -> stringResource(R.string.alarm_edit_photo_saved_for_alarm)
                },
                tone = if (photoHintIsCalm) HintTone.Neutral else HintTone.Warning
            )
        }

        val surpriseTypes = SurpriseTargets.TYPES.filter { needs(it.challengeType) }
        if (surpriseTypes.isNotEmpty()) {
            SurpriseTargetControls(types = surpriseTypes, state = state, viewModel = viewModel)
        }

        if (needs("NFC_SCAN") || needs("BARCODE_SCAN") || needs("WIFI_CONNECT") || needs("PHOTO_MATCH")) {
            SettingsRow(
                label = stringResource(R.string.alarm_edit_place_exit),
                trailing = {
                    Switch(
                        checked = state.placeChallengeExitEnabled,
                        onCheckedChange = viewModel::updatePlaceChallengeExit,
                        colors = appSwitchColors()
                    )
                }
            )
            SettingsHint(stringResource(R.string.alarm_edit_place_exit_hint), tone = HintTone.Neutral)
        }

        // A chain replaces the single challenge above, so it lives in the
        // same card instead of a section of its own.
        HorizontalDivider(color = TextMuted.copy(alpha = 0.16f))
        val chainItems = state.challengeChain.toChallengeChainList()
        SettingsRow(
            label = stringResource(R.string.alarm_edit_challenge_chain),
            trailing = {
                SettingsValueButton(
                    label = if (chainItems.isEmpty()) {
                        stringResource(R.string.alarm_edit_choose)
                    } else {
                        pluralStringResource(R.plurals.alarm_edit_challenges, chainItems.size, chainItems.size)
                    },
                    onClick = onOpenChainPicker
                )
            }
        )
        if (chainItems.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                chainItems.forEachIndexed { index, challenge ->
                    AppStatusChip(
                        label = "${index + 1}. ${challenge.toAlarmChallengeSummary()}",
                        color = SnoozeYellow
                    )
                }
            }
        }
        OutlinedTextField(
            value = state.challengeChain,
            onValueChange = viewModel::updateChallengeChain,
            label = { Text(stringResource(R.string.alarm_edit_chain_override), color = TextMuted) },
            placeholder = { Text(stringResource(R.string.alarm_edit_chain_placeholder), color = TextMuted) },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            singleLine = true,
            keyboardOptions = ExactTextKeyboard
        )
        SettingsHint(
            stringResource(R.string.alarm_edit_chain_hint),
            tone = HintTone.Neutral
        )
        if (chainItems.isNotEmpty()) {
            val missingRefs = buildList {
                if ("NFC_SCAN" in chainItems && !NfcTagList.hasTags(state.nfcTagId)) add(stringResource(R.string.alarm_edit_nfc_id))
                if ("BARCODE_SCAN" in chainItems && state.barcodeValue.isBlank()) add(stringResource(R.string.alarm_edit_barcode_value_short))
                if ("PHOTO_MATCH" in chainItems && state.photoMatchUri.isBlank()) add(stringResource(R.string.alarm_edit_reference_photo_lower))
                if ("WIFI_CONNECT" in chainItems && state.wifiDismissSsid.isBlank()) add(stringResource(R.string.alarm_edit_wifi_ssid))
            }
            if (missingRefs.isNotEmpty()) {
                SettingsHint(
                    stringResource(R.string.alarm_edit_missing_references, missingRefs.joinToString(", ")),
                    tone = HintTone.Warning
                )
            }
        }
        if (state.challengeType != "NONE" || chainItems.isNotEmpty()) {
            var showRepeatMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_challenge_repeat)) {
                Box {
                    SettingsValueButton(
                        label = challengeRepeatLabel(state.challengeRepeatCount),
                        onClick = { showRepeatMenu = true }
                    )
                    DropdownMenu(
                        expanded = showRepeatMenu,
                        onDismissRequest = { showRepeatMenu = false }
                    ) {
                        (1..Alarm.MAX_CHALLENGE_REPEAT_COUNT).forEach { count ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        challengeRepeatLabel(count),
                                        color = if (count == state.challengeRepeatCount) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            TextPrimary
                                        }
                                    )
                                },
                                onClick = {
                                    viewModel.updateChallengeRepeatCount(count)
                                    showRepeatMenu = false
                                }
                            )
                        }
                    }
                }
            }
            SettingsHint(
                stringResource(R.string.alarm_edit_challenge_repeat_hint),
                tone = HintTone.Neutral
            )
        }
    }

    SettingsSection(editorPage, AlarmEditorSection.LOCATION) {
        val hasLocationTarget = LocationDismissPolicy.hasTarget(
            state.locationDismissLat,
            state.locationDismissLng
        )
        SettingsRow(
            label = stringResource(R.string.alarm_edit_require_leaving),
            trailing = {
                Switch(
                    checked = state.locationDismissEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.updateLocationDismiss(enabled)
                        if (enabled && !hasLocationTarget) requestLocationDismissTarget()
                    },
                    colors = appSwitchColors()
                )
            }
        )
        if (state.locationDismissEnabled) {
            var showRadiusMenu by remember { mutableStateOf(false) }
            SettingsRow(label = stringResource(R.string.alarm_edit_saved_place)) {
                SettingsValueButton(
                    label = if (hasLocationTarget) {
                        formatLocationDismissTarget(
                            state.locationDismissLat,
                            state.locationDismissLng
                        )
                    } else {
                        stringResource(R.string.alarm_edit_not_saved)
                    },
                    onClick = requestLocationDismissTarget
                )
            }
            SettingsRow(label = stringResource(R.string.alarm_edit_unlock_radius)) {
                Box {
                    SettingsValueButton(
                        label = DistanceText.short(state.locationDismissRadius),
                        onClick = { showRadiusMenu = true }
                    )
                    DropdownMenu(
                        expanded = showRadiusMenu,
                        onDismissRequest = { showRadiusMenu = false }
                    ) {
                        listOf(50, 100, 150, 250, 500, 1_000).forEach { radius ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        DistanceText.wide(radius),
                                        color = if (radius == state.locationDismissRadius) MaterialTheme.colorScheme.primary else TextPrimary
                                    )
                                },
                                onClick = {
                                    viewModel.updateLocationDismissRadius(radius)
                                    showRadiusMenu = false
                                }
                            )
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = requestLocationDismissTarget,
                shape = AppButtonShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(
                        if (hasLocationTarget) R.string.alarm_edit_update_saved_place else R.string.alarm_edit_save_current_place
                    )
                )
            }
            SettingsHint(
                text = if (hasLocationTarget) {
                    stringResource(R.string.alarm_edit_location_radius_hint, DistanceText.short(state.locationDismissRadius))
                } else {
                    stringResource(R.string.alarm_edit_location_save_first)
                },
                tone = if (hasLocationTarget) HintTone.Neutral else HintTone.Warning
            )
            if (locationDismissStatus.isNotBlank()) {
                SettingsHint(
                    locationDismissStatus,
                    tone = if (hasLocationTarget) HintTone.Neutral else HintTone.Warning
                )
            }
        } else {
            SettingsHint(
                stringResource(R.string.alarm_edit_location_optional_hint),
                tone = HintTone.Neutral
            )
        }
    }

}

/** "No snoozing after 7:30": off, or a clock time picked here. */
@Composable
private fun SnoozeCutoffRows(state: AlarmEditUiState, onCutoffChange: (Int) -> Unit) {
    val cutoff = state.snoozeCutoffMinute
    val hasCutoff = cutoff != Alarm.NO_SNOOZE_CUTOFF
    val alarmMinute = state.hour * 60 + state.minute
    var showPicker by remember { mutableStateOf(false) }
    SettingsRow(
        label = stringResource(R.string.alarm_edit_snooze_cutoff),
        trailing = {
            Switch(
                checked = hasCutoff,
                onCheckedChange = { on ->
                    onCutoffChange(
                        if (on) (alarmMinute + DEFAULT_SNOOZE_CUTOFF_LEAD_MINUTES) % 1_440 else Alarm.NO_SNOOZE_CUTOFF
                    )
                },
                colors = appSwitchColors()
            )
        }
    )
    if (!hasCutoff) return
    val cutoffText = AlarmTimeFormatter.format(cutoff / 60, cutoff % 60, state.is24HourFormat)
    SettingsRow(label = stringResource(R.string.alarm_edit_snooze_cutoff_time)) {
        SettingsValueButton(label = cutoffText, onClick = { showPicker = true })
    }
    SettingsHint(
        stringResource(R.string.alarm_edit_snooze_cutoff_hint),
        tone = HintTone.Neutral
    )
    if (cutoff < alarmMinute && state.solarOffsetMinutes == 0) {
        SettingsHint(
            stringResource(R.string.alarm_edit_snooze_cutoff_next_day, cutoffText),
            tone = HintTone.Warning
        )
    }
    if (showPicker) {
        AppTimePickerDialog(
            title = stringResource(R.string.alarm_edit_snooze_cutoff_time),
            hour = cutoff / 60,
            minute = cutoff % 60,
            is24Hour = state.is24HourFormat,
            onPick = { hour, minute ->
                onCutoffChange(hour * 60 + minute)
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}

private const val DEFAULT_SNOOZE_CUTOFF_LEAD_MINUTES = 30

/**
 * Label for the per-alarm snooze cap. 0 is stored as "no limit".
 */
@Composable
private fun snoozeLimitLabel(limit: Int): String =
    if (limit <= 0) {
        stringResource(R.string.alarm_edit_snooze_limit_unlimited)
    } else {
        pluralStringResource(R.plurals.alarm_edit_snooze_limit_value, limit, limit)
    }

/**
 * Label for how many times the challenge or chain runs. 1 is the plain,
 * unrepeated case.
 */
@Composable
private fun challengeRepeatLabel(count: Int): String =
    if (count <= 1) {
        stringResource(R.string.alarm_edit_challenge_repeat_once)
    } else {
        pluralStringResource(R.plurals.alarm_edit_challenge_repeat_times, count, count)
    }

/**
 * The alarm's NFC tags in the order they have to be scanned. Tags come in by
 * scanning or by typing the id another app shows; the optional name is what
 * the ringing screen shows for that tag. Removing one acts at once and offers
 * Undo for a few seconds.
 */
@Composable
private fun NfcTagListEditor(
    state: AlarmEditUiState,
    viewModel: AlarmEditViewModel
) {
    val tags = remember(state.nfcTagId) { NfcTagList.parse(state.nfcTagId) }
    var typedId by rememberSaveable { mutableStateOf("") }
    var typedName by rememberSaveable { mutableStateOf("") }
    var removed by remember { mutableStateOf<Pair<Int, NfcTag>?>(null) }
    val full = tags.size >= NfcTagList.MAX_TAGS

    LaunchedEffect(removed) {
        if (removed != null) {
            delay(NFC_TAG_UNDO_MILLIS)
            removed = null
        }
    }

    SettingsRow(label = stringResource(R.string.alarm_edit_nfc_tags))
    tags.forEachIndexed { index, tag ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (tag.name.isBlank()) {
                        stringResource(R.string.alarm_edit_nfc_tag_number, index + 1)
                    } else {
                        stringResource(R.string.alarm_edit_nfc_tag_numbered_name, index + 1, tag.name)
                    },
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = NfcTagIds.display(tag.id),
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tags.size > 1) {
                IconButton(onClick = { viewModel.moveNfcTag(index, index - 1) }, enabled = index > 0) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.alarm_edit_move_up))
                }
                IconButton(onClick = { viewModel.moveNfcTag(index, index + 1) }, enabled = index < tags.lastIndex) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.alarm_edit_move_down))
                }
            }
            IconButton(
                onClick = { viewModel.removeNfcTag(index)?.let { removed = index to it } }
            ) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.alarm_edit_nfc_remove_tag))
            }
        }
    }
    removed?.let { (index, tag) ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(
                    R.string.alarm_edit_nfc_tag_removed,
                    tag.name.ifBlank { NfcTagIds.display(tag.id) }
                ),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
            AppTextButton(
                onClick = {
                    viewModel.restoreNfcTag(index, tag)
                    removed = null
                },
                enabled = !full
            ) {
                Text(stringResource(R.string.common_undo))
            }
        }
    }
    when {
        tags.isEmpty() -> SettingsHint(stringResource(R.string.alarm_edit_nfc_missing), tone = HintTone.Warning)
        tags.size > 1 -> SettingsHint(stringResource(R.string.alarm_edit_nfc_order_hint), tone = HintTone.Neutral)
    }
    SavedReferenceControls(
        type = SavedReferenceType.NFC,
        current = tags.map { it.id to it.name },
        viewModel = viewModel,
        canPick = !full
    )

    if (full) {
        SettingsHint(stringResource(R.string.alarm_edit_nfc_list_full, NfcTagList.MAX_TAGS), tone = HintTone.Neutral)
        return
    }
    OutlinedTextField(
        value = typedName,
        onValueChange = { typedName = it.take(NfcTagList.MAX_NAME_CHARS) },
        label = { Text(stringResource(R.string.alarm_edit_nfc_tag_name), color = TextMuted) },
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        singleLine = true
    )
    NfcTagScanButton(
        onTagRead = { id ->
            if (viewModel.addNfcTag(id, typedName)) typedName = ""
        }
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = typedId,
            onValueChange = { typedId = it.take(NfcTagIds.MAX_ID_CHARS * 2) },
            label = { Text(stringResource(R.string.alarm_edit_nfc_id), color = TextMuted) },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            singleLine = true,
            keyboardOptions = ExactTextKeyboard
        )
        Spacer(Modifier.width(8.dp))
        AppTextButton(
            onClick = {
                if (viewModel.addNfcTag(typedId, typedName)) {
                    typedId = ""
                    typedName = ""
                }
            },
            enabled = NfcTagIds.looksLikeTagId(typedId)
        ) {
            Text(stringResource(R.string.alarm_edit_add))
        }
    }
    if (typedId.isNotBlank() && !NfcTagIds.looksLikeTagId(typedId)) {
        SettingsHint(stringResource(R.string.alarm_edit_nfc_id_format_hint), tone = HintTone.Warning)
    }
}

private const val NFC_TAG_UNDO_MILLIS = 6_000L

/** "Surprise me": each ring asks for one of the saved targets, and this lists which. */
@Composable
private fun SurpriseTargetControls(
    types: List<SavedReferenceType>,
    state: AlarmEditUiState,
    viewModel: AlarmEditViewModel
) {
    val saved by viewModel.savedReferences.collectAsStateWithLifecycle()
    val names = types.flatMap { type ->
        SurpriseTargets.choices(saved, type).mapIndexed { index, entry -> savedReferenceTitle(entry, index) }
    }
    SettingsRow(
        label = stringResource(R.string.alarm_edit_surprise),
        trailing = {
            Switch(
                checked = state.randomSavedTarget,
                onCheckedChange = viewModel::updateRandomSavedTarget,
                enabled = names.isNotEmpty() || state.randomSavedTarget,
                colors = appSwitchColors()
            )
        }
    )
    val locale = LocalConfiguration.current.locales[0]
    SettingsHint(
        if (names.isEmpty()) {
            stringResource(R.string.alarm_edit_surprise_needs_two)
        } else {
            stringResource(
                R.string.alarm_edit_surprise_hint,
                android.icu.text.ListFormatter.getInstance(locale).format(names)
            )
        },
        tone = HintTone.Neutral
    )
}

/**
 * Pick saved fills this alarm's field from the list kept in Settings (a tag
 * joins the end of the scan order). Save keeps what [current] holds, as
 * value and name pairs, for other alarms, and goes away once it's saved.
 */
@Composable
private fun SavedReferenceControls(
    type: SavedReferenceType,
    current: List<Pair<String, String>>,
    viewModel: AlarmEditViewModel,
    canPick: Boolean = true
) {
    val context = LocalContext.current
    val saved by viewModel.savedReferences.collectAsStateWithLifecycle()
    val ofType = SavedReferences.ofType(saved, type)
    // A tag already on this alarm isn't offered again; for the other kinds
    // picking replaces the field, so every entry stays on offer.
    val pickable = if (type == SavedReferenceType.NFC) {
        ofType.filterNot { entry -> current.any { SavedReferences.cleanValue(type, it.first) == entry.value } }
    } else {
        ofType
    }
    // A saved photo is a copy with a path of its own, so the list never
    // shows this alarm's photo as saved. Tapping Save hides it until the
    // field changes instead.
    var justSaved by remember(current) { mutableStateOf(false) }
    val unsaved = if (justSaved) {
        emptyList()
    } else {
        current.filter { (value, _) ->
            SavedReferences.cleanValue(type, value).isNotEmpty() && !SavedReferences.contains(saved, type, value)
        }
    }
    if ((pickable.isEmpty() || !canPick) && unsaved.isEmpty()) return
    var showMenu by remember { mutableStateOf(false) }
    val savedMessage = stringResource(R.string.saved_references_saved_from_alarm)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (pickable.isNotEmpty() && canPick) {
            Box {
                OutlinedButton(
                    onClick = { showMenu = true },
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.saved_references_pick))
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    pickable.forEachIndexed { index, entry ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(savedReferenceTitle(entry, index), color = TextPrimary)
                                    if (entry.name.isNotBlank() && type != SavedReferenceType.PHOTO) {
                                        Text(
                                            savedReferenceValueLabel(entry),
                                            color = TextMuted,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            },
                            onClick = {
                                showMenu = false
                                viewModel.applySavedReference(entry)
                            }
                        )
                    }
                }
            }
        }
        if (unsaved.isNotEmpty()) {
            AppTextButton(
                onClick = {
                    unsaved.forEach { (value, name) -> viewModel.saveReferenceForReuse(type, value, name) }
                    justSaved = true
                    Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
                }
            ) {
                Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(
                        if (unsaved.size > 1) R.string.saved_references_save_all else R.string.saved_references_save
                    )
                )
            }
        }
    }
}

/**
 * Registers the barcode challenge's code by scanning it. The typed field above
 * stays for codes the camera won't read.
 */
@Composable
internal fun BarcodeRegisterButton(onCodeRead: (String) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun cameraAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    var showScanner by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var openSettingsInstead by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            problem = null
            showScanner = true
        } else {
            problem = R.string.alarm_edit_barcode_camera_denied
            openSettingsInstead = permissionDialogBlocked(activity, Manifest.permission.CAMERA)
        }
    }
    // Back from the app's settings page with the camera turned on there.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && openSettingsInstead && cameraAllowed()) {
                openSettingsInstead = false
                problem = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    OutlinedButton(
        onClick = {
            when {
                cameraAllowed() -> {
                    problem = null
                    showScanner = true
                }
                openSettingsInstead -> openAppSettings(context)
                else -> permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        },
        shape = AppButtonShape,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(
                if (openSettingsInstead) R.string.permission_open_app_settings else R.string.alarm_edit_barcode_scan_to_register
            )
        )
    }
    problem?.let { SettingsHint(stringResource(it), tone = HintTone.Warning) }
    if (showScanner) {
        AlertDialog(
            onDismissRequest = { showScanner = false },
            title = { Text(stringResource(R.string.alarm_edit_barcode_scan_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(R.string.alarm_edit_barcode_scan_hint),
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    BarcodeCameraView(
                        onCodeRead = { code ->
                            // Two codes in one frame both arrive before the
                            // dialog closes, and the first one read is kept.
                            if (showScanner) {
                                onCodeRead(code)
                                showScanner = false
                            }
                        },
                        onCameraError = {
                            showScanner = false
                            problem = R.string.alarm_edit_barcode_camera_failed
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
            },
            confirmButton = {
                AppTextButton(onClick = { showScanner = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

// A labelled row whose value opens a short menu of choices, like the steps and
// squats rows above.
@Composable
private fun <T> ChallengeChoiceRow(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onPick: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    SettingsRow(label = label) {
        Box {
            SettingsValueButton(
                label = optionLabel(selected),
                onClick = { expanded = true }
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                optionLabel(option),
                                color = if (option == selected) MaterialTheme.colorScheme.primary else TextPrimary
                            )
                        },
                        onClick = {
                            onPick(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
