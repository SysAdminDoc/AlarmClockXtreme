package com.sysadmindoc.alarmclock.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Snoozes of an hour up to a day (#66). */
class SnoozeLengthTest {

    @Test
    fun `the editor offers hour long snoozes up to a day`() {
        assertTrue(SnoozeLength.EDITOR_CHOICES.containsAll(listOf(60, 180, 360, 720, 1_080, 1_440)))
        assertTrue(SnoozeLength.EDITOR_CHOICES.containsAll(listOf(1, 3, 5, 10, 15, 20, 30)))
        assertTrue(SnoozeLength.EDITOR_CHOICES.all { it in 1..SnoozeLength.MAX_MINUTES })
        assertEquals(SnoozeLength.EDITOR_CHOICES.sorted(), SnoozeLength.EDITOR_CHOICES)
    }

    @Test
    fun `progressive snooze still drops a minute at a time under an hour`() {
        assertEquals(9, SnoozeLength.progressiveMinutes(10, 1))
        assertEquals(8, SnoozeLength.progressiveMinutes(10, 2))
        assertEquals(1, SnoozeLength.progressiveMinutes(3, 7))
        assertEquals(29, SnoozeLength.progressiveMinutes(30, 1))
    }

    @Test
    fun `progressive snooze drops a tenth of the first one from an hour up`() {
        assertEquals(1_296, SnoozeLength.progressiveMinutes(1_440, 1))
        assertEquals(1_152, SnoozeLength.progressiveMinutes(1_440, 2))
        assertEquals(54, SnoozeLength.progressiveMinutes(60, 1))
        // Never shorter than one step.
        assertEquals(144, SnoozeLength.progressiveMinutes(1_440, 9))
        assertEquals(144, SnoozeLength.progressiveMinutes(1_440, 15))
        assertEquals(6, SnoozeLength.progressiveMinutes(60, 20))
    }

    @Test
    fun `whole hours read as hours`() {
        assertEquals(24, SnoozeLength.wholeHours(1_440))
        assertEquals(18, SnoozeLength.wholeHours(1_080))
        assertEquals(1, SnoozeLength.wholeHours(60))
        assertNull(SnoozeLength.wholeHours(90))
        assertNull(SnoozeLength.wholeHours(30))
        assertNull(SnoozeLength.wholeHours(0))
    }

    @Test
    fun `the countdown names the clock time once more than an hour is left`() {
        assertFalse(SnoozeLength.countdownShowsClockTime(10 * 60_000L))
        assertFalse(SnoozeLength.countdownShowsClockTime(60 * 60_000L))
        assertTrue(SnoozeLength.countdownShowsClockTime(60 * 60_000L + 1L))
        assertTrue(SnoozeLength.countdownShowsClockTime(24 * 60 * 60_000L))
    }

    @Test
    fun `settings offer half an hour, an hour and longer for the ringing screen`() {
        assertTrue(SnoozeLength.FIRING_CHOICE_MENU.containsAll(listOf(30, 45, 60, 90, 120, 1_440)))
        assertTrue(SnoozeLength.FIRING_CHOICE_MENU.containsAll(SnoozeLength.DEFAULT_FIRING_CHOICES))
        assertEquals(SnoozeLength.FIRING_CHOICE_MENU.sorted(), SnoozeLength.FIRING_CHOICE_MENU)
        assertTrue(SnoozeLength.FIRING_CHOICE_MENU.all { it in 1..SnoozeLength.MAX_MINUTES })
    }

    @Test
    fun `stored ringing screen choices read back sorted, without repeats or junk`() {
        assertEquals("5,15,30,60", SnoozeLength.encodeFiringChoices(listOf(60, 5, 30, 15, 30)))
        assertEquals(listOf(5, 30, 90), SnoozeLength.decodeFiringChoices(" 90,5,,abc,30,0,5000,5 "))
        assertEquals(emptyList<Int>(), SnoozeLength.decodeFiringChoices(""))
        assertEquals(
            SnoozeLength.DEFAULT_FIRING_CHOICES,
            SnoozeLength.decodeFiringChoices(SnoozeLength.encodeFiringChoices(SnoozeLength.DEFAULT_FIRING_CHOICES))
        )
    }
}
