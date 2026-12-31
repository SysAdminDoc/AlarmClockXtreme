package com.sysadmindoc.alarmclock.ui.onboarding

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.ui.alarmlist.repeatLabel
import com.sysadmindoc.alarmclock.ui.components.AppInlineNotice
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest
import com.sysadmindoc.alarmclock.ui.theme.AccentBlue
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.LocalMotionEnabled
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceLight
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.ui.theme.motionSpec
import com.sysadmindoc.alarmclock.util.AlarmAlertAccess
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.util.ManufacturerCompat
import kotlinx.coroutines.launch
import com.sysadmindoc.alarmclock.R
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

data class OnboardingPage(
    val icon: ImageVector,
    // Resource ids, not strings: the page list is a top-level val, so it is
    // built long before there is a composition to read resources from.
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val accentColor: Color,
    val highlightRes: List<Int>
)

internal val onboardingPages = listOf(
    OnboardingPage(
        icon = Icons.Default.Alarm,
        titleRes = R.string.onboarding_reliable_wake_ups,
        descriptionRes = R.string.onboarding_alarmclockxtreme_built_stay_dependable_even,
        accentColor = AccentBlue,
        highlightRes = listOf(
            R.string.onboarding_highlight_exact_alarms,
            R.string.onboarding_highlight_battery_guidance
        )
    ),
    OnboardingPage(
        icon = Icons.Default.Psychology,
        titleRes = R.string.onboarding_wake_up_real,
        descriptionRes = R.string.onboarding_challenge_based_dismiss_flows_help,
        accentColor = SnoozeYellow,
        highlightRes = listOf(
            R.string.onboarding_highlight_challenge_types,
            R.string.onboarding_highlight_layer_challenges
        )
    ),
    OnboardingPage(
        icon = Icons.Default.WbSunny,
        titleRes = R.string.onboarding_start_day_informed,
        descriptionRes = R.string.onboarding_see_weather_calendar_next_alarm,
        accentColor = DismissGreen,
        highlightRes = listOf(
            R.string.onboarding_highlight_daily_dashboard,
            R.string.onboarding_highlight_no_clutter
        )
    ),
    OnboardingPage(
        icon = Icons.Default.Shield,
        titleRes = R.string.onboarding_private_by_default,
        descriptionRes = R.string.onboarding_no_ads_no_tracking_no,
        // Brand blue, not AccentRed: red is the error color, and this page
        // carries the "Finish setup" button and the readiness checklist.
        accentColor = AccentBlue,
        highlightRes = listOf(
            R.string.onboarding_highlight_optional_permissions,
            R.string.onboarding_highlight_data_stays_local
        )
    )
)

private enum class TestAlarmNoticeTone {
    Guidance,
    Scheduled,
    Success,
    Error
}

