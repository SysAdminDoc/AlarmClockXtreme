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
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #67: snoozing an alarm that needs a challenge to dismiss, then using
 * the list's Skip next, switch or delete, ended it without the challenge.
 * A skip planned before the alarm first rings, and alarms without a
 * challenge, keep working as before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SnoozedChallengeListTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val calculator = mockk<NextAlarmCalculator>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)

    private val snoozeEnd = System.currentTimeMillis() + 9 * 60_000L

    private fun alarm(id: Long, challenge: String) = Alarm(
        id = id,
        hour = 7,
        minute = 0,
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
        challengeType = challenge,
        nextTriggerTime = snoozeEnd
    )

    private val gated = alarm(CHALLENGE_ID, "MATH_HARD")
    private val plain = alarm(PLAIN_ID, "NONE")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        coEvery { repository.getById(CHALLENGE_ID) } returns gated
        coEvery { repository.getById(PLAIN_ID) } returns plain
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        runtimeState().edit().clear().commit()
    }

    private fun runtimeState() =
        context.getSharedPreferences("alarm_runtime_state", Context.MODE_PRIVATE)

    /** What the ringing service leaves behind once the alarm is snoozed. */
    private fun markSnoozed(id: Long) {
        AlarmRuntimeState.setSnoozeCount(context, id, 1)
    }

    private fun viewModel() = AlarmListViewModel(
        context = context,
        repository = repository,
        scheduler = scheduler,
        calculator = calculator,
        preferencesManager = preferencesManager,
        eventRepository = mockk<AlarmEventRepository>(relaxed = true)
    )

    @Test
    fun `skip next refuses a snoozed alarm that needs a challenge`() = runTest(dispatcher) {
        markSnoozed(CHALLENGE_ID)

        viewModel().skipNextOccurrence(gated)
        advanceUntilIdle()

        coVerify(exactly = 0) { scheduler.cancel(CHALLENGE_ID, any()) }
        coVerify(exactly = 0) { scheduler.scheduleAt(any(), any(), any()) }
    }

    @Test
    fun `switching off or deleting a snoozed challenge alarm is refused`() = runTest(dispatcher) {
        markSnoozed(CHALLENGE_ID)
        val vm = viewModel()

        vm.toggleAlarm(gated)
        vm.forceDisableAlarm(gated)
        vm.deleteAlarm(gated)
        vm.selectMany(setOf(CHALLENGE_ID))
        vm.disableSelected()
        advanceUntilIdle()
        vm.selectMany(setOf(CHALLENGE_ID))
        vm.deleteSelected()
        advanceUntilIdle()

        coVerify(exactly = 0) { scheduler.cancel(CHALLENGE_ID, any()) }
        coVerify(exactly = 0) { repository.setEnabled(CHALLENGE_ID, false, any()) }
        coVerify(exactly = 0) { repository.delete(any()) }
    }

    @Test
    fun `a snoozed alarm without a challenge can still be skipped`() = runTest(dispatcher) {
        markSnoozed(PLAIN_ID)

        viewModel().skipNextOccurrence(plain)
        advanceUntilIdle()

        coVerify { scheduler.cancel(PLAIN_ID, any()) }
    }

    @Test
    fun `a challenge alarm can be skipped before it first rings`() = runTest(dispatcher) {
        viewModel().skipNextOccurrence(gated)
        advanceUntilIdle()

        coVerify { scheduler.cancel(CHALLENGE_ID, any()) }
    }

    private companion object {
        const val CHALLENGE_ID = 671L
        const val PLAIN_ID = 672L
    }
}
