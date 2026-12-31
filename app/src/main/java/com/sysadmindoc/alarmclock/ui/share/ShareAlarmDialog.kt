package com.sysadmindoc.alarmclock.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.backup.BackupManager
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary

/** What [AlarmShareCodec.withoutPrivateDetails] would take out of this alarm. Empty when there's nothing. */
internal fun Alarm.privateDetailLabelRes(): List<Int> = buildList {
    val sounds = listOf(ringtoneUri, firingBackgroundImageUri) + ringtonePool.split(",")
    if (sounds.any { !BackupManager.isPortableMediaUri(it) }) add(R.string.share_risk_custom_sound)
    if (internetRadioUrl.isNotBlank()) add(R.string.share_risk_radio)
    if (guardianEnabled || guardianPhone.isNotBlank()) add(R.string.share_risk_guardian)
    if (nfcTagId.isNotBlank()) add(R.string.share_risk_nfc)
    if (barcodeValue.isNotBlank()) add(R.string.share_risk_barcode)
    if (photoMatchUri.isNotBlank()) add(R.string.share_risk_photo)
    if (wifiDismissSsid.isNotBlank()) add(R.string.share_risk_wifi)
    if (hasDismissLocation()) add(R.string.share_risk_location)
    if (SkipPlacePolicy.hasPlace(this@privateDetailLabelRes)) add(R.string.share_risk_skip_place)
    if (morningRoutine.isNotBlank()) add(R.string.share_risk_morning_routine)
    if (dismissActionPayload.isNotBlank()) add(R.string.share_risk_dismiss_action)
}

/** The saved place, also when dismissing there is switched off: the link carries it either way. */
internal fun Alarm.hasDismissLocation(): Boolean =
    locationDismissEnabled || locationDismissLat != 0.0 || locationDismissLng != 0.0

/** Shown for an alarm with private details in it. [onShare] gets the alarm to put in the link. */
@Composable
internal fun ShareAlarmDialog(
    alarm: Alarm,
    onShare: (Alarm) -> Unit,
    onDismiss: () -> Unit
) {
    var include by rememberSaveable(alarm.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alarmlist_share_alarm)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(
                        if (include) R.string.share_private_included else R.string.share_private_left_out
                    ),
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
                alarm.privateDetailLabelRes().forEach { label ->
                    Text(
                        text = stringResource(R.string.settings_list_item, stringResource(label)),
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = include, role = Role.Switch, onValueChange = { include = it }),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Switch(checked = include, onCheckedChange = null, colors = appSwitchColors())
                    Text(
                        text = stringResource(R.string.share_private_include),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            AppTextButton(
                onClick = { onShare(if (include) alarm else AlarmShareCodec.withoutPrivateDetails(alarm)) }
            ) {
                Text(stringResource(R.string.alarm_list_share), color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = TextSecondary)
            }
        }
    )
}
