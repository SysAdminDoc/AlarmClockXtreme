package com.sysadmindoc.alarmclock.worker

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraClient
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraTrustStore
import com.sysadmindoc.alarmclock.integration.hue.HueBridgeClient
import com.sysadmindoc.alarmclock.integration.hue.HueTrustStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * #63: lamps on a DIRIGERA hub were listed in Settings but never came up for
 * the sunrise. This runs the real worker and the real hub client against a
 * fake hub over TLS with a pinned self-signed certificate, for a 15-minute
 * pre-wake, segment by segment as WorkManager would, on a clock the test
 * moves, and checks what each lamp was actually told. The Test sunrise
 * button in Settings goes through the same controller, so it's checked here
 * too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class DirigeraSunriseFakeHubTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = ManualSunriseClock(RAMP_START)
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val continuations = mutableListOf<OneTimeWorkRequest>()
    private lateinit var hub: FakeDirigeraHub
    private var settings = AppSettings()

    private val bedside = FakeDirigeraHub.kajplatsWhiteSpectrum("0a6c3c55-kaj1-4d2e-9a43-bedside00001_1", "Bedside")
    private val ceiling = FakeDirigeraHub.classicWhiteSpectrum("3f2b9e71-trd1-4c8a-8c55-ceiling00001_1", "Ceiling")
    private val desk = FakeDirigeraHub.dimmableOnly("77d0e2a4-trd2-49f3-b1e0-desklamp0001_1", "Desk")
    private val hallway = FakeDirigeraHub.classicWhiteSpectrum("9c1f4b20-trd3-4f11-a7d2-hallway00001_1", "Hallway")

    @Before
    fun setUp() {
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every {
            workManager.enqueueUniqueWork(any<String>(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
        } answers {
            continuations += thirdArg<OneTimeWorkRequest>()
            mockk(relaxed = true)
        }
    }

    @After
    fun tearDown() {
        if (::hub.isInitialized) hub.close()
        unmockkAll()
    }

    @Test
    fun fifteenMinuteSunriseSwitchesEveryPickedLampOnAndFadesItUp() {
        startHub(bedside, ceiling, desk, hallway)
        pick(bedside, ceiling, desk)

        val results = runWholeRamp()

        val rejected = hub.patches.filterNot { it.accepted }
        for (lamp in listOf(bedside, ceiling, desk)) {
            assertTrue(
                "${lamp.name} never switched on; rejected: $rejected",
                lamp.isOn
            )
            val levels = levelsSentTo(lamp)
            assertTrue("${lamp.name} got only $levels", levels.size >= 15)
            assertEquals("${lamp.name} must never dim: $levels", levels.sorted(), levels)
            assertTrue("${lamp.name} starts dim: $levels", levels.first() <= 5)
            assertEquals("${lamp.name} ends at full: $levels", 100, levels.last())
        }
        assertTrue("every run succeeds: $results", results.all { it == Result.success() })
        assertEquals("the hub refused commands: $rejected", emptyList<FakeDirigeraHub.Patch>(), rejected)
        assertEquals("unpicked lamp stays alone", emptyList<FakeDirigeraHub.Patch>(), hub.acceptedFor(hallway.id))
    }

    @Test
    fun colorWarmsUpFromEachLampsWarmestWhiteTowardNeutral() {
        startHub(bedside, ceiling, desk)
        pick(bedside, ceiling, desk)

        runWholeRamp()

        for (lamp in listOf(bedside, ceiling)) {
            val kelvins = kelvinsSentTo(lamp)
            assertTrue("${lamp.name} got no color: $kelvins", kelvins.size >= 15)
            assertEquals("${lamp.name} only cools: $kelvins", kelvins.sorted(), kelvins)
            assertTrue("${lamp.name} starts warm: $kelvins", kelvins.first() <= 2210)
            assertEquals("${lamp.name} ends neutral: $kelvins", 4000, kelvins.last())
        }
        assertTrue(
            "a lamp without white tuning gets brightness only",
            hub.patches.none { it.deviceId == desk.id && it.attribute == "colorTemperature" }
        )
    }

    @Test
    fun levelFadeIsTheLastCommandEachLampGetsSoNothingCancelsIt() {
        startHub(bedside, ceiling)
        pick(bedside, ceiling)

        runWholeRamp()

        // IKEA's Zigbee lamps run one transition at a time; a color fade sent
        // after the level fade stops the level where it is.
        val fadedColor = hub.patches.filter {
            it.attribute == "colorTemperature" && (it.transitionMillis ?: 0L) > 0L
        }
        assertEquals(emptyList<FakeDirigeraHub.Patch>(), fadedColor)
        for (lamp in listOf(bedside, ceiling)) {
            val commands = hub.acceptedFor(lamp.id)
            val fades = commands.filter { (it.transitionMillis ?: 0L) > 0L }
            assertTrue("${lamp.name} gets level fades", fades.size >= 15)
            for (fade in fades) {
                assertEquals("lightLevel", fade.attribute)
                val sameStep = commands.filter { it.atMillis == fade.atMillis }
                assertEquals("level fade ends the step: $sameStep", fade, sameStep.last())
            }
        }
    }

    @Test
    fun aLampTheHubCannotReachDoesNotHoldUpTheOthers() {
        val attic = FakeDirigeraHub.classicWhiteSpectrum("1b8e0f33-trd4-4e60-9f0c-attic0000001_1", "Attic")
            .apply { refusesCommands = true }
        startHub(attic, bedside, ceiling)
        pick(attic, bedside, ceiling)

        val results = runWholeRamp()

        for (lamp in listOf(bedside, ceiling)) {
            assertTrue("${lamp.name} switched on", lamp.isOn)
            assertEquals(100, levelsSentTo(lamp).last())
        }
        assertTrue("the ramp still counts as done: $results", results.last() == Result.success())
    }

    @Test
    fun anExpeditedRunCanShowItsNotificationOnOlderAndroid() {
        // Android 11 and older run expedited work as a foreground service,
        // and WorkManager asks the worker for its notification first.
        startHub(bedside)

        val info = runBlocking { worker(rampInput()).getForegroundInfo() }

        assertEquals(HueSunriseNotifications.notificationId(ALARM_ID), info.notificationId)
        assertTrue(info.notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    fun theSunriseStopsAtTheTopBrightnessAndColorPickedInSettings() {
        startHub(bedside, ceiling, desk)
        pick(bedside, ceiling, desk)
        settings = settings.copy(dirigeraSunriseMaxLevel = 60, dirigeraSunriseEndKelvin = 3000)

        runWholeRamp()

        for (lamp in listOf(bedside, ceiling, desk)) {
            val levels = levelsSentTo(lamp)
            assertEquals("${lamp.name} tops out at 60: $levels", 60, levels.last())
            assertEquals("${lamp.name} never goes past 60: $levels", 60, levels.max())
        }
        for (lamp in listOf(bedside, ceiling)) {
            val kelvins = kelvinsSentTo(lamp)
            assertEquals("${lamp.name} ends at 3000 K: $kelvins", 3000, kelvins.last())
            assertEquals("${lamp.name} never goes cooler: $kelvins", 3000, kelvins.max())
        }
    }

    @Test
    fun testSunriseFadesThePickedLampsUpInHalfAMinuteThenPutsThemBack() {
        // Bedside starts off; the ceiling lamp and the desk lamp are already on.
        bedside.lightLevel = 70
        bedside.colorTemperature = 2700
        ceiling.isOn = true
        ceiling.lightLevel = 30
        ceiling.colorTemperature = 3500
        desk.isOn = true
        desk.lightLevel = 40
        startHub(bedside, ceiling, desk, hallway)
        pick(bedside, ceiling, desk)
        val startedAt = clock.now()

        val result = runBlocking { controller().testSunrise(settings, SunriseLightHub.DIRIGERA) }

        assertEquals(SunriseTestResult.Finished, result)
        assertTrue(
            "the test took ${clock.now() - startedAt} ms",
            clock.now() - startedAt <= SunriseLightController.TEST_RAMP_MS + SunriseLightController.TEST_HOLD_MS
        )
        for (lamp in listOf(bedside, ceiling, desk)) {
            val fade = hub.acceptedFor(lamp.id)
                .filter { it.attribute == "lightLevel" && it.atMillis <= startedAt + SunriseLightController.TEST_RAMP_MS }
                .map { (it.value as Number).toInt() }
            assertTrue("${lamp.name} got only $fade", fade.size >= 15)
            assertEquals("${lamp.name} must never dim during the fade: $fade", fade.sorted(), fade)
            assertEquals("${lamp.name} reaches full within the half minute: $fade", 100, fade.last())
        }
        val bedsideLast = hub.acceptedFor(bedside.id).last()
        assertEquals("a lamp that was off goes off again", "isOn" to false, bedsideLast.attribute to bedsideLast.value)
        assertFalse(bedside.isOn)
        assertEquals("a remote brings bedside back the way it was", 70, bedside.lightLevel)
        assertEquals(2700, bedside.colorTemperature)
        assertTrue(ceiling.isOn)
        assertEquals(30, ceiling.lightLevel)
        assertEquals(3500, ceiling.colorTemperature)
        assertTrue(desk.isOn)
        assertEquals(40, desk.lightLevel)
        assertEquals(emptyList<FakeDirigeraHub.Patch>(), hub.acceptedFor(hallway.id))
    }

    @Test
    fun testSunriseSaysTheHubTurnedTheTokenDown() {
        startHub(bedside)
        pick(bedside)
        settings = settings.copy(dirigeraAccessToken = "not.the.token.this.hub.issued")

        val result = runBlocking { controller().testSunrise(settings, SunriseLightHub.DIRIGERA) }

        assertEquals(SunriseTestResult.Failed(listOf(SunriseProblem.DIRIGERA_TOKEN_REJECTED)), result)
        assertEquals(emptyList<FakeDirigeraHub.Patch>(), hub.patches.toList())
    }

    @Test
    fun testSunriseSaysTheHubCannotBeReached() {
        startHub(bedside)
        pick(bedside)
        hub.close()

        val result = runBlocking { controller().testSunrise(settings, SunriseLightHub.DIRIGERA) }

        assertEquals(SunriseTestResult.Failed(listOf(SunriseProblem.DIRIGERA_UNREACHABLE)), result)
    }

    @Test
    fun testSunriseWithNoLampsPickedSaysSo() {
        startHub(bedside)
        pick(bedside)
        settings = settings.copy(dirigeraLightIds = "")

        val result = runBlocking { controller().testSunrise(settings, SunriseLightHub.DIRIGERA) }

        assertEquals(SunriseTestResult.Failed(listOf(SunriseProblem.NO_LAMPS_SELECTED)), result)
        assertEquals(emptyList<FakeDirigeraHub.Patch>(), hub.patches.toList())
    }

    @Test
    fun aScheduledSunriseTheHubTurnsDownSaysWhyInsteadOfStayingDark() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        startHub(bedside)
        pick(bedside)
        settings = settings.copy(dirigeraAccessToken = "not.the.token.this.hub.issued")

        val result = runBlocking { worker(rampInput()).doWork() }

        assertEquals(Result.failure(), result)
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        val posted = notifications.getNotification(HueSunriseNotifications.notificationId(ALARM_ID))
        assertNotNull("no notification explains the dark room", posted)
        assertEquals(
            context.getString(R.string.notif_sunrise_problem_title),
            posted.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        )
        assertEquals(
            context.getString(R.string.sunrise_problem_dirigera_token),
            posted.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
        assertEquals("nothing reached the lamps", emptyList<FakeDirigeraHub.Patch>(), hub.patches.toList())
    }

    private fun kelvinsSentTo(lamp: FakeDirigeraHub.Lamp): List<Int> =
        hub.acceptedFor(lamp.id)
            .filter { it.attribute == "colorTemperature" }
            .map { (it.value as Number).toInt() }

    private fun levelsSentTo(lamp: FakeDirigeraHub.Lamp): List<Int> =
        hub.acceptedFor(lamp.id)
            .filter { it.attribute == "lightLevel" }
            .map { (it.value as Number).toInt() }

    private fun startHub(vararg lamps: FakeDirigeraHub.Lamp) {
        hub = FakeDirigeraHub(
            token = TOKEN,
            lamps = lamps.toList(),
            otherDevices = listOf(
                mapOf(
                    "id" to "e2f1c0d9-blnd-4a7b-8c6d-blinds000001_1",
                    "type" to "blinds",
                    "deviceType" to "blinds",
                    "isReachable" to true,
                    "attributes" to mapOf("customName" to "Window", "blindsCurrentLevel" to 0)
                ),
                mapOf(
                    "id" to "5d4c3b2a-rmt1-4f9e-8d7c-remote000001_1",
                    "type" to "controller",
                    "deviceType" to "lightController",
                    "isReachable" to true,
                    "attributes" to mapOf("customName" to "Remote", "batteryPercentage" to 87)
                )
            ),
            clock = clock::now
        )
    }

    private fun pick(vararg lamps: FakeDirigeraHub.Lamp) {
        settings = AppSettings(
            dirigeraHubIp = "192.168.1.40",
            dirigeraAccessToken = TOKEN,
            dirigeraLightIds = lamps.joinToString(",") { it.id },
            dirigeraCertFingerprint = hub.fingerprint
        )
    }

    private fun rampInput(): Data = Data.Builder()
        .putLong(HueSunriseWorker.KEY_ALARM_ID, ALARM_ID)
        .putLong(HueSunriseWorker.KEY_RAMP_START, RAMP_START)
        .putLong(HueSunriseWorker.KEY_RAMP_END, RAMP_END)
        .build()

    /** Runs the first segment and every continuation it queues, like WorkManager. */
    private fun runWholeRamp(): List<Result> {
        val results = mutableListOf<Result>()
        var input = rampInput()
        repeat(MAX_SEGMENTS) {
            val queued = continuations.size
            results += runBlocking { worker(input).doWork() }
            if (continuations.size == queued) return results
            input = continuations.last().workSpec.input
        }
        error("the ramp never finished: $results")
    }

    private fun preferences(): PreferencesManager {
        val preferences = mockk<PreferencesManager>()
        coEvery { preferences.getCurrentSettings() } answers { settings }
        coEvery { preferences.update(any()) } answers {
            settings = firstArg<(AppSettings) -> AppSettings>().invoke(settings)
        }
        return preferences
    }

    /** The real controller and hub client, with every connection sent to the fake hub. */
    private fun controller(preferences: PreferencesManager = preferences()): SunriseLightController {
        val baseClient = OkHttpClient.Builder().socketFactory(hub.socketFactory).build()
        return SunriseLightController(
            context,
            HueBridgeClient(baseClient),
            HueTrustStore(preferences),
            DirigeraClient(baseClient),
            DirigeraTrustStore(preferences),
            clock
        )
    }

    private fun worker(input: Data): HueSunriseWorker {
        val preferences = preferences()
        val repository = mockk<AlarmRepository>()
        coEvery { repository.getById(ALARM_ID) } returns
            Alarm(id = ALARM_ID, hueEnabled = true, huePreWakeMinutes = 15)
        return TestListenableWorkerBuilder<HueSunriseWorker>(context)
            .setInputData(input)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters
                    ) = HueSunriseWorker(
                        appContext,
                        workerParameters,
                        repository,
                        preferences,
                        controller(preferences),
                        clock
                    )
                }
            )
            .build()
    }

    private class ManualSunriseClock(start: Long) : SunriseClock() {
        @Volatile private var nowMillis = start
        override fun now(): Long = nowMillis
        override suspend fun sleep(millis: Long) {
            nowMillis += millis
        }
    }

    private companion object {
        const val ALARM_ID = 7L
        const val RAMP_START = 1_796_000_000_000L
        const val RAMP_END = RAMP_START + 15 * 60_000L
        const val MAX_SEGMENTS = 6
        const val TOKEN =
            "eyJhbGciOiJFUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJmYWtlLWh1YiIsImF1ZCI6ImhvbWVzbWFydC5sb2NhbCJ9.c2lnbmF0dXJl"
    }
}
