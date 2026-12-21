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
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Pause alarms" holds a new quick alarm back until the pause is up. The
 * snackbar said it was set for twenty minutes from now anyway.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "en-rUS")
class QuickAlarmDuringPauseTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)

    // The first ring after the pause, as the scheduler stored it.
    private val firstRing = LocalDate.now().plusDays(3).atTime(LocalTime.of(18, 45))
        .atZone(ZoneId.systemDefault())

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        every { preferencesManager.getCachedSettings() } returns AppSettings(is24HourFormat = true)
        coEvery { repository.save(any()) } returns 12L
        coEvery { repository.getById(12L) } returns
            Alarm(id = 12L, hour = 18, minute = 45, nextTriggerTime = firstRing.toInstant().toEpochMilli())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun kotlinx.coroutines.test.TestScope.quickAlarmFeedback(): List<String> {
        val viewModel = AlarmListViewModel(
            context = context,
            repository = repository,
            scheduler = scheduler,
            calculator = mockk<NextAlarmCalculator>(relaxed = true),
            preferencesManager = preferencesManager,
            eventRepository = mockk<AlarmEventRepository>(relaxed = true)
        )
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.feedbackEvents.collect { events += it }
        }
        viewModel.createQuickAlarm(20)
        advanceUntilIdle()
        return events
    }

    @Test
    fun `a quick alarm made during a pause says when it first rings`() = runTest(dispatcher) {
        coEvery { preferencesManager.getCurrentSettings() } returns
            AppSettings(pauseUntilMillis = System.currentTimeMillis() + 2 * 86_400_000L)
        coEvery { scheduler.scheduleAt(any(), any(), any(), any()) } returns false

        val events = quickAlarmFeedback()

        val text = events.single()
        assertTrue(text, text.startsWith("Alarms are paused, so this one first rings "))
        assertTrue(text, text.endsWith(" at 18:45"))
        assertTrue(text, text.contains(firstRing.dayOfMonth.toString()))
    }

    @Test
    fun `a quick alarm with no pause keeps its usual message`() = runTest(dispatcher) {
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        coEvery { scheduler.scheduleAt(any(), any(), any(), any()) } returns true

        val events = quickAlarmFeedback()

        assertTrue(events.single(), events.single().startsWith("Quick alarm set for "))
        assertEquals(1, events.size)
    }
}
