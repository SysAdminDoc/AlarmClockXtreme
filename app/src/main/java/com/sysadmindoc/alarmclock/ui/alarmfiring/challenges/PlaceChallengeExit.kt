package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import android.annotation.SuppressLint
import android.content.Context
import java.time.LocalDate
import java.time.YearMonth

/**
 * "I can't get to it": the way past a challenge that only works in one place,
 * for a morning spent somewhere else. It swaps in sentences to type, one more
 * for each time it was already used that month. Only the count is kept, never
 * where the phone was or what the challenge asked for.
 */
object PlaceChallengeExit {
    const val MAX_SENTENCES = 10

    private const val PREFS_NAME = "place_challenge_exit"
    private const val MONTH_KEY = "month"
    private const val USES_KEY = "uses"
    private const val LAST_RING_KEY = "last_ring"

    private val PLACE_BOUND = setOf(
        ChallengeType.BARCODE_SCAN,
        ChallengeType.NFC_SCAN,
        ChallengeType.PHOTO_MATCH,
        ChallengeType.WIFI_CONNECT
    )

    fun isPlaceBound(type: ChallengeType?): Boolean = type in PLACE_BOUND

    /**
     * Names one ring by when it first rang, so its snoozes count as the same
     * one. "" when that isn't known, which never matches an earlier ring.
     */
    fun ringKey(alarmId: Long, occurrenceAt: Long): String =
        if (occurrenceAt > 0L) "$alarmId:$occurrenceAt" else ""

    /**
     * How many sentences [ring] costs. A ring that already used the exit keeps
     * its price, so a chain, a repeated step or a snooze asks for the same
     * each time.
     */
    fun sentencesFor(context: Context, ring: String, today: LocalDate = LocalDate.now()): Int {
        val used = usesThisMonth(context, today)
        val sameRing = used > 0 && ring.isNotEmpty() &&
            prefs(context).getString(LAST_RING_KEY, null) == ring
        return (if (sameRing) used else used + 1).coerceIn(1, MAX_SENTENCES)
    }

    /** Counts a use by [ring], once however often it's used, and returns its price. */
    @SuppressLint("ApplySharedPref")
    fun use(context: Context, ring: String, today: LocalDate = LocalDate.now()): Int {
        val used = usesThisMonth(context, today)
        val sameRing = used > 0 && ring.isNotEmpty() &&
            prefs(context).getString(LAST_RING_KEY, null) == ring
        if (!sameRing) {
            // commit, since the phone can be switched off right after.
            prefs(context).edit()
                .putString(MONTH_KEY, YearMonth.from(today).toString())
                .putInt(USES_KEY, used + 1)
                .putString(LAST_RING_KEY, ring)
                .commit()
        }
        return sentencesFor(context, ring, today)
    }

    fun usesThisMonth(context: Context, today: LocalDate = LocalDate.now()): Int {
        val prefs = prefs(context)
        if (prefs.getString(MONTH_KEY, null) != YearMonth.from(today).toString()) return 0
        return prefs.getInt(USES_KEY, 0).coerceAtLeast(0)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
