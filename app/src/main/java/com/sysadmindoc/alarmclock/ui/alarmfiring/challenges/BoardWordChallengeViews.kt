package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.ui.res.pluralStringResource
import androidx.annotation.StringRes
import android.os.SystemClock
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.theme.AccentBlue
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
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

@Composable
fun HandwritingChallengeView(
    challenge: Challenge.HandwritingChallenge,
    status: String,
    statusTone: ChallengeNoticeTone,
    busy: Boolean,
    wrongAttempts: Int,
    onRecognize: (List<InkStroke>, Float, Float) -> Unit,
    onTypedFallback: (String) -> Unit
) {
    var strokes by remember(challenge.targetText) { mutableStateOf<List<InkStroke>>(emptyList()) }
    var currentStroke by remember(challenge.targetText) { mutableStateOf<List<InkPoint>>(emptyList()) }
    var typedFallback by remember(challenge.targetText) { mutableStateOf("") }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var wrongFlash by remember { mutableStateOf(false) }

    LaunchedEffect(wrongAttempts) {
        if (wrongAttempts > 0) {
            wrongFlash = true
            delay(400)
            wrongFlash = false
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_draw_word_box_recognition_runs)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (wrongFlash) AccentRed.copy(alpha = 0.15f) else SurfaceCard
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = challenge.targetText,
                fontSize = 30.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            )
        }

        // Resolved outside the semantics lambda, which is not composable.
        val padLabel = stringResource(R.string.challenge_drawing_pad_for, challenge.targetText)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceDark.copy(alpha = 0.78f))
                .semantics { contentDescription = padLabel }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(challenge.targetText, busy) {
                        if (busy) return@pointerInput
                        detectDragGestures(
                            onDragStart = { offset ->
                                currentStroke = listOf(
                                    InkPoint(offset.x, offset.y, SystemClock.uptimeMillis())
                                )
                            },
                            onDragEnd = {
                                if (currentStroke.size >= 2) {
                                    strokes = strokes + InkStroke(currentStroke)
                                }
                                currentStroke = emptyList()
                            },
                            onDragCancel = { currentStroke = emptyList() },
                            onDrag = { change, _ ->
                                change.consume()
                                currentStroke = currentStroke + InkPoint(
                                    x = change.position.x,
                                    y = change.position.y,
                                    timestampMillis = SystemClock.uptimeMillis()
                                )
                            }
                        )
                    }
            ) {
                fun drawInk(stroke: InkStroke, alpha: Float) {
                    val points = stroke.points
                    if (points.size < 2) return
                    val path = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        points.drop(1).forEach { point -> lineTo(point.x, point.y) }
                    }
                    drawPath(
                        path = path,
                        color = AccentBlue.copy(alpha = alpha),
                        style = Stroke(
                            width = 8.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                strokes.forEach { drawInk(it, alpha = 0.95f) }
                if (currentStroke.isNotEmpty()) {
                    drawInk(InkStroke(currentStroke), alpha = 0.72f)
                }
            }

            if (strokes.isEmpty() && currentStroke.isEmpty()) {
                Text(
                    text = stringResource(R.string.challenge_write_target, challenge.targetText),
                    color = TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = {
                    strokes = emptyList()
                    currentStroke = emptyList()
                },
                enabled = !busy && (strokes.isNotEmpty() || currentStroke.isNotEmpty()),
                modifier = Modifier.weight(1f),
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.alarmfiring_clear))
            }
            Button(
                onClick = {
                    onRecognize(
                        strokes,
                        canvasSize.width.toFloat(),
                        canvasSize.height.toFloat()
                    )
                },
                enabled = !busy && strokes.isNotEmpty() && canvasSize != IntSize.Zero,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue, contentColor = accentForeground(AccentBlue)),
                shape = AppButtonShape
            ) {
                Text(if (busy) stringResource(R.string.alarmfiring_checking) else stringResource(R.string.alarmfiring_check_drawing))
            }
        }

        if (busy) {
            CircularProgressIndicator(color = AccentBlue)
        }

        if (status.isNotBlank()) {
            ChallengeNotice(
                text = status,
                accent = challengeNoticeAccent(statusTone),
                icon = Icons.Default.WarningAmber
            )
        }

        OutlinedTextField(
            value = typedFallback,
            onValueChange = { typedFallback = it },
            placeholder = { Text(stringResource(R.string.challenge_typed_fallback_word), color = TextMuted) },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (typedFallback.isNotBlank()) onTypedFallback(typedFallback)
            })
        )

        OutlinedButton(
            onClick = { onTypedFallback(typedFallback) },
            enabled = typedFallback.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth(),
            shape = AppButtonShape
        ) {
            Text(stringResource(R.string.challenge_check_typed_word))
        }
    }
}


