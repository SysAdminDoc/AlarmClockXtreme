package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.backup.BackupManager
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The region the holiday skip also looks at, from the settings field to a backup and back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HolidayRegionSettingTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `a region is stored without its country`() = runBlocking {
        val preferences = PreferencesManager(context)

        preferences.update { it.copy(holidayCountryCode = "us", holidayRegionCode = " us-nj ") }

        assertEquals("US", preferences.getCurrentSettings().holidayCountryCode)
        assertEquals("NJ", preferences.getCurrentSettings().holidayRegionCode)
    }

    @Test
    fun `another country drops the region, the same one keeps it`() {
        val settings = AppSettings(holidayCountryCode = "US", holidayRegionCode = "CA")

        assertEquals("CA", settings.withHolidayCountry("us ").holidayRegionCode)
        assertEquals("", settings.withHolidayCountry("ES").holidayRegionCode)
        assertEquals("ES", settings.withHolidayCountry("ES").holidayCountryCode)
    }

    @Test
    fun `a backup brings the region back`() = runBlocking {
        val repository = mockk<AlarmRepository>(relaxed = true)
        coEvery { repository.getAll() } returns emptyList()
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns
            AppSettings(holidayCountryCode = "US", holidayRegionCode = "NJ")
        var restored: AppSettings? = null
        coEvery { preferences.update(any()) } coAnswers {
            restored = firstArg<(AppSettings) -> AppSettings>()(AppSettings())
        }
        val backups = BackupManager(context, repository, preferences, mockk<AlarmScheduler>(relaxed = true))
        val file = File(context.cacheDir, "holiday-region.json").apply { writeText(backups.export()) }

        assertTrue(backups.importFromUri(Uri.fromFile(file)).isSuccess)

        assertEquals("NJ", restored?.holidayRegionCode)
    }
}
