package com.sysadmindoc.alarmclock.ui.onboarding

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.domain.FirstAlarm
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.verify
import java.time.DayOfWeek
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager

/** A first launch armed a weekday 6:00 AM alarm and never said so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class FirstAlarmInstallTest {

    @Test
    fun `a new install has the alarm switched off`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repository = EntryPointAccessors
            .fromApplication(app, AlarmClockApp.AppEntryPoint::class.java)
            .alarmRepository()
        waitFor("the first-launch alarm") { FirstAlarm.isSeeded(app) }

        val read = CoroutineScope(Dispatchers.IO).async { repository.getAll() }
        waitFor("the database") { read.isCompleted }
        val alarm = runBlocking { read.await() }.single()

        assertEquals(6 to 0, alarm.hour to alarm.minute)
        assertFalse(alarm.isEnabled)
        assertEquals(0L, alarm.nextTriggerTime)
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!done()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            Thread.sleep(10)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h480dp")
class FirstAlarmOfferTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = MutableStateFlow(emptyList<Alarm>())
    private lateinit var phone: SchedulerHarness

    @Before
    fun setUp() {
        // As on a new install: exact alarms are allowed, alerts wait for permission.
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        phone = SchedulerHarness(context)
        coEvery { phone.repository.save(any()) } answers {
            firstArg<Alarm>().copy(id = 1L).also { phone.rows[1L] = it; publish() }.id
        }
        coEvery { phone.repository.setEnabled(any(), any(), any()) } answers {
            phone.rows.computeIfPresent(firstArg()) { _, row ->
                row.copy(isEnabled = secondArg(), nextTriggerTime = thirdArg())
            }
            publish()
        }
        every { phone.repository.observeAll() } returns alarms
        every { phone.preferencesManager.settings } answers { flowOf(phone.settings) }
    }

    @After
    fun tearDown() {
        phone.close()
        context.getSharedPreferences(FirstAlarm.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `the last step names its time and turns it on and off`() {
        seed()
        show(offer = true)

        alarmRow().performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        assertFalse(phone.rows.getValue(1L).isEnabled)

        alarmRow().performClick()
        composeRule.waitUntil(5_000L) { phone.rows.getValue(1L).isEnabled }
        composeRule.waitForIdle()
        val ring = phone.ring(1L)
        assertEquals(6, ring.hour)
        assertFalse(ring.dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))
        assertTrue(phone.scheduler.isArmed(1L))

        alarmRow().performClick()
        composeRule.waitUntil(5_000L) { !phone.rows.getValue(1L).isEnabled }
        composeRule.waitForIdle()
        assertFalse(phone.scheduler.isArmed(1L))
    }

    @Test
    fun `a small screen keeps the button that ends setup in view`() {
        seed()
        show(offer = true)

        composeRule.onNodeWithText(context.getString(R.string.onboarding_skip_permissions)).assertIsDisplayed()
        alarmRow().performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the last step offers update checks, off until turned on`() {
        val settings = MutableStateFlow(AppSettings())
        every { phone.preferencesManager.settings } returns settings
        coEvery { phone.preferencesManager.update(any()) } answers {
            settings.value = firstArg<(AppSettings) -> AppSettings>().invoke(settings.value)
        }
        show(offer = true)

        val row = composeRule.onNodeWithText(context.getString(R.string.settings_update_check))
        row.performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        assertFalse(settings.value.updateCheckEnabled)

        row.performClick()
        composeRule.waitUntil(5_000L) { settings.value.updateCheckEnabled }
        composeRule.waitForIdle()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        verify(timeout = 5_000L) { phone.workManager.enqueueUniquePeriodicWork("update_check", any(), any()) }

        row.performClick()
        composeRule.waitUntil(5_000L) { !settings.value.updateCheckEnabled }
        verify(timeout = 5_000L) { phone.workManager.cancelUniqueWork("update_check") }
    }

    @Test
    fun `an install from before this is offered nothing`() {
        phone.rows[1L] = Alarm(id = 1L, hour = 6, minute = 0)
        publish()

        show(offer = true)

        alarmRow().assertDoesNotExist()
    }

    @Test
    fun `the checklist opened later doesn't offer it`() {
        seed()

        show(offer = false)

        alarmRow().assertDoesNotExist()
    }

    private fun publish() {
        alarms.value = phone.rows.values.toList()
    }

    private fun seed() = runBlocking { FirstAlarm.seed(context, phone.repository, "Wake Up") }

    private fun alarmRow() =
        composeRule.onNodeWithText(context.getString(R.string.onboarding_first_alarm, "6:00 AM"))

    private fun show(offer: Boolean) {
        val viewModel = OnboardingViewModel(
            context, phone.repository, phone.scheduler, phone.calculator, phone.preferencesManager
        )
        composeRule.setContent {
            AlarmClockXtremeTheme {
                OnboardingScreen(
                    onComplete = {},
                    openReadinessChecklist = true,
                    offerFirstAlarm = offer,
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()
    }
}
