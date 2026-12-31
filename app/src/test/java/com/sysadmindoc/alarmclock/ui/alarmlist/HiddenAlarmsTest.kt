package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.hilt.lifecycle.viewmodel.HiltViewModelFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.ui.components.YouTubeDownloadViewModel
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.AdvancedProtectionPolicy
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Deleting the last alarm of the picked group left the filter on with no chip
 * to clear it, and the list said "No alarms yet" while the others still rang.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HiddenAlarmsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val gym = Alarm(id = 1, hour = 6, minute = 0, group = "Gym", profileName = "Summer")
    private val work = Alarm(id = 2, hour = 7, minute = 0, group = "Work ")
    private val plain = Alarm(id = 3, hour = 8, minute = 0)
    private val alarms = MutableStateFlow(listOf(gym, work, plain))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the filter goes with its last alarm`() = runTest(dispatcher) {
        val list = watchedList()
        list.selectGroup("Gym")
        runCurrent()
        assertEquals(listOf(1L), list.uiState.value.alarms.map { it.id })

        alarms.value = listOf(work, plain)
        runCurrent()

        assertEquals(listOf(2L, 3L), list.uiState.value.alarms.map { it.id })
        assertNull(list.uiState.value.selectedGroup)

        // A new alarm in that group doesn't switch the old filter back on.
        alarms.value = listOf(gym, work, plain)
        runCurrent()
        assertEquals(3, list.uiState.value.alarms.size)
    }

    @Test
    fun `so does a profile's`() = runTest(dispatcher) {
        val list = watchedList()
        list.selectProfile("Summer")
        runCurrent()

        alarms.value = listOf(work, plain)
        runCurrent()

        assertEquals(2, list.uiState.value.alarms.size)
        assertNull(list.uiState.value.selectedProfile)
    }

    @Test
    fun `every alarm is counted, hidden or not`() = runTest(dispatcher) {
        val list = watchedList()

        list.selectGroup("Work")
        runCurrent()

        assertEquals("a stray space keeps it out of its own group", listOf(2L), list.uiState.value.alarms.map { it.id })
        assertEquals(3, list.uiState.value.totalAlarms)
    }

    private fun TestScope.watchedList(): AlarmListViewModel {
        val repository = mockk<AlarmRepository>(relaxed = true) {
            every { observeAll() } returns alarms
            every { observeNextAlarm() } returns flowOf(null)
        }
        val preferences = mockk<PreferencesManager>(relaxed = true) {
            every { settings } returns flowOf(AppSettings())
        }
        val list = AlarmListViewModel(
            context = context,
            repository = repository,
            scheduler = mockk(relaxed = true),
            calculator = mockk(relaxed = true),
            preferencesManager = preferences,
            eventRepository = mockk(relaxed = true)
        )
        backgroundScope.launch { list.uiState.collect {} }
        runCurrent()
        return list
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class HiddenAlarmsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    // The YouTube card and its downloads come from Hilt, which isn't running here.
    @Before
    fun setUp() {
        AdvancedProtectionPolicy.testOverride = true
        mockkStatic(HILT_FACTORY)
        every { HiltViewModelFactory(any(), any<ViewModelProvider.Factory>()) } returns viewModelFactory {
            initializer { YouTubeDownloadViewModel(mockk(relaxed = true)) }
        }
    }

    @After
    fun tearDown() {
        AdvancedProtectionPolicy.testOverride = null
        unmockkStatic(HILT_FACTORY)
    }

    @Test
    fun `filters that leave nothing say so and can be cleared`() {
        val viewModel = show(
            AlarmListUiState(
                totalAlarms = 2,
                groups = listOf("Gym"),
                selectedGroup = "Gym",
                profiles = listOf("Summer"),
                selectedProfile = "Summer"
            )
        )

        composeRule.onNodeWithText(context.getString(R.string.alarm_list_filter_empty_title)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.alarmlist_all_alarms_paused)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.alarm_list_empty_title)).assertDoesNotExist()

        composeRule.onNodeWithText(context.getString(R.string.alarm_list_clear_filters))
            .performScrollTo().performClick()

        verify { viewModel.selectGroup(null) }
        verify { viewModel.selectProfile(null) }
    }

    @Test
    fun `with no alarms at all it still offers the first one`() {
        show(AlarmListUiState())

        composeRule.onNodeWithText(context.getString(R.string.alarm_list_empty_title)).assertIsDisplayed()
    }

    private fun show(state: AlarmListUiState): AlarmListViewModel {
        val viewModel = mockk<AlarmListViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(state)
            every { feedbackEvents } returns kotlinx.coroutines.flow.MutableSharedFlow()
            every { skipUndo } returns MutableStateFlow(null)
            every { ringChange } returns MutableStateFlow(null)
            every { alarmStats } returns MutableStateFlow(null)
        }
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmListScreen(onAddAlarm = {}, onEditAlarm = {}, viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()
        return viewModel
    }

    private companion object {
        const val HILT_FACTORY = "androidx.hilt.lifecycle.viewmodel.HiltViewModelFactory"
    }
}
