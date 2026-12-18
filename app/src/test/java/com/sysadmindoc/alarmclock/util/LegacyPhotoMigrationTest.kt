package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.local.AlarmDatabase
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reference photos saved before the photo_match folder sit in filesDir,
 * where Auto Backup never looks. The move copies them in and points the
 * alarm, the saved photo and the template at the copies.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class LegacyPhotoMigrationTest {

    private lateinit var context: Context
    private lateinit var database: AlarmDatabase
    private lateinit var preferences: PreferencesManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AlarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        preferences = PreferencesManager(context)
    }

    @After
    fun tearDown() {
        database.close()
        // Only the photos: the settings store lives under filesDir too.
        context.filesDir.listFiles().orEmpty()
            .filter { it.name.endsWith(".jpg") }
            .forEach { it.delete() }
        PhotoMatcher.photoDir(context).deleteRecursively()
    }

    @Test
    fun `old photos move into the folder and everything that names them follows`() = runTest {
        val alarmPhoto = legacy("photo_match_7.jpg", 1)
        val savedPhoto = legacy("photo_ref_desk.jpg", 2)
        val templatePhoto = legacy(PhotoMatcher.TEMPLATE_PHOTO_FILE, 3)
        val alarmBytes = alarmPhoto.readBytes()
        database.alarmDao().insert(Alarm(id = 7L, hour = 6, minute = 0, photoMatchUri = alarmPhoto.absolutePath))
        val keptElsewhere = "content://media/external/images/media/9"
        database.alarmDao().insert(Alarm(id = 8L, hour = 7, minute = 0, photoMatchUri = keptElsewhere))
        preferences.update {
            it.copy(
                savedChallengeReferences = SavedReferences.encode(
                    listOf(
                        SavedReference("a", SavedReferenceType.PHOTO.name, "Desk", savedPhoto.absolutePath),
                        SavedReference("b", SavedReferenceType.BARCODE.name, "Cereal", "012345")
                    )
                ),
                newAlarmTemplate = NewAlarmTemplate.encode(
                    Alarm(hour = 7, minute = 0, photoMatchUri = templatePhoto.absolutePath)
                )
            )
        }

        LegacyPhotoMigration.run(context, database.alarmDao(), preferences)

        val folder = PhotoMatcher.photoDir(context)
        val alarmCopy = File(folder, "photo_match_7.jpg")
        assertArrayEquals(alarmBytes, alarmCopy.readBytes())
        assertEquals(alarmCopy.absolutePath, database.alarmDao().getById(7L)?.photoMatchUri)
        assertEquals(keptElsewhere, database.alarmDao().getById(8L)?.photoMatchUri)
        val settings = preferences.getCurrentSettings()
        val saved = SavedReferences.decode(settings.savedChallengeReferences)
        assertEquals(File(folder, "photo_ref_desk.jpg").absolutePath, saved.first { it.id == "a" }.value)
        assertEquals("012345", saved.first { it.id == "b" }.value)
        assertEquals(
            File(folder, PhotoMatcher.TEMPLATE_PHOTO_FILE).absolutePath,
            NewAlarmTemplate.decode(settings.newAlarmTemplate)?.photoMatchUri
        )
        listOf(alarmPhoto, savedPhoto, templatePhoto).forEach { assertFalse(it.name, it.exists()) }
    }

    @Test
    fun `a different photo already in the folder under that name is left alone`() = runTest {
        val folder = PhotoMatcher.photoDir(context)
        val newer = File(folder, "photo_match_5.jpg").apply { writeBytes(byteArrayOf(9, 9, 9)) }
        val older = legacy("photo_match_5.jpg", 4)
        val olderBytes = older.readBytes()
        database.alarmDao().insert(Alarm(id = 5L, hour = 6, minute = 0, photoMatchUri = older.absolutePath))

        LegacyPhotoMigration.run(context, database.alarmDao(), preferences)

        assertArrayEquals(byteArrayOf(9, 9, 9), newer.readBytes())
        val copy = File(folder, "photo_match_5_1.jpg")
        assertArrayEquals(olderBytes, copy.readBytes())
        assertEquals(copy.absolutePath, database.alarmDao().getById(5L)?.photoMatchUri)
    }

    @Test
    fun `a run cut short before the old files went picks up where it stopped`() = runTest {
        val old = legacy("photo_match_3.jpg", 5)
        database.alarmDao().insert(Alarm(id = 3L, hour = 6, minute = 0, photoMatchUri = old.absolutePath))
        // The copy landed but nothing was rewritten or deleted yet.
        LegacyPhotoMigration.copyIntoFolder(context)

        LegacyPhotoMigration.run(context, database.alarmDao(), preferences)

        val folder = PhotoMatcher.photoDir(context)
        assertEquals(File(folder, "photo_match_3.jpg").absolutePath, database.alarmDao().getById(3L)?.photoMatchUri)
        assertFalse(File(folder, "photo_match_3_1.jpg").exists())
        assertFalse(old.exists())
    }

    private fun legacy(name: String, seed: Int): File =
        File(context.filesDir, name).apply { writeBytes(ByteArray(64) { (it * seed).toByte() }) }
}
