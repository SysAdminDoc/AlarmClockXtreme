package com.sysadmindoc.alarmclock.ui.timer

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Start stays in reach however many timers are already running. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp")
class TimerScreenLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val start = ApplicationProvider.getApplicationContext<Application>().getString(R.string.timer_start)

    private fun show(running: Int): TimerViewModel {
        val timers = List(running) { TimerInstance(id = it + 1, label = "Tea", totalSeconds = 300, remainingMillis = 200_000) }
        val viewModel = mockk<TimerViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(TimerUiState(inputDigits = "500", activeTimers = timers))
        }
        composeRule.setContent {
            AlarmClockXtremeTheme {
                // The app's own bottom bar takes the last 80 dp.
                Box(Modifier.padding(bottom = BOTTOM_BAR)) { TimerScreen(viewModel = viewModel) }
            }
        }
        composeRule.waitForIdle()
        return viewModel
    }

    private fun assertStartIsWhollyOnScreen() {
        val bar = with(composeRule.density) { BOTTOM_BAR.toPx() }
        val screen = composeRule.onRoot().fetchSemanticsNode().size.height - bar
        val node = composeRule.onNodeWithText(start).fetchSemanticsNode()
        val bottom = node.positionInRoot.y + node.size.height
        assertTrue("Start ends at $bottom of $screen px", node.positionInRoot.y >= 0f && bottom <= screen)
    }

    @Test
    fun `with a timer running Start is on screen without scrolling`() {
        val viewModel = show(running = 1)

        assertStartIsWhollyOnScreen()
        composeRule.onNodeWithText(start).performClick()
        verify { viewModel.start() }
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp")
    fun `on a short screen with a list of timers it still is`() {
        show(running = 5)

        assertStartIsWhollyOnScreen()
        composeRule.onNodeWithText(start).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `on a wide tablet the last row of keys is on screen`() = assertWholePadShows()

    @Test
    @Config(qualifiers = "w838dp-h945dp")
    fun `on an unfolded phone it is too`() = assertWholePadShows()

    private fun assertWholePadShows() {
        show(running = 0)

        val delete = composeRule.onNodeWithContentDescription(
            ApplicationProvider.getApplicationContext<Application>().getString(R.string.alarm_edit_delete_digit)
        ).fetchSemanticsNode()
        val startTop = composeRule.onNodeWithText(start).fetchSemanticsNode().positionInRoot.y
        val deleteBottom = delete.positionInRoot.y + delete.size.height
        assertTrue("the delete key ends at $deleteBottom, Start begins at $startTop", deleteBottom <= startTop)
    }

    private companion object {
        val BOTTOM_BAR = 80.dp
    }
}
