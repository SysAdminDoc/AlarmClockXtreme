package com.sysadmindoc.alarmclock.worker

import javax.inject.Inject
import kotlinx.coroutines.delay

/**
 * Wall clock and waiting for the sunrise ramp. A ramp runs for up to three
 * hours of wall-clock time, so tests swap this for a clock they move by hand.
 */
open class SunriseClock @Inject constructor() {
    open fun now(): Long = System.currentTimeMillis()

    open suspend fun sleep(millis: Long) {
        delay(millis)
    }
}
