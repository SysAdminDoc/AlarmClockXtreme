package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmedit.ScreenReaderNote
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeNotice
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.EmojiMemoryChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.EmojiMemoryPhase
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MazeChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MemoryPatternChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MemoryPhase
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.SimonSaysChallengeView
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What TalkBack hears: the announcements the screen really sends, and the name of each cell and card. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h1600dp")
class ChallengesWithoutSightTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val screenReader = shadowOf(context.getSystemService(AccessibilityManager::class.java))

    @Before
    fun turnOnScreenReader() {
        screenReader.setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        screenReader.setEnabled(true)
        screenReader.setTouchExplorationEnabled(true)
    }

    @Test
    fun `a notice that has just appeared is read out`() {
        var wrong by mutableStateOf(false)
        show { if (wrong) ChallengeNotice("Not that one.", AccentRed, Icons.Default.WarningAmber) }
        assertEquals(emptyList<String>(), heard())

        wrong = true
        assertEquals(listOf("Not that one."), heard())
    }

    @Test
    fun `the memory order is read out and every tile has a place`() {
        val challenge = Challenge.MemoryPatternChallenge(gridSize = 3, pattern = listOf(1, 6, 5))
        var phase by mutableStateOf(MemoryPhase.SHOWING)
        var tapped by mutableStateOf(emptySet<Int>())
        val taps = mutableListOf<Int>()
        show {
            MemoryPatternChallengeView(challenge, phase, showingStep = 0, tappedIndices = tapped, onTapTile = { taps += it })
        }
        assertEquals(
            listOf(
                "Watch the order the tiles light up in. " +
                    "Row 1, column 2. Row 3, column 1. Row 2, column 3"
            ),
            heard()
        )

        phase = MemoryPhase.INPUT
        tapped = setOf(1)
        assertEquals(listOf("Tap the same tiles in the same order."), heard())
        assertEquals("1", state("Row 1, column 2"))
        composeRule.onNodeWithContentDescription("Row 3, column 1").performClick()
        assertEquals(listOf(6), taps)
    }

    @Test
    fun `Simon's colors are read out, and again after a wrong tap`() {
        val challenge = Challenge.SimonSaysChallenge(sequence = listOf(2, 0, 0))
        var error by mutableStateOf(false)
        show {
            SimonSaysChallengeView(challenge, playingIndex = -1, inputIndices = emptyList(), errorFlash = error, onPadTap = {})
        }
        val first = heard().single()
        assertTrue(first, first.endsWith("Blue. Red. Red"))

        error = true
        assertEquals(listOf(context.getString(R.string.challenge_simon_replay)), heard())
        error = false
        assertEquals(listOf(first), heard())
    }

    @Test
    fun `emoji cards say which card they are and what is on them`() {
        val challenge = Challenge.EmojiMemoryChallenge(cards = listOf(0, 1, 1, 0, 2, 2, 3, 3))
        show {
            EmojiMemoryChallengeView(
                challenge = challenge,
                phase = EmojiMemoryPhase.INPUT,
                flippedIndices = setOf(4),
                matchedIndices = setOf(0, 3),
                onCardFlip = {}
            )
        }
        assertEquals("\uD83D\uDC36, matched", state("Card 1"))
        assertEquals("Face down", state("Card 2"))
        assertEquals("\uD83D\uDC38", state("Card 5"))
        // Eight cards are four pairs, whatever the old text said.
        assertEquals(listOf("1 of 4 pairs found. Tap two cards to match them."), heard())
    }

    @Test
    fun `the maze says where you are and which ways are open`() {
        // S # .
        // . # .
        // . . E
        val challenge = Challenge.MazeChallenge(gridSize = 3, walls = setOf(1, 4), startPos = 0, endPos = 8)
        var position by mutableStateOf(0)
        show { MazeChallengeView(challenge, position, onTapCell = { position = it }) }
        val start = heard().single()
        assertTrue(start, start.endsWith("The exit is at Row 3, column 3. You’re at Row 1, column 1. Open: down."))
        assertEquals("Wall", state("Row 1, column 2"))
        assertEquals("Exit", state("Row 3, column 3"))

        composeRule.onNodeWithContentDescription("Row 3, column 2").performClick()
        assertEquals(listOf("Row 3, column 2 isn’t next to you."), heard())

        composeRule.onNodeWithContentDescription("Row 2, column 1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Row 3, column 1").performClick()
        assertEquals("You’re at Row 3, column 1. Open: up, right.", heard().last())
        assertEquals("Your position", state("Row 3, column 1"))
    }

    @Test
    fun `the ringing screen says a try was wrong and when it can be skipped`() {
        val state = MutableStateFlow(
            FiringUiState(
                alarm = Alarm(id = 7, hour = 6, minute = 30),
                alarmLoaded = true,
                challenge = Challenge.SequenceChallenge(numbers = listOf(3, 1), correctOrder = listOf(1, 3))
            )
        )
        showRing(state)
        heard()

        state.value = state.value.copy(wrongAttempts = 1)
        assertEquals(listOf("Not right. 1 retry."), heard())
        state.value = state.value.copy(wrongAttempts = 2)
        assertEquals(listOf("Not right. 2 retries."), heard())

        state.value = state.value.copy(challengeBypassRemainingSeconds = 30)
        assertEquals(listOf("You can dismiss without finishing the challenge within 30 seconds."), heard())
        state.value = state.value.copy(challengeBypassRemainingSeconds = 29)
        assertEquals("not every second", emptyList<String>(), heard())
    }

    @Test
    fun `the picker marks what TalkBack can finish, only while it is on`() {
        val note = context.getString(R.string.alarm_edit_challenge_works_with_talkback)
        show {
            ScreenReaderNote("NONE")
            ScreenReaderNote("MAZE")
            ScreenReaderNote("STROOP")
        }
        composeRule.onAllNodesWithText(note).assertCountEquals(1)

        screenReader.setTouchExplorationEnabled(false)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(note).assertCountEquals(0)
    }

    private fun state(name: String): String? = composeRule.onNodeWithContentDescription(name)
        .fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    /** Everything announced since the last call. */
    private fun heard(): List<String> {
        repeat(5) {
            composeRule.mainClock.advanceTimeBy(100)
            composeRule.waitForIdle()
        }
        val sent = screenReader.sentAccessibilityEvents
        val new = sent.drop(alreadyHeard).filter(::isSpoken).mapNotNull { it.contentDescription?.toString() }
        alreadyHeard = sent.size
        return new
    }

    /**
     * A change is read out only when it comes from a live region. Compose
     * also reports it from a stand-in child that holds the same words.
     */
    private fun isSpoken(event: AccessibilityEvent): Boolean {
        val source = shadowOf(event)
        val node = source.sourceRoot?.accessibilityNodeProvider
            ?.createAccessibilityNodeInfo(source.virtualDescendantId)
        return node != null && node.liveRegion != View.ACCESSIBILITY_LIVE_REGION_NONE
    }

    private var alreadyHeard = 0

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent { AlarmClockXtremeTheme(reduceMotionAndFlashing = true) { content() } }
    }

    private fun showRing(state: MutableStateFlow<FiringUiState>) {
        val viewModel = mockk<AlarmFiringViewModel>(relaxed = true) {
            every { uiState } returns state
            every { showMotivationalQuotes } returns MutableStateFlow(false)
            every { flipToSnoozeEnabled } returns MutableStateFlow(false)
            every { holdToDismissMillis } returns MutableStateFlow(1_500)
            every { firingControlMode } returns MutableStateFlow("buttons")
            every { snoozeChoices } returns MutableStateFlow(emptyList())
            every { screenCovered } returns MutableStateFlow(false)
        }
        show {
            AlarmFiringScreen(onDismiss = {}, onSnooze = {}, onSnoozeCustom = {}, onLeave = {}, viewModel = viewModel)
        }
    }
}
