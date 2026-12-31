package com.sysadmindoc.alarmclock.domain

import android.content.Context
import androidx.work.Operation
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.remote.DailyWeather
import com.sysadmindoc.alarmclock.data.remote.WeatherResponse
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarEvent
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.HolidayRepository
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.assertTrue

/**
 * An [AlarmScheduler] with the real calculator over rows kept in memory, for
 * tests about which day an alarm ends up on. Call [close] when done.
 */
internal class SchedulerHarness(private val context: Context) {
    private val originalZone: TimeZone = TimeZone.getDefault()
    val rows = mutableMapOf<Long, Alarm>()
    var settings = AppSettings()
    val holidays = mutableSetOf<LocalDate>()
    val snowDays = mutableSetOf<LocalDate>()
    /** Days with an all-day "Off" event. Set [readsCalendar] too. */
    val offDays = mutableSetOf<LocalDate>()
    var readsCalendar = false

    val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    val calculator = NextAlarmCalculator(preferencesManager)
    val repository = mockk<AlarmRepository>(relaxed = true)
    val workManager = mockk<WorkManager>(relaxed = true)
    val incidents = mockk<AlarmIncidentRepository>(relaxed = true)
    val scheduler: AlarmScheduler

    init {
        coEvery { repository.updateNextTrigger(any(), any()) } answers {
            rows.computeIfPresent(firstArg()) { _, row -> row.copy(nextTriggerTime = secondArg()) }
        }
        coEvery { repository.updateOneOffRing(any(), any(), any()) } answers {
            rows.computeIfPresent(firstArg()) { _, row ->
                row.copy(oneOffRingAt = secondArg(), oneOffReplacesDate = thirdArg())
            }
        }
        coEvery { repository.setEnabled(any(), any(), any()) } answers {
            rows.computeIfPresent(firstArg()) { _, row ->
                row.copy(isEnabled = secondArg(), nextTriggerTime = thirdArg())
            }
        }
        coEvery { repository.save(any()) } answers {
            firstArg<Alarm>().also { rows[it.id] = it }.id
        }
        coEvery { repository.delete(any()) } answers { rows.remove(firstArg<Alarm>().id) }
        coEvery { repository.getById(any()) } answers { rows[firstArg()] }
        coEvery { repository.getEnabled() } answers { rows.values.filter { it.isEnabled } }

        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.cancelUniqueWork(any()) } returns mockk<Operation>(relaxed = true)
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestUpdate(any()) } just Runs
        coEvery { preferencesManager.getCurrentSettings() } answers { settings }
        every { preferencesManager.getCachedSettings() } answers { settings }

        val holidayRepository = mockk<HolidayRepository>()
        coEvery { holidayRepository.isHoliday(any()) } answers { firstArg<LocalDate>() in holidays }
        coEvery { holidayRepository.holidayName(any()) } answers {
            if (firstArg<LocalDate>() in holidays) "Labor Day" else null
        }
        val weatherRepository = mockk<WeatherRepository>(relaxed = true)
        every { weatherRepository.getCachedWeather(any(), any()) } answers { snowForecast() }

        scheduler = AlarmScheduler(
            context = context,
            repository = repository,
            calculator = calculator,
            preferencesManager = preferencesManager,
            holidayRepository = holidayRepository,
            alarmIncidentRepository = incidents,
            weatherRepository = weatherRepository,
            calendarRepository = mockk<CalendarRepository>().also {
                every { it.hasReadPermission() } answers { readsCalendar }
                every { it.getEventsOverlapping(any(), any()) } answers {
                    Result.success(offEvents(firstArg(), secondArg()))
                }
            }
        )
    }

    fun close() {
        TimeZone.setDefault(originalZone)
        rows.keys.forEach {
            AlarmRuntimeState.clear(context, it)
            SkippedOccurrences.clear(context, it)
            HeldByPause.release(context, it)
        }
        unmockkAll()
    }

    fun moveTo(zone: ZoneId) = TimeZone.setDefault(TimeZone.getTimeZone(zone))

    suspend fun save(alarm: Alarm): Alarm {
        rows[alarm.id] = alarm
        scheduler.schedule(alarm, requestWidgetUpdate = false)
        assertTrue("the alarm was never armed", rows.getValue(alarm.id).nextTriggerTime > 0L)
        return rows.getValue(alarm.id)
    }

    /** What every skip does: the list, the notification, the tile and the watch. */
    suspend fun skip(id: Long) {
        val alarm = rows.getValue(id)
        scheduler.cancel(id, keepFollowUps = true)
        scheduler.schedule(alarm, notBeforeMillis = scheduler.markSkipped(alarm))
    }

    fun ring(id: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime =
        Instant.ofEpochMilli(rows.getValue(id).nextTriggerTime).atZone(zone).toLocalDateTime()

    private fun offEvents(from: Long, to: Long): List<CalendarEvent> = offDays.mapNotNull { day ->
        val start = day.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        CalendarEvent(1L, "Off", start, start + 24 * 60 * 60_000L, true, "", 0)
            .takeIf { it.startTime < to && it.endTime > from }
    }

    private fun snowForecast(): WeatherResponse? {
        if (snowDays.isEmpty()) return null
        val days = snowDays.sorted()
        return WeatherResponse(
            current = null,
            hourly = null,
            daily = DailyWeather(
                time = days.map { it.toString() },
                maxTemp = days.map { 28.0 },
                minTemp = days.map { 20.0 },
                weatherCode = days.map { 71 },
                precipChance = null,
                sunrise = null,
                sunset = null,
                uvIndexMax = null
            ),
            currentUnits = null
        )
    }
}
