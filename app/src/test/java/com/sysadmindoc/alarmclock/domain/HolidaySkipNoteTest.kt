package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An alarm a holiday moved or silenced says which holiday it was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class HolidaySkipNoteTest {

    private lateinit var context: Context
    private lateinit var harness: SchedulerHarness
    private val holiday = LocalDate.now().plusDays(1)
    private val daily = Alarm(
        id = 9L, hour = 6, minute = 30, repeatDays = DayOfWeek.entries.toSet(), skipOnHolidays = true
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        harness = SchedulerHarness(context)
        harness.settings = AppSettings(holidayAutoSkipEnabled = true, holidayCountryCode = "US")
        // Today too, so the time of day the test runs at makes no difference.
        harness.holidays += listOf(LocalDate.now(), holiday)
    }

    @After
    fun tearDown() {
        HolidaySkipMarks.clear(context, daily.id)
        harness.close()
    }

    @Test
    fun `a repeating alarm moves past the holiday and names it`() = runBlocking {
        harness.save(daily)

        assertEquals(holiday.plusDays(1).atTime(6, 30), harness.ring(daily.id))
        assertEquals("Labor Day", HolidaySkipMarks.find(context, daily.id)?.holiday)
    }

    @Test
    fun `a dated alarm on the holiday names it`() = runBlocking {
        harness.rows[daily.id] = daily.copy(repeatDays = emptySet(), specificDate = holiday.toString())

        harness.scheduler.schedule(harness.rows.getValue(daily.id))

        assertEquals(0L, harness.rows.getValue(daily.id).nextTriggerTime)
        val mark = HolidaySkipMarks.find(context, daily.id)!!
        assertEquals("Labor Day", mark.holiday)
        assertEquals(
            holiday.atTime(6, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            mark.origin
        )
    }

    @Test
    fun `the note goes away once no holiday is in the way`() = runBlocking {
        harness.save(daily)
        harness.holidays.clear()

        harness.scheduler.schedule(harness.rows.getValue(daily.id))

        assertNull(HolidaySkipMarks.find(context, daily.id))
    }

    @Test
    fun `an alarm that doesn't skip holidays gets no note`() = runBlocking {
        harness.save(daily.copy(skipOnHolidays = false))

        assertNull(HolidaySkipMarks.find(context, daily.id))
    }
}
