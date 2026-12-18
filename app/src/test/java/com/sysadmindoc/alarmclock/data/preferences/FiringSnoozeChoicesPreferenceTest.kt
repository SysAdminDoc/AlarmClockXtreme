package com.sysadmindoc.alarmclock.data.preferences

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The ringing screen's one-tap snooze lengths, as Settings stores them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class FiringSnoozeChoicesPreferenceTest {

    private val preferences = PreferencesManager(ApplicationProvider.getApplicationContext())

    @Test
    fun `a fresh install offers 5, 15, 30 and 60 minutes`() {
        assertEquals("5,15,30,60", AppSettings().firingSnoozeChoices)
    }

    @Test
    fun `picked lengths are saved sorted and without repeats`() = runBlocking {
        preferences.update { it.copy(firingSnoozeChoices = "90,30,30,abc,0") }

        assertEquals("30,90", preferences.getCurrentSettings().firingSnoozeChoices)
    }

    @Test
    fun `turning every length off stays off instead of coming back as the defaults`() = runBlocking {
        preferences.update { it.copy(firingSnoozeChoices = "") }

        assertEquals("", preferences.getCurrentSettings().firingSnoozeChoices)
    }

    @Test
    fun `the default snooze keeps lengths up to a day`() = runBlocking {
        preferences.update { it.copy(defaultSnoozeDuration = 1_440) }

        assertEquals(1_440, preferences.getCurrentSettings().defaultSnoozeDuration)
    }
}
