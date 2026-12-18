package com.sysadmindoc.alarmclock.service

import android.annotation.SuppressLint
import android.content.Context

/**
 * Per-occurrence state that has to survive the service being killed and
 * restarted between a fire and the user's next tap.
 *
 * AlarmService owns the snooze count writes; the firing screen reads the snooze
 * count so it can show how many snoozes are left and stop offering one that
 * will be refused. AlarmScheduler keeps the last occurrence that ended, so a
 * ring of that occurrence again is known as one even in a fresh service. A
 * missed-alarm replay rings at the time of the miss, so the replay marks that
 * time as ended before it starts.
 */
object AlarmRuntimeState {
    private const val PREFS_NAME = "alarm_runtime_state"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun snoozeCountKey(alarmId: Long) = "snooze_count_$alarmId"

    private fun endedOccurrenceKey(alarmId: Long) = "ended_occurrence_$alarmId"

    private fun snoozedUntilKey(alarmId: Long) = "snoozed_until_$alarmId"

    private fun occurrenceKey(alarmId: Long) = "occurrence_at_$alarmId"

    private fun endedSnoozeKey(alarmId: Long) = "ended_snooze_at_$alarmId"

    private fun endedFirstRingKey(alarmId: Long) = "ended_first_ring_$alarmId"

    private fun resumeAtKey(alarmId: Long) = "resume_at_$alarmId"

    /**
     * The next meeting a snooze took a calendar row's arm from (see
     * AlarmScheduler.holdNextArmForSnooze). Kept past clear(), since the ring's
     * end clears the runtime state before the scheduler puts the arm back.
     */
    @SuppressLint("ApplySharedPref")
    fun setResumeAt(context: Context, alarmId: Long, atMillis: Long) {
        if (alarmId <= 0L || atMillis <= 0L) return
        prefs(context).edit().putLong(resumeAtKey(alarmId), atMillis).commit()
    }

    /** Reads and forgets the time [setResumeAt] kept, or 0. */
    @SuppressLint("ApplySharedPref")
    fun takeResumeAt(context: Context, alarmId: Long): Long {
        if (alarmId <= 0L) return 0L
        val prefs = prefs(context)
        val at = prefs.getLong(resumeAtKey(alarmId), 0L)
        if (at != 0L) prefs.edit().remove(resumeAtKey(alarmId)).commit()
        return at
    }

    /** The time [alarmId]'s last ended ring was set for, or 0. */
    fun lastEndedOccurrence(context: Context, alarmId: Long): Long {
        if (alarmId <= 0L) return 0L
        return prefs(context).getLong(endedOccurrenceKey(alarmId), 0L)
    }

    // Kept past clear(): it names one occurrence, so it can only ever match a
    // later ring of that same occurrence.
    @SuppressLint("ApplySharedPref")
    fun setLastEndedOccurrence(context: Context, alarmId: Long, scheduledAt: Long) {
        if (alarmId <= 0L || scheduledAt <= 0L) return
        prefs(context).edit()
            .putLong(endedOccurrenceKey(alarmId), scheduledAt)
            .commit()
    }

    fun snoozeCount(context: Context, alarmId: Long): Int {
        if (alarmId <= 0L) return 0
        return prefs(context).getInt(snoozeCountKey(alarmId), 0).coerceAtLeast(0)
    }

    // commit(), not apply(): this is the snooze count of an alarm that is
    // ringing right now. apply() queues the write, and a process death between
    // the queue and the flush hands the user a snooze cap that is already spent
    // or one that never runs out. The file holds one int.
    @SuppressLint("ApplySharedPref")
    fun setSnoozeCount(context: Context, alarmId: Long, count: Int) {
        if (alarmId <= 0L) return
        prefs(context).edit()
            .putInt(snoozeCountKey(alarmId), count.coerceAtLeast(0))
            .commit()
    }

