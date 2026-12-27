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
import com.sysadmindoc.alarmclock.domain.HeldByPause
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import java.time.LocalDate
import java.time.LocalTime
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Switching an alarm on during a pause said it was set for its usual time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "en-rUS")
class SwitchOnDuringPauseTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)

    private val soon = LocalDate.now().plusDays(1).atTime(LocalTime.of(6, 15))
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val alarm = Alarm(id = 5L, hour = 6, minute = 15, isEnabled = false)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        val paused = AppSettings(is24HourFormat = true, pauseUntilMillis = soon + 3 * 86_400_000L)
        every { preferencesManager.getCachedSettings() } returns paused
        coEvery { preferencesManager.getCurrentSettings() } returns paused
        mockkObject(HeldByPause)
        every { HeldByPause.dueAt(any(), any()) } returns 0L
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun TestScope.switchOn(storedTrigger: Long): String {
        coEvery { repository.getById(alarm.id) } returns alarm.copy(isEnabled = true, nextTriggerTime = storedTrigger)
        val viewModel = AlarmListViewModel(
            context = context,
            repository = repository,
            scheduler = scheduler,
            calculator = mockk<NextAlarmCalculator>(relaxed = true).also {
                every { it.calculate(any(), any()) } returns soon
            },
            preferencesManager = preferencesManager,
            eventRepository = mockk<AlarmEventRepository>(relaxed = true)
        )
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.feedbackEvents.collect { events += it }
        }
        viewModel.toggleAlarm(alarm)
        advanceUntilIdle()
        return events.single()
    }

    @Test
    fun `a dated alarm the pause covers says the pause has to end`() = runTest(dispatcher) {
        every { HeldByPause.dueAt(any(), alarm.id) } returns soon

        assertEquals(
            "Alarms are paused past this one’s date. End the pause to have it ring.",
            switchOn(storedTrigger = 0L)
        )
    }

    @Test
    fun `a repeating alarm says when it first rings after the pause`() = runTest(dispatcher) {
        val text = switchOn(storedTrigger = soon + 4 * 86_400_000L)

        assertTrue(text, text.startsWith("Alarms are paused, so this one first rings "))
    }

    @Test
    fun `an alarm the pause doesn't move keeps its usual message`() = runTest(dispatcher) {
        val text = switchOn(storedTrigger = soon)

        assertTrue(text, text.contains("06:15"))
        assertTrue(text, !text.contains("paused"))
    }
}
