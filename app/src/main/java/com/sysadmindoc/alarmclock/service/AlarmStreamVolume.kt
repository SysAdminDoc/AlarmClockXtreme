package com.sysadmindoc.alarmclock.service

import android.media.AudioManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * The one place a ringing alarm writes STREAM_ALARM.
 *
 * The configured level, the backup escalation's rise and the restore at the
 * end of the ring all go through [targetLevel] here, so a late player callback
 * can't pull a rise back down, and the ring ends at the level the escalation
 * found.
 */
internal class AlarmStreamVolume(private val audioManager: AudioManager) {
    private val lock = Any()
    private var target: Int? = null
    private var levelBeforeEscalation: Int? = null
    private var escalating = false

    /** The level the alarm stream should be at right now, or null between rings. */
    val targetLevel: Int?
        get() = synchronized(lock) { target }

    /**
     * Starts a ring: remembers where the stream sat. Repeat calls keep the
     * first, so a fallback restarting the audio doesn't move it.
     */
    fun beginRing() {
        synchronized(lock) {
            if (target == null) target = current()
        }
    }

    /** Sets the alarm's own volume ("override system volume"). */
    fun applyConfigured(percent: Int) {
        synchronized(lock) {
            // Once the escalation is climbing, a player that reaches its
            // ready state late (a slow radio stream, a fallback tone) must not
            // pull the stream back down to the alarm's own level.
            if (escalating) return
            val level = configuredLevel(max(), percent)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, level, 0)
            // Between rings there is nothing to hold: a player callback that
            // lands after the ring ended must not seed the next ring's target.
            if (target != null) target = level
        }
    }

    /**
     * The backup escalation: climbs to full volume one step at a time over
     * [totalMillis] instead of jumping there. Each step moves the target, so
     * anything holding the stream at the target follows the climb.
     */
    suspend fun riseToMax(totalMillis: Long) {
        val steps = synchronized(lock) { max() - maxOf(current(), target ?: 0) }.coerceAtLeast(1)
        val stepDelay = totalMillis / steps
        while (stepUp()) delay(stepDelay)
    }

    /** One step of the climb. False once the top is reached or the ring is over. */
    private fun stepUp(): Boolean {
        synchronized(lock) {
            // No target means the ring already ended: a step that lost the
            // race with endRing() must not raise the stream afterwards.
            val from = target ?: return false
            if (!escalating) {
                escalating = true
                // A ring raised from zero already holds the level to put back.
                levelBeforeEscalation = levelBeforeEscalation ?: current()
            }
            val max = max()
            val next = (maxOf(current(), from) + 1).coerceAtMost(max)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, next, 0)
            target = next
            return next < max
        }
    }

    /**
     * Forgets the ring and puts back the level the escalation started from.
     * Null when the escalation never ran, so there is nothing to put back.
     */
    fun endRing(): Result<Int>? {
        val restore = synchronized(lock) {
            val level = levelBeforeEscalation
            target = null
            levelBeforeEscalation = null
            escalating = false
            level
        } ?: return null
        return runCatching {
            val level = restore.coerceIn(0, max())
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, level, 0)
            level
        }
    }

    /**
     * For the volume lock (#67): puts a turned-down stream back to
     * [targetLevel]. Never raises it past the target, and does nothing
     * between rings. True when it had to step in.
     */
    fun enforceTarget(): Boolean {
        synchronized(lock) {
            val level = target ?: return false
            if (current() >= level) return false
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, level, 0)
            return true
        }
    }

    /**
     * Raises `STREAM_ALARM` from 0 when a non-muted alarm does not override the
     * system alarm volume, preventing silent alarms when the user left the
     * alarm slider at zero. During a ring, [endRing] puts the slider back at
     * zero afterwards, so the ring is heard without changing the setting.
     * No-op on fixed-volume devices.
     */
    fun ensureAudibleIfZero(): Boolean {
        synchronized(lock) {
            if (audioManager.isVolumeFixed) return false
            val before = current()
            if (before > 0) return false
            val maxVol = max()
            if (maxVol <= 0) return false
            val audibleLevel = configuredLevel(maxVol, DEFAULT_UNMUTE_PERCENT)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, audibleLevel, 0)
            if (target != null) {
                target = audibleLevel
                if (levelBeforeEscalation == null) levelBeforeEscalation = before
            }
            return true
        }
    }

    private fun current(): Int = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)

    private fun max(): Int = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)

    companion object {
        /** How long the escalation takes to climb from the alarm's level to full volume. */
        const val ESCALATION_RISE_MILLIS = 30_000L
        private const val DEFAULT_UNMUTE_PERCENT = 50

        fun configuredLevel(max: Int, percent: Int): Int =
            (max * percent / 100f).toInt().coerceIn(1, max)
    }
}

internal object AlarmVolumeEscalation {
    /**
     * Suspends until the ring has been at its full fade-in level for
     * [delayMillis].
     */
    suspend fun awaitDelayAfterFade(delayMillis: Long, currentFade: () -> Job?) {
        while (true) {
            // A finished or cancelled fade returns from join() at once.
            val fade = currentFade()
            fade?.join()
            delay(delayMillis)
            // A fallback tone that started its own fade during the wait
            // (the configured sound failed) gets the full delay too.
            if (currentFade() === fade) return
        }
    }
}
