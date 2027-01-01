package com.sysadmindoc.alarmclock.ui.timer

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.horizontalBleed
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.BorderSubtle
import com.sysadmindoc.alarmclock.ui.theme.ClockTimeLarge
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.SurfaceMedium
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.LocalMotionEnabled
import com.sysadmindoc.alarmclock.ui.theme.motionSpec
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

@Composable
fun TimerScreen(
    onOpenStopwatch: () -> Unit = {},
    viewModel: TimerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Notification Restart, Assistant SET_TIMER, and notification dismissals
    // write the persisted store directly while this ViewModel stays alive;
    // resync whenever the screen returns to the foreground.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                viewModel.resyncFromStore()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // v1.7.5: switched to verticalScroll so the build-a-timer card is
    // always visible. The previous weight(1f)-on-AppSurfaceCard layout
    // depended on the Card honoring the weight allocation, but Card wraps
    // content and ignored it — so on devices with no active timers, only
    // the hero rendered and the bottom of the screen was empty.
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Stop sits beside Pause and removes the timer outright. Immediate, per the
    // no-confirmation-dialogs rule, with an undo as the safety net.
    // Read inside the coroutine would be outside composition.
    val stoppedMessage = stringResource(R.string.timer_timer_stopped)
    val undoLabel = stringResource(R.string.timer_undo)
    val onStopTimer: (Int) -> Unit = { timerId ->
        viewModel.stop(timerId)
        if (viewModel.canUndoStop) {
            scope.launch {
                val action = snackbarHostState.showSnackbar(
                    message = stoppedMessage,
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short
                )
                if (action == SnackbarResult.ActionPerformed) {
                    viewModel.undoStop()
                } else {
                    viewModel.clearUndoStop()
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(SurfaceDark)) {
    // Takes what Start leaves, so running timers never push it below the fold.
    Box(modifier = Modifier.weight(1f, fill = false)) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
    ) {
        AlarmClockHeroHeader(
            title = stringResource(R.string.timer_title),
            subtitle = if (state.activeTimers.isEmpty()) {
                ""
            } else {
                pluralStringResource(
                    R.plurals.timer_active_count,
                    state.activeTimers.size,
                    state.activeTimers.size
                )
            },
            actions = {
                AppTextButton(onClick = onOpenStopwatch) {
                    Text(stringResource(R.string.nav_stopwatch))
                }
            }
        )

        if (state.activeTimers.isNotEmpty()) {
            // v1.7.5: LazyColumn → forEach because the parent Column is now
            // verticalScroll-able. Active-timer counts are tiny (typically
            // <10) so the laziness gain is negligible vs the layout
            // simplicity gain.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AppSectionTitle(
                    title = stringResource(R.string.timer_screen_active_timers)
                )
                state.activeTimers.forEach { timer ->
                    ActiveTimerCard(
                        timer = timer,
                        onPause = { viewModel.pause(timer.id) },
                        onResume = { viewModel.resume(timer.id) },
                        onStop = { onStopTimer(timer.id) },
                        onDismiss = { viewModel.dismissFinished(timer.id) }
                    )
                }
            }
        }

        TimerInputView(
            state = state,
            viewModel = viewModel,
            modifier = Modifier.fillMaxWidth()
        )
    }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

        StartTimerButton(enabled = state.canStart, onStart = viewModel::start)
    }
}

