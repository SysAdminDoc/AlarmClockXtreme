package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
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

/**
 * The ringing screen only talks about controls it draws: no "swipe" with
 * buttons only, no "tap dismiss" with swipe only, in every state it can be in.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h1600dp")
class FiringControlWordingTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val uiState = MutableStateFlow(FiringUiState())
    private val flipToSnooze = MutableStateFlow(false)

    @Test
    fun `buttons only never says swipe`() {
        show("buttons")
        everyState { name, texts -> assertNone("swip", name, texts) }
    }

    @Test
    @Config(qualifiers = "ja-w393dp-h1600dp")
    fun `nor in Japanese`() {
        show("buttons")
        everyState { name, texts -> assertNone("スワイプ", name, texts) }
    }

    @Test
    fun `swipe only never points at a Dismiss button`() {
        show("swipe")
        everyState { name, texts ->
            assertNone("tap dismiss", name, texts)
            if (name == "ready, snooze off") {
                assertTrue("$name: $texts", texts.any { "Swipe left to dismiss" in it })
            }
        }
    }

    @Test
    fun `swipe and buttons mention both`() {
        show("hybrid")
        val ready = mutableMapOf<String, List<String>>()
        everyState { name, texts -> ready[name] = texts }
        assertTrue(ready.getValue("ready, snooze off").any { "Swipe left or tap dismiss" in it })
        assertTrue(ready.getValue("ready").any { "Swipe left to dismiss, or right to snooze" in it })
    }

    private fun assertNone(word: String, state: String, texts: List<String>) {
        assertTrue("$state drew nothing", texts.isNotEmpty())
        assertEquals("$state says \"$word\"", emptyList<String>(), texts.filter { it.contains(word, ignoreCase = true) })
    }

    private fun everyState(check: (String, List<String>) -> Unit) {
        val plain = Alarm(id = 7, hour = 6, minute = 30, label = "Work")
        val squats = Challenge.SquatChallenge(requiredSquats = 10)
        val states = mapOf(
            "ready" to FiringUiState(alarm = plain, alarmLoaded = true),
            "ready, snooze off" to FiringUiState(alarm = plain.copy(snoozeEnabled = false), alarmLoaded = true),
            "ready, hold" to FiringUiState(alarm = plain.copy(holdToDismissEnabled = true), alarmLoaded = true),
            "ready, hold, snooze off" to FiringUiState(
                alarm = plain.copy(holdToDismissEnabled = true, snoozeEnabled = false),
                alarmLoaded = true
            ),
            "loading" to FiringUiState(alarm = plain),
            "loading, hold" to FiringUiState(alarm = plain.copy(holdToDismissEnabled = true)),
            "challenge" to FiringUiState(alarm = plain, alarmLoaded = true, challenge = squats),
            "challenge, snooze off" to FiringUiState(
                alarm = plain.copy(snoozeEnabled = false),
                alarmLoaded = true,
                challenge = squats
            ),
            "place" to FiringUiState(alarm = plain.copy(locationDismissEnabled = true), alarmLoaded = true),
            "place, snooze off" to FiringUiState(
                alarm = plain.copy(locationDismissEnabled = true, snoozeEnabled = false),
                alarmLoaded = true
            ),
            "opened early" to FiringUiState(
                alarm = plain,
                alarmLoaded = true,
                earlyDismissUntil = System.currentTimeMillis() + 600_000
            )
        )
        listOf(false, true).forEach { flip ->
            flipToSnooze.value = flip
            states.forEach { (name, state) ->
                uiState.value = state
                composeRule.mainClock.advanceTimeBy(1_000)
                composeRule.waitForIdle()
                check(name, textsOnScreen())
            }
        }
    }

    private fun textsOnScreen(): List<String> {
        val anyText = SemanticsMatcher("has text") {
            SemanticsProperties.Text in it.config || SemanticsProperties.ContentDescription in it.config
        }
        return composeRule.onAllNodes(anyText, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
    }

    private fun show(mode: String) {
        val viewModel = mockk<AlarmFiringViewModel>(relaxed = true) {
            every { uiState } returns this@FiringControlWordingTest.uiState
            every { showMotivationalQuotes } returns MutableStateFlow(false)
            every { flipToSnoozeEnabled } returns flipToSnooze
            every { holdToDismissMillis } returns MutableStateFlow(1_500)
            every { firingControlMode } returns MutableStateFlow(mode)
            every { snoozeChoices } returns MutableStateFlow(emptyList())
            every { screenCovered } returns MutableStateFlow(false)
        }
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(onDismiss = {}, onSnooze = {}, onSnoozeCustom = {}, onLeave = {}, viewModel = viewModel)
            }
        }
    }
}
