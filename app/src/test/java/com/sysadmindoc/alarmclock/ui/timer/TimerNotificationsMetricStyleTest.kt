package com.sysadmindoc.alarmclock.ui.timer

import android.app.Application
import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TimerNotificationsMetricStyleTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `metric semantic style switches to caution within final minute`() {
        assertEquals(Notification.SEMANTIC_STYLE_INFO, TimerNotifications.metricSemanticStyle(120_000L))
        assertEquals(Notification.SEMANTIC_STYLE_CAUTION, TimerNotifications.metricSemanticStyle(60_000L))
        assertEquals(Notification.SEMANTIC_STYLE_CAUTION, TimerNotifications.metricSemanticStyle(10_000L))
    }

    @Test
    fun `compat running notification sets countdown chronometer and hides private label`() {
        val timer = PersistedTimerRecord(
            id = 4,
            label = "Pasta",
            totalSeconds = 600,
            remainingMillis = 300_000L,
            state = TimerState.RUNNING,
            endElapsedRealtime = 400_000L
        )

        val notification = TimerNotifications.buildRunningNotification(
            context = context,
            timer = timer,
            hidePublicLabel = true,
            nowElapsedRealtime = 100_000L,
            nowWallClockMillis = 1_700_000_000_000L
        )

        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        assertEquals("Pasta", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Timer", notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
    }
}
