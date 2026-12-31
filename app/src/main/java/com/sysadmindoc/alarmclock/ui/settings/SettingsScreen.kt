@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.heading
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Widgets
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.components.AppFeedbackCard
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppInlineNotice
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppTileShape
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.LocalSearchTarget
import com.sysadmindoc.alarmclock.ui.components.SearchTarget
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.components.horizontalBleed
import com.sysadmindoc.alarmclock.ui.components.searchTarget
import com.sysadmindoc.alarmclock.ui.components.shareExport
import com.sysadmindoc.alarmclock.ui.components.snoozeLengthLabel
import com.sysadmindoc.alarmclock.ui.components.snoozeLengthShortLabel
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.domain.UpdateCheckPolicy
import com.sysadmindoc.alarmclock.ui.adaptive.shouldUseTwoPaneLayout
import com.sysadmindoc.alarmclock.data.backup.BackupExportWarning
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.backup.BackupImportMode
import com.sysadmindoc.alarmclock.data.backup.BackupImportOptions
import com.sysadmindoc.alarmclock.data.backup.BackupImportPreview
import com.sysadmindoc.alarmclock.data.backup.FossifyImportErrorKind
import com.sysadmindoc.alarmclock.data.backup.FossifyImportException
import com.sysadmindoc.alarmclock.data.backup.FossifyImportPreview
import com.sysadmindoc.alarmclock.data.health.HealthConnectAvailability
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.readiness.TestAlarmProof
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.support.SupportExportFile
import com.sysadmindoc.alarmclock.ui.permissions.PermissionRequestCard
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceInset
import com.sysadmindoc.alarmclock.ui.theme.SurfaceLight
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.service.CoverDisplays
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import com.sysadmindoc.alarmclock.util.AppLanguageManager
import com.sysadmindoc.alarmclock.util.AppLanguageOption
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission
import com.sysadmindoc.alarmclock.util.ManufacturerCompat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class SettingsPaneCategory(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val icon: ImageVector
)

private val settingsPaneCategories = listOf(
    // One outlined family: filled glyphs like the shield and cloud
    // read heavier than the line icons next to them.
    SettingsPaneCategory(
        id = "readiness",
        titleRes = R.string.settings_pane_readiness,
        descriptionRes = R.string.settings_pane_readiness_description,
        icon = Icons.Outlined.Security
    ),
    SettingsPaneCategory(
        id = "defaults",
        titleRes = R.string.settings_pane_defaults,
        descriptionRes = R.string.settings_pane_defaults_description,
        icon = Icons.Outlined.Alarm
    ),
    SettingsPaneCategory(
        id = "integrations",
        titleRes = R.string.settings_pane_integrations,
        descriptionRes = R.string.settings_pane_integrations_description,
        icon = Icons.Outlined.Link
    ),
    SettingsPaneCategory(
        id = "personalization",
        titleRes = R.string.settings_pane_personalization,
        descriptionRes = R.string.settings_pane_personalization_description,
        icon = Icons.Outlined.AutoAwesome
    ),
    SettingsPaneCategory(
        id = "backup",
        titleRes = R.string.settings_pane_backup,
        descriptionRes = R.string.settings_pane_backup_description,
        icon = Icons.Outlined.Backup
    ),
    SettingsPaneCategory(
        id = "utilities",
        titleRes = R.string.settings_pane_utilities,
        descriptionRes = R.string.settings_pane_utilities_description,
        icon = Icons.Outlined.Widgets
    )
)

/** How long the row a search result opened stays tinted. */
private const val SEARCH_TINT_MILLIS = 2_500L

private fun settingsPaneTitle(paneId: String): Int = settingsPaneCategories.first { it.id == paneId }.titleRes

/** A section may hold several cards, so they go in a column: in a box they drew over each other. */
internal fun LazyListScope.settingsItem(
    key: String,
    content: @Composable () -> Unit
) {
    item(key = key) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
        }
    }
}

