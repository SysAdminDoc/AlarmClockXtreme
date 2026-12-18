package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.CalendarSkipMarks
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Deleting an alarm a calendar tag moved, then Undo, keeps the mark of where
 * the calendar moved it from: the card's "Skipped" badge and the way back
 * when the tagged event goes away both read it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class UndoDeleteCalendarSkipTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val repository = mockk<AlarmRepository>(relaxed = true)

    private val origin = System.currentTimeMillis() + 2 * 60 * 60_000L
    private val moved = origin + 24 * 60 * 60_000L
    private val tagged = Alarm(id = 31L, hour = 7, minute = 0, isEnabled = true, nextTriggerTime = moved)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        // The real cancel clears the mark, which is what Undo has to put back.
        every { scheduler.cancel(any(), any()) } answers { CalendarSkipMarks.clear(context, firstArg()) }
        coEvery { repository.getById(tagged.id) } returns tagged
        coEvery { repository.save(any()) } answers { firstArg<Alarm>().id }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = AlarmListViewModel(
        context = context,
        repository = repository,
        scheduler = scheduler,
        calculator = mockk<NextAlarmCalculator>(relaxed = true),
        preferencesManager = mockk<PreferencesManager>(relaxed = true).also {
            every { it.getCachedSettings() } returns AppSettings()
        },
        eventRepository = mockk<AlarmEventRepository>(relaxed = true)
    )

    @Test
    fun `undo of a swipe delete brings the calendar skip mark back`() = runTest(dispatcher) {
        CalendarSkipMarks.set(context, tagged.id, origin)
        val vm = viewModel()

        vm.deleteAlarm(tagged)
        advanceUntilIdle()
        assertNull(CalendarSkipMarks.origin(context, tagged.id))

        vm.undoDelete()
        advanceUntilIdle()

        assertEquals(origin, CalendarSkipMarks.origin(context, tagged.id))
    }

    @Test
    fun `undo of a bulk delete brings it back too`() = runTest(dispatcher) {
        CalendarSkipMarks.set(context, tagged.id, origin)
        val vm = viewModel()

        vm.selectMany(setOf(tagged.id))
        vm.deleteSelected()
        advanceUntilIdle()
        vm.undoDelete()
        advanceUntilIdle()

        assertEquals(origin, CalendarSkipMarks.origin(context, tagged.id))
    }

    @Test
    fun `a delete that is kept leaves no mark behind for a later undo`() = runTest(dispatcher) {
        CalendarSkipMarks.set(context, tagged.id, origin)
        val vm = viewModel()

        vm.deleteAlarm(tagged)
        advanceUntilIdle()
        vm.confirmDelete()
        vm.undoDelete()
        advanceUntilIdle()

        assertNull(CalendarSkipMarks.origin(context, tagged.id))
    }
}
