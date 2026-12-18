package com.sysadmindoc.alarmclock.service

internal object NextAlarmNotificationTiming {
    private const val ONE_MINUTE_MS = 60_000L
    private const val MIN_REFRESH_MS = 1_000L
    const val LIVE_UPDATE_PROGRESS_MAX = 1_000

    fun millisUntilNextRefresh(nowMillis: Long, triggerTimeMillis: Long): Long {
        val remaining = triggerTimeMillis - nowMillis
        if (remaining <= 0L) return 0L
        if (remaining <= ONE_MINUTE_MS) return remaining.coerceAtLeast(MIN_REFRESH_MS)

        val millisIntoDisplayedMinute = remaining % ONE_MINUTE_MS
        val untilDisplayedMinuteChanges = if (millisIntoDisplayedMinute == 0L) {
            MIN_REFRESH_MS
        } else {
            millisIntoDisplayedMinute + MIN_REFRESH_MS
        }
        return untilDisplayedMinuteChanges.coerceIn(MIN_REFRESH_MS, ONE_MINUTE_MS)
    }

    /**
     * How long the next-alarm notification stays hidden before it appears.
     * Zero means show it now: either no lead time is set (always shown) or
     * the alarm is already inside the lead window.
     */
    fun millisUntilShown(leadMinutes: Int, nowMillis: Long, triggerTimeMillis: Long): Long {
        if (leadMinutes <= 0) return 0L
        val remaining = triggerTimeMillis - nowMillis
        return (remaining - leadMinutes * ONE_MINUTE_MS).coerceAtLeast(0L)
    }

    /**
     * Whether the upcoming-alarm notification should offer Skip.
     *
     * The per-alarm "Early dismiss window" exists so a skip has to be a
     * deliberate act close to the alarm rather than something available all
     * evening. It had no consumer, so Skip was always offered and the setting
     * did nothing. Zero keeps the old always-on behaviour.
     */
    fun showsSkipAction(
        earlyDismissMinutes: Int,
        nowMillis: Long,
        triggerTimeMillis: Long
    ): Boolean {
        if (earlyDismissMinutes <= 0) return true
        val remaining = triggerTimeMillis - nowMillis
        return remaining <= earlyDismissMinutes * ONE_MINUTE_MS
    }

    /**
     * Whether the next-alarm notification is a live countdown right now: the
     * alarm is less than [windowMinutes] away. Zero turns the countdown off,
     * leaving the plain notification (#83).
     */
    fun shouldUseLiveUpdate(windowMinutes: Int, nowMillis: Long, triggerTimeMillis: Long): Boolean {
        if (windowMinutes <= 0) return false
        val remaining = triggerTimeMillis - nowMillis
        return remaining in 1L..windowMinutes * ONE_MINUTE_MS
    }

    /** How far through the countdown window the alarm is, scaled to [LIVE_UPDATE_PROGRESS_MAX]. */
    fun liveUpdateProgress(windowMinutes: Int, nowMillis: Long, triggerTimeMillis: Long): Int {
        val window = windowMinutes.coerceAtLeast(1) * ONE_MINUTE_MS
        val remaining = (triggerTimeMillis - nowMillis).coerceIn(0L, window)
        val elapsed = window - remaining
        return ((elapsed * LIVE_UPDATE_PROGRESS_MAX) / window)
            .toInt()
            .coerceIn(0, LIVE_UPDATE_PROGRESS_MAX)
    }
}
