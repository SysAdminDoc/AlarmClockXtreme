package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.worker.WakeConfirmWorker
import dagger.hilt.android.EntryPointAccessors
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The wake check used to stay up, and keep the screen on, after its minute was over. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class WakeConfirmScreenEndsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val incidents = mockk<AlarmIncidentRepository>(relaxed = true)

    @Before
    fun setUp() {
        app.getSharedPreferences("wake_confirm", Context.MODE_PRIVATE).edit().clear().commit()
        val entryPoint = mockk<AlarmClockApp.AppEntryPoint>(relaxed = true)
        every { entryPoint.alarmIncidentRepository() } returns incidents
        mockkStatic(EntryPointAccessors::class)
        every {
            EntryPointAccessors.fromApplication(any(), AlarmClockApp.AppEntryPoint::class.java)
        } returns entryPoint
    }

    @After
    fun tearDown() = unmockkStatic(EntryPointAccessors::class)

    @Test
    fun `the screen closes itself once its time is up`() {
        val screen = open(prompt(secondsLeft = 60))
        pass(58)
        assertFalse(screen.get().isFinishing)

        pass(8)
        assertTrue(screen.get().isFinishing)
    }

    @Test
    fun `the next ring's screen covering it closes it, and turning the screen off before that doesn't`() {
        val early = open(prompt(secondsLeft = 60))
        pass(10)
        early.pause().stop()
        assertFalse(early.get().isFinishing)

        val late = open(prompt(secondsLeft = 60, refireCount = 1))
        pass(61)
        assertFalse(late.get().isFinishing)
        late.pause().stop()
        assertTrue(late.get().isFinishing)
    }

    @Test
    fun `a screen that comes back long after its time is up closes`() {
        val screen = open(prompt(secondsLeft = -30))
        assertTrue(screen.get().isFinishing)
    }

    @Test
    fun `a newer prompt gets its whole minute`() {
        val screen = open(prompt(secondsLeft = 60))
        pass(50)
        screen.newIntent(prompt(secondsLeft = 60, refireCount = 1))

        pass(40)
        assertFalse(screen.get().isFinishing)
        pass(30)
        assertTrue(screen.get().isFinishing)
    }

    @Test
    fun `a prompt opened twice is logged once and the next one is logged again`() {
        val first = prompt(secondsLeft = 60)
        open(Intent(first)).pause().stop().destroy()
        open(Intent(first))
        verifyOpened(times = 1)

        open(prompt(secondsLeft = 60, refireCount = 1))
        verifyOpened(times = 2)
    }

    @Test
    fun `the last check doesn't say the alarm will ring again`() {
        show(remainingRefires = 0)
        composeRule.onNodeWithText(ringsAgain(WakeConfirmWorker.MAX_REFIRES)).assertDoesNotExist()
        composeRule.onNodeWithText(app.getString(R.string.wake_confirm_final_label)).assertExists()
    }

    @Test
    fun `an earlier check counts the rings that are left`() {
        show(remainingRefires = 2)
        composeRule.onNodeWithText(ringsAgain(2)).assertExists()
    }

    private fun show(remainingRefires: Int) = composeRule.setContent {
        AlarmClockXtremeTheme {
            WakeConfirmScreen(
                countdownSeconds = 60,
                endsAt = SystemClock.elapsedRealtime() + 60_000L,
                remainingRefires = remainingRefires,
                onConfirmAwake = {},
                onKeepChecking = {}
            )
        }
    }

    private fun ringsAgain(times: Int) =
        app.resources.getQuantityString(R.plurals.wake_confirm_keep_protection, times, times)

    private fun open(prompt: Intent): ActivityController<WakeConfirmActivity> =
        Robolectric.buildActivity(WakeConfirmActivity::class.java, prompt).setup()

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(seconds, SECONDS)

    private fun verifyOpened(times: Int) = verify(exactly = times) {
        incidents.recordAsync(
            alarmId = 7L,
            fireId = any(),
            scheduledAt = any(),
            eventAt = any(),
            type = any(),
            status = any(),
            reasonCode = "WAKE_CONFIRM_ACTIVITY_OPENED",
            source = any(),
            algorithmVersion = any()
        )
    }

    private fun prompt(secondsLeft: Int, refireCount: Int = 0) = Intent(app, WakeConfirmActivity::class.java)
        .putExtra(WakeConfirmActivity.EXTRA_ALARM_ID, 7L)
        .putExtra(WakeConfirmActivity.EXTRA_ALARM_FIRE_ID, "7:1000")
        .putExtra(WakeConfirmActivity.EXTRA_SCHEDULED_AT, 1_000L)
        .putExtra(WakeConfirmActivity.EXTRA_DEADLINE_MILLIS, System.currentTimeMillis() + secondsLeft * 1_000L)
        .putExtra(WakeConfirmActivity.EXTRA_REFIRE_COUNT, refireCount)
}
