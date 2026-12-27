package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.ContentResolver
import android.media.RingtoneManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * On a phone whose default alarm sound points at nothing, a ring used to try
 * that same dead default as its fallback and then go silent. It now ends on a
 * tone that ships inside the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmToneFallbackTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val bundled = AlarmToneFallback.bundledTone(context.packageName)
    private val systemDefault = Uri.parse("content://settings/system/alarm_alert")
    private val custom = Uri.parse("content://media/external/audio/media/42")

    @Test
    fun `the bundled tone points at the raw resource inside this app`() {
        assertEquals(ContentResolver.SCHEME_ANDROID_RESOURCE, bundled.scheme)
        assertEquals(context.packageName, bundled.authority)
        assertEquals(R.raw.alarm_fallback.toString(), bundled.lastPathSegment)
    }

    @Test
    fun `the bundled tone is a real Ogg Vorbis file`() {
        val bytes = context.resources.openRawResource(R.raw.alarm_fallback).use { it.readBytes() }
        assertArrayEquals("OggS".toByteArray(), bytes.copyOfRange(0, 4))
        assertTrue("no Vorbis header", String(bytes.copyOfRange(0, 64), Charsets.ISO_8859_1).contains("vorbis"))
        assertTrue("too small to be a tone: ${bytes.size} bytes", bytes.size > 4_000)
        assertTrue("too big for the APK: ${bytes.size} bytes", bytes.size < 64_000)
    }

    @Test
    fun `the first choice is the alarm's tone, then the default, then the bundled one`() {
        assertEquals(custom, AlarmToneFallback.firstChoice(custom.toString(), systemDefault, bundled))
        assertEquals(systemDefault, AlarmToneFallback.firstChoice("", systemDefault, bundled))
        assertEquals(bundled, AlarmToneFallback.firstChoice(" ", null, bundled))
    }

    @Test
    fun `Media3 gets the sound behind the phone's default`() {
        val cesium = Uri.parse("content://media/internal/audio/media/9")
        RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM, cesium)

        assertEquals(cesium, AlarmToneFallback.forMedia3(context, systemDefault))
        assertEquals(custom, AlarmToneFallback.forMedia3(context, custom))
        assertEquals(bundled, AlarmToneFallback.forMedia3(context, bundled))
    }

    @Test
    fun `a fallback never retries the tone that just failed`() {
        assertEquals(listOf(systemDefault, bundled), AlarmToneFallback.fallbacks(custom, systemDefault, bundled))
        // The default itself failed: retrying it was the silent case.
        assertEquals(listOf(bundled), AlarmToneFallback.fallbacks(systemDefault, systemDefault, bundled))
        assertEquals(listOf(bundled), AlarmToneFallback.fallbacks(custom, null, bundled))
        assertEquals(emptyList<Uri>(), AlarmToneFallback.fallbacks(bundled, null, bundled))
    }

    @Test
    fun `a default that will not open gives way to the bundled tone and both are reported`() {
        val started = mutableListOf<Uri>()
        val reports = mutableListOf<Pair<Boolean, String>>()
        val played = AlarmToneFallback.playFirst(
            tones = AlarmToneFallback.fallbacks(custom, systemDefault, bundled),
            bundled = bundled,
            start = { tone -> if (tone == systemDefault) throw IOException("no alarm sound set") else started += tone },
            report = { ok, reason -> reports += ok to reason }
        )
        assertEquals(bundled, played)
        assertEquals(listOf(bundled), started)
        assertEquals(
            listOf(
                false to "DEFAULT_FALLBACK_FAILED_IOException",
                true to AlarmToneFallback.REASON_BUNDLED_STARTED
            ),
            reports
        )
    }

    @Test
    fun `a working default stops the chain before the bundled tone`() {
        val reports = mutableListOf<Pair<Boolean, String>>()
        val played = AlarmToneFallback.playFirst(
            tones = AlarmToneFallback.fallbacks(custom, systemDefault, bundled),
            bundled = bundled,
            start = { },
            report = { ok, reason -> reports += ok to reason }
        )
        assertEquals(systemDefault, played)
        assertEquals(listOf(true to AlarmToneFallback.REASON_DEFAULT_STARTED), reports)
    }

    @Test
    fun `when nothing plays every failure is reported and nothing is returned`() {
        val reports = mutableListOf<Pair<Boolean, String>>()
        val played = AlarmToneFallback.playFirst(
            tones = AlarmToneFallback.fallbacks(custom, systemDefault, bundled),
            bundled = bundled,
            start = { throw IllegalStateException("audio off") },
            report = { ok, reason -> reports += ok to reason }
        )
        assertNull(played)
        assertEquals(
            listOf(
                false to "DEFAULT_FALLBACK_FAILED_IllegalStateException",
                false to "BUNDLED_FALLBACK_TONE_FAILED_IllegalStateException"
            ),
            reports
        )
    }
}
