package com.sysadmindoc.alarmclock.service

/**
 * Which ring a dismiss or snooze acts on. The service rings one alarm at a
 * time, but an action can name another one: the full-screen fallback or
 * notification of an alarm another alarm took over from, or a snoozed alarm
 * ended early from its silent screen (#84). Each acts on its own alarm and
 * never stops a different one that is ringing.
 */
internal object RingActionRouting {

    enum class Target {
        /** Nothing else is ringing, or the action names the alarm that is. */
        RINGING,

        /** Another alarm rings: act on the named alarm's own occurrence and leave the ring alone. */
        OTHER_ALARM,

        /** Ignore it. */
        REFUSED
    }

    fun target(
        ringingAlarmId: Long,
        ringingIsTest: Boolean,
        alarmId: Long,
        testRun: Boolean,
        earlyDismiss: Boolean = false
    ): Target = when {
        ringingAlarmId == -1L -> Target.RINGING
        // A leftover test action never touches a real alarm, and a test only
        // acts on its own ring.
        testRun && (!ringingIsTest || alarmId != ringingAlarmId) -> Target.REFUSED
        alarmId == ringingAlarmId ->
            // Ended early while a test of the same alarm rings: the test isn't
            // the snoozed ring, so ending it would leave the snooze armed.
            if (earlyDismiss && ringingIsTest) Target.REFUSED else Target.RINGING
        alarmId <= 0L -> Target.REFUSED
        else -> Target.OTHER_ALARM
    }

    /**
     * When the ring an action ends started, for a service that wasn't running
     * that ring (it was restarted, or the alarm was snoozed). The history's
     * response times and streaks only count rows that have one. A snoozed
     * alarm ended early is placed when its silent screen opened; any other
     * ring at its scheduled time once that has passed.
     */
    fun firedAtForAction(
        scheduledAt: Long,
        nowMillis: Long,
        earlyDismiss: Boolean,
        challengeSolveTimeMs: Long
    ): Long = when {
        earlyDismiss -> (nowMillis - challengeSolveTimeMs.coerceAtLeast(0L)).coerceAtLeast(1L)
        scheduledAt in 1L..nowMillis -> scheduledAt
        else -> nowMillis
    }
}
