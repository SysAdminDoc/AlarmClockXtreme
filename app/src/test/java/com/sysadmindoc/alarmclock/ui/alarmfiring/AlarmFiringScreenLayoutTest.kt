package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.text.format.DateFormat
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Dismiss and Snooze have to be on screen when the alarm rings, without
 * scrolling. #81: the solved challenge kept its full height and pushed them
 * below the fold. Since then they sit right under the clock, above the
 * challenge, with the snooze lengths picked in Settings one tap away.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class AlarmFiringScreenLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private val solvedState = FiringUiState(
        alarm = Alarm(id = 7, hour = 6, minute = 30, label = "Work"),
        alarmLoaded = true,
        challenge = Challenge.MathChallenge(
            type = ChallengeType.MATH_MEDIUM,
            expression = "12 + 30",
            answer = 42,
            choices = listOf(40, 41, 42, 43)
        ),
        challengeSolved = true,
        currentChallengeIndex = 1,
        totalChallenges = 2,
        motivationalQuote = "Small steps still count."
    )

    private val unsolvedState = solvedState.copy(challengeSolved = false, currentChallengeIndex = 0)

    private fun viewModelFor(state: FiringUiState, choices: List<Int>): AlarmFiringViewModel =
        mockk(relaxed = true) {
            every { uiState } returns MutableStateFlow(state)
            every { showMotivationalQuotes } returns MutableStateFlow(true)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(1_500)
            every { firingControlMode } returns MutableStateFlow("hybrid")
            every { snoozeChoices } returns MutableStateFlow(choices)
            every { screenCovered } returns MutableStateFlow(false)
        }

    private fun showScreen(
        state: FiringUiState,
        choices: List<Int> = listOf(5, 15, 30, 60),
        onDismiss: () -> Unit = {},
        onSnooze: () -> Unit = {},
        onSnoozeCustom: (Int) -> Unit = {},
        onLeave: () -> Unit = {}
    ): AlarmFiringViewModel {
        val viewModel = viewModelFor(state, choices)
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(
                    onDismiss = onDismiss,
                    onSnooze = onSnooze,
                    onSnoozeCustom = onSnoozeCustom,
                    onLeave = onLeave,
                    viewModel = viewModel
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        return viewModel
    }

    // assertIsDisplayed passes on a sliver peeking above the fold; this wants
    // the whole button on screen, measured without clipping.
    private fun assertWhollyOnScreen(text: String) {
        val screenHeight = composeRule.onRoot().fetchSemanticsNode().size.height
        val node = composeRule.onNodeWithText(text).fetchSemanticsNode()
        val top = node.positionInRoot.y
        val bottom = top + node.size.height
        assertTrue(
            "\"$text\" spans $top..$bottom px on a $screenHeight px screen",
            top >= 0f && bottom <= screenHeight
        )
    }

    @Test
    fun `a snoozed alarm opened early offers no snooze and a way out that keeps it (#84)`() {
        var left = false
        showScreen(unsolvedState.copy(earlyDismissUntil = System.currentTimeMillis() + 600_000L), onLeave = { left = true })

        assertWhollyOnScreen(context.getString(R.string.firing_finish_challenge))
        composeRule.onAllNodesWithText(context.getString(R.string.firing_snooze_for_minutes, 10))
            .assertCountEquals(0)
        composeRule.onAllNodesWithText(context.getString(R.string.firing_minutes_short, 30))
            .assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.early_dismiss_not_now)).performClick()
        assertTrue(left)
    }

    @Test
    fun `lengths that would run past the snooze cutoff are not offered`() {
        val cutoffAt = System.currentTimeMillis() + 20 * 60_000L + 30_000L
        showScreen(solvedState.copy(snoozeCutoffAt = cutoffAt))

        composeRule.onNodeWithText(context.getString(R.string.firing_minutes_short, 15)).assertIsDisplayed()
        composeRule.onAllNodesWithText(context.getString(R.string.firing_minutes_short, 30)).assertCountEquals(0)
        composeRule.onAllNodesWithText(context.getString(R.string.firing_hours_short, 1)).assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.firing_snooze_cutoff_note, clock(cutoffAt)))
            .assertExists()
    }

    @Test
    fun `the last snooze before the cutoff says when it ends`() {
        val cutoffAt = System.currentTimeMillis() + 4 * 60_000L
        showScreen(solvedState.copy(snoozeCutoffAt = cutoffAt))

        assertWhollyOnScreen(context.getString(R.string.firing_snooze_until_time, clock(cutoffAt)))
        composeRule.onAllNodesWithText(context.getString(R.string.firing_minutes_short, 5)).assertCountEquals(0)
    }

    @Test
    fun `a challenge alarm past its cutoff says why Snooze is off`() {
        val cutoffAt = System.currentTimeMillis() - 60_000L
        var snoozed = false
        showScreen(
            unsolvedState.copy(snoozeCutoffAt = cutoffAt, pastSnoozeCutoff = true, snoozeAllowed = false),
            onSnooze = { snoozed = true }
        )

        composeRule.onAllNodesWithText(
            context.getString(R.string.firing_snooze_cutoff_passed, clock(cutoffAt))
        ).onFirst().assertExists()
        composeRule.onNodeWithText(context.getString(R.string.firing_snooze_for_minutes, 10)).performClick()
        assertEquals(false, snoozed)
        composeRule.onAllNodesWithText(context.getString(R.string.firing_choose_snooze)).assertCountEquals(0)
    }

    private fun clock(atMillis: Long): String =
        AlarmTimeFormatter.format(atMillis, DateFormat.is24HourFormat(context))

    @Test
    fun `a solved alarm shows its label, Dismiss and Snooze without scrolling`() {
        showScreen(solvedState)

        composeRule.onNodeWithText("Work").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.dismiss_alarm)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.firing_snooze_for_minutes, 10))
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp")
    fun `on a short screen the solved alarm scrolls Dismiss and Snooze into view by itself`() {
        showScreen(solvedState)

        composeRule.onNodeWithText(context.getString(R.string.dismiss_alarm)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.firing_snooze_for_minutes, 10))
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `with the challenge still to do, Dismiss, Snooze and the snooze lengths sit above it`() {
        // Nothing scrolls the screen before the challenge is solved, so this is
        // the layout as it first appears when the alarm rings.
        showScreen(unsolvedState)

        assertWhollyOnScreen(context.getString(R.string.firing_finish_challenge))
        assertWhollyOnScreen(context.getString(R.string.firing_snooze_for_minutes, 10))
        assertWhollyOnScreen(context.getString(R.string.firing_minutes_short, 30))
        assertWhollyOnScreen(context.getString(R.string.firing_hours_short, 1))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `every snooze button is at least 56 dp high`() {
        showScreen(unsolvedState)
        composeRule.onNodeWithText(context.getString(R.string.firing_choose_snooze)).performClick()
        composeRule.waitForIdle()

        listOf(
            context.getString(R.string.firing_snooze_for_minutes, 10),
            context.getString(R.string.firing_minutes_short, 5),
            context.getString(R.string.firing_minutes_short, 15),
            context.getString(R.string.firing_minutes_short, 30),
            context.getString(R.string.firing_hours_short, 1),
            context.getString(R.string.firing_snooze_minutes, 10),
            context.getString(R.string.firing_choose_snooze_until)
        ).forEach { composeRule.onNodeWithText(it).assertHeightIsAtLeast(56.dp) }
    }

    @Test
    fun `each snooze length picked in Settings snoozes with one tap`() {
        var snoozedFor: Int? = null
        showScreen(unsolvedState, choices = listOf(5, 10, 30, 120), onSnoozeCustom = { snoozedFor = it })

        composeRule.onNodeWithText(context.getString(R.string.firing_minutes_short, 5)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.firing_hours_short, 2)).assertIsDisplayed()
        // The alarm's own 10 minutes is the big Snooze button, not a second one.
        composeRule.onAllNodesWithText(context.getString(R.string.firing_minutes_short, 10))
            .assertCountEquals(0)

        composeRule.onNodeWithText(context.getString(R.string.firing_minutes_short, 30)).performClick()
        assertEquals(30, snoozedFor)
    }

    @Test
    fun `with no snoozes left the one-tap lengths go away`() {
        showScreen(unsolvedState.copy(snoozesRemaining = 0, snoozeAllowed = false))

        composeRule.onAllNodesWithText(context.getString(R.string.firing_minutes_short, 30))
            .assertCountEquals(0)
    }

    // On a phone, the ring after the only snooze still offered "Snooze for 1 min",
    // and the tap ended the alarm. So did a swipe to the right.
    @Test
    fun `with the snoozes used up only Dismiss ends the alarm`() {
        var snoozed = false
        showScreen(solvedState.copy(snoozesUsed = 1, snoozesRemaining = 0), onSnooze = { snoozed = true })

        composeRule.onNodeWithText(context.getString(R.string.dismiss_alarm)).assertExists()
        listOf(
            context.getString(R.string.firing_snooze_for_minutes, 10),
            context.getString(R.string.firing_minutes_short, 30),
            context.getString(R.string.firing_choose_snooze),
            context.getString(R.string.firing_ready_description),
            context.getString(R.string.firing_swipe_right_snooze),
            context.getString(R.string.firing_swipe_hint)
        ).forEach { composeRule.onAllNodesWithText(it).assertCountEquals(0) }
        composeRule.onNodeWithText(context.getString(R.string.firing_snoozes_used_up)).assertExists()

        composeRule.onRoot().performTouchInput { swipeRight() }
        assertFalse(snoozed)
    }

    @Test
    fun `a swipe to the right snoozes while a snooze is left`() {
        var snoozed = false
        showScreen(solvedState.copy(snoozesRemaining = 1), onSnooze = { snoozed = true })

        composeRule.onRoot().performTouchInput { swipeRight() }

        assertTrue(snoozed)
    }

    @Test
    fun `past the cutoff nothing says Snooze when it would end the alarm`() {
        val cutoffAt = System.currentTimeMillis() - 60_000L
        showScreen(solvedState.copy(snoozeCutoffAt = cutoffAt, pastSnoozeCutoff = true))

        composeRule.onAllNodesWithText(context.getString(R.string.firing_snooze_for_minutes, 10)).assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.firing_snooze_cutoff_note, clock(cutoffAt))).assertExists()
    }

    // The emulator's early screen (#84) hid Snooze, yet the ready card still
    // said "Dismiss now or snooze if you need a short buffer".
    @Test
    fun `the ready card mentions snoozing only while Snooze is there to tap`() {
        showScreen(solvedState.copy(earlyDismissUntil = System.currentTimeMillis() + 600_000L))

        composeRule.onAllNodesWithText(context.getString(R.string.firing_ready_description_no_snooze))
            .assertCountEquals(1)
        composeRule.onAllNodesWithText(context.getString(R.string.firing_ready_description))
            .assertCountEquals(0)
    }

    @Test
    fun `with no snoozes left the ready card doesn't offer one`() {
        showScreen(solvedState.copy(snoozesRemaining = 0, snoozeAllowed = false))

        composeRule.onAllNodesWithText(context.getString(R.string.firing_ready_description_no_snooze))
            .assertCountEquals(1)
        composeRule.onAllNodesWithText(context.getString(R.string.firing_ready_description))
            .assertCountEquals(0)
    }

    @Test
    fun `with a snooze to tap the ready card still offers it`() {
        showScreen(solvedState)

        composeRule.onAllNodesWithText(context.getString(R.string.firing_ready_description))
            .assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `a memory board below the fold tells the alarm when it scrolls into view`() {
        // The order plays again once the board is in view, so the screen has to
        // say when that is (the emulator ran the whole show off screen).
        val viewModel = showScreen(
            unsolvedState.copy(challenge = Challenge.MemoryPatternChallenge(pattern = listOf(4, 0, 8)))
        )
        verify { viewModel.onWatchBoardInView(false) }
        verify(exactly = 0) { viewModel.onWatchBoardInView(true) }

        composeRule.onAllNodes(hasScrollAction()).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        composeRule.waitForIdle()

        verifyOrder {
            viewModel.onWatchBoardInView(false)
            viewModel.onWatchBoardInView(true)
        }
    }

    // The lines Compose actually laid the text out on.
    private fun laidOutLines(text: String): List<String> {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val layout = results.single()
        return (0 until layout.lineCount).map { line ->
            text.substring(layout.getLineStart(line), layout.getLineEnd(line))
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp", fontScale = 2.0f)
    fun `at the largest font size the alarm name and date never break inside a word`() {
        // On the emulator at font size 200% the name came out as "Har", "dM",
        // "ath" beside the status chip and the date as "Decem", "ber" beside
        // the clock.
        showScreen(unsolvedState.copy(alarm = unsolvedState.alarm!!.copy(label = "HardMath")))

        assertEquals(listOf("HardMath"), laidOutLines("HardMath"))
        val dateText = LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
        val dateLines = laidOutLines(dateText)
        dateText.split(" ").filter { it.isNotBlank() }.forEach { word ->
            assertTrue("\"$word\" broke across $dateLines", dateLines.any { word in it })
        }
    }

    @Test
    @Config(qualifiers = "w300dp-h300dp")
    fun `on a 300x300 dp clamshell cover display Dismiss and Snooze are wholly visible and tappable without scrolling`() {
        var dismissed = false
        var snoozed = false
        showScreen(
            state = solvedState,
            onDismiss = { dismissed = true },
            onSnooze = { snoozed = true }
        )

        val dismissLabel = context.getString(R.string.dismiss_alarm)
        val snoozeLabel = context.getString(R.string.firing_snooze_for_minutes, 10)
        assertWhollyOnScreen(dismissLabel)
        assertWhollyOnScreen(snoozeLabel)

        composeRule.onNodeWithText(dismissLabel).performClick()
        composeRule.onNodeWithText(snoozeLabel).performClick()
        assertTrue(dismissed)
        assertTrue(snoozed)
        composeRule.onNodeWithText(snoozeLabel).assertHeightIsAtLeast(56.dp)
    }

    // A Razr's cover display.
    @Test
    @Config(qualifiers = "w402dp-h406dp")
    fun `on a 400 dp square cover display Dismiss and Snooze need no scrolling, challenge or not`() {
        showScreen(unsolvedState)

        assertWhollyOnScreen(context.getString(R.string.firing_finish_challenge))
        assertWhollyOnScreen(context.getString(R.string.firing_snooze_for_minutes, 10))
    }
}
