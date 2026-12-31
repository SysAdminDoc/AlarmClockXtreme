package com.sysadmindoc.alarmclock.data.local

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.nio.file.Paths

/**
 * JVM runs of the newest migration steps. The instrumented AlarmDatabaseMigrationTest
 * covers every step on a device; these build a real old file from the committed
 * schema JSON, let Room migrate and validate it, and read the new columns back,
 * so the newest steps are checked on every unit test run too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmDatabaseMigrationJvmTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-jvm.db"

    @Before
    @After
    fun deleteDatabase() {
        context.deleteDatabase(name)
    }

    @Test
    fun aVersion25AlarmOpensWithMonthlyAndOpenLinkOff() {
        createWithOneAlarm(version = 25)

        openMigrated { db ->
            db.query(
                "SELECT hour, label, monthlyDay, monthlyNoticeDays, monthlyHeadsUpDays, barcodeOpenLink FROM alarms"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals(6, cursor.getInt(0))
                assertEquals("Migration alarm", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
                assertEquals(0, cursor.getInt(3))
                assertEquals(0, cursor.getInt(4))
                assertEquals(0, cursor.getInt(5))
            }
        }
    }

    // #80: an alarm saved before the challenge sizes existed keeps the sizes
    // those challenges always had.
    @Test
    fun aVersion26AlarmOpensWithTheOriginalChallengeSizes() {
        createWithOneAlarm(version = 26)

        openMigrated { db ->
            db.query(
                "SELECT label, memoryGridSize, memoryPatternLength, simonSequenceLength, emojiPairs FROM alarms"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("Migration alarm", cursor.getString(0))
                assertEquals(3, cursor.getInt(1))
                assertEquals(4, cursor.getInt(2))
                assertEquals(0, cursor.getInt(3))
                assertEquals(8, cursor.getInt(4))
            }
        }
    }

    // An alarm saved before "pause until a date" existed isn't paused.
    @Test
    fun aVersion27AlarmOpensUnpaused() {
        createWithOneAlarm(version = 27)

        openMigrated { db ->
            db.query("SELECT hour, label, pausedUntilMillis FROM alarms").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals(6, cursor.getInt(0))
                assertEquals("Migration alarm", cursor.getString(1))
                assertEquals(0L, cursor.getLong(2))
            }
        }
    }

    // An alarm saved before auto-delete existed keeps auto-delete switched off.
    @Test
    fun aVersion28AlarmOpensWithAutoDeleteOff() {
        createWithOneAlarm(version = 28)

        openMigrated { db ->
            db.query("SELECT hour, label, autoDeleteAfterDismiss FROM alarms").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals(6, cursor.getInt(0))
                assertEquals("Migration alarm", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
            }
        }
    }

    // An alarm saved before alternating-week and Nth-weekday recurrence existed keeps defaults.
    @Test
    fun aVersion29AlarmOpensWithDefaultRecurrence() {
        createWithOneAlarm(version = 29)

        openMigrated { db ->
            db.query(
                "SELECT hour, label, repeatWeekInterval, repeatWeekAnchorDate, monthlyWeekdayOrdinal, monthlyWeekday FROM alarms"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals(6, cursor.getInt(0))
                assertEquals("Migration alarm", cursor.getString(1))
                assertEquals(1, cursor.getInt(2))
                assertEquals("", cursor.getString(3))
                assertEquals(0, cursor.getInt(4))
                assertEquals(0, cursor.getInt(5))
            }
        }
    }

    // An alarm saved before v31 rings exactly as it did: no cutoff, no delay,
    // the old wake check, and no new way out of its challenge.
    @Test
    fun aVersion30AlarmKeepsItsBehavior() {
        createWithOneAlarm(version = 30)

        openMigrated { db ->
            db.query(
                "SELECT label, snoozeCutoffMinute, soundDelaySeconds, wakeConfirmAnswerSeconds, wakeConfirmRounds, " +
                    "placeChallengeExitEnabled, speakLabelWhileRinging, randomSavedTarget, oneOffRingAt, " +
                    "oneOffReplacesDate FROM alarms"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("Migration alarm", cursor.getString(0))
                assertEquals(-1, cursor.getInt(1))
                assertEquals(0, cursor.getInt(2))
                assertEquals(60, cursor.getInt(3))
                assertEquals(3, cursor.getInt(4))
                assertEquals(0, cursor.getInt(5))
                assertEquals(0, cursor.getInt(6))
                assertEquals(0, cursor.getInt(7))
                assertEquals("", cursor.getString(8))
                assertEquals("", cursor.getString(9))
            }
        }
    }

    private fun openMigrated(check: (androidx.sqlite.db.SupportSQLiteDatabase) -> Unit) {
        val database = Room.databaseBuilder(context, AlarmDatabase::class.java, name)
            .addMigrations(*AlarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val db = database.openHelper.writableDatabase
            assertEquals(LATEST_VERSION, db.version)
            check(db)
        } finally {
            database.close()
        }
    }

    private fun createWithOneAlarm(version: Int) {
        val schemaPath = Paths.get("schemas", "com.sysadmindoc.alarmclock.data.local.AlarmDatabase", "$version.json")
        val schema = JSONObject(String(Files.readAllBytes(schemaPath), Charsets.UTF_8))
            .getJSONObject("database")
        val db = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))

            // Column names are quoted: the alarms table has a column named group.
            val columns = mutableListOf<String>()
            val values = mutableListOf<Any>()
            db.rawQuery("PRAGMA table_info(alarms)", null).use { cursor ->
                val nameColumn = cursor.getColumnIndexOrThrow("name")
                val typeColumn = cursor.getColumnIndexOrThrow("type")
                val pkColumn = cursor.getColumnIndexOrThrow("pk")
                while (cursor.moveToNext()) {
                    if (cursor.getInt(pkColumn) > 0) continue
                    val column = cursor.getString(nameColumn)
                    columns += column
                    values += when {
                        column == "hour" -> 6
                        column == "minute" -> 30
                        column == "label" -> "Migration alarm"
                        cursor.getString(typeColumn).equals("TEXT", ignoreCase = true) -> ""
                        cursor.getString(typeColumn).equals("REAL", ignoreCase = true) -> 0.0
                        else -> 0
                    }
                }
            }
            db.execSQL(
                "INSERT INTO alarms (" + columns.joinToString(",") { "`$it`" } + ") VALUES (" +
                    columns.joinToString(",") { "?" } + ")",
                values.toTypedArray()
            )
            db.version = version
        } finally {
            db.close()
        }
    }

    private companion object {
        const val LATEST_VERSION = 31
    }
}
