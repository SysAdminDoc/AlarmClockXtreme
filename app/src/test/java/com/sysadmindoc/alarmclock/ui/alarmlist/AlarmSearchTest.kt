package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.hilt.lifecycle.viewmodel.HiltViewModelFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.ui.components.YouTubeDownloadViewModel
import com.sysadmindoc.alarmclock.util.AdvancedProtectionPolicy
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The alarm search skipped times and profiles, and lost its text when the phone turned. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class AlarmSearchTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = listOf(
        Alarm(id = 1, hour = 6, minute = 30, label = "Work"),
        Alarm(id = 2, hour = 18, minute = 30, label = "Dinner", profileName = "Summer"),
        Alarm(id = 3, hour = 16, minute = 30, label = "Pills"),
        Alarm(id = 4, hour = 9, minute = 5, label = "Gym", group = "Sport")
    )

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
    fun `an alarm is found by its time, profile, group and label`() {
        assertEquals("both half past sixes on a 12-hour clock", listOf(1L, 2L), found("6:30", is24Hour = false))
        assertEquals(listOf(1L), found("6:30 am", is24Hour = false))
        assertEquals(listOf(2L), found("6:30pm", is24Hour = false))
        assertEquals("not 16:30 or 18:30", listOf(1L), found("6:30", is24Hour = true))
        assertEquals(listOf(1L), found("06:3", is24Hour = true))
        assertEquals(listOf(2L), found(" 18:30 ", is24Hour = false))
        assertEquals(listOf(2L), found("summer"))
        assertEquals(listOf(4L), found("sport"))
        assertEquals(listOf(3L), found("pill"))
        assertEquals(emptyList<Long>(), found("7:15"))
    }

    @Test
    @Config(qualifiers = "+ja-rJP")
    fun `Japanese puts the half of the day first and the digits are still enough`() {
        assertEquals(listOf(1L, 2L), found("6:30", is24Hour = false))
        assertEquals(listOf(2L), found("午後6:30", is24Hour = false))
    }

    @Test
    fun `the search keeps its text on rotation and its field with a few alarms left`() {
        val state = MutableStateFlow(AlarmListUiState(alarms = alarms, totalAlarms = alarms.size))
        val viewModel = mockk<AlarmListViewModel>(relaxed = true) {
            every { uiState } returns state
            every { feedbackEvents } returns MutableSharedFlow()
            every { skipUndo } returns MutableStateFlow(null)
            every { ringChange } returns MutableStateFlow(null)
            every { alarmStats } returns MutableStateFlow(null)
        }
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            AlarmClockXtremeTheme { AlarmListScreen(onAddAlarm = {}, onEditAlarm = {}, viewModel = viewModel) }
        }
        composeRule.onNode(hasSetTextAction()).performTextInput("6:30")
        composeRule.waitForIdle()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNode(hasSetTextAction()).assertTextContains("6:30")

        state.value = AlarmListUiState(alarms = alarms.take(1), totalAlarms = 1)
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertTextContains("6:30")
    }

    private fun found(query: String, is24Hour: Boolean = false): List<Long> =
        alarms.filter { it.matchesSearch(query, context, is24Hour) }.map { it.id }

    private companion object {
        const val HILT_FACTORY = "androidx.hilt.lifecycle.viewmodel.HiltViewModelFactory"
    }
}
