package com.sysadmindoc.alarmclock.service

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.ActigraphyRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import io.mockk.coVerify
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowSensor

/**
 * Once its window was open, smart wake rang the alarm on the next light
 * movement whatever had happened to it since: switched off, skipped, paused or
 * moved. It also took down the exact alarm set for the new time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SmartWakeStaysWithItsAlarmTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val motion = mockk<ActigraphyRepository>(relaxed = true)
    private lateinit var phone: SchedulerHarness
    private lateinit var service: SmartAlarmService
    private var now = 0L

    @Before
    fun setUp() {
        phone = SchedulerHarness(context)
        // Not created: onCreate asks Hilt for what is handed over here.
        service = Robolectric.buildService(SmartAlarmService::class.java).get().also {
            it.actigraphyRepository = motion
            it.alarmScheduler = phone.scheduler
            it.clock = { now }
        }
    }

    @After
    fun tearDown() {
        service.onDestroy()
        phone.close()
    }

    @Test
    fun `light movement rings an alarm nobody touched`() {
        val alarm = openWindow(1L)

        sleepLightly()

        val ring = startedRing()
        assertNotNull("smart wake never rang", ring)
        assertEquals(1L, ring!!.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L))
        assertEquals(alarm.nextTriggerTime, ring.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L))
        assertNull("the exact alarm would ring a second time", exactAlarm())
    }

    @Test
    fun `an alarm switched off in its window doesn't ring`() {
        openWindow(2L)
        runBlocking {
            phone.repository.setEnabled(2L, false, 0L)
            phone.scheduler.cancel(2L)
        }
        assertStopped()

        sleepLightly()

        assertNull(startedRing())
    }

    @Test
    fun `a skipped alarm doesn't ring and stays set for the next day`() {
        val alarm = openWindow(3L)
        runBlocking { phone.skip(3L) }
        assertStopped()

        sleepLightly()

        assertNull(startedRing())
        assertTrue(phone.rows.getValue(3L).nextTriggerTime > alarm.nextTriggerTime)
        assertEquals(phone.rows.getValue(3L).nextTriggerTime, exactAlarm())
    }

    @Test
    fun `a moved alarm rings at its new time and not before`() {
        val alarm = openWindow(4L)
        val later = alarm.nextTriggerTime + 10 * 60_000L
        runBlocking { assertTrue(phone.scheduler.scheduleAt(alarm, later)) }
        assertStopped()

        sleepLightly()

        assertNull(startedRing())
        assertEquals(later, exactAlarm())
    }

    @Test
    fun `a pause holds in an open window`() {
        val alarm = openWindow(5L)
        phone.settings = phone.settings.copy(pauseUntilMillis = alarm.nextTriggerTime + 60 * 60_000L)
        runBlocking { phone.scheduler.rescheduleAll(forceRecalculate = true) }
        assertStopped()

        sleepLightly()

        assertNull(startedRing())
        assertEquals(phone.rows.getValue(5L).nextTriggerTime, exactAlarm())
    }

    @Test
    fun `a pass over the alarms leaves the window and its motion alone`() {
        val alarm = openWindow(6L)
        sleepLightly(minutes = 6, untilClosed = false)
        assertNull(startedRing())

        runBlocking { phone.scheduler.rescheduleAll() }
        assertNull(shadowOf(context).nextStoppedService)
        service.onStartCommand(startIntent(alarm), 0, 2)
        // Ten minutes is what a half-hour window needs in all.
        sleepLightly(minutes = 6)

        assertNotNull("the motion from before was thrown away", startedRing())
    }

    @Test
    fun `an early ring that was called off isn't logged as one`() {
        openWindow(7L)
        runBlocking { phone.repository.setEnabled(7L, false, 0L) }

        sleepLightly()

        assertNull(startedRing())
        coVerify { motion.record(7L, any(), any(), any(), firedEarly = false, any(), any(), any(), any()) }
    }

    private fun openWindow(id: Long): Alarm {
        val time = LocalTime.now().plusHours(12)
        val alarm = runBlocking {
            phone.save(
                Alarm(
                    id = id,
                    hour = time.hour,
                    minute = time.minute,
                    repeatDays = DayOfWeek.entries.toSet(),
                    smartAlarmEnabled = true,
                    smartAlarmWindowMinutes = 30
                )
            )
        }
        now = alarm.nextTriggerTime - 30 * 60_000L
        service.onStartCommand(startIntent(alarm), 0, 1)
        while (shadowOf(context).nextStartedService != null) Unit
        while (shadowOf(context).nextStoppedService != null) Unit
        return alarm
    }

    private fun startIntent(alarm: Alarm) = Intent(context, SmartAlarmService::class.java)
        .setAction(SmartAlarmService.ACTION_START_SMART)
        .putExtra(SmartAlarmService.EXTRA_ALARM_ID, alarm.id)
        .putExtra(SmartAlarmService.EXTRA_TARGET_TIME, alarm.nextTriggerTime)

    /** Movement scored as light sleep, one reading every ten seconds. */
    private fun sleepLightly(minutes: Int = 20, untilClosed: Boolean = true) {
        val stir = SensorManager.GRAVITY_EARTH + 0.12f
        repeat(minutes * 6) {
            now += 10_000L
            service.onSensorChanged(
                SensorEventBuilder.newBuilder()
                    .setSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
                    .setValues(floatArrayOf(0f, 0f, stir))
                    .setTimestamp(now * 1_000_000L)
                    .build()
            )
        }
        if (!untilClosed) return
        // The ring waits for the row and the motion log on another thread.
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!shadowOf(service).isStoppedBySelf && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("the window never closed", shadowOf(service).isStoppedBySelf)
    }

    private fun startedRing(): Intent? = generateSequence { shadowOf(context).nextStartedService }
        .firstOrNull { it.action == AlarmService.ACTION_START_ALARM }

    private fun assertStopped() = assertEquals(
        SmartAlarmService::class.java.name,
        generateSequence { shadowOf(context).nextStoppedService }
            .map { it.component?.className }
            .firstOrNull { it == SmartAlarmService::class.java.name }
    )

    private fun exactAlarm(): Long? =
        context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
}
