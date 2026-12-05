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
 * JVM run of the v25 to v26 step. The instrumented AlarmDatabaseMigrationTest
 * covers every step on a device; this one builds a real v25 file from the
 * committed 25.json, lets Room migrate and validate it, and reads the new
 * columns back, so the step is checked on every unit test run too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmDatabaseMigration25To26Test {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-25-to-26-jvm.db"

    @Before
    @After
    fun deleteDatabase() {
        context.deleteDatabase(name)
    }

    @Test
    fun aVersion25AlarmOpensAtVersion26WithMonthlyAndOpenLinkOff() {
        createVersion25WithOneAlarm()

        val database = Room.databaseBuilder(context, AlarmDatabase::class.java, name)
            .addMigrations(*AlarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val db = database.openHelper.writableDatabase
            assertEquals(26, db.version)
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
        } finally {
            database.close()
        }
    }

    private fun createVersion25WithOneAlarm() {
        val schemaPath = Paths.get("schemas", "com.sysadmindoc.alarmclock.data.local.AlarmDatabase", "25.json")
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
            db.version = 25
        } finally {
            db.close()
        }
    }
}
