package com.sysadmindoc.alarmclock.util

import android.app.Application
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Dates and times came out in English order in Japanese ("12月 18, 7:00",
 * "7:00 午前") because the patterns were spelled out by hand. They now come
 * from the locale, and English reads exactly as it did.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LocaleOrderedPatternTest {

    private val morning = LocalDateTime.of(2026, 12, 18, 7, 5)

    private fun format(pattern: String, locale: Locale): String =
        morning.format(DateTimeFormatter.ofPattern(pattern, locale))

    @Test
    fun `English keeps the patterns it had`() {
        val us = Locale.US
        assertEquals("h:mm a", AlarmTimeFormatter.pattern(false, us))
        assertEquals("HH:mm", AlarmTimeFormatter.pattern(true, us))
        assertEquals("MMM d, h:mm a", AlarmTimeFormatter.dateTimePattern("MMMd", "MMM d, ", false, us))
        assertEquals("MMM d, HH:mm", AlarmTimeFormatter.dateTimePattern("MMMd", "MMM d, ", true, us))
        assertEquals("EEE h:mm a", AlarmTimeFormatter.dateTimePattern("EEE", "EEE ", false, us))
        assertEquals("EEEE, MMM d", AlarmTimeFormatter.bestPattern("EEEEMMMd", "", us))
        assertEquals("EEEE, MMMM d", AlarmTimeFormatter.bestPattern("EEEEMMMMd", "", us))
        assertEquals("EEE, MMM d", AlarmTimeFormatter.bestPattern("EEEMMMd", "", us))
        assertEquals("h:mm:ss a", AlarmTimeFormatter.bestPattern("hms", "", us))
        assertEquals("h a", AlarmTimeFormatter.bestPattern("ha", "", us))
        assertEquals("7:05 AM", AlarmTimeFormatter.format(7, 5, is24Hour = false, locale = us))
    }

    @Test
    fun `Japanese puts the month, day and meridiem where Japanese has them`() {
        val ja = Locale.JAPAN
        assertEquals(
            "12月18日 7:05",
            format(AlarmTimeFormatter.dateTimePattern("MMMd", "MMM d, ", true, ja), ja)
        )
        val twelveHour = AlarmTimeFormatter.format(7, 5, is24Hour = false, locale = ja)
        assertTrue(twelveHour, twelveHour.startsWith("午前"))
        val weekday = format(AlarmTimeFormatter.bestPattern("EEEEMMMMd", "EEEE, MMMM d", ja), ja)
        assertTrue(weekday, weekday.startsWith("12月18日"))
    }

    @Test
    fun `no language's pattern needs a day period, which java time can't read before Android 14`() {
        // ofPattern throws on 'B' before Android 14 and on 'b' everywhere,
        // and this JVM reads 'B' fine, so the letters are checked directly.
        // CLDR keeps them to the 'j' and 'B' skeletons today.
        val skeletons = listOf(
            "hm" to "h:mm a", "Hm" to "HH:mm", "hms" to "h:mm:ss a", "ha" to "h a",
            "MMMdhm" to "MMM d, h:mm a", "EEEhm" to "EEE h:mm a", "EEEEMMMd" to "EEEE, MMM d"
        )
        val unreadable = Locale.getAvailableLocales().flatMap { locale ->
            skeletons.mapNotNull { (skeleton, fallback) ->
                val pattern = AlarmTimeFormatter.bestPattern(skeleton, fallback, locale)
                val letters = pattern.split('\'').filterIndexed { i, _ -> i % 2 == 0 }.joinToString("")
                if ('B' in letters || 'b' in letters) "${locale.toLanguageTag()} $skeleton: $pattern" else null
            }
        }
        assertEquals(emptyList<String>(), unreadable)
        val twelveHour = AlarmTimeFormatter.format(7, 5, is24Hour = false, locale = Locale.TAIWAN)
        assertTrue(twelveHour, twelveHour.contains("7:05"))
    }
}
