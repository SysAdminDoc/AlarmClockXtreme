package com.sysadmindoc.alarmclock.platform

import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.ArrayList
import java.util.Calendar
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Set an alarm for 7" was answered with any enabled alarm that says 7:00,
 * even one dated next month, and nothing rang in the morning.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class SetAlarmRequestTest {

    private lateinit var context: Context
    private lateinit var harness: SchedulerHarness
    private lateinit var handler: AlarmClockIntentHandler

    private val seven = LocalTime.of(7, 0)
    private val nextSeven: LocalDateTime = LocalDate.now().atTime(seven)
        .let { if (it.isAfter(LocalDateTime.now())) it else it.plusDays(1) }
    private val existing = Alarm(id = 1L, hour = 7, minute = 0)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        harness = SchedulerHarness(context)
        // A new row gets the next free id, as Room gives it.
        coEvery { harness.repository.save(any()) } answers {
            val row = firstArg<Alarm>().let { if (it.id == 0L) it.copy(id = harness.rows.size + 1L) else it }
            harness.rows[row.id] = row
            row.id
        }
        val guard = mockk<AlarmClockIntentDeliveryGuard>()
        every { guard.claim(any(), any()) } returns true
        handler = AlarmClockIntentHandler(
            context, harness.repository, harness.scheduler, harness.calculator, mockk(relaxed = true), guard
        )
    }

    @After
    fun tearDown() = harness.close()

    private fun millis(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Asks for 7:00 and returns the id of the alarm that answers. */
    private suspend fun askForSeven(vararg days: Int): Long? {
        val request = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, 7)
            .putExtra(AlarmClock.EXTRA_MINUTES, 0)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (days.isNotEmpty()) request.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(days.toList()))
        return (handler.handle(request) as AlarmClockHandleResult.Handled).createdAlarmId
    }

    private fun assertRingsAtTheNextSeven(id: Long?) {
        assertEquals("a new alarm", 2L, id)
        assertEquals(nextSeven, harness.ring(2L))
    }

    @Test
    fun `an alarm dated next month isn't tomorrow's alarm`() = runBlocking {
        harness.save(existing.copy(specificDate = LocalDate.now().plusDays(30).toString()))

        assertRingsAtTheNextSeven(askForSeven())
    }

    @Test
    fun `a monthly alarm on another day isn't either`() = runBlocking {
        val otherDay = nextSeven.toLocalDate().plusDays(10).dayOfMonth.coerceAtMost(28)
        harness.save(existing.copy(monthlyDay = otherDay))

        assertRingsAtTheNextSeven(askForSeven())
    }

    @Test
    fun `an every-other-week alarm on its off week gets a new alarm`() = runBlocking {
        val ringDay = nextSeven.toLocalDate()
        harness.save(
            existing.copy(
                repeatDays = setOf(ringDay.dayOfWeek),
                repeatWeekInterval = 2,
                repeatWeekAnchorDate = ringDay.minusWeeks(1).toString()
            )
        )

        val id = askForSeven(calendarDay(ringDay.dayOfWeek))

        assertRingsAtTheNextSeven(id)
        assertEquals(setOf(ringDay.dayOfWeek), harness.rows.getValue(2L).repeatDays)
    }

    @Test
    fun `an every-other-week alarm isn't an every-week one, even on its week`() = runBlocking {
        val ringDay = nextSeven.toLocalDate()
        harness.save(
            existing.copy(
                repeatDays = setOf(ringDay.dayOfWeek),
                repeatWeekInterval = 2,
                repeatWeekAnchorDate = ringDay.toString()
            )
        )

        assertRingsAtTheNextSeven(askForSeven(calendarDay(ringDay.dayOfWeek)))
    }

    @Test
    fun `a paused alarm isn't tomorrow's alarm`() = runBlocking {
        harness.save(
            existing.copy(pausedUntilMillis = millis(LocalDate.now().plusDays(5).atStartOfDay()))
        )

        assertRingsAtTheNextSeven(askForSeven())
    }

    @Test
    fun `an identical alarm that rings then is reused`() = runBlocking {
        harness.save(existing)

        assertEquals(1L, askForSeven())
        assertEquals(1, harness.rows.size)
    }

    @Test
    fun `asking again while every alarm is paused adds nothing`() = runBlocking {
        harness.settings = AppSettings(pauseUntilMillis = millis(LocalDate.now().plusDays(4).atStartOfDay()))
        harness.save(existing)

        assertEquals(1L, askForSeven())
        assertEquals(LocalDate.now().plusDays(4).atTime(seven), harness.ring(1L))
    }

    private fun calendarDay(day: DayOfWeek): Int =
        if (day == DayOfWeek.SUNDAY) Calendar.SUNDAY else day.value + 1
}
