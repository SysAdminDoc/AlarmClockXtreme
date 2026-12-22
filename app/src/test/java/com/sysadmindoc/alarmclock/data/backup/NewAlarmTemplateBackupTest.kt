package com.sysadmindoc.alarmclock.data.backup

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NewAlarmTemplateBackupTest {
    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var backupManager: BackupManager
    private val backupAdapter = Moshi.Builder().build().adapter(BackupData::class.java)

    private val template = Alarm(
        label = "Work",
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
        ringtoneUri = "content://media/external/audio/media/7",
        volume = 70,
        challengeType = "PHOTO_MATCH",
        photoMatchUri = "/data/user/0/com.sysadmindoc.alarmclock/files/photo_template.jpg",
        nfcTagId = "04a1\tKitchen\n04b2",
        guardianEnabled = true,
        guardianPhone = "+15555550100"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = mockk(relaxed = true)
        preferencesManager = mockk(relaxed = true)
        backupManager = BackupManager(
            context = context,
            repository = repository,
            preferencesManager = preferencesManager,
            scheduler = mockk<AlarmScheduler>(relaxed = true)
        )
        coEvery { repository.getAll() } returns emptyList()
    }

    @Test
    fun `an export carries the template for new alarms`() = runTest {
        coEvery { preferencesManager.getCurrentSettings() } returns
            AppSettings(newAlarmTemplate = NewAlarmTemplate.encode(template))

        val backup = requireNotNull(backupAdapter.fromJson(backupManager.export()))

        assertEquals(BackupManager.MAX_SUPPORTED_BACKUP_VERSION, backup.version)
        val exported = requireNotNull(backup.settings?.newAlarmTemplate)
        assertEquals("Work", exported.label)
        assertEquals(listOf("MONDAY", "TUESDAY"), exported.repeatDays)
        assertEquals("04a1\tKitchen\n04b2", exported.nfcTagId)
        assertTrue(backupManager.inspectExportWarning().categories.contains("NFC or barcode challenge values"))
    }

    @Test
    fun `an import restores the template the way it restores an alarm`() = runTest {
        var restored: AppSettings? = null
        coEvery { preferencesManager.update(any()) } coAnswers {
            restored = firstArg<(AppSettings) -> AppSettings>()(AppSettings())
        }

        val result = backupManager.importFromUri(backupFileWith(template))

        assertTrue(result.isSuccess)
        val imported = requireNotNull(NewAlarmTemplate.decode(restored!!.newAlarmTemplate))
        assertEquals("Work", imported.label)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), imported.repeatDays)
        assertEquals("content://media/external/audio/media/7", imported.ringtoneUri)
        assertEquals("04a1\tKitchen\n04b2", imported.nfcTagId)
        // A file path from another install can't be opened here.
        assertEquals("", imported.photoMatchUri)
        // Contacts come back only when the user opts in, same as on alarms.
        assertFalse(imported.guardianEnabled)
        assertEquals("", imported.guardianPhone)
    }

    @Test
    fun `the import preview names the template guardian contact`() = runTest {
        val preview = backupManager.inspectImportFromUri(backupFileWith(template)).getOrThrow()

        assertTrue(preview.riskyImportValues.any { it.contains("+15555550100") })
    }

    private fun backupFileWith(template: Alarm): Uri {
        val json = backupAdapter.toJson(
            BackupData(
                alarms = emptyList(),
                settings = SettingsBackup(
                    is24HourFormat = false,
                    defaultSnoozeDuration = 10,
                    defaultGradualVolume = 60,
                    usePhoneSpeakers = false,
                    showOnLockScreen = true,
                    vacationModeEnabled = false,
                    vacationStartMillis = 0,
                    vacationEndMillis = 0,
                    showWeatherOnDashboard = true,
                    showCalendarOnDashboard = true,
                    newAlarmTemplate = NewAlarmTemplate.fromAlarm(template).toAlarmBackup()
                )
            )
        )
        val file = File(context.cacheDir, "template-backup-test.json").apply { writeText(json) }
        return Uri.fromFile(file)
    }
}
