package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #74: the backup escalation fired 40 s after the ring started, in the middle
 * of a five-minute fade, and threw STREAM_ALARM straight to maximum. These pin
 * the order (fade, then the delay, then a rise) and the shape of the rise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmStreamVolumeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audioManager = context.getSystemService(AudioManager::class.java)

    @Before
    fun setUp() {
        shadowOf(audioManager).setStreamMaxVolume(15)
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
    }

    private fun level() = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)

    @Test
    fun `the escalation leaves a five-minute fade alone and counts its delay from the end`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        val fade = launch { delay(300_000) }
        val escalation = launch {
            AlarmVolumeEscalation.awaitDelayAfterFade(40_000) { fade }
            volume.riseToMax(AlarmStreamVolume.ESCALATION_RISE_MILLIS)
        }

        advanceTimeBy(300_000L + 39_000L)
        assertEquals("nothing may touch the stream during the fade or the delay after it", 5, level())

        advanceTimeBy(2_000)
        assertEquals("the rise starts one step up, not at maximum", 6, level())
        escalation.cancel()
    }

    @Test
    fun `a fade the fallback restarts during the wait starts the count again`() = runTest {
        var fade: Job? = launch { delay(10_000) }
        var escalated = false
        launch {
            AlarmVolumeEscalation.awaitDelayAfterFade(40_000) { fade }
            escalated = true
        }

        advanceTimeBy(20_000)
        // The configured tone failed and the default tone took over with its
        // own fade, from 20 s to 80 s.
        fade = launch { delay(60_000) }
        advanceTimeBy(100_000)
        assertFalse("40 s after the second fade ends is 120 s, not before", escalated)

        advanceTimeBy(1_000)
        assertTrue(escalated)
    }

    @Test
    fun `the rise climbs one step at a time to full volume and the ring puts it back`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        val seen = mutableListOf(level())
        val rise = launch { volume.riseToMax(30_000) }

        repeat(40) {
            advanceTimeBy(1_000)
            if (level() != seen.last()) seen += level()
        }

        assertEquals((5..15).toList(), seen)
        assertTrue(rise.isCompleted)
        assertEquals(5, volume.endRing()?.getOrNull())
        assertEquals(5, level())
    }

    @Test
    fun `the alarm's own volume is honoured and a late player start can't pull a rise back`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        volume.applyConfigured(40)
        assertEquals(6, level())
        assertEquals(6, volume.targetLevel)

        val rise = launch { volume.riseToMax(30_000) }
        runCurrent()
        assertEquals(7, level())

        // A radio stream reaching onReady late sets the alarm's volume again.
        volume.applyConfigured(40)
        assertEquals(7, level())
        assertEquals(7, volume.targetLevel)

        rise.cancel()
        assertEquals("the ring ends where the escalation found it", 6, volume.endRing()?.getOrNull())
        assertEquals(null, volume.targetLevel)
    }

    @Test
    fun `a player that reports ready after the ring ended doesn't carry into the next ring`() {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        volume.endRing()
        // The last ring's radio stream reaches onReady after its dismiss.
        volume.applyConfigured(80)
        assertEquals(null, volume.targetLevel)

        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 4, 0)
        volume.beginRing()

        assertEquals("the next ring starts from where the stream is", 4, volume.targetLevel)
    }

    // An alarm slider left at zero is raised so the ring is heard, then put
    // back: the ring mustn't change the user's setting for good.
    @Test
    fun `a ring raised from zero puts the slider back at zero when it ends`() {
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()

        assertTrue(volume.ensureAudibleIfZero())
        assertEquals(7, level())
        assertEquals(7, volume.targetLevel)

        assertEquals(0, volume.endRing()?.getOrNull())
        assertEquals(0, level())
    }

    @Test
    fun `an escalation after a raise from zero still ends back at zero`() = runTest {
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        volume.ensureAudibleIfZero()

        val rise = launch { volume.riseToMax(30_000) }
        runCurrent()
        assertEquals(8, level())
        rise.cancel()

        assertEquals(0, volume.endRing()?.getOrNull())
        assertEquals(0, level())
    }

    @Test
    fun `without an escalation the end of the ring changes nothing`() {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        volume.applyConfigured(80)

        assertEquals(null, volume.endRing())
        assertEquals(12, level())
    }
}
