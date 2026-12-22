package com.sysadmindoc.alarmclock.service

import androidx.media3.common.Player
import com.sysadmindoc.alarmclock.data.model.Alarm
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class AlarmAudioDirectorTest {

    @Test
    fun `selectSource respects priority order from silent to spotify to https radio to pool to ringtone`() {
        val silent = Alarm(id = 1, ringtoneUri = "silent", spotifyUri = "spotify:track:abc")
        assertEquals(AlarmAudioSource.SilentOrHapticOnly, AlarmAudioDirector.selectSource(silent, spotifyInstalled = true))

        val spotify = Alarm(
            id = 2,
            spotifyUri = "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT",
            internetRadioUrl = "https://stream.example.com/live"
        )
        val spotifyResult = AlarmAudioDirector.selectSource(spotify, spotifyInstalled = true)
        assertTrue(spotifyResult is AlarmAudioSource.Spotify)
        assertEquals("spotify:track:4cOdK2wGLETKBW3PvgPWqT", (spotifyResult as AlarmAudioSource.Spotify).normalizedUri)

        // When Spotify is not installed, falls through to HTTPS internet radio.
        assertEquals(
            AlarmAudioSource.InternetRadio("https://stream.example.com/live"),
            AlarmAudioDirector.selectSource(spotify, spotifyInstalled = false)
        )

        // Cleartext HTTP radio is rejected so playback fails fast to ringtone.
        val httpRadio = Alarm(id = 3, internetRadioUrl = "http://insecure.example.com/stream", ringtoneUri = "content://tone/1")
        assertEquals(
            AlarmAudioSource.Ringtone("content://tone/1", fromPool = false, poolEntries = emptyList()),
            AlarmAudioDirector.selectSource(httpRadio, spotifyInstalled = false)
        )

        val pooled = Alarm(id = 4, ringtonePool = "content://a, content://b", ringtoneUri = "content://fallback")
        val picked = AlarmAudioDirector.selectSource(pooled, spotifyInstalled = false, random = Random(1)) as AlarmAudioSource.Ringtone
        assertTrue(picked.fromPool)
        assertTrue(picked.ringtoneUri in listOf("content://a", "content://b"))

        // Spotify/radio alarms with a ringtone pool preserve a resolved pool track for fallback playback.
        val radioWithPool = Alarm(
            id = 5,
            internetRadioUrl = "https://stream.example.com/live",
            ringtonePool = "content://pool/a,content://pool/b",
            ringtoneUri = ""
        )
        val resolvedFallback = AlarmAudioDirector.resolvePooledFallback(radioWithPool, random = Random(2))
        assertTrue(resolvedFallback.ringtoneUri in listOf("content://pool/a", "content://pool/b"))
        assertEquals("https://stream.example.com/live", resolvedFallback.internetRadioUrl)
    }

    @Test
    fun `pickNextPoolEntry avoids repeating the current track when alternatives exist`() {
        val pool = listOf("content://1", "content://2")
        repeat(20) { idx ->
            val next = AlarmAudioDirector.pickNextPoolEntry(pool, excludeUri = "content://1", random = Random(idx))
            assertEquals("content://2", next)
        }
        assertEquals("content://solo", AlarmAudioDirector.pickNextPoolEntry(listOf("content://solo"), excludeUri = "content://solo"))
    }

    @Test
    fun `planMedia3Tone computes fade gain, ducking, and repeat mode`() {
        val fading = Alarm(id = 1, gradualVolumeSeconds = 30, dismissAtRingtoneEnd = false)
        val fadePlan = AlarmAudioDirector.planMedia3Tone(fading, callMuted = false, challengeDuckingActive = false, challengeDuckPercent = 25)
        assertEquals(30_000L, fadePlan.fadeInMs)
        assertEquals(0f, fadePlan.initialGain, 0.0001f)
        assertEquals(Player.REPEAT_MODE_ONE, fadePlan.repeatMode)

        val instantDucked = Alarm(id = 2, gradualVolumeSeconds = 0, dismissAtRingtoneEnd = true)
        val duckPlan = AlarmAudioDirector.planMedia3Tone(instantDucked, callMuted = false, challengeDuckingActive = true, challengeDuckPercent = 25)
        assertEquals(0.25f, duckPlan.initialGain, 0.0001f)
        assertEquals(Player.REPEAT_MODE_OFF, duckPlan.repeatMode)

        val rotatingPool = Alarm(id = 3, gradualVolumeSeconds = 0, dismissAtRingtoneEnd = false)
        val poolPlan = AlarmAudioDirector.planMedia3Tone(rotatingPool, callMuted = false, challengeDuckingActive = false, challengeDuckPercent = 100, rotatePoolOnEnd = true)
        assertEquals(Player.REPEAT_MODE_OFF, poolPlan.repeatMode)
    }

    @Test
    fun `media3 stall watchdog escalates after timeout unless playback becomes ready`() = runTest {
        var stalled = false
        var ready = false
        val job = AlarmAudioDirector.launchMedia3StallWatchdog(
            scope = this,
            timeoutMs = 8_000L,
            isPlaybackStarted = { ready },
            isStillCurrent = { true },
            onStall = { stalled = true }
        )

        advanceTimeBy(7_999L)
        runCurrent()
        assertFalse(stalled)

        advanceTimeBy(1L)
        runCurrent()
        assertTrue(stalled)
        assertFalse(job.isActive)

        // When ready arrives before timeout, watchdog never fires.
        var stalledSecond = false
        ready = true
        AlarmAudioDirector.launchMedia3StallWatchdog(
            scope = this,
            timeoutMs = 8_000L,
            isPlaybackStarted = { ready },
            isStillCurrent = { true },
            onStall = { stalledSecond = true }
        )
        advanceTimeBy(10_000L)
        runCurrent()
        assertFalse(stalledSecond)
    }

    @Test
    fun `spotify watchdog distinguishes confirmed playback, fallback, and stale fire takeover`() = runTest {
        var confirmed = 0
        var fallback = 0

        AlarmAudioDirector.launchSpotifyWatchdog(
            scope = this,
            timeoutMs = 8_000L,
            evaluate = {
                AlarmAudioDirector.evaluateSpotifyWatchdog(
                    currentFireId = "fire-1",
                    expectedFireId = "fire-1",
                    hasInAppPlayback = false,
                    audioManagerAvailable = true,
                    otherAppStreamsNow = 2,
                    streamsAtLaunch = 1
                )
            },
            onConfirmed = { confirmed++ },
            onFallback = { fallback++ }
        )
        advanceTimeBy(8_000L)
        runCurrent()
        assertEquals(1, confirmed)
        assertEquals(0, fallback)

        AlarmAudioDirector.launchSpotifyWatchdog(
            scope = this,
            timeoutMs = 8_000L,
            evaluate = {
                AlarmAudioDirector.evaluateSpotifyWatchdog(
                    currentFireId = "fire-1",
                    expectedFireId = "fire-1",
                    hasInAppPlayback = false,
                    audioManagerAvailable = true,
                    otherAppStreamsNow = 1,
                    streamsAtLaunch = 1
                )
            },
            onConfirmed = { confirmed++ },
            onFallback = { fallback++ }
        )
        advanceTimeBy(8_000L)
        runCurrent()
        assertEquals(1, confirmed)
        assertEquals(1, fallback)

        // Stale fireId must do nothing.
        assertEquals(
            SpotifyWatchdogOutcome.IGNORE_STALE_OR_ACTIVE,
            AlarmAudioDirector.evaluateSpotifyWatchdog(
                currentFireId = "fire-2",
                expectedFireId = "fire-1",
                hasInAppPlayback = false,
                audioManagerAvailable = true,
                otherAppStreamsNow = 0,
                streamsAtLaunch = 0
            )
        )
    }

    @Test
    fun `planMedia3Fallback forces built-in speaker and strips radio and spotify URLs`() {
        val alarm = Alarm(
            id = 9,
            internetRadioUrl = "https://stream.example.com/live",
            spotifyUri = "spotify:track:xyz",
            volume = 80
        )
        val plan = AlarmAudioDirector.planMedia3Fallback(alarm)
        assertTrue(plan.forceBuiltInSpeaker)
        assertEquals("", plan.fallbackAlarm.internetRadioUrl)
        assertEquals("", plan.fallbackAlarm.spotifyUri)
        assertEquals(80, plan.fallbackAlarm.volume)
    }
}
