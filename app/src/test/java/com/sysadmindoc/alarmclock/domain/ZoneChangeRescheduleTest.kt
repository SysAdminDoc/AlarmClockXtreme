package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * An alarm set for 7:00 AM in New York rang at 4:00 AM after a flight to Los
 * Angeles: the zone-change pass took the stored New York time, earlier than
 * 7:00 AM Pacific, for a live snooze and kept it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class ZoneChangeRescheduleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var phone: SchedulerHarness

    @Before
    fun setUp() {
        phone = SchedulerHarness(context)
        phone.moveTo(NEW_YORK)
    }

    @After
    fun tearDown() = phone.close()

    @Test
    fun `flying west moves a daily alarm to the new zone's clock time`() = runTest {
        phone.save(daily(1L))
        assertEquals(SEVEN, phone.ring(1L).toLocalTime())

        phone.moveTo(LOS_ANGELES)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(SEVEN, phone.ring(1L).toLocalTime())
        assertEquals(
            phone.calculator.calculate(daily(1L), ZonedDateTime.now(LOS_ANGELES)),
            phone.rows.getValue(1L).nextTriggerTime
        )
    }

    @Test
    fun `a restart in the new zone does the same without being told the zone changed`() = runTest {
        phone.save(daily(2L))

        phone.moveTo(LOS_ANGELES)
        phone.scheduler.rescheduleAll(forceRecalculate = false)

        assertEquals(SEVEN, phone.ring(2L).toLocalTime())
    }

    @Test
    fun `an alarm armed before the app kept zones moves too`() = runTest {
        phone.save(daily(3L))
        context.getSharedPreferences("armed_occurrences", Context.MODE_PRIVATE).edit().clear().commit()
        // What an app update does with it.
        phone.scheduler.rescheduleAll(forceRecalculate = false)

        phone.moveTo(LOS_ANGELES)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(SEVEN, phone.ring(3L).toLocalTime())
    }

    @Test
    fun `a snoozed ring keeps its instant across a zone change`() = runTest {
        val alarm = phone.save(daily(4L))
        val snoozeEnd = System.currentTimeMillis() + 9 * 60_000L
        assertTrue(phone.scheduler.scheduleSnoozeAt(alarm, snoozeEnd))

        phone.moveTo(LOS_ANGELES)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(snoozeEnd, phone.rows.getValue(4L).nextTriggerTime)
    }

    @Test
    fun `a quick alarm still rings after the minutes asked for`() = runTest {
        // Never on a whole minute, which is what sets it apart from a clock time.
        val inTwenty = (System.currentTimeMillis() / 60_000L + 20) * 60_000L + 1_234L
        val clock = Instant.ofEpochMilli(inTwenty).atZone(NEW_YORK)
        val quick = Alarm(id = 5L, hour = clock.hour, minute = clock.minute, nextTriggerTime = inTwenty)
        phone.rows[5L] = quick
        assertTrue(phone.scheduler.scheduleAt(quick, inTwenty))

        phone.moveTo(LOS_ANGELES)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(inTwenty, phone.rows.getValue(5L).nextTriggerTime)
    }

    @Test
    fun `a fixed-zone alarm stays where it is`() = runTest {
        phone.save(daily(6L).copy(timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED, fixedTimezoneId = NEW_YORK.id))
        val fixedAt = phone.rows.getValue(6L).nextTriggerTime

        phone.moveTo(LOS_ANGELES)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(fixedAt, phone.rows.getValue(6L).nextTriggerTime)
    }

    @Test
    fun `flying east doesn't pull a meeting alarm hours ahead of the meeting`() = runTest {
        phone.moveTo(LOS_ANGELES)
        phone.save(
            Alarm(
                id = 7L,
                hour = 7,
                minute = 0,
                specificDate = ZonedDateTime.now(LOS_ANGELES).plusDays(2).toLocalDate().toString(),
                profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
            )
        )
        val meetingAt = phone.rows.getValue(7L).nextTriggerTime

        phone.moveTo(NEW_YORK)
        phone.scheduler.rescheduleAll(forceRecalculate = true)

        assertEquals(meetingAt, phone.rows.getValue(7L).nextTriggerTime)
    }

    private fun daily(id: Long) = Alarm(
        id = id,
        hour = 7,
        minute = 0,
        isEnabled = true,
        repeatDays = DayOfWeek.entries.toSet()
    )

    private companion object {
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
        val LOS_ANGELES: ZoneId = ZoneId.of("America/Los_Angeles")
        val SEVEN: LocalTime = LocalTime.of(7, 0)
    }
}
