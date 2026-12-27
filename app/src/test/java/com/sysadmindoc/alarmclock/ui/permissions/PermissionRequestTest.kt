package com.sysadmindoc.alarmclock.ui.permissions

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.READ_CALENDAR
import android.app.Application
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import com.sysadmindoc.alarmclock.ui.onboarding.OnboardingScreen
import com.sysadmindoc.alarmclock.ui.onboarding.OnboardingViewModel
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** After two refusals Android stops asking, and these buttons used to do nothing at all. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class PermissionRequestTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val phone = PhoneDialogs(app)
    private var answers = 0
    private var allowedInSettings = 0

    @Test
    fun `the third tap opens the app's settings`() {
        showAskButton(READ_CALENDAR)

        phone.next = Reply.REFUSE
        tap(ASK)
        tap(ASK)
        assertEquals(2, phone.dialogs)
        assertNull(openedPage())

        tap(ASK)
        assertEquals(2, phone.dialogs)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, openedPage())
        assertEquals(3, answers)
    }

    @Test
    fun `the first tap is enough once the app has been opened again`() {
        var visit by mutableStateOf(1)
        show { key(visit) { AskButton(READ_CALENDAR) } }
        phone.next = Reply.REFUSE
        tap(ASK)
        tap(ASK)
        visit = 2
        composeRule.waitForIdle()

        tap(ASK)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, openedPage())
    }

    @Test
    fun `closing the first dialog without an answer asks again`() {
        showAskButton(READ_CALENDAR)
        phone.next = Reply.CLOSE
        tap(ASK)
        assertNull(openedPage())

        phone.next = Reply.ALLOW
        tap(ASK)
        assertEquals(2, phone.dialogs)
        assertNull(openedPage())
    }

    @Test
    fun `coming back from settings reports whether it was allowed there`() {
        showAskButton(READ_CALENDAR)
        phone.next = Reply.REFUSE
        repeat(3) { tap(ASK) }

        leaveAndComeBack()
        assertEquals(0, allowedInSettings)

        tap(ASK)
        leaveAndComeBack { shadowOf(app).grantPermissions(READ_CALENDAR) }
        assertEquals(1, allowedInSettings)

        // Any later return to the app isn't an answer to that visit.
        leaveAndComeBack()
        assertEquals(1, allowedInSettings)
    }

    @Test
    fun `allowing one of two permissions doesn't open settings for the other`() {
        phone.refusals[READ_CALENDAR] = 2
        PermissionRefusals(app).note(READ_CALENDAR, refused = true)
        showAskButton(READ_CALENDAR, ACCESS_COARSE_LOCATION)

        phone.next = Reply.ALLOW
        tap(ASK)
        assertNull(openedPage())

        // The next tap has only the refused one left to ask about.
        tap(ASK)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, openedPage())
    }

    @Test
    fun `the approximate location is an answer, not a refusal`() {
        showAskButton(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        phone.next = Reply.ALLOW
        phone.refusals[ACCESS_FINE_LOCATION] = 2
        PermissionRefusals(app).note(ACCESS_FINE_LOCATION, refused = true)
        tap(ASK)
        assertNull(openedPage())
    }

    @Test
    fun `the shared button says where it leads after the second refusal`() {
        show { PermissionRequestButton(READ_CALENDAR, ASK, onResult = { answers++ }) }
        val settingsLabel = app.getString(R.string.permission_open_app_settings)

        phone.next = Reply.REFUSE
        tap(ASK)
        composeRule.onNodeWithText(ASK).assertIsDisplayed()
        tap(ASK)
        composeRule.onNodeWithText(settingsLabel).assertIsDisplayed()

        tap(settingsLabel)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, openedPage())

        leaveAndComeBack { shadowOf(app).grantPermissions(READ_CALENDAR) }
        assertEquals(4, answers)
        composeRule.onNodeWithText(ASK).assertIsDisplayed()
    }

    @Test
    fun `the welcome screen's main button opens the notification settings`() {
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        SchedulerHarness(app).let { harness ->
            every { harness.repository.observeAll() } returns MutableStateFlow(emptyList<Alarm>())
            every { harness.preferencesManager.settings } answers { flowOf(harness.settings) }
            val viewModel = OnboardingViewModel(
                app, harness.repository, harness.scheduler, harness.calculator, harness.preferencesManager
            )
            try {
                show { OnboardingScreen(onComplete = {}, openReadinessChecklist = true, viewModel = viewModel) }
                val enable = app.getString(R.string.onboarding_enable_alarm_alerts)
                phone.next = Reply.REFUSE
                tap(enable)
                tap(enable)
                assertNull(openedPage())

                tap(enable)
                assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, openedPage())
            } finally {
                harness.close()
            }
        }
    }

    private fun showAskButton(vararg permissions: String) = show { AskButton(*permissions) }

    @Composable
    private fun AskButton(vararg permissions: String) {
        val request = rememberPermissionRequest(
            *permissions,
            onAllowedInSettings = { allowedInSettings++ }
        ) { answers++ }
        Button(onClick = { request() }) { Text(ASK) }
    }

    private fun show(content: @Composable () -> Unit) {
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = phone
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                AlarmClockXtremeTheme { content() }
            }
        }
        composeRule.waitForIdle()
    }

    private fun tap(label: String) {
        composeRule.onNodeWithText(label).performClick()
        composeRule.waitForIdle()
    }

    private fun openedPage(): String? = shadowOf(app).nextStartedActivity?.action

    private fun leaveAndComeBack(whileAway: () -> Unit = {}) {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        whileAway()
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    private companion object {
        const val ASK = "Ask"
    }
}

private enum class Reply { ALLOW, REFUSE, CLOSE }

/** Android's side of a permission request: two refusals, then silence. */
private class PhoneDialogs(private val app: Application) : ActivityResultRegistry() {
    var next = Reply.CLOSE
    var dialogs = 0
    val refusals = mutableMapOf<String, Int>()

    override fun <I, O> onLaunch(
        requestCode: Int,
        contract: ActivityResultContract<I, O>,
        input: I,
        options: ActivityOptionsCompat?
    ) {
        val result: Any = if (input is Array<*>) {
            input.filterIsInstance<String>().associateWith(::ask)
        } else {
            ask(input as String)
        }
        @Suppress("UNCHECKED_CAST")
        dispatchResult(requestCode, result as O)
    }

    private fun ask(permission: String): Boolean {
        val refused = refusals[permission] ?: 0
        val allowed = ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
        if (allowed || refused >= 2) return allowed
        dialogs++
        when (next) {
            Reply.ALLOW -> shadowOf(app).grantPermissions(permission)
            Reply.REFUSE -> refusals[permission] = refused + 1
            Reply.CLOSE -> Unit
        }
        shadowOf(app.packageManager)
            .setShouldShowRequestPermissionRationale(permission, refusals[permission] == 1)
        return next == Reply.ALLOW
    }
}
