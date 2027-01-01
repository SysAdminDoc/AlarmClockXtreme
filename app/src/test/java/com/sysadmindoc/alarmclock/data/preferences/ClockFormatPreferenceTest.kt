package com.sysadmindoc.alarmclock.data.preferences

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A fresh install starts on the phone's own clock, and the app's switch takes over from there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class ClockFormatPreferenceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun phoneClock(hours: String) {
        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, hours)
    }

    // The store outlives a test in the same JVM, so "nothing saved yet" has to be made true.
    @Before
    fun emptyTheStore() {
        @Suppress("UNCHECKED_CAST")
        val store = Class.forName("com.sysadmindoc.alarmclock.data.preferences.PreferencesManagerKt")
            .getDeclaredMethod("getDataStore", Context::class.java)
            .apply { isAccessible = true }
            .invoke(null, app) as DataStore<Preferences>
        runBlocking { store.edit { it.clear() } }
    }

    @Test
    fun `it follows the phone until something is saved, then keeps the app's own choice`() = runBlocking {
        phoneClock("24")
        val preferences = PreferencesManager(app)
        assertTrue(preferences.getCachedSettings().is24HourFormat)
        assertTrue(preferences.getCurrentSettings().is24HourFormat)

        preferences.update { it.copy(is24HourFormat = false) }
        assertFalse(preferences.getCurrentSettings().is24HourFormat)

        phoneClock("12")
        preferences.update { it.copy(is24HourFormat = true) }
        assertTrue(preferences.getCurrentSettings().is24HourFormat)
    }
}
