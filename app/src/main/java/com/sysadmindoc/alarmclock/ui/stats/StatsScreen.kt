@file:OptIn(ExperimentalLayoutApi::class)

package com.sysadmindoc.alarmclock.ui.stats

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.data.health.HealthConnectAvailability
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.local.entity.ActigraphySession
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.repository.AlarmStats
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.ui.components.AppEmptyState
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppInlineNotice
import com.sysadmindoc.alarmclock.ui.components.AppLoadingCard
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppIconSize
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceMedium
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

@Composable
fun StatsScreen(
    onNavigateBack: () -> Unit = {},
    viewModel: StatsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val stats = state.stats
    // Pull the 24-hour preference straight from the ViewModel so EventRow
    // timestamps match the rest of the app. The previous parameterised
    // signature defaulted to false because the nav graph never passed it.
    val is24Hour = state.is24Hour
    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedAction by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDay by rememberSaveable { mutableStateOf<DayOfWeek?>(null) }
    val historyFilter = StatsHistoryFilter(
        query = searchQuery,
        action = selectedAction,
        day = selectedDay
    )
    val statsResources = LocalResources.current
    val filteredEvents = remember(state.recentEvents, historyFilter, statsResources) {
        filterAlarmEvents(state.recentEvents, historyFilter, statsResources)
    }

    val summaryLine = when {
        state.isLoading -> stringResource(R.string.stats_collecting_history_and_response_patterns)
        state.recentEvents.isEmpty() -> stringResource(R.string.stats_your_alarm_habits_will_start_to)
        else -> stringResource(R.string.stats_track_consistency_snooze_behavior_and_which)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    // Clearing history is the one destructive action here, and it used to give
    // no sign either way.
    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeStatusMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        item {
            AlarmClockHeroHeader(
                title = stringResource(R.string.stats_statistics),
                subtitle = summaryLine,
                overline = stringResource(R.string.alarmlist_alarm_history),
                badge = {
                    AppStatusChip(
                        label = wakeStreakBadgeLabel(stats),
                        icon = Icons.Default.LocalFireDepartment,
                        color = if (stats.currentStreak > 0) SnoozeYellow else TextMuted
                    )
                    AppStatusChip(
                        label = stringResource(R.string.stats_this_week, stats.alarmsThisWeek),
                        icon = Icons.Default.CalendarMonth
                    )
                    if (state.recentEvents.isNotEmpty()) {
                        AppStatusChip(
                            label = stringResource(R.string.stats_recent_events, state.recentEvents.size),
                            icon = Icons.Default.BarChart,
                            color = SnoozeYellow
                        )
                    }
                },
                onBack = onNavigateBack
            )
        }

        if (state.isLoading) {
            items(3) {
                AppLoadingCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    height = 150.dp,
                    label = stringResource(R.string.stats_loading_alarm_statistics)
                )
            }
        } else {
            item {
                // Three equal tiles that share the width. Fixed 138dp tiles
                // overran a phone and cut the third one off mid-word.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val tileModifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                    StatMiniCard(
                        label = stringResource(R.string.stats_streak),
                        value = compactDays(stats.currentStreak),
                        color = if (stats.currentStreak > 0) SnoozeYellow else TextMuted,
                        icon = Icons.Default.LocalFireDepartment,
                        modifier = tileModifier
                    )
                    StatMiniCard(
                        label = stringResource(R.string.stats_week),
                        value = "${stats.alarmsThisWeek}",
                        color = MaterialTheme.colorScheme.primary,
                        icon = Icons.Default.CalendarMonth,
                        modifier = tileModifier
                    )
                    StatMiniCard(
                        label = stringResource(R.string.stats_snoozed),
                        value = "${stats.snoozeRate}%",
                        color = SnoozeYellow,
                        icon = Icons.Default.Snooze,
                        modifier = tileModifier
                    )
                }
            }

            item {
                WakeStreakBadge(
                    stats = stats,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (state.healthConnectEnabled) {
                item {
                    HealthConnectStatsCard(
                        summary = state.healthConnectSleepSummary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            item {
                WakeConsistencyCard(
                    result = state.wakeConsistency,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            item {
                SleepWakeAnalyticsCard(
                    analytics = state.sleepWakeAnalytics,
                    healthConnectEnabled = state.healthConnectEnabled,
                    sleepPermissionGranted = state.healthConnectSleepSummary.permissionGranted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            item {
                ActigraphyBucketsCard(
                    is24Hour = is24Hour,
                    sessions = state.actigraphySessions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            item {
                AppSurfaceCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    AppSectionTitle(
                        title = stringResource(R.string.stats_average_wake_up_time),
                        description = stringResource(R.string.stats_how_long_usually_takes_dismiss)
                    )
                    if (stats.totalDismissed == 0) {
                        // Nothing dismissed yet, so there's no average. "0s
                        // average response" read as an instant wake-up.
                        Text(
                            text = stringResource(R.string.stats_no_data),
                            color = TextPrimary,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = stringResource(R.string.stats_alarm_history_will_fill_this_in),
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = formatSeconds(stats.averageDismissTimeSec),
                                color = TextPrimary,
                                style = MaterialTheme.typography.headlineLarge
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.stats_average_response),
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        AppSectionTitle(
                            title = stringResource(R.string.stats_outcome_mix),
                            description = stringResource(R.string.stats_how_alarms_usually_resolve)
                        )
                        BreakdownRow(stringResource(R.string.stats_dismissed), stats.totalDismissed, DismissGreen)
                        BreakdownRow(stringResource(R.string.stats_snoozed), stats.totalSnoozed, SnoozeYellow)
                        BreakdownRow(stringResource(R.string.stats_skipped), stats.totalSkipped, MaterialTheme.colorScheme.primary)
                        BreakdownRow(stringResource(R.string.stats_missed), stats.totalMissed, AccentRed)
                        if (state.placeExitUses > 0) {
                            BreakdownRow(
                                stringResource(R.string.stats_place_exits),
                                state.placeExitUses,
                                TextMuted
                            )
                        }
                    }

                    AppSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        AppSectionTitle(
                            title = stringResource(R.string.stats_busiest_day),
                            description = stringResource(R.string.stats_where_alarms_cluster_most_often)
                        )
                        val busiest = stats.dayOfWeekCounts.maxByOrNull { it.value }
                        val dayLocale = LocalConfiguration.current.locales[0]
                        Text(
                            text = busiest?.key?.getDisplayName(java.time.format.TextStyle.FULL, dayLocale) ?: stringResource(R.string.stats_no_data),
                            color = TextPrimary,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = busiest?.let {
                                pluralStringResource(
                                    R.plurals.stats_alarms_recorded,
                                    it.value,
                                    it.value
                                )
                            } ?: stringResource(R.string.stats_alarm_history_will_fill_this_in),
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        val calmest = stats.dayOfWeekAvgResponseSec
                            .filterValues { it > 0 }
                            .minByOrNull { it.value }
                        // With no history at all, the line above already says
                        // so; a second "need more history" line just repeated it.
                        if (busiest != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = calmest?.let {
                                    stringResource(
                                        R.string.stats_fastest_day,
                                        it.key.getDisplayName(java.time.format.TextStyle.FULL, dayLocale),
                                        it.value
                                    )
                                } ?: stringResource(R.string.stats_need_more_dismiss_history_for_day),
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            item {
                AppSurfaceCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    AppSectionTitle(
                        title = stringResource(R.string.stats_alarms_by_day),
                        description = stringResource(R.string.stats_quick_visual_read_which_days)
                    )
                    DayOfWeekChart(
                        counts = stats.dayOfWeekCounts,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppSectionTitle(
                        title = stringResource(R.string.stats_recent_history),
                        description = stringResource(R.string.stats_last_few_alarm_outcomes_useful)
                    )
                    if (state.recentEvents.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showClearDialog = true },
                            shape = AppButtonShape,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentRed)
                        ) {
                            Icon(Icons.Default.DeleteSweep, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_clear_history))
                        }
                    }
                }
            }

            if (state.recentEvents.isNotEmpty()) {
                item {
                    StatsFilterCard(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        selectedAction = selectedAction,
                        onActionChange = { selectedAction = it },
                        selectedDay = selectedDay,
                        onDayChange = { selectedDay = it },
                        resultCount = filteredEvents.size,
                        totalCount = state.recentEvents.size,
                        onClearFilters = {
                            searchQuery = ""
                            selectedAction = null
                            selectedDay = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            if (state.recentEvents.isEmpty()) {
                item {
                    AppSurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        AppEmptyState(
                            icon = Icons.Default.BarChart,
                            title = stringResource(R.string.stats_no_alarm_history_yet),
                            description = stringResource(R.string.stats_dismissed_snoozed_skipped_missed_alarms)
                        )
                    }
                }
            } else if (filteredEvents.isEmpty()) {
                item {
                    AppSurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        AppEmptyState(
                            icon = Icons.Default.Search,
                            title = stringResource(R.string.stats_no_history_matches),
                            description = stringResource(R.string.stats_clear_filters_try_another_alarm)
                        )
                    }
                }
            } else {
                item {
                    AppSurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        filteredEvents.forEachIndexed { index, event ->
                            EventRow(event = event, is24Hour = is24Hour)
                            if (index != filteredEvents.lastIndex) {
                                HorizontalDivider(color = TextMuted.copy(alpha = 0.16f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = null,
                    tint = AccentRed
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = accentForeground(AccentRed)),
                    shape = AppButtonShape
                ) {
                    Text(stringResource(R.string.settings_clear_history))
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.cancel), color = TextSecondary)
                }
            },
            title = {
                Text(stringResource(R.string.stats_clear_alarm_history),
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(stringResource(R.string.stats_removes_recorded_alarm_outcomes_resets),
                    color = TextSecondary
                )
            },
            containerColor = SurfaceMedium,
            shape = RoundedCornerShape(12.dp)
        )
    }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}

@Composable
private fun StatsFilterCard(
    query: String,
    onQueryChange: (String) -> Unit,
    selectedAction: String?,
    onActionChange: (String?) -> Unit,
    selectedDay: DayOfWeek?,
    onDayChange: (DayOfWeek?) -> Unit,
    resultCount: Int,
    totalCount: Int,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFiltered = query.isNotBlank() || selectedAction != null || selectedDay != null

    AppSurfaceCard(modifier = modifier) {
        AppSectionTitle(
            title = stringResource(R.string.stats_find_patterns),
            description = if (isFiltered) {
                pluralStringResource(R.plurals.stats_filter_showing, totalCount, resultCount, totalCount)
            } else {
                stringResource(R.string.stats_filter_hint)
            },
            action = {
                if (isFiltered) {
                    AppTextButton(onClick = onClearFilters) {
                        Text(stringResource(R.string.stats_clear), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        )

        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.stats_search_label_challenge_action_day)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted) },
            trailingIcon = {
                if (query.isNotBlank()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.stats_clear_search), tint = TextMuted)
                    }
                }
            },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        FilterChipRow(
            label = stringResource(R.string.stats_outcome),
            chips = listOf(
                null to stringResource(R.string.stats_filter_all),
                AlarmEvent.ACTION_DISMISSED to stringResource(R.string.stats_action_dismissed),
                AlarmEvent.ACTION_SNOOZED to stringResource(R.string.stats_action_snoozed),
                AlarmEvent.ACTION_SKIPPED to stringResource(R.string.stats_action_skipped),
                AlarmEvent.ACTION_MISSED to stringResource(R.string.stats_action_missed)
            ),
            selected = selectedAction,
            onSelect = onActionChange
        )

        val dayLocale = LocalConfiguration.current.locales[0]
        FilterChipRow(
            label = stringResource(R.string.stats_day),
            chips = listOf(null to stringResource(R.string.stats_filter_all_days)) +
                DayOfWeek.entries.map { it to it.getDisplayName(java.time.format.TextStyle.SHORT, dayLocale) },
            selected = selectedDay,
            onSelect = onDayChange
        )
    }
}

@Composable
private fun <T> FilterChipRow(
    label: String,
    chips: List<Pair<T?, String>>,
    selected: T?,
    onSelect: (T?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            color = TextSecondary,
            style = MaterialTheme.typography.labelLarge
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            chips.forEach { (value, text) ->
                AppFilterChip(
                    label = text,
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    selectionSemantics = true,
                )
            }
        }
    }
}

@Composable
private fun StatMiniCard(
    label: String,
    value: String,
    color: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    // Padding trimmed from the card's 18dp so three tiles fit side by side.
    AppSurfaceCard(
        modifier = modifier,
        highlighted = true,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp)
    ) {
        // The label under the value names it, so the icon stays silent.
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(AppIconSize.md))
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1)
        Text(label, fontSize = 12.sp, color = TextSecondary)
    }
}

@Composable
private fun WakeStreakBadge(stats: AlarmStats, modifier: Modifier = Modifier) {
    val current = stats.currentStreak
    val best = maxOf(stats.bestStreak, current)
    val goal = stats.nextStreakGoal.coerceAtLeast(3)
    val progress = (current.toFloat() / goal).coerceIn(0f, 1f)

    AppSurfaceCard(modifier = modifier, highlighted = current > 0) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SnoozeYellow.copy(alpha = if (current > 0) 0.18f else 0.08f)
            ) {
                Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.LocalFireDepartment,
                        contentDescription = null,
                        tint = if (current > 0) SnoozeYellow else TextMuted,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (current > 0) {
                        pluralStringResource(R.plurals.stats_wake_streak_days, current, current)
                    } else {
                        stringResource(R.string.stats_wake_streak)
                    },
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = wakeStreakStatus(stats),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppStatusChip(
                        label = pluralStringResource(R.plurals.stats_streak_best_days, best, best),
                        icon = Icons.Default.CheckCircle,
                        color = DismissGreen
                    )
                    AppStatusChip(
                        label = stringResource(R.string.stats_streak_next, goal),
                        icon = Icons.Default.LocalFireDepartment,
                        color = SnoozeYellow
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.stats_next_streak_badge),
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = pluralStringResource(R.plurals.stats_streak_progress_days, goal, current, goal),
                    color = TextMuted,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            // BorderSubtle, not a SurfaceCard tint: the bar sits on a card, so
            // at zero progress it used to vanish and leave a blank gap.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(BorderSubtle, RoundedCornerShape(4.dp))
            ) {
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(8.dp)
                            .background(SnoozeYellow, RoundedCornerShape(4.dp))
                    )
                }
            }
        }
    }
}

