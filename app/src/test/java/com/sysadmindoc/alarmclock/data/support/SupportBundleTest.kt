package com.sysadmindoc.alarmclock.data.support

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.local.CommuteHistoryStore
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmStats
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The bundle left out the usual reasons an alarm stays quiet. It still has to leave out everything private. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SupportBundleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarms = mockk<AlarmRepository>(relaxed = true)
    private val events = mockk<AlarmEventRepository>(relaxed = true)
    private val preferences = mockk<PreferencesManager>(relaxed = true)
    private val commutes = CommuteHistoryStore(context)
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        // A Windows path never matches the provider's root, and only the finished file matters here.
        mockkStatic(FileProvider::class)
        every { FileProvider.getUriForFile(any(), any(), any()) } returns Uri.parse("content://bundle")
        coEvery { events.getStats() } returns AlarmStats()
        coEvery { alarms.getAll() } returns listOf(privateAlarm())
        coEvery { preferences.getCurrentSettings() } returns privateSettings()
        commutes.record(27.0998, -82.4543, "Clinic at 12 Harbor Rd", minutes = 25, observedAtMillis = now)
        File(context.filesDir, "crash_logs").apply { mkdirs() }.resolve("crash_1.txt")
            .writeText("java.io.IOException: https://hooks.example.net/secret-path\n\tat a.b.C.d(C.kt:1)\n")
        context.getSystemService(NotificationManager::class.java)
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 1, 0)
    }

    @After
    fun tearDown() = unmockkStatic(FileProvider::class)

    @Test
    fun `the bundle says what was keeping alarms quiet`() = runTest {
        val bundle = bundle()

        val readiness = bundle.getValue("readiness.json")
        listOf(
            "\"vacationModeOn\": true",
            "\"doNotDisturb\": \"TOTAL_SILENCE\"",
            "\"alarmVolume\": 1,",
            "\"statusBarIconOn\": false",
            "\"onCallModeOn\": true"
        ).forEach { assertTrue("$it is missing from $readiness", it in readiness) }
        listOf("alarmsPausedUntil", "vacationActiveUntil").forEach {
            assertTrue("$it should be a date in $readiness", "\"$it\": \"" in readiness)
        }

        val text = bundle.getValue("diagnostics.txt")
        listOf("Vacation mode: on", "Do Not Disturb: TOTAL_SILENCE", "Alarm volume: 1 of", "On-call mode: on")
            .forEach { assertTrue("$it is missing from $text", it in text) }

        val (header, row) = bundle.getValue("alarms_redacted.csv").trim().lines()
        assertEquals((now + 3 * DAY).toString(), row.split(",")[header.split(",").indexOf("pausedUntil")])
    }

    @Test
    fun `nothing private leaves the phone in it`() = runTest {
        val everything = bundle().values.joinToString("\n")

        PRIVATE.forEach { assertFalse("$it is in the bundle", everything.contains(it, ignoreCase = true)) }
    }

    private suspend fun bundle(): Map<String, String> {
        val made = SupportExportManager(
            context, alarms, events, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            preferences, commutes
        ).createSupportExport()
        return ZipFile(File(context.cacheDir, "support_exports/${made.fileName}")).use { zip ->
            zip.entries().asSequence().associate { it.name to zip.getInputStream(it).reader().readText() }
        }
    }

    private fun privateSettings() = AppSettings(
        vacationModeEnabled = true,
        vacationStartMillis = now - DAY,
        vacationEndMillis = now + DAY,
        pauseUntilMillis = now + 2 * DAY,
        showAlarmClockIcon = false,
        onCallModeEnabled = true,
        lastKnownLatitude = 27.0998,
        lastKnownLongitude = -82.4543,
        locationName = "Venice, Florida",
        webhookEnabled = true,
        webhookUrl = "https://hooks.example.net/secret-path",
        webhookSigningSecret = "signing-secret",
        webhookDeliveryLog = "200 hooks.example.net",
        homeAssistantEnabled = true,
        homeAssistantBaseUrl = "http://192.168.1.44:8123",
        homeAssistantAccessToken = "ha-token-value",
        homeAssistantRingService = "light.bedroom_lamp",
        homeAssistantLastCall = "192.168.1.44 said no",
        alarmEventPackages = "com.example.automation",
        hueBridgeIp = "192.168.1.45",
        hueApiKey = "hue-key-value",
        hueLightIds = "hue-light-9",
        hueBridgeCertFingerprint = "hue-pin-value",
        dirigeraHubIp = "192.168.1.46",
        dirigeraAccessToken = "dirigera-token-value",
        dirigeraLightIds = "dirigera-light-9",
        dirigeraCertFingerprint = "dirigera-pin-value",
        googleRoutesApiKey = "routes-key-value",
        customTypingPhrases = "my secret phrase",
        bedtimeChecklist = "take the blue pills",
        newsFeedUrl = "https://feed.example.net/rss"
    )

    private fun privateAlarm() = Alarm(
        id = 7L,
        hour = 6,
        minute = 30,
        label = "Chemo appointment",
        group = "Hospital days",
        profileName = "Night nurse",
        pausedUntilMillis = now + 3 * DAY,
        ringtoneUri = "content://media/private-song",
        nfcTagId = "nfc-tag-value",
        barcodeValue = "barcode-value",
        spotifyUri = "spotify:track:private",
        photoMatchUri = "content://media/private-photo",
        guardianEnabled = true,
        guardianPhone = "941-555-0143",
        locationDismissEnabled = true,
        locationDismissLat = 27.1,
        locationDismissLng = -82.45,
        wifiDismissSsid = "HomeNetwork5G",
        internetRadioUrl = "https://radio.example.net/live",
        morningRoutine = "call the lawyer",
        dismissActionType = "WEBHOOK",
        dismissActionPayload = "https://dismiss.example.net/hook",
        skipCalendarTag = "court date",
        skipPlaceEnabled = true,
        skipPlaceLat = 41.3851,
        skipPlaceLng = 2.1734
    )

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
        val PRIVATE = listOf(
            "example.net", "example.automation", "192.168.", "-secret", "secret-", "token-value", "key-value",
            "pin-value", "light-9", "bedroom_lamp", "27.09", "27.1", "82.45", "41.38", "2.17", "Venice", "Harbor", "555-01", "5550143",
            "secret phrase", "blue pills", "Chemo", "Hospital", "nurse", "private-", "track:private", "tag-value",
            "barcode-value", "HomeNetwork5G", "lawyer", "court date"
        )
    }
}
