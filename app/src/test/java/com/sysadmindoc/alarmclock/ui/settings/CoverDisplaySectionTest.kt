package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.ManufacturerCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Motorola flip phones keep an app off the cover display until it's allowed in their own list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class CoverDisplaySectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val action = "com.motorola.intent.action.MANAGE_APP_CLI_ACCESSES"

    private fun addMotorolasScreen() {
        val screen = ComponentName("com.motorola.settings", "com.motorola.settings.CoverDisplayApps")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(screen)
        packages.addIntentFilterForActivity(
            screen,
            IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT) }
        )
    }

    private fun show() = composeRule.setContent {
        AlarmClockXtremeTheme {
            ManufacturerCompat.coverDisplaySettings(context)?.let { CoverDisplaySection(it) }
        }
    }

    @Test
    fun `a phone without Motorola's list offers nothing`() {
        assertNull(ManufacturerCompat.coverDisplaySettings(context))
        show()
        composeRule.onAllNodesWithText("Choose cover display apps").assertCountEquals(0)
    }

    @Test
    fun `the button opens Motorola's list when the phone has it`() {
        addMotorolasScreen()
        assertNotNull(ManufacturerCompat.coverDisplaySettings(context))
        show()

        composeRule.onNodeWithText("Choose cover display apps").performClick()

        val opened = shadowOf(context as Application).nextStartedActivity
        assertEquals(action, opened?.action)
    }
}
