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
 * Skip next on the alarm list only moves the next ring. The guardian and the
 * wake-up check belong to the ring that already happened, so the skip has to
 * leave them running (SkipKeepsWakeCheckTest covers the notification path).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SkipNextKeepsFollowUpsTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)
    private val calculator = mockk<NextAlarmCalculator>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        every { calculator.calculate(any<Alarm>(), any()) } returns
            System.currentTimeMillis() + 7 * 24 * 60 * 60_000L
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `skip next keeps the guardian and the wake check`() = runTest(dispatcher) {
        val alarm = Alarm(
            id = 681L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            repeatDays = setOf(DayOfWeek.MONDAY),
            nextTriggerTime = System.currentTimeMillis() + 60 * 60_000L
        )
        val viewModel = AlarmListViewModel(
            context = context,
            repository = mockk<AlarmRepository>(relaxed = true),
            scheduler = scheduler,
            calculator = calculator,
            preferencesManager = preferencesManager,
            eventRepository = mockk<AlarmEventRepository>(relaxed = true)
        )

        viewModel.skipNextOccurrence(alarm)
        advanceUntilIdle()

        coVerify(exactly = 1) { scheduler.cancel(681L, keepFollowUps = true) }
        coVerify(exactly = 0) { scheduler.cancel(681L, keepFollowUps = false) }
    }
}
