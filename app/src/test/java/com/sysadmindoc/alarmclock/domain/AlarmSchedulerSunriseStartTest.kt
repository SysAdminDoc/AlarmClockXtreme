package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.HolidayRepository
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.receiver.SunriseStartReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.SmartAlarmService
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import com.sysadmindoc.alarmclock.worker.HueSunriseWorker
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import java.time.DayOfWeek
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * #63: a sunrise queued as delayed work waits for a Doze maintenance window, so
 * on a sleeping phone it could start after the alarm and be skipped. These
 * check that the ramp's start rides an exact allow-while-idle alarm instead,
 * and that the alarm hands the ramp to expedited work.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmSchedulerSunriseStartTest {
    private lateinit var context: Context
    private lateinit var calculator: NextAlarmCalculator
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: AlarmScheduler
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val enqueued = mutableListOf<Enqueued>()

    private data class Enqueued(
        val name: String,
        val policy: ExistingWorkPolicy,
        val request: OneTimeWorkRequest
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        calculator = mockk()
        workManager = mockk(relaxed = true)
        val preferencesManager = mockk<PreferencesManager>()
        val holidayRepository = mockk<HolidayRepository>()
        val calendarRepository = mockk<CalendarRepository>()
        val weatherRepository = mockk<WeatherRepository>(relaxed = true)
        every { calendarRepository.hasReadPermission() } returns false
        every { weatherRepository.getCachedWeather() } returns null
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        coEvery { holidayRepository.isHoliday(any()) } returns false

        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.cancelUniqueWork(any()) } returns mockk<Operation>(relaxed = true)
        every {
            workManager.enqueueUniqueWork(any<String>(), any(), any<OneTimeWorkRequest>())
        } answers {
            enqueued += Enqueued(firstArg(), secondArg(), thirdArg())
            mockk(relaxed = true)
        }

        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestUpdate(any()) } just Runs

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
        unmockkAll()
    }

    @Test
    fun aSunriseAheadIsStartedByAnExactAlarmAtTheStartOfTheRamp() = runTest {
        val trigger = System.currentTimeMillis() + 60 * MINUTE
        every { calculator.calculate(any<Alarm>(), any()) } returns trigger

        scheduler.schedule(sunriseAlarm(), requestWidgetUpdate = false)

        val start = sunriseStartAlarms().single()
        assertEquals(AlarmManager.RTC_WAKEUP, start.type)
        assertEquals(trigger - 15 * MINUTE, start.triggerAtMs)
        assertTrue(start.isAllowWhileIdle)
        val intent = shadowOf(start.operation).savedIntent
        assertEquals(SunriseStartReceiver.ACTION_START_SUNRISE, intent.action)
        assertEquals(ALARM_ID, intent.getLongExtra(SunriseStartReceiver.EXTRA_ALARM_ID, -1L))
        assertEquals(trigger - 15 * MINUTE, intent.getLongExtra(SunriseStartReceiver.EXTRA_RAMP_START, 0L))
        assertEquals(trigger, intent.getLongExtra(SunriseStartReceiver.EXTRA_RAMP_END, 0L))
        // Nothing waits in WorkManager, where Doze could hold it past the alarm,
        // and a ramp an earlier schedule queued there is dropped.
        assertTrue(sunriseWork().isEmpty())
        verify { workManager.cancelUniqueWork(SUNRISE_WORK) }
    }

    @Test
    fun theStartAlarmHandsTheRampToExpeditedWork() {
        val rampStart = System.currentTimeMillis()
        val rampEnd = rampStart + 15 * MINUTE

        SunriseStartReceiver().onReceive(
            context,
            Intent(context, SunriseStartReceiver::class.java)
                .setAction(SunriseStartReceiver.ACTION_START_SUNRISE)
                .putExtra(SunriseStartReceiver.EXTRA_ALARM_ID, ALARM_ID)
                .putExtra(SunriseStartReceiver.EXTRA_RAMP_START, rampStart)
                .putExtra(SunriseStartReceiver.EXTRA_RAMP_END, rampEnd)
        )

        val work = sunriseWork().single()
        assertEquals(ExistingWorkPolicy.REPLACE, work.policy)
        assertTrue(work.request.workSpec.expedited)
        assertEquals(0L, work.request.workSpec.initialDelay)
        val input = work.request.workSpec.input
        assertEquals(ALARM_ID, input.getLong(HueSunriseWorker.KEY_ALARM_ID, -1L))
        assertEquals(rampStart, input.getLong(HueSunriseWorker.KEY_RAMP_START, 0L))
        assertEquals(rampEnd, input.getLong(HueSunriseWorker.KEY_RAMP_END, 0L))
    }

    @Test
    fun aStartAlarmWithoutItsRampIsIgnored() {
        SunriseStartReceiver().onReceive(
            context,
            Intent(context, SunriseStartReceiver::class.java)
                .setAction(SunriseStartReceiver.ACTION_START_SUNRISE)
                .putExtra(SunriseStartReceiver.EXTRA_ALARM_ID, ALARM_ID)
        )

        assertTrue(sunriseWork().isEmpty())
    }

    @Test
    fun aRampAlreadyUnderwayStartsNowInsteadOfWaitingForAnAlarm() = runTest {
        val trigger = System.currentTimeMillis() + 5 * MINUTE
        every { calculator.calculate(any<Alarm>(), any()) } returns trigger

        scheduler.schedule(sunriseAlarm(), requestWidgetUpdate = false)

        assertTrue(sunriseStartAlarms().isEmpty())
        val work = sunriseWork().single()
        assertEquals(ExistingWorkPolicy.REPLACE, work.policy)
        assertTrue(work.request.workSpec.expedited)
        assertEquals(0L, work.request.workSpec.initialDelay)
        assertEquals(
            trigger - 15 * MINUTE,
            work.request.workSpec.input.getLong(HueSunriseWorker.KEY_RAMP_START, 0L)
        )
        assertEquals(trigger, work.request.workSpec.input.getLong(HueSunriseWorker.KEY_RAMP_END, 0L))
    }

    @Test
    fun aSnoozeLeavesTheLightsAsTheyAre() = runTest {
        scheduler.scheduleSnooze(sunriseAlarm(), customMinutes = 5)

        // The sunrise ended with the ring. A second one would start at 1%.
        assertTrue(sunriseWork().isEmpty())
        assertTrue(sunriseStartAlarms().isEmpty())
    }

    @Test
    fun aRescheduleDuringASnoozeLeavesTheLightsAsTheyAre() = runTest {
        scheduler.scheduleSnooze(sunriseAlarm(), customMinutes = 5)
        val snoozedUntil = AlarmRuntimeState.snoozedUntil(context, ALARM_ID)
        assertTrue(snoozedUntil > System.currentTimeMillis())

        scheduler.scheduleAt(sunriseAlarm(), snoozedUntil, requestWidgetUpdate = false)

        assertTrue(sunriseWork().isEmpty())
    }

    @Test
    fun aLongSnoozeGetsAWholeSunriseOfItsOwn() = runTest {
        val until = System.currentTimeMillis() + 60 * MINUTE

        scheduler.scheduleSnoozeAt(sunriseAlarm(), until)

        assertEquals(until - 15 * MINUTE, sunriseStartAlarms().single().triggerAtMs)
        assertTrue(sunriseWork().isEmpty())
    }

    @Test
    fun aSnoozeStartsNoLightSleepWindow() = runTest {
        val alarm = sunriseAlarm().copy(smartAlarmEnabled = true, smartAlarmWindowMinutes = 30)

        scheduler.scheduleSnooze(alarm, customMinutes = 20)
        assertTrue(smartWindowStarts().isEmpty())

        // The next morning's ring still gets its window.
        val trigger = System.currentTimeMillis() + 20 * MINUTE
        AlarmRuntimeState.clear(context, ALARM_ID)
        every { calculator.calculate(any<Alarm>(), any()) } returns trigger
        scheduler.schedule(alarm, requestWidgetUpdate = false)
        assertEquals(1, smartWindowStarts().size)
    }

    @Test
    fun turningTheSunriseOffClearsItsStartAlarm() = runTest {
        every { calculator.calculate(any<Alarm>(), any()) } returns
            System.currentTimeMillis() + 60 * MINUTE
        scheduler.schedule(sunriseAlarm(), requestWidgetUpdate = false)
        assertEquals(1, sunriseStartAlarms().size)

        scheduler.schedule(sunriseAlarm().copy(hueEnabled = false), requestWidgetUpdate = false)

        assertTrue(sunriseStartAlarms().isEmpty())
        assertTrue(sunriseWork().isEmpty())
    }

    @Test
    fun aOneTimeAlarmEndedEarlyTakesItsSunriseWithIt() = runTest {
        val alarm = sunriseAlarm().copy(repeatDays = emptySet())
        coEvery { repository.getById(ALARM_ID) } returns alarm
        val snoozedUntil = System.currentTimeMillis() + 60 * MINUTE
        scheduler.scheduleSnoozeAt(alarm, snoozedUntil)
        assertEquals(1, sunriseStartAlarms().size)
        clearMocks(workManager, answers = false)

        scheduler.handleAlarmFired(ALARM_ID, snoozedUntil)

        assertTrue(sunriseStartAlarms().isEmpty())
        verify { workManager.cancelUniqueWork(SUNRISE_WORK) }
    }

    @Test
    fun cancellingTheAlarmClearsItsStartAlarm() = runTest {
        every { calculator.calculate(any<Alarm>(), any()) } returns
            System.currentTimeMillis() + 60 * MINUTE
        scheduler.schedule(sunriseAlarm(), requestWidgetUpdate = false)
        assertEquals(1, sunriseStartAlarms().size)

        scheduler.cancel(ALARM_ID)

        assertTrue(sunriseStartAlarms().isEmpty())
        verify { workManager.cancelUniqueWork(SUNRISE_WORK) }
    }

    private fun sunriseStartAlarms(): List<ShadowAlarmManager.ScheduledAlarm> =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter {
            it.operation != null &&
                shadowOf(it.operation).savedIntent.component?.className ==
                SunriseStartReceiver::class.java.name
        }

    /** Smart alarm windows opened now or waiting on an alarm of their own. */
    private fun smartWindowStarts(): List<Intent> {
        val name = SmartAlarmService::class.java.name
        val started = generateSequence { shadowOf(context as Application).nextStartedService }.toList()
        val armed = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .mapNotNull { it.operation }
            .map { shadowOf(it).savedIntent }
        return (started + armed).filter { it.component?.className == name }
    }

    private fun sunriseWork(): List<Enqueued> = enqueued.filter { it.name == SUNRISE_WORK }

    private fun sunriseAlarm(): Alarm = Alarm(
        id = ALARM_ID,
        hour = 7,
        minute = 30,
        label = "Morning",
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY),
        hueEnabled = true,
        huePreWakeMinutes = 15
    )

    private companion object {
        const val ALARM_ID = 42L
        const val MINUTE = 60_000L
        val SUNRISE_WORK = HueSunriseWorker.uniqueName(ALARM_ID)
    }
}
