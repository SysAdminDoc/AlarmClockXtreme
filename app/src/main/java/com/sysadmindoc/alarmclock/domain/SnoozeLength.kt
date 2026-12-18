package com.sysadmindoc.alarmclock.domain

/**
 * Snooze lengths from a minute up to a day (#66). Long snoozes turn a ringing
 * reminder into "remind me again later today" or "tomorrow".
 */
object SnoozeLength {
    const val MAX_MINUTES = 1_440

    /** What the editor offers, shortest first. */
    val EDITOR_CHOICES: List<Int> = listOf(1, 3, 5, 10, 15, 20, 30, 60, 180, 360, 720, 1_080, 1_440)

    /**
     * Lengths Settings offers for the ringing screen's one-tap snooze row.
     * The user picks any of them; [DEFAULT_FIRING_CHOICES] is what a fresh
     * install shows.
     */
    val FIRING_CHOICE_MENU: List<Int> =
        listOf(1, 3, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240, 360, 480, 720, 1_080, 1_440)

    val DEFAULT_FIRING_CHOICES: List<Int> = listOf(5, 15, 30, 60)

    /** Stored form of the ringing screen's choices: "5,15,30,60". */
    fun encodeFiringChoices(minutes: Collection<Int>): String =
        normalizeFiringChoices(minutes).joinToString(",")

    /**
     * Reads the stored choices back: shortest first, no repeats, each within a
     * minute and a day. Anything unreadable is dropped rather than failing the
     * whole list, and an empty string means the user turned every choice off.
     */
    fun decodeFiringChoices(stored: String): List<Int> =
        normalizeFiringChoices(stored.split(',').mapNotNull { it.trim().toIntOrNull() })

    private fun normalizeFiringChoices(minutes: Collection<Int>): List<Int> =
        minutes.filter { it in 1..MAX_MINUTES }.distinct().sorted()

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
