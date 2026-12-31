package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.readAloud
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.stringResource

enum class MemoryPhase { SHOWING, INPUT, WRONG }

// v1.6.0: Emoji memory challenge phases
enum class EmojiMemoryPhase { REVEALING, INPUT }

// v1.6.0: Rock-paper-scissors support types
enum class RpsChoice(val emoji: String, @StringRes val labelRes: Int) {
    ROCK("\uD83E\uDEA8", R.string.challenge_rps_rock),
    PAPER("\uD83D\uDCC4", R.string.challenge_rps_paper),
    SCISSORS("\u2702\uFE0F", R.string.challenge_rps_scissors)
}

/** Names of the four challenge pad colors, in palette order: red, green, blue, yellow. */
internal val challengeColorNameRes = listOf(
    R.string.challenge_color_red,
    R.string.challenge_color_green,
    R.string.challenge_color_blue,
    R.string.challenge_color_yellow
)

enum class RpsOutcome { WIN, LOSE, DRAW }

data class RpsRoundResult(
    val playerChoice: RpsChoice,
    val computerChoice: RpsChoice,
    val outcome: RpsOutcome
)

// v1.6.0: Wordle letter evaluation state
enum class WordleLetterState { CORRECT, PRESENT, ABSENT }

fun computeWordleTileStates(guess: String, target: String): List<WordleLetterState> {
    val result = MutableList(5) { WordleLetterState.ABSENT }
    val targetCounts = target.groupingBy { it }.eachCount().toMutableMap()
    // First pass: mark correct (exact position match)
    for (i in 0 until 5) {
        if (i < guess.length && guess[i] == target[i]) {
            result[i] = WordleLetterState.CORRECT
            targetCounts[guess[i]] = (targetCounts[guess[i]] ?: 1) - 1
        }
    }
    // Second pass: mark present (letter in word but wrong position)
    for (i in 0 until 5) {
        if (result[i] == WordleLetterState.CORRECT) continue
        if (i >= guess.length) continue
        val remaining = targetCounts[guess[i]] ?: 0
        if (remaining > 0) {
            result[i] = WordleLetterState.PRESENT
            targetCounts[guess[i]] = remaining - 1
        }
    }
    return result
}


/**
 * Draws a puzzle board from left to right in every language. The boards don't
 * mirror, because "right-hand grid", "row 2, column 3", the chess files and a Wordle
 * guess all count from the left.
 */
@Composable
internal fun LeftToRight(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** "Row 2, column 3" for cell [index] of a square grid, counted from the top left. */
@Composable
internal fun gridCellName(index: Int, gridSize: Int): String =
    stringResource(R.string.challenge_grid_cell, index / gridSize + 1, index % gridSize + 1)

/** The side of one of [count] equal cells in a row [width] wide, never more than [max]. */
internal fun challengeCellSize(width: Dp, count: Int, gap: Dp, max: Dp): Dp =
    ((width - gap * (count - 1)) / count).coerceAtMost(max)

@Composable
internal fun ChallengeSupportText(
    text: String,
    accent: Color = TextSecondary,
    // For what the picture shows and the words don't. Null leaves the text to speak for itself.
    spoken: String? = null
) {
    Text(
        text = text,
        color = accent,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .then(if (spoken != null) Modifier.readAloud(spoken) else Modifier)
    )
}

/**
 * The colour a [ChallengeNoticeTone] paints. Kept next to [ChallengeNotice] so
 * the mapping lives with the thing it colours, rather than in the state that
 * only knows why.
 */
internal fun challengeNoticeAccent(tone: ChallengeNoticeTone): Color = when (tone) {
    ChallengeNoticeTone.SUCCESS -> DismissGreen
    ChallengeNoticeTone.PROGRESS -> SnoozeYellow
    ChallengeNoticeTone.PROBLEM -> AccentRed
}

@Composable
internal fun ChallengeNotice(
    text: String,
    accent: Color,
    icon: ImageVector,
    spoken: String = text
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .readAloud(spoken),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.22f)),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.12f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                color = TextPrimary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

@Composable
internal fun ChallengeIconPanel(
    accent: Color,
    content: @Composable BoxScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.26f)),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.12f))
    ) {
        Box(
            modifier = Modifier
                .size(124.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.18f),
                            accent.copy(alpha = 0.08f)
                        )
                    )
                )
                .padding(20.dp),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@Composable
internal fun ChallengeProgressHero(
    icon: ImageVector,
    accent: Color,
    progress: Float,
    statusLabel: String,
    summary: String,
    iconContent: @Composable (() -> Unit)? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        // Announce progress to TalkBack so non-visual users hear each increment
        // (rep counts, held seconds, steps) without watching the ring.
        modifier = Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            stateDescription = statusLabel
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(136.dp),
                color = accent,
                trackColor = SurfaceCard,
                strokeWidth = 10.dp
            )
            if (iconContent != null) {
                iconContent()
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = statusLabel,
                    tint = accent,
                    modifier = Modifier.size(42.dp)
                )
            }
        }

        AppStatusChip(
            label = statusLabel,
            icon = icon,
            color = accent
        )

        Text(
            text = summary,
            color = if (progress > 0f) accent else TextMuted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )

        if (progress > 0f) {
            Text(
                text = stringResource(R.string.alarmfiring_complete_2, (progress * 100).toInt()),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

