package com.sysadmindoc.alarmclock.util

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The one place that decides what a clock time looks like.
 *
 * A dozen call sites each carried their own `if (is24Hour) "HH:mm" else
 * "h:mm a"`, two of them pinned to `Locale.US` and one hand-rolling the split
 * with literal "AM"/"PM", so the same alarm could render three different ways
 * on one phone. Anything that wants a date in front of the time builds its
 * pattern from [pattern] instead of writing the time half out again.
 */
object AlarmTimeFormatter {

    /** 24-hour clock. */
    const val PATTERN_24H: String = "HH:mm"

    /** 12-hour clock with the meridiem attached. */
    const val PATTERN_12H: String = "h:mm a"

    /**
     * The clock time in the locale's own order: "6:30 AM" in English,
     * "午前6:30" in Japanese, where the fixed "h:mm a" put the meridiem last.
     */
    fun pattern(is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
        bestPattern(timeSkeleton(is24Hour), if (is24Hour) PATTERN_24H else PATTERN_12H, locale)

    /**
     * Date fields in front of the time, in the locale's order. [dateSkeleton]
     * holds ICU skeleton letters ("MMMd", "EEE"), and [englishDatePart] is
     * what goes in front of the time off-device ("MMM d, ", "EEE "). English
     * comes out as before; Japanese gets "12月18日 7:00" instead of
     * "12月 18, 7:00".
     */
    fun dateTimePattern(
        dateSkeleton: String,
        englishDatePart: String,
        is24Hour: Boolean,
        locale: Locale = Locale.getDefault()
    ): String = bestPattern(
        dateSkeleton + timeSkeleton(is24Hour),
        englishDatePart + if (is24Hour) PATTERN_24H else PATTERN_12H,
        locale
    )

    /**
     * Android's best pattern for an ICU [skeleton] in [locale], or [fallback]
     * where there is none: plain JVM tests return null, and a runtime without
     * pattern data hands the skeleton back ("Hm" would print "70"). CLDR puts
     * a narrow no-break space before the meridiem; a plain space keeps the
     * text the same as before for English. An ICU pattern java.time can't
     * read gets the fallback too, since ofPattern would throw on every
     * screen that shows a time.
     */
    fun bestPattern(skeleton: String, fallback: String, locale: Locale = Locale.getDefault()): String =
        bestPatterns.getOrPut("$skeleton|${locale.toLanguageTag()}") {
            runCatching { android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton) }
                .getOrNull()
                ?.replace(NARROW_NO_BREAK_SPACE, ' ')
                ?.takeIf { it.isNotBlank() && it != skeleton && readable(it, locale) }
                .orEmpty()
        }.ifEmpty { fallback }

    private fun readable(pattern: String, locale: Locale): Boolean =
        runCatching { DateTimeFormatter.ofPattern(pattern, locale) }.isSuccess

    private fun timeSkeleton(is24Hour: Boolean): String = if (is24Hour) "Hm" else "hm"

    private val NARROW_NO_BREAK_SPACE = Char(0x202F)

    // Clock screens format every second; the pattern only changes with the locale.
    private val bestPatterns = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * A clock time in two parts, for screens that draw AM/PM smaller than the
     * digits. [meridiem] is blank on a 24-hour clock, and [meridiemFirst] says
     * which side of the digits the language puts it on.
     */
    data class SplitTime(val digits: String, val meridiem: String, val meridiemFirst: Boolean)

    fun split(time: LocalTime, is24Hour: Boolean, locale: Locale = Locale.getDefault()): SplitTime {
        val pattern = pattern(is24Hour, locale)
        val field = MERIDIEM_FIELD.find(pattern.replace(QUOTED_TEXT) { " ".repeat(it.value.length) })
            ?: return SplitTime(time.format(DateTimeFormatter.ofPattern(pattern, locale)), "", false)
        val before = pattern.substring(0, field.range.first).trim()
        val after = pattern.substring(field.range.last + 1).trim()
        return SplitTime(
            digits = time.format(DateTimeFormatter.ofPattern("$before $after".trim(), locale)),
            meridiem = time.format(DateTimeFormatter.ofPattern(field.value, locale)),
            meridiemFirst = before.isEmpty()
        )
    }

    private val MERIDIEM_FIELD = Regex("[aBb]+")
    private val QUOTED_TEXT = Regex("'[^']*'")

    fun formatter(
        is24Hour: Boolean,
        locale: Locale = Locale.getDefault()
    ): DateTimeFormatter = DateTimeFormatter.ofPattern(pattern(is24Hour, locale), locale)

    /**
     * Formats a wall-clock hour and minute. Both are clamped rather than
     * thrown on: these come from stored alarm rows, and a corrupt row should
     * still render something instead of taking the screen down with it.
     */
    fun format(
        hour: Int,
        minute: Int,
        is24Hour: Boolean,
        locale: Locale = Locale.getDefault()
    ): String = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        .format(formatter(is24Hour, locale))

    fun format(
        epochMillis: Long,
        is24Hour: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): String = Instant.ofEpochMilli(epochMillis)
        .atZone(zone)
        .format(formatter(is24Hour, locale))
}
