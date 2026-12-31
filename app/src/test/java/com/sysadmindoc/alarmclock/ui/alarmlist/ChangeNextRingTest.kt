package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Change only the next ring" from the alarm list, its two ways back, and what refuses it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class ChangeNextRingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val shown = MutableStateFlow<List<Alarm>>(emptyList())
    private val feedback = mutableListOf<String>()
    private lateinit var phone: SchedulerHarness

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        phone = SchedulerHarness(context)
        every { phone.repository.observeAll() } returns shown
        every { phone.repository.observeNextAlarm() } returns flowOf(null)
        every { phone.preferencesManager.settings } answers { flowOf(phone.settings) }
    }

    @After
    fun tearDown() {
        phone.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `the card says when it rings once and when after that`() = runTest(dispatcher) {
        val normal = saved(1L)
        val list = list()

        list.changeNextRing(phone.rows.getValue(1L), normal.minusHours(2).toLocalTime())
        settle()

        assertEquals(
            OneOffNote(at = normal.minusHours(2).toLocalTime(), then = normal.toLocalTime()),
            list.uiState.value.oneOffRings[1L]
        )
        val offer = list.ringChange.value
        assertNotNull(offer)
        assertTrue(offer!!.message, offer.message.startsWith("Rings once on "))

        list.undoNextRingChange(phone.rows.getValue(1L))
        settle()

        assertEquals(normal, phone.ring(1L))
        assertTrue(list.uiState.value.oneOffRings.isEmpty())
        assertTrue(feedback.last(), feedback.last().startsWith("Back to normal. It rings "))
    }

    @Test
    fun `the message's undo goes back one change`() = runTest(dispatcher) {
        val normal = saved(2L)
        val list = list()
        list.changeNextRing(phone.rows.getValue(2L), normal.minusHours(2).toLocalTime())
        settle()
        list.ringChangeShown(list.ringChange.value!!)
        list.changeNextRing(phone.rows.getValue(2L), normal.minusHours(3).toLocalTime())
        settle()
        assertEquals(normal.minusHours(3), phone.ring(2L))

        list.undoRingChange(list.ringChange.value!!)
        settle()

        assertEquals(normal.minusHours(2), phone.ring(2L))
        assertNull(list.ringChange.value)
    }

    @Test
    fun `the cancellation lock holds the next ring where it is`() = runTest(dispatcher) {
        val normal = saved(3L, LocalTime.now().plusMinutes(40))
        val list = list()
        val later = normal.plusHours(2).toLocalTime()
        phone.settings = phone.settings.copy(cancellationLockMinutes = 60)

        list.changeNextRing(phone.rows.getValue(3L), later)
        settle()
        assertEquals(normal, phone.ring(3L))
        assertNull(list.ringChange.value)
        assertTrue(feedback.single(), "so its next ring can’t be changed" in feedback.single())

        // Changed before the lock came on, it can't be moved back either.
        phone.settings = phone.settings.copy(cancellationLockMinutes = 0)
        list.changeNextRing(phone.rows.getValue(3L), later)
        settle()
        phone.settings = phone.settings.copy(cancellationLockMinutes = 240)
        list.undoNextRingChange(phone.rows.getValue(3L))
        settle()
        assertEquals(normal.plusHours(2), phone.ring(3L))
    }

    @Test
    fun `a snoozed ring that needs its challenge can't be moved away`() = runTest(dispatcher) {
        val normal = saved(4L) { it.copy(challengeType = "MATH_HARD") }
        AlarmRuntimeState.setSnoozeCount(context, 4L, 1)
        AlarmRuntimeState.setSnoozedUntil(context, 4L, System.currentTimeMillis() + 5 * 60_000L)

        list().changeNextRing(phone.rows.getValue(4L), normal.plusHours(2).toLocalTime())
        settle()

        assertEquals(normal, phone.ring(4L))
        assertEquals(context.getString(R.string.snoozed_challenge_refused), feedback.single())
    }

    @Test
    fun `undoing a skip brings the changed time back, not the normal one`() = runTest(dispatcher) {
        val normal = saved(5L)
        val list = list()
        list.changeNextRing(phone.rows.getValue(5L), normal.minusHours(2).toLocalTime())
        settle()

        list.skipNextOccurrence(phone.rows.getValue(5L))
        settle()
        assertEquals(normal.plusDays(1), phone.ring(5L))
        list.undoSkip(list.skipUndo.value!!)
        settle()

        assertEquals(normal.minusHours(2), phone.ring(5L))
        assertNotNull(list.uiState.value.oneOffRings[5L])
    }

    @Test
    fun `a time that has passed changes nothing and says so`() = runTest(dispatcher) {
        val at = LocalTime.now().plusMinutes(30)
        val normal = saved(6L, at)

        list().changeNextRing(phone.rows.getValue(6L), at.minusMinutes(45))
        settle()

        assertEquals(normal, phone.ring(6L))
        assertEquals(context.getString(R.string.alarmlist_feedback_one_off_passed), feedback.single())
    }

    private suspend fun saved(
        id: Long,
        at: LocalTime = LocalTime.now().plusHours(12),
        edit: (Alarm) -> Alarm = { it }
    ): LocalDateTime {
        phone.save(edit(Alarm(id = id, hour = at.hour, minute = at.minute, repeatDays = DayOfWeek.entries.toSet())))
        return phone.ring(id)
    }

    private fun TestScope.list(): AlarmListViewModel {
        val list = AlarmListViewModel(
            context = context,
            repository = phone.repository,
            scheduler = phone.scheduler,
            calculator = phone.calculator,
            preferencesManager = phone.preferencesManager,
            eventRepository = mockk(relaxed = true)
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { list.uiState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { list.feedbackEvents.collect { feedback += it } }
        return list
    }

    /** Lets the change finish, then shows the list what the database now holds. The list's clock never idles. */
    private fun TestScope.settle() {
        runCurrent()
        shown.value = phone.rows.values.toList()
        runCurrent()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h640dp")
class OneOffRingRowTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `it reads once at this time, then the normal one, with undo`() {
        var undone = 0
        composeRule.setContent {
            AlarmClockXtremeTheme {
                OneOffRingRow(OneOffNote(LocalTime.of(6, 15), LocalTime.of(7, 0)), is24Hour = true) { undone++ }
            }
        }

        composeRule.onNodeWithText("Once at 06:15, then 07:00").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").assertIsDisplayed().performClick()

        assertEquals(1, undone)
    }
}
