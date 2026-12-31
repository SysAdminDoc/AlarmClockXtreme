package com.sysadmindoc.alarmclock.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.domain.SnoozeCutoff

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
    private const val ACTIVE_RING_ALARM_ID_KEY = "active_ring_alarm_id"
    private const val ACTIVE_RING_SCHEDULED_AT_KEY = "active_ring_scheduled_at"
    private const val ACTIVE_RING_FIRE_ID_KEY = "active_ring_fire_id"
    private const val ACTIVE_RING_WAKE_CONFIRM_REFIRE_KEY = "active_ring_wake_confirm_refire"
    private const val ACTIVE_RING_STARTED_AT_KEY = "active_ring_started_at"
    private const val ACTIVE_RING_STARTED_ELAPSED_KEY = "active_ring_started_elapsed"
    private const val ACTIVE_RING_BOOT_KEY = "active_ring_boot"

    /**
     * Maximum age for a persisted active ring to be revived on a START_STICKY
     * null-intent restart. Covers long auto-silence windows while preventing
     * stale leftovers from resurrecting hours later.
     */
    internal const val ACTIVE_RING_MAX_AGE_MS = 2 * 60 * 60 * 1000L

    private val activeRingLock = Any()

    data class ActiveRingState(
        val alarmId: Long,
        val scheduledAt: Long,
        val fireId: String,
        val wakeConfirmRefireCount: Int,
        val startedAtMillis: Long,
        val startedElapsedMillis: Long = 0L
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun snoozeCountKey(alarmId: Long) = "snooze_count_$alarmId"

    private fun unansweredRoundsKey(alarmId: Long) = "unanswered_rounds_$alarmId"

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

    /** How many times in a row this ring snoozed itself with nobody touching the phone. */
    fun unansweredRounds(context: Context, alarmId: Long): Int {
        if (snoozeCount(context, alarmId) == 0) return 0
        return prefs(context).getInt(unansweredRoundsKey(alarmId), 0).coerceAtLeast(0)
    }

    @SuppressLint("ApplySharedPref")
    fun setUnansweredRounds(context: Context, alarmId: Long, rounds: Int) {
        if (alarmId <= 0L) return
        prefs(context).edit()
            .putInt(unansweredRoundsKey(alarmId), rounds.coerceAtLeast(0))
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

    /**
     * When [alarm]'s snooze cutoff falls for the ring at [scheduledAt], counted
     * from the occurrence's first ring, or null when it has none.
     */
    fun snoozeCutoffAt(
        context: Context,
        alarm: Alarm,
        scheduledAt: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? = SnoozeCutoff.at(
        alarm,
        occurrenceTime(context, alarm.id, scheduledAt).takeIf { it > 0L } ?: nowMillis
    )

    /** The first ring [rememberOccurrence] kept for [alarmId], or 0. */
    fun rememberedFirstRing(context: Context, alarmId: Long): Long {
        if (alarmId <= 0L) return 0L
        return prefs(context).getLong(occurrenceKey(alarmId), 0L)
    }

    /** Called at each snooze, so every later row of the occurrence finds its first ring. */
    @SuppressLint("ApplySharedPref")
    fun rememberOccurrence(context: Context, alarmId: Long, scheduledAt: Long) {
        if (alarmId <= 0L || scheduledAt <= 0L) return
        prefs(context).edit()
            .putLong(occurrenceKey(alarmId), occurrenceTime(context, alarmId, scheduledAt))
            .commit()
    }

    /**
     * Persists the currently ringing real alarm synchronously so a START_STICKY
     * null-intent restart after a background kill can immediately resume it
     * without waiting for START_REDELIVER_INTENT backoff.
     */
    @SuppressLint("ApplySharedPref")
    fun setActiveRing(
        context: Context,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String,
        wakeConfirmRefireCount: Int = 0,
        startedAtMillis: Long = System.currentTimeMillis(),
        startedElapsedMillis: Long = SystemClock.elapsedRealtime()
    ) {
        if (alarmId <= 0L) return
        synchronized(activeRingLock) {
            prefs(context).edit()
                .putLong(ACTIVE_RING_ALARM_ID_KEY, alarmId)
                .putLong(ACTIVE_RING_SCHEDULED_AT_KEY, scheduledAt.coerceAtLeast(0L))
                .putString(ACTIVE_RING_FIRE_ID_KEY, fireId)
                .putInt(ACTIVE_RING_WAKE_CONFIRM_REFIRE_KEY, wakeConfirmRefireCount.coerceAtLeast(0))
                .putLong(ACTIVE_RING_STARTED_AT_KEY, startedAtMillis)
                .putLong(ACTIVE_RING_STARTED_ELAPSED_KEY, startedElapsedMillis.coerceAtLeast(0L))
                .putInt(ACTIVE_RING_BOOT_KEY, bootCount(context))
                .commit()
        }
    }

    /**
     * Reads the persisted active ring if it is still from the current boot and
     * within [maxAgeMillis]. Clears stale records automatically. One from an
     * earlier boot stays for [ringCutOffByRestart].
     */
    @SuppressLint("ApplySharedPref")
    fun readActiveRing(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        elapsedRealtimeMillis: Long = SystemClock.elapsedRealtime(),
        maxAgeMillis: Long = ACTIVE_RING_MAX_AGE_MS
    ): ActiveRingState? = synchronized(activeRingLock) {
        val prefs = prefs(context)
        val ring = storedRing(prefs) ?: return@synchronized null
        if (isFromEarlierBoot(context, prefs, elapsedRealtimeMillis)) return@synchronized null
        val expired = ring.startedAtMillis <= 0L ||
            (nowMillis - ring.startedAtMillis) > maxAgeMillis ||
            (ring.startedAtMillis - nowMillis) > 60_000L
        if (expired) {
            clearActiveRingLocked(context, expectedAlarmId = null)
            return@synchronized null
        }
        ring
    }

    /** The ring that was going when the phone went down, until [forgetRingCutOffByRestart]. */
    fun ringCutOffByRestart(
        context: Context,
        elapsedRealtimeMillis: Long = SystemClock.elapsedRealtime()
    ): ActiveRingState? = synchronized(activeRingLock) {
        val prefs = prefs(context)
        storedRing(prefs)?.takeIf { isFromEarlierBoot(context, prefs, elapsedRealtimeMillis) }
    }

    /** Leaves a ring that has started since alone. */
    fun forgetRingCutOffByRestart(
        context: Context,
        elapsedRealtimeMillis: Long = SystemClock.elapsedRealtime()
    ) {
        synchronized(activeRingLock) {
            if (isFromEarlierBoot(context, prefs(context), elapsedRealtimeMillis)) {
                clearActiveRingLocked(context, expectedAlarmId = null)
            }
        }
    }

    private fun storedRing(prefs: android.content.SharedPreferences): ActiveRingState? {
        val alarmId = prefs.getLong(ACTIVE_RING_ALARM_ID_KEY, -1L)
        if (alarmId <= 0L) return null
        return ActiveRingState(
            alarmId = alarmId,
            scheduledAt = prefs.getLong(ACTIVE_RING_SCHEDULED_AT_KEY, 0L).coerceAtLeast(0L),
            fireId = prefs.getString(ACTIVE_RING_FIRE_ID_KEY, null).orEmpty(),
            wakeConfirmRefireCount = prefs.getInt(ACTIVE_RING_WAKE_CONFIRM_REFIRE_KEY, 0).coerceAtLeast(0),
            startedAtMillis = prefs.getLong(ACTIVE_RING_STARTED_AT_KEY, 0L),
            startedElapsedMillis = prefs.getLong(ACTIVE_RING_STARTED_ELAPSED_KEY, 0L).coerceAtLeast(0L)
        )
    }

    // Time since boot alone misses a ring that began soon after one start and
    // is looked at later in the next.
    private fun isFromEarlierBoot(
        context: Context,
        prefs: android.content.SharedPreferences,
        elapsedRealtimeMillis: Long
    ): Boolean {
        val boot = bootCount(context)
        return prefs.getInt(ACTIVE_RING_BOOT_KEY, boot) != boot ||
            elapsedRealtimeMillis < prefs.getLong(ACTIVE_RING_STARTED_ELAPSED_KEY, 0L)
    }

    private fun bootCount(context: Context): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /**
     * Clears the persisted active ring. When [expectedAlarmId] is provided,
     * only clears if that alarm is still the persisted active ring (so
     * finalizing a preempted alarm cannot erase the newer ringing alarm).
     */
    @SuppressLint("ApplySharedPref")
    fun clearActiveRing(context: Context, expectedAlarmId: Long? = null) {
        synchronized(activeRingLock) {
            clearActiveRingLocked(context, expectedAlarmId)
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun clearActiveRingLocked(context: Context, expectedAlarmId: Long?) {
        val prefs = prefs(context)
        val current = prefs.getLong(ACTIVE_RING_ALARM_ID_KEY, -1L)
        if (expectedAlarmId != null && current != expectedAlarmId) return
        if (current > 0L) DirectBootAlarmCache.clearRinging(context, current)
        prefs.edit()
            .remove(ACTIVE_RING_ALARM_ID_KEY)
            .remove(ACTIVE_RING_SCHEDULED_AT_KEY)
            .remove(ACTIVE_RING_FIRE_ID_KEY)
            .remove(ACTIVE_RING_WAKE_CONFIRM_REFIRE_KEY)
            .remove(ACTIVE_RING_STARTED_AT_KEY)
            .remove(ACTIVE_RING_STARTED_ELAPSED_KEY)
            .remove(ACTIVE_RING_BOOT_KEY)
            .commit()
    }

    // A snoozed occurrence that ends leaves its last snooze time and first
    // ring behind (kept past clear(), like the ended occurrence), so a ring of
    // it again after the end still finds its first ring. The pair only ever
    // matches a ring set for that exact snooze time.
    @SuppressLint("ApplySharedPref")
    fun clear(context: Context, alarmId: Long) {
        if (alarmId <= 0L) return
        synchronized(activeRingLock) {
            val prefs = prefs(context)
            val edit = prefs.edit()
            val firstRingAt = prefs.getLong(occurrenceKey(alarmId), 0L)
            val snoozedUntil = prefs.getLong(snoozedUntilKey(alarmId), 0L)
            if (snoozeCount(context, alarmId) > 0 && firstRingAt > 0L && snoozedUntil > 0L) {
                edit.putLong(endedSnoozeKey(alarmId), snoozedUntil)
                    .putLong(endedFirstRingKey(alarmId), firstRingAt)
            }
            if (prefs.getLong(ACTIVE_RING_ALARM_ID_KEY, -1L) == alarmId) {
                DirectBootAlarmCache.clearRinging(context, alarmId)
                edit.remove(ACTIVE_RING_ALARM_ID_KEY)
                    .remove(ACTIVE_RING_SCHEDULED_AT_KEY)
                    .remove(ACTIVE_RING_FIRE_ID_KEY)
                    .remove(ACTIVE_RING_WAKE_CONFIRM_REFIRE_KEY)
                    .remove(ACTIVE_RING_STARTED_AT_KEY)
                    .remove(ACTIVE_RING_STARTED_ELAPSED_KEY)
                    .remove(ACTIVE_RING_BOOT_KEY)
            }
            edit.remove(snoozeCountKey(alarmId))
                .remove(unansweredRoundsKey(alarmId))
                .remove(snoozedUntilKey(alarmId))
                .remove(occurrenceKey(alarmId))
                .commit()
        }
    }
}
