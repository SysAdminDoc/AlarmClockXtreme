package com.sysadmindoc.alarmclock.ui.alarmlist.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A flick across an eighth of the screen deleted the alarm, and so did passing
 * the halfway point with the finger still down.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class SwipeableAlarmCardTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private var deletes = 0
    private var accept = true

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) = composeRule.setContent {
        AlarmClockXtremeTheme {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                SwipeableAlarmCard(onDelete = { deletes++; accept }) {
                    Box(Modifier.fillMaxWidth().height(96.dp).testTag("card"))
                }
            }
        }
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        composeRule.onNodeWithTag("card").performTouchInput(block)
        composeRule.waitForIdle()
    }

    private fun TouchInjectionScope.at(share: Float) = Offset(width * share, centerY)

    private fun left() = composeRule.onNodeWithTag("card").getBoundsInRoot().left

    @Test
    fun `a flick deletes nothing and the card goes back`() {
        show()
        touch { swipe(at(0.9f), at(0.75f), durationMillis = 80) }
        touch { swipe(at(0.9f), at(0.5f), durationMillis = 100) }

        assertEquals(0, deletes)
        assertEquals(0.dp, left())
    }

    @Test
    fun `nothing is deleted until the finger lifts, and dragging back keeps the alarm`() {
        show()
        touch { down(at(0.95f)); repeat(8) { moveBy(Offset(-width * 0.1f, 0f)) } }

        composeRule.onNodeWithText(context.getString(R.string.alarmlist_release_to_delete)).assertExists()
        assertEquals(0, deletes)

        touch { repeat(7) { moveBy(Offset(width * 0.1f, 0f)) }; up() }

        assertEquals(0, deletes)
        assertEquals(0.dp, left())
    }

    @Test
    fun `letting go past halfway deletes once`() {
        show()
        touch { swipe(at(0.95f), at(0.2f), durationMillis = 400) }

        assertEquals(1, deletes)
    }

    @Test
    fun `a refused delete puts the card back`() {
        accept = false
        show()
        touch { swipe(at(0.95f), at(0.2f), durationMillis = 400) }

        assertEquals(1, deletes)
        assertEquals(0.dp, left())
    }

    @Test
    fun `reading right to left, the swipe goes the other way`() {
        show(LayoutDirection.Rtl)
        touch { swipe(at(0.95f), at(0.2f), durationMillis = 400) }
        assertEquals(0, deletes)

        touch { swipe(at(0.05f), at(0.8f), durationMillis = 400) }
        assertEquals(1, deletes)
    }
}
