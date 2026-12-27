package com.sysadmindoc.alarmclock.data.backup

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import com.sysadmindoc.alarmclock.domain.VacationDates
import com.sysadmindoc.alarmclock.worker.LowBatteryFailsafeWorker
import io.mockk.coEvery
import io.mockk.verify
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Restored settings reach the alarms that were already on the phone, not only the ones in the file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class RestoreAppliesSettingsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var harness: SchedulerHarness
    private lateinit var backups: BackupManager

    @Before
    fun setUp() {
        harness = SchedulerHarness(context)
        coEvery { harness.preferencesManager.update(any()) } coAnswers {
            harness.settings = firstArg<(AppSettings) -> AppSettings>()(harness.settings)
        }
        backups = BackupManager(context, harness.repository, harness.preferencesManager, harness.scheduler)
    }

    @After
    fun tearDown() = harness.close()

    @Test
    fun `an alarm already here moves past a restored vacation`() {
        runBlocking {
            val today = LocalDate.now()
            val away = VacationDates.window(today, today.plusDays(2))
            val file = backupOf(
                AppSettings(
                    vacationModeEnabled = true,
                    vacationStartMillis = away.startMillis,
                    vacationEndMillis = away.endMillis
                )
            )
            harness.save(everyDayAtSeven)

            assertTrue(backups.importFromUri(file).isSuccess)

            assertEquals(today.plusDays(3).atTime(7, 0), harness.ring(everyDayAtSeven.id))
        }
    }

    @Test
    fun `the low battery check starts when the restored settings have it on`() {
        runBlocking {
            val file = backupOf(AppSettings(lowBatteryFailsafeEnabled = true))

            assertTrue(backups.importFromUri(file).isSuccess)

            verify {
                harness.workManager.enqueueUniquePeriodicWork(
                    LowBatteryFailsafeWorker.UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    any()
                )
            }
        }
    }

    @Test
    fun `a restore without settings leaves the alarms already here alone`() {
        runBlocking {
            val today = LocalDate.now()
            val away = VacationDates.window(today, today.plusDays(2))
            val file = backupOf(
                AppSettings(
                    vacationModeEnabled = true,
                    vacationStartMillis = away.startMillis,
                    vacationEndMillis = away.endMillis
                )
            )
            val before = harness.save(everyDayAtSeven).nextTriggerTime

            assertTrue(backups.importFromUri(file, BackupImportOptions(importSettings = false)).isSuccess)

            assertEquals(before, harness.rows.getValue(everyDayAtSeven.id).nextTriggerTime)
        }
    }

    /** A backup holding only [settings]. The phone is back on its own settings afterwards. */
    private suspend fun backupOf(settings: AppSettings): Uri {
        harness.settings = settings
        val file = File(context.cacheDir, "restore-settings.json").apply { writeText(backups.export()) }
        harness.settings = AppSettings()
        return Uri.fromFile(file)
    }

    private val everyDayAtSeven = Alarm(
        id = 71,
        hour = 7,
        minute = 0,
        repeatDays = DayOfWeek.entries.toSet(),
        isEnabled = true
    )
}
