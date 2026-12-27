package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.ui.alarmlist.AlarmListViewModel
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Undo used to forget everything about the skip, so it could also bring back a ring from before it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SkipUndoTest {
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

    @Test
    fun `undoing the second of two skips leaves the first one skipped`() = runTest(dispatcher) {
        phone.save(daily(1L))
        val first = phone.ring(1L)
        val viewModel = listViewModel()
        skipFromList(viewModel, 1L)
        skipFromList(viewModel, 1L)
        assertEquals(first.plusDays(2), phone.ring(1L))

        undo(viewModel)

        assertEquals(first.plusDays(1), phone.ring(1L))
        phone.scheduler.rescheduleAll(forceRecalculate = true)
        assertEquals(first.plusDays(1), phone.ring(1L))
    }

    @Test
    fun `a ring that came early and was dismissed doesn't come back`() = runTest(dispatcher) {
        val alarm = phone.save(daily(2L))
        val today = phone.ring(2L)
        phone.scheduler.handleAlarmFired(2L, firedScheduledAt = alarm.nextTriggerTime)
        assertEquals(today.plusDays(1), phone.ring(2L))
        val viewModel = listViewModel()
        skipFromList(viewModel, 2L)

        undo(viewModel)

        assertEquals(today.plusDays(1), phone.ring(2L))
    }

    @Test
    fun `a snooze the skip ended is back on`() = runTest(dispatcher) {
        val alarm = phone.save(daily(3L))
        val now = System.currentTimeMillis()
        val firstRang = now - 60_000L
        val snoozedTo = now + 9 * 60_000L
        AlarmRuntimeState.rememberOccurrence(context, 3L, firstRang)
        AlarmRuntimeState.setSnoozeCount(context, 3L, 2)
        phone.scheduler.scheduleSnoozeAt(alarm, snoozedTo)
        val viewModel = listViewModel()
        skipFromList(viewModel, 3L)
        assertEquals(0L, AlarmRuntimeState.snoozedUntil(context, 3L))

        undo(viewModel)

        assertEquals(snoozedTo, phone.rows.getValue(3L).nextTriggerTime)
        assertEquals(snoozedTo, AlarmRuntimeState.snoozedUntil(context, 3L))
        assertEquals(2, AlarmRuntimeState.snoozeCount(context, 3L))
        assertEquals(firstRang, AlarmRuntimeState.occurrenceTime(context, 3L, snoozedTo))
    }

    @Test
    fun `a skipped sunrise stays skipped when the sun comes up later at the new place`() = runTest(dispatcher) {
        phone.moveTo(ZoneId.of("America/New_York"))
        phone.settings = phone.settings.copy(lastKnownLatitude = 40.7, lastKnownLongitude = -74.0)
        phone.save(daily(4L).copy(solarOffsetMinutes = 10))
        val skipped = phone.ring(4L).toLocalDate()
        phone.skip(4L)
        assertEquals(skipped.plusDays(1), phone.ring(4L).toLocalDate())

        phone.settings = phone.settings.copy(lastKnownLatitude = 42.3, lastKnownLongitude = -83.0)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(skipped.plusDays(1), phone.ring(4L).toLocalDate())
    }

    private fun TestScope.skipFromList(viewModel: AlarmListViewModel, id: Long) {
        viewModel.skipNextOccurrence(phone.rows.getValue(id))
        advanceUntilIdle()
    }

    private fun TestScope.undo(viewModel: AlarmListViewModel) {
        viewModel.undoSkip(viewModel.skipUndo.value!!)
        advanceUntilIdle()
    }

    private fun listViewModel() = AlarmListViewModel(
        context = context,
        repository = phone.repository,
        scheduler = phone.scheduler,
        calculator = phone.calculator,
        preferencesManager = phone.preferencesManager,
        eventRepository = mockk(relaxed = true)
    )

    /** Rings about two hours from now, so nothing here depends on the time of day. */
    private fun daily(id: Long): Alarm {
        val at = LocalTime.now().plusHours(2)
        return Alarm(id = id, hour = at.hour, minute = at.minute, repeatDays = DayOfWeek.entries.toSet())
    }
}
