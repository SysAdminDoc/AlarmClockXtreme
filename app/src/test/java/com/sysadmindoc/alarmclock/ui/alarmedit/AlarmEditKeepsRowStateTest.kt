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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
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

/**
 * The editor rebuilds the row from its own fields, and the save replaces the
 * stored row. Anything the editor doesn't show has to come along from the
 * stored alarm, or an edit quietly resets it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmEditKeepsRowStateTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)

    private val stored = Alarm(
        id = ALARM_ID,
        hour = 6,
        minute = 30,
        label = "Run",
        sortOrder = 3_000
    ).sanitized()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        every { preferencesManager.settings } returns flowOf(AppSettings())
        coEvery { repository.save(any()) } returns ALARM_ID
        coEvery { repository.getById(ALARM_ID) } returns stored
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun editor(alarmId: Long = ALARM_ID): AlarmEditViewModel = AlarmEditViewModel(
        savedStateHandle = SavedStateHandle(mapOf("alarmId" to alarmId)),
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
    fun `an edited alarm keeps its place in the manual order`() = runTest(dispatcher) {
        val editor = editor()
        advanceUntilIdle()

        editor.updateLabel("Morning run")
        editor.save {}
        advanceUntilIdle()

        assertEquals(3_000, savedAlarm().sortOrder)
    }

    @Test
    fun `a new alarm still goes to the end of the list`() = runTest(dispatcher) {
        val editor = editor(alarmId = -1L)
        advanceUntilIdle()

        editor.save {}
        advanceUntilIdle()

        // 0 tells the repository to put it after the last alarm.
        assertEquals(0, savedAlarm().sortOrder)
    }

    @Test
    fun `an edited alarm keeps its pause until a date`() = runTest(dispatcher) {
        val resumeAt = System.currentTimeMillis() + 4 * 86_400_000L
        coEvery { repository.getById(ALARM_ID) } returns stored.copy(pausedUntilMillis = resumeAt)
        val editor = editor()
        advanceUntilIdle()

        editor.updateTime(6, 45)
        editor.save {}
        advanceUntilIdle()

        assertEquals(resumeAt, savedAlarm().pausedUntilMillis)
    }

    private companion object {
        const val ALARM_ID = 52L
    }
}
