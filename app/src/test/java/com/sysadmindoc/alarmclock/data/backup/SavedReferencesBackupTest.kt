package com.sysadmindoc.alarmclock.data.backup

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SavedReferencesBackupTest {
    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var backupManager: BackupManager
    private val backupAdapter = Moshi.Builder().build().adapter(BackupData::class.java)

    private val saved = listOf(
        SavedReference(id = "1", type = "NFC", name = "Kitchen", value = "04a23b"),
        SavedReference(id = "2", type = "BARCODE", name = "Coffee", value = "5901234123457"),
        SavedReference(id = "3", type = "WIFI", name = "Home", value = "HomeNet"),
        SavedReference(id = "4", type = "PHOTO", name = "Desk", value = "/data/user/0/com.sysadmindoc.alarmclock/files/photo_ref_4.jpg"),
        SavedReference(id = "5", type = "PHOTO", name = "Shared", value = "content://media/external/images/media/12")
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
    fun `an export carries the saved tags and codes`() = runTest {
        coEvery { preferencesManager.getCurrentSettings() } returns
            AppSettings(savedChallengeReferences = SavedReferences.encode(saved))

        val backup = requireNotNull(backupAdapter.fromJson(backupManager.export()))

        assertEquals(saved, backup.settings!!.savedChallengeReferences)
        val warnings = backupManager.inspectExportWarning().categories
        assertTrue(warnings.contains("NFC or barcode challenge values"))
        assertTrue(warnings.contains("Wi-Fi, location, or guardian contact details"))
    }

    @Test
    fun `an import restores them, except photos this phone can't open`() = runTest {
        var restored: AppSettings? = null
        coEvery { preferencesManager.update(any()) } coAnswers {
            restored = firstArg<(AppSettings) -> AppSettings>()(AppSettings())
        }

        val result = backupManager.importFromUri(backupFileWith(saved))

        assertTrue(result.isSuccess)
        val imported = SavedReferences.decode(restored!!.savedChallengeReferences)
        assertEquals(listOf("1", "2", "3", "5"), imported.map { it.id })
        assertEquals(saved.filterNot { it.id == "4" }, imported)
    }

    @Test
    fun `an older backup without the list imports as an empty list`() = runTest {
        var restored: AppSettings? = null
        coEvery { preferencesManager.update(any()) } coAnswers {
            restored = firstArg<(AppSettings) -> AppSettings>()(AppSettings())
        }

        backupManager.importFromUri(backupFileWith(emptyList()))

        assertTrue(SavedReferences.decode(restored!!.savedChallengeReferences).isEmpty())
    }

    private fun backupFileWith(references: List<SavedReference>): Uri {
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
                    savedChallengeReferences = references
                )
            )
        )
        val file = File(context.cacheDir, "saved-references-backup-test.json").apply { writeText(json) }
        return Uri.fromFile(file)
    }
}
