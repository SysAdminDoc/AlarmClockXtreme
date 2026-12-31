package com.sysadmindoc.alarmclock.ui.alarmedit

import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.util.LocationHelper
import com.sysadmindoc.alarmclock.util.PlaceFixes

enum class SkipPlaceSaving { IDLE, LOOKING, SAVED, FAILED }

/** "Don't ring at a place": the switch, the place, how far it reaches, and what the check still needs. */
@Composable
internal fun SkipPlaceControls(state: AlarmEditUiState, viewModel: AlarmEditViewModel) {
    val context = LocalContext.current
    val saving by viewModel.skipPlaceSaving.collectAsStateWithLifecycle()
    var precise by remember { mutableStateOf(LocationHelper.hasFineLocationPermission(context)) }
    var always by remember { mutableStateOf(PlaceFixes.hasBackgroundPermission(context)) }
    val hasPlace = LocationDismissPolicy.hasTarget(state.skipPlaceLat, state.skipPlaceLng)
    fun readGrants() {
        precise = LocationHelper.hasFineLocationPermission(context)
        always = PlaceFixes.hasBackgroundPermission(context)
    }
    // Android 12 and later can ignore a request for the precise location alone.
    val askPrecise = rememberPermissionRequest(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        onAllowedInSettings = ::readGrants
    ) { readGrants() }
    val savePlace = { if (precise) viewModel.saveSkipPlaceHere() else askPrecise() }

    SettingsRow(
        label = stringResource(R.string.skip_place_switch),
        trailing = {
            Switch(
                checked = state.skipPlaceEnabled,
                onCheckedChange = viewModel::updateSkipPlace,
                colors = appSwitchColors()
            )
        }
    )
    if (!state.skipPlaceEnabled) return

    if (hasPlace) {
        SettingsRow(label = stringResource(R.string.alarm_edit_saved_place)) {
            Text(
                text = formatLocationDismissTarget(state.skipPlaceLat, state.skipPlaceLng),
                color = TextPrimary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
    SettingsRow(label = stringResource(R.string.skip_place_within)) {
        var showMenu by remember { mutableStateOf(false) }
        Box {
            SettingsValueButton(
                label = stringResource(R.string.alarm_edit_meters_short, state.skipPlaceRadius),
                onClick = { showMenu = true }
            )
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                SkipPlacePolicy.RADIUS_CHOICES.forEach { meters ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                pluralStringResource(R.plurals.alarm_edit_meters, meters, meters),
                                color = if (meters == state.skipPlaceRadius) MaterialTheme.colorScheme.primary else TextPrimary
                            )
                        },
                        onClick = {
                            viewModel.updateSkipPlaceRadius(meters)
                            showMenu = false
                        }
                    )
                }
            }
        }
    }
    OutlinedButton(
        onClick = { savePlace() },
        enabled = saving != SkipPlaceSaving.LOOKING,
        shape = AppButtonShape,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            stringResource(
                if (hasPlace) R.string.alarm_edit_update_saved_place else R.string.alarm_edit_save_current_place
            ),
            modifier = Modifier.padding(start = 8.dp)
        )
    }
    when (saving) {
        SkipPlaceSaving.LOOKING -> SettingsHint(stringResource(R.string.skip_place_looking), tone = HintTone.Neutral)
        SkipPlaceSaving.SAVED -> SettingsHint(stringResource(R.string.skip_place_saved), tone = HintTone.Neutral)
        SkipPlaceSaving.FAILED -> SettingsHint(stringResource(R.string.skip_place_failed), tone = HintTone.Warning)
        SkipPlaceSaving.IDLE -> Unit
    }
    when {
        !precise -> {
            SettingsHint(stringResource(R.string.skip_place_needs_precise), tone = HintTone.Warning)
            AppTextButton(onClick = { askPrecise() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.skip_place_allow_precise))
            }
        }
        !hasPlace -> SettingsHint(stringResource(R.string.skip_place_none), tone = HintTone.Warning)
        !always && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> AllTheTimeAccess(::readGrants)
        else -> {
            val minutes = (SkipPlacePolicy.leadMillis(
                hueEnabled = state.hueEnabled,
                huePreWakeMinutes = state.huePreWakeMinutes,
                smartAlarmEnabled = state.smartAlarmEnabled,
                smartAlarmWindowMinutes = state.smartAlarmWindowMinutes
            ) / 60_000L).toInt()
            SettingsHint(
                pluralStringResource(R.plurals.skip_place_hint, minutes, minutes),
                tone = HintTone.Neutral
            )
        }
    }
}

/** From Android 11 this opens the app's location page, where the option goes by the name in the hint. */
@Composable
private fun AllTheTimeAccess(onChange: () -> Unit) {
    val context = LocalContext.current
    val option = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        context.packageManager.backgroundPermissionOptionLabel.toString()
    } else {
        stringResource(R.string.skip_place_always_option)
    }
    val ask = rememberPermissionRequest(
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        onAllowedInSettings = onChange
    ) { onChange() }
    SettingsHint(stringResource(R.string.skip_place_needs_always, option), tone = HintTone.Warning)
    AppTextButton(onClick = { ask() }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(R.string.skip_place_allow_always))
    }
}
