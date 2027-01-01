@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.alarmlist

import com.sysadmindoc.alarmclock.ui.alarmedit.toAlarmChallengeSummary
import androidx.compose.ui.res.pluralStringResource
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import com.sysadmindoc.alarmclock.ui.adaptive.shouldUseTwoPaneLayout
import com.sysadmindoc.alarmclock.ui.alarmlist.components.SwipeableAlarmCard
import com.sysadmindoc.alarmclock.domain.OneOffRing
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppReveal
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.ui.components.AppEmptyState
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppInlineNotice
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppTimePickerDialog
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.share.ShareAlarmDialog
import com.sysadmindoc.alarmclock.ui.share.privateDetailLabelRes
import com.sysadmindoc.alarmclock.ui.templates.TemplatePickerSheet
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.ClockTimeSmall
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.LocalAppShapeTokens
import com.sysadmindoc.alarmclock.ui.theme.LocalMotionEnabled
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceMedium
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(
    onAddAlarm: () -> Unit,
    onEditAlarm: (Long) -> Unit,
    onOpenSettings: () -> Unit = {},
    viewModel: AlarmListViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val motionEnabled = LocalMotionEnabled.current
    var showTemplates by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    // v1.7.1: Prominent (non-tucked) YouTube download entry. The user can
    // build up an alarm-sound library without first creating an alarm.
    // Saveable: a rotation used to close the dialog while the download it
    // started carried on in the ViewModel.
    var showYouTubeDialog by rememberSaveable { mutableStateOf(false) }
    val youTubeAvailable = com.sysadmindoc.alarmclock.ui.components.isYouTubeDownloaderAvailable()

    // "Pause until a date": the alarm whose picker is open. Its id survives a
    // rotation, and the alarm itself is read back from the list.
    var pauseAlarmId by rememberSaveable { mutableStateOf<Long?>(null) }
    state.alarms.firstOrNull { it.id == pauseAlarmId }?.let { pausing ->
        AlarmPauseDatePicker(
            alarm = pausing,
            onPick = { date ->
                viewModel.pauseAlarmUntil(pausing, date)
                pauseAlarmId = null
            },
            onDismiss = { pauseAlarmId = null }
        )
    }

    var changingRingId by rememberSaveable { mutableStateOf<Long?>(null) }
    state.alarms.firstOrNull { it.id == changingRingId }?.let { changing ->
        val shown = OneOffRing.nextRingTime(changing)
        AppTimePickerDialog(
            title = stringResource(R.string.alarm_list_change_next_ring_title),
            hour = shown.hour,
            minute = shown.minute,
            is24Hour = state.is24HourFormat,
            onPick = { hour, minute ->
                viewModel.changeNextRing(changing, LocalTime.of(hour, minute))
                changingRingId = null
            },
            onDismiss = { changingRingId = null }
        )
    }

    var shareAlarmId by rememberSaveable { mutableStateOf<Long?>(null) }
    state.alarms.firstOrNull { it.id == shareAlarmId }?.let { sharing ->
        ShareAlarmDialog(
            alarm = sharing,
            onShare = { shared ->
                shareAlarmId = null
                shareAlarm(context, shared, state.is24HourFormat)
            },
            onDismiss = { shareAlarmId = null }
        )
    }
    val requestShare: (Alarm) -> Unit = { alarm ->
        if (alarm.privateDetailLabelRes().isEmpty()) {
            shareAlarm(context, alarm, state.is24HourFormat)
        } else {
            shareAlarmId = alarm.id
        }
    }

    var statsAlarmLabel by remember { mutableStateOf<String?>(null) }
    val alarmStats by viewModel.alarmStats.collectAsStateWithLifecycle()
    if (statsAlarmLabel != null && alarmStats != null) {
        val stats = alarmStats!!
        AlertDialog(
            onDismissRequest = { statsAlarmLabel = null; viewModel.clearAlarmStats() },
            confirmButton = {
                AppTextButton(onClick = { statsAlarmLabel = null; viewModel.clearAlarmStats() }) {
                    Text(stringResource(R.string.common_close))
                }
            },
            title = { Text(statsAlarmLabel ?: stringResource(R.string.alarmlist_alarm_history)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.alarm_list_stats_window),
                        color = TextMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    if (stats.fireCount == 0) {
                        // A brand-new (or recently-cleared) alarm has nothing to
                        // report yet — frame it rather than dumping all-zero stats.
                        Text(
                            stringResource(R.string.alarm_list_stats_empty),
                            color = TextSecondary
                        )
                    } else {
                        Text(pluralStringResource(R.plurals.alarm_list_stats_fired, stats.fireCount, stats.fireCount))
                        val statsLocale = LocalConfiguration.current.locales[0]
                        Text(
                            stringResource(
                                R.string.alarm_list_stats_avg_snoozes,
                                String.format(statsLocale, "%.1f", stats.avgSnoozesPerFire)
                            )
                        )
                        Text(stringResource(R.string.alarm_list_stats_avg_dismiss, stats.avgDismissTimeSec))
                        if (stats.missedCount > 0) {
                            Text(
                                stringResource(R.string.alarm_list_stats_missed, stats.missedCount),
                                color = AccentRed
                            )
                        }
                    }
                }
            }
        )
    }

    if (showTemplates) {
        TemplatePickerSheet(
            is24Hour = state.is24HourFormat,
            onSelect = { template ->
                viewModel.createFromTemplate(template)
                showTemplates = false
            },
            onDismiss = { showTemplates = false }
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = androidx.compose.runtime.rememberCoroutineScope()
    val listState = rememberLazyListState()
    var draggingAlarmId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetPx by remember { mutableStateOf(0f) }
    var selectedAlarmId by rememberSaveable { mutableStateOf<Long?>(null) }
    // Read here: the snackbar itself is shown from a coroutine.
    val savedToneTemplate = stringResource(R.string.alarmlist_saved_tone)
    val savedToneMessage = { title: String -> savedToneTemplate.format(title) }
    val testRefusedMessage = stringResource(R.string.alarm_test_refused_ringing)
    val testFailedMessage = stringResource(R.string.alarm_test_failed)
    val testNow = { alarm: Alarm ->
        val message = when (AlarmTestRun.start(context, alarm.id)) {
            AlarmTestRun.StartResult.STARTED -> null
            AlarmTestRun.StartResult.ALARM_RINGING -> testRefusedMessage
            AlarmTestRun.StartResult.FAILED -> testFailedMessage
        }
        if (message != null) {
            snackbarScope.launch {
                snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
            }
        }
    }

    // Outside the visibility check on purpose: a download started here keeps
    // running after the dialog closes, and its result still has to arrive.
    com.sysadmindoc.alarmclock.ui.components.YouTubeDownloadResults(
        onDownloaded = { savedTitle ->
            showYouTubeDialog = false
            snackbarScope.launch {
                snackbarHostState.showSnackbar(
                    savedToneMessage(savedTitle),
                    duration = SnackbarDuration.Long
                )
            }
        },
        onError = { msg ->
            showYouTubeDialog = false
            snackbarScope.launch {
                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Long)
            }
        }
    )

    if (showYouTubeDialog) {
        com.sysadmindoc.alarmclock.ui.components.YouTubeDownloadDialog(
            onDismiss = { showYouTubeDialog = false }
        )
    }

    LaunchedEffect(Unit) {
        viewModel.feedbackEvents.collect { message ->
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    val deletedCount = state.undoAlarms.size
    val alarmDeletedMessage = if (deletedCount > 1) {
        pluralStringResource(R.plurals.alarmlist_alarms_deleted, deletedCount, deletedCount)
    } else {
        stringResource(R.string.alarmlist_alarm_deleted)
    }
    val undoLabel = stringResource(R.string.common_undo)
    LaunchedEffect(state.undoAlarms) {
        if (state.undoAlarms.isEmpty()) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = alarmDeletedMessage,
            actionLabel = undoLabel,
            // A bulk delete gets the longer window, it has more to lose.
            duration = if (deletedCount > 1) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoDelete()
        } else {
            viewModel.confirmDelete()
        }
    }

    val skipUndo by viewModel.skipUndo.collectAsStateWithLifecycle()
    LaunchedEffect(skipUndo) {
        val skipped = skipUndo ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = skipped.message,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoSkip(skipped)
        } else {
            viewModel.skipUndoShown(skipped)
        }
    }

    val ringChange by viewModel.ringChange.collectAsStateWithLifecycle()
    LaunchedEffect(ringChange) {
        val changed = ringChange ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = changed.message,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoRingChange(changed)
        } else {
            viewModel.ringChangeShown(changed)
        }
    }

    val searchContext = LocalContext.current
    val filteredAlarms = remember(state.alarms, searchQuery, searchContext, state.is24HourFormat) {
        state.alarms
            .filter { alarm ->
                searchQuery.isBlank() || alarm.matchesSearch(searchQuery, searchContext, state.is24HourFormat)
            }
    }
    val visibleAlarmIds = filteredAlarms.map { it.id }
    val currentVisibleAlarmIds by rememberUpdatedState(visibleAlarmIds)
    val canReorderAlarms = !state.isSelectionMode && filteredAlarms.size > 1
    // Counts hidden alarms too: a filter or a search that leaves a few must
    // not take away the row that clears it.
    val showSearch = state.totalAlarms > 3 || searchQuery.isNotBlank()

    Scaffold(
        containerColor = SurfaceDark,
        // v1.7.1: Skip the inner Scaffold's default system insets — the outer
        // AppNavigation Scaffold already paddings NavHost with the bottom-nav
        // inset. Without this, both scaffolds compete for the same insets and
        // the alarm list stops well short of the floating nav.
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AppReveal(visible = state.isSelectionMode) {
                SelectionActionBar(
                    selectedCount = state.selectedIds.size,
                    totalCount = filteredAlarms.size,
                    onSelectAll = { viewModel.selectMany(filteredAlarms.map { it.id }.toSet()) },
                    onClearSelection = viewModel::clearSelection,
                    onDeleteSelected = viewModel::deleteSelected,
                    onEnableSelected = viewModel::enableSelected,
                    onDisableSelected = viewModel::disableSelected
                )
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val useTwoPane = !state.isSelectionMode && shouldUseTwoPaneLayout(maxWidth.value)
                val selectedAlarm = filteredAlarms.firstOrNull { it.id == selectedAlarmId }

                LaunchedEffect(useTwoPane, filteredAlarms) {
                    if (!useTwoPane || filteredAlarms.isEmpty()) {
                        selectedAlarmId = null
                    } else if (filteredAlarms.none { it.id == selectedAlarmId }) {
                        selectedAlarmId = filteredAlarms.first().id
                    }
                }

                val alarmListContent: LazyListScope.() -> Unit = {
                item {
                    AlarmHeader(
                        remainingTime = state.remainingTime,
                        hasAlarms = state.nextAlarm != null,
                        alarmCount = state.totalAlarms,
                        vacationActive = state.vacationActive,
                        pausedUntilMillis = state.pausedUntilMillis,
                        onResumeAlarms = viewModel::resumeAlarms,
                        sortLabel = when (state.sortOrder) {
                            AlarmSortOrder.TIME -> stringResource(R.string.alarmlist_sort_by_time)
                            AlarmSortOrder.MANUAL -> stringResource(R.string.alarmlist_manual_order)
                            AlarmSortOrder.CREATED -> stringResource(R.string.alarmlist_newest_first)
                            AlarmSortOrder.ENABLED_FIRST -> stringResource(R.string.alarmlist_active_first)
                        },
                        onCycleSort = viewModel::cycleSortOrder,
                    )
                }

                if (state.groups.any { it.isNotBlank() } || state.selectedProfile != null || showSearch) {
                    item {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (state.groups.any { it.isNotBlank() }) {
                                GroupFilterRow(
                                    title = stringResource(R.string.alarm_list_groups),
                                    groups = state.groups.filter { it.isNotBlank() },
                                    selectedGroup = state.selectedGroup,
                                    onSelectGroup = viewModel::selectGroup
                                )
                            }

                            if (state.profiles.any { it.isNotBlank() }) {
                                GroupFilterRow(
                                    title = stringResource(R.string.alarm_list_profiles),
                                    groups = state.profiles.filter { it.isNotBlank() },
                                    selectedGroup = state.selectedProfile,
                                    onSelectGroup = viewModel::selectProfile
                                )
                            }

                            if (showSearch) {
                                AppSurfaceCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        placeholder = { Text(stringResource(R.string.alarm_list_search_placeholder)) },
                                        leadingIcon = { Icon(Icons.Default.Search, null, tint = TextMuted) },
                                        trailingIcon = {
                                            if (searchQuery.isNotBlank()) {
                                                IconButton(onClick = { searchQuery = "" }) {
                                                    Icon(
                                                        Icons.Default.Clear,
                                                        stringResource(R.string.alarmlist_clear_search),
                                                        tint = TextMuted
                                                    )
                                                }
                                            }
                                        },
                                        colors = appOutlinedTextFieldColors(),
                                        shape = AppInputShape,
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                when {
                    state.totalAlarms == 0 -> {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 320.dp)
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AppSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                    AppEmptyState(
                                        icon = Icons.Default.AlarmAdd,
                                        title = stringResource(R.string.alarm_list_empty_title),
                                        description = stringResource(R.string.alarm_list_empty_description),
                                        footer = {
                                            AlarmListEmptyActions(
                                                onAddAlarm = onAddAlarm,
                                                onBrowseTemplates = { showTemplates = true }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    filteredAlarms.isEmpty() -> {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 320.dp)
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AppSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                    AppEmptyState(
                                        icon = Icons.Default.Search,
                                        title = stringResource(
                                            if (searchQuery.isBlank()) R.string.alarm_list_filter_empty_title
                                            else R.string.alarm_list_no_matches_title
                                        ),
                                        description = stringResource(
                                            if (searchQuery.isBlank()) R.string.alarm_list_filter_empty_description
                                            else R.string.alarm_list_no_matches_description
                                        ),
                                        footer = {
                                            AppTextButton(
                                                onClick = {
                                                    searchQuery = ""
                                                    viewModel.selectGroup(null)
                                                    viewModel.selectProfile(null)
                                                }
                                            ) {
                                                Text(stringResource(R.string.alarm_list_clear_filters), color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val conflictTimes = filteredAlarms
                            .filter { it.isEnabled }
                            .groupBy { it.hour * 60 + it.minute }
                            .filterValues { it.size > 1 }
                            .keys
                        if (conflictTimes.isNotEmpty()) {
                            item {
                                val timeLabels = conflictTimes.joinToString(", ") { totalMin ->
                                    val h = totalMin / 60
                                    val m = totalMin % 60
                                    AlarmTimeFormatter.format(h, m, state.is24HourFormat)
                                }
                                AppInlineNotice(
                                    title = stringResource(R.string.alarm_list_duplicate_time_title),
                                    message = stringResource(
                                        R.string.alarm_list_duplicate_time_message,
                                        timeLabels
                                    ),
                                    icon = Icons.Default.Warning,
                                    color = SnoozeYellow,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                        }
                        items(filteredAlarms, key = { it.id }) { alarm ->
                            val isDragging = draggingAlarmId == alarm.id
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .graphicsLayer {
                                        translationY = if (isDragging) dragOffsetPx else 0f
                                        alpha = if (isDragging) 0.94f else 1f
                                        scaleX = if (isDragging) 1.01f else 1f
                                        scaleY = if (isDragging) 1.01f else 1f
                                    }
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .then(if (motionEnabled) Modifier.animateItem() else Modifier),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (canReorderAlarms) {
                                    AlarmReorderHandle(
                                        enabled = canReorderAlarms,
                                        alarmLabel = alarm.label.ifBlank { formatAlarmTime(alarm, state.is24HourFormat) },
                                        // v1.13.15: TalkBack-reachable reorder — same persistence path as drag.
                                        onMoveUp = {
                                            val ids = currentVisibleAlarmIds
                                            val index = ids.indexOf(alarm.id)
                                            if (index > 0) {
                                                viewModel.moveAlarm(
                                                    movedAlarmId = alarm.id,
                                                    targetAlarmId = ids[index - 1],
                                                    visibleAlarmIds = ids
                                                )
                                                true
                                            } else {
                                                false
                                            }
                                        },
                                        onMoveDown = {
                                            val ids = currentVisibleAlarmIds
                                            val index = ids.indexOf(alarm.id)
                                            if (index in 0 until ids.lastIndex) {
                                                viewModel.moveAlarm(
                                                    movedAlarmId = alarm.id,
                                                    targetAlarmId = ids[index + 1],
                                                    visibleAlarmIds = ids
                                                )
                                                true
                                            } else {
                                                false
                                            }
                                        },
                                        modifier = Modifier.pointerInput(canReorderAlarms, alarm.id) {
                                            if (canReorderAlarms) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        draggingAlarmId = alarm.id
                                                        dragOffsetPx = 0f
                                                    },
                                                    onDragEnd = {
                                                        draggingAlarmId = null
                                                        dragOffsetPx = 0f
                                                    },
                                                    onDragCancel = {
                                                        draggingAlarmId = null
                                                        dragOffsetPx = 0f
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragOffsetPx += dragAmount.y
                                                        val draggedInfo = listState.layoutInfo.visibleItemsInfo
                                                            .firstOrNull { it.key == alarm.id }
                                                        val targetInfo = draggedInfo?.let { dragged ->
                                                            val draggedCenter = dragged.offset + (dragged.size / 2) + dragOffsetPx
                                                            listState.layoutInfo.visibleItemsInfo.firstOrNull { candidate ->
                                                                candidate.key is Long &&
                                                                    candidate.key != alarm.id &&
                                                                    draggedCenter >= candidate.offset &&
                                                                    draggedCenter <= candidate.offset + candidate.size
                                                            }
                                                        }
                                                        val targetAlarmId = targetInfo?.key as? Long
                                                        if (targetAlarmId != null) {
                                                            viewModel.moveAlarm(
                                                                movedAlarmId = alarm.id,
                                                                targetAlarmId = targetAlarmId,
                                                                visibleAlarmIds = currentVisibleAlarmIds
                                                            )
                                                            dragOffsetPx = 0f
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                val isSelected = alarm.id in state.selectedIds
                                if (state.isSelectionMode) {
                                    SelectableAlarmCard(
                                        alarm = alarm,
                                        is24Hour = state.is24HourFormat,
                                        isSelected = isSelected,
                                        onToggleSelect = { viewModel.toggleSelection(alarm.id) }
                                    )
                                } else {
                                    SwipeableAlarmCard(
                                        onDelete = { viewModel.deleteAlarm(alarm) }
                                    ) {
                                        AlarmCard(
                                            alarm = alarm,
                                            is24Hour = state.is24HourFormat,
                                            suppressedByVacation = alarm.id in state.heldByVacation,
                                            skipReason = state.skipReasons[alarm.id],
                                            pausedUntilMillis = state.pausedUntilMillis,
                                            snoozedUntilMillis = state.snoozedUntil[alarm.id] ?: 0L,
                                            oneOff = state.oneOffRings[alarm.id],
                                            onUndoOneOff = { viewModel.undoNextRingChange(alarm) },
                                            onDismissNow = { until ->
                                                context.startActivity(
                                                    AlarmFireDismissContract.earlyDismissActivityIntent(context, alarm.id, until)
                                                )
                                            },
                                            isActivePaneSelection = useTwoPane && selectedAlarmId == alarm.id,
                                            onToggle = { viewModel.toggleAlarm(alarm) },
                                            onForceToggle = { viewModel.forceDisableAlarm(alarm) },
                                            onClick = {
                                                if (useTwoPane) {
                                                    selectedAlarmId = alarm.id
                                                } else {
                                                    onEditAlarm(alarm.id)
                                                }
                                            },
                                            onDelete = { viewModel.deleteAlarm(alarm) },
                                            onSkipNext = { viewModel.skipNextOccurrence(alarm) },
                                            onChangeNextRing = { changingRingId = alarm.id },
                                            onPauseUntil = { pauseAlarmId = alarm.id },
                                            onEndPause = { viewModel.endAlarmPause(alarm) },
                                            onDuplicate = { viewModel.duplicateAlarm(alarm) },
                                            onShare = { requestShare(alarm) },
                                            onTestNow = { testNow(alarm) },
                                            onShowHistory = {
                                                statsAlarmLabel = alarm.historyTitle(state.is24HourFormat)
                                                viewModel.loadAlarmStats(alarm.id)
                                            },
                                            onLongClick = { viewModel.toggleSelection(alarm.id) }
                                        )
                                    }
                                }
                                }
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppTextButton(
                                    onClick = { showTemplates = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.alarm_list_templates))
                                }
                                // New alarm is the main action here, so it gets the filled style.
                                Button(
                                    onClick = onAddAlarm,
                                    modifier = Modifier.weight(1f),
                                    shape = AppButtonShape
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.new_alarm))
                                }
                            }
                        }
                    }
                }

                item {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        QuickAlarmRow(
                            onQuickAlarm = viewModel::createQuickAlarm,
                            napDefaultMinutes = state.napDefaultMinutes
                        )
                    }
                }
                if (youTubeAvailable) {
                    item {
                        YouTubeDownloadCard(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            onClick = { showYouTubeDialog = true }
                        )
                    }
                }
                }

                val alarmListPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)
                if (useTwoPane) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .widthIn(min = 360.dp, max = 520.dp)
                                .fillMaxHeight(),
                            contentPadding = alarmListPadding,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            content = alarmListContent
                        )
                        AlarmDetailPane(
                            alarm = selectedAlarm,
                            is24Hour = state.is24HourFormat,
                            suppressedByVacation = selectedAlarm?.id in state.heldByVacation,
                            skipReason = selectedAlarm?.let { state.skipReasons[it.id] },
                            pausedUntilMillis = state.pausedUntilMillis,
                            onEdit = { alarm -> onEditAlarm(alarm.id) },
                            onToggle = { alarm -> viewModel.toggleAlarm(alarm) },
                            onForceToggle = { alarm -> viewModel.forceDisableAlarm(alarm) },
                            onDelete = { alarm -> viewModel.deleteAlarm(alarm) },
                            onSkipNext = { alarm -> viewModel.skipNextOccurrence(alarm) },
                            oneOff = selectedAlarm?.let { state.oneOffRings[it.id] },
                            canChangeNextRing = selectedAlarm?.canChangeNextRing(
                                snoozed = selectedAlarm.id in state.snoozedUntil
                            ) == true,
                            onChangeNextRing = { alarm -> changingRingId = alarm.id },
                            onUndoOneOff = { alarm -> viewModel.undoNextRingChange(alarm) },
                            onPauseUntil = { alarm -> pauseAlarmId = alarm.id },
                            onEndPause = { alarm -> viewModel.endAlarmPause(alarm) },
                            onDuplicate = { alarm -> viewModel.duplicateAlarm(alarm) },
                            onShare = requestShare,
                            onTestNow = testNow,
                            onShowHistory = { alarm ->
                                statsAlarmLabel = alarm.historyTitle(state.is24HourFormat)
                                viewModel.loadAlarmStats(alarm.id)
                            },
                            onAddAlarm = onAddAlarm,
                            onBrowseTemplates = { showTemplates = true },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(end = 18.dp, top = 12.dp, bottom = 24.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = alarmListPadding,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = alarmListContent
                    )
                }
        }
    }
}
}

@Composable
private fun AlarmListEmptyActions(
    onAddAlarm: () -> Unit,
    onBrowseTemplates: () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compact = maxWidth < 360.dp
        if (compact) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = onAddAlarm,
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.alarmlist_create_alarm))
                }
                OutlinedButton(
                    onClick = onBrowseTemplates,
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.alarm_list_browse_templates))
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onAddAlarm,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.alarmlist_create_alarm))
                }
                OutlinedButton(
                    onClick = onBrowseTemplates,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.alarm_list_browse_templates))
                }
            }
        }
    }
}

