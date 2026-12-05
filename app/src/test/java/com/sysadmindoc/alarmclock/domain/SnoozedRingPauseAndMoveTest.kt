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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issues #67 and #68 again. "Pause alarms" re-arms every alarm through
 * scheduleAt(), and so does moving the next alarm from the widget. Both
 * dropped or moved a snoozed ring without touching its countdown or its
 * snooze count, so a plain alarm kept counting down to a ring that wasn't
 * coming, and an alarm that needs a challenge to stop was ended without one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SnoozedRingPauseAndMoveTest {
    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private lateinit var calculator: NextAlarmCalculator
    private lateinit var scheduler: AlarmScheduler
    private var settings = AppSettings()

    private val plain = Alarm(
        id = ALARM_ID,
        hour = 7,
        minute = 0,
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY)
    )
    private val gated = plain.copy(challengeType = "MATH_HARD")
    private val natural = System.currentTimeMillis() + 20 * 60 * 60_000L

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
        coEvery { preferencesManager.getCurrentSettings() } answers { settings }
        every { preferencesManager.getCachedSettings() } answers { settings }
        coEvery { holidayRepository.isHoliday(any()) } returns false
        every { calculator.calculate(any<Alarm>(), any()) } returns natural
        every { calculator.calculate(any<Alarm>()) } returns natural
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
        AlarmRuntimeState.clear(context, ALARM_ID)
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
    private suspend fun snooze(target: Alarm): Long {
        val end = System.currentTimeMillis() + 9 * 60_000L
        AlarmRuntimeState.setSnoozeCount(context, target.id, 1)
        assertTrue(scheduler.scheduleSnoozeAt(target, end))
        SnoozeCountdownReceiver.schedule(context, System.currentTimeMillis(), end, target.id)
        assertTrue(countdownShown())
        coEvery { repository.getEnabled() } returns listOf(target.copy(nextTriggerTime = end))
        return end
    }

    /** What Settings does when "Pause alarms" is turned on. */
    private suspend fun pauseAlarms() {
        settings = settings.copy(pauseUntilMillis = System.currentTimeMillis() + 24 * 60 * 60_000L)
        scheduler.rescheduleAll(forceRecalculate = true)
    }

    @Test
    fun `pausing alarms takes a snoozed alarm's countdown down with its ring`() = runTest {
        val end = snooze(plain)

        pauseAlarms()

        assertFalse(ringArmedAt(end))
        assertFalse("countdown notification left behind", countdownShown())
        assertFalse("countdown update timer left armed", countdownTimerArmed())
        assertEquals(0, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    @Test
    fun `pausing alarms keeps the snoozed ring of an alarm that needs a challenge`() = runTest {
        val end = snooze(gated)

        pauseAlarms()

        assertTrue("pausing ended the snooze without the challenge", ringArmedAt(end))
        assertTrue(countdownShown())
        assertEquals(1, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    @Test
    fun `snoozing an alarm that needs a challenge still arms while alarms are paused`() = runTest {
        // Pause turned on while it rang. Snoozing used to drop the ring, which
        // ended it without the challenge.
        settings = settings.copy(pauseUntilMillis = System.currentTimeMillis() + 24 * 60 * 60_000L)
        AlarmRuntimeState.setSnoozeCount(context, ALARM_ID, 1)
        val end = System.currentTimeMillis() + 9 * 60_000L

        assertTrue(scheduler.scheduleSnoozeAt(gated, end))

        assertTrue(ringArmedAt(end))
    }

    @Test
    fun `moving a snoozed alarm ends its snooze and countdown`() = runTest {
        val end = snooze(plain)
        val later = end + 10 * 60_000L

        // The widget's +10 button.
        assertTrue(scheduler.scheduleAt(plain.copy(nextTriggerTime = end), later))

        assertTrue(ringArmedAt(later))
        assertFalse("countdown notification left behind", countdownShown())
        assertFalse("countdown update timer left armed", countdownTimerArmed())
        assertEquals(0, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    @Test
    fun `moving a snoozed alarm that needs a challenge keeps the snoozed ring`() = runTest {
        val end = snooze(gated)
        val later = end + 10 * 60_000L

        scheduler.scheduleAt(gated.copy(nextTriggerTime = end), later)

        assertTrue("the snoozed ring was moved off its time", ringArmedAt(end))
        assertFalse(ringArmedAt(later))
        assertTrue(countdownShown())
        assertEquals(1, AlarmRuntimeState.snoozeCount(context, ALARM_ID))
    }

    private companion object {
        const val ALARM_ID = 167L
    }
}