    /** When [alarmId]'s snoozed ring is due, or 0 when it isn't snoozed. */
    fun snoozedUntil(context: Context, alarmId: Long): Long {
        if (alarmId <= 0L) return 0L
        return prefs(context).getLong(snoozedUntilKey(alarmId), 0L)
    }

    // commit() for the same reason as the count: a snooze that needs its
    // challenge is held by this value, and a lost write would let it be skipped.
    @SuppressLint("ApplySharedPref")
    fun setSnoozedUntil(context: Context, alarmId: Long, atMillis: Long) {
        if (alarmId <= 0L) return
        prefs(context).edit()
            .putLong(snoozedUntilKey(alarmId), atMillis.coerceAtLeast(0L))
            .commit()
    }

    /**
     * The time the ring at [scheduledAt] belongs to. A snooze re-arms the
     * alarm at the snooze time and its re-ring carries that time, so without
     * this a snoozed ring's history rows land at the last snooze. The calendar
     * auto-alarm reads those rows by time, and a late ring snoozed past
     * midnight marked the next day as done.
     */
    fun occurrenceTime(context: Context, alarmId: Long, scheduledAt: Long): Long {
        if (alarmId <= 0L) return scheduledAt
        val prefs = prefs(context)
        return occurrenceTimeFor(
            scheduledAt = scheduledAt,
            snoozeCount = snoozeCount(context, alarmId),
            firstRingAt = prefs.getLong(occurrenceKey(alarmId), 0L),
            endedSnoozeAt = prefs.getLong(endedSnoozeKey(alarmId), 0L),
            endedFirstRingAt = prefs.getLong(endedFirstRingKey(alarmId), 0L)
        )
    }

    /**
     * A snoozed ring keeps its first ring's time. So does a ring again of a
     * snoozed occurrence that already ended (the wake-up check, a missed-alarm
     * replay), which carries the last snooze's time. Anything else keeps its own.
     */
    internal fun occurrenceTimeFor(
        scheduledAt: Long,
        snoozeCount: Int,
        firstRingAt: Long,
        endedSnoozeAt: Long = 0L,
        endedFirstRingAt: Long = 0L
    ): Long = when {
        snoozeCount > 0 && firstRingAt in 1..scheduledAt -> firstRingAt
        snoozeCount == 0 && scheduledAt > 0L && scheduledAt == endedSnoozeAt &&
            endedFirstRingAt in 1..scheduledAt -> endedFirstRingAt
        else -> scheduledAt
    }

    /** Called at each snooze, so every later row of the occurrence finds its first ring. */
    @SuppressLint("ApplySharedPref")
    fun rememberOccurrence(context: Context, alarmId: Long, scheduledAt: Long) {
        if (alarmId <= 0L || scheduledAt <= 0L) return
        prefs(context).edit()
            .putLong(occurrenceKey(alarmId), occurrenceTime(context, alarmId, scheduledAt))
            .commit()
    }

    // A snoozed occurrence that ends leaves its last snooze time and first
    // ring behind (kept past clear(), like the ended occurrence), so a ring of
    // it again after the end still finds its first ring. The pair only ever
    // matches a ring set for that exact snooze time.
    @SuppressLint("ApplySharedPref")
    fun clear(context: Context, alarmId: Long) {
        if (alarmId <= 0L) return
        val prefs = prefs(context)
        val edit = prefs.edit()
        val firstRingAt = prefs.getLong(occurrenceKey(alarmId), 0L)
        val snoozedUntil = prefs.getLong(snoozedUntilKey(alarmId), 0L)
        if (snoozeCount(context, alarmId) > 0 && firstRingAt > 0L && snoozedUntil > 0L) {
            edit.putLong(endedSnoozeKey(alarmId), snoozedUntil)
                .putLong(endedFirstRingKey(alarmId), firstRingAt)
        }
        edit.remove(snoozeCountKey(alarmId))
            .remove(snoozedUntilKey(alarmId))
            .remove(occurrenceKey(alarmId))
            .commit()
    }
}
