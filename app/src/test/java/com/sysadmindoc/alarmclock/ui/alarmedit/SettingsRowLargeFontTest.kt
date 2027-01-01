package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import java.time.DayOfWeek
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
 * At font size 200% on a 720 px wide, 320 dpi screen the editor's "Challenge
 * type" row showed only part of its label: two lines, then an ellipsis, with
 * the value button taking most of the row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp", fontScale = 2.0f)
class SettingsRowLargeFontTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    @Test
    fun `every day button shows its whole name on one line`() {
        composeRule.setContent {
            AlarmClockXtremeTheme {
                Column(Modifier.padding(horizontal = 34.dp)) {
                    DaySelector(selectedDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), onToggleDay = {})
                }
            }
        }
        composeRule.waitForIdle()

        // "Mo" and "We" broke after the first letter and showed only that.
        listOf(
            R.string.alarm_edit_day_monday_short, R.string.alarm_edit_day_tuesday_short,
            R.string.alarm_edit_day_wednesday_short, R.string.alarm_edit_day_thursday_short,
            R.string.alarm_edit_day_friday_short, R.string.alarm_edit_day_saturday_short,
            R.string.alarm_edit_day_sunday_short
        ).map(context::getString).forEach { day ->
            val layout = layoutOf(day)
            assertEquals(day, 1, layout.lineCount)
            assertEquals(day, day.length, layout.getLineEnd(0, visibleEnd = true))
            assertFalse("$day is cut off", layout.hasVisualOverflow)
        }
    }

    private fun assertReadsInFull(label: String) {
        val layout = layoutOf(label)
        assertFalse("\"$label\" is cut off", layout.hasVisualOverflow)
        val lines = (0 until layout.lineCount).map { label.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
        label.split(" ").filter { it.isNotBlank() }.forEach { word ->
            assertTrue("\"$word\" broke across $lines", lines.any { word in it })
        }
    }

    @Test
    fun `a row label reads in full at the largest font size`() {
        val challengeType = context.getString(R.string.alarm_edit_challenge_type)
        val dismissChallenge = context.getString(R.string.dismiss_challenge)
        composeRule.setContent {
            AlarmClockXtremeTheme {
                // The editor's screen padding plus the section card's.
                Column(Modifier.padding(horizontal = 34.dp)) {
                    SettingsRow(label = challengeType) {
                        SettingsValueButton(label = "Math (hard)", onClick = {})
                    }
                    SettingsRow(label = dismissChallenge) {
                        SettingsValueButton(label = "Barcode scan", onClick = {})
                    }
                }
            }
        }
        composeRule.waitForIdle()

        assertReadsInFull(challengeType)
        assertReadsInFull(dismissChallenge)
        composeRule.onNodeWithText("Math (hard)").fetchSemanticsNode()
    }
}