@Composable
private fun AlarmDetailPane(
    alarm: Alarm?,
    is24Hour: Boolean,
    suppressedByVacation: Boolean,
    skipReason: String? = null,
    pausedUntilMillis: Long = 0L,
    onEdit: (Alarm) -> Unit,
    onToggle: (Alarm) -> Unit,
    onForceToggle: (Alarm) -> Unit,
    onDelete: (Alarm) -> Unit,
    onSkipNext: (Alarm) -> Unit,
    oneOff: OneOffNote?,
    canChangeNextRing: Boolean,
    onChangeNextRing: (Alarm) -> Unit,
    onUndoOneOff: (Alarm) -> Unit,
    onPauseUntil: (Alarm) -> Unit,
    onEndPause: (Alarm) -> Unit,
    onDuplicate: (Alarm) -> Unit,
    onShare: (Alarm) -> Unit,
    onTestNow: (Alarm) -> Unit,
    onShowHistory: (Alarm) -> Unit,
    onAddAlarm: () -> Unit,
    onBrowseTemplates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val paneDescription = if (alarm == null) {
        stringResource(R.string.alarmlist_detail_pane)
    } else {
        stringResource(
            R.string.alarmlist_detail_pane_for,
            alarm.label.ifBlank { formatAlarmTime(alarm, is24Hour) }
        )
    }
    AppSurfaceCard(
        modifier = modifier.semantics {
            contentDescription = paneDescription
        },
        highlighted = alarm?.isEnabled == true
    ) {
        if (alarm == null) {
            AppEmptyState(
                icon = Icons.Default.AlarmAdd,
                title = stringResource(R.string.alarm_list_detail_empty_title),
                description = stringResource(R.string.alarm_list_detail_empty_description),
                footer = {
                    AlarmListEmptyActions(
                        onAddAlarm = onAddAlarm,
                        onBrowseTemplates = onBrowseTemplates
                    )
                }
            )
            return@AppSurfaceCard
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            AppSectionTitle(
                title = alarm.label.ifBlank { stringResource(R.string.alarm_list_alarm_details) },
                description = if (suppressedByVacation) {
                    stringResource(R.string.alarmlist_paused_until_vacation_ends)
                } else {
                    nextOccurrenceLabel(alarm, is24Hour, pausedUntilMillis)
                },
                action = {
                    AppStatusChip(
                        label = if (alarm.isEnabled) stringResource(R.string.alarmlist_enabled) else stringResource(R.string.alarmlist_paused),
                        icon = if (alarm.isEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                        color = if (alarm.isEnabled) DismissGreen else TextMuted
                    )
                }
            )

            Text(
                text = formatAlarmTime(alarm, is24Hour),
                color = if (alarm.isEnabled) TextPrimary else TextMuted,
                style = ClockTimeSmall
            )
            if (oneOff != null) OneOffRingRow(oneOff, is24Hour, onUndo = { onUndoOneOff(alarm) })

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (suppressedByVacation) {
                    AppStatusChip(
                        label = stringResource(R.string.alarm_list_paused_by_vacation),
                        icon = Icons.Default.BeachAccess,
                        color = SnoozeYellow
                    )
                }
                if (skipReason != null) {
                    AppStatusChip(
                        label = stringResource(R.string.alarmlist_skipped_because, skipReason),
                        icon = Icons.Default.EventBusy,
                        color = SnoozeYellow
                    )
                }
                val repeatLabel = alarm.repeatLabel(LocalContext.current)
                if (repeatLabel.isNotBlank()) {
                    AppStatusChip(
                        label = repeatLabel,
                        icon = Icons.Default.CheckCircle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                alarm.shiftPatternChipLabel()?.let { label ->
                    AppStatusChip(
                        label = label,
                        color = SnoozeYellow
                    )
                }
                if (alarm.usesFixedTimezone) {
                    AppStatusChip(label = alarm.fixedTimezoneId, color = SnoozeYellow)
                }
                if (alarm.group.isNotBlank()) {
                    AppStatusChip(label = alarm.group)
                }
                alarm.challengeChainLabel()?.let { challengeLabel ->
                    AppStatusChip(label = challengeLabel, color = SnoozeYellow)
                }
                if (alarm.ringtoneUri == "silent") {
                    AppStatusChip(label = stringResource(R.string.alarmlist_silent), color = TextMuted)
                }
            }

            val alarmToggleDescription = stringResource(
                R.string.alarmlist_alarm,
                alarm.label.ifBlank { formatAlarmTime(alarm, is24Hour) }
            )
            val alarmToggleState = if (alarm.isEnabled) {
                stringResource(R.string.alarmlist_enabled)
            } else {
                stringResource(R.string.alarmlist_disabled)
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .combinedClickable(
                        onClick = { onToggle(alarm) },
                        onLongClick = { if (alarm.isEnabled) onForceToggle(alarm) }
                    )
                    .semantics {
                        contentDescription = alarmToggleDescription
                        stateDescription = alarmToggleState
                        role = Role.Switch
                    },
                shape = RoundedCornerShape(10.dp),
                color = SurfaceMedium,
                border = androidx.compose.foundation.BorderStroke(
                    width = 1.dp,
                    color = com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.alarm_list_alarm_state), color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (alarm.isEnabled) stringResource(R.string.alarmlist_tap_to_pause_long_press_to) else stringResource(R.string.alarmlist_tap_to_enable_this_alarm),
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = alarm.isEnabled,
                        onCheckedChange = null,
                        colors = appSwitchColors(),
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onEdit(alarm) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.edit_alarm))
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onDuplicate(alarm) },
                        modifier = Modifier.weight(1f),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_duplicate))
                    }
                    OutlinedButton(
                        onClick = { onShare(alarm) },
                        modifier = Modifier.weight(1f),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_share))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onShowHistory(alarm) },
                        modifier = Modifier.weight(1f),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_history))
                    }
                    OutlinedButton(
                        onClick = { onDelete(alarm) },
                        modifier = Modifier.weight(1f),
                        shape = AppButtonShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentRed)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_delete))
                    }
                }
                if (alarm.isEnabled && alarm.isRecurringSchedule) {
                    OutlinedButton(
                        onClick = { onSkipNext(alarm) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_skip_next_occurrence))
                    }
                    if (canChangeNextRing) {
                        OutlinedButton(
                            onClick = { onChangeNextRing(alarm) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = AppButtonShape
                        ) {
                            Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.alarm_list_change_next_ring))
                        }
                    }
                    OutlinedButton(
                        onClick = { onPauseUntil(alarm) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_pause_until_date))
                    }
                }
                if (alarm.isPausedAt()) {
                    OutlinedButton(
                        onClick = { onEndPause(alarm) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.EventAvailable, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_list_end_pause))
                    }
                }
                OutlinedButton(
                    onClick = { onTestNow(alarm) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppButtonShape
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.alarm_test_now))
                }
            }
        }
    }
}

