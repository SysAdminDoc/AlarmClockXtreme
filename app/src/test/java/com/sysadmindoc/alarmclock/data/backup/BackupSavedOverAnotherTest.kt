package com.sysadmindoc.alarmclock.data.backup

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.ui.settings.backupFileName
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Saving over a longer backup left the end of the old one behind, and import
 * then refused the file. The app had already said it was saved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackupSavedOverAnotherTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file = File(context.cacheDir, "backup.json")
    private val uri = Uri.parse("content://$AUTHORITY/backup.json")
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val preferences = mockk<PreferencesManager>(relaxed = true)
    private val backups = BackupManager(context, repository, preferences, mockk(relaxed = true))

    @Before
    fun setUp() {
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        Robolectric.setupContentProvider(Storage::class.java, AUTHORITY)
        Storage.file = file
        Storage.knowsTruncate = true
        Storage.staleReads = 0
        Storage.breaksOff = false
        file.writeText("")
    }

    @Test
    fun `a short backup saved over a long one can be imported`() = runTest {
        alarms(40)
        assertEquals(40, backups.exportToUri(uri).getOrThrow())
        val long = file.length()

        alarms(1)
        assertEquals(1, backups.exportToUri(uri).getOrThrow())

        assertTrue(file.length() < long)
        assertEquals(1, backups.inspectImportFromUri(uri).getOrThrow().alarmCount)
    }

    @Test
    fun `an encrypted one too`() = runTest {
        alarms(40)
        backups.exportEncryptedToUri(uri, "passphrase").getOrThrow()

        alarms(1)
        assertEquals(1, backups.exportEncryptedToUri(uri, "passphrase").getOrThrow())

        assertEquals(1, backups.inspectEncryptedImportFromUri(uri, "passphrase").getOrThrow().alarmCount)
    }

    @Test
    fun `a storage app that keeps the old end is caught, not called a success`() = runTest {
        Storage.knowsTruncate = false
        alarms(40)
        assertEquals(40, backups.exportToUri(uri).getOrThrow())

        alarms(1)
        assertTrue(backups.exportToUri(uri).isFailure)
    }

    @Test
    fun `a cloud folder that needs a moment still counts as saved`() = runTest {
        Storage.staleReads = 3
        alarms(2)

        assertEquals(2, backups.exportToUri(uri).getOrThrow())
    }

    @Test
    fun `a backup that can't be put together leaves the old file alone`() = runTest {
        file.writeText("the old backup")
        coEvery { repository.getAll() } throws IllegalStateException("database is gone")

        assertTrue(backups.exportToUri(uri).isFailure)
        assertTrue(backups.exportEncryptedToUri(uri, "passphrase").isFailure)

        assertEquals("the old backup", file.readText())
    }

    @Test
    fun `a write that breaks off puts the old file back`() = runTest {
        file.writeText("the old backup")
        Storage.breaksOff = true
        alarms(2)

        assertTrue(backups.exportToUri(uri).isFailure)

        assertEquals("the old backup", file.readText())
    }

    @Test
    fun `the suggested name carries the date`() {
        val day = LocalDate.of(2026, 12, 23)

        assertEquals("alarmclock_backup_2026-12-23.json", backupFileName(encrypted = false, today = day))
        assertEquals("alarmclock_backup_encrypted_2026-12-23.json", backupFileName(encrypted = true, today = day))
    }

    private fun alarms(count: Int) {
        coEvery { repository.getAll() } returns
            (1..count).map { Alarm(id = it.toLong(), hour = 7, minute = 0, label = "Alarm $it") }
    }

    /** A storage app. Like Android's own, a plain "w" keeps what the new text doesn't cover. */
    class Storage : ContentProvider() {
        companion object {
            lateinit var file: File
            var knowsTruncate = true
            var breaksOff = false

            /** How many reads after a write still show an empty file. */
            var staleReads = 0
            private var staleLeft = 0
        }

        override fun onCreate() = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode == "r") {
                if (staleLeft > 0) {
                    staleLeft--
                    val empty = File(file.parentFile, "empty").apply { writeText("") }
                    return ParcelFileDescriptor.open(empty, ParcelFileDescriptor.MODE_READ_ONLY)
                }
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            if (mode == "wt" && !knowsTruncate) throw FileNotFoundException("Unsupported mode: $mode")
            if (breaksOff) {
                // Emptied, then the connection drops: a descriptor that can't be written.
                breaksOff = false
                file.writeText("")
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            staleLeft = staleReads
            val keep = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE
            return ParcelFileDescriptor.open(
                file,
                if (mode == "wt") keep or ParcelFileDescriptor.MODE_TRUNCATE else keep
            )
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor? = null

        override fun getType(uri: Uri): String = "application/json"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private companion object {
        const val AUTHORITY = "com.sysadmindoc.alarmclock.test.storage"
    }
}
