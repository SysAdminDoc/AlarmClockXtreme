package com.sysadmindoc.alarmclock.domain

/**
 * Snooze lengths from a minute up to a day (#66). Long snoozes turn a ringing
 * reminder into "remind me again later today" or "tomorrow".
 */
object SnoozeLength {
    const val MAX_MINUTES = 1_440

    /** What the editor offers, shortest first. */
    val EDITOR_CHOICES: List<Int> = listOf(1, 3, 5, 10, 15, 20, 30, 60, 180, 360, 720, 1_080, 1_440)

    /** One-tap choices on the ringing screen, behind "Choose snooze". */
    val FIRING_QUICK_CHOICES: List<Int> = listOf(1, 3, 5, 15, 30, 60, 180, 360, 720, 1_080, 1_440)

    /**
     * Progressive snooze. Under an hour it still drops a minute per snooze
     * (10, 9, 8). From an hour up a minute is noise, so each snooze drops a
     * tenth of the first one instead, never going below that tenth.
     */
    fun progressiveMinutes(baseMinutes: Int, snoozesSoFar: Int): Int {
        val count = snoozesSoFar.coerceAtLeast(0)
        if (baseMinutes < 60) return (baseMinutes - count).coerceAtLeast(1)
        val step = baseMinutes / 10
        return (baseMinutes - step.toLong() * count).coerceAtLeast(step.toLong()).toInt()
    }

    /** Hours when [minutes] is a whole number of them (an hour or more), else null. */
    fun wholeHours(minutes: Int): Int? = if (minutes >= 60 && minutes % 60 == 0) minutes / 60 else null

    /** Past an hour the countdown names the clock time instead of counting minutes. */
    fun countdownShowsClockTime(remainingMillis: Long): Boolean = remainingMillis > 60 * 60_000L
}
