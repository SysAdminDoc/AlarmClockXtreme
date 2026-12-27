package com.sysadmindoc.alarmclock.service

import android.app.Application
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
    fun `the notice opens the page that says what happened`() {
        val preferences = mockk<PreferencesManager>(relaxed = true)
        every { preferences.getCachedSettings() } returns AppSettings()
        val service = Robolectric.buildService(AlarmService::class.java).get()
        service.preferencesManager = preferences
        AlarmService.createNotificationChannels(context)

        ReflectionHelpers.callInstanceMethod<Unit>(
            service,
            "showMissedNotification",
            ClassParameter.from(Alarm::class.java, Alarm(id = 9L, hour = 7, minute = 0)),
            ClassParameter.from(Long::class.javaPrimitiveType!!, 10L)
        )

        val notice = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
        val opens = shadowOf(notice.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, opens.component?.className)
        assertEquals("alarm_help", resolveDeepLinkRoute(opens.data!!.pathSegments))
    }
}