@Composable
private fun HealthConnectStatsCard(
    summary: HealthConnectSleepSummary,
    modifier: Modifier = Modifier
) {
    AppSurfaceCard(modifier = modifier, highlighted = summary.permissionGranted && summary.hasRecentSession) {
        AppSectionTitle(
            title = stringResource(R.string.stats_sleep_context),
            description = when {
                summary.availability == HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED ->
                    stringResource(R.string.stats_update_health_connect_before_sleep_sessions)
                summary.availability == HealthConnectAvailability.UNAVAILABLE ->
                    stringResource(R.string.settings_health_unavailable_description)
                !summary.permissionGranted ->
                    stringResource(R.string.stats_grant_sleep_data_access_in_settings)
                summary.hasRecentSession ->
                    stringResource(R.string.stats_recent_health_connect_sessions_stay_local)
                else ->
                    stringResource(R.string.stats_sleep_data_access_is_granted_but)
            }
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppStatusChip(
                label = if (summary.permissionGranted) stringResource(R.string.settings_health_permission_granted) else stringResource(R.string.settings_health_permission_needed),
                icon = if (summary.permissionGranted) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                color = if (summary.permissionGranted) DismissGreen else SnoozeYellow
            )
            AppStatusChip(
                label = pluralStringResource(R.plurals.bedtime_sessions, summary.sessionsRead, summary.sessionsRead),
                icon = Icons.Default.BarChart,
                color = if (summary.sessionsRead > 0) MaterialTheme.colorScheme.primary else TextMuted
            )
            if (summary.hasRecentSession) {
                AppStatusChip(
                    label = stringResource(
                    R.string.stats_sleep_last,
                    formatSleepMinutes(summary.lastSessionDurationMinutes)
                ),
                    icon = Icons.Default.CalendarMonth,
                    color = MaterialTheme.colorScheme.primary
                )
                AppStatusChip(
                    label = stringResource(
                    R.string.stats_sleep_deep,
                    formatSleepMinutes(summary.deepStageMinutes)
                ),
                    icon = Icons.Default.CheckCircle,
                    color = DismissGreen
                )
                AppStatusChip(
                    label = stringResource(
                    R.string.stats_sleep_rem,
                    formatSleepMinutes(summary.remStageMinutes)
                ),
                    icon = Icons.Default.CheckCircle,
                    color = SnoozeYellow
                )
            }
        }
        summary.errorMessage?.let { error ->
            AppInlineNotice(
                title = stringResource(R.string.settings_health_attention),
                message = error,
                icon = Icons.Default.ErrorOutline,
                color = SnoozeYellow
            )
        }
    }
}

