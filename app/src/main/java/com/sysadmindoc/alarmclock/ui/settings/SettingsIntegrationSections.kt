package com.sysadmindoc.alarmclock.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraClient
import com.sysadmindoc.alarmclock.integration.hue.HueBridgeClient
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.sysadmindoc.alarmclock.data.health.HealthConnectAccess
import com.sysadmindoc.alarmclock.data.health.HealthConnectAccessAction
import com.sysadmindoc.alarmclock.data.health.HealthConnectAvailability
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.readiness.TestAlarmProof
import com.sysadmindoc.alarmclock.data.support.SupportExportFile
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantClient
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantLastCall
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantTestResult
import com.sysadmindoc.alarmclock.service.AlarmBroadcastContract
import com.sysadmindoc.alarmclock.service.AutomationApps
import com.sysadmindoc.alarmclock.ui.permissions.PermissionRequestButton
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
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import com.sysadmindoc.alarmclock.worker.SunriseLightHub
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest

@Composable
internal fun IntegrationsSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val askForLocalNetwork = rememberLocalNetworkAsk(viewModel::refreshWakeReadiness)
    SettingsGroup(
        title = stringResource(R.string.settings_webhook_integrations),
        description = stringResource(R.string.settings_webhook_description)
    ) {
        SettingsToggle(
            label = stringResource(R.string.settings_enable_webhook),
            checked = state.settings.webhookEnabled,
            supportingText = stringResource(R.string.settings_enable_webhook_description),
            onToggle = { enabled ->
                viewModel.toggleWebhook(enabled)
                askForLocalNetwork(
                    enabled && LocalNetworkPermission.isLikelyLocalEndpoint(state.settings.webhookUrl)
                )
            }
        )

        BufferedSettingsTextField(
            value = state.settings.webhookUrl,
            onCommit = viewModel::updateWebhookUrl,
            onFinished = { url -> askForLocalNetwork(LocalNetworkPermission.isLikelyLocalEndpoint(url)) },
            label = stringResource(R.string.settings_webhook_url),
            placeholder = { Text(stringResource(R.string.settings_webhook_url_placeholder)) },
            enabled = state.settings.webhookEnabled,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        SettingsToggle(
            label = stringResource(R.string.settings_webhook_include_labels),
            checked = state.settings.webhookIncludeLabel,
            supportingText = stringResource(R.string.settings_webhook_labels_description),
            enabled = state.settings.webhookEnabled,
            onToggle = viewModel::toggleWebhookLabelSharing
        )

        BufferedSettingsTextField(
            value = state.settings.webhookSigningSecret,
            onCommit = viewModel::updateWebhookSigningSecret,
            label = stringResource(R.string.settings_signing_secret),
            placeholder = { Text(stringResource(R.string.settings_signing_secret_placeholder)) },
            enabled = state.settings.webhookEnabled,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )

        // Warn if the user pasted a plain-http endpoint. ACX intentionally
        // keeps app-wide cleartext traffic disabled, so these endpoints cannot
        // be treated as reliable on current Android.
        val urlLower = state.settings.webhookUrl.trim().lowercase()
        val plainHttpWarning = state.settings.webhookEnabled &&
                urlLower.startsWith("http://")
        val localWebhookPermissionMissing = state.settings.webhookEnabled &&
            LocalNetworkPermission.isRuntimeRequired() &&
            LocalNetworkPermission.isLikelyLocalEndpoint(state.settings.webhookUrl) &&
            !state.hasLocalNetworkPermission

        if (plainHttpWarning) {
            AppInlineNotice(
                title = stringResource(R.string.settings_webhook_blocked),
                message = stringResource(R.string.settings_webhook_blocked_description),
                icon = Icons.Default.Warning,
                color = AccentRed
            )
        }
        if (localWebhookPermissionMissing) {
            LocalNetworkAccessNotice(
                message = stringResource(R.string.settings_webhook_network_description),
                onResult = viewModel::refreshWakeReadiness
            )
        }

        val lastDeliveryStatus = formatWebhookDeliveryStatus(state.settings)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.webhookTestResult
                    ?: lastDeliveryStatus
                    ?: stringResource(R.string.settings_webhook_payload_description),
                color = when {
                    state.isWebhookTesting -> MaterialTheme.colorScheme.primary
                    state.webhookTestSucceeded == true -> DismissGreen
                    state.webhookTestResult == null && lastDeliveryStatus?.contains("OK") == true -> DismissGreen
                    state.webhookTestResult == null && lastDeliveryStatus != null -> AccentRed
                    state.webhookTestResult != null -> AccentRed
                    else -> TextMuted
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.size(12.dp))
            OutlinedButton(
                onClick = viewModel::testWebhook,
                enabled = state.settings.webhookEnabled &&
                    state.settings.webhookUrl.isNotBlank() &&
                    !localWebhookPermissionMissing &&
                    !state.isWebhookTesting,
                shape = AppButtonShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                if (state.isWebhookTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(Icons.Default.Link, null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    stringResource(
                        if (state.isWebhookTesting) R.string.settings_testing else R.string.settings_test
                    )
                )
            }
        }

        val deliveryLog = state.settings.webhookDeliveryLog
        if (deliveryLog.isNotBlank()) {
            Spacer(modifier = Modifier.size(10.dp))
            Text(
                text = stringResource(R.string.settings_recent_deliveries),
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
            Spacer(modifier = Modifier.size(4.dp))
            deliveryLog.lineSequence().filter { it.isNotBlank() }.take(8).forEach { line ->
                Text(
                    text = formatWebhookLogLine(line),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isWebhookLogLineSuccess(line)) DismissGreen else AccentRed,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else if (state.settings.webhookEnabled) {
            Spacer(modifier = Modifier.size(10.dp))
            Text(
                text = stringResource(R.string.settings_recent_deliveries),
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.settings_webhook_log_empty),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    AutomationAppsSection(
        packages = state.settings.alarmEventPackages,
        onCommit = viewModel::updateAlarmEventPackages
    )

    val haTestState by viewModel.homeAssistantTestState.collectAsStateWithLifecycle()
    SettingsGroup(
        title = stringResource(R.string.settings_ha_title),
        description = stringResource(R.string.settings_ha_description)
    ) {
        SettingsToggle(
            label = stringResource(R.string.settings_ha_enable),
            checked = state.settings.homeAssistantEnabled,
            supportingText = stringResource(R.string.settings_ha_enable_description),
            onToggle = { enabled ->
                viewModel.toggleHomeAssistant(enabled)
                askForLocalNetwork(
                    enabled && LocalNetworkPermission.isLikelyLocalEndpoint(state.settings.homeAssistantBaseUrl)
                )
            }
        )

        BufferedSettingsTextField(
            value = state.settings.homeAssistantBaseUrl,
            onCommit = viewModel::updateHomeAssistantBaseUrl,
            onFinished = { url -> askForLocalNetwork(LocalNetworkPermission.isLikelyLocalEndpoint(url)) },
            label = stringResource(R.string.settings_ha_url),
            placeholder = { Text(stringResource(R.string.settings_ha_url_placeholder)) },
            enabled = state.settings.homeAssistantEnabled,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        BufferedSettingsTextField(
            value = state.settings.homeAssistantAccessToken,
            onCommit = viewModel::updateHomeAssistantAccessToken,
            label = stringResource(R.string.settings_ha_token),
            placeholder = { Text(stringResource(R.string.settings_ha_token_placeholder)) },
            enabled = state.settings.homeAssistantEnabled,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )

        val haUrlLower = state.settings.homeAssistantBaseUrl.trim().lowercase()
        val haPlainHttpWarning = state.settings.homeAssistantEnabled && haUrlLower.startsWith("http://")
        val haLocalPermissionMissing = state.settings.homeAssistantEnabled &&
            LocalNetworkPermission.isRuntimeRequired() &&
            LocalNetworkPermission.isLikelyLocalEndpoint(state.settings.homeAssistantBaseUrl) &&
            !state.hasLocalNetworkPermission

        if (haPlainHttpWarning) {
            AppInlineNotice(
                title = stringResource(R.string.settings_webhook_blocked),
                message = stringResource(R.string.settings_ha_plain_http),
                icon = Icons.Default.Warning,
                color = AccentRed
            )
        }
        if (haLocalPermissionMissing) {
            LocalNetworkAccessNotice(
                message = stringResource(R.string.settings_ha_network_description),
                onResult = viewModel::refreshWakeReadiness
            )
        }

        Text(
            text = stringResource(R.string.settings_ha_service_hint),
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall
        )
        HomeAssistantServiceField(
            value = state.settings.homeAssistantRingService,
            onCommit = viewModel::updateHomeAssistantRingService,
            label = stringResource(R.string.settings_ha_ring_service),
            enabled = state.settings.homeAssistantEnabled
        )
        HomeAssistantServiceField(
            value = state.settings.homeAssistantSnoozeService,
            onCommit = viewModel::updateHomeAssistantSnoozeService,
            label = stringResource(R.string.settings_ha_snooze_service),
            enabled = state.settings.homeAssistantEnabled
        )
        HomeAssistantServiceField(
            value = state.settings.homeAssistantDismissService,
            onCommit = viewModel::updateHomeAssistantDismissService,
            label = stringResource(R.string.settings_ha_dismiss_service),
            enabled = state.settings.homeAssistantEnabled
        )

        val lastCall = HomeAssistantLastCall.decode(state.settings.homeAssistantLastCall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = haTestState.message
                    ?: lastCall?.let { homeAssistantLastCallText(LocalContext.current, it) }
                    ?: stringResource(R.string.settings_ha_no_calls),
                color = when {
                    haTestState.isRunning -> MaterialTheme.colorScheme.primary
                    haTestState.succeeded == true -> DismissGreen
                    haTestState.message != null -> AccentRed
                    lastCall?.result == HomeAssistantTestResult.Success -> DismissGreen
                    lastCall == null || lastCall.result == HomeAssistantTestResult.NoAnswer -> TextMuted
                    else -> AccentRed
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.size(12.dp))
            OutlinedButton(
                onClick = viewModel::testHomeAssistant,
                enabled = state.settings.homeAssistantEnabled &&
                    state.settings.homeAssistantBaseUrl.isNotBlank() &&
                    state.settings.homeAssistantAccessToken.isNotBlank() &&
                    !haLocalPermissionMissing &&
                    !haTestState.isRunning,
                shape = AppButtonShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                if (haTestState.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(Icons.Default.Link, null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    stringResource(
                        if (haTestState.isRunning) R.string.settings_testing else R.string.settings_test
                    )
                )
            }
        }
    }
}

/**
 * Delivery-log lines are stored by WebhookService as
 * "<ISO instant> <event wire name> <OK|failed>[ (code)][: Reason]", so the
 * third whitespace token is the structured status — never key success off a
 * substring match (a failure reason could legitimately contain "OK").
 */
private fun isWebhookLogLineSuccess(line: String): Boolean =
    line.split(' ').getOrNull(2) == "OK"

/**
 * Render a stored "<ISO instant> <status>" delivery-log line as a friendly
 * local time. Falls back to the raw line if the leading token isn't an instant.
 */
@Composable
private fun formatWebhookLogLine(line: String): String {
    val spaceIdx = line.indexOf(' ')
    if (spaceIdx <= 0) return line
    val locale = LocalConfiguration.current.locales[0]
    val instantPart = line.substring(0, spaceIdx)
    val rest = line.substring(spaceIdx + 1)
    val local = runCatching {
        val local = Instant.parse(instantPart)
            .atZone(ZoneId.systemDefault())
            .format(
                DateTimeFormatter.ofLocalizedDateTime(
                    java.time.format.FormatStyle.MEDIUM,
                    java.time.format.FormatStyle.SHORT
                ).withLocale(locale)
            )
        local
    }.getOrNull() ?: return line
    return stringResource(R.string.settings_webhook_log_line, local, rest)
}

@Composable
internal fun HolidaysSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    SettingsGroup(
        title = stringResource(R.string.settings_public_holidays),
        description = stringResource(R.string.settings_public_holidays_description)
    ) {
        SettingsToggle(
            label = stringResource(R.string.settings_skip_holidays),
            checked = state.settings.holidayAutoSkipEnabled,
            supportingText = stringResource(R.string.settings_skip_holidays_description),
            onToggle = viewModel::toggleHolidayAutoSkip
        )
        BufferedSettingsTextField(
            value = state.settings.holidayCountryCode,
            onCommit = viewModel::updateHolidayCountryCode,
            transformInput = { newValue ->
                newValue
                    .filter(Char::isLetter)
                    .uppercase(Locale.US)
                    .take(2)
            },
            label = stringResource(R.string.settings_country_code),
            placeholder = { Text(stringResource(R.string.settings_country_code_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters
            )
        )
        BufferedSettingsTextField(
            value = state.settings.holidayRegionCode,
            onCommit = viewModel::updateHolidayRegionCode,
            // "US-CA" is how the code is often written; the country is above.
            transformInput = { newValue ->
                newValue
                    .substringAfterLast('-')
                    .filter(Char::isLetterOrDigit)
                    .uppercase(Locale.US)
                    .take(3)
            },
            label = stringResource(R.string.settings_region_code),
            placeholder = { Text(stringResource(R.string.settings_region_code_placeholder)) },
            supportingText = { Text(stringResource(R.string.settings_region_code_description)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters
            )
        )
        Text(
            text = if (state.settings.holidayAutoSkipEnabled) {
                stringResource(R.string.settings_holiday_enabled_description)
            } else {
                stringResource(R.string.settings_holiday_disabled_description)
            },
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/**
 * The "Local network access needed" notice with the button that asks for it.
 * Nothing else in the app requests the permission.
 */
@Composable
private fun LocalNetworkAccessNotice(message: String, onResult: () -> Unit) {
    AppInlineNotice(
        title = stringResource(R.string.settings_local_network_needed),
        message = message,
        icon = Icons.Default.Link,
        color = SnoozeYellow
    )
    PermissionRequestButton(
        permission = LocalNetworkPermission.ACCESS_LOCAL_NETWORK,
        label = stringResource(R.string.settings_local_network_allow),
        onResult = onResult
    )
}

/**
 * Asks for local-network access when called with true, which is when a feature
 * that needs it was just turned on or given an address. Does nothing where it's
 * allowed already, and leaves someone who refused twice to the notice above.
 */
@Composable
internal fun rememberLocalNetworkAsk(onAnswer: () -> Unit): (Boolean) -> Unit {
    val context = LocalContext.current
    val request = rememberPermissionRequest(
        LocalNetworkPermission.ACCESS_LOCAL_NETWORK,
        openSettings = {},
        onAllowedInSettings = onAnswer,
        onAnswer = onAnswer
    )
    var asks by remember { mutableIntStateOf(0) }
    // An effect, because leaving a field can also mean leaving the screen, and
    // Android can't be asked from there any more.
    LaunchedEffect(asks) {
        if (asks > 0 && !LocalNetworkPermission.isGranted(context)) request()
    }
    return remember { { needed -> if (needed) asks++ } }
}

@Composable
internal fun PhilipsHueSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val askForLocalNetwork = rememberLocalNetworkAsk(viewModel::refreshWakeReadiness)
    val localNetworkPermissionMissing = LocalNetworkPermission.isRuntimeRequired() &&
        state.settings.hueBridgeIp.isNotBlank() &&
        !state.hasLocalNetworkPermission
    SettingsGroup(
        title = stringResource(R.string.settings_hue_sunrise),
        description = stringResource(R.string.settings_hue_sunrise_description)
    ) {
        // Anything the client will refuse gets called out here rather than
        // failing silently at connect time.
        val hueHostRejected = state.settings.hueBridgeIp.isNotBlank() &&
            HueBridgeClient.sanitiseHost(state.settings.hueBridgeIp) == null
        BufferedSettingsTextField(
            value = state.settings.hueBridgeIp,
            onCommit = viewModel::updateHueBridgeIp,
            onFinished = { host -> askForLocalNetwork(HueBridgeClient.sanitiseHost(host) != null) },
            label = stringResource(R.string.settings_hue_ip),
            placeholder = { Text(stringResource(R.string.settings_hue_ip_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = hueHostRejected,
            supportingText = if (hueHostRejected) {
                { Text(stringResource(R.string.settings_hue_ip_not_local)) }
            } else {
                null
            }
        )
        BufferedSettingsTextField(
            value = state.settings.hueApiKey,
            onCommit = viewModel::updateHueApiKey,
            label = stringResource(R.string.settings_hue_api_key),
            placeholder = { Text(stringResource(R.string.settings_hue_api_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        BufferedSettingsTextField(
            value = state.settings.hueLightIds,
            onCommit = viewModel::updateHueLightIds,
            label = stringResource(R.string.settings_hue_light_ids),
            placeholder = { Text(stringResource(R.string.settings_hue_light_ids_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        SunriseLookControls(
            hub = SunriseLightHub.HUE,
            maxLevel = state.settings.hueSunriseMaxLevel,
            endKelvin = state.settings.hueSunriseEndKelvin,
            testEnabled = state.settings.hueBridgeIp.isNotBlank() &&
                state.settings.hueApiKey.isNotBlank() &&
                !localNetworkPermissionMissing,
            viewModel = viewModel
        )
        if (state.settings.hueBridgeCertFingerprint.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_hue_cert_pinned),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = state.settings.hueBridgeCertFingerprint.take(16) + "…",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Text(
                        text = stringResource(R.string.settings_hue_forget_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                AppTextButton(onClick = viewModel::clearHueCertificatePin) {
                    Text(stringResource(R.string.settings_forget))
                }
            }
        }
        if (localNetworkPermissionMissing) {
            LocalNetworkAccessNotice(
                message = stringResource(R.string.settings_hue_network_description),
                onResult = viewModel::refreshWakeReadiness
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.hueTestResult ?: stringResource(R.string.settings_hue_test_description),
                color = when {
                    state.isHueTesting -> MaterialTheme.colorScheme.primary
                    state.hueTestSucceeded == true -> DismissGreen
                    state.hueTestResult != null -> AccentRed
                    else -> TextMuted
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.size(12.dp))
            OutlinedButton(
                onClick = viewModel::testHue,
                enabled = state.settings.hueBridgeIp.isNotBlank() &&
                    state.settings.hueApiKey.isNotBlank() &&
                    !localNetworkPermissionMissing &&
                    !state.isHueTesting,
                shape = AppButtonShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                if (state.isHueTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(Icons.Default.Cloud, null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    stringResource(
                        if (state.isHueTesting) R.string.settings_testing else R.string.settings_test
                    )
                )
            }
        }
    }
}

/** Top-brightness choices for a hub's sunrise, as 1-100 levels. */
private val SUNRISE_LEVEL_CHOICES = listOf(25, 50, 75, 100)

/** End-color choices for a hub's sunrise: kelvin to its label. */
private val SUNRISE_COLOR_CHOICES = listOf(
    2000 to R.string.settings_sunrise_color_warm,
    2700 to R.string.settings_sunrise_color_soft,
    4000 to R.string.settings_sunrise_color_neutral,
    5000 to R.string.settings_sunrise_color_daylight
)

/**
 * #63: how bright and how cool a hub's sunrise gets, next to the lamps it
 * drives, and a half-minute test run that says plainly what's wrong when the
 * lamps can't take part.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SunriseLookControls(
    hub: SunriseLightHub,
    maxLevel: Int,
    endKelvin: Int,
    testEnabled: Boolean,
    viewModel: SettingsViewModel
) {
    val tests by viewModel.sunriseTests.collectAsStateWithLifecycle()
    val test = tests[hub] ?: SunriseTestUiState()
    Text(
        text = stringResource(R.string.settings_sunrise_brightness),
        style = MaterialTheme.typography.labelLarge,
        color = TextSecondary
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SUNRISE_LEVEL_CHOICES.forEach { level ->
            AppFilterChip(
                label = stringResource(R.string.settings_percent, level),
                selected = maxLevel == level,
                onClick = { viewModel.updateSunriseMaxLevel(hub, level) }
            )
        }
    }
    Text(
        text = stringResource(R.string.settings_sunrise_color),
        style = MaterialTheme.typography.labelLarge,
        color = TextSecondary
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SUNRISE_COLOR_CHOICES.forEach { (kelvin, label) ->
            AppFilterChip(
                label = stringResource(label),
                selected = endKelvin == kelvin,
                onClick = { viewModel.updateSunriseEndKelvin(hub, kelvin) }
            )
        }
    }
    Text(
        text = stringResource(R.string.settings_sunrise_look_hint),
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = test.message ?: stringResource(R.string.settings_sunrise_test_hint),
            color = when {
                test.isRunning -> MaterialTheme.colorScheme.primary
                test.succeeded == true -> DismissGreen
                test.succeeded == false -> AccentRed
                else -> TextMuted
            },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.size(12.dp))
        OutlinedButton(
            onClick = { viewModel.testSunrise(hub) },
            enabled = testEnabled && !test.isRunning,
            shape = AppButtonShape,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
        ) {
            if (test.isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Icon(Icons.Default.WbSunny, null, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.settings_sunrise_test))
        }
    }
}

/**
 * IKEA DIRIGERA hub: pairing by the button on the hub, then a pick of which
 * lights the per-alarm sunrise brightens alongside any Hue lights.
 */
@Composable
internal fun IkeaDirigeraSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val askForLocalNetwork = rememberLocalNetworkAsk(viewModel::refreshWakeReadiness)
    val dirigera by viewModel.dirigeraState.collectAsStateWithLifecycle()
    val settings = state.settings
    val paired = settings.dirigeraAccessToken.isNotBlank()
    val localNetworkPermissionMissing = LocalNetworkPermission.isRuntimeRequired() &&
        settings.dirigeraHubIp.isNotBlank() &&
        !state.hasLocalNetworkPermission
    LaunchedEffect(paired, localNetworkPermissionMissing) {
        if (paired && !localNetworkPermissionMissing && !dirigera.lightsLoaded) {
            viewModel.loadDirigeraLights()
        }
    }
    SettingsGroup(
        title = stringResource(R.string.settings_dirigera_title),
        description = stringResource(R.string.settings_dirigera_description)
    ) {
        val hostRejected = settings.dirigeraHubIp.isNotBlank() &&
            DirigeraClient.sanitiseHost(settings.dirigeraHubIp) == null
        BufferedSettingsTextField(
            value = settings.dirigeraHubIp,
            onCommit = viewModel::updateDirigeraHubIp,
            onFinished = { host -> askForLocalNetwork(DirigeraClient.sanitiseHost(host) != null) },
            label = stringResource(R.string.settings_dirigera_ip),
            placeholder = { Text(stringResource(R.string.settings_dirigera_ip_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !dirigera.isBusy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            isError = hostRejected,
            supportingText = if (hostRejected) {
                { Text(stringResource(R.string.settings_dirigera_ip_not_local)) }
            } else {
                null
            }
        )
        if (localNetworkPermissionMissing) {
            LocalNetworkAccessNotice(
                message = stringResource(R.string.settings_dirigera_network_description),
                onResult = viewModel::refreshWakeReadiness
            )
        }
        if (paired) {
            Text(
                text = stringResource(R.string.settings_dirigera_lights),
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )
            if (dirigera.isBusy && dirigera.lights.isEmpty()) {
                AppProgressBar(progress = null, modifier = Modifier.fillMaxWidth())
            }
            val selectedIds = remember(settings.dirigeraLightIds) {
                DirigeraClient.parseLightIds(settings.dirigeraLightIds).toSet()
            }
            dirigera.lights.forEach { light ->
                val checked = light.id in selectedIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = checked,
                            enabled = !dirigera.isBusy,
                            role = Role.Checkbox,
                            onValueChange = { viewModel.setDirigeraLightSelected(light.id, it) }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = checked, onCheckedChange = null, enabled = !dirigera.isBusy)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (light.isReachable) {
                            light.name
                        } else {
                            stringResource(R.string.settings_dirigera_light_offline, light.name)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (light.isReachable) TextPrimary else TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            SunriseLookControls(
                hub = SunriseLightHub.DIRIGERA,
                maxLevel = settings.dirigeraSunriseMaxLevel,
                endKelvin = settings.dirigeraSunriseEndKelvin,
                testEnabled = !dirigera.isBusy && !localNetworkPermissionMissing,
                viewModel = viewModel
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dirigera.message
                    ?: if (paired) "" else stringResource(R.string.settings_dirigera_pair_steps),
                color = when {
                    dirigera.isBusy -> MaterialTheme.colorScheme.primary
                    dirigera.succeeded == true -> DismissGreen
                    dirigera.succeeded == false -> AccentRed
                    else -> TextMuted
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.size(12.dp))
            if (paired) {
                AppTextButton(
                    onClick = viewModel::loadDirigeraLights,
                    enabled = !dirigera.isBusy && !localNetworkPermissionMissing
                ) {
                    Text(stringResource(R.string.settings_dirigera_refresh))
                }
                AppTextButton(onClick = viewModel::unpairDirigera, enabled = !dirigera.isBusy) {
                    Text(stringResource(R.string.settings_dirigera_unpair))
                }
            } else {
                OutlinedButton(
                    onClick = viewModel::pairDirigera,
                    enabled = settings.dirigeraHubIp.isNotBlank() &&
                        !hostRejected &&
                        !localNetworkPermissionMissing &&
                        !dirigera.isBusy,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    if (dirigera.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(Icons.Default.Link, null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.settings_dirigera_pair))
                }
            }
        }
    }
}

/**
 * v1.13.2 (roadmap X1): Play builds request only Health Connect READ_SLEEP and
 * read recent sleep-session summaries for foreground Bedtime/Stats surfaces.
 * F-Droid keeps the preference for backup compatibility without shipping the
 * SDK or permission request path.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HealthConnectSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onRequestPermissions: (() -> Unit)?
) {
    val isPlayFlavor = com.sysadmindoc.alarmclock.BuildConfig.FLAVOR == "play"
    val summary = state.healthConnectSleepSummary
    val context = LocalContext.current
    val requestUnanswered by viewModel.healthConnectRequestUnanswered.collectAsStateWithLifecycle()
    val accessAction = HealthConnectAccess.actionFor(summary, requestUnanswered)
    // Coming back from Health Connect (its permission screen or its own
    // settings) has to show what changed there.
    if (isPlayFlavor) {
        LifecycleResumeEffect(Unit) {
            viewModel.refreshHealthConnectSleep()
            onPauseOrDispose { }
        }
    }
    val openHealthConnect = {
        if (!startFirstAvailable(context, viewModel.healthConnectManageAccessIntents())) {
            Toast.makeText(context, R.string.settings_health_open_failed, Toast.LENGTH_LONG).show()
        }
    }
    val installHealthConnect = {
        if (!startFirstAvailable(context, viewModel.healthConnectInstallIntents())) {
            Toast.makeText(context, R.string.settings_health_open_failed, Toast.LENGTH_LONG).show()
        }
    }
    val runAccessAction: () -> Unit = {
        when (accessAction) {
            HealthConnectAccessAction.REQUEST_PERMISSION -> onRequestPermissions?.invoke()
            HealthConnectAccessAction.OPEN_HEALTH_CONNECT -> openHealthConnect()
            HealthConnectAccessAction.INSTALL_OR_UPDATE -> installHealthConnect()
            HealthConnectAccessAction.NONE -> Unit
        }
    }
    AppSurfaceCard {
        AppSectionTitle(
            title = stringResource(R.string.settings_health_connect),
            description = if (isPlayFlavor) {
                healthConnectDescription(state.settings.healthConnectEnabled, summary)
            } else {
                stringResource(R.string.settings_health_fdroid_description)
            }
        )
        SettingsToggle(
            label = stringResource(R.string.settings_health_read_sleep),
            checked = state.settings.healthConnectEnabled,
            supportingText = if (isPlayFlavor) {
                stringResource(R.string.settings_health_read_sleep_description)
            } else {
                stringResource(R.string.settings_health_fdroid_permission)
            },
            onToggle = { enabled ->
                if (enabled && isPlayFlavor && !summary.permissionGranted &&
                    accessAction == HealthConnectAccessAction.REQUEST_PERMISSION &&
                    onRequestPermissions != null
                ) {
                    // The result turns the switch on once access is granted.
                    onRequestPermissions()
                } else {
                    viewModel.updateHealthConnectEnabled(enabled)
                    if (enabled && isPlayFlavor && !summary.permissionGranted) runAccessAction()
                }
            }
        )
        if (isPlayFlavor) {
            // Chips wrap whole: in a Row the second label broke over two lines.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppStatusChip(
                    label = when (summary.availability) {
                        HealthConnectAvailability.AVAILABLE -> stringResource(R.string.settings_health_sdk_available)
                        HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> stringResource(R.string.settings_health_update_needed)
                        HealthConnectAvailability.UNAVAILABLE -> stringResource(R.string.settings_health_unavailable)
                        HealthConnectAvailability.NOT_INCLUDED -> stringResource(R.string.settings_health_not_included)
                    },
                    icon = if (summary.isAvailable) Icons.Default.CheckCircle else Icons.Default.Warning,
                    color = if (summary.isAvailable) DismissGreen else SnoozeYellow
                )
                AppStatusChip(
                    label = stringResource(
                        if (summary.permissionGranted) R.string.settings_health_permission_granted
                        else R.string.settings_health_permission_needed
                    ),
                    icon = if (summary.permissionGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    color = if (summary.permissionGranted) DismissGreen else SnoozeYellow
                )
            }
            // With the switch off nothing is read, so "nothing was recorded"
            // would be a guess.
            if (summary.permissionGranted && state.settings.healthConnectEnabled) {
                Text(
                    text = if (summary.hasRecentSession) {
                        stringResource(
                            R.string.settings_health_last_session,
                            formatSleepMinutes(summary.lastSessionDurationMinutes),
                            summary.sessionsRead
                        )
                    } else {
                        stringResource(R.string.settings_health_no_recent_sessions)
                    },
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            summary.errorMessage?.let { error ->
                AppInlineNotice(
                    title = stringResource(R.string.settings_health_attention),
                    message = error,
                    icon = Icons.Default.Warning,
                    color = SnoozeYellow
                )
            }
            if (requestUnanswered && summary.isAvailable && !summary.permissionGranted) {
                AppInlineNotice(
                    title = stringResource(R.string.settings_health_not_granted_title),
                    message = stringResource(R.string.settings_health_not_granted_message),
                    icon = Icons.Default.Warning,
                    color = SnoozeYellow
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = runAccessAction,
                    enabled = when (accessAction) {
                        HealthConnectAccessAction.REQUEST_PERMISSION -> onRequestPermissions != null
                        HealthConnectAccessAction.NONE -> false
                        else -> true
                    },
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        stringResource(
                            when {
                                accessAction == HealthConnectAccessAction.INSTALL_OR_UPDATE ->
                                    R.string.settings_health_get_app
                                summary.permissionGranted -> R.string.settings_health_review_access
                                accessAction == HealthConnectAccessAction.OPEN_HEALTH_CONNECT ->
                                    R.string.settings_health_open_app
                                else -> R.string.settings_health_grant_access
                            }
                        )
                    )
                }
                OutlinedButton(
                    onClick = viewModel::refreshHealthConnectSleep,
                    enabled = summary.isAvailable,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.settings_refresh))
                }
            }
        }
    }
}

/** Starts the first of [intents] the device can open; false when none could. */
private fun startFirstAvailable(context: Context, intents: List<Intent>): Boolean {
    for (intent in intents) {
        try {
            context.startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Try the next, broader one.
        } catch (_: SecurityException) {
            // A page the platform keeps to itself on this build.
        }
    }
    return false
}

@Composable
private fun healthConnectDescription(
    enabled: Boolean,
    summary: HealthConnectSleepSummary
): String = when {
    summary.availability == HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED ->
        stringResource(R.string.settings_health_update_description)
    summary.availability == HealthConnectAvailability.UNAVAILABLE ->
        stringResource(R.string.settings_health_unavailable_description)
    !enabled ->
        stringResource(R.string.settings_health_opt_in_description)
    !summary.permissionGranted ->
        stringResource(R.string.settings_health_grant_description)
    summary.hasRecentSession ->
        stringResource(R.string.settings_health_available_description)
    else ->
        stringResource(R.string.settings_health_empty_description)
}

@Composable
private fun formatSleepMinutes(minutes: Long?): String {
    val value = minutes ?: return stringResource(R.string.settings_health_no_session)
    val hours = value / 60
    val mins = value % 60
    return when {
        hours > 0 && mins > 0 -> stringResource(R.string.settings_hours_minutes_short, hours, mins)
        hours > 0 -> stringResource(R.string.settings_hours_short, hours)
        else -> stringResource(R.string.settings_minutes_compact, mins)
    }
}

/**
 * v1.2.0 personalization controls. Until this audit pass these settings
 * (`accentColor`, `showMotivationalQuotes`, `adaptiveDifficultyEnabled`,
 * `customTypingPhrases`) lived in DataStore + the backup payload but had no
 * UI surface — users couldn't change them.
 */
@Composable
internal fun ConnectionsSection(state: SettingsUiState) {
    data class ConnectionInfo(
        val name: String,
        val enabled: Boolean,
        val domain: String,
        val dataSent: String,
        val offlineFallback: String
    )

    val connections = buildList {
        add(ConnectionInfo(
            name = stringResource(R.string.settings_connection_weather),
            enabled = state.settings.showWeatherOnDashboard,
            domain = "api.open-meteo.com",
            dataSent = stringResource(R.string.settings_connection_location_data),
            offlineFallback = stringResource(R.string.settings_connection_cached_forecast)
        ))
        add(ConnectionInfo(
            name = stringResource(R.string.settings_connection_air_quality),
            enabled = state.settings.showWeatherOnDashboard,
            domain = "air-quality-api.open-meteo.com",
            dataSent = stringResource(R.string.settings_connection_location_data),
            offlineFallback = stringResource(R.string.settings_connection_hidden_unavailable)
        ))
        add(ConnectionInfo(
            name = stringResource(R.string.settings_connection_nws),
            enabled = state.settings.showWeatherOnDashboard,
            domain = "api.weather.gov",
            dataSent = stringResource(R.string.settings_connection_us_location_data),
            offlineFallback = stringResource(R.string.settings_connection_no_alerts)
        ))
        add(ConnectionInfo(
            name = stringResource(R.string.settings_public_holidays),
            enabled = state.settings.holidayAutoSkipEnabled,
            domain = "date.nager.at",
            dataSent = stringResource(R.string.settings_country_code),
            offlineFallback = stringResource(R.string.settings_connection_cached_holidays)
        ))
        add(ConnectionInfo(
            name = stringResource(R.string.settings_connection_radar),
            enabled = state.settings.showRadarEmbed,
            domain = "embed.windy.com",
            dataSent = stringResource(R.string.settings_connection_embed_location),
            offlineFallback = stringResource(R.string.settings_connection_radar_hidden)
        ))
        add(ConnectionInfo(
            name = stringResource(R.string.settings_connection_news),
            enabled = state.settings.showNewsTab,
            domain = state.settings.newsFeedUrl
                .removePrefix("https://").removePrefix("http://")
                .substringBefore("/").ifBlank { stringResource(R.string.settings_connection_user_configured) },
            dataSent = stringResource(R.string.settings_connection_feed_data),
            offlineFallback = stringResource(R.string.settings_connection_empty_feed)
        ))
        if (state.settings.webhookEnabled) {
            add(ConnectionInfo(
                name = stringResource(R.string.settings_connection_webhook),
                enabled = true,
                domain = state.settings.webhookUrl
                    .removePrefix("https://").removePrefix("http://")
                    .substringBefore("/").ifBlank { stringResource(R.string.settings_connection_not_configured) },
                dataSent = stringResource(R.string.settings_connection_webhook_data),
                offlineFallback = stringResource(R.string.settings_connection_events_dropped)
            ))
        }
        if (state.settings.hueBridgeIp.isNotBlank()) {
            add(ConnectionInfo(
                name = stringResource(R.string.settings_connection_hue),
                enabled = true,
                domain = stringResource(R.string.settings_connection_lan_domain, state.settings.hueBridgeIp),
                dataSent = stringResource(R.string.settings_connection_hue_data),
                offlineFallback = stringResource(R.string.settings_connection_sunrise_skipped)
            ))
        }
        if (state.settings.dirigeraHubIp.isNotBlank()) {
            add(ConnectionInfo(
                name = stringResource(R.string.settings_connection_dirigera),
                enabled = state.settings.dirigeraAccessToken.isNotBlank(),
                domain = stringResource(R.string.settings_connection_lan_domain, state.settings.dirigeraHubIp),
                dataSent = stringResource(R.string.settings_connection_dirigera_data),
                offlineFallback = stringResource(R.string.settings_connection_sunrise_skipped)
            ))
        }
        add(ConnectionInfo(
            name = stringResource(R.string.settings_health_connect),
            enabled = state.settings.healthConnectEnabled,
            domain = stringResource(R.string.settings_connection_on_device),
            dataSent = stringResource(R.string.settings_connection_health_data),
            offlineFallback = stringResource(R.string.settings_connection_always_local)
        ))
    }

    SettingsGroup(
        title = stringResource(R.string.settings_connections_data),
        description = stringResource(R.string.settings_connections_data_description)
    ) {
        connections.forEach { conn ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (conn.enabled) SurfaceLight.copy(alpha = 0.58f)
                    else SurfaceLight.copy(alpha = 0.28f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = conn.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (conn.enabled) TextPrimary else TextMuted
                        )
                        AppStatusChip(
                            label = stringResource(
                                if (conn.enabled) R.string.settings_active else R.string.settings_off
                            ),
                            color = if (conn.enabled) DismissGreen else TextMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = conn.domain,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.settings_connection_sends, conn.dataSent),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Text(
                        text = stringResource(R.string.settings_connection_offline, conn.offlineFallback),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }
        }
    }
}

/** One of the three Home Assistant services, marked when it can't be one. */
@Composable
private fun HomeAssistantServiceField(value: String, onCommit: (String) -> Unit, label: String, enabled: Boolean) {
    val invalid = value.isNotBlank() && HomeAssistantClient.parseServiceCall(value) == null
    BufferedSettingsTextField(
        value = value,
        onCommit = onCommit,
        label = label,
        placeholder = { Text(stringResource(R.string.settings_ha_service_placeholder)) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) {
            { Text(stringResource(R.string.settings_ha_not_a_service, value)) }
        } else {
            null
        }
    )
}

/** Tasker, MacroDroid and other apps on this phone that react to what an alarm does. */
@Composable
internal fun AutomationAppsSection(packages: String, onCommit: (String) -> Unit) {
    SettingsGroup(
        title = stringResource(R.string.settings_event_apps_title),
        description = stringResource(R.string.settings_event_apps_description)
    ) {
        val invalid = AutomationApps.firstInvalid(packages)
        BufferedSettingsTextField(
            value = packages,
            onCommit = onCommit,
            label = stringResource(R.string.settings_event_apps_field),
            placeholder = { Text(AutomationApps.EXAMPLE) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = invalid != null,
            supportingText = {
                Text(
                    if (invalid != null) {
                        stringResource(R.string.settings_event_apps_invalid, invalid)
                    } else {
                        stringResource(R.string.settings_event_apps_hint, AlarmBroadcastContract.ACTION_ALARM_FIRED)
                    }
                )
            }
        )
    }
}
