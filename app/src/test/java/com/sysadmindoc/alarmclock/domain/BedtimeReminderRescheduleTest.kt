package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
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
import com.sysadmindoc.alarmclock.receiver.BedtimeReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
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
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.TimeZone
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

/**
 * Issue #71: boot, app updates, time and zone changes and exact-alarm access
 * all re-arm alarms through [AlarmScheduler.rescheduleAllInBatches], and the
 * bedtime reminder was never part of it, so it was gone until bedtime was
 * switched off and on again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class BedtimeReminderRescheduleTest {

    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private lateinit var scheduler: AlarmScheduler
    private var stored = AppSettings()

    private val bedtimeOn = AppSettings(
        bedtimeEnabled = true,
        bedtimeHour = 22,
        bedtimeMinute = 30,
        bedtimeReminderMinutes = 30
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val calendarRepository = mockk<CalendarRepository>()
        every { calendarRepository.hasReadPermission() } returns false
        val workManager = mockk<WorkManager>(relaxed = true)
        mockkStatic(WorkManager::class)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.cancelUniqueWork(any()) } returns mockk<Operation>(relaxed = true)
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestUpdate(any()) } just Runs
        coEvery { preferencesManager.getCurrentSettings() } answers { stored }
        every { preferencesManager.getCachedSettings() } answers { stored }
        coEvery { repository.getEnabled() } returns emptyList()
        coEvery { repository.getNextAlarm() } returns null
        scheduler = AlarmScheduler(
            context = context,
            repository = repository,
            calculator = mockk(relaxed = true),
            preferencesManager = preferencesManager,
            holidayRepository = mockk<HolidayRepository>(relaxed = true),
            alarmIncidentRepository = mockk<AlarmIncidentRepository>(relaxed = true),
            weatherRepository = mockk(relaxed = true),
            calendarRepository = calendarRepository
        )
    }

    @After
    fun tearDown() {
        BedtimeReceiver.cancelScheduled(context)
        unmockkAll()
    }

    private fun reminderTriggers(): List<Long> =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .filter { it.operation?.let { op -> shadowOf(op).savedIntent.action } == BedtimeReceiver.ACTION_BEDTIME_REMINDER }
            .map { it.triggerAtMs }

    private fun nextAt(time: LocalTime): Long {
        val now = ZonedDateTime.now()
        var next = now.with(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next.toInstant().toEpochMilli()
    }

    @Test
    fun `a boot or clock change reschedule arms the bedtime reminder`() = runTest {
        stored = bedtimeOn

        scheduler.rescheduleAllInBatches(forceRecalculate = true)

        assertEquals(listOf(nextAt(LocalTime.of(22, 0))), reminderTriggers())
    }

    @Test
    fun `the exact alarm access reschedule arms it too`() = runTest {
        stored = bedtimeOn

        scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(listOf(nextAt(LocalTime.of(22, 0))), reminderTriggers())
    }

    @Test
    fun `with bedtime off a reschedule takes a leftover reminder down`() = runTest {
        BedtimeReceiver.schedule(context, nextAt(LocalTime.of(22, 0)))
        stored = AppSettings(bedtimeEnabled = false)

        scheduler.rescheduleAllInBatches()

        assertTrue(reminderTriggers().isEmpty())
    }

    @Test
    fun `a reschedule writes the flag the reminder falls back on`() = runTest {
        val mirror = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        mirror.edit().putBoolean("bedtime_reschedule", false).commit()
        stored = bedtimeOn

        scheduler.rescheduleAllInBatches()

        assertTrue(mirror.getBoolean("bedtime_reschedule", false))
    }

    @Test
    fun `bedtime follows the next alarm when that is turned on`() = runTest {
        // A fixed zone, so no clock change sits between bedtime and the alarm.
        val savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            stored = bedtimeOn.copy(bedtimeFromNextAlarm = true, sleepGoalHours = 8, sleepGoalMinutes = 0)
            coEvery { preferencesManager.update(any()) } coAnswers {
                stored = firstArg<(AppSettings) -> AppSettings>()(stored)
            }
            // Ten hours out, so its bedtime is still ahead whenever this runs.
            val wake = ZonedDateTime.now().plusHours(10).withSecond(0).withNano(0)
            val alarm = Alarm(
                id = 1L,
                hour = wake.hour,
                minute = wake.minute,
                isEnabled = true,
                nextTriggerTime = wake.toInstant().toEpochMilli()
            )
            coEvery { repository.getNextAlarm() } returns alarm
            coEvery { repository.getEnabled() } returns listOf(alarm)

            // Runs after every arm, disarm and reschedule of an alarm.
            scheduler.syncBedtimeDndRule()

            val bedtime = wake.minusHours(8).toLocalTime()
            assertEquals(bedtime.hour, stored.bedtimeHour)
            assertEquals(bedtime.minute, stored.bedtimeMinute)
            assertEquals(listOf(nextAt(bedtime.minusMinutes(30))), reminderTriggers())
        } finally {
            TimeZone.setDefault(savedZone)
        }
    }

    @Test
    fun `a long snooze doesn't move bedtime to the snoozed ring`() = runTest {
        val savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            stored = bedtimeOn.copy(bedtimeFromNextAlarm = true, sleepGoalHours = 8, sleepGoalMinutes = 0)
            coEvery { preferencesManager.update(any()) } coAnswers {
                stored = firstArg<(AppSettings) -> AppSettings>()(stored)
            }
            val daily = Alarm(
                id = SNOOZED_ID,
                hour = 7,
                minute = 0,
                isEnabled = true,
                repeatDays = DayOfWeek.values().toSet()
            )
            // A twelve-hour snooze: a bedtime counted from it falls four hours
            // from now, so it would be applied. It's kept off 06:30 and 07:00,
            // where that bedtime would match one of the right answers below.
            var snoozeWall = ZonedDateTime.now().plusHours(12).withSecond(0).withNano(0)
            if (snoozeWall.toLocalTime() == LocalTime.of(6, 30) || snoozeWall.toLocalTime() == LocalTime.of(7, 0)) {
                snoozeWall = snoozeWall.plusHours(1)
            }
            val snoozeAt = snoozeWall.toInstant().toEpochMilli()
            // What the alarm row reads once the snooze is written to it.
            val snoozedRow = daily.copy(nextTriggerTime = snoozeAt)
            coEvery { repository.getEnabled() } returns listOf(snoozedRow)
            coEvery { repository.getNextAlarm() } returns snoozedRow

            scheduler.scheduleSnoozeAt(daily, snoozeAt)

            // Bedtime counts from the next regular 07:00 (23:00), or stays at
            // 22:30 when that is more than a day off. Never 07:00.
            val bedtime = "%02d:%02d".format(stored.bedtimeHour, stored.bedtimeMinute)
            assertTrue("bedtime moved to $bedtime", bedtime == "23:00" || bedtime == "22:30")
        } finally {
            AlarmRuntimeState.clear(context, SNOOZED_ID)
            TimeZone.setDefault(savedZone)
        }
    }

    @Test
    fun `bedtime stays put while following the next alarm is off`() = runTest {
        stored = bedtimeOn
        coEvery { preferencesManager.update(any()) } coAnswers {
            stored = firstArg<(AppSettings) -> AppSettings>()(stored)
        }
        coEvery { repository.getNextAlarm() } returns Alarm(
            id = 1L,
            hour = 6,
            minute = 15,
            isEnabled = true,
            nextTriggerTime = nextAt(LocalTime.of(6, 15))
        )

        scheduler.syncBedtimeDndRule()

        assertEquals(22, stored.bedtimeHour)
        assertEquals(30, stored.bedtimeMinute)
    }

    private companion object {
        const val SNOOZED_ID = 71_001L
    }
}