/** [offerFirstAlarm] is for first-time setup, which also offers the update check. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    openReadinessChecklist: Boolean = false,
    offerFirstAlarm: Boolean = false,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val firstAlarm by viewModel.firstAlarm.collectAsStateWithLifecycle()
    val updateCheck by viewModel.updateCheck.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(
        initialPage = if (openReadinessChecklist) onboardingPages.lastIndex else 0,
        pageCount = { onboardingPages.size }
    )
    val scope = rememberCoroutineScope()
    val motionEnabled = LocalMotionEnabled.current
    val isLastPage = pagerState.currentPage == onboardingPages.lastIndex
    var readiness by remember { mutableStateOf(OnboardingReadiness.from(context)) }
    var testAlarmStatus by remember { mutableStateOf("") }
    val testAlarmFailureText = stringResource(R.string.onboarding_could_not_schedule_the_test_alarm)
    var testAlarmNoticeTone by remember { mutableStateOf(TestAlarmNoticeTone.Guidance) }
    val lifecycleOwner = LocalLifecycleOwner.current

    val notificationRequest = rememberPermissionRequest(
        *alarmNotificationPermissions(),
        openSettings = { it.openNotificationSettings() }
    ) {
        readiness = OnboardingReadiness.from(context)
    }

    val testAlarmCompletedText = stringResource(R.string.onboarding_test_alarm_completed_detail)
    val testAlarmScheduledText = stringResource(R.string.onboarding_test_alarm_scheduled_detail)

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updatedReadiness = OnboardingReadiness.from(context)
                if (updatedReadiness.testAlarmReady && !readiness.testAlarmReady) {
                    testAlarmStatus = testAlarmCompletedText
                    testAlarmNoticeTone = TestAlarmNoticeTone.Success
                }
                readiness = updatedReadiness
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        SurfaceLight,
                        SurfaceDark
                    )
                )
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            onboardingPages[pagerState.currentPage].accentColor.copy(alpha = 0.16f),
                            Color.Transparent
                        )
                    )
                )
        )

        // A cover screen or large text leaves too little room for everything:
        // the page keeps its space, and the greeting and dots give theirs up.
        val short = maxHeight < SHORT_SCREEN * LocalDensity.current.fontScale.coerceAtLeast(1f)

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            if (!short || !isLastPage) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = if (short) 4.dp else 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (short) {
                        OnboardingStepText(
                            step = pagerState.currentPage + 1,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AppStatusChip(
                                label = stringResource(R.string.onboarding_welcome),
                                icon = Icons.Default.Alarm,
                                color = onboardingPages[pagerState.currentPage].accentColor
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                color = TextPrimary,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.onboarding_dependable_mornings_less_friction),
                                color = TextMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (!isLastPage) {
                        AppTextButton(
                            onClick = onComplete,
                            modifier = Modifier.heightIn(min = 56.dp)
                        ) {
                            Text(stringResource(R.string.onboarding_set_up_later), color = TextMuted)
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                if (page != onboardingPages.lastIndex) {
                    OnboardingPageContent(page = onboardingPages[page])
                    return@HorizontalPager
                }
                // Scrolls, so a short screen or large text can't push the
                // buttons under it off the screen.
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    AppSurfaceCard(
                        modifier = Modifier.fillMaxWidth(),
                        highlighted = true,
                        contentPadding = PaddingValues(10.dp)
                    ) {
                        // Wraps, so a long translation of the first chip
                        // moves "Optional" to its own line instead of
                        // squeezing it until it breaks mid-word.
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppStatusChip(
                                label = stringResource(R.string.onboarding_recommended_setup),
                                icon = Icons.Default.Shield,
                                color = onboardingPages[page].accentColor
                            )
                            AppStatusChip(
                                label = stringResource(R.string.onboarding_optional),
                                color = TextMuted
                            )
                        }

                        ReadinessMiniRow(
                            icon = Icons.Default.Alarm,
                            title = stringResource(R.string.settings_exact_alarm_access),
                            ready = readiness.exactAlarmReady,
                            actionLabel = stringResource(R.string.onboarding_open),
                            onAction = { context.openExactAlarmSettings() }
                        )
                        ReadinessMiniRow(
                            icon = Icons.Default.NotificationsActive,
                            title = stringResource(R.string.settings_alarm_notifications),
                            ready = readiness.notificationsReady,
                            actionLabel = stringResource(R.string.onboarding_enable),
                            onAction = {
                                if (alarmNotificationPermissions().isNotEmpty()) {
                                    notificationRequest()
                                } else {
                                    context.openNotificationSettings()
                                }
                            }
                        )
                        if (readiness.fullScreenRelevant) {
                            ReadinessMiniRow(
                                icon = Icons.Default.Fullscreen,
                                title = stringResource(R.string.settings_fullscreen_access),
                                ready = readiness.fullScreenReady == true,
                                actionLabel = stringResource(R.string.onboarding_open),
                                onAction = { context.openFullScreenAlarmSettings() }
                            )
                        }
                        ReadinessMiniRow(
                            icon = Icons.Default.BatteryAlert,
                            title = stringResource(R.string.settings_battery_protection),
                            ready = readiness.batteryReady,
                            actionLabel = stringResource(R.string.onboarding_open),
                            onAction = { ManufacturerCompat.openBatterySettings(context) }
                        )
                        ReadinessMiniRow(
                            icon = Icons.Default.Alarm,
                            title = stringResource(R.string.onboarding_test_alarm),
                            ready = readiness.testAlarmReady,
                            actionLabel = stringResource(R.string.onboarding_run),
                            onAction = {
                                OnboardingTestAlarm.schedule(context).fold(
                                    onSuccess = {
                                        testAlarmStatus = testAlarmScheduledText
                                        testAlarmNoticeTone = TestAlarmNoticeTone.Scheduled
                                        readiness = OnboardingReadiness.from(context)
                                    },
                                    onFailure = { error ->
                                        testAlarmStatus = error.message ?: testAlarmFailureText
                                        testAlarmNoticeTone = TestAlarmNoticeTone.Error
                                    }
                                )
                            }
                        )
                        firstAlarm?.takeIf { offerFirstAlarm }?.let { offer ->
                            FirstAlarmRow(
                                offer = offer,
                                onToggle = { on -> viewModel.setFirstAlarm(offer.alarm, on) }
                            )
                        }
                        if (offerFirstAlarm) {
                            OnboardingSwitchRow(
                                icon = Icons.Default.SystemUpdate,
                                title = stringResource(R.string.settings_update_check),
                                description = stringResource(R.string.onboarding_update_check_description),
                                checked = updateCheck,
                                onToggle = viewModel::setUpdateCheck
                            )
                        }
                        AppInlineNotice(
                            title = when (testAlarmNoticeTone) {
                                TestAlarmNoticeTone.Guidance -> stringResource(R.string.onboarding_before_tonight)
                                TestAlarmNoticeTone.Scheduled -> stringResource(R.string.onboarding_test_alarm_scheduled)
                                TestAlarmNoticeTone.Success -> stringResource(R.string.onboarding_test_alarm_completed)
                                TestAlarmNoticeTone.Error -> stringResource(R.string.onboarding_test_alarm_unavailable)
                            },
                            message = testAlarmStatus.ifBlank {
                                stringResource(R.string.onboarding_readiness_review)
                            },
                            icon = when (testAlarmNoticeTone) {
                                TestAlarmNoticeTone.Guidance -> Icons.Default.Shield
                                TestAlarmNoticeTone.Scheduled -> Icons.Default.Alarm
                                TestAlarmNoticeTone.Success -> Icons.Default.CheckCircle
                                TestAlarmNoticeTone.Error -> Icons.Default.Warning
                            },
                            color = when (testAlarmNoticeTone) {
                                TestAlarmNoticeTone.Guidance -> MaterialTheme.colorScheme.primary
                                TestAlarmNoticeTone.Scheduled -> MaterialTheme.colorScheme.primary
                                TestAlarmNoticeTone.Success -> DismissGreen
                                TestAlarmNoticeTone.Error -> AccentRed
                            }
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = 24.dp,
                        vertical = when {
                            short -> 8.dp
                            isLastPage -> 16.dp
                            else -> 28.dp
                        }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (short || isLastPage) 10.dp else 16.dp)
            ) {
                if (!short) Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    repeat(onboardingPages.size) { index ->
                        val isActive = index == pagerState.currentPage
                        val dotWidth by animateDpAsState(
                            targetValue = if (isActive) 20.dp else 8.dp,
                            animationSpec = motionSpec(tween(durationMillis = 250)),
                            label = "dotWidth$index"
                        )
                        Box(
                            modifier = Modifier
                                .size(dotWidth, 8.dp)
                                // Square like the active bar: a 4dp radius on
                                // an 8dp dot is a circle.
                                .background(
                                    if (isActive) onboardingPages[pagerState.currentPage].accentColor
                                    else onboardingPages[pagerState.currentPage].accentColor.copy(alpha = 0.22f)
                                )
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isLastPage) {
                            when {
                                readiness.notificationsReady -> onComplete()
                                alarmNotificationPermissions().isNotEmpty() -> notificationRequest()
                                else -> context.openNotificationSettings()
                            }
                        } else {
                            scope.launch {
                                val next = pagerState.currentPage + 1
                                if (motionEnabled) pagerState.animateScrollToPage(next) else pagerState.scrollToPage(next)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = onboardingPages[pagerState.currentPage].accentColor, contentColor = accentForeground(onboardingPages[pagerState.currentPage].accentColor)),
                    shape = AppButtonShape
                ) {
                    Text(
                        text = when {
                            !isLastPage -> stringResource(R.string.whats_new_continue)
                            readiness.notificationsReady -> stringResource(R.string.onboarding_finish_setup)
                            else -> stringResource(R.string.onboarding_enable_alarm_alerts)
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Once alerts are on, "Finish setup" already completes, so a
                // second finish button only repeated it.
                if (isLastPage && !readiness.notificationsReady) {
                    val finishDescription = stringResource(R.string.onboarding_finish_setup_without_alarm_alerts)
                    AppTextButton(
                        onClick = onComplete,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .semantics {
                                contentDescription = finishDescription
                                role = Role.Button
                            }
                    ) {
                        Text(stringResource(R.string.onboarding_skip_permissions), color = TextMuted)
                    }
                }

                if (!isLastPage && !short) {
                    OnboardingStepText(step = pagerState.currentPage + 1)
                }
            }
        }
    }
}

/** Screens shorter than this, times the text size, get the compact layout. */
private val SHORT_SCREEN = 480.dp

