package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.ui.alarmlist.AlarmListViewModel
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import org.robolectric.annotation.Config

/**
 * "Skip next" was only a later stored time, so any pass that worked the alarm
 * out again brought the skipped day back: a clock correction, a pause or
 * vacation change, exact alarms granted back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SkippedRingStaysSkippedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var phone: SchedulerHarness

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        phone = SchedulerHarness(context)
    }

    @After
    fun tearDown() {
        phone.close()
        Dispatchers.resetMain()
    }

    private fun listViewModel() = AlarmListViewModel(
        context = context,
        repository = phone.repository,
        scheduler = phone.scheduler,
        calculator = phone.calculator,
        preferencesManager = phone.preferencesManager,
        eventRepository = mockk<AlarmEventRepository>(relaxed = true)
    )

    @Test
    fun `a forced reschedule leaves the skipped ring skipped`() = runTest(dispatcher) {
        val first = phone.save(daily(1L)).let { phone.ring(1L) }

        phone.skip(1L)
        assertEquals(first.plusDays(1), phone.ring(1L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(first.plusDays(1), phone.ring(1L))
    }

    @Test
    fun `so does a pause that is started and ended again`() = runTest(dispatcher) {
        val first = phone.save(daily(2L)).let { phone.ring(2L) }
        phone.skip(2L)

        phone.settings = phone.settings.copy(pauseUntilMillis = System.currentTimeMillis() + 60 * 60_000L)
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        phone.settings = phone.settings.copy(pauseUntilMillis = 0L)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(first.plusDays(1), phone.ring(2L))
    }

    @Test
    fun `a flight doesn't bring it back either`() = runTest(dispatcher) {
        phone.moveTo(ZoneId.of("America/New_York"))
        val first = phone.save(daily(3L)).let { phone.ring(3L) }
        phone.skip(3L)

        phone.moveTo(ZoneId.of("America/Los_Angeles"))
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(first.plusDays(1), phone.ring(3L))
    }

    @Test
    fun `skipping from the list the day before a holiday lands after the holiday`() = runTest(dispatcher) {
        phone.settings = phone.settings.copy(holidayAutoSkipEnabled = true)
        val alarm = phone.save(daily(4L).copy(skipOnHolidays = true))
        val first = phone.ring(4L)
        phone.holidays += first.toLocalDate().plusDays(1)

        listViewModel().skipNextOccurrence(alarm)
        advanceUntilIdle()

        assertEquals(first.plusDays(2), phone.ring(4L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(first.plusDays(2), phone.ring(4L))
    }

    @Test
    fun `undo puts the skipped ring back and forgets the skip`() = runTest(dispatcher) {
        val alarm = phone.save(daily(5L))
        val first = phone.ring(5L)
        val viewModel = listViewModel()
        viewModel.skipNextOccurrence(alarm)
        advanceUntilIdle()
        val offer = viewModel.skipUndo.value
        assertNotNull(offer)
        assertNotNull(SkippedOccurrences.find(context, 5L))

        viewModel.undoSkip(offer!!)
        advanceUntilIdle()

        assertEquals(first, phone.ring(5L))
        assertNull(SkippedOccurrences.find(context, 5L))
        assertNull(viewModel.skipUndo.value)
    }

    @Test
    fun `undoing a delete brings the skip back with the alarm`() = runTest(dispatcher) {
        phone.save(daily(6L))
        phone.skip(6L)
        val skipped = phone.rows.getValue(6L)
        val nextRing = phone.ring(6L)
        val viewModel = listViewModel()

        viewModel.deleteAlarm(skipped)
        advanceUntilIdle()
        assertNull(SkippedOccurrences.find(context, 6L))
        viewModel.undoDelete()
        advanceUntilIdle()
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(nextRing, phone.ring(6L))
    }

    @Test
    fun `switching the alarm off and on forgets the skip`() = runTest(dispatcher) {
        val first = phone.save(daily(7L)).let { phone.ring(7L) }
        phone.skip(7L)

        phone.scheduler.cancel(7L)
        phone.scheduler.schedule(phone.rows.getValue(7L))

        assertEquals(first, phone.ring(7L))
    }

    @Test
    fun `skipping a ring moved ahead from the widget skips its own time too`() = runTest(dispatcher) {
        val alarm = phone.save(daily(8L))
        val first = phone.ring(8L)
        assertTrue(phone.scheduler.scheduleAt(alarm, alarm.nextTriggerTime - 10 * 60_000L))
        assertEquals(first.minusMinutes(10), phone.ring(8L))

        phone.skip(8L)

        assertEquals(first.plusDays(1), phone.ring(8L))
    }

    @Test
    fun `an alarm that rang early for snow doesn't ring again at its own time`() = runTest(dispatcher) {
        val first = nextRingOf(daily(9L))
        phone.snowDays += first.toLocalDate()
        phone.save(daily(9L).copy(weatherEarlyMinutes = 15))
        assertEquals(first.minusMinutes(15), phone.ring(9L))

        phone.scheduler.handleAlarmFired(9L, firedScheduledAt = phone.rows.getValue(9L).nextTriggerTime)

        assertEquals(first.plusDays(1), phone.ring(9L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(first.plusDays(1), phone.ring(9L))
    }

    @Test
    fun `an alarm smart wake rang early stays done after a reschedule`() = runTest(dispatcher) {
        val alarm = phone.save(daily(10L))
        val first = phone.ring(10L)

        phone.scheduler.handleAlarmFired(10L, firedScheduledAt = alarm.nextTriggerTime)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(first.plusDays(1), phone.ring(10L))
    }

    @Test
    fun `a new sound keeps the skip and a new time doesn't`() {
        val alarm = daily(11L)

        assertTrue(alarm.ringsOnTheSameScheduleAs(alarm.copy(label = "Gym", ringtoneUri = "content://tone", volume = 40)))
        assertFalse(alarm.ringsOnTheSameScheduleAs(alarm.copy(minute = 30)))
        assertFalse(alarm.ringsOnTheSameScheduleAs(alarm.copy(repeatDays = setOf(DayOfWeek.MONDAY))))
        assertFalse(alarm.ringsOnTheSameScheduleAs(alarm.copy(monthlyDay = 3)))
    }

    private fun nextRingOf(alarm: Alarm): LocalDateTime =
        java.time.Instant.ofEpochMilli(phone.calculator.calculate(alarm))
            .atZone(ZoneId.systemDefault()).toLocalDateTime()

    // Twelve hours out, so a 15-minute lead or a 10-minute move stays ahead of
    // now whenever the suite runs.
    private fun daily(id: Long): Alarm {
        val time = LocalTime.now().plusHours(12)
        return Alarm(
            id = id,
            hour = time.hour,
            minute = time.minute,
            isEnabled = true,
            repeatDays = DayOfWeek.entries.toSet()
        )
    }
}
