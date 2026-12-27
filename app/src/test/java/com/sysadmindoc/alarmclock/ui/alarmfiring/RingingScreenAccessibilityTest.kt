package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * With ringing controls on "Swipe", TalkBack found nothing to press, and in
 * Japanese "Swipe and buttons" kept its swipes. "Hold to dismiss" was a raw
 * gesture that no accessibility service can perform.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class RingingScreenAccessibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val holdLabel = context.getString(R.string.firing_hold_accessibility, HOLD_MILLIS / 1000f)
    private val dismissButton = context.getString(R.string.dismiss_alarm)
    private val swipeToDismiss = context.getString(R.string.firing_swipe_left_dismiss)
    private var dismissed = 0
    private var snoozed = 0

    @Test
    fun `a screen reader always gets buttons`() {
        listOf("hybrid", "buttons", "swipe").forEach { mode ->
            assertEquals("buttons", effectiveControlMode(mode, touchExploration = true))
            assertEquals(mode, effectiveControlMode(mode, touchExploration = false))
        }
    }

    @Test
    fun `swipe-only turns into buttons under TalkBack`() {
        talkBack(on = true)
        show(mode = "swipe")

        composeRule.onAllNodesWithText(swipeToDismiss).assertCountEquals(0)
        composeRule.onNodeWithText(dismissButton).performClick()

        assertEquals(1, dismissed)
    }

    @Test
    @Config(qualifiers = "ja-w393dp-h780dp")
    fun `so do swipe and buttons in Japanese`() {
        talkBack(on = true)
        show(mode = "hybrid")

        composeRule.onAllNodesWithText(context.getString(R.string.firing_swipe_left_dismiss)).assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.dismiss_alarm)).assertExists()
    }

    @Test
    fun `an accessibility long press works the hold button`() {
        show(mode = "buttons", hold = true)

        composeRule.onNodeWithContentDescription(holdLabel).performSemanticsAction(SemanticsActions.OnLongClick)

        assertEquals(1, dismissed)
    }

    @Test
    fun `but not before the challenge is solved`() {
        show(mode = "buttons", hold = true, challenge = Challenge.SquatChallenge(requiredSquats = 10))

        val locked = composeRule.onNodeWithContentDescription(
            context.getString(R.string.firing_challenge_before_dismiss)
        )
        locked.assertIsNotEnabled()
        assertEquals(false, SemanticsActions.OnLongClick in locked.fetchSemanticsNode().config)
    }

    @Test
    fun `Switch Access and Voice Access can press the swipe hints`() {
        show(mode = "swipe")
        val dismiss = composeRule.onNodeWithText(swipeToDismiss)
        val snooze = composeRule.onNodeWithText(context.getString(R.string.firing_swipe_right_snooze))

        dismiss.performTouchInput { down(center); up() }
        snooze.performTouchInput { down(center); up() }
        composeRule.waitForIdle()
        assertEquals("a finger tap isn't a swipe", 0, dismissed + snoozed)

        snooze.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, snoozed)
        dismiss.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, dismissed)
    }

    @Test
    fun `with buttons only, nothing on the screen says to swipe`() {
        show(mode = "buttons")

        composeRule.onAllNodesWithText(context.getString(R.string.firing_status_swipe_or_snooze))
            .assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.firing_status_tap_or_snooze)).assertExists()
    }

    private fun talkBack(on: Boolean) {
        shadowOf(context.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(on)
    }

    private fun show(mode: String, hold: Boolean = false, challenge: Challenge? = null) {
        val state = FiringUiState(
            alarm = Alarm(id = 7, hour = 6, minute = 30, label = "Work", holdToDismissEnabled = hold),
            alarmLoaded = true,
            challenge = challenge
        )
        val viewModel = mockk<AlarmFiringViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(state)
            every { showMotivationalQuotes } returns MutableStateFlow(false)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(HOLD_MILLIS)
            every { firingControlMode } returns MutableStateFlow(mode)
            every { snoozeChoices } returns MutableStateFlow(emptyList())
            every { screenCovered } returns MutableStateFlow(false)
        }
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(
                    onDismiss = { dismissed++ },
                    onSnooze = { snoozed++ },
                    onSnoozeCustom = {},
                    onLeave = {},
                    viewModel = viewModel
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private companion object {
        const val HOLD_MILLIS = 1_500
    }
}
