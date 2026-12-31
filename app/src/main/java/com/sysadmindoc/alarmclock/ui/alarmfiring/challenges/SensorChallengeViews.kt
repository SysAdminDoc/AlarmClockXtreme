package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.LocalMotionEnabled
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

@Composable
fun ShakeChallengeView(
    challenge: Challenge.ShakeChallenge,
    currentShakes: Int
) {
    val progress = (currentShakes.toFloat() / challenge.requiredShakes).coerceIn(0f, 1f)
    val remaining = (challenge.requiredShakes - currentShakes).coerceAtLeast(0)

    val shakeOffset = if (LocalMotionEnabled.current) {
        rememberInfiniteTransition(label = "shake").animateFloat(
            initialValue = -5f,
            targetValue = 5f,
            animationSpec = infiniteRepeatable(
                animation = tween(100),
                repeatMode = RepeatMode.Reverse
            ),
            label = "shakeAnim"
        ).value
    } else {
        0f
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_strong_shake_helps_break_sleepy))

        ChallengeProgressHero(
            icon = Icons.Default.PhoneAndroid,
            accent = MaterialTheme.colorScheme.primary,
            progress = progress,
            statusLabel = stringResource(R.string.alarmfiring_complete, currentShakes, challenge.requiredShakes),
            summary = if (currentShakes == 0) stringResource(R.string.alarmfiring_start_shaking_to_build_momentum) else pluralStringResource(R.plurals.alarmfiring_shakes_remaining, remaining, remaining)
        ) {
            Icon(
                imageVector = Icons.Default.PhoneAndroid,
                contentDescription = stringResource(R.string.challenge_shake_phone),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(42.dp)
                    .offset(x = shakeOffset.dp)
            )
        }
    }
}


@Composable
fun WalkChallengeView(
    challenge: Challenge.WalkChallenge,
    currentSteps: Int,
    walkStatus: String,
    fallbackAllowed: Boolean,
    onContinueWithoutSensor: () -> Unit
) {
    val progress = (currentSteps.toFloat() / challenge.requiredSteps).coerceIn(0f, 1f)
    val remaining = (challenge.requiredSteps - currentSteps).coerceAtLeast(0)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_walking_few_steps_helps_make))

        ChallengeProgressHero(
            icon = Icons.AutoMirrored.Filled.DirectionsWalk,
            accent = DismissGreen,
            progress = progress,
            statusLabel = stringResource(R.string.alarmfiring_steps, currentSteps, challenge.requiredSteps),
            summary = if (currentSteps == 0) stringResource(R.string.alarmfiring_start_walking_to_build_progress) else pluralStringResource(R.plurals.alarmfiring_steps_remaining, remaining, remaining)
        )

        if (walkStatus.isNotBlank()) {
            ChallengeNotice(
                text = walkStatus,
                accent = SnoozeYellow,
                icon = Icons.Default.WarningAmber
            )
        }

        if (fallbackAllowed) {
            OutlinedButton(
                onClick = onContinueWithoutSensor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.challenge_continue_without_step_count))
            }
        }
    }
}


@Composable
fun SquatChallengeView(
    challenge: Challenge.SquatChallenge,
    currentSquats: Int,
    exerciseStatus: String = "",
    fallbackAllowed: Boolean = false,
    onContinueWithoutSensor: () -> Unit = {}
) {
    val progress = (currentSquats.toFloat() / challenge.requiredSquats).coerceIn(0f, 1f)
    val remaining = (challenge.requiredSquats - currentSquats).coerceAtLeast(0)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_short_movement_burst_makes_harder))

        ChallengeProgressHero(
            icon = Icons.Default.FitnessCenter,
            accent = DismissGreen,
            progress = progress,
            statusLabel = stringResource(R.string.alarmfiring_squats, currentSquats, challenge.requiredSquats),
            summary = if (currentSquats == 0) stringResource(R.string.alarmfiring_start_with_one_clean_squat) else pluralStringResource(R.plurals.alarmfiring_squats_remaining, remaining, remaining)
        )

        ExerciseSensorFallback(exerciseStatus, fallbackAllowed, stringResource(R.string.challenge_continue_without_squat_count), onContinueWithoutSensor)
    }
}

@Composable
fun PushUpChallengeView(
    challenge: Challenge.PushUpChallenge,
    currentPushUps: Int,
    exerciseStatus: String = "",
    fallbackAllowed: Boolean = false,
    onContinueWithoutSensor: () -> Unit = {}
) {
    val progress = (currentPushUps.toFloat() / challenge.requiredPushUps).coerceIn(0f, 1f)
    val remaining = (challenge.requiredPushUps - currentPushUps).coerceAtLeast(0)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_place_phone_face_down_floor))

        ChallengeProgressHero(
            icon = Icons.Default.FitnessCenter,
            accent = AccentRed,
            progress = progress,
            statusLabel = stringResource(R.string.alarmfiring_push_ups, currentPushUps, challenge.requiredPushUps),
            summary = if (currentPushUps == 0) stringResource(R.string.alarmfiring_start_your_first_push_up) else stringResource(R.string.alarmfiring_push_ups_remaining, remaining)
        )

        ExerciseSensorFallback(exerciseStatus, fallbackAllowed, stringResource(R.string.challenge_continue_without_pushup_count), onContinueWithoutSensor)
    }
}

/** Shared "no motion sensor" notice + escape hatch for squat/push-up challenges. */
@Composable
private fun ExerciseSensorFallback(
    status: String,
    fallbackAllowed: Boolean,
    buttonLabel: String,
    onContinueWithoutSensor: () -> Unit
) {
    if (status.isNotBlank()) {
        ChallengeNotice(
            text = status,
            accent = SnoozeYellow,
            icon = Icons.Default.WarningAmber
        )
    }
    if (fallbackAllowed) {
        OutlinedButton(
            onClick = onContinueWithoutSensor,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = AppButtonShape
        ) {
            Text(buttonLabel)
        }
    }
}

@Composable
fun PlankHoldChallengeView(
    challenge: Challenge.PlankHoldChallenge,
    heldSeconds: Int,
    isActive: Boolean,
    onStart: () -> Unit,
    onBreak: () -> Unit
) {
    val progress = (heldSeconds.toFloat() / challenge.requiredSeconds).coerceIn(0f, 1f)
    val remaining = (challenge.requiredSeconds - heldSeconds).coerceAtLeast(0)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_hold_phone_level_face_down))

        ChallengeProgressHero(
            icon = Icons.Default.FitnessCenter,
            accent = MaterialTheme.colorScheme.primary,
            progress = progress,
            statusLabel = stringResource(R.string.alarmfiring_seconds, heldSeconds, challenge.requiredSeconds),
            summary = if (heldSeconds == 0) stringResource(R.string.alarmfiring_tap_start_and_hold_position) else pluralStringResource(R.plurals.alarmfiring_seconds_remaining, remaining, remaining)
        )

        if (!isActive) {
            Button(
                onClick = onStart,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary)),
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.challenge_start_plank))
            }
        } else {
            OutlinedButton(
                onClick = onBreak,
                border = BorderStroke(1.dp, AccentRed),
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.challenge_i_broke_form), color = AccentRed)
            }
            Text(
                text = stringResource(R.string.challenge_timer_running_hold_steady),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

