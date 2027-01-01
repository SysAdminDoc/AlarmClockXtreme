package com.sysadmindoc.alarmclock.ui

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.DpRect
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringScreen
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringViewModel
import com.sysadmindoc.alarmclock.ui.alarmfiring.FiringUiState
import com.sysadmindoc.alarmclock.ui.nightclock.NightClockScreen
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.ui.theme.LocalIs24HourClock
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The ringing screen and night clock put AM/PM on the side the language does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ClockMarkerSideTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h780dp")
    fun `after the ringing time in American English`() {
        clock("12")
        ringing()
        assertMarker(ENGLISH, first = false)
    }

    @Test
    @Config(qualifiers = "ja-rJP-w393dp-h780dp")
    fun `before the ringing time in Japanese`() {
        clock("12")
        ringing()
        assertMarker(JAPANESE, first = true)
    }

    @Test
    @Config(qualifiers = "ja-rJP-w300dp-h300dp")
    fun `and on a cover display`() {
        clock("12")
        ringing()
        assertMarker(JAPANESE, first = true)
    }

    @Test
    @Config(qualifiers = "en-rGB-w393dp-h780dp")
    fun `nowhere on a 24-hour British phone`() {
        clock("24")
        ringing()
        assertEquals(0, composeRule.onAllNodes(textMatching(ENGLISH), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h780dp")
    fun `after the night clock in American English`() {
        clock("12")
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AlarmClockXtremeTheme { WithClock { NightClockScreen(onExit = {}) } } }
        composeRule.mainClock.advanceTimeBy(500)
        assertMarker(ENGLISH, first = false)
    }

    @Test
    @Config(qualifiers = "ja-rJP-w393dp-h780dp")
    fun `before the night clock in Japanese`() {
        clock("12")
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AlarmClockXtremeTheme { WithClock { NightClockScreen(onExit = {}) } } }
        composeRule.mainClock.advanceTimeBy(500)
        assertMarker(JAPANESE, first = true)
    }

    private fun assertMarker(marker: Regex, first: Boolean) {
        val markerBox = boundsOf(marker)
        val digitsBox = boundsOf(DIGITS)
        if (first) {
            assertTrue("$markerBox should end before $digitsBox", markerBox.right <= digitsBox.left + TOLERANCE)
        } else {
            assertTrue("$markerBox should start after $digitsBox", markerBox.left >= digitsBox.right - TOLERANCE)
        }
    }

    private fun boundsOf(text: Regex): DpRect =
        composeRule.onNode(textMatching(text), useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun textMatching(regex: Regex) = SemanticsMatcher("text matches $regex") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { regex.matches(it.text) }
    }

    private var is24Hour = false

    /** What the app is set to. The phone says the opposite, and the app's own setting wins. */
    private fun clock(hours: String) {
        is24Hour = hours == "24"
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, if (is24Hour) "12" else "24")
    }

    @Composable
    private fun WithClock(content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalIs24HourClock provides is24Hour, content = content)

    private fun ringing() {
        val viewModel = mockk<AlarmFiringViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(
                FiringUiState(alarm = Alarm(id = 7, hour = 6, minute = 30, label = "Work"), alarmLoaded = true)
            )
            every { showMotivationalQuotes } returns MutableStateFlow(false)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(1_500)
            every { firingControlMode } returns MutableStateFlow("buttons")
            every { snoozeChoices } returns MutableStateFlow(emptyList())
            every { screenCovered } returns MutableStateFlow(false)
        }
        composeRule.setContent {
            AlarmClockXtremeTheme(reduceMotionAndFlashing = true) {
                WithClock { AlarmFiringScreen(onDismiss = {}, onSnooze = {}, viewModel = viewModel) }
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private companion object {
        val ENGLISH = Regex("(?i)[ap]m")
        val JAPANESE = Regex("午前|午後")
        val DIGITS = Regex("\\d{1,2}:\\d{2}")
        val TOLERANCE = androidx.compose.ui.unit.Dp(1f)
    }
}
