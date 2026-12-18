package com.sysadmindoc.alarmclock.ui.timer

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The screen a finished timer opens over the lock screen. Before it, the
 * full-screen intent opened MainActivity, which can't show over the lock, so a
 * locked phone woke to its lock screen with the app behind it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class TimerFinishedActivityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var service: ServiceController<TimerAlarmService>

    @Before
    fun setUp() {
        context.getSharedPreferences("timer_state", Context.MODE_PRIVATE).edit().clear().commit()
        service = Robolectric.buildService(TimerAlarmService::class.java).create()
    }

    @After
    fun tearDown() {
        service.destroy()
        TimerStore(context).replace(emptyList())
    }

    @Test
    fun `two finished timers show a count, Stop and a Restart for each`() {
        var stops = 0
        val restarts = mutableListOf<Int>()
        composeRule.setContent {
            AlarmClockXtremeTheme {
                TimerFinishedScreen(
                    alerts = listOf(TimerAlert(1, "Tea"), TimerAlert(2, "Rice")),
                    onStop = { stops++ },
                    onRestart = { restarts += it }
                )
            }
        }

        composeRule.onNodeWithText("Timer finished").assertIsDisplayed()
        composeRule.onNodeWithText("2 timers finished").assertIsDisplayed()
        composeRule.onNodeWithText("Restart Tea").assertIsDisplayed()
        composeRule.onNodeWithText("Restart Rice").performClick()
        composeRule.onNodeWithText("Stop").performClick()

        assertEquals(listOf(2), restarts)
        assertEquals(1, stops)
    }

    @Test
    fun `a lone timer shows its label and a plain Restart`() {
        val restarts = mutableListOf<Int>()
        composeRule.setContent {
            AlarmClockXtremeTheme {
                TimerFinishedScreen(
                    alerts = listOf(TimerAlert(5, "Tea")),
                    onStop = {},
                    onRestart = { restarts += it }
                )
            }
        }

        composeRule.onNodeWithText("Tea").assertIsDisplayed()
        composeRule.onNodeWithText("Restart").performClick()

        assertEquals(listOf(5), restarts)
    }

    @Test
    fun `it shows over the lock screen and closes once nothing rings`() {
        service.get().onStartCommand(fireIntent(1, "Tea"), 0, 1)
        val activity = Robolectric.buildActivity(TimerFinishedActivity::class.java).setup().get()
        idle()

        assertFalse(activity.isFinishing)
        assertTrue(shadowOf(activity).showWhenLocked)
        assertTrue(shadowOf(activity).turnScreenOn)
        assertTrue(
            activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        )

        // Stopped from the notification: the screen follows.
        service.get().onStartCommand(
            Intent(context, TimerAlarmService::class.java).setAction(TimerAlarmService.ACTION_DISMISS_ALL),
            0,
            2
        )
        idle()

        assertTrue(activity.isFinishing)
    }

    @Test
    fun `opened with nothing ringing it closes at once`() {
        val activity = Robolectric.buildActivity(TimerFinishedActivity::class.java).setup().get()
        idle()

        assertTrue(activity.isFinishing)
    }

    @Test
    fun `Stop asks the service to stop everything and closes, Restart leaves it open`() {
        service.get().onStartCommand(fireIntent(1, "Tea"), 0, 1)
        service.get().onStartCommand(fireIntent(2, "Rice"), 0, 2)
        val activity = Robolectric.buildActivity(TimerFinishedActivity::class.java).setup().get()
        idle()

        activity.restart(2)
        val restart = shadowOf(activity).nextStartedService
        assertEquals(TimerAlarmService.ACTION_RESTART, restart.action)
        assertEquals(2, restart.getIntExtra(TimerAlarmService.EXTRA_TIMER_ID, -1))
        assertFalse(activity.isFinishing)

        activity.stopAll()
        assertEquals(TimerAlarmService.ACTION_DISMISS_ALL, shadowOf(activity).nextStartedService.action)
        assertTrue(activity.isFinishing)
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    private fun fireIntent(id: Int, label: String): Intent =
        Intent(context, TimerAlarmService::class.java)
            .setAction(TimerAlarmService.ACTION_FIRED)
            .putExtra(TimerAlarmService.EXTRA_TIMER_ID, id)
            .putExtra(TimerAlarmService.EXTRA_LABEL, label)
}
