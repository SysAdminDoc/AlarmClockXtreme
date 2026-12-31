package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.res.pluralStringResource
import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.theme.AccentBlue
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.LocalMotionEnabled
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.stringResource

internal val MAZE_WALL = SurfaceDark
internal val MAZE_PATH = Color(0xFF566C86)

@Composable
fun MazeChallengeView(
    challenge: Challenge.MazeChallenge,
    currentPos: Int,
    onTapCell: (Int) -> Unit
) {
    val size = challenge.gridSize
    var invalidFlashIdx by remember { mutableStateOf(-1) }
    // The hint outlasts the flash and goes with the next step.
    var refusedCell by remember(currentPos) { mutableStateOf<Int?>(null) }

    LaunchedEffect(invalidFlashIdx) {
        if (invalidFlashIdx >= 0) {
            delay(350)
            invalidFlashIdx = -1
        }
    }

    fun isAdjacent(from: Int, to: Int): Boolean {
        val fromRow = from / size
        val fromCol = from % size
        val toRow = to / size
        val toCol = to % size
        return (fromRow == toRow && kotlin.math.abs(fromCol - toCol) == 1) ||
               (fromCol == toCol && kotlin.math.abs(fromRow - toRow) == 1)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        val instructions = stringResource(R.string.challenge_tap_adjacent_cells_only_reach)
        val whereYouAre = stringResource(
            R.string.challenge_maze_position_spoken,
            gridCellName(currentPos, size),
            openWays(challenge, currentPos).map { stringResource(it) }.joinToString()
        )
        ChallengeSupportText(
            text = instructions,
            spoken = if (currentPos == challenge.startPos) {
                val exit = stringResource(R.string.challenge_maze_exit_spoken, gridCellName(challenge.endPos, size))
                "$instructions $exit $whereYouAre"
            } else {
                whereYouAre
            }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppStatusChip(label = stringResource(R.string.challenge_you), icon = Icons.Default.Person, color = AccentBlue)
            AppStatusChip(label = stringResource(R.string.challenge_start), color = DismissGreen)
            AppStatusChip(label = stringResource(R.string.challenge_exit), color = AccentRed)
        }

        LeftToRight {
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val cellSize = challengeCellSize(maxWidth, count = size, gap = 4.dp, max = 52.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in 0 until size) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (col in 0 until size) {
                                val idx = row * size + col
                                val isWall = idx in challenge.walls
                                val isStart = idx == challenge.startPos
                                val isEnd = idx == challenge.endPos
                                val isCurrent = idx == currentPos
                                val isInvalidFlash = idx == invalidFlashIdx
                                val cellName = gridCellName(idx, size)
                                val cellState = when {
                                    isWall -> stringResource(R.string.challenge_maze_wall)
                                    isCurrent -> stringResource(R.string.challenge_position)
                                    isStart -> stringResource(R.string.challenge_start)
                                    isEnd -> stringResource(R.string.challenge_exit)
                                    else -> null
                                }

                                val bgColor = when {
                                    isInvalidFlash -> AccentRed.copy(alpha = 0.38f)
                                    isWall -> MAZE_WALL
                                    isCurrent -> AccentBlue
                                    isStart -> DismissGreen
                                    isEnd -> AccentRed
                                    else -> MAZE_PATH
                                }

                                Box(
                                    modifier = Modifier
                                        .size(cellSize)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bgColor)
                                        .clickable(enabled = !isWall) {
                                            if (!isAdjacent(currentPos, idx)) {
                                                invalidFlashIdx = idx
                                                refusedCell = idx
                                            } else {
                                                onTapCell(idx)
                                            }
                                        }
                                        .semantics {
                                            contentDescription = cellName
                                            cellState?.let { stateDescription = it }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        isCurrent -> Icon(Icons.Default.Person, contentDescription = null, tint = accentForeground(AccentBlue), modifier = Modifier.size(22.dp))
                                        isStart -> Text(stringResource(R.string.challenge_s), color = accentForeground(DismissGreen), fontWeight = FontWeight.Bold)
                                        isEnd -> Text(stringResource(R.string.challenge_e), color = accentForeground(AccentRed), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        refusedCell?.let { cell ->
            ChallengeNotice(
                text = stringResource(R.string.challenge_only_adjacent_cells_are_reachable),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber,
                spoken = stringResource(R.string.challenge_maze_too_far_spoken, gridCellName(cell, size))
            )
        }
    }
}

/** The names of the ways that are open from [position], as they look on screen. */
@Composable
private fun openWays(challenge: Challenge.MazeChallenge, position: Int): List<Int> {
    val size = challenge.gridSize
    val row = position / size
    val col = position % size
    fun open(r: Int, c: Int) = r in 0 until size && c in 0 until size && (r * size + c) !in challenge.walls
    return buildList {
        if (open(row - 1, col)) add(R.string.challenge_maze_up)
        if (open(row + 1, col)) add(R.string.challenge_maze_down)
        if (open(row, col - 1)) add(R.string.challenge_maze_left)
        if (open(row, col + 1)) add(R.string.challenge_maze_right)
    }
}


// v1.4.0: Count-the-Sheep challenge. Sheep and goats drift across the screen.
// Tapping a sheep increments the count; tapping a goat decrements it.
@Composable
fun CountSheepChallengeView(
    challenge: Challenge.CountSheepChallenge,
    tapped: Int,
    wrongTaps: Int,
    onSheepTap: () -> Unit,
    onGoatTap: () -> Unit
) {
    val progress = (tapped.toFloat() / challenge.targetCount).coerceIn(0f, 1f)
    val moving = LocalMotionEnabled.current
    val drift = if (moving) {
        rememberInfiniteTransition(label = "sheep-drift").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 6000, easing = androidx.compose.animation.core.LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sheep-drift-value"
        ).value
    } else {
        0f
    }

    // Stable arrangement per challenge instance: rows of sheep + a few goats interleaved.
    data class Creature(val emoji: String, val row: Int, val phase: Float, val isSheep: Boolean)
    val creatures = remember(challenge.targetCount) {
        val rng = kotlin.random.Random(challenge.targetCount * 131)
        val totalRows = 6
        val perRow = 4
        val out = mutableListOf<Creature>()
        repeat(totalRows) { row ->
            repeat(perRow) { col ->
                val isSheep = rng.nextFloat() < 0.75f
                out.add(
                    Creature(
                        emoji = if (isSheep) "\uD83D\uDC11" else "\uD83D\uDC10",
                        row = row,
                        phase = (col.toFloat() / perRow) + rng.nextFloat() * 0.05f,
                        isSheep = isSheep
                    )
                )
            }
        }
        out
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_sheep_instructions))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            SurfaceDark
                        )
                    )
                )
        ) {
            val rowHeight = 40.dp
            val fieldWidth = maxWidth
            creatures.forEach { c ->
                // Phase-shifted horizontal drift per creature, in from one edge
                // and out past the other. With animations off they all stand
                // inside the field.
                val x = if (moving) {
                    fieldWidth * ((((drift + c.phase) % 1f) * 1.4f) - 0.2f)
                } else {
                    (fieldWidth - rowHeight) * (c.phase / 0.8f).coerceAtMost(1f)
                }
                Box(
                    modifier = Modifier
                        .offset(
                            x = x,
                            y = (c.row * 40).dp + 8.dp
                        )
                        .size(rowHeight)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { if (c.isSheep) onSheepTap() else onGoatTap() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = c.emoji, fontSize = 28.sp)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            AppStatusChip(
                label = stringResource(
                    R.string.challenge_sheep_progress,
                    tapped,
                    challenge.targetCount
                ),
                color = if (progress >= 1f) DismissGreen else MaterialTheme.colorScheme.primary
            )
            if (wrongTaps > 0) {
                AppStatusChip(
                    label = stringResource(R.string.challenge_sheep_missed, wrongTaps),
                    color = AccentRed
                )
            }
        }
    }
}


