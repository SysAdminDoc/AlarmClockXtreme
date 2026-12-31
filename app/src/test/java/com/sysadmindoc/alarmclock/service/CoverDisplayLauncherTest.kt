package com.sysadmindoc.alarmclock.service

import android.app.ActivityOptions
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.Display
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringActivity
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringViewModel
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSettings

/** The ringing screen follows a flip phone's hinge, and only ever on a phone set up for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CoverDisplayLauncherTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val displays = app.getSystemService(DisplayManager::class.java)
    private val sensors = shadowOf(app.getSystemService(SensorManager::class.java))
    private val hingeSensor = ShadowSensor.newInstance(Sensor.TYPE_HINGE_ANGLE)
    private val main = shadowOf(Looper.getMainLooper())
    private val launcher = CoverDisplayLauncher(app)
    private val moves = mutableListOf<Pair<Int, Exception?>>()
    private val screen = AlarmFireDismissContract.firingActivityIntent(app, 9L, 1_000L, "fire-9")

    @Before
    fun setUp() {
        shadowOf(app.packageManager)
            .setSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS, true)
        ShadowSettings.setCanDrawOverlays(true)
        sensors.addSensor(hingeSensor)
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        AlarmService.activeAlarm.set(null)
    }

    @After
    fun tearDown() {
        launcher.stop()
        main.idle()
        ShadowSettings.setCanDrawOverlays(false)
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(app)
    }

    @Test
    fun `closed it opens on the cover display, and opened again it moves back`() {
        val cover = addCover()
        ring()
        hinge(0f)
        assertEquals("it didn't wait for the usual launch", emptyList<Int>(), opened())

        settle()
        assertEquals(listOf(cover), opened())

        // Its own launch wakes the cover display, which must not launch it again.
        light(cover, Display.STATE_ON)
        hinge(12f)
        assertEquals(emptyList<Int>(), opened())

        hinge(45f)
        assertEquals("half open isn't open yet", emptyList<Int>(), opened())
        hinge(170f)
        assertEquals(listOf(Display.DEFAULT_DISPLAY), opened())
        assertEquals(listOf(cover to null, Display.DEFAULT_DISPLAY to null), moves)
    }

    @Test
    fun `closing the phone while it rings opens it on the cover display`() {
        val cover = addCover()
        ring()
        hinge(170f)
        light(Display.DEFAULT_DISPLAY, Display.STATE_ON)
        settle()
        assertEquals(emptyList<Int>(), opened())

        hinge(5f)
        assertEquals("the main display was still on", emptyList<Int>(), opened())
        light(Display.DEFAULT_DISPLAY, Display.STATE_OFF)
        assertEquals(listOf(cover), opened())
    }

    @Test
    fun `without a hinge reading the lit display decides`() {
        val cover = addCover()
        ring()
        settle()
        assertEquals("nothing says it's closed", emptyList<Int>(), opened())

        light(cover, Display.STATE_ON)
        assertEquals(listOf(cover), opened())
        light(Display.DEFAULT_DISPLAY, Display.STATE_ON)
        assertEquals(listOf(Display.DEFAULT_DISPLAY), opened())
    }

    @Test
    fun `nothing changes without the permission, without the feature or with one display`() {
        ring()
        hinge(0f)
        settle()
        assertEquals("one display", emptyList<Int>(), opened())
        launcher.stop()

        addCover()
        ShadowSettings.setCanDrawOverlays(false)
        ring()
        hinge(0f)
        settle()
        assertEquals("no permission", emptyList<Int>(), opened())

        ShadowSettings.setCanDrawOverlays(true)
        shadowOf(app.packageManager)
            .setSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS, false)
        ring()
        hinge(0f)
        settle()
        assertEquals("no feature", emptyList<Int>(), opened())
        assertTrue(moves.isEmpty())
    }

    @Test
    fun `a ring that ended opens nothing`() {
        addCover()
        ring()
        hinge(0f)
        launcher.stop()
        settle()
        hinge(0f)

        assertEquals(emptyList<Int>(), opened())
    }

    @Test(timeout = 120_000L)
    fun `a ringing alarm is what opens there, and a dismissal ends it`() {
        val cover = addCover()
        val due = System.currentTimeMillis()
        val service = service()
        service.onStartCommand(AlarmFireDismissContract.startServiceIntent(app, 9L, due, "fire-9"), 0, 1)
        await("the ringing screen never opened") { launches.any { it.first == null } || drain() }
        // Real hinges report where they are once someone listens. This one has
        // to repeat itself, as the service starts listening on its own thread.
        await("it never opened on the cover display") {
            hinge(0f)
            settle()
            drain()
            launches.any { it.first == cover }
        }

        val onCover = launches.first { it.first == cover }.second
        assertEquals(AlarmFiringActivity::class.java.name, onCover.component?.className)
        assertEquals("fire-9", onCover.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID))

        service.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9"), 0, 2)
        await("the alarm never ended") { AlarmService.activeAlarm.get() == null }
        settle()
        drain()
        launches.clear()
        hinge(170f)
        drain()
        assertTrue("a dismissed alarm opened its screen again", launches.isEmpty())
        service.destroyAndWait()
    }

    @Test
    fun `a screen that isn't part of the phone is never the cover display`() {
        val off = CoverDisplays.Screen(0, Display.STATE_OFF, Display.FLAG_SECURE, builtIn = true)
        fun second(flags: Int, builtIn: Boolean?, id: Int = 1) =
            CoverDisplays.Screen(id, Display.STATE_ON, flags, builtIn)

        fun target(vararg others: CoverDisplays.Screen) =
            CoverDisplays.target(listOf(off) + others, angle = 0f, onCover = false)

        assertEquals(1, target(second(Display.FLAG_SECURE, builtIn = true)))
        assertEquals("the phone doesn't say", 1, target(second(Display.FLAG_SECURE, builtIn = null)))
        assertNull("HDMI", target(second(Display.FLAG_SECURE or Display.FLAG_PRESENTATION, builtIn = false)))
        assertNull("cast", target(second(Display.FLAG_SECURE or Display.FLAG_PRESENTATION, builtIn = null)))
        assertNull("another app's screen", target(second(0, builtIn = null)))
        assertNull("private", target(second(Display.FLAG_SECURE or Display.FLAG_PRIVATE, builtIn = null)))
        assertNull(
            "two candidates",
            target(second(Display.FLAG_SECURE, builtIn = true), second(Display.FLAG_SECURE, builtIn = true, id = 2))
        )
        assertEquals(
            "an HDMI screen beside the cover display",
            1,
            target(
                second(Display.FLAG_SECURE, builtIn = true),
                second(Display.FLAG_SECURE or Display.FLAG_PRESENTATION, builtIn = false, id = 2)
            )
        )
    }

    /**
     * Closed, the proximity sensor beside the main display is covered. "Ignore
     * taps while covered" would leave the alarm on the cover display with no
     * way to end it.
     */
    @Test(timeout = 120_000L)
    @Config(sdk = [34], application = AlarmClockApp::class)
    fun `on the cover display a covered sensor doesn't block taps`() {
        val preferences = EntryPointAccessors
            .fromApplication(app, AlarmClockApp.AppEntryPoint::class.java).preferencesManager()
        runBlocking { preferences.update { it.copy(pocketGuardEnabled = true) } }
        val proximity = ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY)
        sensors.addSensor(proximity)
        val cover = addCover()

        assertTrue("the guard works on the main display", tapsAreBlocked(proximity, Display.DEFAULT_DISPLAY))
        assertFalse("the alarm can't be ended on the cover display", tapsAreBlocked(proximity, cover))
    }

    private fun tapsAreBlocked(proximity: Sensor, display: Int): Boolean {
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle()
        // Only created: on screen, its endless animations keep an idle() from ever returning.
        val controller = Robolectric.buildActivity(AlarmFiringActivity::class.java, screen, options).create()
        val activity = controller.get()
        val viewModel = ViewModelProvider(activity)[AlarmFiringViewModel::class.java]
        await("the setting never arrived") { viewModel.pocketGuardEnabled.value }
        main.idle()
        read(proximity, 0f)
        return viewModel.screenCovered.value.also { controller.destroy() }
    }

    /** Both displays off, as a closed phone lies on the nightstand. */
    private fun addCover(): Int {
        val id = ShadowDisplayManager.addDisplay("w400dp-h400dp")
        main.idle()
        shadowOf(displays.getDisplay(id)).setFlags(Display.FLAG_SECURE)
        light(id, Display.STATE_OFF)
        light(Display.DEFAULT_DISPLAY, Display.STATE_OFF)
        return id
    }

    private fun light(id: Int, state: Int) {
        shadowOf(displays.getDisplay(id)).setState(state)
        main.idle()
    }

    private fun hinge(angle: Float) = read(hingeSensor, angle)

    private fun read(sensor: Sensor, value: Float) {
        sensors.sendSensorEventToListeners(
            SensorEventBuilder.newBuilder().setSensor(sensor).setValues(floatArrayOf(value)).build()
        )
        main.idle()
    }

    private fun settle() = main.idleFor(Duration.ofMillis(CoverDisplayLauncher.SETTLE_MILLIS))

    private fun ring() {
        launcher.start(screen) { display, failure -> moves += display to failure }
        main.idle()
    }

    private val launches = mutableListOf<Pair<Int?, Intent>>()

    /** Collects what was opened since the last look, with the display asked for. */
    private fun drain(): Boolean {
        val shadow = shadowOf(app)
        while (true) {
            val next = shadow.nextStartedActivityForResult ?: return false
            launches += next.options?.getInt(LAUNCH_DISPLAY)?.takeIf { next.options.containsKey(LAUNCH_DISPLAY) } to next.intent
        }
    }

    private fun opened(): List<Int?> {
        launches.clear()
        drain()
        return launches.map { it.first }
    }

    private fun service(): AlarmService {
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns Alarm(id = 9L, hour = 7, minute = 0)
        AlarmService.createNotificationChannels(app)
        // Not created: onCreate asks Hilt for what is handed over here.
        return Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = mockk(relaxed = true)
            it.eventRepository = mockk(relaxed = true)
            it.alarmIncidentRepository = mockk(relaxed = true)
            it.preferencesManager = preferences
            it.webhookService = mockk(relaxed = true)
            it.homeAssistantClient = mockk(relaxed = true)
            it.wearNextAlarmBridge = mockk(relaxed = true)
            it.dismissActionExecutor = mockk(relaxed = true)
            it.weatherRepository = mockk(relaxed = true)
            it.calendarRepository = mockk(relaxed = true)
        }
    }

    private fun await(failure: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            main.idle()
            Thread.sleep(10)
        }
        assertTrue(failure, done())
    }

    private companion object {
        const val LAUNCH_DISPLAY = "android.activity.launchDisplayId"
    }
}