@Composable
private fun AlarmHeader(
    remainingTime: String,
    hasAlarms: Boolean,
    alarmCount: Int,
    vacationActive: Boolean,
    pausedUntilMillis: Long,
    onResumeAlarms: () -> Unit,
    sortLabel: String,
    onCycleSort: () -> Unit,
) {
    val pausedUntilLabel = pausedUntilMillis
        .takeIf { it > 0L }
        ?.let { millis ->
            Instant.ofEpochMilli(millis)
                .atZone(ZoneId.systemDefault())
                .format(shortDayFormatter())
        }
    AlarmClockHeroHeader(
        title = stringResource(R.string.alarm_list_title),
        subtitle = when {
            pausedUntilLabel != null -> stringResource(R.string.alarmlist_paused_until, pausedUntilLabel)
            hasAlarms && remainingTime.isNotBlank() -> stringResource(R.string.alarmlist_next_alarm, remainingTime)
            alarmCount > 0 -> stringResource(R.string.alarmlist_all_alarms_paused)
            else -> stringResource(R.string.alarmlist_no_alarms_scheduled)
        },
        actions = {
            IconButton(onClick = onCycleSort) {
                Icon(
                    Icons.AutoMirrored.Filled.Sort,
                    contentDescription = sortLabel,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        },
        badge = when {
            // Resume lived in Settings only, three screens from where the user
            // sees the effect.
            pausedUntilLabel != null -> {
                {
                    AppStatusChip(
                        label = stringResource(R.string.alarm_list_resume_alarms),
                        icon = Icons.Default.NotificationsActive,
                        color = SnoozeYellow,
                        onClick = onResumeAlarms
                    )
                }
            }

            vacationActive -> {
                {
                    AppStatusChip(
                        label = stringResource(R.string.vacation_mode),
                        icon = Icons.Default.BeachAccess,
                        color = SnoozeYellow
                    )
                }
            }

            else -> null
        }
    )
}

@Composable
private fun GroupFilterRow(
    title: String,
    groups: List<String>,
    selectedGroup: String?,
    onSelectGroup: (String?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppSectionTitle(title = title)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppFilterChip(
                label = stringResource(R.string.alarm_list_group_all),
                selected = selectedGroup == null,
                onClick = { onSelectGroup(null) },
                selectionSemantics = true,
            )
            groups.forEach { group ->
                AppFilterChip(
                    label = group,
                    selected = selectedGroup == group,
                    onClick = { onSelectGroup(if (selectedGroup == group) null else group) },
                    selectionSemantics = true,
                )
            }
        }
    }
}

@Composable
private fun AlarmReorderHandle(
    enabled: Boolean,
    alarmLabel: String,
    onMoveUp: () -> Boolean,
    onMoveDown: () -> Boolean,
    modifier: Modifier = Modifier
) {
    // v1.13.15: WCAG 2.5.7 — expose drag-equivalent moves as accessibility actions.
    val moveUpLabel = stringResource(R.string.alarm_list_move_up)
    val moveDownLabel = stringResource(R.string.alarm_list_move_down)
    val dragHandleDescription = if (enabled) {
        stringResource(R.string.alarmlist_drag_handle_for, alarmLabel)
    } else {
        stringResource(R.string.alarmlist_drag_handle_unavailable)
    }
    val dragHandleState = if (enabled) {
        stringResource(R.string.alarmlist_ready)
    } else {
        stringResource(R.string.alarmlist_disabled)
    }
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (enabled) {
                    SurfaceMedium
                } else {
                    SurfaceMedium.copy(alpha = 0.42f)
                }
            )
            .semantics {
                contentDescription = dragHandleDescription
                stateDescription = dragHandleState
                if (enabled) {
                    customActions = listOf(
                        CustomAccessibilityAction(moveUpLabel) { onMoveUp() },
                        CustomAccessibilityAction(moveDownLabel) { onMoveDown() }
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.DragIndicator,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else TextMuted
        )
    }
}

// Chips wrap instead of scrolling: a scrolled row cut the last chip in half
// at the card edge, which read as clipped rather than scrollable.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAlarmRow(
    onQuickAlarm: (Int) -> Unit,
    napDefaultMinutes: Int = 20
) {
    AppSurfaceCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        AppSectionTitle(
            title = stringResource(R.string.alarm_list_quick_alarms)
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(10, 30, 60, 120).forEach { minutes ->
                val label = if (minutes < 60) {
                    stringResource(R.string.alarmlist_min, minutes)
                } else {
                    pluralStringResource(R.plurals.alarmlist_hours, minutes / 60, minutes / 60)
                }
                AppFilterChip(
                    label = label,
                    selected = false,
                    accessibilityLabel = stringResource(R.string.alarm_list_quick_alarm_for, label),
                    onClick = { onQuickAlarm(minutes) },
                )
            }
        }
        // v1.4.0 nap row, v1.5.0 pre-selects the user's default.
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
        )
        Text(
            text = stringResource(R.string.alarm_list_power_nap),
            color = TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Always include the user's default nap length, even if it's not
            // one of the standard chip values, so the setting is honored here.
            val napOptions = (listOf(15, 20, 25, 45, 90) + napDefaultMinutes)
                .filter { it > 0 }
                .distinct()
                .sorted()
            napOptions.forEach { minutes ->
                val isDefault = minutes == napDefaultMinutes
                AppFilterChip(
                    label = stringResource(R.string.alarmlist_min, minutes),
                    selected = isDefault,
                    leadingIcon = if (isDefault) Icons.Default.CheckCircle else null,
                    selectionSemantics = false,
                    accessibilityLabel = if (isDefault) {
                        stringResource(R.string.alarmlist_set_power_nap_default, minutes)
                    } else {
                        stringResource(R.string.alarmlist_set_power_nap, minutes)
                    },
                    onClick = { onQuickAlarm(minutes) },
                )
            }
        }
    }
}

