package com.sysadmindoc.alarmclock.widget

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import dagger.hilt.android.EntryPointAccessors
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The widgets have no timer of their own, so the running app has to tell them about a new setting. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class WorldClockWidgetSettingTest {
    @After
    fun tearDown() = unmockkObject(WidgetUpdater)

    @Test
    fun `changing the 12 or 24-hour setting refreshes both widgets`() {
        val refreshed = CountDownLatch(2)
        mockkObject(WidgetUpdater)
        // Both are asked in the same step, next alarm first.
        every { WidgetUpdater.requestUpdate(any()) } answers { if (refreshed.count == 2L) refreshed.countDown() }
        every { WidgetUpdater.requestWorldClockUpdate(any()) } answers { if (refreshed.count == 1L) refreshed.countDown() }
        val preferences = EntryPointAccessors.fromApplication(
            ApplicationProvider.getApplicationContext<Application>(),
            AlarmClockApp.AppEntryPoint::class.java
        ).preferencesManager()

        // The app starts watching on its own thread, so a change can come before it looks.
        repeat(20) { change ->
            if (refreshed.count == 0L) return@repeat
            runBlocking { preferences.update { it.copy(is24HourFormat = change % 2 == 0) } }
            refreshed.await(500, TimeUnit.MILLISECONDS)
        }
        assertTrue(refreshed.count == 0L)
    }
}
