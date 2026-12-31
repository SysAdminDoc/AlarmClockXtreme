package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.style.TextAlign
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.theme.AccentBlue
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import androidx.compose.ui.res.stringResource

@Composable
fun SequenceChallengeView(
    challenge: Challenge.SequenceChallenge,
    tappedIndices: Set<Int>,
    onTapNumber: (Int) -> Unit
) {
    val nextExpected = challenge.correctOrder.getOrNull(tappedIndices.size)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(
            if (nextExpected != null) {
                stringResource(R.string.challenge_sequence_next_target, nextExpected)
            } else {
                stringResource(R.string.challenge_sequence_complete)
            }
        )

        AppStatusChip(
            label = stringResource(R.string.alarmfiring_of_tapped, tappedIndices.size, challenge.numbers.size),
            color = MaterialTheme.colorScheme.primary
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            challenge.numbers.withIndex().toList().chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { (index, number) ->
                        val isTapped = index in tappedIndices
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .height(78.dp)
                                .clickable(enabled = !isTapped) { onTapNumber(index) },
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isTapped) DismissGreen.copy(alpha = 0.22f) else SurfaceCard
                            )
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = number.toString(),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isTapped) DismissGreen else TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal val MEMORY_SHOWN_TILE = AccentBlue.copy(alpha = 0.72f).compositeOver(SurfaceCard)
internal val MEMORY_TAPPED_TILE = DismissGreen.copy(alpha = 0.48f).compositeOver(SurfaceCard)

/**
 * The tiles lit for [phase]: while the pattern plays, only the tile at
 * [showingStep] (none between tiles); while tapping, the tiles tapped so far;
 * after a wrong tile, the whole pattern in red.
 */
internal fun memoryLitTiles(
    challenge: Challenge.MemoryPatternChallenge,
    phase: MemoryPhase,
    showingStep: Int,
    tappedIndices: Set<Int>
): Set<Int> = when (phase) {
    MemoryPhase.SHOWING -> setOfNotNull(challenge.pattern.getOrNull(showingStep))
    MemoryPhase.INPUT -> tappedIndices
    MemoryPhase.WRONG -> challenge.pattern.toSet()
}

