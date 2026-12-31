package com.sysadmindoc.alarmclock.util

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Distances in the units of the phone's region: feet and miles in the US, meters elsewhere. */
object DistanceText {
    private const val FEET_PER_METER = 3.28084
    private const val FEET_PER_MILE = 5_280.0
    private val FEET_REGIONS = setOf("US", "LR", "MM")

    /** "250 m" or "820 ft". */
    fun short(meters: Int, locale: Locale = Locale.getDefault()): String =
        format(meters, MeasureFormat.FormatWidth.SHORT, locale)

    /** "250 meters" or "820 feet". */
    fun wide(meters: Int, locale: Locale = Locale.getDefault()): String =
        format(meters, MeasureFormat.FormatWidth.WIDE, locale)

    private fun format(meters: Int, width: MeasureFormat.FormatWidth, locale: Locale): String {
        val feet = meters * FEET_PER_METER
        val measure = when {
            !usesFeet(locale) && meters > 1_000 -> Measure(oneDecimal(meters / 1_000.0), MeasureUnit.KILOMETER)
            !usesFeet(locale) -> Measure(meters, MeasureUnit.METER)
            feet >= FEET_PER_MILE -> Measure(oneDecimal(feet / FEET_PER_MILE), MeasureUnit.MILE)
            else -> Measure(twoDigits(feet), MeasureUnit.FOOT)
        }
        return MeasureFormat.getInstance(locale, width).format(measure)
    }

    /**
     * Android writes a picked measurement system into the locale as "-u-ms-".
     * Without one the region decides, and an app language without a region
     * ("en" from the app's language page) borrows the phone's.
     */
    internal fun usesFeet(locale: Locale): Boolean =
        when (locale.getUnicodeLocaleType("ms")) {
            "ussystem" -> true
            "metric", "uksystem" -> false
            else -> locale.country.ifEmpty { Resources.getSystem().configuration.locales[0].country } in FEET_REGIONS
        }

    // 150 m is 492.126 ft. A phone's location isn't that sharp, and the saved
    // radius was picked in round meters.
    private fun twoDigits(feet: Double): Int {
        if (feet < 100) return feet.roundToInt()
        val step = 10.0.pow(log10(feet).toInt() - 1)
        return ((feet / step).roundToInt() * step).roundToInt()
    }

    private fun oneDecimal(value: Double): Double = (value * 10).roundToInt() / 10.0
}
