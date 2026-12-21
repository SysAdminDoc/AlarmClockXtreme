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
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Pause until a date" holds one repeating alarm back until the start of the
 * day picked, and "End pause" lets it ring at its next occurrence again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "en-rUS")
class AlarmPauseUntilDateTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)

    private val zone = ZoneId.systemDefault()
    private val resumeOn = LocalDate.now().plusDays(5)
    private val resumeAt = resumeOn.atStartOfDay(zone).toInstant().toEpochMilli()

    // The first ring on or after the resume day, as the scheduler stored it.
    private val firstRing = resumeOn.plusDays(2).atTime(18, 45).atZone(zone)
    private val weekly = Alarm(
        id = 21L,
        hour = 18,
        minute = 45,
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY)
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings(is24HourFormat = true)
        coEvery { repository.getById(21L) } returns
            weekly.copy(nextTriggerTime = firstRing.toInstant().toEpochMilli())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.listViewModel(feedback: MutableList<String>): AlarmListViewModel {
        val viewModel = AlarmListViewModel(
            context = context,
            repository = repository,
            scheduler = scheduler,
            calculator = mockk<NextAlarmCalculator>(relaxed = true),
            preferencesManager = preferencesManager,
            eventRepository = mockk<AlarmEventRepository>(relaxed = true)
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.feedbackEvents.collect { feedback += it }
        }
        return viewModel
    }

    @Test
    fun `pausing stores the start of the day picked and says when it rings again`() = runTest(dispatcher) {
        val feedback = mutableListOf<String>()
        val viewModel = listViewModel(feedback)

        viewModel.pauseAlarmUntil(weekly, resumeOn)
        advanceUntilIdle()

        coVerify { repository.updatePausedUntil(21L, resumeAt) }
        coVerify { scheduler.schedule(match { it.id == 21L && it.pausedUntilMillis == resumeAt }, any(), any()) }
        val text = feedback.single()
        assertTrue(text, text.startsWith("Paused. It rings again "))
        assertTrue(text, text.contains(firstRing.dayOfMonth.toString()))
        assertTrue(text, text.endsWith(" at 18:45"))
    }

    @Test
    fun `a one-time alarm or a day that has started is left alone`() = runTest(dispatcher) {
        val feedback = mutableListOf<String>()
        val viewModel = listViewModel(feedback)

        viewModel.pauseAlarmUntil(weekly.copy(repeatDays = emptySet()), resumeOn)
        viewModel.pauseAlarmUntil(weekly, LocalDate.now())
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.updatePausedUntil(any(), any()) }
        coVerify(exactly = 0) { scheduler.schedule(any(), any(), any()) }
        assertTrue(feedback.isEmpty())
    }

    @Test
    fun `ending a pause clears it and arms the next ring`() = runTest(dispatcher) {
        val feedback = mutableListOf<String>()
        val viewModel = listViewModel(feedback)

        viewModel.endAlarmPause(weekly.copy(pausedUntilMillis = resumeAt))
        advanceUntilIdle()

        coVerify { repository.updatePausedUntil(21L, 0L) }
        coVerify { scheduler.schedule(match { it.id == 21L && it.pausedUntilMillis == 0L }, any(), any()) }
        assertTrue(feedback.single(), feedback.single().startsWith("Pause ended. It rings "))
    }
}