@Composable
private fun ActiveTimerCard(
    timer: TimerInstance,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit
) {
    val isFinished = timer.state == TimerState.FINISHED
    val defaultTimerName = stringResource(R.string.timer_default_name)
    val pulseAlpha = if (LocalMotionEnabled.current) {
        rememberInfiniteTransition(label = stringResource(R.string.timer_screen_timer_finished)).animateFloat(
            initialValue = 0.52f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(720, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "timer-pulse"
        ).value
    } else {
        1f
    }

    AppSurfaceCard(highlighted = isFinished) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TimerProgressRing(timer = timer, pulseAlpha = pulseAlpha)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        timer.label.ifBlank { stringResource(R.string.timer_default_label) },
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = if (isFinished) stringResource(R.string.timer_time_s_up) else String.format(
                            "%02d:%02d:%02d",
                            timer.displayHours,
                            timer.displayMinutes,
                            timer.displaySeconds
                        ),
                        color = if (isFinished) AccentRed else TextPrimary,
                        style = MaterialTheme.typography.headlineSmall
                    )
                    if (timer.state == TimerState.PAUSED) {
                        AppStatusChip(label = stringResource(R.string.timer_paused), icon = Icons.Default.Pause, color = SnoozeYellow)
                    }
                    // Running out is the event that matters, and it was
                    // signalled only by a colour change and a pulse.
                    if (isFinished) {
                        Text(
                            text = stringResource(
                                R.string.timer_finished,
                                timer.label.ifBlank { defaultTimerName }
                            ),
                            color = AccentRed,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Assertive
                            }
                        )
                    }
                }
            }

            if (isFinished) {
                Button(
                    onClick = onDismiss,
                    shape = AppButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = accentForeground(AccentRed))
                ) {
                    Text(stringResource(R.string.timer_dismiss))
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onStop) {
                        Icon(Icons.Default.Stop, stringResource(R.string.timer_stop_timer), tint = AccentRed)
                    }
                    IconButton(onClick = { if (timer.state == TimerState.RUNNING) onPause() else onResume() }) {
                        Icon(
                            if (timer.state == TimerState.RUNNING) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (timer.state == TimerState.RUNNING) stringResource(R.string.timer_pause_timer) else stringResource(R.string.timer_resume_timer),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerProgressRing(timer: TimerInstance, pulseAlpha: Float) {
    val animatedProgress by animateFloatAsState(
        targetValue = timer.progress,
        animationSpec = tween(100),
        label = stringResource(R.string.timer_screen_timer_progress)
    )
    val accent = MaterialTheme.colorScheme.primary

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(54.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 4.dp.toPx()
            val radius = (size.minDimension - strokeWidth) / 2
            val topLeft = Offset(
                (size.width - radius * 2) / 2,
                (size.height - radius * 2) / 2
            )
            // The track sits on a card, so it can't be the card's own color.
            drawArc(
                color = BorderSubtle,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            if (timer.state != TimerState.FINISHED) {
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = animatedProgress * 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }

        Icon(
            imageVector = if (timer.state == TimerState.FINISHED) Icons.Default.TimerOff else Icons.Default.Timer,
            contentDescription = null,
            tint = if (timer.state == TimerState.FINISHED) AccentRed.copy(alpha = pulseAlpha) else TextMuted
        )
    }
}

@Composable
private fun TimerInputView(state: TimerUiState, viewModel: TimerViewModel, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val locale = LocalConfiguration.current.locales[0]
        Text(
            text = String.format(
                locale,
                "%02d:%02d:%02d",
                state.inputHours,
                state.inputMinutes,
                state.inputSeconds
            ),
            modifier = Modifier.fillMaxWidth(),
            style = ClockTimeLarge,
            color = TextPrimary,
            textAlign = TextAlign.Center
        )

        if (state.inputDigits.isNotBlank()) {
            AppTextButton(onClick = viewModel::clearInput) {
                Text(stringResource(R.string.timer_screen_clear_entry), color = TextMuted)
            }
        }

        // Scrolls edge to edge so the last chip slides off the screen, not off
        // a cut line at the gutter.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalBleed(16.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            defaultPresets.forEach { preset ->
                AppFilterChip(
                    label = stringResource(R.string.timer_preset_minutes, (preset.seconds / 60).toInt()),
                    selected = false,
                    onClick = { viewModel.selectPreset(preset) },
                )
            }
        }

        // Digit pads stay 1 2 3 left to right in RTL languages, as the
        // dialer and calculator do. Mirrored, the keys read 3 2 1.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            NumPad(
                onDigit = viewModel::appendDigit,
                onDoubleZero = viewModel::appendDoubleZero,
                onDelete = viewModel::deleteDigit
            )
        }
    }
}

@Composable
private fun StartTimerButton(enabled: Boolean, onStart: () -> Unit) {
    Button(
        onClick = onStart,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp)
            .height(56.dp),
        shape = AppButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
            disabledContentColor = TextMuted
        )
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text(stringResource(R.string.timer_start), style = MaterialTheme.typography.labelLarge)
    }
}

private val PAD_MAX_WIDTH = 420.dp

/** The header, time, presets, Start button and bars that share the screen with the keys. */
private val AROUND_PAD = 490.dp

@Composable
private fun NumPad(
    onDigit: (Int) -> Unit,
    onDoubleZero: () -> Unit,
    onDelete: () -> Unit
) {
    val keys = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, -2, 0, -1)

    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        // Keys as wide as a tablet were so tall that the last two rows, with 0
        // and delete, sat below the fold.
        val padWidth = minOf(maxWidth, PAD_MAX_WIDTH)
        val keyHeight = minOf((padWidth - 24.dp) / 3 / 1.55f, (windowHeight - AROUND_PAD) / 4).coerceAtLeast(48.dp)
        Column(modifier = Modifier.width(padWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            keys.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { key ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        val keyLabel = when (key) {
                            -1 -> stringResource(R.string.alarm_edit_delete_digit)
                            -2 -> stringResource(R.string.timer_add_double_zero)
                            else -> stringResource(R.string.timer_enter, key)
                        }
                        val pressScale by animateFloatAsState(
                            targetValue = if (pressed) 0.97f else 1f,
                            animationSpec = motionSpec(tween(durationMillis = 90, easing = FastOutSlowInEasing)),
                            label = "key-press-scale"
                        )
                        val accent = when (key) {
                            -1 -> AccentRed
                            -2 -> MaterialTheme.colorScheme.primary
                            else -> TextPrimary
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(keyHeight)
                                .semantics { contentDescription = keyLabel }
                                .graphicsLayer {
                                    scaleX = pressScale
                                    scaleY = pressScale
                                }
                                .clickable(
                                    role = Role.Button,
                                    interactionSource = interactionSource,
                                    indication = null
                                ) {
                                    when (key) {
                                        -1 -> onDelete()
                                        -2 -> onDoubleZero()
                                        else -> onDigit(key)
                                    }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (key < 0) SurfaceCard else SurfaceMedium
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        color = if (key < 0) accent.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                when (key) {
                                    -1 -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = null, tint = accent)
                                    -2 -> Text("00", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                                    else -> Text(key.toString(), color = TextPrimary, fontSize = 24.sp, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
