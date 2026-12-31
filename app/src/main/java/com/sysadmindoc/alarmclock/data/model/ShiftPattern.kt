package com.sysadmindoc.alarmclock.data.model

import androidx.annotation.StringRes
import com.sysadmindoc.alarmclock.R
import java.text.Normalizer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Days that ring and days that don't, repeating from a start date: a preset,
 * or a cycle the user set up ("every 3 days", "2-2-3").
 *
 * [runs] is what a custom cycle holds: days on, days off, days on and so on.
 * It's empty for a preset, and only a preset has names of its own in
 * [titleRes] and [shortLabelRes].
 */
data class ShiftPattern(
    val key: String,
    @StringRes val titleRes: Int,
    @StringRes val shortLabelRes: Int,
    val pattern: String,
    val runs: List<Int> = emptyList(),
) {
    val cycleLength: Int = pattern.length

    val isCustom: Boolean get() = runs.isNotEmpty()

    /** N for a cycle that rings on one day in N, else null. */
    val everyDays: Int? get() = if (runs.size == 2 && runs[0] == 1) cycleLength else null

    fun shiftCodeFor(startDate: LocalDate, date: LocalDate): Char {
        val days = ChronoUnit.DAYS.between(startDate, date)
        val index = Math.floorMod(days, cycleLength.toLong()).toInt()
        return pattern[index]
    }

    fun isWorkDate(startDate: LocalDate, date: LocalDate): Boolean {
        return shiftCodeFor(startDate, date) in WORK_CODES
    }

    companion object {
        private val WORK_CODES = setOf('D', 'N', 'W')

        /**
         * Starts the key of a custom cycle, "CYCLE:1-2". Versions before
         * custom cycles look a key up among the presets, find nothing, and
         * drop the pattern.
         */
        private const val CUSTOM_PREFIX = "CYCLE:"
        private val CUSTOM_KEY = Regex("CYCLE:[0-9]{1,3}(-[0-9]{1,3}){1,13}")

        private val NOT_DIGITS = Regex("[^0-9]+")

        const val MAX_CYCLE_DAYS = 365
        const val MAX_CYCLE_RUNS = 14

        val presets: List<ShiftPattern> = listOf(
            ShiftPattern(
                key = "DDNNO",
                titleRes = R.string.shift_ddnno_title,
                shortLabelRes = R.string.shift_ddnno_short,
                pattern = "DDNNO"
            ),
            ShiftPattern(
                key = "FOUR_ON_FOUR_OFF",
                titleRes = R.string.shift_four_title,
                shortLabelRes = R.string.shift_four_short,
                pattern = "WWWWOOOO"
            ),
            ShiftPattern(
                key = "PANAMA",
                titleRes = R.string.shift_panama_title,
                shortLabelRes = R.string.shift_panama_short,
                pattern = "DDOODDDOODDOOO"
            ),
            ShiftPattern(
                key = "DUPONT",
                titleRes = R.string.shift_dupont_title,
                shortLabelRes = R.string.shift_dupont_short,
                pattern = "NNNNOOODDDONNNOOODDDDOOOOOOO"
            ),
            ShiftPattern(
                key = "PITMAN",
                titleRes = R.string.shift_pitman_title,
                shortLabelRes = R.string.shift_pitman_short,
                pattern = "NNOONNNOONNOOO"
            )
        )

        val validKeys: Set<String> = presets.map { it.key }.toSet()

        fun fromKey(key: String): ShiftPattern? {
            val normalized = key.trim().uppercase(Locale.US)
            presets.firstOrNull { it.key == normalized }?.let { return it }
            if (!CUSTOM_KEY.matches(normalized)) return null
            return custom(normalized.removePrefix(CUSTOM_PREFIX).split('-').map { it.toInt() })
        }

        /**
         * A cycle of days on, days off, days on and so on, or null when it's
         * out of bounds.
         */
        fun custom(runs: List<Int>): ShiftPattern? {
            if (runs.size !in 2..MAX_CYCLE_RUNS || runs.any { it !in 1..MAX_CYCLE_DAYS }) return null
            if (runs.sum() > MAX_CYCLE_DAYS) return null
            return ShiftPattern(
                key = CUSTOM_PREFIX + runs.joinToString("-"),
                titleRes = R.string.alarm_edit_cycle,
                shortLabelRes = R.string.alarm_edit_cycle,
                pattern = wholeCycle(runs).withIndex().joinToString("") { (index, days) ->
                    (if (index % 2 == 0) "W" else "O").repeat(days)
                },
                runs = runs
            )
        }

        /**
         * An odd count trades places on the next pass, the way a 2-2-3 rota is
         * read: 2 on, 2 off, 3 on, then 2 off, 2 on, 3 off.
         */
        fun wholeCycle(runs: List<Int>): List<Int> = if (runs.size % 2 == 0) runs else runs + runs

        fun everyDays(days: Int): ShiftPattern? = custom(listOf(1, days - 1))

        /** What the user typed: "2-2-3", "4 on 3 off", full-width digits too. Null when it's no cycle. */
        fun fromTyped(text: String): ShiftPattern? {
            val numbers = Normalizer.normalize(text, Normalizer.Form.NFKC)
                .split(NOT_DIGITS)
                .filter { it.isNotEmpty() }
            return custom(numbers.map { it.toIntOrNull() ?: return null })
        }

        fun normalizedKey(key: String): String {
            return fromKey(key)?.key.orEmpty()
        }
    }
}
