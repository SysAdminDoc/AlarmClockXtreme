package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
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
 * With ringing controls on "Swipe" and "Hold to dismiss" on, the swipe was
 * refused and no button was drawn, so the ring couldn't be ended from its
 * own screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class SwipeOnlyHoldToDismissTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val holdLabel = context.getString(R.string.firing_hold_accessibility, HOLD_MILLIS / 1000f)
    private var dismissed = 0

    @Test
    fun `holding the button dismisses on a swipe-only screen`() {
        show(hold = true)

        val button = composeRule.onNodeWithContentDescription(holdLabel)
        button.assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        // With the clock held, a press reaches the screen only once this has run.
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(HOLD_MILLIS / 3L)
        assertEquals("a third of the hold isn't enough", 0, dismissed)
        composeRule.mainClock.advanceTimeBy(HOLD_MILLIS + 200L)
        composeRule.waitForIdle()

        assertEquals(1, dismissed)
        button.performTouchInput { up() }
    }

    @Test
    fun `a swipe-only screen without hold stays free of buttons`() {
        show(hold = false)

        composeRule.onAllNodesWithContentDescription(holdLabel).assertCountEquals(0)
        composeRule.onAllNodesWithText(context.getString(R.string.dismiss_alarm)).assertCountEquals(0)
    }

    private fun show(hold: Boolean) {
        val state = FiringUiState(
            alarm = Alarm(id = 7, hour = 6, minute = 30, label = "Work", holdToDismissEnabled = hold),
            alarmLoaded = true
        )
        val viewModel = mockk<AlarmFiringViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(state)
            every { showMotivationalQuotes } returns MutableStateFlow(false)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(HOLD_MILLIS)
            every { firingControlMode } returns MutableStateFlow("swipe")
            every { snoozeChoices } returns MutableStateFlow(emptyList())
            every { screenCovered } returns MutableStateFlow(false)
        }
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(
                    onDismiss = { dismissed++ },
                    onSnooze = {},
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
