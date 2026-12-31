package com.sysadmindoc.alarmclock.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.ui.alarmedit.SettingsValueButton
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeGenerator
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChessMateChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MazeChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MemoryPatternChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MemoryPhase
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.SpotDifferenceChallengeView
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.WordleChallengeView
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.sign

/**
 * On Arabic and Hebrew phones the rows mirrored but their chevrons still
 * pointed right, and the puzzle's "right-hand grid" was on the left.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h1200dp-mdpi")
class RightToLeftTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `a row's chevron points the way the row reads`() {
        var direction by mutableStateOf(LayoutDirection.Ltr)
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                AlarmClockXtremeTheme {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        SettingsValueButton(label = " ", onClick = {}, modifier = Modifier.size(60.dp))
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals("left to right", 1, chevronTip())

        direction = LayoutDirection.Rtl
        composeRule.waitForIdle()
        assertEquals("right to left", -1, chevronTip())
    }

    @Test
    fun `no screen draws a chevron that can't mirror`() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val fixed = Regex("""Icons\.(Default|Filled|Rounded|Outlined)\.(ChevronRight|ChevronLeft|KeyboardArrowRight|KeyboardArrowLeft|NavigateNext|NavigateBefore|ArrowForward|ArrowBack)\b""")
        val offenders = root.walk().filter { it.extension == "kt" }
            .flatMap { file -> file.readLines().filter { fixed.containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" } }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun `the changed grid stays on the right`() {
        rightToLeft {
            SpotDifferenceChallengeView(
                ChallengeGenerator.generate(ChallengeType.SPOT_DIFFERENCE) as Challenge.SpotDifferenceChallenge,
                wrongAttempts = 0,
                onPick = {}
            )
        }
        assertLeftOf(composeRule.onNodeWithText("Original"), composeRule.onNodeWithText("Changed"))
    }

    @Test
    fun `the maze and what it says agree`() {
        // S . .
        // # # .
        // . . E
        rightToLeft {
            MazeChallengeView(
                Challenge.MazeChallenge(gridSize = 3, walls = setOf(3, 4), startPos = 0, endPos = 8),
                currentPos = 0,
                onTapCell = {}
            )
        }
        assertLeftOf(
            composeRule.onNodeWithContentDescription("Row 1, column 1"),
            composeRule.onNodeWithContentDescription("Row 1, column 2")
        )
    }

    @Test
    fun `the memory tiles count from the left`() {
        rightToLeft {
            MemoryPatternChallengeView(
                Challenge.MemoryPatternChallenge(gridSize = 3, pattern = listOf(1, 6, 5)),
                MemoryPhase.INPUT,
                showingStep = 0,
                tappedIndices = emptySet(),
                onTapTile = {}
            )
        }
        assertLeftOf(
            composeRule.onNodeWithContentDescription("Row 1, column 1"),
            composeRule.onNodeWithContentDescription("Row 1, column 3")
        )
    }

    @Test
    fun `a chess board keeps the a file on the left`() {
        rightToLeft {
            ChessMateChallengeView(
                ChallengeGenerator.generate(ChallengeType.CHESS_MATE) as Challenge.ChessMateChallenge,
                wrongAttempts = 0,
                onPick = {}
            )
        }
        assertLeftOf(composeRule.onNodeWithText("a"), composeRule.onNodeWithText("h"))
    }

    @Test
    fun `a Wordle guess reads from the left`() {
        rightToLeft {
            WordleChallengeView(
                challenge = Challenge.WordleChallenge(target = "LEMON"),
                guesses = emptyList(),
                currentInput = "BRAVE",
                gameOver = false,
                onInputChanged = {},
                onSubmit = {}
            )
        }
        assertLeftOf(composeRule.onNodeWithContentDescription("B"), composeRule.onNodeWithContentDescription("E"))
    }

    private fun rightToLeft(content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AlarmClockXtremeTheme(reduceMotionAndFlashing = true) { content() }
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertLeftOf(first: SemanticsNodeInteraction, second: SemanticsNodeInteraction) {
        val left = first.getUnclippedBoundsInRoot()
        val right = second.getUnclippedBoundsInRoot()
        assertTrue("$left should be left of $right", left.right <= right.left)
    }

    /** 1 when the bright shape on screen comes to a point on the right, -1 on the left. */
    private fun chevronTip(): Int {
        val view = (composeRule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        composeRule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val rows = (0 until bitmap.height).mapNotNull { y ->
            (0 until bitmap.width).filter { x -> android.graphics.Color.luminance(bitmap.getPixel(x, y)) > BRIGHT }
                .takeIf { it.isNotEmpty() }
                ?.average()
        }
        assertTrue("nothing bright was drawn", rows.size >= 5)
        return sign(rows[rows.size / 2] - (rows.first() + rows.last()) / 2).toInt()
    }

    private companion object {
        const val BRIGHT = 0.2f
    }
}
