package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import dagger.hilt.android.EntryPointAccessors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issue #71: after a reminder fired, the next one was armed 24 hours of
 * epoch time later. Across a daylight saving change that lands an hour off
 * the bedtime the user set, and after "Stay up late" it kept the late time
 * for every night after. The next reminder now comes from the settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class BedtimeReminderRearmTest {

    private lateinit var context: Context
    private lateinit var preferences: PreferencesManager
    private lateinit var savedZone: TimeZone
    private val zone: ZoneId = ZoneId.of("America/New_York")

    @Before
    fun setUp() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        context = ApplicationProvider.getApplicationContext<Application>()
        preferences = EntryPointAccessors.fromApplication(
            context,
            AlarmClockApp.AppEntryPoint::class.java
        ).preferencesManager()
    }

    @After
    fun tearDown() {
        await { preferences.update { AppSettings() } }
        BedtimeReceiver.cancelScheduled(context)
        TimeZone.setDefault(savedZone)
    }

    /**
     * Runs a DataStore call off the main thread while the main looper keeps
     * turning, since the app's own collectors hold DataStore locks on Main.
     */
    private fun <T> await(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        val deadline = System.currentTimeMillis() + 10_000L
        while (!job.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) {
                job.cancel()
                fail("timed out waiting for DataStore")
            }
            Thread.sleep(10)
        }
        return runBlocking { job.await() }
    }

    private fun reminderTriggers(): List<Long> =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .filter { scheduled ->
                scheduled.operation?.let { shadowOf(it).savedIntent.action } ==
                    BedtimeReceiver.ACTION_BEDTIME_REMINDER
            }
            .map { it.triggerAtMs }

    private fun waitForReminderAt(expected: Long) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (expected !in reminderTriggers()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) {
                fail(
                    "next reminder expected at ${Instant.ofEpochMilli(expected).atZone(zone)}, " +
                        "armed at ${reminderTriggers().map { Instant.ofEpochMilli(it).atZone(zone) }}"
                )
            }
            Thread.sleep(20)
        }
    }

    private fun fire(previousReminderMillis: Long) {
        BedtimeReceiver().onReceive(
            context,
            Intent(BedtimeReceiver.ACTION_BEDTIME_REMINDER)
                .putExtra(EXTRA_REMINDER_TIME, previousReminderMillis)
        )
    }

    /** The next 22:00 on the wall clock: a 22:30 bedtime with a 30 minute reminder. */
    private fun nextTenPm(): Long {
        val now = ZonedDateTime.now(zone)
        var next = now.with(LocalTime.of(22, 0))
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next.toInstant().toEpochMilli()
    }

    private suspend fun enableBedtime(stayUpLateUntil: Long = 0L) {
        preferences.update {
            it.copy(
                bedtimeEnabled = true,
                bedtimeHour = 22,
                bedtimeMinute = 30,
                bedtimeReminderMinutes = 30,
                bedtimeStayUpLateUntilMillis = stayUpLateUntil
            )
        }
    }

    @Test
    fun `the reminder after a daylight saving change stays on the wall clock time`() {
        await { enableBedtime() }
        // A 22:00 reminder from the other side of the clock change: summer
        // when it's winter now, winter when it's summer now.
        val today = LocalDate.now(zone)
        val inDstNow = zone.rules.isDaylightSavings(Instant.now())
        val otherSide = LocalDate.of(today.year - 1, if (inDstNow) 1 else 7, 15)
        val previous = otherSide.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()

        fire(previous)

        waitForReminderAt(nextTenPm())
    }

    @Test
    fun `stay up late moves only that night's reminder`() {
        // The late reminder is the one firing now.
        val lateReminder = System.currentTimeMillis() - 5 * 60_000L
        await { enableBedtime(stayUpLateUntil = lateReminder) }

        fire(lateReminder)

        waitForReminderAt(nextTenPm())
    }

    private companion object {
        const val EXTRA_REMINDER_TIME = "com.sysadmindoc.alarmclock.extra.REMINDER_TIME_MILLIS"
    }
}
