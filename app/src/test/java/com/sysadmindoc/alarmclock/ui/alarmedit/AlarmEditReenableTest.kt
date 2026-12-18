package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Giving a switched-off alarm a new time turns it back on, the way other clock
 * apps do. On the emulator a one-time alarm that had already rung got a new
 * time and stayed off, so it never rang. Other edits leave the switch alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmEditReenableTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)

    private val switchedOff = Alarm(id = ALARM_ID, hour = 7, minute = 0, label = "Gym", isEnabled = false)
        .sanitized()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        every { preferencesManager.settings } returns flowOf(AppSettings())
        coEvery { repository.save(any()) } returns ALARM_ID
        coEvery { repository.getById(ALARM_ID) } returns switchedOff
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun editor(): AlarmEditViewModel = AlarmEditViewModel(
        savedStateHandle = SavedStateHandle(mapOf("alarmId" to ALARM_ID)),
        context = context,
        repository = repository,
        scheduler = scheduler,
        calculator = NextAlarmCalculator(AppSettings()),
        preferencesManager = preferencesManager
    ).also { it.ioDispatcher = dispatcher }

    private fun savedAlarm(): Alarm {
        val saved = slot<Alarm>()
        coVerify { repository.save(capture(saved)) }
        return saved.captured
    }

    @Test
    fun `a new time turns a switched-off alarm back on and arms it`() = runTest(dispatcher) {
        val editor = editor()
        advanceUntilIdle()

        editor.updateTime(7, 30)
        editor.save {}
        advanceUntilIdle()

        assertTrue(savedAlarm().isEnabled)
        coVerify { scheduler.schedule(any(), any(), any()) }
    }

    @Test
    fun `other edits leave a switched-off alarm off`() = runTest(dispatcher) {
        val editor = editor()
        advanceUntilIdle()

        editor.updateLabel("Gym bag")
        editor.save {}
        advanceUntilIdle()

        assertFalse(savedAlarm().isEnabled)
        coVerify(exactly = 0) { scheduler.schedule(any(), any(), any()) }
    }

    @Test
    fun `a new date turns a switched-off dated alarm back on`() = runTest(dispatcher) {
        val rang = switchedOff.copy(specificDate = LocalDate.now().minusDays(1).toString())
        coEvery { repository.getById(ALARM_ID) } returns rang
        val editor = editor()
        advanceUntilIdle()

        editor.updateSpecificDate(LocalDate.now().plusDays(3).toString())
        editor.save {}
        advanceUntilIdle()

        assertTrue(savedAlarm().isEnabled)
    }

    @Test
    fun `picking the same time again leaves it off`() = runTest(dispatcher) {
        val editor = editor()
        advanceUntilIdle()

        editor.updateTime(7, 0)
        editor.save {}
        advanceUntilIdle()

        assertFalse(savedAlarm().isEnabled)
    }

    private companion object {
        const val ALARM_ID = 41L
    }
}