@Composable
private fun OnboardingStepText(step: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.onboarding_step_of, step, onboardingPages.size),
        color = TextMuted,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier
    )
}

private fun alarmNotificationPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
}.toTypedArray()

@Composable
private fun OnboardingPageContent(
    page: OnboardingPage
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AppSurfaceCard(
            modifier = Modifier.fillMaxWidth(),
            highlighted = true,
            contentPadding = PaddingValues(18.dp)
        ) {
            OnboardingIconTile(
                page = page,
                size = 112.dp,
                iconSize = 52.dp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(page.titleRes),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(page.descriptionRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                page.highlightRes.forEach { highlight ->
                    FeatureRow(
                        text = stringResource(highlight),
                        accent = page.accentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingIconTile(
    page: OnboardingPage,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        page.accentColor.copy(alpha = 0.28f),
                        page.accentColor.copy(alpha = 0.06f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = page.icon,
            contentDescription = stringResource(page.titleRes),
            tint = page.accentColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun FeatureRow(text: String, accent: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(accent)
        )
        Text(
            text = text,
            color = TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

/** The alarm the install came with. Off until this switch or the alarm list turns it on. */
@Composable
private fun FirstAlarmRow(offer: FirstAlarmOffer, onToggle: (Boolean) -> Unit) {
    val alarm = offer.alarm
    OnboardingSwitchRow(
        icon = Icons.Default.Alarm,
        title = stringResource(
            R.string.onboarding_first_alarm,
            AlarmTimeFormatter.format(alarm.hour, alarm.minute, offer.is24Hour)
        ),
        description = stringResource(
            if (alarm.isEnabled) R.string.onboarding_first_alarm_on else R.string.onboarding_first_alarm_off,
            alarm.repeatLabel(LocalContext.current)
        ),
        checked = alarm.isEnabled,
        onToggle = onToggle
    )
}

@Composable
private fun OnboardingSwitchRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onToggle),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) DismissGreen else TextMuted,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
            Text(text = description, color = TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null, colors = appSwitchColors())
    }
}

@Composable
private fun ReadinessMiniRow(
    icon: ImageVector,
    title: String,
    ready: Boolean,
    actionLabel: String = stringResource(R.string.onboarding_review),
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // A check once ready, like the Settings readiness rows, so the state
        // doesn't rest on green versus yellow alone.
        Icon(
            imageVector = if (ready) Icons.Default.CheckCircle else icon,
            contentDescription = null,
            tint = if (ready) DismissGreen else SnoozeYellow,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            color = TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        AppTextButton(onClick = onAction, enabled = !ready) {
            Text(if (ready) stringResource(R.string.onboarding_ready) else actionLabel)
        }
    }
}

private data class OnboardingReadiness(
    val exactAlarmReady: Boolean,
    val notificationsReady: Boolean,
    val fullScreenRelevant: Boolean,
    val fullScreenReady: Boolean?,
    val batteryReady: Boolean,
    val testAlarmReady: Boolean
) {
    companion object {
        fun from(context: Context): OnboardingReadiness {
            val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
            } else {
                true
            }
            return OnboardingReadiness(
                exactAlarmReady = exact,
                notificationsReady = AlarmAlertAccess.notificationsOn(context),
                fullScreenRelevant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                fullScreenReady = AlarmAlertAccess.canUseFullScreenIntent(context),
                batteryReady = ManufacturerCompat.isIgnoringBatteryOptimizations(context),
                testAlarmReady = OnboardingTestAlarm.isCompleted(context)
            )
        }
    }
}

private fun Context.openExactAlarmSettings() {
    val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:$packageName")
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
    }
    startActivityWithFallback(primary)
}

// Before Android 13 there's no permission to ask for, only this switch.
private fun Context.openNotificationSettings() = startActivityWithFallback(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
)

private fun Context.openFullScreenAlarmSettings() {
    val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
            data = Uri.parse("package:$packageName")
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
    }
    startActivityWithFallback(primary)
}

private fun Context.startActivityWithFallback(primary: Intent) {
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:$packageName")
    }
    runCatching { startActivity(primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
