package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class BarcodeTorchToggleTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `torch button is hidden when camera has no flash unit`() {
        composeRule.setContent {
            AlarmClockXtremeTheme {
                CameraTorchOverlay(
                    hasFlashUnit = false,
                    torchEnabled = false,
                    onToggle = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("Flashlight").assertDoesNotExist()
    }

    @Test
    fun `torch button meets 48dp touch target and toggles accessible state description`() {
        var torchOn by mutableStateOf(false)
        composeRule.setContent {
            AlarmClockXtremeTheme {
                CameraTorchOverlay(
                    hasFlashUnit = true,
                    torchEnabled = torchOn,
                    onToggle = { torchOn = !torchOn }
                )
            }
        }

        val node = composeRule.onNodeWithContentDescription("Flashlight")
        node.assertWidthIsAtLeast(48.dp)
        node.assertHeightIsAtLeast(48.dp)
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))

        node.performClick()
        assertTrue(torchOn)
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
    }
}
