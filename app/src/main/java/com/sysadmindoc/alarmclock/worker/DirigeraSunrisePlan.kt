package com.sysadmindoc.alarmclock.worker

import kotlin.math.roundToInt

/**
 * Translates the Hue sunrise curve into DIRIGERA terms: a 1-100 light level,
 * a color temperature that warms up from the light's warmest white toward
 * neutral, and a fade between steps so the change is gradual instead of a
 * jump every step. Hue lamps use the same level and color.
 */
object DirigeraSunrisePlan {
    const val MIN_LEVEL = 1
    const val MAX_LEVEL = 100

    /** Where the sunrise stops cooling, even on a light that can go bluer. */
    const val NEUTRAL_KELVIN = 4000

    /** Longest fade the hub is asked for in one command. */
    const val MAX_TRANSITION_MS = 60_000L

    /** Level for [hueBrightness], with the top of the curve at [maxLevel]. */
    fun lightLevel(hueBrightness: Int, maxLevel: Int = MAX_LEVEL): Int {
        val top = maxLevel.coerceIn(MIN_LEVEL, MAX_LEVEL)
        return (hueBrightness * top / HueSunriseRampPlan.MAX_BRIGHTNESS.toDouble())
            .roundToInt()
            .coerceIn(MIN_LEVEL, top)
    }

    /**
     * Color temperature for [hueBrightness] on a light that covers
     * [rangeEndA]..[rangeEndB] kelvin, in either order, warming up from the
     * light's warmest white and stopping at [endKelvin] (or the light's
     * coolest, if that comes first).
     */
    fun kelvin(
        hueBrightness: Int,
        rangeEndA: Int,
        rangeEndB: Int,
        endKelvin: Int = NEUTRAL_KELVIN
    ): Int {
        val warm = minOf(rangeEndA, rangeEndB)
        val cool = maxOf(rangeEndA, rangeEndB).coerceAtMost(maxOf(warm, endKelvin))
        val span = HueSunriseRampPlan.MAX_BRIGHTNESS - HueSunriseRampPlan.MIN_BRIGHTNESS
        val fraction = (hueBrightness - HueSunriseRampPlan.MIN_BRIGHTNESS)
            .coerceIn(0, span) / span.toDouble()
        return (warm + (cool - warm) * fraction).roundToInt()
    }

    /** Fade length for one step of a ramp from [rampStartMillis] to [rampEndMillis]. */
    fun transitionMillis(rampStartMillis: Long, rampEndMillis: Long): Long =
        ((rampEndMillis - rampStartMillis) / HueSunriseRampPlan.STEPS)
            .coerceIn(0L, MAX_TRANSITION_MS)
}
