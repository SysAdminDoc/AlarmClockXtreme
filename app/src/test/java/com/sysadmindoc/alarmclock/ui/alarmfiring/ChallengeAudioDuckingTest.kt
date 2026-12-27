package com.sysadmindoc.alarmclock.ui.alarmfiring

import com.sysadmindoc.alarmclock.service.alarmPlaybackGain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChallengeAudioDuckingTest {

    @Test
    fun `ducking is active only for an enabled unsolved challenge`() {
        assertTrue(shouldDuckAlarmForChallenge(true, true, false))
        assertFalse(shouldDuckAlarmForChallenge(false, true, false))
        assertFalse(shouldDuckAlarmForChallenge(true, false, false))
        assertFalse(shouldDuckAlarmForChallenge(true, true, true))
    }

    // #78: with a resume time set, the alarm is quiet only while the challenge
    // is being worked on, and rings again once that stops.
    @Test
    fun `with a resume time the alarm is quiet only while someone works on the challenge`() {
        assertTrue(
            shouldDuckAlarmForChallenge(
                enabled = true,
                challengePresent = true,
                challengeSolved = false,
                idleResumeSeconds = 10,
                recentlyInteracted = true
            )
        )
        assertFalse(
            shouldDuckAlarmForChallenge(
                enabled = true,
                challengePresent = true,
                challengeSolved = false,
                idleResumeSeconds = 10,
                recentlyInteracted = false
            )
        )
        // No resume time: quiet for the whole challenge, as before.
        assertTrue(
            shouldDuckAlarmForChallenge(
                enabled = true,
                challengePresent = true,
                challengeSolved = false,
                idleResumeSeconds = 0,
                recentlyInteracted = false
            )
        )
    }

    // #78: "Muted" is a challenge volume of 0, which used to be raised to 10%.
    @Test
    fun `a muted challenge volume plays nothing while the challenge is worked on`() {
        assertEquals(0f, alarmPlaybackGain(false, true, 0, 1f), 0f)
        assertEquals(0.35f, alarmPlaybackGain(false, true, 35, 1f), 0.0001f)
        assertEquals(1f, alarmPlaybackGain(false, false, 0, 1f), 0f)
        assertEquals("a call doesn't make a muted challenge audible", 0f, alarmPlaybackGain(true, true, 0, 1f), 0f)
    }
}
