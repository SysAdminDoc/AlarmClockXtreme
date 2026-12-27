package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeGenerator
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.EmojiMemoryPhase
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MemoryPhase
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A row of fixed-size choices squeezed or cut off its last one on a narrow
 * phone: four Stroop pads needed 318 dp and got 268.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ChallengesFitSmallPhonesTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val quiet = FiringUiState(
        alarm = Alarm(id = 7, hour = 6, minute = 30, label = "Work"),
        alarmLoaded = true,
        challenge = Challenge.ShakeChallenge(requiredShakes = 30),
        memoryPhase = MemoryPhase.INPUT,
        emojiMemoryPhase = EmojiMemoryPhase.INPUT
    )
    private val state = MutableStateFlow(quiet)

    /** Each challenge with equal choices, and how many it shows. */
    private val challenges: Map<Challenge, Int> = mapOf(
        ChallengeGenerator.generate(ChallengeType.MATH_HARD) to 4,
        ChallengeGenerator.generate(ChallengeType.SEQUENCE) to 6,
        ChallengeGenerator.memoryPattern(Alarm.MAX_MEMORY_GRID, 4) to Alarm.MAX_MEMORY_GRID * Alarm.MAX_MEMORY_GRID,
        ChallengeGenerator.generate(ChallengeType.MAZE) to 25,
        ChallengeGenerator.generate(ChallengeType.COUNT_SHEEP) to 24,
        ChallengeGenerator.simonSays() to 4,
        ChallengeGenerator.generate(ChallengeType.STROOP) to 4,
        ChallengeGenerator.generate(ChallengeType.ROCK_PAPER_SCISSORS) to 3,
        ChallengeGenerator.emojiMemory(Alarm.MAX_EMOJI_PAIRS) to Alarm.MAX_EMOJI_PAIRS * 2,
        ChallengeGenerator.generate(ChallengeType.SPOT_DIFFERENCE) to 32,
        ChallengeGenerator.generate(ChallengeType.CHESS_MATE) to 4
    )

    @Test
    @Config(qualifiers = "w360dp-h740dp")
    fun `every choice fits a 360 dp phone`() = assertEveryChoiceFits()

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `every choice fits a 320 dp phone`() = assertEveryChoiceFits()

    private fun assertEveryChoiceFits() {
        showScreen()
        val others = clickable().map { it.id }.toSet()

        val problems = challenges.flatMap { (challenge, count) ->
            state.value = quiet.copy(challenge = challenge)
            composeRule.waitForIdle()
            val choices = clickable().filter { it.id !in others }
            val wrongCount = "${choices.size} choices instead of $count".takeIf { choices.size != count }
            (listOfNotNull(wrongCount) + misfits(choices)).map { "${challenge.type}: $it" }
        }.toMutableList()

        state.value = quiet.copy(challenge = ChallengeGenerator.generate(ChallengeType.WORDLE))
        composeRule.waitForIdle()
        val tiles = composeRule.onAllNodesWithContentDescription(context.getString(R.string.alarmfiring_empty))
            .fetchSemanticsNodes()
        problems += misfits(tiles).map { "WORDLE: $it" }

        assertEquals(emptyList<String>(), problems)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2.0f)
    fun `the chess board names its ranks and files and fits, even in large text`() {
        showScreen()
        state.value = quiet.copy(challenge = ChallengeGenerator.generate(ChallengeType.CHESS_MATE))
        composeRule.waitForIdle()

        val problems = (('a'..'h') + ('1'..'8')).flatMap { label ->
            val nodes = composeRule.onAllNodesWithText(label.toString()).fetchSemanticsNodes()
            if (nodes.isEmpty()) listOf("no $label") else misfits(nodes, sameWidth = false).map { "$label: $it" }
        }
        assertEquals(emptyList<String>(), problems)
    }

    /** Off either side, or narrower than its neighbors. */
    private fun misfits(cells: List<SemanticsNode>, sameWidth: Boolean = true): List<String> {
        val screen = composeRule.onRoot().fetchSemanticsNode().size.width
        val widest = cells.maxOfOrNull { it.size.width } ?: 0
        return cells.mapIndexedNotNull { index, cell ->
            val left = cell.positionInRoot.x
            val right = left + cell.size.width
            "#$index is ${cell.size.width} px wide at $left..$right of $screen, beside $widest px ones"
                .takeIf { left < 0f || right > screen || sameWidth && cell.size.width < widest - 2 }
        }
    }

    private fun clickable() = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()

    private fun showScreen() {
        val viewModel = mockk<AlarmFiringViewModel>(relaxed = true) {
            every { uiState } returns state
            every { showMotivationalQuotes } returns MutableStateFlow(false)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(1_500)
            every { firingControlMode } returns MutableStateFlow("hybrid")
            every { snoozeChoices } returns MutableStateFlow(listOf(5, 15, 30, 60))
            every { screenCovered } returns MutableStateFlow(false)
        }
        composeRule.setContent {
            // Animations off, so the sheep stand still.
            AlarmClockXtremeTheme(reduceMotionAndFlashing = true) {
                AlarmFiringScreen(
                    onDismiss = {}, onSnooze = {}, onSnoozeCustom = {}, onLeave = {}, viewModel = viewModel
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }
}
