package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #81: once every challenge was done, the ready card kept the challenge's full
 * height, so Dismiss and Snooze sat below the fold and had to be scrolled to.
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

    private fun viewModelFor(state: FiringUiState): AlarmFiringViewModel =
        mockk(relaxed = true) {
            every { uiState } returns MutableStateFlow(state)
            every { showMotivationalQuotes } returns MutableStateFlow(true)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(1_500)
            every { firingControlMode } returns MutableStateFlow("hybrid")
        }

    private fun showScreen(state: FiringUiState) {
        val viewModel = viewModelFor(state)
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(onDismiss = {}, onSnooze = {}, viewModel = viewModel)
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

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
}
