package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Android 17 keeps an app off the home network until its owner says yes, so setting up a webhook there asks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], application = Application::class, qualifiers = "w393dp-h780dp")
class LocalNetworkAskTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val asked = mutableListOf<String>()

    @Test
    fun `turning on a webhook at home asks once`() {
        show(AppSettings(webhookUrl = AT_HOME))

        tap(R.string.settings_enable_webhook)
        assertEquals(listOf(LocalNetworkPermission.ACCESS_LOCAL_NETWORK), asked)

        // Off again needs no access.
        tap(R.string.settings_enable_webhook)
        assertEquals(1, asked.size)
    }

    @Test
    fun `an address at home asks once it is typed`() {
        show(AppSettings(webhookEnabled = true))
        val field = composeRule.onNode(hasText(app.getString(R.string.settings_webhook_url)) and hasSetTextAction())
        field.performScrollTo().performClick()

        // Halfway through, "https://example" could still be a machine at home.
        field.performTextReplacement("https://example")
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), asked)

        field.performTextReplacement(AT_HOME)
        field.performImeAction()
        composeRule.waitForIdle()
        assertEquals(1, asked.size)
    }

    @Test
    fun `an address on the internet never asks`() {
        show(AppSettings(webhookUrl = "https://example.com/hook"))
        tap(R.string.settings_enable_webhook)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `nothing is asked where it is allowed already`() {
        shadowOf(app).grantPermissions(LocalNetworkPermission.ACCESS_LOCAL_NETWORK)
        show(AppSettings(webhookUrl = AT_HOME))
        tap(R.string.settings_enable_webhook)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `opening settings with it already set up doesn't ask`() {
        show(AppSettings(webhookEnabled = true, webhookUrl = AT_HOME))
        assertEquals(emptyList<String>(), asked)
    }

    private fun show(settings: AppSettings) {
        val fixture = SettingsScreenFixture(app, mockk(relaxed = true), settings)
        val viewModel = fixture.viewModel()
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides dialogs) {
                AlarmClockXtremeTheme {
                    val current by fixture.settings.collectAsStateWithLifecycle()
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        IntegrationsSection(SettingsUiState(settings = current), viewModel)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun tap(label: Int) {
        composeRule.onNodeWithText(app.getString(label)).performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    /** Android's dialogs, which someone leaves open here. */
    private val dialogs = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                @Suppress("UNCHECKED_CAST")
                asked += (input as Array<String>)
            }
        }
    }

    private companion object {
        const val AT_HOME = "https://192.168.1.40/hook"
    }
}