/** The next ring of a repeating alarm can be moved while it is set and not snoozed. */
private fun Alarm.canChangeNextRing(snoozed: Boolean): Boolean =
    isEnabled && isRecurringSchedule && nextTriggerTime > 0L && !snoozed

/** "Once at 6:15, then 7:00", with the way back to normal. */
@Composable
internal fun OneOffRingRow(note: OneOffNote, is24Hour: Boolean, onUndo: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(
                R.string.alarmlist_one_off,
                AlarmTimeFormatter.format(note.at.hour, note.at.minute, is24Hour),
                AlarmTimeFormatter.format(note.then.hour, note.then.minute, is24Hour)
            ),
            color = SnoozeYellow,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f, fill = false)
        )
        TextButton(onClick = onUndo) {
            Text(stringResource(R.string.common_undo))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlarmCard(
    alarm: Alarm,
    is24Hour: Boolean,
    suppressedByVacation: Boolean = false,
    skipReason: String? = null,
    pausedUntilMillis: Long = 0L,
    snoozedUntilMillis: Long = 0L,
    oneOff: OneOffNote? = null,
    onUndoOneOff: () -> Unit = {},
    onDismissNow: (Long) -> Unit = {},
    isActivePaneSelection: Boolean = false,
    onToggle: () -> Unit,
    onForceToggle: () -> Unit = {},
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onSkipNext: () -> Unit,
    onChangeNextRing: () -> Unit,
    onPauseUntil: () -> Unit,
    onEndPause: () -> Unit,
    onDuplicate: () -> Unit,
    onShare: () -> Unit,
    onTestNow: () -> Unit = {},
    onShowHistory: () -> Unit = {},
    onLongClick: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val shapeTokens = LocalAppShapeTokens.current
    // Resolved outside the semantics lambda, which is not a composable scope.
    val selectedStateDescription = stringResource(R.string.common_selected)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                if (isActivePaneSelection) {
                    selected = true
                    stateDescription = selectedStateDescription
                }
            },
        shape = shapeTokens.card,
        colors = CardDefaults.cardColors(
            containerColor = when {
                isActivePaneSelection -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                alarm.isEnabled -> SurfaceCard
                else -> SurfaceCard.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    // One line that shrinks to fit: "10:00 AM" beside the drag handle,
                    // switch and menu wrapped "AM" onto its own line on a 1080px phone.
                    Text(
                        text = formatAlarmTime(alarm, is24Hour),
                        color = if (alarm.isEnabled) TextPrimary else TextMuted,
                        style = ClockTimeSmall,
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = 24.sp,
                            maxFontSize = ClockTimeSmall.fontSize
                        )
                    )
                    Text(
                        text = alarm.label.ifBlank { alarm.repeatLabel(LocalContext.current) },
                        color = if (alarm.isEnabled) TextSecondary else TextMuted,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val alarmToggleLabel = alarm.label.ifBlank { formatAlarmTime(alarm, is24Hour) }
                    val compactToggleDescription =
                        stringResource(R.string.alarmlist_alarm, alarmToggleLabel)
                    val compactToggleState = if (alarm.isEnabled) {
                        stringResource(R.string.alarmlist_enabled)
                    } else {
                        stringResource(R.string.alarmlist_disabled)
                    }
                    Box(
                        modifier = Modifier
                            .combinedClickable(
                                onClick = { onToggle() },
                                onLongClick = { if (alarm.isEnabled) onForceToggle() }
                            )
                            .semantics {
                                contentDescription = compactToggleDescription
                                stateDescription = compactToggleState
                                role = Role.Switch
                            }
                    ) {
                        Switch(
                            checked = alarm.isEnabled,
                            onCheckedChange = null,
                            colors = appSwitchColors(),
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.alarmlist_alarm_options), tint = TextSecondary)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_list_edit)) },
                                leadingIcon = { Icon(Icons.Default.Edit, null, modifier = Modifier.size(18.dp)) },
                                onClick = { showMenu = false; onClick() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_list_duplicate)) },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(18.dp)) },
                                onClick = { showMenu = false; onDuplicate() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_list_share)) },
                                leadingIcon = { Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp)) },
                                onClick = { showMenu = false; onShare() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_test_now)) },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp)) },
                                onClick = { showMenu = false; onTestNow() }
                            )
                            if (alarm.isEnabled && alarm.isRecurringSchedule) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.alarm_list_skip_next)) },
                                    leadingIcon = { Icon(Icons.Default.SkipNext, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showMenu = false; onSkipNext() }
                                )
                                if (alarm.canChangeNextRing(snoozed = snoozedUntilMillis > 0L)) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.alarm_list_change_next_ring)) },
                                        leadingIcon = { Icon(Icons.Default.Schedule, null, modifier = Modifier.size(18.dp)) },
                                        onClick = { showMenu = false; onChangeNextRing() }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.alarm_list_pause_until_date)) },
                                    leadingIcon = { Icon(Icons.Default.Pause, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showMenu = false; onPauseUntil() }
                                )
                            }
                            if (alarm.isPausedAt()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.alarm_list_end_pause)) },
                                    leadingIcon = { Icon(Icons.Default.EventAvailable, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showMenu = false; onEndPause() }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_list_history)) },
                                leadingIcon = { Icon(Icons.Default.History, null, modifier = Modifier.size(18.dp)) },
                                onClick = { showMenu = false; onShowHistory() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_list_delete), color = AccentRed) },
                                leadingIcon = { Icon(Icons.Default.Delete, null, tint = AccentRed, modifier = Modifier.size(18.dp)) },
                                onClick = { showMenu = false; onDelete() }
                            )
                        }
                    }
                }
            }

            Text(
                // v1.5.2: Be honest when vacation mode is swallowing the fire.
                text = if (suppressedByVacation) {
                    stringResource(R.string.alarmlist_paused_until_vacation_ends)
                } else {
                    nextOccurrenceLabel(alarm, is24Hour, pausedUntilMillis)
                },
                color = if (suppressedByVacation) SnoozeYellow else TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
            if (skipReason != null && !suppressedByVacation) {
                Text(
                    text = stringResource(R.string.alarmlist_skipped_because, skipReason),
                    color = SnoozeYellow,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (oneOff != null) OneOffRingRow(oneOff, is24Hour, onUndo = onUndoOneOff)
            if (snoozedUntilMillis > 0L) {
                // #84: up before the snooze ends. Solve it now, quietly.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.early_dismiss_snoozed_until,
                            AlarmTimeFormatter.format(snoozedUntilMillis, is24Hour)
                        ),
                        color = SnoozeYellow,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    TextButton(onClick = { onDismissNow(snoozedUntilMillis) }) {
                        Text(stringResource(R.string.early_dismiss_action))
                    }
                }
            }

            val silentLabel = stringResource(R.string.alarmlist_silent)
            val chainLabel = alarm.challengeChainLabel()
            val cardRepeatLabel = alarm.repeatLabel(LocalContext.current)
            val metadata = buildList {
                if (alarm.label.isNotBlank() && cardRepeatLabel.isNotBlank()) add(cardRepeatLabel)
                alarm.shiftPatternChipLabel()?.let(::add)
                if (alarm.usesFixedTimezone) add(alarm.fixedTimezoneId)
                if (alarm.group.isNotBlank()) add(alarm.group)
                chainLabel?.let(::add)
                if (alarm.ringtoneUri == "silent") add(silentLabel)
            }
            if (metadata.isNotEmpty()) {
                Text(
                    text = metadata.joinToString(" · "),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    // A chain plus a group plus a timezone overruns two lines on
                    // a narrow phone; clip without a marker hid that silently.
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelected: () -> Unit,
    onEnableSelected: () -> Unit,
    onDisableSelected: () -> Unit
) {
    AppSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        highlighted = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClearSelection) {
                        Icon(
                            Icons.Default.Close,
                            stringResource(R.string.alarmlist_clear_selection),
                            tint = TextPrimary
                        )
                    }
                    Column {
                        Text(stringResource(R.string.alarmlist_selected, selectedCount), color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (selectedCount == totalCount) {
                                stringResource(R.string.alarmlist_bulk_scope_all)
                            } else {
                                stringResource(R.string.alarmlist_bulk_scope_selected)
                            },
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (selectedCount < totalCount) {
                    AppTextButton(onClick = onSelectAll) {
                        Text(stringResource(R.string.alarm_list_select_visible), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onEnableSelected,
                    modifier = Modifier.weight(1f),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DismissGreen)
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.alarm_list_enable))
                }
                OutlinedButton(
                    onClick = onDisableSelected,
                    modifier = Modifier.weight(1f),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary)
                ) {
                    Icon(Icons.Default.NotificationsOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.alarm_list_pause))
                }
                Button(
                    onClick = onDeleteSelected,
                    modifier = Modifier.weight(1f),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = accentForeground(AccentRed))
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.alarm_list_delete))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectableAlarmCard(
    alarm: Alarm,
    is24Hour: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit
) {
    val shapeTokens = LocalAppShapeTokens.current
    val selectionState = if (isSelected) {
        stringResource(R.string.common_selected)
    } else {
        stringResource(R.string.common_not_selected)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onToggleSelect)
            .semantics {
                selected = isSelected
                stateDescription = selectionState
            },
        shape = shapeTokens.card,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            } else {
                SurfaceMedium
            }
        ),
        border = androidx.compose.foundation.BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
            else com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect() },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = TextMuted
                )
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatAlarmTime(alarm, is24Hour),
                    color = if (alarm.isEnabled) TextPrimary else TextMuted,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Light,
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 34.sp)
                )
                Text(
                    text = alarm.label.ifBlank { alarm.repeatLabel(LocalContext.current) },
                    color = if (alarm.isEnabled) TextSecondary else TextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Icon(
                imageVector = if (alarm.isEnabled) Icons.Default.Notifications else Icons.Default.NotificationsOff,
                contentDescription = null,
                tint = if (alarm.isEnabled) MaterialTheme.colorScheme.primary else TextMuted
            )
        }
    }
}

