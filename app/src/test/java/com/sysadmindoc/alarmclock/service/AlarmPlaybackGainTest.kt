package com.sysadmindoc.alarmclock.service

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmPlaybackGainTest {

    @Test
    fun `a phone call leaves an eighth of the level, and hanging up brings it back`() {
        assertEquals(0.125f, alarmPlaybackGain(true, false, 35, 1f), 0.0001f)
        assertEquals(1f, alarmPlaybackGain(false, false, 35, 1f), 0.0001f)
        // Halfway through a fade-in, and with a challenge being worked on.
        assertEquals(0.0625f, alarmPlaybackGain(true, false, 35, 0.5f), 0.0001f)
        assertEquals(0.04375f, alarmPlaybackGain(true, true, 35, 1f), 0.0001f)
    }

    @Test
    fun `challenge ducking scales the current fade ramp`() {
        assertEquals(0.175f, alarmPlaybackGain(false, true, 35, 0.5f), 0.0001f)
        assertEquals(0.5f, alarmPlaybackGain(false, false, 35, 0.5f), 0.0001f)
    }

    @Test
    fun `challenge percent is bounded`() {
        assertEquals(0f, alarmPlaybackGain(false, true, -10, 1f), 0.0001f)
        assertEquals(0f, alarmPlaybackGain(false, true, 0, 1f), 0.0001f)
        assertEquals(0.8f, alarmPlaybackGain(false, true, 100, 1f), 0.0001f)
    }
}