// v1.5.0: Type today's date backwards challenge.
@Composable
fun DateBackwardsChallengeView(
    challenge: Challenge.DateBackwardsChallenge,
    input: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(
            stringResource(R.string.challenge_date_backwards_instructions, challenge.targetDate)
        )

        Text(
            text = challenge.targetDate,
            color = TextPrimary,
            fontSize = 30.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = "\u2192  ${challenge.expectedInput}",
            color = TextMuted,
            style = MaterialTheme.typography.bodyLarge
        )

        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            placeholder = { Text(stringResource(R.string.challenge_type_reversed_date), color = TextMuted) },
            singleLine = true,
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = onSubmit,
            enabled = input.length == challenge.expectedInput.length,
            modifier = Modifier.fillMaxWidth(),
            shape = AppButtonShape
        ) {
            Text(stringResource(R.string.challenge_check_date))
        }
    }
}


// v1.5.0: Stroop-interference color-word test.
@Composable
fun StroopChallengeView(
    challenge: Challenge.StroopChallenge,
    onPick: (Int) -> Unit
) {
    val palette = listOf(
        AccentRed,
        DismissGreen,
        AccentBlue,
        SnoozeYellow
    )
    val names = challengeColorNameRes.map { stringResource(it) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_tap_ink_color_word_not))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceCard),
            contentAlignment = Alignment.Center
        ) {
            // Large text shrinks to fit: a word broken in two is hard to read.
            Text(
                text = names[challenge.wordIndex].uppercase(),
                color = palette[challenge.inkColorIndex],
                fontWeight = FontWeight.Black,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = 48.sp),
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }

        Row(
            modifier = Modifier
                .widthIn(max = 318.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            challenge.choices.forEach { idx ->
                val choiceDescription = stringResource(R.string.alarmfiring_choice, names[idx])
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette[idx])
                        .clickable { onPick(idx) }
                        .semantics { contentDescription = choiceDescription }
                )
            }
        }
    }
}