@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit = {},
    onNavigateToStats: () -> Unit = {},
    onNavigateToStopwatch: () -> Unit = {},
    onNavigateToBedtime: () -> Unit = {},
    onOpenOnboardingChecklist: () -> Unit = {},
    onNavigateToSavedReferences: () -> Unit = {},
    onNavigateToAlarmHelp: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val supportExportResult by viewModel.supportExportResult.collectAsStateWithLifecycle()
    val supportExportBusy by viewModel.supportExportBusy.collectAsStateWithLifecycle()
    val updateCheck by viewModel.updateCheck.collectAsStateWithLifecycle()

    // v1.7.1: Re-check battery-optimisation status whenever the user returns
    // to this screen — most commonly after they bounced out to the system
    // "Battery & device care" page and granted the exemption. Without the
    // resume hook the chip / banner / row would all keep reading "Needs
    // setup" until the user manually navigated away and back.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refreshWakeReadiness()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showDefaultSnoozeMenu by remember { mutableStateOf(false) }
    var showNextAlarmLeadMenu by remember { mutableStateOf(false) }
    var showLiveCountdownMenu by remember { mutableStateOf(false) }
    var showGradualVolumeMenu by remember { mutableStateOf(false) }
    var showAutoSilenceMenu by remember { mutableStateOf(false) }
    var showLowBatteryThresholdMenu by remember { mutableStateOf(false) }
    var showLowBatteryWindowMenu by remember { mutableStateOf(false) }
    var showTemperatureMenu by remember { mutableStateOf(false) }
    var showCalendarLeadMenu by remember { mutableStateOf(false) }
    var showCommuteBaselineMenu by remember { mutableStateOf(false) }
    var showCommuteWeatherMenu by remember { mutableStateOf(false) }
    var showLanguageDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val coverDisplaySettings = remember(context) { ManufacturerCompat.coverDisplaySettings(context) }
    val hasCoverDisplay = remember(context) { coverDisplaySettings != null || CoverDisplays.hasCover(context) }
    var selectedLanguageOption by remember(context) {
        mutableStateOf(AppLanguageManager.currentOption(context))
    }
    val languagePickerSupported = AppLanguageManager.isSupported()
    val screenScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val templateClearedMessage = stringResource(R.string.settings_new_alarm_template_cleared)
    val undoLabel = stringResource(R.string.common_undo)
    val pendingUndo by viewModel.pendingUndo.collectAsStateWithLifecycle()
    val clearedMessage = pendingUndo?.let { stringResource(it.messageRes) }.orEmpty()
    LaunchedEffect(pendingUndo) {
        val cleared = pendingUndo ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = clearedMessage,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undo(cleared) else viewModel.undoShown(cleared)
    }
    val supportBundleSubject = stringResource(R.string.settings_support_bundle_subject)
    val shareSupportBundleTitle = stringResource(R.string.settings_share_support_bundle)
    val crashLogSubject = stringResource(R.string.settings_crash_log_subject)
    val shareCrashLogTitle = stringResource(R.string.settings_share_crash_log)
    val shareUnavailableMessage = stringResource(R.string.settings_share_unavailable)
    // Turning the first-meeting alarm on is inert without calendar access, and
    // nothing else in the app ever asks for it.
    fun hasCalendarAccess() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED
    val calendarRequest = rememberPermissionRequest(
        Manifest.permission.READ_CALENDAR,
        onAllowedInSettings = { viewModel.toggleCalendarAutoAlarm(true) }
    ) {
        viewModel.toggleCalendarAutoAlarm(hasCalendarAccess())
    }
    val healthConnectPermissionContract = remember { viewModel.healthConnectPermissionContract() }
    val requestHealthConnectPermissions: (() -> Unit)? = if (healthConnectPermissionContract != null) {
        val launcher = rememberLauncherForActivityResult(healthConnectPermissionContract) { granted ->
            viewModel.onHealthConnectPermissionsResult(granted)
        }
        ({
            viewModel.requestHealthConnectPermissions { permissions ->
                launcher.launch(permissions)
            }
        })
    } else {
        null
    }
    fun shareSupportExport(
        export: SupportExportFile,
        subject: String = supportBundleSubject,
        chooserTitle: String = shareSupportBundleTitle
    ) {
        if (!context.shareExport(export, subject, chooserTitle)) {
            viewModel.setSupportExportShareFailed()
            Toast.makeText(context, shareUnavailableMessage, Toast.LENGTH_SHORT).show()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
    ) {
        val useTwoPane = shouldUseTwoPaneLayout(maxWidth.value)
        var selectedPaneId by rememberSaveable { mutableStateOf<String?>(null) }
        val selectedPane = settingsPaneCategories.firstOrNull { it.id == selectedPaneId }
            ?: settingsPaneCategories.first()
        val showSettingsHome = !useTwoPane && selectedPaneId == null
        val settingsListState = rememberLazyListState()
        var searchQuery by rememberSaveable { mutableStateOf("") }
        val searchResources = LocalResources.current
        val searchResults = remember(searchQuery, searchResources, hasCoverDisplay) {
            searchSettings(searchQuery, settingsOnThisPhone(hasCoverDisplay), searchResources::getString)
        }
        var openedResult by remember { mutableStateOf<SettingsSearchEntry?>(null) }
        var searchTarget by remember { mutableStateOf<SearchTarget?>(null) }
        val openResult = { entry: SettingsSearchEntry ->
            selectedPaneId = entry.paneId
            openedResult = entry
        }

        // System back from a category goes to the category list, like the
        // header's Settings button, instead of leaving Settings altogether.
        // The results are still there after a look at one of them.
        BackHandler(enabled = showSettingsHome && searchQuery.isNotEmpty()) { searchQuery = "" }
        BackHandler(enabled = !useTwoPane && selectedPaneId != null) { selectedPaneId = null }

        androidx.compose.runtime.LaunchedEffect(useTwoPane, selectedPane.id) {
            if (useTwoPane && openedResult == null) settingsListState.scrollToItem(0)
        }
        LaunchedEffect(openedResult, showSettingsHome) {
            val opened = openedResult ?: return@LaunchedEffect
            if (showSettingsHome) {
                // Back before the tint was gone.
                searchTarget = null
                openedResult = null
                return@LaunchedEffect
            }
            val onScreen = listOfNotNull(opened.labelRes, opened.nearRes).any { label ->
                val target = SearchTarget(searchResources.getString(label))
                searchTarget = target
                settingsListState.scrollTo(target)
            }
            if (!onScreen) settingsListState.scrollToItem(0)
            delay(SEARCH_TINT_MILLIS)
            searchTarget = null
            openedResult = null
        }

        val settingsContent: @Composable (Modifier) -> Unit = { contentModifier ->
            CompositionLocalProvider(LocalSearchTarget provides searchTarget) {
            LazyColumn(
                modifier = contentModifier,
                state = settingsListState,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (useTwoPane) {
                    item(key = "pane-header-${selectedPane.id}") {
                        SettingsPaneHeader(selectedPane, state)
                    }
                } else if (showSettingsHome) {
                    item(key = "settings-hero") {
                        AlarmClockHeroHeader(
                            title = stringResource(R.string.settings_title),
                            subtitle = state.appVersion
                        )
                    }
                    settingsItem("settings-home-search") {
                        SettingsSearchField(searchQuery, onQueryChange = { searchQuery = it })
                    }
                    if (searchQuery.isNotBlank()) {
                        settingsItem("settings-home-results") {
                            AppSurfaceCard {
                                SettingsSearchResults(searchQuery, searchResults, ::settingsPaneTitle, openResult)
                            }
                        }
                    } else {
                    settingsItem("settings-home-readiness") {
                        WakeReadinessSection(
                            state = state,
                            onOpenOnboardingChecklist = onOpenOnboardingChecklist,
                            onFixBattery = viewModel::requestBatteryExemption,
                            onShowStatusIcon = { viewModel.toggleAlarmClockIcon(true) },
                            onPermissionAnswered = viewModel::refreshWakeReadiness,
                            onClearUndecryptableSecrets = viewModel::clearUndecryptableSecrets,
                            onOpenReadiness = { selectedPaneId = "readiness" }
                        )
                    }
                    settingsItem("settings-home-categories") {
                        SettingsCategoryHome(
                            categories = settingsPaneCategories.filterNot { it.id == "readiness" },
                            onSelect = { selectedPaneId = it }
                        )
                    }
                    }
                } else {
                    item(key = "settings-pane-header-${selectedPane.id}") {
                        AlarmClockHeroHeader(
                            title = stringResource(selectedPane.titleRes),
                            subtitle = "",
                            onBack = { selectedPaneId = null },
                            backContentDescription = stringResource(R.string.settings_back_to_settings)
                        )
                    }
                }
            if (!showSettingsHome && selectedPane.id == "readiness") {
            settingsItem("readiness-wake") {
            WakeReadinessSection(
                state = state,
                onOpenOnboardingChecklist = onOpenOnboardingChecklist,
                onFixBattery = viewModel::requestBatteryExemption,
                onShowStatusIcon = { viewModel.toggleAlarmClockIcon(true) },
                onPermissionAnswered = viewModel::refreshWakeReadiness,
                onClearUndecryptableSecrets = viewModel::clearUndecryptableSecrets
            )
            }
            settingsItem("readiness-on-call") {
                OnCallModeSection(state, viewModel)
            }
            settingsItem("readiness-incidents") {
            IncidentTimelineSection(
                timeline = state.incidentTimeline,
                use24Hour = state.settings.is24HourFormat,
                onOpenHelp = onNavigateToAlarmHelp,
                onClearIncidentHistory = viewModel::clearIncidentHistory
            )
            }
            // Android keeps the exit record from 11 on; older versions have nothing to show.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                settingsItem("readiness-exits") {
                    ProcessExitSection(
                        exits = state.processExits,
                        use24Hour = state.settings.is24HourFormat
                    )
                }
            }
            settingsItem("readiness-permissions") {
                PermissionRequestCard(includeNotifications = false)
            }
            settingsItem("readiness-overview") {
                SettingsOverviewRow(state)
            }

            if (state.needsBatteryGuidance || !state.isIgnoringBatteryOptimizations) {
                settingsItem("readiness-battery") {
                    BatteryOptimizationSection(state, viewModel)
                }
            }

            if (hasCoverDisplay) {
                settingsItem("readiness-cover-display") {
                    CoverDisplaySection(coverDisplaySettings)
                }
            }

            settingsItem("readiness-pause") {
                PauseAlarmsSection(state, viewModel)
            }

            settingsItem("readiness-vacation") {
                VacationModeSection(state, viewModel)
            }
            }

            if (!showSettingsHome && selectedPane.id == "defaults") {
            settingsItem("defaults-alarm") {
            SettingsGroup(
                title = stringResource(R.string.settings_alarm_defaults),
                description = stringResource(R.string.settings_alarm_defaults_description)
            ) {
                SettingsToggle(
                    label = stringResource(R.string.format_24h),
                    checked = state.settings.is24HourFormat,
                    supportingText = stringResource(R.string.settings_24h_description),
                    onToggle = viewModel::toggle24Hour
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_alarm_status_icon),
                    checked = state.settings.showAlarmClockIcon,
                    supportingText = stringResource(R.string.settings_alarm_status_icon_description),
                    onToggle = viewModel::toggleAlarmClockIcon
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_hide_public_labels),
                    checked = state.settings.hideAlarmLabelsOnPublicSurfaces,
                    supportingText = stringResource(R.string.settings_hide_public_labels_description),
                    onToggle = viewModel::toggleHideAlarmLabelsOnPublicSurfaces
                )
                SettingsActionRow(
                    label = stringResource(R.string.settings_next_alarm_notification_lead),
                    value = if (state.settings.nextAlarmNotificationEnabled) {
                        nextAlarmNotificationLeadLabel(state.settings.nextAlarmNotificationLeadMinutes)
                    } else {
                        stringResource(R.string.settings_off)
                    },
                    supportingText = stringResource(R.string.settings_next_alarm_notification_lead_description),
                    onClick = { showNextAlarmLeadMenu = true },
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showNextAlarmLeadMenu,
                            onDismissRequest = { showNextAlarmLeadMenu = false }
                        ) {
                            listOf(0, 10, 15, 30, 60, 120, 240, 480).forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text(nextAlarmNotificationLeadLabel(minutes)) },
                                    onClick = {
                                        viewModel.updateNextAlarmNotificationLead(minutes)
                                        showNextAlarmLeadMenu = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.settings_off)) },
                                onClick = {
                                    viewModel.turnOffNextAlarmNotification()
                                    showNextAlarmLeadMenu = false
                                }
                            )
                        }
                    }
                )
                // Live Updates exist from Android 16 on (#83).
                if (Build.VERSION.SDK_INT >= ANDROID_16_API) {
                    SettingsActionRow(
                        label = stringResource(R.string.settings_live_countdown),
                        value = liveCountdownLabel(state.settings.liveCountdownMinutes),
                        supportingText = stringResource(R.string.settings_live_countdown_description),
                        enabled = state.settings.nextAlarmNotificationEnabled,
                        onClick = { showLiveCountdownMenu = true },
                        dropdownMenu = {
                            DropdownMenu(
                                expanded = showLiveCountdownMenu,
                                onDismissRequest = { showLiveCountdownMenu = false }
                            ) {
                                LIVE_COUNTDOWN_CHOICES.forEach { minutes ->
                                    DropdownMenuItem(
                                        text = { Text(liveCountdownLabel(minutes)) },
                                        onClick = {
                                            viewModel.updateLiveCountdown(minutes)
                                            showLiveCountdownMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    )
                }
                SettingsToggle(
                    label = stringResource(R.string.settings_phone_speakers),
                    checked = state.settings.usePhoneSpeakers,
                    supportingText = stringResource(R.string.settings_phone_speakers_description),
                    onToggle = viewModel::togglePhoneSpeakers
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_alarm_volume_lock),
                    checked = state.settings.alarmVolumeLockEnabled,
                    supportingText = stringResource(R.string.settings_alarm_volume_lock_description),
                    onToggle = viewModel::toggleAlarmVolumeLock
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_speak_timer_names),
                    checked = state.settings.speakTimerNames,
                    supportingText = stringResource(R.string.settings_speak_timer_names_description),
                    onToggle = viewModel::toggleSpeakTimerNames
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_flip_snooze),
                    checked = state.settings.flipToSnoozeEnabled,
                    supportingText = stringResource(R.string.settings_flip_snooze_description),
                    onToggle = viewModel::toggleFlipToSnooze
                )

                SettingsActionRow(
                    label = stringResource(R.string.settings_default_snooze),
                    value = snoozeLengthShortLabel(state.settings.defaultSnoozeDuration),
                    supportingText = stringResource(R.string.settings_default_snooze_description),
                    onClick = { showDefaultSnoozeMenu = true },
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showDefaultSnoozeMenu,
                            onDismissRequest = { showDefaultSnoozeMenu = false }
                        ) {
                            // The same lengths the alarm editor offers, up to a day.
                            SnoozeLength.EDITOR_CHOICES.forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text(snoozeLengthLabel(minutes)) },
                                    onClick = {
                                        viewModel.updateDefaultSnooze(minutes)
                                        showDefaultSnoozeMenu = false
                                    }
                                )
                            }
                        }
                    }
                )

                // One-tap snooze lengths shown right under Snooze while an
                // alarm rings, so a longer snooze is one tap away.
                val firingSnoozeChoices = remember(state.settings.firingSnoozeChoices) {
                    SnoozeLength.decodeFiringChoices(state.settings.firingSnoozeChoices)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_snooze_choices),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.settings_snooze_choices_description),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SnoozeLength.FIRING_CHOICE_MENU.forEach { minutes ->
                            AppFilterChip(
                                label = snoozeLengthShortLabel(minutes),
                                selected = minutes in firingSnoozeChoices,
                                onClick = { viewModel.toggleFiringSnoozeChoice(minutes) }
                            )
                        }
                    }
                }

                SettingsActionRow(
                    label = stringResource(R.string.settings_default_volume_ramp),
                    value = formatSeconds(state.settings.defaultGradualVolume),
                    supportingText = stringResource(R.string.settings_default_volume_ramp_description),
                    onClick = { showGradualVolumeMenu = true },
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showGradualVolumeMenu,
                            onDismissRequest = { showGradualVolumeMenu = false }
                        ) {
                            listOf(0, 15, 30, 60, 90, 120, 180, 300).forEach { seconds ->
                                DropdownMenuItem(
                                    text = {
                                        Text(formatSeconds(seconds))
                                    },
                                    onClick = {
                                        viewModel.updateDefaultGradualVolume(seconds)
                                        showGradualVolumeMenu = false
                                    }
                                )
                            }
                        }
                    }
                )

                val hasNewAlarmTemplate = state.settings.newAlarmTemplate.isNotEmpty()
                SettingsActionRow(
                    label = stringResource(R.string.settings_new_alarm_template),
                    value = stringResource(
                        if (hasNewAlarmTemplate) R.string.settings_clear else R.string.settings_new_alarm_template_none
                    ),
                    supportingText = stringResource(
                        if (hasNewAlarmTemplate) {
                            R.string.settings_new_alarm_template_set_description
                        } else {
                            R.string.settings_new_alarm_template_none_description
                        }
                    ),
                    enabled = hasNewAlarmTemplate,
                    onClick = {
                        viewModel.clearNewAlarmTemplate { previous ->
                            screenScope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = templateClearedMessage,
                                    actionLabel = undoLabel,
                                    duration = SnackbarDuration.Short
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    viewModel.restoreNewAlarmTemplate(previous)
                                }
                            }
                        }
                    }
                )

                val savedReferenceCount = remember(state.settings.savedChallengeReferences) {
                    SavedReferences.decode(state.settings.savedChallengeReferences).size
                }
                SettingsActionRow(
                    label = stringResource(R.string.saved_references_title),
                    value = if (savedReferenceCount == 0) {
                        stringResource(R.string.saved_references_none)
                    } else {
                        pluralStringResource(
                            R.plurals.saved_references_count,
                            savedReferenceCount,
                            savedReferenceCount
                        )
                    },
                    supportingText = stringResource(R.string.saved_references_settings_description),
                    onClick = onNavigateToSavedReferences
                )

                SettingsActionRow(
                    label = stringResource(R.string.auto_silence),
                    value = if (state.settings.autoSilenceMinutes == 0) {
                        stringResource(R.string.settings_never)
                    } else {
                        stringResource(R.string.settings_minutes_short, state.settings.autoSilenceMinutes)
                    },
                    supportingText = stringResource(R.string.settings_auto_silence_description),
                    onClick = { showAutoSilenceMenu = true },
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showAutoSilenceMenu,
                            onDismissRequest = { showAutoSilenceMenu = false }
                        ) {
                            listOf(0, 5, 10, 15, 30).forEach { minutes ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (minutes == 0) stringResource(R.string.settings_never)
                                            else pluralStringResource(R.plurals.settings_minutes, minutes, minutes)
                                        )
                                    },
                                    onClick = {
                                        viewModel.updateAutoSilence(minutes)
                                        showAutoSilenceMenu = false
                                    }
                                )
                            }
                        }
                    }
                )

                if (state.settings.autoSilenceMinutes > 0) {
                    SettingsToggle(
                        label = stringResource(R.string.settings_auto_snooze_on_timeout),
                        checked = state.settings.autoSnoozeOnTimeout,
                        supportingText = stringResource(R.string.settings_auto_snooze_on_timeout_description),
                        onToggle = viewModel::toggleAutoSnoozeOnTimeout
                    )
                }

                SettingsToggle(
                    label = stringResource(R.string.settings_low_battery_failsafe),
                    checked = state.settings.lowBatteryFailsafeEnabled,
                    supportingText = stringResource(R.string.settings_low_battery_failsafe_description),
                    onToggle = viewModel::toggleLowBatteryFailsafe
                )

                if (state.settings.lowBatteryFailsafeEnabled) {
                    SettingsActionRow(
                        label = stringResource(R.string.settings_low_battery_threshold),
                        value = stringResource(
                            R.string.settings_low_battery_threshold_value,
                            state.settings.lowBatteryFailsafeThresholdPercent
                        ),
                        onClick = { showLowBatteryThresholdMenu = true },
                        dropdownMenu = {
                            DropdownMenu(
                                expanded = showLowBatteryThresholdMenu,
                                onDismissRequest = { showLowBatteryThresholdMenu = false }
                            ) {
                                com.sysadmindoc.alarmclock.receiver.LowBatteryFailsafePolicy.THRESHOLD_CHOICES.forEach { percent ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(R.string.settings_low_battery_threshold_value, percent))
                                        },
                                        onClick = {
                                            viewModel.updateLowBatteryFailsafeThreshold(percent)
                                            showLowBatteryThresholdMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    )

                    SettingsActionRow(
                        label = stringResource(R.string.settings_low_battery_window),
                        value = stringResource(
                            R.string.settings_low_battery_window_value,
                            state.settings.lowBatteryFailsafeWindowHours
                        ),
                        onClick = { showLowBatteryWindowMenu = true },
                        dropdownMenu = {
                            DropdownMenu(
                                expanded = showLowBatteryWindowMenu,
                                onDismissRequest = { showLowBatteryWindowMenu = false }
                            ) {
                                com.sysadmindoc.alarmclock.receiver.LowBatteryFailsafePolicy.WINDOW_HOUR_CHOICES.forEach { hours ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(R.string.settings_low_battery_window_value, hours))
                                        },
                                        onClick = {
                                            viewModel.updateLowBatteryFailsafeWindowHours(hours)
                                            showLowBatteryWindowMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    )
                }
            }
            }

            settingsItem("defaults-dashboard") {
            SettingsGroup(
                title = stringResource(R.string.settings_dashboard),
                description = stringResource(R.string.settings_dashboard_description)
            ) {
                SettingsToggle(
                    label = stringResource(R.string.show_weather),
                    checked = state.settings.showWeatherOnDashboard,
                    supportingText = stringResource(R.string.settings_show_weather_description),
                    onToggle = viewModel::toggleShowWeather
                )
                SettingsToggle(
                    label = stringResource(R.string.show_calendar),
                    checked = state.settings.showCalendarOnDashboard,
                    supportingText = stringResource(R.string.settings_show_calendar_description),
                    onToggle = viewModel::toggleShowCalendar
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_post_dismiss_summary),
                    checked = state.settings.postDismissSummaryEnabled,
                    supportingText = stringResource(R.string.settings_post_dismiss_summary_description),
                    onToggle = viewModel::togglePostDismissSummary
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_first_meeting_alarm),
                    checked = state.settings.calendarAutoAlarmEnabled,
                    supportingText = if (state.settings.calendarAutoAlarmEnabled) {
                        stringResource(R.string.settings_first_meeting_enabled_description)
                    } else {
                        stringResource(R.string.settings_first_meeting_disabled_description)
                    },
                    onToggle = { enabled ->
                        if (enabled && !hasCalendarAccess()) {
                            calendarRequest()
                        } else {
                            viewModel.toggleCalendarAutoAlarm(enabled)
                        }
                    }
                )
                SettingsActionRow(
                    label = stringResource(R.string.settings_meeting_lead_time),
                    value = stringResource(R.string.settings_minutes_short, state.settings.calendarAutoAlarmMinutesBefore),
                    supportingText = stringResource(R.string.settings_meeting_lead_description),
                    onClick = { showCalendarLeadMenu = true },
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showCalendarLeadMenu,
                            onDismissRequest = { showCalendarLeadMenu = false }
                        ) {
                            listOf(15, 30, 45, 60, 90, 120).forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text(pluralStringResource(R.plurals.settings_minutes, minutes, minutes)) },
                                    onClick = {
                                        viewModel.updateCalendarAutoAlarmMinutes(minutes)
                                        showCalendarLeadMenu = false
                                    }
                                )
                            }
                        }
                    }
                )

                SettingsToggle(
                    label = stringResource(R.string.settings_commute_aware),
                    checked = state.settings.calendarCommuteAwareEnabled,
                    supportingText = stringResource(R.string.settings_commute_aware_description),
                    enabled = state.settings.calendarAutoAlarmEnabled,
                    onToggle = viewModel::toggleCalendarCommuteAware
                )
                SettingsActionRow(
                    label = stringResource(R.string.settings_normal_commute),
                    value = if (state.settings.calendarCommuteBaselineMinutes == 0) {
                        stringResource(R.string.settings_use_lead_time)
                    } else {
                        stringResource(R.string.settings_minutes_short, state.settings.calendarCommuteBaselineMinutes)
                    },
                    supportingText = stringResource(R.string.settings_normal_commute_description),
                    onClick = { showCommuteBaselineMenu = true },
                    enabled = state.settings.calendarCommuteAwareEnabled,
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showCommuteBaselineMenu,
                            onDismissRequest = { showCommuteBaselineMenu = false }
                        ) {
                            listOf(0, 15, 30, 45, 60, 90, 120).forEach { minutes ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (minutes == 0) stringResource(R.string.settings_use_meeting_lead)
                                            else pluralStringResource(R.plurals.settings_minutes, minutes, minutes)
                                        )
                                    },
                                    onClick = {
                                        viewModel.updateCalendarCommuteBaselineMinutes(minutes)
                                        showCommuteBaselineMenu = false
                                    }
                                )
                            }
                        }
                    }
                )

                SettingsActionRow(
                    label = stringResource(R.string.settings_weather_buffer),
                    value = stringResource(R.string.settings_minutes_short, state.settings.calendarCommuteWeatherExtraMinutes),
                    supportingText = stringResource(R.string.settings_weather_buffer_description),
                    onClick = { showCommuteWeatherMenu = true },
                    enabled = state.settings.calendarCommuteAwareEnabled,
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showCommuteWeatherMenu,
                            onDismissRequest = { showCommuteWeatherMenu = false }
                        ) {
                            listOf(0, 10, 15, 20, 30, 45, 60).forEach { minutes ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (minutes == 0) stringResource(R.string.settings_no_weather_buffer)
                                            else pluralStringResource(R.plurals.settings_minutes, minutes, minutes)
                                        )
                                    },
                                    onClick = {
                                        viewModel.updateCalendarCommuteWeatherExtraMinutes(minutes)
                                        showCommuteWeatherMenu = false
                                    }
                                )
                            }
                        }
                    }
                )
                BufferedSettingsTextField(
                    value = state.settings.googleRoutesApiKey,
                    onCommit = viewModel::updateGoogleRoutesApiKey,
                    label = stringResource(R.string.settings_routes_api_key),
                    placeholder = { Text(stringResource(R.string.settings_routes_api_placeholder)) },
                    enabled = state.settings.calendarCommuteAwareEnabled,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
                if (state.settings.calendarCommuteAwareEnabled && state.settings.googleRoutesApiKey.isBlank()) {
                    AppInlineNotice(
                        title = stringResource(R.string.settings_commute_fallback),
                        message = stringResource(R.string.settings_commute_fallback_description),
                        icon = Icons.Default.Cloud,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                SettingsActionRow(
                    label = stringResource(R.string.settings_commute_history),
                    value = stringResource(R.string.settings_clear),
                    supportingText = stringResource(R.string.settings_commute_history_description),
                    onClick = viewModel::clearLearnedCommuteHistory,
                    enabled = state.settings.calendarCommuteAwareEnabled
                )
                SettingsActionRow(
                    label = stringResource(R.string.temperature_unit),
                    value = stringResource(
                        if (state.settings.temperatureUnit == "celsius") R.string.settings_celsius
                        else R.string.settings_fahrenheit
                    ),
                    supportingText = stringResource(R.string.settings_temperature_description),
                    onClick = { showTemperatureMenu = true },
                    dropdownMenu = {
                        DropdownMenu(
                            expanded = showTemperatureMenu,
                            onDismissRequest = { showTemperatureMenu = false }
                        ) {
                            listOf(
                                "fahrenheit" to stringResource(R.string.settings_fahrenheit),
                                "celsius" to stringResource(R.string.settings_celsius)
                            ).forEach { (unit, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        if (unit != state.settings.temperatureUnit) {
                                            viewModel.toggleTemperatureUnit()
                                        }
                                        showTemperatureMenu = false
                                    }
                                )
                            }
                        }
                    }
                )
            }
            }

            settingsItem("defaults-navigation") {
            SettingsGroup(
                title = stringResource(R.string.settings_bottom_navigation),
                description = stringResource(R.string.settings_bottom_navigation_description)
            ) {
                SettingsToggle(
                    label = stringResource(R.string.settings_show_today_tab),
                    checked = state.settings.showDashboardTab,
                    supportingText = stringResource(R.string.settings_show_today_description),
                    onToggle = viewModel::toggleShowDashboardTab
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_show_timer_tab),
                    checked = state.settings.showTimerTab,
                    supportingText = stringResource(R.string.settings_show_timer_description),
                    onToggle = viewModel::toggleShowTimerTab
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_show_world_tab),
                    checked = state.settings.showWorldClockTab,
                    supportingText = stringResource(R.string.settings_show_world_description),
                    onToggle = viewModel::toggleShowWorldClockTab
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_show_news_tab),
                    checked = state.settings.showNewsTab,
                    supportingText = stringResource(R.string.settings_show_news_description),
                    onToggle = viewModel::toggleShowNewsTab
                )
                SettingsToggle(
                    label = stringResource(R.string.settings_radar_tab),
                    checked = state.settings.showRadarEmbed,
                    supportingText = stringResource(R.string.settings_radar_description),
                    onToggle = viewModel::toggleShowRadarEmbed
                )
            }
            }
            }

            if (!showSettingsHome && selectedPane.id == "integrations") {
            settingsItem("integrations-services") {
                IntegrationsSection(state, viewModel)
            }
            settingsItem("integrations-holidays") {
                HolidaysSection(state, viewModel)
            }
            settingsItem("integrations-hue") {
                PhilipsHueSection(state, viewModel)
            }
            settingsItem("integrations-dirigera") {
                IkeaDirigeraSection(state, viewModel)
            }
            settingsItem("integrations-health") {
            HealthConnectSection(
                state = state,
                viewModel = viewModel,
                onRequestPermissions = requestHealthConnectPermissions
            )
            }
            settingsItem("integrations-connections") {
                ConnectionsSection(state)
            }
            }
            if (!showSettingsHome && selectedPane.id == "personalization") {
            settingsItem("personalization") {
                PersonalizationSection(state, viewModel)
            }
            }
            if (!showSettingsHome && selectedPane.id == "backup") {
            settingsItem("backup-restore") {
                BackupRestoreSection(viewModel, is24HourFormat = state.settings.is24HourFormat)
            }
            }

            if (!showSettingsHome && selectedPane.id == "utilities") {
            settingsItem("utilities-shortcuts") {
            SettingsGroup(
                title = null,
                description = stringResource(R.string.settings_utilities_description)
            ) {
                SettingsActionRow(
                    label = stringResource(R.string.settings_language),
                    value = stringResource(selectedLanguageOption.labelRes),
                    supportingText = stringResource(
                        if (languagePickerSupported) {
                            R.string.settings_language_description
                        } else {
                            R.string.settings_language_android_required
                        }
                    ),
                    enabled = languagePickerSupported,
                    onClick = { showLanguageDialog = true }
                )
                HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))
                UtilityShortcutCard(
                    icon = Icons.Default.BarChart,
                    title = stringResource(R.string.settings_alarm_statistics),
                    description = stringResource(R.string.settings_alarm_statistics_description),
                    onClick = onNavigateToStats
                )
                HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))
                UtilityShortcutCard(
                    icon = Icons.Default.Timer,
                    title = stringResource(R.string.nav_stopwatch),
                    description = stringResource(R.string.settings_stopwatch_description),
                    onClick = onNavigateToStopwatch
                )
                HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))
                UtilityShortcutCard(
                    icon = Icons.Default.Bedtime,
                    title = stringResource(R.string.nav_bedtime),
                    description = stringResource(R.string.settings_bedtime_description),
                    onClick = onNavigateToBedtime
                )
                HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))
                UtilityShortcutCard(
                    icon = Icons.Default.NightsStay,
                    title = stringResource(R.string.settings_night_clock),
                    description = stringResource(R.string.settings_night_clock_description),
                    onClick = {
                        val intent = Intent(
                            context,
                            com.sysadmindoc.alarmclock.ui.nightclock.NightClockActivity::class.java
                        )
                        context.startActivity(intent)
                    }
                )
                HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))
                UtilityShortcutCard(
                    icon = Icons.Default.Inventory2,
                    title = stringResource(R.string.settings_export_support_bundle),
                    description = if (supportExportBusy) {
                        stringResource(R.string.settings_packaging_diagnostics)
                    } else {
                        stringResource(R.string.settings_support_bundle_description)
                    },
                    onClick = {
                        if (!supportExportBusy) {
                            screenScope.launch {
                                viewModel.createSupportExport()
                                    .onSuccess { export -> shareSupportExport(export) }
                            }
                        }
                    }
                )
            }
            }

            if (supportExportBusy) {
                settingsItem("utilities-support-progress") {
                AppSurfaceCard(highlighted = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.settings_packaging_export),
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                }
            }

            supportExportResult?.let { status ->
                settingsItem("utilities-support-result") {
                val failed = status.isFailure
                AppFeedbackCard(
                    title = stringResource(
                        if (failed) R.string.settings_support_export_failed else R.string.settings_export_ready
                    ),
                    message = status.text,
                    icon = if (failed) Icons.Default.Warning else Icons.Default.Inventory2,
                    color = if (failed) AccentRed else DismissGreen,
                    onDismiss = viewModel::clearSupportExportResult
                )
                }
            }

            settingsItem("utilities-about") {
            SettingsGroup(
                title = stringResource(R.string.about),
                description = stringResource(R.string.settings_about_description)
            ) {
                SettingsInfo(stringResource(R.string.settings_version), state.appVersion)
                SettingsToggle(
                    label = stringResource(R.string.settings_update_check),
                    checked = state.settings.updateCheckEnabled,
                    supportingText = stringResource(R.string.settings_update_check_description),
                    onToggle = viewModel::toggleUpdateCheck
                )
                UpdateCheckNowRow(
                    lastCheckedMillis = state.settings.updateCheckLastMillis,
                    latestTag = state.settings.updateCheckLatestTag,
                    status = updateCheck,
                    use24Hour = state.settings.is24HourFormat,
                    onCheck = viewModel::checkForUpdateNow
                )
                SettingsInfo(stringResource(R.string.settings_device), state.deviceModel)
                SettingsInfo(stringResource(R.string.settings_android), state.androidVersion)
                SettingsInfo(stringResource(R.string.settings_license), stringResource(R.string.settings_license_value))
                SettingsInfo(stringResource(R.string.settings_source), stringResource(R.string.settings_source_value))
                HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))
                UtilityShortcutCard(
                    icon = Icons.Default.BugReport,
                    title = stringResource(R.string.settings_share_crash_log),
                    description = if (supportExportBusy) {
                        stringResource(R.string.settings_packaging_diagnostics)
                    } else {
                        stringResource(R.string.settings_share_crash_log_description)
                    },
                    onClick = {
                        if (!supportExportBusy) {
                            screenScope.launch {
                                viewModel.createCrashLogExport()
                                    .onSuccess { export ->
                                        shareSupportExport(
                                            export = export,
                                            subject = crashLogSubject,
                                            chooserTitle = shareCrashLogTitle
                                        )
                                    }
                            }
                        }
                    }
                )
            }
            }
            }

            item(key = "settings-bottom-spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
        }
        }

        if (useTwoPane) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                SettingsPaneRail(
                    // The results take the place of the groups.
                    categories = if (searchQuery.isBlank()) settingsPaneCategories else emptyList(),
                    selectedId = selectedPane.id,
                    onSelect = { selectedPaneId = it },
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    searchResults = searchResults,
                    onOpenResult = openResult,
                    state = state,
                    modifier = Modifier
                        .widthIn(min = 248.dp, max = 304.dp)
                        .fillMaxHeight()
                )
                settingsContent(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            settingsContent(
                Modifier
                    .fillMaxSize()
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.settings_language_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppLanguageOption.entries.forEach { option ->
                        AppLanguageOptionRow(
                            label = stringResource(option.labelRes),
                            selected = selectedLanguageOption == option,
                            onSelect = {
                                selectedLanguageOption = option
                                AppLanguageManager.setOption(context, option)
                                showLanguageDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                AppTextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsCategoryHome(
    categories: List<SettingsPaneCategory>,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.settings_preferences),
            color = TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        AppSurfaceCard(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 12.dp,
                vertical = 4.dp
            )
        ) {
            categories.forEachIndexed { index, category ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onSelect(category.id) }
                        .padding(horizontal = 4.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = category.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = stringResource(category.titleRes),
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (index < categories.lastIndex) {
                    HorizontalDivider(color = TextMuted.copy(alpha = 0.16f))
                }
            }
        }
    }
}

@Composable
private fun SettingsPaneHeader(
    category: SettingsPaneCategory,
    state: SettingsUiState
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppSectionTitle(
            title = stringResource(category.titleRes),
            description = stringResource(category.descriptionRes),
            action = {
                AppStatusChip(
                    label = state.appVersion,
                    icon = Icons.Default.AutoAwesome
                )
            }
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppStatusChip(
                label = stringResource(
                    if (state.isIgnoringBatteryOptimizations) {
                        R.string.settings_battery_protected
                    } else {
                        R.string.settings_battery_setup_needed
                    }
                ),
                icon = if (state.isIgnoringBatteryOptimizations) Icons.Default.CheckCircle else Icons.Default.BatteryAlert,
                color = if (state.isIgnoringBatteryOptimizations) DismissGreen else SnoozeYellow
            )
            AppStatusChip(
                label = stringResource(category.titleRes),
                icon = category.icon,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun SettingsPaneRail(
    categories: List<SettingsPaneCategory>,
    selectedId: String,
    onSelect: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchResults: List<SettingsSearchEntry>,
    onOpenResult: (SettingsSearchEntry) -> Unit,
    state: SettingsUiState,
    modifier: Modifier = Modifier
) {
    val categoriesDescription = stringResource(R.string.settings_categories_accessibility)
    val selectedDescription = stringResource(R.string.common_selected)
    val notSelectedDescription = stringResource(R.string.common_not_selected)
    AppSurfaceCard(
        modifier = modifier.semantics {
            contentDescription = categoriesDescription
        },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                color = TextPrimary,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.settings_choose_group_hint),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppStatusChip(
                    label = stringResource(
                        if (state.isIgnoringBatteryOptimizations) {
                            R.string.settings_protected
                        } else {
                            R.string.settings_setup_needed
                        }
                    ),
                    icon = if (state.isIgnoringBatteryOptimizations) Icons.Default.CheckCircle else Icons.Default.BatteryAlert,
                    color = if (state.isIgnoringBatteryOptimizations) DismissGreen else SnoozeYellow
                )
                AppStatusChip(
                    label = state.appVersion,
                    icon = Icons.Default.AutoAwesome
                )
            }

            SettingsSearchField(searchQuery, onSearchQueryChange)

            HorizontalDivider(color = TextMuted.copy(alpha = 0.14f))

            if (searchQuery.isNotBlank()) {
                SettingsSearchResults(searchQuery, searchResults, ::settingsPaneTitle, onOpenResult)
            }
            categories.forEach { category ->
                val selected = category.id == selectedId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onSelect(category.id) }
                        .semantics {
                            this.selected = selected
                            stateDescription = if (selected) selectedDescription else notSelectedDescription
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    } else {
                        SurfaceLight.copy(alpha = 0.52f)
                    },
                    border = BorderStroke(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            BorderSubtle
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = category.icon,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.primary else TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = stringResource(category.titleRes),
                                color = TextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                            Text(
                                text = stringResource(category.descriptionRes),
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsGroup(
    // Null when the pane header already says it; a repeat right under it is noise.
    title: String?,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) AppSectionTitle(title = title)
        AppSurfaceCard(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = SettingsGroupInset,
                vertical = 8.dp
            )
        ) {
            content()
        }
    }
}

// Bare content (text, fields, notices, filled boxes) sits at the card's
// inset. Transparent rows reach back out by exactly their own inset, so the
// press highlight nearly fills the card and the label and switch line up with
// the bare content. Every card that holds rows pads more than the bleed.
private val SettingsGroupInset = 16.dp
private val SettingsRowInset = 12.dp

@Composable
internal fun SettingsToggle(
    label: String,
    checked: Boolean,
    supportingText: String? = null,
    enabled: Boolean = true,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier
            .horizontalBleed(SettingsRowInset)
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .searchTarget(label)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onToggle
            ),
        shape = RoundedCornerShape(10.dp),
        color = androidx.compose.ui.graphics.Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsRowInset, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    color = if (enabled) TextPrimary else TextMuted,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!supportingText.isNullOrBlank()) {
                    Text(
                        supportingText,
                        color = if (enabled) TextSecondary else TextMuted,
                        // These sentences explain what the toggle does, so they
                        // wrap in full. Any line cap cut some of them off on
                        // narrow phones and at larger font sizes.
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(modifier = Modifier.size(12.dp))
            Switch(
                modifier = Modifier.clearAndSetSemantics { },
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                colors = appSwitchColors()
            )
        }
    }
}

@Composable
internal fun SettingsActionRow(
    label: String,
    value: String,
    supportingText: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    dropdownMenu: @Composable () -> Unit = {}
) {
    Surface(
        modifier = Modifier
            .horizontalBleed(SettingsRowInset)
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .searchTarget(label)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = androidx.compose.ui.graphics.Color.Transparent
    ) {
        Column(
            modifier = Modifier.padding(horizontal = SettingsRowInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    label,
                    color = if (enabled) TextPrimary else TextMuted,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Box {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            value,
                            color = if (enabled) MaterialTheme.colorScheme.primary else TextMuted,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = if (enabled) TextMuted else TextMuted.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    dropdownMenu()
                }
            }
            if (!supportingText.isNullOrBlank()) {
                Text(
                    supportingText,
                    color = if (enabled) TextSecondary else TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private const val ANDROID_16_API = 36

/** Off, 15 and 30 minutes, every hour up to 12, then 18 and 24 hours (#83). */
internal val LIVE_COUNTDOWN_CHOICES: List<Int> =
    listOf(0, 15, 30) + (1..12).map { it * 60 } + listOf(18 * 60, 24 * 60)

@Composable
private fun liveCountdownLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.settings_off)
    minutes % 60 == 0 -> pluralStringResource(R.plurals.settings_hours, minutes / 60, minutes / 60)
    else -> pluralStringResource(R.plurals.settings_minutes, minutes, minutes)
}

@Composable
private fun nextAlarmNotificationLeadLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.settings_next_alarm_notification_always)
    minutes % 60 == 0 -> pluralStringResource(
        R.plurals.settings_next_alarm_notification_hours_before, minutes / 60, minutes / 60
    )
    else -> pluralStringResource(
        R.plurals.settings_next_alarm_notification_minutes_before, minutes, minutes
    )
}

private val AppLanguageOption.labelRes: Int
    get() = when (this) {
        AppLanguageOption.SYSTEM_DEFAULT -> R.string.settings_language_system_default
        AppLanguageOption.ENGLISH -> R.string.settings_language_english
        AppLanguageOption.JAPANESE -> R.string.settings_language_japanese
    }

@Composable
private fun AppLanguageOptionRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(
            text = label,
            color = TextPrimary,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@Composable
internal fun SettingsInfo(label: String, description: String) {
    // Filled with SurfaceInset so the box shows on the card; a SurfaceCard
    // tint disappeared and left the label looking oddly indented.
    Surface(
        modifier = Modifier.searchTarget(label),
        shape = AppTileShape,
        color = SurfaceInset
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
            Text(description, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** "Check now", what the last answer was and when it came. */
@Composable
internal fun UpdateCheckNowRow(
    lastCheckedMillis: Long,
    latestTag: String,
    status: UpdateCheckUiState,
    use24Hour: Boolean,
    onCheck: () -> Unit,
    installedVersion: String = BuildConfig.VERSION_NAME
) {
    val uriHandler = LocalUriHandler.current
    val updateReady = UpdateCheckPolicy.isNewer(latestTag, installedVersion)
    val result = when {
        status == UpdateCheckUiState.CHECKING -> stringResource(R.string.settings_update_checking)
        status == UpdateCheckUiState.NO_ANSWER -> stringResource(R.string.settings_update_no_answer)
        lastCheckedMillis <= 0L -> stringResource(R.string.settings_update_not_checked)
        updateReady -> stringResource(
            R.string.settings_update_available,
            UpdateCheckPolicy.displayVersion(latestTag)
        )
        else -> stringResource(R.string.settings_update_latest)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(result, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
            if (lastCheckedMillis > 0L) {
                Text(
                    stringResource(
                        R.string.settings_update_last_checked,
                        formatIncidentTimestamp(lastCheckedMillis, use24Hour)
                    ),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        AppTextButton(onClick = onCheck, enabled = status != UpdateCheckUiState.CHECKING) {
            Text(stringResource(R.string.settings_update_check_now))
        }
    }
    if (updateReady) {
        AppTextButton(
            onClick = { runCatching { uriHandler.openUri(UpdateCheckPolicy.releasePageUrl(latestTag)) } }
        ) {
            Text(stringResource(R.string.settings_update_open_release))
        }
    }
}

@Composable
private fun UtilityShortcutCard(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    // A row like SettingsActionRow, not a bordered card: it already sits in
    // the group's card, and a card inside a card read as two levels of nesting.
    Surface(
        modifier = Modifier
            .horizontalBleed(SettingsRowInset)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .searchTarget(title)
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = androidx.compose.ui.graphics.Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsRowInset, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                    Text(description, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
        }
    }
}

@Composable
internal fun dashboardSummary(state: SettingsUiState): String {
    val base = when {
        state.settings.showWeatherOnDashboard && state.settings.showCalendarOnDashboard ->
            stringResource(R.string.settings_dashboard_weather_calendar)
        state.settings.showWeatherOnDashboard -> stringResource(R.string.settings_dashboard_weather_only)
        state.settings.showCalendarOnDashboard -> stringResource(R.string.settings_dashboard_calendar_only)
        else -> stringResource(R.string.settings_dashboard_minimal)
    }
    return if (state.settings.calendarAutoAlarmEnabled) {
        stringResource(R.string.settings_dashboard_auto_alarm, base)
    } else {
        base
    }
}

@Composable
internal fun incidentLabel(type: String?): String {
    val res = when (type) {
        AlarmIncidentEvent.TYPE_SCHEDULE -> R.string.settings_incident_type_schedule
        AlarmIncidentEvent.TYPE_BROADCAST -> R.string.settings_incident_type_broadcast
        AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE -> R.string.settings_incident_type_foreground_service
        AlarmIncidentEvent.TYPE_FOREGROUND_PROMOTION -> R.string.settings_incident_type_foreground_promotion
        AlarmIncidentEvent.TYPE_NOTIFICATION -> R.string.settings_incident_type_notification
        AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH -> R.string.settings_incident_type_activity_launch
        AlarmIncidentEvent.TYPE_AUDIO -> R.string.settings_incident_type_audio
        AlarmIncidentEvent.TYPE_USER_ACTION -> R.string.settings_incident_type_user_action
        AlarmIncidentEvent.TYPE_AUTO_SILENCE -> R.string.settings_incident_type_auto_silence
        AlarmIncidentEvent.TYPE_WAKE_CONFIRM -> R.string.settings_incident_type_wake_confirm
        else -> null
    }
    if (res != null) return stringResource(res)
    if (type.isNullOrBlank()) return stringResource(R.string.settings_incident_status_unknown)
    // A type added later without a string still reads as words.
    return type
        .replace('_', ' ')
        .lowercase(Locale.US)
        .replaceFirstChar { it.titlecase(Locale.US) }
}

@Composable
internal fun incidentStatusLabel(status: String?): String = stringResource(
    when (status) {
        AlarmIncidentEvent.STATUS_REQUESTED -> R.string.settings_incident_status_requested
        AlarmIncidentEvent.STATUS_RECEIVED -> R.string.settings_incident_status_received
        AlarmIncidentEvent.STATUS_SUCCEEDED -> R.string.settings_incident_status_succeeded
        AlarmIncidentEvent.STATUS_FAILED -> R.string.settings_incident_status_failed
        AlarmIncidentEvent.STATUS_SKIPPED -> R.string.settings_incident_status_skipped
        else -> R.string.settings_incident_status_unknown
    }
)

@Composable
internal fun formatIncidentTimestamp(eventAt: Long?, use24Hour: Boolean): String {
    if (eventAt == null || eventAt <= 0L) return stringResource(R.string.settings_time_unknown)
    val locale = LocalConfiguration.current.locales[0]
    val pattern = AlarmTimeFormatter.dateTimePattern("MMMd", "MMM d, ", use24Hour, locale)
    return DateTimeFormatter.ofPattern(pattern, locale)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(eventAt))
}

@Composable
internal fun formatIncidentElapsed(elapsedMs: Long?): String {
    if (elapsedMs == null) return stringResource(R.string.settings_no_schedule_delta)
    val absoluteSeconds = kotlin.math.abs(elapsedMs) / 1000L
    if (absoluteSeconds < 60L) return stringResource(R.string.settings_within_minute_schedule)
    val totalMinutes = absoluteSeconds / 60L
    val hours = (totalMinutes / 60L).toInt()
    val minutes = (totalMinutes % 60L).toInt()
    // "12 hr 15 min" instead of "735 min": a scheduling event usually lands
    // hours before the alarm time.
    val duration = when {
        hours > 0 && minutes > 0 -> stringResource(R.string.settings_incident_duration_hours_minutes, hours, minutes)
        hours > 0 -> stringResource(R.string.settings_incident_duration_hours, hours)
        else -> stringResource(R.string.settings_incident_duration_minutes, minutes)
    }
    return stringResource(
        if (elapsedMs < 0L) R.string.settings_incident_before_alarm else R.string.settings_incident_after_alarm,
        duration
    )
}

internal fun requiresLocalNetworkAccess(state: SettingsUiState): Boolean {
    if (!LocalNetworkPermission.isRuntimeRequired()) return false
    return state.settings.hueBridgeIp.isNotBlank() ||
        state.settings.dirigeraHubIp.isNotBlank() ||
        LocalNetworkPermission.isLikelyLocalEndpoint(state.settings.webhookUrl) ||
        (state.settings.homeAssistantEnabled &&
            LocalNetworkPermission.isLikelyLocalEndpoint(state.settings.homeAssistantBaseUrl))
}

@Composable
internal fun formatWebhookDeliveryStatus(settings: AppSettings): String? {
    val status = settings.webhookLastDeliveryStatus.takeIf { it.isNotBlank() } ?: return null
    val locale = LocalConfiguration.current.locales[0]
    val timestamp = settings.webhookLastDeliveryAtMillis.takeIf { it > 0 }
        ?.let {
            Instant.ofEpochMilli(it)
                .atZone(ZoneId.systemDefault())
                .format(
                    DateTimeFormatter.ofLocalizedDateTime(
                        java.time.format.FormatStyle.MEDIUM,
                        java.time.format.FormatStyle.SHORT
                    ).withLocale(locale)
                )
        } ?: stringResource(R.string.settings_recently)
    return stringResource(R.string.settings_last_delivery, timestamp, status)
}

/** [onFinished] gets a changed value once the field is left, not on every keystroke. */
@Composable
internal fun BufferedSettingsTextField(
    value: String,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    transformInput: (String) -> String = { it },
    label: String,
    placeholder: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    isError: Boolean = false,
    supportingText: @Composable (() -> Unit)? = null,
    commitDelayMillis: Long = if (singleLine) 220 else 350,
    onFinished: (String) -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    var draft by rememberSaveable { mutableStateOf(value) }
    var isFocused by remember { mutableStateOf(false) }
    var beforeEditing by remember { mutableStateOf(value) }
    val noKeyChosen = keyboardOptions.imeAction == ImeAction.Unspecified ||
        keyboardOptions.imeAction == ImeAction.Default
    val effectiveKeyboardOptions = if (singleLine && noKeyChosen) {
        keyboardOptions.copy(imeAction = ImeAction.Done)
    } else {
        keyboardOptions
    }

    LaunchedEffect(value, isFocused) {
        if (!isFocused && draft != value) {
            draft = value
        }
    }

    LaunchedEffect(draft, value, commitDelayMillis) {
        if (draft != value) {
            delay(commitDelayMillis)
            if (draft != value) {
                onCommit(draft)
            }
        }
    }

    OutlinedTextField(
        value = draft,
        onValueChange = { draft = transformInput(it) },
        enabled = enabled,
        label = { Text(label) },
        placeholder = placeholder,
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = modifier.searchTarget(label).onFocusChanged { focusState ->
            val lostFocus = isFocused && !focusState.isFocused
            if (!isFocused && focusState.isFocused) beforeEditing = draft
            isFocused = focusState.isFocused
            if (lostFocus && draft != value) {
                onCommit(draft)
            }
            if (lostFocus && draft != beforeEditing) onFinished(draft)
        },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        isError = isError,
        supportingText = supportingText,
        visualTransformation = visualTransformation,
        keyboardOptions = effectiveKeyboardOptions,
        keyboardActions = KeyboardActions(
            onDone = {
                if (draft != value) {
                    onCommit(draft)
                }
                focusManager.clearFocus()
            }
        )
    )
}

@Composable
internal fun DateField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val onClickDescription = stringResource(R.string.settings_change_date, label.lowercase())
    val fieldDescription = stringResource(R.string.settings_date_field_description, label, value)
    Box(
        modifier = modifier
            .searchTarget(label)
            .background(
                color = SurfaceCard.copy(alpha = 0.8f),
                shape = RoundedCornerShape(10.dp)
            )
            .border(1.dp, TextMuted.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                onClickLabel = onClickDescription,
                role = Role.Button,
                onClick = onClick
            )
            // Merge the label + value into one actionable announcement so TalkBack
            // reads "Starts: Jun 14, 2026, button" instead of two separate nodes.
            .semantics(mergeDescendants = true) { contentDescription = fieldDescription }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = TextMuted, style = MaterialTheme.typography.bodySmall)
            Text(value, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun formatSeconds(totalSeconds: Int): String {
    if (totalSeconds == 0) return stringResource(R.string.settings_off)
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return when {
        m == 0 -> stringResource(R.string.settings_seconds_value, s)
        s == 0 -> stringResource(R.string.settings_minutes_short, m)
        else -> stringResource(R.string.settings_minutes_seconds_value, m, s)
    }
}
