package com.sysadmindoc.alarmclock.service

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A snooze re-arms the alarm at the snooze time and the re-ring carries that
 * time, so a snoozed ring's SNOOZED, DISMISSED and MISSED rows used to land at
 * the last snooze. The calendar auto-alarm reads those rows by time: a 22:40
 * ring snoozed past midnight marked the next day as done. Every row of the
 * occurrence now carries the time its first ring was set for.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SnoozedOccurrenceTimeTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val alarmId = 12L
    private val firstRing = 1_000_000_000L
    private val minute = 60_000L

    @Before
    fun setUp() {
        // Wipe the whole file: clear() keeps the ended-chain pair on purpose.
        context.getSharedPreferences("alarm_runtime_state", 0).edit().clear().commit()
    }

    /**
     * What AlarmService and AlarmScheduler do when the ring at [ringAt] is
     * snoozed for ten minutes. Returns the time the SNOOZED row is stamped with.
     */
    private fun snooze(ringAt: Long): Long {
        AlarmRuntimeState.rememberOccurrence(context, alarmId, ringAt)
        AlarmRuntimeState.setSnoozeCount(context, alarmId, AlarmRuntimeState.snoozeCount(context, alarmId) + 1)
        AlarmRuntimeState.setSnoozedUntil(context, alarmId, ringAt + 10 * minute)
        return AlarmRuntimeState.occurrenceTime(context, alarmId, ringAt)
    }

    /** A dismiss: the row is written, then the runtime state is cleared. */
    private fun dismiss(ringAt: Long): Long =
        AlarmRuntimeState.occurrenceTime(context, alarmId, ringAt).also {
            AlarmRuntimeState.clear(context, alarmId)
        }

    @Test
    fun `a ring snoozed three times and then dismissed is stamped with its first ring every time`() {
        val rings = listOf(firstRing, firstRing + 10 * minute, firstRing + 20 * minute, firstRing + 30 * minute)
        val stamps = rings.dropLast(1).map { snooze(it) } + dismiss(rings.last())
        assertEquals(List(4) { firstRing }, stamps)
    }

    @Test
    fun `a dismiss from the snooze notification is stamped with the first ring`() {
        snooze(firstRing)
        // The notification's dismiss carries the snooze's own time.
        assertEquals(firstRing, dismiss(firstRing + 10 * minute))
    }

    @Test
    fun `the wake-up check after a snoozed ring is stamped with the first ring`() {
        snooze(firstRing)
        val snoozeRing = firstRing + 10 * minute
        dismiss(snoozeRing)
        // The wake-up check rings again with the dismissed ring's own time.
        assertEquals(firstRing, AlarmRuntimeState.occurrenceTime(context, alarmId, snoozeRing))
        // Snoozing that check keeps it too.
        assertEquals(firstRing, snooze(snoozeRing))
    }

    @Test
    fun `the next occurrence after a snoozed one starts fresh`() {
        snooze(firstRing)
        dismiss(firstRing + 10 * minute)
        val tomorrow = firstRing + 24 * 60 * minute
        assertEquals(tomorrow, AlarmRuntimeState.occurrenceTime(context, alarmId, tomorrow))
        assertEquals(tomorrow, snooze(tomorrow))
        assertEquals(tomorrow, dismiss(tomorrow + 10 * minute))
    }

    @Test
    fun `a ring that was never snoozed keeps its own time`() {
        assertEquals(firstRing, dismiss(firstRing))
        // Nor does it leave anything a later ring could match.
        assertEquals(firstRing, AlarmRuntimeState.occurrenceTime(context, alarmId, firstRing))
    }

    @Test
    fun `a first ring later than the time asked about is not trusted`() {
        // A leftover from a ring set for later can't be this ring's start.
        snooze(firstRing + 60 * minute)
        assertEquals(firstRing, AlarmRuntimeState.occurrenceTime(context, alarmId, firstRing))
    }

    @Test
    fun `another alarm's snooze doesn't move this alarm's rows`() {
        snooze(firstRing)
        assertEquals(firstRing + 10 * minute, AlarmRuntimeState.occurrenceTime(context, 13L, firstRing + 10 * minute))
    }
}
