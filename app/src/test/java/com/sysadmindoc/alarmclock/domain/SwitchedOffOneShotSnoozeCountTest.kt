package com.sysadmindoc.alarmclock.domain

import android.app.Application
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
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A one-shot the scheduler switches off itself (its time already passed, or a
 * restart finds it already rang) starts its next ring with no snoozes used.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SwitchedOffOneShotSnoozeCountTest {

    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private lateinit var calculator: NextAlarmCalculator
    private lateinit var scheduler: AlarmScheduler

    private val past = System.currentTimeMillis() - 60 * 60_000L
    private val oneShot = Alarm(id = 77L, hour = 7, minute = 0, isEnabled = true, nextTriggerTime = past)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = mockk(relaxed = true)
        calculator = mockk()
        val preferencesManager: PreferencesManager = mockk()
        val holidayRepository: HolidayRepository = mockk()
        val weatherRepository: WeatherRepository = mockk(relaxed = true)
        val calendarRepository: CalendarRepository = mockk()
        val workManager: WorkManager = mockk(relaxed = true)
        every { calendarRepository.hasReadPermission() } returns false
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.cancelUniqueWork(any()) } returns mockk<Operation>(relaxed = true)
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestUpdate(any()) } just Runs
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        coEvery { holidayRepository.isHoliday(any()) } returns false
        every { weatherRepository.getCachedWeather() } returns null
        every { calculator.calculate(any<Alarm>(), any()) } returns past
        coEvery { repository.getById(oneShot.id) } returns oneShot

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
        // A snoozed ring that never ended: the process died mid-snooze.
        AlarmRuntimeState.setSnoozeCount(context, oneShot.id, 3)
    }

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        unmockkAll()
    }

    @Test
    fun `a one-shot whose time already passed is switched off with its count cleared`() = runTest {
        scheduler.schedule(oneShot, requestWidgetUpdate = false)

        assertEquals(0, AlarmRuntimeState.snoozeCount(context, oneShot.id))
    }

    @Test
    fun `a one-shot a restart finds already rang is switched off with its count cleared`() = runTest {
        coEvery { repository.getEnabled() } returns listOf(oneShot)
        DirectBootAlarmCache.recordFired(context, oneShot.id, triggerTime = past, firedAt = past)

        scheduler.rescheduleAllInBatches()

        assertEquals(0, AlarmRuntimeState.snoozeCount(context, oneShot.id))
    }

    @Test
    fun `a ring of it that is still going keeps its count`() = runTest {
        AlarmService.activeAlarm.set(AlarmService.Companion.ActiveAlarmSnapshot(oneShot.id, past, "fire", false))

        scheduler.schedule(oneShot, requestWidgetUpdate = false)

        assertEquals(3, AlarmRuntimeState.snoozeCount(context, oneShot.id))
    }
}
