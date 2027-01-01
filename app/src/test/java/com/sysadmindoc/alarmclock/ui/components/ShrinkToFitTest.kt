package com.sysadmindoc.alarmclock.ui.components

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** At 200% text the weather tile read "Humi" over "dity". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp-xhdpi")
class ShrinkToFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun labelAt(fontScale: Float): TextLayoutResult {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) {
                AlarmClockXtremeTheme {
                    AppMetricTile(label = "Humidity", value = "76%", modifier = Modifier.width(96.dp))
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Humidity").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    @Test
    fun `a label stays one whole word at double text size`() {
        val label = labelAt(2f)

        assertEquals(1, label.lineCount)
        assertFalse(label.isLineEllipsized(0))
        assertFalse(label.didOverflowWidth)
        assertTrue("shrunk, but no smaller than 11 dp", label.layoutInput.style.fontSize.value * 2f >= 10.9f)
    }

    @Test
    fun `at the normal text size it keeps its full size`() {
        assertEquals(12f, labelAt(1f).layoutInput.style.fontSize.value, 0.01f)
    }
}
