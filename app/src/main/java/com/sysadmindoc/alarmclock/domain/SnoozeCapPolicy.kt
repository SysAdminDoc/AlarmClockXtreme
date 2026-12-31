package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm

/** What a snooze request should do once the per-alarm cap comes into play. */
enum class SnoozeCapOutcome {
    /** Snooze normally. */
    SNOOZE,

    /** No snooze is left and the alarm has no dismiss challenge, so stop it. */
    AUTO_DISMISS,

    /** No snooze is left but the alarm is challenge-protected, so keep ringing. */
    REFUSE
}

/**
 * Decides what the snooze cap means for a given alarm.
 *
 * The cap used to record a dismiss and stop the alarm unconditionally, which
 * handed challenge-protected alarms a way out that never involved solving the
 * challenge: tap Snooze once more than the cap and the alarm is gone. Where a
 * challenge is configured, exhausting the cap now takes the snooze away
 * instead of taking the alarm away.
 */
object SnoozeCapPolicy {

    /**
     * Whether something has to be satisfied before this alarm may be dismissed.
     *
     * Location dismissal counts: `FiringUiState.canDismiss` gates on it exactly
     * like a challenge, so letting the snooze cap auto-dismiss such an alarm
     * would be the same escape hatch by another name.
     */
    fun hasDismissGate(alarm: Alarm): Boolean =
        alarm.challengeType.trim().uppercase() != "NONE" ||
            alarm.challengeChain.isNotBlank() ||
            alarm.locationDismissEnabled

    /** Auto-snoozes in a row, with nobody touching the phone, before an unlimited alarm ends as missed. */
    const val MAX_UNANSWERED_ROUNDS = 5

    /** True when [alarm] limits snoozes at all (0 means unlimited). */
    fun isCapped(alarm: Alarm): Boolean = alarm.maxSnoozeCount > 0

    /**
     * Snoozes still available after [snoozeCount] have been used, or null when
     * the alarm is uncapped. An alarm with snooze switched off has none.
     */
    fun snoozesRemaining(alarm: Alarm, snoozeCount: Int): Int? = when {
        !alarm.snoozeEnabled -> 0
        !isCapped(alarm) -> null
        else -> (alarm.maxSnoozeCount - snoozeCount.coerceAtLeast(0)).coerceAtLeast(0)
    }

    /**
     * True when the user may still snooze after [snoozeCount] snoozes.
     * [pastCutoff] is [SnoozeCutoff.reached] for this ring.
     */
    fun canSnooze(alarm: Alarm, snoozeCount: Int, pastCutoff: Boolean = false): Boolean =
        outcomeFor(alarm, snoozeCount, pastCutoff) != SnoozeCapOutcome.REFUSE

    /**
     * True when an unanswered alarm hitting auto-silence should automatically
     * snooze rather than end as missed. Requires the global opt-in, snooze
     * enabled on the alarm, and at least one snooze remaining. An alarm with
     * unlimited snoozes gets [MAX_UNANSWERED_ROUNDS] of these in a row, or it
     * would ring in an empty home until the battery died.
     */
    fun shouldAutoSnoozeOnTimeout(
        alarm: Alarm,
        snoozeCount: Int,
        autoSnoozeOnTimeoutEnabled: Boolean,
        unansweredRounds: Int = 0,
        pastCutoff: Boolean = false
    ): Boolean = autoSnoozeOnTimeoutEnabled &&
        outcomeFor(alarm, snoozeCount, pastCutoff) == SnoozeCapOutcome.SNOOZE &&
        (isCapped(alarm) || unansweredRounds < MAX_UNANSWERED_ROUNDS)

    /**
     * With snooze switched off every request is refused, never turned into a
     * dismiss: a flip, a volume key or a notification tap must not stop an
     * alarm the user set up to have no snooze at all. A ring past its cutoff
     * ([pastCutoff]) has no snoozes left, whatever its count says.
     */
    fun outcomeFor(alarm: Alarm, snoozeCount: Int, pastCutoff: Boolean = false): SnoozeCapOutcome {
        if (!alarm.snoozeEnabled) return SnoozeCapOutcome.REFUSE
        val next = snoozeCount.coerceAtLeast(0) + 1
        val hasSnoozeLeft = !isCapped(alarm) || next <= alarm.maxSnoozeCount
        if (hasSnoozeLeft && !pastCutoff) return SnoozeCapOutcome.SNOOZE
        return if (hasDismissGate(alarm)) {
            SnoozeCapOutcome.REFUSE
        } else {
            SnoozeCapOutcome.AUTO_DISMISS
        }
    }
}
