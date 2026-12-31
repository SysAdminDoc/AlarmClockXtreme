package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.SnoozeCapPolicy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

/** With snoozes unlimited, an alarm in an empty home rang and snoozed until the battery died. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UnansweredSnoozeCapTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val unlimited = Alarm(id = 1L, hour = 7, minute = 0, snoozeEnabled = true, maxSnoozeCount = 0)
    private var service: AlarmService? = null

    @Before
    fun setUp() {
        // A snooze by hand calls off the emergency contact, which WorkManager holds.
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    @After
    fun tearDown() {
        service?.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
        AlarmRuntimeState.clear(context, unlimited.id)
    }

    @Test
    fun `an unlimited alarm ends after five rounds nobody answers`() {
        assertTrue(snoozesAgain(unlimited, rounds = 4))
        assertFalse(snoozesAgain(unlimited, rounds = 5))
    }

    @Test
    fun `an alarm with its own limit keeps to that one`() {
        val eight = unlimited.copy(maxSnoozeCount = 8)

        assertTrue(snoozesAgain(eight, rounds = 7))
        assertFalse(snoozesAgain(eight, rounds = 8))
    }

    @Test
    fun `the rounds go when the ring is over`() {
        AlarmRuntimeState.setSnoozeCount(context, 1L, 5)
        AlarmRuntimeState.setUnansweredRounds(context, 1L, 5)
        assertEquals(5, AlarmRuntimeState.unansweredRounds(context, 1L))

        AlarmRuntimeState.clear(context, 1L)
        AlarmRuntimeState.setSnoozeCount(context, 1L, 1)

        assertEquals(0, AlarmRuntimeState.unansweredRounds(context, 1L))
    }

    @Test
    fun `snoozing by hand starts the count over`() {
        AlarmRuntimeState.setSnoozeCount(context, 1L, 4)
        AlarmRuntimeState.setUnansweredRounds(context, 1L, 4)
        val due = System.currentTimeMillis()
        val service = ringingService()
        service.onStartCommand(command(AlarmService.ACTION_START_ALARM, due), 0, 1)
        await("the alarm never rang") { AlarmService.activeAlarm.get()?.alarmId == 1L }

        service.onStartCommand(command(AlarmService.ACTION_SNOOZE, due), 0, 2)

        await("the snooze was never counted") { AlarmRuntimeState.snoozeCount(context, 1L) == 5 }
        assertEquals(0, AlarmRuntimeState.unansweredRounds(context, 1L))
    }

    private fun snoozesAgain(alarm: Alarm, rounds: Int) = SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(
        alarm = alarm,
        snoozeCount = rounds,
        autoSnoozeOnTimeoutEnabled = true,
        unansweredRounds = rounds
    )

    private fun command(action: String, due: Long) = Intent(context, AlarmService::class.java)
        .setAction(action)
        .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 1L)
        .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, due)
        .putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, "fire-1")

    private fun ringingService(): AlarmService {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        AlarmService.createNotificationChannels(context)
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(1L) } returns unlimited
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
            service = it
        }
    }

    private fun await(failure: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(failure, done())
    }
}
