package com.sysadmindoc.alarmclock.service

import com.sysadmindoc.alarmclock.data.model.Alarm
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlarmSoundDelayTest {
    private val alarm = Alarm(id = 1L, hour = 7, minute = 0, soundDelaySeconds = 300)
    private val start = 1_000_000L

    private fun left(alarm: Alarm, now: Long = start, wakeCheckRing: Boolean = false) =
        AlarmSoundDelay.millisLeft(alarm, start, now, wakeCheckRing)

    @Test
    fun `the wait counts from the start of the ring`() {
        assertEquals(300_000L, left(alarm))
        // Picked up again after the app was killed two minutes in.
        assertEquals(180_000L, left(alarm, now = start + 120_000L))
        assertEquals(0L, left(alarm, now = start + 301_000L))
        // The clock went back an hour mid-ring.
        assertEquals(300_000L, left(alarm, now = start - 3_600_000L))
    }

    @Test
    fun `an alarm without a delay or without a sound has nothing to wait for`() {
        assertEquals(0L, left(alarm.copy(soundDelaySeconds = 0)))
        assertEquals(0L, left(alarm.copy(ringtoneUri = "silent")))
        assertEquals(0L, left(alarm.copy(overrideSystemVolume = true, volume = 0)))
    }

    @Test
    fun `the ring after an unanswered wake check is loud at once`() {
        assertEquals(0L, left(alarm, wakeCheckRing = true))
    }

    @Test
    fun `a delay past the longest one is cut to it`() {
        assertEquals(24 * 60_000L, left(alarm.copy(soundDelaySeconds = 90_000)))
    }

    @Test
    fun `the sound waits out its delay`() = runTest {
        AlarmSoundDelay.await(300_000L, onlySignal = null)
        assertEquals(300_000L, currentTime)
    }

    @Test
    fun `a flash that keeps going doesn't change the wait`() = runTest {
        val flash = backgroundScope.launch { delay(3_600_000L) }
        AlarmSoundDelay.await(300_000L, onlySignal = flash)
        assertEquals(300_000L, currentTime)
    }

    @Test
    fun `the sound starts when the only signal stops`() = runTest {
        val flash: Job = launch { delay(20_000L) }
        AlarmSoundDelay.await(300_000L, onlySignal = flash)
        assertEquals(20_000L, currentTime)
    }

    @Test
    fun `the backup sound counts from the end of the delay`() = runTest {
        var soundAt = -1L
        var backupAt = -1L
        val ring = launch {
            AlarmSoundDelay.await(300_000L, onlySignal = null)
            soundAt = currentTime
            val fade = launch { delay(60_000L) }
            AlarmVolumeEscalation.awaitDelayAfterFade(40_000L) { fade }
            backupAt = currentTime
        }
        ring.join()
        assertEquals(300_000L, soundAt)
        assertEquals(400_000L, backupAt)
    }
}
