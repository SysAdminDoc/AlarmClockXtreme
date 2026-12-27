package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Paused until vacation ends" was shown on alarms due inside the vacation.
 * Those are the ones that ring. The ones vacation moved past its end had
 * nothing to say why.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class VacationLabelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val today: LocalDate = LocalDate.now()
    private val daily = Alarm(id = 1L, hour = 7, minute = 0, repeatDays = DayOfWeek.entries.toSet())
    private val flight = Alarm(id = 2L, hour = 5, minute = 40, specificDate = today.plusDays(3).toString())
    private val afterwards = Alarm(id = 3L, hour = 7, minute = 0, repeatDays = setOf(today.plusDays(2).dayOfWeek))
    private lateinit var phone: SchedulerHarness

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        phone = SchedulerHarness(context)
    }

    @After
    fun tearDown() {
        phone.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `only a repeating alarm that misses days of the vacation carries the label`() = runBlocking {
        phone.settings = vacation(on = true, from = 0, through = 8)

        assertEquals(setOf(daily.id), labelled(daily, flight))
        assertEquals(today.plusDays(9), phone.ring(daily.id).toLocalDate())
        assertEquals(today.plusDays(3), phone.ring(flight.id).toLocalDate())
    }

    @Test
    fun `an alarm that has no day inside the vacation doesn't`() = runBlocking {
        phone.settings = vacation(on = true, from = 0, through = 1)

        assertEquals(emptySet<Long>(), labelled(afterwards))
        assertEquals(today.plusDays(2), phone.ring(afterwards.id).toLocalDate())
    }

    @Test
    fun `an alarm that still rings before the vacation doesn't`() = runBlocking {
        phone.settings = vacation(on = true, from = 4, through = 8)

        assertEquals(emptySet<Long>(), labelled(daily, flight))
    }

    @Test
    fun `it does once its last ring before the vacation is skipped`() = runBlocking {
        val nextRing = Instant.ofEpochMilli(phone.calculator.calculate(daily)).atZone(ZoneId.systemDefault()).toLocalDate()
        phone.settings = vacation(on = true, from = 1, through = 8)
            .copy(vacationStartMillis = startOf(nextRing.plusDays(1)))
        assertEquals(emptySet<Long>(), labelled(daily))

        phone.skip(daily.id)

        assertTrue(phone.rows.getValue(daily.id).nextTriggerTime > phone.settings.vacationEndMillis)
        assertEquals(setOf(daily.id), labels())
    }

    @Test
    fun `old dates with vacation switched off label nothing`() = runBlocking {
        phone.settings = vacation(on = false, from = 0, through = 8)

        assertEquals(emptySet<Long>(), labelled(daily, flight))
    }

    @Test
    fun `an alarm that is off isn't paused`() = runBlocking {
        phone.settings = vacation(on = true, from = 0, through = 8)
        assertEquals(setOf(daily.id), labelled(daily))

        phone.rows[daily.id] = phone.rows.getValue(daily.id).copy(isEnabled = false)

        assertEquals(emptySet<Long>(), labels())
    }

    private fun startOf(day: LocalDate) = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun vacation(on: Boolean, from: Long, through: Long) = AppSettings(
        vacationModeEnabled = on,
        vacationStartMillis = startOf(today.plusDays(from)),
        vacationEndMillis = startOf(today.plusDays(through + 1)) - 1L
    )

    /** Sets the alarms the way the app does, then asks the list which carry the label. */
    private suspend fun labelled(vararg alarms: Alarm): Set<Long> {
        phone.rows.clear()
        alarms.forEach { phone.save(it) }
        return labels()
    }

    private suspend fun labels(): Set<Long> {
        every { phone.repository.observeAll() } returns flowOf(phone.rows.values.toList())
        every { phone.repository.observeNextAlarm() } returns flowOf(null)
        every { phone.preferencesManager.settings } returns flowOf(phone.settings)
        val list = AlarmListViewModel(
            context = context,
            repository = phone.repository,
            scheduler = phone.scheduler,
            calculator = phone.calculator,
            preferencesManager = phone.preferencesManager,
            eventRepository = mockk(relaxed = true)
        )
        return withTimeout(10_000L) {
            list.uiState.first { it.totalAlarms == phone.rows.size }.heldByVacation
        }
    }
}
