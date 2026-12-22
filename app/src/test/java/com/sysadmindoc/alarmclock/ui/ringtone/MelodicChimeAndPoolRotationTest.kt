package com.sysadmindoc.alarmclock.ui.ringtone

import android.app.Application
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.service.AlarmAudioDirector
import com.sysadmindoc.alarmclock.service.AlarmToneFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MelodicChimeAndPoolRotationTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `bundled melodic wake chime uses build-stable resource name URI and is listed offline in picker`() {
        val expectedUri = AlarmToneFallback.bundledMelodicTone(context.packageName).toString()
        assertTrue(expectedUri.endsWith("/raw/melodic_wake_chime"))
        assertTrue(AlarmToneFallback.isBundledMelodicTone(context.packageName, expectedUri))

        // Verify the raw resource actually opens and is well under the 100 KB budget.
        val bytes = context.resources.openRawResource(R.raw.melodic_wake_chime).use { it.readBytes() }
        assertTrue("Expected non-empty OGG chime", bytes.size > 1_000)
        assertTrue("Expected chime < 100 KB, got ${bytes.size}", bytes.size < 100_000)

        val loaded = loadRingtones(context)
        val melodicRow = loaded.items.firstOrNull { it.isBundledMelodic }
        assertNotNull("Expected bundled melodic chime in ringtone picker", melodicRow)
        assertEquals(expectedUri, melodicRow!!.uri)
    }

    @Test
    fun `multi-track ringtone pool plans REPEAT_MODE_OFF and advances to a distinct track`() {
        val pool = listOf("content://folder/track1", "content://folder/track2", "content://folder/track3")
        val alarm = Alarm(
            id = 5,
            ringtonePool = pool.joinToString(","),
            dismissAtRingtoneEnd = false
        )
        val plan = AlarmAudioDirector.planMedia3Tone(
            alarm = alarm,
            callMuted = false,
            challengeDuckingActive = false,
            challengeDuckPercent = 100,
            rotatePoolOnEnd = true
        )
        assertEquals(Player.REPEAT_MODE_OFF, plan.repeatMode)

        var current = pool.first()
        repeat(15) { step ->
            val next = requireNotNull(
                AlarmAudioDirector.pickNextPoolEntry(pool, excludeUri = current, random = Random(step))
            )
            assertTrue("Expected distinct next track, got same $next", next != current)
            assertTrue(next in pool)
            current = next
        }
    }
}
