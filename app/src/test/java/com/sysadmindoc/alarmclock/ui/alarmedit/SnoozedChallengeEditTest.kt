package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #67: while an alarm that needs a challenge to stop is snoozed, the
 * editor could save it with no challenge (or one that stops on its own), and
 * the snoozed ring then stopped without anything solved. Other edits still
 * save, and an alarm without a challenge can change freely.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SnoozedChallengeEditTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)

    private val gated = Alarm(
        id = ALARM_ID,
        hour = 7,
        minute = 0,
        label = "Work",
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
        challengeType = "MATH_HARD",
        nextTriggerTime = System.currentTimeMillis() + 9 * 60_000L
    ).sanitized()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        every { preferencesManager.settings } returns flowOf(AppSettings())
        coEvery { repository.save(any()) } returns ALARM_ID
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        AlarmRuntimeState.clear(context, ALARM_ID)
    }

    private fun editorFor(alarm: Alarm): AlarmEditViewModel {
        coEvery { repository.getById(ALARM_ID) } returns alarm
        return AlarmEditViewModel(
            savedStateHandle = SavedStateHandle(mapOf("alarmId" to ALARM_ID)),
            context = context,
            repository = repository,
            scheduler = scheduler,
            calculator = NextAlarmCalculator(AppSettings()),
            preferencesManager = preferencesManager
        ).also {
            // The save copies its photo on this dispatcher; the test one keeps
            // the whole save inside advanceUntilIdle.
            it.ioDispatcher = dispatcher
        }
    }

    private fun markSnoozed() {
        AlarmRuntimeState.setSnoozeCount(context, ALARM_ID, 1)
        AlarmRuntimeState.setSnoozedUntil(context, ALARM_ID, gated.nextTriggerTime)
    }

    @Test
    fun `a snoozed challenge alarm can't be saved without its challenge`() = runTest(dispatcher) {
        markSnoozed()
        val editor = editorFor(gated)
        advanceUntilIdle()
        var saved = false

        editor.updateChallengeType("NONE")
        editor.save { saved = true }
        advanceUntilIdle()

        assertFalse(saved)
        assertEquals(context.getString(R.string.snoozed_challenge_refused), editor.uiState.value.saveError)
        coVerify(exactly = 0) { repository.save(any()) }
        coVerify(exactly = 0) { scheduler.schedule(any(), any(), any()) }
        coVerify(exactly = 0) { scheduler.cancel(any(), any()) }
    }

    @Test
    fun `a snoozed challenge alarm can't be set to stop when its sound ends`() = runTest(dispatcher) {
        markSnoozed()
        val editor = editorFor(gated)
        advanceUntilIdle()
        var saved = false

        editor.updateDismissAtRingtoneEnd(true)
        editor.save { saved = true }
        advanceUntilIdle()

        assertFalse(saved)
        coVerify(exactly = 0) { repository.save(any()) }
    }

    @Test
    fun `other changes to a snoozed challenge alarm still save`() = runTest(dispatcher) {
        markSnoozed()
        val editor = editorFor(gated)
        advanceUntilIdle()
        var saved = false

        editor.updateLabel("Gym")
        editor.save { saved = true }
        advanceUntilIdle()

        assertTrue(saved)
        assertNull(editor.uiState.value.saveError)
        coVerify { repository.save(match { it.label == "Gym" && it.challengeType == "MATH_HARD" }) }
    }

    @Test
    fun `a challenge alarm that isn't snoozed can drop its challenge`() = runTest(dispatcher) {
        val editor = editorFor(gated)
        advanceUntilIdle()
        var saved = false

        editor.updateChallengeType("NONE")
        editor.save { saved = true }
        advanceUntilIdle()

        assertTrue(saved)
        coVerify { repository.save(match { it.challengeType == "NONE" }) }
    }

    private companion object {
        const val ALARM_ID = 267L
    }
}
