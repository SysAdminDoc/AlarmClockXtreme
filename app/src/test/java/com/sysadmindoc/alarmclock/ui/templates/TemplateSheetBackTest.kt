package com.sysadmindoc.alarmclock.ui.templates

import android.app.Application
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class TemplateSheetBackTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `one press of Back closes a sheet that was pulled up`() {
        var dismissed = 0
        compose.setContent {
            AlarmClockXtremeTheme {
                TemplatePickerSheet(is24Hour = false, onSelect = {}, onDismiss = { dismissed++ })
            }
        }
        val title = ApplicationProvider.getApplicationContext<Application>()
            .getString(R.string.template_quick_start_templates)
        compose.onNodeWithText(title).performTouchInput { swipeUp(startY = centerY, endY = centerY - 900f) }
        compose.waitForIdle()

        compose.runOnUiThread {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.waitForIdle()

        assertEquals(1, dismissed)
    }
}