// ─────────────────────────────────────────────────────────────────────────────
// v1.6.0: Rock-Paper-Scissors
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun RockPaperScissorsChallengeView(
    challenge: Challenge.RockPaperScissorsChallenge,
    playerWins: Int,
    computerWins: Int,
    rounds: List<RpsRoundResult>,
    onPick: (RpsChoice) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.challenge_rps_you, playerWins),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = DismissGreen
            )
            Text(
                text = "  ·  ",
                style = MaterialTheme.typography.headlineSmall,
                color = TextMuted
            )
            Text(
                text = stringResource(R.string.challenge_rps_cpu, computerWins),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = AccentRed
            )
        }

        val lastRound = rounds.lastOrNull()
        if (lastRound != null) {
            val outcomeText = when (lastRound.outcome) {
                RpsOutcome.WIN  -> stringResource(R.string.challenge_rps_you_won)
                RpsOutcome.LOSE -> stringResource(R.string.challenge_rps_computer_won)
                RpsOutcome.DRAW -> stringResource(R.string.challenge_rps_draw)
            }
            val outcomeColor = when (lastRound.outcome) {
                RpsOutcome.WIN  -> DismissGreen
                RpsOutcome.LOSE -> AccentRed
                RpsOutcome.DRAW -> SnoozeYellow
            }
            ChallengeNotice(
                text = stringResource(
                    R.string.challenge_rps_round,
                    lastRound.playerChoice.emoji,
                    lastRound.computerChoice.emoji,
                    outcomeText
                ),
                accent = outcomeColor,
                icon = Icons.Default.WarningAmber
            )
        }

        ChallengeSupportText(
            pluralStringResource(
                R.plurals.challenge_rps_instructions,
                challenge.requiredWins,
                challenge.requiredWins
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RpsChoice.entries.forEach { choice ->
                OutlinedButton(
                    onClick = { onPick(choice) },
                    modifier = Modifier.weight(1f).height(72.dp),
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = SurfaceCard)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = choice.emoji, fontSize = 24.sp)
                        Text(
                            text = stringResource(choice.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}


@Composable
fun PvtChallengeView(
    challenge: Challenge.PvtChallenge,
    trialIndex: Int,
    reactionTimes: List<Long>,
    stimulusShown: Boolean,
    waiting: Boolean,
    lastReaction: Long?,
    failed: Boolean,
    onTap: () -> Unit,
    onFalseStart: () -> Unit,
    onStartTrial: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.challenge_reaction_test),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold
        )
        Text(
            stringResource(
                R.string.challenge_pvt_trial,
                trialIndex + 1,
                challenge.totalTrials
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        if (reactionTimes.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.challenge_pvt_average,
                    reactionTimes.average().toLong().toInt()
                ),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Box(
            modifier = Modifier
                .size(160.dp)
                .background(
                    color = when {
                        failed -> AccentRed
                        stimulusShown -> DismissGreen
                        waiting -> SurfaceCard
                        else -> SurfaceCard
                    },
                    shape = RoundedCornerShape(12.dp)
                )
                .clickable {
                    when {
                        stimulusShown -> onTap()
                        waiting -> onFalseStart()
                        trialIndex < challenge.totalTrials && !failed -> onStartTrial()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    failed -> stringResource(R.string.alarmfiring_too_slow_ntry_again)
                    stimulusShown -> stringResource(R.string.alarmfiring_tap)
                    waiting -> stringResource(R.string.alarmfiring_wait)
                    lastReaction != null && lastReaction >= 0 ->
                        stringResource(R.string.challenge_pvt_reaction, lastReaction.toInt())
                    lastReaction != null && lastReaction < 0 -> stringResource(R.string.alarmfiring_too_early)
                    else -> stringResource(R.string.alarmfiring_tap_to_start)
                },
                style = MaterialTheme.typography.headlineMedium,
                // White on the light green and coral fills measured 1.7:1 and 2.3:1.
                color = when {
                    stimulusShown -> accentForeground(DismissGreen)
                    failed -> accentForeground(AccentRed)
                    else -> TextPrimary
                },
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold
            )
        }
        Text(stringResource(R.string.challenge_tap_green_square_as_fast),
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textAlign = TextAlign.Center
        )
    }
}

