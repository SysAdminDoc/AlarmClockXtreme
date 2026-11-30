package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Operation
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.HolidayRepository
import com.sysadmindoc.alarmclock.receiver.SnoozeCountdownReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.time.DayOfWeek
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issue #68: the snooze countdown notification and its update timer were only
 * ever taken down by the ringing service, so every other way of ending a
 * snoozed alarm (Skip next from a notification, the tile or the watch, the
 * list's Skip next, turning it off, deleting it, saving a new time) left a
 * countdown running for a ring that was no longer coming.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SnoozeEndsWithItsArmTest {
    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private lateinit var calculator: NextAlarmCalculator
    private lateinit var scheduler: AlarmScheduler

    private val alarm = Alarm(
        id = ALARM_ID,
        hour = 7,
        minute = 0,
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY)
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = mockk(relaxed = true)
        calculator = mockk()
        val preferencesManager = mockk<PreferencesManager>()
        val holidayRepository = mockk<HolidayRepository>()
        val calendarRepository = mockk<CalendarRepository>()
        val workManager = mockk<WorkManager>(relaxed = true)
        every { calendarRepository.hasReadPermission() } returns false
        mockkStatic(WorkManager::class)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.cancelUniqueWork(any()) } returns mockk<Operation>(relaxed = true)
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestUpdate(any()) } just Runs
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        coEvery { holidayRepository.isHoliday(any()) } returns false
        val weatherRepository = mockk<com.sysadmindoc.alarmclock.data.repository.WeatherRepository>(relaxed = true)
        every { weatherRepository.getCachedWeather() } returns null

        scheduler = AlarmScheduler(
            context = context,
            repository = repository,
            calculator = calculator,
            preferencesManager = preferencesManager,
            holidayRepository = holidayRepository,
            alarmIncidentRepository = mockk<AlarmIncidentRepository>(relaxed = true),
            weatherRepository = weatherRepository,
            calendarRepository = calendarRepository
        )
    }

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        SnoozeCountdownReceiver.cancel(context)
        AlarmTestRun.cancelPending(context)
        AlarmRuntimeState.clear(context, ALARM_ID)
        AlarmRuntimeState.clear(context, OTHER_ID)
        unmockkAll()
    }

    private val alarmManager get() = shadowOf(context.getSystemService(AlarmManager::class.java))

    private fun countdownShown() =
        shadowOf(context.getSystemService(NotificationManager::class.java))
            .getNotification(SnoozeCountdownReceiver.NOTIFICATION_ID) != null

    private fun countdownTimerArmed() = alarmManager.scheduledAlarms.any { scheduled ->
        scheduled.operation?.let { shadowOf(it).savedIntent.action } ==
            SnoozeCountdownReceiver.ACTION_SNOOZE_COUNTDOWN_UPDATE
    }

    private fun ringArmedAt(at: Long) = alarmManager.scheduledAlarms.any { scheduled ->
        scheduled.triggerAtMs == at &&
            scheduled.operation?.let { shadowOf(it).savedIntent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L) } == ALARM_ID
    }

    /** Snoozes [target] the way the ringing service does: count, arm, countdown. */
    private suspend fun snooze(count: Int = 1, target: Alarm = alarm): Long {
        val end = System.currentTimeMillis() + 9 * 60_000L
        AlarmRuntimeState.setSnoozeCount(context, target.id, count)
        assertTrue(scheduler.scheduleSnoozeAt(target, end))
        SnoozeCountdownReceiver.schedule(context, System.currentTimeMillis(), end, target.id)
        assertTrue(countdownShown())
        assertTrue(countdownTimerArmed())
        return end
    }

    @Test
    fun `skipping or turning off a snoozed alarm takes its countdown down`() = runTest {
        snooze()

        // Skip next (notification, tile, watch and list) and turning the
        // alarm off or deleting it all go through cancel().
        scheduler.cancel(ALARM_ID)

        assertFalse("countdown notification left behind", countdownShown())
        assertFalse("countdown update timer left armed", countdownTimerArmed())
    }

    @Test
    fun `saving a snoozed alarm at a new time ends the snooze`() = runTest {
        val end = snooze(count = 2)
        val newTime = System.currentTimeMillis() + 20 * 60 * 60_000L
        every { calculator.calculate(any<Alarm>(), any()) } returns newTime
        every { calculator.calculate(any<Alarm>()) } returns newTime

        scheduler.schedule(alarm.copy(hour = 9))

        assertFalse("countdown notification left behind", countdownShown())
        assertFalse("countdown update timer left armed", countdownTimerArmed())
        assertFalse(ringArmedAt(end))
        assertTrue(ringArmedAt(newTime))
        // The snoozes of a ring that is no longer coming must not carry into
        // the next one, or it opens with fewer snoozes than it should.
        assertEquals(0, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    @Test
    fun `a reschedule while the snoozed alarm rings again keeps its snooze count`() = runTest {
        snooze(count = 2)
        val next = System.currentTimeMillis() + 20 * 60 * 60_000L
        every { calculator.calculate(any<Alarm>(), any()) } returns next
        every { calculator.calculate(any<Alarm>()) } returns next
        // The snooze ran out and the alarm is ringing again. A clock change
        // or app update reschedule now must not hand the ring a fresh cap.
        AlarmService.activeAlarm.set(
            AlarmService.Companion.ActiveAlarmSnapshot(ALARM_ID, 1_000L, "fire-68")
        )

        scheduler.schedule(alarm)

        assertEquals(2, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    /** Issue #67: the editor saves through schedule(), so it was a way out of the challenge. */
    @Test
    fun `saving a snoozed alarm that needs a challenge keeps its snooze`() = runTest {
        val gated = alarm.copy(challengeType = "MATH_HARD")
        val end = snooze(target = gated)
        val newTime = System.currentTimeMillis() + 20 * 60 * 60_000L
        every { calculator.calculate(any<Alarm>(), any()) } returns newTime
        every { calculator.calculate(any<Alarm>()) } returns newTime

        scheduler.schedule(gated.copy(hour = 9))

        assertTrue("the snoozed ring was moved off its time", ringArmedAt(end))
        assertFalse(ringArmedAt(newTime))
        assertTrue(countdownShown())
        assertEquals(1, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    @Test
    fun `snoozing again keeps the count and the countdown`() = runTest {
        snooze(count = 1)
        val later = System.currentTimeMillis() + 15 * 60_000L
        AlarmRuntimeState.setSnoozeCount(context, ALARM_ID, 2)

        assertTrue(scheduler.scheduleSnoozeAt(alarm, later))

        assertEquals(2, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
        assertTrue(countdownShown())
        assertTrue(ringArmedAt(later))
    }

    @Test
    fun `cancelling a different alarm leaves the countdown alone`() = runTest {
        snooze()

        scheduler.cancel(OTHER_ID)

        assertTrue(countdownShown())
        assertTrue(countdownTimerArmed())
    }

    @Test
    fun `ending a test run leaves a real snooze countdown alone`() = runTest {
        snooze()
        val testAt = System.currentTimeMillis() + 5 * 60_000L
        assertTrue(AlarmTestRun.scheduleSnooze(context, ALARM_ID, 0L, "fire", testAt))

        AlarmTestRun.end(context)

        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        assertNull(notifications.getNotification(AlarmTestRun.SNOOZED_NOTIFICATION_ID))
        assertFalse(alarmManager.scheduledAlarms.any { it.triggerAtMs == testAt })
        assertNotNull(notifications.getNotification(SnoozeCountdownReceiver.NOTIFICATION_ID))
        assertTrue(countdownTimerArmed())
    }

    private companion object {
        const val ALARM_ID = 68L
        const val OTHER_ID = 69L
    }
}