private fun shareAlarm(context: Context, alarm: Alarm, is24Hour: Boolean) {
    val deepLink = AlarmShareCodec.createDeepLink(alarm)
    val title = alarm.label.ifBlank {
        context.getString(R.string.alarm_list_share_default_title, formatAlarmTime(alarm, is24Hour))
    }
    val subject = context.getString(R.string.alarmlist_share_subject, title)
    val shareText = buildString {
        appendLine(subject)
        appendLine(context.getString(R.string.alarmlist_share_time, formatAlarmTime(alarm, is24Hour)))
        append(context.getString(R.string.alarmlist_share_import, deepLink))
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.alarmlist_share_alarm))
        )
    }.onFailure {
        Toast.makeText(
            context,
            context.getString(R.string.alarmlist_no_share_target),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun formatAlarmTime(alarm: Alarm, is24Hour: Boolean): String =
    AlarmTimeFormatter.format(alarm.hour, alarm.minute, is24Hour)

/**
 * The dismiss challenges this alarm will actually run, in order.
 *
 * A mission chain lives in `challengeChain` and is independent of the single
 * `challengeType`, so a chain on an alarm whose type is NONE used to show no
 * challenge at all on the card, and a chain on a typed alarm showed only the
 * first step.
 */
internal fun Alarm.challengeChainSteps(): List<String> {
    val chain = challengeChain.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    if (chain.isNotEmpty()) return chain
    return if (challengeType != "NONE") listOf(challengeType) else emptyList()
}

/**
 * How many times [challengeChainSteps] run back to back, 1 when there is
 * nothing to run. The firing screen clamps the same way.
 */
internal fun Alarm.challengeChainRounds(): Int =
    if (challengeChainSteps().isEmpty()) {
        1
    } else {
        challengeRepeatCount.coerceIn(1, Alarm.MAX_CHALLENGE_REPEAT_COUNT)
    }

/**
 * Card-sized summary of [challengeChainSteps], or null when there is none.
 *
 * Every step is named in order, so a long chain reads as what it is instead
 * of a bare count, and a repeated chain carries its round count.
 *
 * Composable because the step names come from the same resources the alarm
 * editor uses; the private copy this used to keep named the same challenges
 * differently ("Math (Easy)" against "Easy math").
 */
@Composable
internal fun Alarm.challengeChainLabel(): String? {
    val steps = challengeChainSteps()
    if (steps.isEmpty()) return null
    // joinToString takes a non-inline lambda, so resolve the names first.
    val chain = steps.map { it.toAlarmChallengeSummary() }.joinToString(" → ")
    val rounds = challengeChainRounds()
    return when {
        rounds <= 1 -> chain
        steps.size == 1 -> stringResource(R.string.alarmlist_chain_repeat, chain, rounds)
        else -> stringResource(R.string.alarmlist_chain_repeat_group, chain, rounds)
    }
}

/**
 * How this alarm repeats, in the reader's language.
 *
 * [Alarm.repeatLabelRes] is null for an arbitrary set of days, which is the
 * case that has no name and falls back to the day list. It's also null for a
 * monthly alarm (#66), whose label needs the day filled in. A shift or custom
 * cycle with no weekday picks is named by the cycle, since it isn't "Once".
 */
internal fun Alarm.repeatLabel(context: Context): String = when {
    hasMonthlyWeekdayRule -> {
        val ordinalRes = when (monthlyWeekdayOrdinal) {
            1 -> R.string.alarm_monthly_ordinal_1
            2 -> R.string.alarm_monthly_ordinal_2
            3 -> R.string.alarm_monthly_ordinal_3
            4 -> R.string.alarm_monthly_ordinal_4
            else -> R.string.alarm_monthly_ordinal_last
        }
        val dowName = java.time.DayOfWeek.of(monthlyWeekday)
            .getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
        context.getString(R.string.alarm_repeat_monthly_weekday, context.getString(ordinalRes), dowName)
    }
    monthlyDay >= Alarm.MONTHLY_LAST_DAY -> context.getString(R.string.alarm_repeat_monthly_last)
    monthlyDay > 0 -> context.getString(R.string.alarm_repeat_monthly_day, monthlyDay)
    hasWeekInterval -> context.getString(
        R.string.alarm_repeat_every_n_weeks,
        repeatWeekInterval,
        repeatDaysLabelRes?.let { context.getString(it) } ?: repeatDayNames()
    )
    repeatDays.isEmpty() && hasValidShiftPattern ->
        ShiftPattern.fromKey(shiftPattern)?.shortLabel(context).orEmpty()
    else -> repeatLabelRes?.let { context.getString(it) } ?: repeatDayNames()
}

/** Finds an alarm by its label, days, group, profile or time. */
internal fun Alarm.matchesSearch(query: String, context: Context, is24Hour: Boolean): Boolean {
    val words = query.trim()
    if (listOf(label, repeatLabel(context), group, profileName).any { it.contains(words, ignoreCase = true) }) return true
    // From the start of the time, so "6:30" doesn't find 16:30.
    val typed = words.replace(" ", "")
    val times = listOf(
        AlarmTimeFormatter.format(hour, minute, is24Hour),
        AlarmTimeFormatter.format(hour, minute, is24Hour, Locale.ENGLISH),
        "%d:%02d".format(Locale.ROOT, hour, minute),
        "%02d:%02d".format(Locale.ROOT, hour, minute)
    )
    return times.any { it.replace(" ", "").startsWith(typed, ignoreCase = true) }
}

/** "Every 3 days", "4 on, 3 off", "2-2-3 cycle", or a preset's own name. */
internal fun ShiftPattern.shortLabel(context: Context): String {
    val everyDays = everyDays
    return when {
        !isCustom -> context.getString(shortLabelRes)
        everyDays != null -> context.resources.getQuantityString(
            R.plurals.alarm_repeat_every_n_days, everyDays, everyDays
        )
        runs.size == 2 -> context.getString(R.string.alarm_repeat_on_off, runs[0], runs[1])
        else -> context.getString(R.string.alarm_repeat_cycle, runs.joinToString("-"))
    }
}

/** The cycle beside its weekday picks. Without any, [repeatLabel] names it already. */
@Composable
private fun Alarm.shiftPatternChipLabel(): String? {
    if (repeatDays.isEmpty() || !hasValidShiftPattern) return null
    return ShiftPattern.fromKey(shiftPattern)?.shortLabel(LocalContext.current)
}

@Composable
private fun nextOccurrenceLabel(
    alarm: Alarm,
    is24Hour: Boolean,
    pausedUntilMillis: Long = 0L
): String {
    if (alarm.isEnabled && pausedUntilMillis > 0L) {
        // Dated inside the pause, so there's no later ring to wait for.
        if (alarm.nextTriggerTime <= 0L && !alarm.isRecurringSchedule) {
            return stringResource(R.string.alarm_list_held_by_pause)
        }
        // "Pause alarms for N days" zeroes every trigger, so the card used to
        // claim the alarm needed re-enabling by hand. It does not.
        val until = Instant.ofEpochMilli(pausedUntilMillis)
            .atZone(ZoneId.systemDefault())
            .format(shortDayFormatter())
        return stringResource(R.string.alarm_list_all_alarms_paused_until, until)
    }
    if (!alarm.isEnabled || alarm.nextTriggerTime <= 0) {
        return stringResource(R.string.alarm_list_paused_until_reenabled)
    }
    val zone = ZoneId.systemDefault()
    val next = Instant.ofEpochMilli(alarm.nextTriggerTime).atZone(zone)
    val today = LocalDate.now(zone)
    val day = when (next.toLocalDate()) {
        today -> stringResource(R.string.alarm_list_day_today)
        today.plusDays(1) -> stringResource(R.string.alarm_list_day_tomorrow)
        else -> next.format(shortDayFormatter())
    }
    // The card already shows the alarm time in large type, so the time is
    // repeated only when the next ring lands somewhere else (snooze, shifts).
    val formatted = if (next.hour == alarm.hour && next.minute == alarm.minute) {
        day
    } else {
        day + " · " + next.format(DateTimeFormatter.ofPattern(AlarmTimeFormatter.pattern(is24Hour)))
    }
    // Its own pause: the stored ring is already the first one after it.
    val resId = if (alarm.isPausedAt()) R.string.alarm_list_paused_next_ring else R.string.alarm_list_next_occurrence
    return stringResource(resId, formatted)
}

/** Picks the day an alarm's own pause ends, from tomorrow on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmPauseDatePicker(
    alarm: Alarm,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    // The picker speaks UTC midnight millis, so dates go through UTC both
    // ways. Today isn't offered: a pause ending today would end at once.
    val tomorrow = LocalDate.now().plusDays(1)
    val firstDay = tomorrow.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val shown = if (alarm.isPausedAt()) {
        Instant.ofEpochMilli(alarm.pausedUntilMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    } else {
        LocalDate.now().plusWeeks(1)
    }
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = shown.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= firstDay
            override fun isSelectableYear(year: Int): Boolean = year >= tomorrow.year
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            AppTextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                },
                enabled = pickerState.selectedDateMillis != null
            ) {
                Text(stringResource(R.string.save), color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = TextSecondary)
            }
        },
        colors = DatePickerDefaults.colors(containerColor = SurfaceDark)
    ) {
        DatePicker(
            state = pickerState,
            title = {
                Text(
                    stringResource(R.string.alarm_list_pause_picker_title),
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
                )
            }
        )
    }
}

@Composable
private fun YouTubeDownloadCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shapeTokens = LocalAppShapeTokens.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        shape = shapeTokens.card,
        colors = CardDefaults.cardColors(
            containerColor = SurfaceCard
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CloudDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.alarm_list_alarm_sounds),
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.alarm_list_youtube_downloads),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** "Tue, Dec 23" ordered the way the phone's language writes a short date. */
private fun shortDayFormatter(): DateTimeFormatter {
    val locale = java.util.Locale.getDefault()
    return DateTimeFormatter.ofPattern(AlarmTimeFormatter.bestPattern("EEEMMMd", "EEE, MMM d", locale), locale)
}
