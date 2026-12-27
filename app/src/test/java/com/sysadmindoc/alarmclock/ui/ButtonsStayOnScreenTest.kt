package com.sysadmindoc.alarmclock.ui

import android.app.Application
import android.app.NotificationManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import com.sysadmindoc.alarmclock.ui.alarmfiring.WakeConfirmScreen
import com.sysadmindoc.alarmclock.ui.onboarding.OnboardingScreen
import com.sysadmindoc.alarmclock.ui.onboarding.OnboardingViewModel
import com.sysadmindoc.alarmclock.ui.onboarding.TestAlarmContent
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.ui.timer.TimerAlert
import com.sysadmindoc.alarmclock.ui.timer.TimerFinishedScreen
import io.mockk.every
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Large text, a cover screen or landscape used to push these buttons off the screen. */
abstract class ButtonsStayOnScreen {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private var phone: SchedulerHarness? = null

    @After
    fun tearDown() {
        phone?.close()
    }

    @Test
    fun `the wake check keeps both answers`() {
        show {
            WakeConfirmScreen(
                countdownSeconds = 60,
                endsAt = SystemClock.elapsedRealtime() + 60_000L,
                remainingRefires = 2,
                onConfirmAwake = {},
                onKeepChecking = {}
            )
        }
        assertReachable(R.string.wake_confirm_yes)
        assertReachable(R.string.wake_confirm_not_yet)
    }

    @Test
    fun `a finished timer keeps Stop and both Restarts`() {
        val long = "Slow-roasted tomatoes for the neighbors"
        show {
            TimerFinishedScreen(
                alerts = listOf(TimerAlert(1, long), TimerAlert(2, "Rice")),
                onStop = {},
                onRestart = {}
            )
        }
        assertReachable(R.string.notif_timer_stop_action)
        assertReachable(R.string.notif_timer_restart_labeled, long)
        assertReachable(R.string.notif_timer_restart_labeled, "Rice")
    }

    @Test
    fun `the first welcome page keeps Continue and Set up later`() {
        showWelcome(lastPage = false)
        assertReachable(R.string.whats_new_continue)
        assertReachable(R.string.onboarding_set_up_later)
    }

    @Test
    fun `the last welcome page keeps both of its buttons`() {
        // As on a new install, where alerts wait for permission.
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        showWelcome(lastPage = true)
        assertReachable(R.string.onboarding_enable_alarm_alerts)
        assertReachable(R.string.onboarding_skip_permissions)
    }

    @Test
    fun `the test alarm keeps its Dismiss button`() {
        show { TestAlarmContent(onDismiss = {}) }
        assertReachable(R.string.test_alarm_dismiss_test_alarm)
    }

    private fun showWelcome(lastPage: Boolean) {
        val phone = SchedulerHarness(context).also { this.phone = it }
        every { phone.repository.observeAll() } returns MutableStateFlow(emptyList<Alarm>())
        every { phone.preferencesManager.settings } answers { flowOf(phone.settings) }
        val viewModel = OnboardingViewModel(
            context, phone.repository, phone.scheduler, phone.calculator, phone.preferencesManager
        )
        show {
            OnboardingScreen(onComplete = {}, openReadinessChecklist = lastPage, viewModel = viewModel)
        }
    }

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent { AlarmClockXtremeTheme { content() } }
        composeRule.waitForIdle()
    }

    private fun assertReachable(label: Int, vararg args: Any) {
        val text = context.getString(label, *args)
        val screen = composeRule.onRoot().fetchSemanticsNode().size
        val button = composeRule.onNodeWithText(text).fetchSemanticsNode()
        val (left, top) = button.positionInRoot
        val right = left + button.size.width
        val bottom = top + button.size.height
        assertTrue(
            "\"$text\" spans $left..$right by $top..$bottom px on a $screen screen",
            left >= 0f && top >= 0f && right <= screen.width && bottom <= screen.height
        )
        val height = button.size.height / context.resources.displayMetrics.density
        assertTrue("\"$text\" is $height dp tall", height >= 56f)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h360dp", fontScale = 2.0f)
class ButtonsStayOnScreenTest : ButtonsStayOnScreen()

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w360dp-h360dp", fontScale = 2.0f)
class ButtonsStayOnScreenInJapaneseTest : ButtonsStayOnScreen()
