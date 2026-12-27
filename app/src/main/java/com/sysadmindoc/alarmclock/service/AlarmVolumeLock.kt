package com.sysadmindoc.alarmclock.service

import kotlinx.coroutines.delay

/**
 * The opt-in alarm volume lock (#67). While an alarm rings, a turned-down
 * alarm stream goes back to where the alarm should be right now: the alarm's
 * own volume, the level it started at, or the escalation's current step. It
 * never pushes past that, so it can't skip ahead of a fade or a rise.
 */
internal object AlarmVolumeLock {
    const val CHECK_INTERVAL_MILLIS = 500L

    /**
     * Runs until cancelled. [paused] holds it off while a challenge has the
     * sound ducked or a call has it turned down.
     */
    suspend fun hold(
        volume: AlarmStreamVolume,
        paused: () -> Boolean,
        intervalMillis: Long = CHECK_INTERVAL_MILLIS
    ) {
        while (true) {
            if (!paused()) volume.enforceTarget()
            delay(intervalMillis)
        }
    }
}
