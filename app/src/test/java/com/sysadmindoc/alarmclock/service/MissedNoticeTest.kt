package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.ui.navigation.resolveDeepLinkRoute
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Tapping the missed-alarm notice did nothing at all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class MissedNoticeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `one minute is one minute, not 1 minutes`() {
        assertEquals("Work at 7:00 AM was auto-silenced after 1 minute", postedText(minutes = 1L))
    }

    @Test
    fun `ten are ten minutes`() {
        assertEquals("Work at 7:00 AM was auto-silenced after 10 minutes", postedText(minutes = 10L))
    }

    @Test
    fun `the notice opens the page that says what happened`() {
        val opens = shadowOf(post(minutes = 10L).contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, opens.component?.className)
        assertEquals("alarm_help", resolveDeepLinkRoute(opens.data!!.pathSegments))
    }

    private fun postedText(minutes: Long): String =
        post(minutes).extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun post(minutes: Long): Notification {
        val preferences = mockk<PreferencesManager>(relaxed = true)
        every { preferences.getCachedSettings() } returns AppSettings()
        val service = Robolectric.buildService(AlarmService::class.java).get()
        service.preferencesManager = preferences
        AlarmService.createNotificationChannels(context)

        ReflectionHelpers.callInstanceMethod<Unit>(
            service,
            "showMissedNotification",
            ClassParameter.from(Alarm::class.java, Alarm(id = 9L, hour = 7, minute = 0, label = "Work")),
            ClassParameter.from(Long::class.javaPrimitiveType!!, minutes)
        )

        return shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
    }
}