@Composable
fun MemoryPatternChallengeView(
    challenge: Challenge.MemoryPatternChallenge,
    phase: MemoryPhase,
    showingStep: Int,
    tappedIndices: Set<Int>,
    onTapTile: (Int) -> Unit
) {
    val lit = memoryLitTiles(challenge, phase, showingStep, tappedIndices)
    // Tapped tiles keep their place in the order, so a tap shows which step it was.
    val tapOrder = tappedIndices.withIndex().associate { (position, tile) -> tile to position + 1 }
    val tileNames = List(challenge.gridSize * challenge.gridSize) { gridCellName(it, challenge.gridSize) }
    val spokenPattern = stringResource(R.string.alarmfiring_memorize_the_highlighted_tiles_before_the) +
        " " + challenge.pattern.joinToString(". ") { tileNames[it] }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        AppStatusChip(
            label = when (phase) {
                MemoryPhase.SHOWING -> stringResource(R.string.alarmfiring_watch)
                MemoryPhase.INPUT -> stringResource(R.string.alarmfiring_repeat)
                MemoryPhase.WRONG -> stringResource(R.string.common_retry)
            },
            color = when (phase) {
                MemoryPhase.SHOWING -> SnoozeYellow
                MemoryPhase.INPUT -> MaterialTheme.colorScheme.primary
                MemoryPhase.WRONG -> AccentRed
            }
        )

        ChallengeSupportText(
            text = when (phase) {
                MemoryPhase.SHOWING -> stringResource(R.string.alarmfiring_memorize_the_highlighted_tiles_before_the)
                MemoryPhase.INPUT -> stringResource(R.string.alarmfiring_tap_the_same_tiles_in_the)
                MemoryPhase.WRONG -> stringResource(R.string.alarmfiring_the_pattern_will_show_again_in)
            },
            accent = when (phase) {
                MemoryPhase.WRONG -> AccentRed
                else -> TextSecondary
            },
            spoken = when (phase) {
                MemoryPhase.SHOWING -> spokenPattern
                MemoryPhase.INPUT -> stringResource(R.string.alarmfiring_tap_the_same_tiles_in_the)
                MemoryPhase.WRONG -> stringResource(R.string.alarmfiring_the_pattern_will_show_again_in)
            }
        )

        // Bigger grids (#80) shrink their tiles to fit the card.
        LeftToRight {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val tileSize = ((maxWidth - 8.dp * (challenge.gridSize - 1)) / challenge.gridSize)
                    .coerceAtMost(80.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in 0 until challenge.gridSize) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (col in 0 until challenge.gridSize) {
                                val index = row * challenge.gridSize + col
                                val isLit = index in lit
                                val number = when {
                                    !isLit -> null
                                    phase == MemoryPhase.SHOWING -> showingStep + 1
                                    phase == MemoryPhase.INPUT -> tapOrder[index]
                                    else -> null
                                }

                                val tileColor = when {
                                    isLit && phase == MemoryPhase.SHOWING -> MEMORY_SHOWN_TILE
                                    isLit && phase == MemoryPhase.INPUT -> MEMORY_TAPPED_TILE
                                    isLit && phase == MemoryPhase.WRONG -> AccentRed.copy(alpha = 0.48f)
                                    else -> SurfaceCard
                                }

                                Box(
                                    modifier = Modifier
                                        .size(tileSize)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tileColor)
                                        .clickable(enabled = phase == MemoryPhase.INPUT) { onTapTile(index) }
                                        .semantics {
                                            contentDescription = tileNames[index]
                                            if (phase == MemoryPhase.INPUT && number != null) {
                                                stateDescription = number.toString()
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (number != null) {
                                        Text(
                                            text = number.toString(),
                                            color = accentForeground(tileColor),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 24.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (phase == MemoryPhase.INPUT) {
            AppStatusChip(
                label = stringResource(R.string.alarmfiring_of_matched, tappedIndices.size, challenge.pattern.size),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}


// v1.5.0: Simon-says color-sequence challenge.
@Composable
fun SimonSaysChallengeView(
    challenge: Challenge.SimonSaysChallenge,
    playingIndex: Int,          // -1 when idle; otherwise the pad currently lit
    inputIndices: List<Int>,    // Positions the user has tapped so far
    errorFlash: Boolean,
    onPadTap: (Int) -> Unit
) {
    val colors = listOf(
        AccentRed,
        DismissGreen,
        AccentBlue,
        SnoozeYellow
    )
    val names = challengeColorNameRes.map { stringResource(it) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(
            text = stringResource(R.string.challenge_watch_sequence_then_tap_back),
            accent = if (errorFlash) AccentRed else TextSecondary,
            // Off during the red flash, so the replay reads the colors out again.
            spoken = if (errorFlash) {
                stringResource(R.string.challenge_simon_replay)
            } else {
                stringResource(R.string.challenge_watch_sequence_then_tap_back) +
                    " " + challenge.sequence.joinToString(". ") { names[it] }
            }
        )

        // 2x2 color pad grid.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in 0 until 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (col in 0 until 2) {
                        val idx = row * 2 + col
                        val lit = idx == playingIndex
                        val alpha = if (lit) 1f else 0.45f
                        val padDescription = stringResource(R.string.alarmfiring_pad, names[idx])
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors[idx].copy(alpha = alpha))
                                .clickable(enabled = playingIndex < 0) { onPadTap(idx) }
                                .semantics { contentDescription = padDescription },
                            contentAlignment = Alignment.Center
                        ) {
                            if (lit) {
                                Text("\u25CF", color = accentForeground(colors[idx]), fontSize = 28.sp)
                            }
                        }
                    }
                }
            }
        }

        AppStatusChip(
            label = stringResource(R.string.alarmfiring_correct, inputIndices.size, challenge.sequence.size),
            color = if (inputIndices.size == challenge.sequence.size) DismissGreen else MaterialTheme.colorScheme.primary
        )
    }
}


// ─────────────────────────────────────────────────────────────────────────────
// v1.6.0: Emoji Memory
// ─────────────────────────────────────────────────────────────────────────────

private val EMOJI_MEMORY_SYMBOLS = listOf(
    "\uD83D\uDC36", // dog
    "\uD83D\uDC31", // cat
    "\uD83D\uDC38", // frog
    "\uD83D\uDC2C", // dolphin
    "\uD83E\uDD8A", // fox
    "\uD83D\uDC27", // penguin
    "\uD83E\uDD81", // lion
    "\uD83D\uDC2E", // cow
    "\uD83D\uDC35", // monkey
    "\uD83D\uDC3C"  // panda
)

@Composable
fun EmojiMemoryChallengeView(
    challenge: Challenge.EmojiMemoryChallenge,
    phase: EmojiMemoryPhase,
    flippedIndices: Set<Int>,
    matchedIndices: Set<Int>,
    onCardFlip: (Int) -> Unit
) {
    var displayCountdown by remember { mutableStateOf((challenge.revealDurationMs / 1000).toInt()) }
    LaunchedEffect(phase) {
        if (phase == EmojiMemoryPhase.REVEALING) {
            displayCountdown = (challenge.revealDurationMs / 1000).toInt()
            while (displayCountdown > 0) {
                delay(1000)
                displayCountdown--
            }
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        when (phase) {
            EmojiMemoryPhase.REVEALING ->
                ChallengeNotice(
                    text = stringResource(R.string.challenge_emoji_memorise, displayCountdown),
                    accent = SnoozeYellow,
                    icon = Icons.Default.WarningAmber,
                    // Without the seconds, or every one of them would be read out.
                    spoken = stringResource(R.string.challenge_emoji_memorise_spoken)
                )
            EmojiMemoryPhase.INPUT -> {
                val pairs = matchedIndices.size / 2
                val found = stringResource(R.string.challenge_emoji_pairs_found, pairs, challenge.cards.size / 2)
                ChallengeSupportText(found, spoken = found)
            }
        }

        val cols = 4
        // A pair count that isn't a multiple of two leaves the last row short (#80).
        val rows = (challenge.cards.size + cols - 1) / cols
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val cardSize = challengeCellSize(maxWidth, count = cols, gap = 8.dp, max = 62.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (0 until rows).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        (0 until cols).forEach { col ->
                            val idx = row * cols + col
                            if (idx >= challenge.cards.size) return@forEach
                            val isFaceUp = phase == EmojiMemoryPhase.REVEALING ||
                                    idx in matchedIndices || idx in flippedIndices
                            val isMatched = idx in matchedIndices
                            val cardName = stringResource(R.string.challenge_card, idx + 1)
                            val face = EMOJI_MEMORY_SYMBOLS[challenge.cards[idx]]
                            val cardState = when {
                                isMatched -> stringResource(R.string.challenge_card_matched, face)
                                isFaceUp -> face
                                else -> stringResource(R.string.challenge_card_face_down)
                            }
                            val bgColor = when {
                                isMatched -> DismissGreen.copy(alpha = 0.25f)
                                isFaceUp  -> SurfaceCard
                                else      -> SurfaceDark
                            }
                            val borderColor = when {
                                isMatched                 -> DismissGreen
                                isFaceUp && !isMatched    -> MaterialTheme.colorScheme.primary
                                else                      -> TextMuted.copy(alpha = 0.3f)
                            }
                            Card(
                                modifier = Modifier
                                    .size(cardSize)
                                    .clickable(
                                        enabled = phase == EmojiMemoryPhase.INPUT &&
                                                !isMatched && idx !in flippedIndices
                                    ) { onCardFlip(idx) }
                                    .semantics {
                                        contentDescription = cardName
                                        stateDescription = cardState
                                    },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = bgColor),
                                border = BorderStroke(1.dp, borderColor)
                            ) {
                                Box(
                                    modifier = Modifier.size(cardSize),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isFaceUp) {
                                        Text(
                                            text = face,
                                            fontSize = 26.sp
                                        )
                                    } else {
                                        Text(
                                            text = "?",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextMuted,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RsvpReadingChallengeView(
    challenge: Challenge.RsvpReadingChallenge,
    wrongAttempts: Int,
    onPick: (String) -> Unit
) {
    var wordIndex by remember(challenge) { mutableStateOf(-1) }
    var showChoices by remember(challenge) { mutableStateOf(false) }

    LaunchedEffect(challenge) {
        showChoices = false
        wordIndex = -1
        delay(500)
        challenge.words.indices.forEach { index ->
            wordIndex = index
            delay(challenge.wordIntervalMs)
        }
        wordIndex = -1
        showChoices = true
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_read_rapid_word_stream_then))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceCard),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    showChoices -> stringResource(R.string.alarmfiring_which_word_appeared)
                    wordIndex >= 0 -> challenge.words[wordIndex]
                    else -> stringResource(R.string.alarmfiring_get_ready)
                },
                color = TextPrimary,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }

        if (showChoices) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                challenge.choices.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { choice ->
                            OutlinedButton(
                                onClick = { onPick(choice) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp),
                                shape = AppButtonShape,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = SurfaceCard.copy(alpha = 0.84f),
                                    contentColor = TextPrimary
                                )
                            ) {
                                Text(choice, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else {
            AppStatusChip(label = stringResource(R.string.challenge_rapid_reading), color = SnoozeYellow)
        }

        if (wrongAttempts > 0) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_word_was_not_stream_pick),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }
    }
}
