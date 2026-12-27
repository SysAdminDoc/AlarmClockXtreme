package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A mate-in-one can't be found by ear, so with TalkBack on there has to be a way past it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScreenReaderBypassTest {
    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val screenReader = shadowOf(context.getSystemService(AccessibilityManager::class.java))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `with TalkBack on the challenge can be skipped after the delay`() = runTest(dispatcher) {
        screenReader.setTouchExplorationEnabled(true)
        val viewModel = ring()
        pass(seconds = 1)
        assertTrue(viewModel.uiState.value.challengeBypassRemainingSeconds > 0)
        assertFalse(viewModel.uiState.value.canDismiss)

        pass(seconds = DELAY_SECONDS)
        assertTrue(viewModel.uiState.value.canDismiss)
    }

    @Test
    fun `without it the challenge stays`() = runTest(dispatcher) {
        val viewModel = ring()
        pass(seconds = DELAY_SECONDS * 3)
        assertEquals(-1, viewModel.uiState.value.challengeBypassRemainingSeconds)
        assertFalse(viewModel.uiState.value.canDismiss)
    }

    @Test
    fun `turning TalkBack on while it rings starts the countdown`() = runTest(dispatcher) {
        val viewModel = ring()
        pass(seconds = 60)
        screenReader.setTouchExplorationEnabled(true)
        pass(seconds = DELAY_SECONDS - 5)
        assertFalse(viewModel.uiState.value.canDismiss)

        pass(seconds = 10)
        assertTrue(viewModel.uiState.value.canDismiss)
    }

    private fun TestScope.pass(seconds: Int) {
        advanceTimeBy(seconds * 1_000L)
        testScheduler.runCurrent()
    }

    private fun ring(): AlarmFiringViewModel {
        val settings = AppSettings(challengeBypassEnabled = false, challengeBypassDelaySeconds = DELAY_SECONDS)
        val preferences = mockk<PreferencesManager>(relaxed = true) {
            every { this@mockk.settings } returns flowOf(settings)
            coEvery { getCurrentSettings() } returns settings
            every { getCachedSettings() } returns settings
        }
        val repository = mockk<AlarmRepository>(relaxed = true) {
            coEvery { getById(5L) } returns Alarm(id = 5L, hour = 7, minute = 0, challengeType = "CHESS_MATE")
        }
        return AlarmFiringViewModel(
            appContext = context,
            savedStateHandle = SavedStateHandle(mapOf(AlarmScheduler.EXTRA_ALARM_ID to 5L)),
            repository = repository,
            eventRepository = mockk(relaxed = true),
            preferencesManager = preferences,
            weatherRepository = mockk(relaxed = true),
            digitalInkChallengeRecognizer = mockk(relaxed = true)
        )
    }

    private companion object {
        const val DELAY_SECONDS = 30
    }
}
