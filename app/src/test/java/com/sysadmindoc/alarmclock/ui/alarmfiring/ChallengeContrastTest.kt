package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MAZE_PATH
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MAZE_WALL
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MEMORY_SHOWN_TILE
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MEMORY_TAPPED_TILE
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.TypingSpeedChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.WORDLE_ABSENT
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.WORDLE_CORRECT
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.WORDLE_PRESENT
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.WordleChallengeView
import com.sysadmindoc.alarmclock.ui.theme.AccentBlue
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.ToggleOff
import com.sysadmindoc.alarmclock.ui.theme.ToggleTrackOff
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.ui.theme.contrastRatio
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pale text on the bright fills measured 1.4:1 to 1.9:1. WCAG AA wants 4.5:1, and 3:1 for shapes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h1200dp")
class ChallengeContrastTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `letters and symbols read on every challenge tile`() {
        mapOf(
            "Wordle's right letter" to WORDLE_CORRECT,
            "Wordle's misplaced letter" to WORDLE_PRESENT,
            "Wordle's wrong letter" to WORDLE_ABSENT,
            "the memory tile being shown" to MEMORY_SHOWN_TILE,
            "a memory tile you tapped" to MEMORY_TAPPED_TILE,
            "you in the maze, or the blue pad" to AccentBlue,
            "the maze's start, or the green pad" to DismissGreen,
            "the maze's exit, or the red pad" to AccentRed,
            "the yellow pad" to SnoozeYellow
        ).forEach { (what, fill) -> assertContrast(what, accentForeground(fill), fill, 4.5f) }
    }

    @Test
    fun `maze walls stand out from the cells you can walk`() {
        listOf(MAZE_PATH, AccentBlue, DismissGreen, AccentRed).forEach {
            assertContrast("a wall beside $it", MAZE_WALL, it, 3f)
        }
    }

    @Test
    fun `a switch that's off can be seen`() {
        assertContrast("its thumb on its track", ToggleOff, ToggleTrackOff, 3f)
        assertContrast("its outline on a card", ToggleOff, SurfaceCard, 3f)
    }

    @Test
    fun `Submit guess reads on its button`() {
        show {
            WordleChallengeView(
                challenge = Challenge.WordleChallenge(target = "CRANE"),
                guesses = emptyList(),
                currentInput = "SLATE",
                gameOver = false,
                onInputChanged = {},
                onSubmit = {}
            )
        }
        assertContrast("Submit guess", colorOf(R.string.challenge_submit_guess), AccentBlue, 4.5f)
    }

    @Test
    fun `the typing challenge's button reads too`() {
        show {
            TypingSpeedChallengeView(
                challenge = Challenge.TypingSpeedChallenge(phrase = "Wake up"),
                currentInput = "Wake up",
                onInputChanged = {},
                onSubmit = {},
                wrongAttempts = 0
            )
        }
        assertContrast("Check speed", colorOf(R.string.challenge_check_speed), AccentBlue, 4.5f)
    }

    private fun show(content: @Composable () -> Unit) =
        composeRule.setContent { AlarmClockXtremeTheme { content() } }

    /** The color the text was really laid out in. */
    private fun colorOf(label: Int): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(context.getString(label), useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single().layoutInput.style.color
    }

    private fun assertContrast(what: String, foreground: Color, background: Color, least: Float) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("$what is ${"%.2f".format(ratio)}:1", ratio >= least)
    }
}
