@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.ui.alarmedit.toAlarmChallengeSummary
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.components.AppFeedbackCard
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceLight
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.service.BundledAlarmTones
import com.sysadmindoc.alarmclock.ui.alarmlist.repeatLabel
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

@Composable
fun SharedAlarmImportScreen(
    alarm: Alarm,
    is24Hour: Boolean,
    onCancel: () -> Unit,
    onSaved: (Long) -> Unit,
    viewModel: SharedAlarmImportViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val riskyFields = remember(alarm) { alarm.sharedImportRiskLabelRes() }
    var stripRiskyFields by remember(alarm) { mutableStateOf(riskyFields.isNotEmpty()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.share_import_discard_shared_alarm),
                    tint = TextPrimary
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.share_import_review_shared_alarm),
                    color = TextPrimary,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = stringResource(R.string.share_import_saved_imports_stay_off_until),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        AppSurfaceCard {
            Text(
                text = alarm.label.ifBlank { stringResource(R.string.share_default_alarm_label) },
                color = TextPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            SharedImportDetailRow(
                label = stringResource(R.string.share_import_time),
                value = alarm.formatSharedImportTime(is24Hour)
            )
            SharedImportDetailRow(
                label = stringResource(R.string.share_import_repeat),
                value = alarm.repeatLabel(LocalContext.current)
            )
            SharedImportDetailRow(label = stringResource(R.string.share_import_challenge), value = alarm.challengeSummary())
            SharedImportDetailRow(label = stringResource(R.string.alarm_edit_sound), value = alarm.soundSummary())
            SharedImportDetailRow(
                label = stringResource(R.string.share_import_status),
                value = stringResource(R.string.share_import_saved_off)
            )
        }

        AppSurfaceCard(highlighted = riskyFields.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.share_import_private_references),
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                AppStatusChip(
                    label = if (riskyFields.isEmpty()) stringResource(R.string.share_clean) else stringResource(R.string.share_review),
                    icon = if (riskyFields.isEmpty()) Icons.Default.CheckCircle else Icons.Default.Security,
                    color = if (riskyFields.isEmpty()) DismissGreen else SnoozeYellow
                )
            }
            if (riskyFields.isEmpty()) {
                Text(
                    text = stringResource(R.string.share_import_no_contact_location_wi_fi),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    riskyFields.forEach { labelRes ->
                        AppStatusChip(
                            label = stringResource(labelRes),
                            color = SnoozeYellow
                        )
                    }
                }
                PrivateReferenceToggle(
                    checked = stripRiskyFields,
                    onCheckedChange = { stripRiskyFields = it }
                )
                Text(
                    text = stringResource(R.string.share_import_sanitizing_keeps_wake_time_repeat),
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        uiState.error?.let { error ->
            AppFeedbackCard(
                title = stringResource(R.string.share_import_import_could_not_saved),
                message = error,
                icon = Icons.Default.Warning,
                color = AccentRed
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f),
                enabled = !uiState.isSaving,
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.share_import_discard))
            }
            Button(
                onClick = {
                    viewModel.saveDraft(
                        alarm = alarm,
                        stripRiskyFields = stripRiskyFields,
                        onSaved = onSaved
                    )
                },
                modifier = Modifier.weight(1f),
                enabled = !uiState.isSaving,
                shape = AppButtonShape
            ) {
                if (uiState.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.share_import_saving))
                } else {
                    Text(stringResource(R.string.share_import_save_without_enabling))
                }
            }
        }

        Spacer(modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun PrivateReferenceToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            ),
        shape = RoundedCornerShape(10.dp),
        color = if (checked) {
            DismissGreen.copy(alpha = 0.10f)
        } else {
            SurfaceLight.copy(alpha = 0.58f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) DismissGreen.copy(alpha = 0.28f) else BorderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = DismissGreen,
                    uncheckedColor = TextMuted,
                    checkmarkColor = SurfaceDark
                )
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(
                        color = DismissGreen.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = DismissGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(R.string.share_import_strip_private_references),
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = stringResource(
                        if (checked) {
                            R.string.share_import_strip_recommended
                        } else {
                            R.string.share_import_keep_only_trusted
                        }
                    ),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun SharedImportDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = TextMuted,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(0.34f)
        )
        Text(
            text = value,
            color = TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(0.66f)
        )
    }
}

private fun Alarm.formatSharedImportTime(is24Hour: Boolean): String =
    AlarmTimeFormatter.format(hour, minute, is24Hour)

@Composable
private fun Alarm.challengeSummary(): String {
    return when {
        challengeChain.isNotBlank() -> challengeChain
            .split(",")
            .mapNotNull { it.trim().takeIf(String::isNotBlank)?.toAlarmChallengeSummary() }
            .joinToString(" + ")
        challengeType.isNotBlank() && challengeType != "NONE" -> challengeType.toAlarmChallengeSummary()
        else -> stringResource(R.string.share_challenge_none)
    }
}

@Composable
private fun Alarm.soundSummary(): String {
    return when {
        ringtonePool.isNotBlank() -> stringResource(R.string.share_sound_pool)
        internetRadioUrl.isNotBlank() -> stringResource(R.string.share_sound_radio)
        spotifyUri.isNotBlank() -> stringResource(R.string.share_sound_spotify)
        ringtoneUri == "silent" -> stringResource(R.string.share_sound_silent)
        BundledAlarmTones.isBuiltIn(LocalContext.current.packageName, ringtoneUri) -> stringResource(R.string.share_sound_built_in)
        ringtoneUri.isNotBlank() -> stringResource(R.string.share_sound_custom)
        else -> stringResource(R.string.share_sound_default)
    }
}

/** The private references a shared alarm carries, as string resource ids. */
internal fun Alarm.sharedImportRiskLabelRes(): List<Int> = buildList {
    // A tone that ships in the app plays the same on the phone that imports the alarm.
    val customTone = ringtoneUri.isNotBlank() && BundledAlarmTones.find(ringtoneUri) == null
    if (customTone || ringtonePool.isNotBlank()) add(R.string.share_risk_custom_sound)
    if (spotifyUri.isNotBlank()) add(R.string.share_risk_spotify)
    if (internetRadioUrl.isNotBlank()) add(R.string.share_risk_radio)
    if (guardianEnabled || guardianPhone.isNotBlank()) add(R.string.share_risk_guardian)
    if (hueEnabled) add(R.string.share_risk_hue)
    if (nfcTagId.isNotBlank()) add(R.string.share_risk_nfc)
    if (barcodeValue.isNotBlank()) add(R.string.share_risk_barcode)
    if (photoMatchUri.isNotBlank()) add(R.string.share_risk_photo)
    if (wifiDismissSsid.isNotBlank()) add(R.string.share_risk_wifi)
    if (hasDismissLocation()) add(R.string.share_risk_location)
    if (SkipPlacePolicy.hasPlace(this@sharedImportRiskLabelRes)) add(R.string.share_risk_skip_place)
    if (morningRoutine.isNotBlank()) add(R.string.share_risk_morning_routine)
    if (dismissActionPayload.isNotBlank()) add(R.string.share_risk_dismiss_action)
    if (challengeType.uppercase(Locale.US) in referenceBackedChallenges) {
        add(R.string.share_risk_reference_challenge)
    }
    if (challengeChain.split(",").any { it.trim().uppercase(Locale.US) in referenceBackedChallenges }) {
        add(R.string.share_risk_challenge_chain)
    }
}

private val referenceBackedChallenges = setOf(
    "NFC_SCAN",
    "BARCODE_SCAN",
    "PHOTO_MATCH",
    "WIFI_CONNECT"
)
