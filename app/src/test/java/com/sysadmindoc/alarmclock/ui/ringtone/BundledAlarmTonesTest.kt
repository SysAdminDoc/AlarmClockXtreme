package com.sysadmindoc.alarmclock.ui.ringtone

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.backup.BackupManager
import com.sysadmindoc.alarmclock.data.backup.toAlarmBackup
import com.sysadmindoc.alarmclock.data.backup.toAlarmOrNull
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import com.sysadmindoc.alarmclock.service.BundledAlarmTones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BundledAlarmTonesTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `every bundled tone ships as a small ogg, resolves by name and is listed after Silent`() {
        val listed = loadRingtones(context).items
        val silentAt = listed.indexOfFirst { it.isSilent }
        BundledAlarmTones.all.forEachIndexed { i, tone ->
            val bytes = context.resources.openRawResource(tone.resId).use { it.readBytes() }
            assertEquals("${tone.resourceName} is not an Ogg file", "OggS", String(bytes, 0, 4, Charsets.US_ASCII))
            val budget = if (tone.kind == BundledAlarmTones.Kind.CLASSIC) 200_000 else 1_000_000
            assertTrue("${tone.resourceName} is ${bytes.size} bytes", bytes.size in 1_000 until budget)
            // Alarms save the tone by name, so the name has to reach the file the catalog lists.
            @Suppress("DiscouragedApi")
            val byName = context.resources.getIdentifier(tone.resourceName, "raw", context.packageName)
            assertEquals(tone.resId, byName)
            val uri = BundledAlarmTones.uri(context.packageName, tone).toString()
            assertEquals(tone, BundledAlarmTones.find(uri))
            assertEquals(uri, listed[silentAt + 1 + i].uri)
            assertNotEquals("", context.getString(tone.titleRes))
        }
    }

    @Test
    fun `the low tone survives a backup and a share link`() {
        val low = BundledAlarmTones.all.single { it.resourceName == "classic_low_tone" }
        val alarm = Alarm(hour = 7, minute = 0, ringtoneUri = BundledAlarmTones.uri(context.packageName, low).toString())

        val restored = BackupManager.withoutUnportableMedia(alarm.toAlarmBackup().toAlarmOrNull()!!)
        assertEquals(low, BundledAlarmTones.find(restored.ringtoneUri))

        val link = AlarmShareCodec.encodeJson(AlarmShareCodec.withoutPrivateDetails(alarm))
        assertEquals(low, BundledAlarmTones.find(AlarmShareCodec.decodeJson(link).ringtoneUri))
    }

    @Test
    fun `find leaves every other sound alone`() {
        listOf(
            "",
            "silent",
            "content://media/external/audio/media/5",
            "android.resource://${context.packageName}/raw/melodic_wake_chime",
            "android.resource://${context.packageName}/raw/classic_missing",
            "file:///sdcard/raw/classic_digital_beep"
        ).forEach { assertNull(it, BundledAlarmTones.find(it)) }
    }

    @Test
    fun `searching for one sound by name lists only that sound`() {
        val listed = loadRingtones(context).items
        listOf("rooster", "buzzer", "horn").forEach { query ->
            val hits = listed.filter { ringtoneSearchText(context, it).contains(query, ignoreCase = true) }
            assertEquals(query, 1, hits.size)
        }
        // The shared word still finds the whole group.
        val classics = listed.count { it.bundled?.kind == BundledAlarmTones.Kind.CLASSIC }
        assertEquals(classics, listed.count { ringtoneSearchText(context, it).contains("retro", ignoreCase = true) })
    }
}
