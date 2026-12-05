package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.receiver.BedtimeReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.Instant
import java.util.TimeZone
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #71, "Set bedtime from my next alarm": bedtime came from whatever
 * the list showed next. That was a snoozed ring right after waking up, an
 * alarm in the middle of the day, or one days away, and each moved bedtime
 * somewhere no one goes to sleep. Only the alarm that ends the coming night
 * moves it now.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class BedtimeFromNextAlarmTest {

    private lateinit var context: Context
    private lateinit var savedZone: TimeZone
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private val daily = DayOfWeek.values().toSet()

    private var stored = AppSettings(
        bedtimeEnabled = true,
        bedtimeHour = 22,
        bedtimeMinute = 30,
        bedtimeReminderMinutes = 30,
        bedtimeFromNextAlarm = true,
        sleepGoalHours = 8,
        sleepGoalMinutes = 0
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // A fixed zone, so no clock change sits between bedtime and the alarm.
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        coEvery { preferencesManager.getCurrentSettings() } answers { stored }
        every { preferencesManager.getCachedSettings() } answers { stored }
        coEvery { preferencesManager.update(any()) } coAnswers {
            stored = firstArg<(AppSettings) -> AppSettings>()(stored)
        }
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        BedtimeReceiver.cancelScheduled(context)
        AlarmRuntimeState.clear(context, SNOOZED_ID)
        AlarmRuntimeState.clear(context, OTHER_ID)
    }

    private fun at(text: String): Long = Instant.parse("$text:00Z").toEpochMilli()

    /** The enabled alarms, and the one the list shows first. */
    private fun alarms(vararg list: Alarm) {
        coEvery { repository.getEnabled() } returns list.toList()
        coEvery { repository.getNextAlarm() } returns list.filter { it.nextTriggerTime > 0L }
            .minByOrNull { it.nextTriggerTime }
    }

    private fun snooze(alarm: Alarm) {
        AlarmRuntimeState.setSnoozeCount(context, alarm.id, 1)
        AlarmRuntimeState.setSnoozedUntil(context, alarm.id, alarm.nextTriggerTime)
    }

    private suspend fun follow(now: Long) {
        BedtimeReminderScheduler.followNextAlarm(context, preferencesManager, repository, now)
    }

    private fun assertBedtime(hour: Int, minute: Int) {
        assertEquals("%02d:%02d".format(hour, minute), "%02d:%02d".format(stored.bedtimeHour, stored.bedtimeMinute))
    }

    @Test
    fun `a snoozed ring isn't the next morning`() = runTest {
        val snoozed = Alarm(
            id = SNOOZED_ID,
            hour = 7,
            minute = 0,
            isEnabled = true,
            repeatDays = daily,
            nextTriggerTime = at("2026-06-10T07:14")
        )
        alarms(snoozed)
        snooze(snoozed)

        follow(now = at("2026-06-10T07:05"))

        // Eight hours before tomorrow's 7:00, not before the snoozed ring at 7:14.
        assertBedtime(23, 0)
    }

    @Test
    fun `a snoozed one-off alarm ends with its ring`() = runTest {
        val snoozed = Alarm(
            id = SNOOZED_ID,
            hour = 7,
            minute = 0,
            isEnabled = true,
            nextTriggerTime = at("2026-06-10T07:14")
        )
        val tomorrow = Alarm(
            id = OTHER_ID,
            hour = 6,
            minute = 45,
            isEnabled = true,
            repeatDays = daily,
            nextTriggerTime = at("2026-06-11T06:45")
        )
        alarms(snoozed, tomorrow)
        snooze(snoozed)

        follow(now = at("2026-06-10T07:05"))

        assertBedtime(22, 45)
    }

    @Test
    fun `an alarm in the middle of the day leaves bedtime alone`() = runTest {
        // Up at 7:00, and the next alarm is a 14:00 one. Eight hours before
        // it is 6:00 this morning, which has already gone by.
        alarms(
            Alarm(
                id = OTHER_ID,
                hour = 14,
                minute = 0,
                isEnabled = true,
                repeatDays = daily,
                nextTriggerTime = at("2026-06-10T14:00")
            )
        )

        follow(now = at("2026-06-10T07:30"))

        assertBedtime(22, 30)
    }

    @Test
    fun `an alarm days away leaves tonight's bedtime alone`() = runTest {
        // Friday morning, and nothing rings until Monday at 7:00.
        alarms(
            Alarm(
                id = OTHER_ID,
                hour = 7,
                minute = 0,
                isEnabled = true,
                repeatDays = setOf(DayOfWeek.MONDAY),
                nextTriggerTime = at("2026-06-15T07:00")
            )
        )

        follow(now = at("2026-06-12T08:00"))

        assertBedtime(22, 30)
    }

    @Test
    fun `tonight's bedtime follows the alarm that ends the night`() = runTest {
        alarms(
            Alarm(
                id = OTHER_ID,
                hour = 6,
                minute = 15,
                isEnabled = true,
                repeatDays = daily,
                nextTriggerTime = at("2026-06-11T06:15")
            )
        )

        follow(now = at("2026-06-10T15:00"))

        assertBedtime(22, 15)
    }

    private companion object {
        const val SNOOZED_ID = 371L
        const val OTHER_ID = 372L
    }
}