// ─────────────────────────────────────────────────────────────────────────────
// v1.6.0: Wordle
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun WordleChallengeView(
    challenge: Challenge.WordleChallenge,
    guesses: List<String>,
    currentInput: String,
    gameOver: Boolean,
    onInputChanged: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        val triesLeft = challenge.maxGuesses - guesses.size
        ChallengeSupportText(
            pluralStringResource(R.plurals.challenge_wordle_tries_left, triesLeft, triesLeft)
        )

        if (gameOver) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_wordle_reveal, challenge.target),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (0 until challenge.maxGuesses).forEach { row ->
                val guess = guesses.getOrNull(row)
                val tileStates = if (guess != null) computeWordleTileStates(guess, challenge.target) else null
                val isCurrentRow = row == guesses.size && !gameOver

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    (0 until 5).forEach { col ->
                        val guessedCh = guess?.getOrNull(col) ?: ' '
                        val displayCh = if (isCurrentRow) currentInput.getOrNull(col) ?: ' ' else guessedCh
                        val state = tileStates?.getOrNull(col)
                        val bgColor = when (state) {
                            WordleLetterState.CORRECT -> DismissGreen
                            WordleLetterState.PRESENT -> SnoozeYellow
                            WordleLetterState.ABSENT  -> SurfaceCard
                            null -> if (isCurrentRow && displayCh != ' ') AccentBlue.copy(alpha = 0.2f) else SurfaceDark
                        }
                        val borderColor = when {
                            state != null -> Color.Transparent
                            isCurrentRow  -> AccentBlue.copy(alpha = 0.6f)
                            else          -> TextMuted.copy(alpha = 0.3f)
                        }
                        // Letter state is also signalled by color (green/yellow/dim),
                        // so expose it to TalkBack / colorblind users as text instead of
                        // relying on the tile background alone.
                        val tileDescription = when {
                            displayCh == ' ' -> stringResource(R.string.alarmfiring_empty)
                            state == WordleLetterState.CORRECT -> stringResource(R.string.alarmfiring_correct_position, displayCh)
                            state == WordleLetterState.PRESENT -> stringResource(R.string.alarmfiring_in_the_word_wrong_position, displayCh)
                            state == WordleLetterState.ABSENT -> stringResource(R.string.alarmfiring_not_in_the_word, displayCh)
                            else -> "$displayCh"
                        }
                        Card(
                            modifier = Modifier
                                .size(48.dp)
                                .clearAndSetSemantics { contentDescription = tileDescription },
                            shape = RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(containerColor = bgColor),
                            border = BorderStroke(1.dp, borderColor)
                        ) {
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (displayCh != ' ') {
                                    Text(
                                        text = displayCh.toString(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (state != null) TextPrimary else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!gameOver) {
            OutlinedTextField(
                value = currentInput,
                onValueChange = { onInputChanged(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.alarmfiring_5_letter_word)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (currentInput.length == 5) onSubmit() }),
                colors = appOutlinedTextFieldColors(),
                shape = AppInputShape,
                singleLine = true
            )
            Button(
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth(),
                enabled = currentInput.length == 5,
                shape = AppButtonShape,
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue, contentColor = accentForeground(AccentBlue))
            ) {
                Text(stringResource(R.string.challenge_submit_guess), color = TextPrimary, fontWeight = FontWeight.Bold)
            }
        }
    }
}


@Composable
fun SpotDifferenceChallengeView(
    challenge: Challenge.SpotDifferenceChallenge,
    wrongAttempts: Int,
    onPick: (Int) -> Unit
) {
    val palette = listOf(
        AccentBlue,
        DismissGreen,
        SnoozeYellow,
        AccentRed,
        MaterialTheme.colorScheme.primary,
        TextSecondary
    )
    val changedTiles = remember(challenge) {
        challenge.baseTiles.toMutableList().also { it[challenge.changedIndex] = challenge.changedTile }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_find_one_tile_changed_right))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DifferenceGrid(
                title = stringResource(R.string.challenge_original),
                modifier = Modifier.weight(1f),
                gridSize = challenge.gridSize,
                tiles = challenge.baseTiles,
                palette = palette,
                enabled = false,
                onPick = {}
            )
            DifferenceGrid(
                title = stringResource(R.string.challenge_changed),
                modifier = Modifier.weight(1f),
                gridSize = challenge.gridSize,
                tiles = changedTiles,
                palette = palette,
                enabled = true,
                onPick = onPick
            )
        }

        if (wrongAttempts > 0) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_tile_matches_look_single_color),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }
    }
}

@Composable
private fun DifferenceGrid(
    title: String,
    modifier: Modifier = Modifier,
    gridSize: Int,
    tiles: List<Int>,
    palette: List<Color>,
    enabled: Boolean,
    onPick: (Int) -> Unit
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            tiles.chunked(gridSize).forEachIndexed { rowIndex, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEachIndexed { columnIndex, tile ->
                        val index = rowIndex * gridSize + columnIndex
                        val tileDescription = stringResource(
                            if (enabled) R.string.challenge_grid_tile_changed else R.string.challenge_grid_tile_original,
                            index + 1
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette[tile % palette.size].copy(alpha = 0.9f))
                                .clickable(enabled = enabled) { onPick(index) }
                                .semantics { contentDescription = tileDescription }
                        )
                    }
                }
            }
        }
    }
}


@Composable
fun ChessMateChallengeView(
    challenge: Challenge.ChessMateChallenge,
    wrongAttempts: Int,
    onPick: (String) -> Unit
) {
    val puzzle = challenge.puzzle
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppStatusChip(
            label = stringResource(R.string.alarmfiring_to_move, stringResource(puzzle.sideToMoveRes)),
            color = AccentBlue
        )
        Text(
            stringResource(puzzle.titleRes),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold
        )
        ChessBoard(puzzle.board)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            puzzle.choices.chunked(2).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { move ->
                        OutlinedButton(
                            onClick = { onPick(move) },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = AppButtonShape,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SurfaceCard.copy(alpha = 0.84f),
                                contentColor = TextPrimary
                            )
                        ) {
                            Text(move, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        if (wrongAttempts > 0) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_not_mate_yet_find_move),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        } else {
            Text(
                stringResource(puzzle.explanationRes),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ChessBoard(board: List<String>) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceDark)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        board.chunked(8).forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEachIndexed { columnIndex, piece ->
                    val light = (rowIndex + columnIndex) % 2 == 0
                    Box(
                        modifier = Modifier
                            .size(31.dp)
                            .background(
                                if (light) SurfaceCard else SurfaceCard.copy(alpha = 0.52f),
                                RoundedCornerShape(4.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (piece == ".") "" else piece,
                            color = if (piece.firstOrNull()?.isUpperCase() == true) TextPrimary else AccentRed,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}


