package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.ManufacturerCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/** Motorola flip phones keep an app off the cover display until it's allowed in their own list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class CoverDisplaySectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val action = "com.motorola.intent.action.MANAGE_APP_CLI_ACCESSES"

    @After
    fun tearDown() = ShadowSettings.setCanDrawOverlays(false)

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

    @Test
    fun `any phone with a cover display is asked for the permission, and told once it has it`() {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                AlarmClockXtremeTheme { CoverDisplaySection(allowedApps = null) }
            }
        }
        val allow = context.getString(R.string.settings_cover_display_allow)

        composeRule.onAllNodesWithText("Choose cover display apps").assertCountEquals(0)
        composeRule.onNodeWithText(allow).performClick()

        val opened = shadowOf(context as Application).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, opened?.action)
        assertEquals("package:${context.packageName}", opened?.dataString)

        // Back from there with the switch on.
        ShadowSettings.setCanDrawOverlays(true)
        composeRule.runOnUiThread {
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeRule.onAllNodesWithText(allow).assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.settings_cover_display_ring_on)).assertExists()
    }
}