@Composable
private fun WakeConsistencyCard(
    result: com.sysadmindoc.alarmclock.domain.WakeConsistencyCalculator.Result?,
    modifier: Modifier = Modifier
) {
    AppSurfaceCard(modifier = modifier) {
        AppSectionTitle(
            title = stringResource(R.string.stats_wake_consistency),
            description = stringResource(R.string.stats_how_steady_wake_up_times)
        )
        if (result == null) {
            Text(
                text = stringResource(R.string.stats_dismiss_few_more_alarms_see),
                color = TextMuted,
                style = MaterialTheme.typography.bodyMedium
            )
        } else {
            val accent = when {
                result.score >= 65 -> DismissGreen
                result.score >= 40 -> SnoozeYellow
                else -> AccentRed
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${result.score}",
                    color = accent,
                    style = MaterialTheme.typography.displaySmall
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(
                            com.sysadmindoc.alarmclock.domain.WakeConsistencyCalculator
                                .labelRes(result.score)
                        ),
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = pluralStringResource(R.plurals.stats_from_recent_wakeups, result.sampleCount, result.sampleCount),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepWakeAnalyticsCard(
    analytics: SleepWakeAnalytics,
    healthConnectEnabled: Boolean,
    sleepPermissionGranted: Boolean,
    modifier: Modifier = Modifier
) {
    val hasSleepData = analytics.points.any { it.sleepMinutes != null }
    val hasWakeData = analytics.points.any { it.hasWakeData }

    AppSurfaceCard(modifier = modifier, highlighted = analytics.hasSleepWakeCorrelation) {
        AppSectionTitle(
            title = stringResource(R.string.stats_sleep_wake_patterns),
            description = sleepWakeAnalyticsDescription(
                analytics = analytics,
                healthConnectEnabled = healthConnectEnabled,
                sleepPermissionGranted = sleepPermissionGranted,
                hasSleepData = hasSleepData,
                hasWakeData = hasWakeData
            )
        )

        if (!analytics.hasAnyData) {
            AppEmptyState(
                icon = Icons.Default.BarChart,
                title = stringResource(R.string.stats_no_sleep_wake_trend_yet),
                description = stringResource(R.string.stats_alarm_history_optional_health_connect)
            )
            return@AppSurfaceCard
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppStatusChip(
                label = stringResource(
                    R.string.stats_sleep_average,
                    formatSleepMinutes(analytics.averageSleepMinutes)
                ),
                icon = Icons.Default.CalendarMonth,
                color = if (hasSleepData) MaterialTheme.colorScheme.primary else TextMuted
            )
            analytics.latestSleepScore?.let { score ->
                AppStatusChip(
                    label = stringResource(R.string.stats_sleep_score, score.toString()),
                    icon = Icons.Default.CheckCircle,
                    color = sleepScoreColor(score)
                )
            }
            if (hasSleepData) {
                AppStatusChip(
                    label = stringResource(
                    R.string.stats_sleep_debt,
                    formatSleepMinutes(analytics.sleepDebtMinutes)
                ),
                    icon = Icons.Default.Snooze,
                    color = if (analytics.sleepDebtMinutes > 0L) SnoozeYellow else DismissGreen
                )
            }
            AppStatusChip(
                label = stringResource(
                    R.string.stats_response_avg,
                    formatSeconds(analytics.averageResponseSec ?: 0)
                ),
                icon = Icons.Default.CheckCircle,
                color = if (analytics.averageResponseSec != null) DismissGreen else TextMuted
            )
            AppStatusChip(
                label = pluralStringResource(R.plurals.stats_snooze_count, analytics.totalSnoozes, analytics.totalSnoozes),
                icon = Icons.Default.Snooze,
                color = if (analytics.totalSnoozes > 0) SnoozeYellow else TextMuted
            )
            AppStatusChip(
                label = pluralStringResource(
                    R.plurals.stats_retries,
                    analytics.totalChallengeRetries,
                    analytics.totalChallengeRetries
                ),
                icon = Icons.Default.ErrorOutline,
                color = if (analytics.totalChallengeRetries > 0) AccentRed else TextMuted
            )
        }

        SleepWakeTrendChart(
            points = analytics.points,
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
        )

        SleepWakeFrictionChart(
            points = analytics.points,
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
        )

        analytics.responseDeltaAfterShortSleepSec?.let { delta ->
            val label = if (delta >= 0) {
                stringResource(R.string.stats_slower_after_short_sleep, formatSignedSeconds(delta))
            } else {
                stringResource(R.string.stats_faster_after_short_sleep, formatSeconds(-delta))
            }
            Text(
                text = label,
                color = if (delta > 0) SnoozeYellow else DismissGreen,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SleepWakeTrendChart(
    points: List<SleepWakeDayPoint>,
    modifier: Modifier = Modifier
) {
    val maxSleep = points.mapNotNull { it.sleepMinutes }.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val maxResponse = points.mapNotNull { it.averageResponseSec }.maxOrNull()?.coerceAtLeast(1) ?: 1

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartLegend(stringResource(R.string.stats_legend_sleep), MaterialTheme.colorScheme.primary)
            ChartLegend(stringResource(R.string.stats_legend_dismiss), DismissGreen)
        }
        Row(
            modifier = modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            points.forEach { point ->
                val sleepRatio = point.sleepMinutes?.let { (it.toFloat() / maxSleep).coerceIn(0.08f, 1f) }
                val responseRatio = point.averageResponseSec?.let { (it.toFloat() / maxResponse).coerceIn(0.08f, 1f) }
                Column(
                    modifier = Modifier.width(34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Row(
                        modifier = Modifier
                            .height(96.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        ChartBar(
                            ratio = sleepRatio,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(11.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        ChartBar(
                            ratio = responseRatio,
                            color = DismissGreen,
                            modifier = Modifier.width(11.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = point.date.format(CHART_DAY_FORMATTER),
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepWakeFrictionChart(
    points: List<SleepWakeDayPoint>,
    modifier: Modifier = Modifier
) {
    val maxFriction = points
        .maxOfOrNull { maxOf(it.snoozeCount, it.challengeRetryCount) }
        ?.coerceAtLeast(1)
        ?: 1

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartLegend(stringResource(R.string.stats_legend_snooze), SnoozeYellow)
            ChartLegend(stringResource(R.string.stats_legend_retry), AccentRed)
        }
        Row(
            modifier = modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            points.forEach { point ->
                val snoozeRatio = point.snoozeCount.takeIf { it > 0 }
                    ?.let { (it.toFloat() / maxFriction).coerceIn(0.08f, 1f) }
                val retryRatio = point.challengeRetryCount.takeIf { it > 0 }
                    ?.let { (it.toFloat() / maxFriction).coerceIn(0.08f, 1f) }
                Column(
                    modifier = Modifier.width(34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Row(
                        modifier = Modifier
                            .height(62.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        ChartBar(
                            ratio = snoozeRatio,
                            color = SnoozeYellow,
                            modifier = Modifier.width(11.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        ChartBar(
                            ratio = retryRatio,
                            color = AccentRed,
                            modifier = Modifier.width(11.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${point.snoozeCount}/${point.challengeRetryCount}",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartBar(
    ratio: Float?,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            // 4dp on an 11dp bar; 8dp rounded it into a capsule. The track
            // was also a SurfaceCard tint on a card, so it never showed.
            .background(BorderSubtle, RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.BottomCenter
    ) {
        ratio?.let {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(it)
                    .background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
            )
        }
    }
}

@Composable
private fun ChartLegend(label: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(color, RoundedCornerShape(6.dp))
        )
        Text(
            text = label,
            color = TextSecondary,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun ActigraphyBucketsCard(
    sessions: List<ActigraphySession>,
    is24Hour: Boolean,
    modifier: Modifier = Modifier
) {
    val latest = sessions.firstOrNull()
    val latestIsSonar = latest?.isSonarSession() == true
    AppSurfaceCard(modifier = modifier, highlighted = latest?.firedEarly == true) {
        AppSectionTitle(
            title = stringResource(R.string.stats_sleep_motion_buckets),
            description = stringResource(
                if (latest == null) {
                    R.string.stats_motion_buckets_empty
                } else if (latestIsSonar) {
                    R.string.stats_motion_buckets_sonar
                } else {
                    R.string.stats_motion_buckets_phone
                }
            )
        )

        if (latest == null) {
            AppEmptyState(
                icon = Icons.Default.BarChart,
                title = stringResource(R.string.stats_no_sleep_motion_sessions_yet),
                description = stringResource(R.string.stats_enable_smart_alarm_window_start)
            )
            return@AppSurfaceCard
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppStatusChip(
                label = stringResource(R.string.stats_min, latest.totalMinutes),
                icon = Icons.Default.CalendarMonth,
                color = MaterialTheme.colorScheme.primary
            )
            AppStatusChip(
                label = when {
                    latestIsSonar -> stringResource(R.string.stats_sonar_session)
                    latest.firedEarly -> stringResource(R.string.stats_fired_early)
                    else -> stringResource(R.string.stats_reached_target)
                },
                icon = Icons.Default.CheckCircle,
                color = when {
                    latestIsSonar -> MaterialTheme.colorScheme.primary
                    latest.firedEarly -> DismissGreen
                    else -> TextMuted
                }
            )
            AppStatusChip(
                label = "${if (latestIsSonar) stringResource(R.string.stats_movement) else stringResource(R.string.stats_motion)} ${"%.0f".format(latest.averageSleepIndex * 100)}%",
                icon = Icons.Default.BarChart,
                color = TextMuted
            )
            AppStatusChip(
                label = if (latestIsSonar) {
                    smartWakeDecisionLabel(latest.decisionReason)
                } else {
                    stringResource(R.string.stats_decision, smartWakeDecisionLabel(latest.decisionReason))
                },
                icon = Icons.Default.Search,
                color = if (latest.firedEarly || latestIsSonar) DismissGreen else TextMuted
            )
        }

        StageDistributionBar(session = latest)

        sessions.take(3).forEachIndexed { index, session ->
            ActigraphySessionRow(session = session, is24Hour = is24Hour)
            if (index != sessions.take(3).lastIndex) {
                HorizontalDivider(color = TextMuted.copy(alpha = 0.16f))
            }
        }
    }
}

@Composable
private fun StageDistributionBar(session: ActigraphySession) {
    val total = session.totalMinutes.coerceAtLeast(1)
    val sonar = session.isSonarSession()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                // Clipped so the colored segments keep the corners; 4dp because
                // 10dp on a 14dp bar read as a capsule.
                .clip(RoundedCornerShape(4.dp))
                .background(BorderSubtle)
        ) {
            StageSegment(session.awakeMinutes, total, AccentRed)
            StageSegment(session.lightMinutes, total, SnoozeYellow)
            StageSegment(session.deepMinutes, total, DismissGreen)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ChartLegend("${if (sonar) stringResource(R.string.stats_movement) else stringResource(R.string.stats_awake_motion)} ${formatSleepMinutes(session.awakeMinutes.toLong())}", AccentRed)
            ChartLegend("${if (sonar) stringResource(R.string.stats_restless) else stringResource(R.string.stats_light_motion)} ${formatSleepMinutes(session.lightMinutes.toLong())}", SnoozeYellow)
            ChartLegend("${if (sonar) stringResource(R.string.stats_still) else stringResource(R.string.stats_still_motion)} ${formatSleepMinutes(session.deepMinutes.toLong())}", DismissGreen)
        }
    }
}

@Composable
private fun RowScope.StageSegment(minutes: Int, total: Int, color: Color) {
    if (minutes <= 0) return
    Box(
        modifier = Modifier
            .weight(minutes.toFloat() / total)
            .fillMaxHeight()
            .background(color)
    )
}

@Composable
private fun ActigraphySessionRow(session: ActigraphySession, is24Hour: Boolean) {
    val sonar = session.isSonarSession()
    val ended = remember(session.endedAt, is24Hour) {
        Instant.ofEpochMilli(session.endedAt)
            .atZone(ZoneId.systemDefault())
            .format(
                DateTimeFormatter.ofPattern(AlarmTimeFormatter.dateTimePattern("MMMd", "MMM d, ", is24Hour))
            )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.BarChart,
            // Outcome is otherwise conveyed by tint alone on this row.
            contentDescription = when {
                sonar -> stringResource(R.string.stats_sonar_session)
                session.firedEarly -> stringResource(R.string.stats_fired_early)
                else -> stringResource(R.string.stats_reached_target)
            },
            tint = if (session.firedEarly || sonar) DismissGreen else TextMuted,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = ended,
                color = TextPrimary,
                style = MaterialTheme.typography.titleSmall
            )
            if (sonar) {
                Text(
                    text = stringResource(R.string.stats_m_movement_m_restless_m_still, session.awakeMinutes, session.lightMinutes, session.deepMinutes),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
            Text(
                text = stringResource(R.string.stats_m_awake_motion_m_light_motion, session.awakeMinutes, session.lightMinutes, session.deepMinutes),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            }
            Text(
                text = smartWakeDecisionDetail(session),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun smartWakeDecisionDetail(session: ActigraphySession): String {
    val observed = session.observedMinutesBeforeDecision.coerceAtLeast(0)
    if (session.isSonarSession()) {
        return stringResource(R.string.stats_sonar_decision_detail, observed)
    }
    return stringResource(
        R.string.stats_motion_decision_detail,
        smartWakeDecisionLabel(session.decisionReason),
        observed,
        session.smartWakeMode.lowercase()
    )
}

@Composable
private fun smartWakeDecisionLabel(reason: String): String = when (reason) {
    "FIRE_LIGHT_MOTION" -> stringResource(R.string.stats_reason_light_motion)
    "WAIT_INSUFFICIENT_DATA" -> stringResource(R.string.stats_reason_not_enough_data)
    "WAIT_TOO_ACTIVE" -> stringResource(R.string.stats_reason_too_active)
    "WAIT_DEEP_OR_STILL" -> stringResource(R.string.stats_reason_still_motion)
    "WAIT_LIGHT_NOT_STABLE" -> stringResource(R.string.stats_reason_unstable_light_motion)
    "WAIT_FINAL_MINUTE" -> stringResource(R.string.stats_reason_final_minute)
    "WAIT_SERVICE_TIMEOUT" -> stringResource(R.string.stats_reason_service_timeout)
    "SONAR_STOPPED" -> stringResource(R.string.stats_reason_session_stopped)
    "SONAR_START_FAILED" -> stringResource(R.string.stats_reason_start_failed)
    "REACHED_TARGET" -> stringResource(R.string.stats_reason_target_time)
    "UNKNOWN" -> stringResource(R.string.stats_reason_unknown)
    else -> reason.lowercase().replace('_', ' ')
}

private fun ActigraphySession.isSonarSession(): Boolean = smartWakeMode == "SONAR"

@Composable
private fun BreakdownRow(label: String, count: Int, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, RoundedCornerShape(8.dp))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(label, color = TextPrimary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(count.toString(), color = TextSecondary, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DayOfWeekChart(counts: Map<DayOfWeek, Int>, modifier: Modifier = Modifier) {
    val maxCount = counts.values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val dayLocale = LocalConfiguration.current.locales[0]

    Row(modifier = modifier, verticalAlignment = Alignment.Bottom) {
        DayOfWeek.entries.forEach { day ->
            val count = counts[day] ?: 0
            val heightRatio = if (count == 0) 0.08f else count.toFloat() / maxCount

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Text(
                    text = count.toString(),
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .fillMaxHeight(heightRatio)
                        .background(
                            color = if (count > 0) MaterialTheme.colorScheme.primary else BorderSubtle,
                            // 4dp, not 10: an empty day's short stub rounded
                            // into a dome at 10.
                            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                        )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = day.getDisplayName(java.time.format.TextStyle.SHORT, dayLocale),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun EventRow(event: AlarmEvent, is24Hour: Boolean) {
    val timeStr = remember(event.firedAt, is24Hour) {
        val pattern = AlarmTimeFormatter.dateTimePattern("MMMd", "MMM d, ", is24Hour)
        Instant.ofEpochMilli(event.firedAt)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern(pattern))
    }

    val (actionIcon, actionColor, actionLabel) = when (event.action) {
        AlarmEvent.ACTION_DISMISSED -> Triple(Icons.Default.CheckCircle, DismissGreen, R.string.stats_action_dismissed)
        AlarmEvent.ACTION_SNOOZED -> Triple(Icons.Default.Snooze, SnoozeYellow, R.string.stats_action_snoozed)
        AlarmEvent.ACTION_SKIPPED -> Triple(Icons.Default.SkipNext, MaterialTheme.colorScheme.primary, R.string.stats_action_skipped)
        AlarmEvent.ACTION_MISSED -> Triple(Icons.Default.ErrorOutline, AccentRed, R.string.stats_action_missed)
        else -> Triple(Icons.Default.BarChart, TextMuted, R.string.stats_action_other)
    }.let { (icon, color, labelRes) -> Triple(icon, color, stringResource(labelRes)) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = actionColor.copy(alpha = 0.14f)
        ) {
            Box(
                modifier = Modifier.size(42.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(actionIcon, contentDescription = actionLabel, tint = actionColor, modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = event.alarmLabel.ifBlank { stringResource(R.string.stats_default_alarm_label) },
                color = TextPrimary,
                style = MaterialTheme.typography.titleSmall
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppStatusChip(
                    label = actionLabel,
                    color = actionColor
                )
                AppStatusChip(
                    label = timeStr,
                    icon = Icons.Default.CalendarMonth,
                    color = TextMuted
                )
            }
        }
        if (event.responseTimeMs > 0 || event.challengeRetryCount > 0) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (event.responseTimeMs > 0) {
                    AppStatusChip(
                        label = stringResource(R.string.bedtime_duration_seconds, (event.responseTimeMs / 1000).toInt()),
                        color = TextMuted
                    )
                }
                if (event.challengeRetryCount > 0) {
                    AppStatusChip(
                        label = pluralStringResource(
                            R.plurals.stats_retries,
                            event.challengeRetryCount,
                            event.challengeRetryCount
                        ),
                        color = AccentRed
                    )
                }
            }
        }
    }
}

@Composable
private fun wakeStreakBadgeLabel(stats: AlarmStats): String {
    return if (stats.currentStreak > 0) {
        stringResource(R.string.stats_streak_badge, dayCountLabel(stats.currentStreak))
    } else {
        stringResource(R.string.stats_start_streak)
    }
}

@Composable
private fun wakeStreakStatus(stats: AlarmStats): String {
    return when {
        stats.currentStreak == 0 -> stringResource(R.string.stats_dismiss_one_alarm_to_start_building)
        stats.streakIncludesToday -> stringResource(R.string.stats_today_s_wake_is_already_counted)
        else -> stringResource(R.string.stats_still_alive_from_yesterday_dismiss_today)
    }
}

@Composable
private fun dayCountLabel(days: Int): String =
    pluralStringResource(R.plurals.stats_day_count, days, days)

@Composable
private fun compactDays(days: Int): String = stringResource(R.string.time_unit_d, days)

@Composable
private fun sleepWakeAnalyticsDescription(
    analytics: SleepWakeAnalytics,
    healthConnectEnabled: Boolean,
    sleepPermissionGranted: Boolean,
    hasSleepData: Boolean,
    hasWakeData: Boolean
): String {
    return when {
        analytics.hasSleepWakeCorrelation ->
            stringResource(R.string.stats_compares_recent_sleep_duration_with_dismiss)
        !healthConnectEnabled ->
            stringResource(R.string.stats_enable_health_connect_to_layer_sleep)
        !sleepPermissionGranted ->
            stringResource(R.string.stats_grant_read_sleep_to_add_sleep)
        hasSleepData && !hasWakeData ->
            stringResource(R.string.stats_sleep_sessions_are_ready_alarm_outcomes)
        !hasSleepData && hasWakeData ->
            stringResource(R.string.stats_wake_behavior_bars_are_ready_sleep)
        else ->
            stringResource(R.string.stats_recent_sleep_sessions_and_alarm_outcomes)
    }
}

@Composable
private fun formatSeconds(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) {
        stringResource(R.string.bedtime_duration_minutes_seconds, mins, secs)
    } else {
        stringResource(R.string.bedtime_duration_seconds, secs)
    }
}

@Composable
private fun formatSignedSeconds(seconds: Int): String = "+${formatSeconds(seconds)}"

private fun sleepScoreColor(score: Int): Color = when {
    score >= 85 -> DismissGreen
    score >= 70 -> SnoozeYellow
    else -> AccentRed
}

@Composable
private fun formatSleepMinutes(minutes: Long?): String {
    val value = (minutes ?: 0L).toInt()
    val hours = value / 60
    val mins = value % 60
    return when {
        hours > 0 && mins > 0 -> stringResource(R.string.bedtime_duration_hours_minutes, hours, mins)
        hours > 0 -> stringResource(R.string.bedtime_duration_hours, hours)
        else -> stringResource(R.string.bedtime_duration_minutes, mins)
    }
}

private val CHART_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("E")
