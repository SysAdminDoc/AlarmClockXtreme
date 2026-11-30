package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #67: an opt-in lock that puts a turned-down alarm stream back while the
 * alarm rings, without ever getting ahead of the fade or the escalation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmVolumeLockTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audioManager = context.getSystemService(AudioManager::class.java)

    @Before
    fun setUp() {
        shadowOf(audioManager).setStreamMaxVolume(15)
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 8, 0)
    }

    private fun level() = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)

    private fun userSets(level: Int) =
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, level, 0)

    private fun TestScope.nextCheck() = advanceTimeBy(AlarmVolumeLock.CHECK_INTERVAL_MILLIS + 1)

    @Test
    fun `turned down while ringing, the stream goes back to the alarm's own volume`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        volume.applyConfigured(60)
        val lock = launch { AlarmVolumeLock.hold(volume, paused = { false }) }
        runCurrent()

        userSets(2)
        nextCheck()

        assertEquals(9, level())
        lock.cancel()
    }

    @Test
    fun `it never raises the stream above where the alarm should be`() = runTest {
        // No alarm volume of its own: the target is where the stream was.
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        val lock = launch { AlarmVolumeLock.hold(volume, paused = { false }) }
        runCurrent()

        userSets(12)
        nextCheck()
        assertEquals("turning it up is the user's call", 12, level())

        userSets(3)
        nextCheck()
        assertEquals("back to the ring's level, not to maximum", 8, level())
        lock.cancel()
    }

    @Test
    fun `during the escalation it follows the rise instead of jumping to the top`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        val lock = launch { AlarmVolumeLock.hold(volume, paused = { false }) }
        val rise = launch { volume.riseToMax(30_000) }
        runCurrent()
        assertEquals(9, level())

        userSets(2)
        nextCheck()

        assertEquals(9, level())
        rise.cancel()
        lock.cancel()
    }

    @Test
    fun `it holds off while a challenge has the sound ducked`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        var ducked = true
        val lock = launch { AlarmVolumeLock.hold(volume, paused = { ducked }) }
        runCurrent()

        userSets(2)
        nextCheck()
        assertEquals(2, level())

        ducked = false
        nextCheck()
        assertEquals(8, level())
        lock.cancel()
    }

    @Test
    fun `once the ring ends it lets the stream go`() = runTest {
        val volume = AlarmStreamVolume(audioManager)
        volume.beginRing()
        val lock = launch { AlarmVolumeLock.hold(volume, paused = { false }) }
        runCurrent()

        volume.endRing()
        userSets(2)
        nextCheck()

        assertEquals(2, level())
        lock.cancel()
    }
}
