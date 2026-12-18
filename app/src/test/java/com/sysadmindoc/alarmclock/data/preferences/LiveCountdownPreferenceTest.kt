package com.sysadmindoc.alarmclock.data.preferences

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.backup.SettingsBackup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #83: how long before the alarm the next-alarm notification turns into a live countdown. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class LiveCountdownPreferenceTest {

    private val preferences = PreferencesManager(ApplicationProvider.getApplicationContext())

    @Test
    fun `a fresh install keeps the two hour countdown every earlier build had`() {
        assertEquals(120, AppSettings().liveCountdownMinutes)
    }

    @Test
    fun `a ten hour countdown and Off are both saved`() = runBlocking {
        preferences.update { it.copy(liveCountdownMinutes = 600) }
        assertEquals(600, preferences.getCurrentSettings().liveCountdownMinutes)

        preferences.update { it.copy(liveCountdownMinutes = 0) }
        assertEquals(0, preferences.getCurrentSettings().liveCountdownMinutes)
    }

    @Test
    fun `a value outside a day is clamped`() = runBlocking {
        preferences.update { it.copy(liveCountdownMinutes = 5_000) }
        assertEquals(1_440, preferences.getCurrentSettings().liveCountdownMinutes)

        preferences.update { it.copy(liveCountdownMinutes = -3) }
        assertEquals(0, preferences.getCurrentSettings().liveCountdownMinutes)
    }

    @Test
    fun `a backup from before the setting restores the two hour countdown`() {
        val olderBackup = SettingsBackup(
            is24HourFormat = false,
            defaultSnoozeDuration = 10,
            defaultGradualVolume = 30,
            usePhoneSpeakers = false,
            vacationModeEnabled = false,
            vacationStartMillis = 0L,
            vacationEndMillis = 0L,
            showWeatherOnDashboard = true,
            showCalendarOnDashboard = true
        )

        assertEquals(120, olderBackup.liveCountdownMinutes)
    }
}
