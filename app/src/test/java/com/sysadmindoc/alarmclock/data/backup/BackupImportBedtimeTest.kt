package com.sysadmindoc.alarmclock.data.backup

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.receiver.BedtimeReceiver
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issue #71: restoring a backup brought bedtime back as on in the settings
 * while no reminder was armed, and the flag the reminder falls back on kept
 * whatever the phone had before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class BackupImportBedtimeTest {

    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private var stored = AppSettings()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } answers { stored }
        coEvery { preferencesManager.update(any()) } coAnswers {
            stored = firstArg<(AppSettings) -> AppSettings>()(stored)
        }
    }

    @After
    fun tearDown() {
        BedtimeReceiver.cancelScheduled(context)
    }

    private fun reminderTriggers(): List<Long> =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .filter { it.operation?.let { op -> shadowOf(op).savedIntent.action } == BedtimeReceiver.ACTION_BEDTIME_REMINDER }
            .map { it.triggerAtMs }

    private fun nextAt(time: LocalTime): Long {
        val now = ZonedDateTime.now()
        var next = now.with(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next.toInstant().toEpochMilli()
    }

    @Test
    fun `restoring a backup with bedtime on arms the reminder`() = runTest {
        val backup = BackupData(
            alarms = emptyList(),
            settings = SettingsBackup(
                is24HourFormat = false,
                defaultSnoozeDuration = 9,
                defaultGradualVolume = 30,
                usePhoneSpeakers = false,
                vacationModeEnabled = false,
                vacationStartMillis = 0L,
                vacationEndMillis = 0L,
                showWeatherOnDashboard = true,
                showCalendarOnDashboard = true,
                bedtimeEnabled = true,
                bedtimeHour = 22,
                bedtimeMinute = 30,
                bedtimeReminderMinutes = 30
            )
        )
        val file = File(context.cacheDir, "bedtime-restore.json").apply {
            writeText(Moshi.Builder().build().adapter(BackupData::class.java).toJson(backup))
        }
        val mirror = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        mirror.edit().putBoolean("bedtime_reschedule", false).commit()

        val result = BackupManager(context, repository, preferencesManager, scheduler)
            .importFromUri(Uri.fromFile(file))

        assertTrue(result.isSuccess)
        assertEquals(listOf(nextAt(LocalTime.of(22, 0))), reminderTriggers())
        assertTrue(mirror.getBoolean("bedtime_reschedule", false))
    }
}
