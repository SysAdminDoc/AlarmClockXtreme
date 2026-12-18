package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #53: on a locked or sleeping phone the Spotify launch went out before the
 * ringing screen was up, Android blocked it silently, and only the backup tone
 * rang. #82: a playlist that was already Spotify's paused queue opened and
 * stayed paused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SpotifyLauncherTest {

    private class Ring(
        var screenUpAtMs: Long = Long.MAX_VALUE,
        var ringEndsAtMs: Long = Long.MAX_VALUE,
        var playingAtMs: Long = Long.MAX_VALUE,
    ) {
        var launchedAtMs: Long? = null
        var playKeys = 0

        fun launcher(scope: TestScope) = SpotifyLauncher(
            screenShowing = { scope.currentTime >= screenUpAtMs },
            stillRinging = { scope.currentTime < ringEndsAtMs },
            launch = { launchedAtMs = scope.currentTime },
            playbackStarted = { scope.currentTime >= playingAtMs },
            sendPlayKey = { playKeys++ }
        )
    }

    @Test
    fun `Spotify opens only once the ringing screen is up`() = runTest {
        val ring = Ring(screenUpAtMs = 400)

        val result = ring.launcher(this).awaitScreenThenLaunch()

        assertEquals(SpotifyLauncher.Launch.OVER_RINGING_SCREEN, result)
        assertEquals(400L, ring.launchedAtMs)
    }

    @Test
    fun `with the app already on screen Spotify opens right away`() = runTest {
        val ring = Ring(screenUpAtMs = 0)

        ring.launcher(this).awaitScreenThenLaunch()

        assertEquals(0L, ring.launchedAtMs)
    }

    @Test
    fun `a ringing screen that never shows doesn't hold Spotify back for good`() = runTest {
        val ring = Ring()

        val result = ring.launcher(this).awaitScreenThenLaunch()

        assertEquals(SpotifyLauncher.Launch.WITHOUT_RINGING_SCREEN, result)
        assertEquals(SpotifyLauncher.SCREEN_WAIT_MS, ring.launchedAtMs)
    }

    @Test
    fun `a ring that ends while waiting never opens Spotify`() = runTest {
        val ring = Ring(ringEndsAtMs = 250)

        val result = ring.launcher(this).awaitScreenThenLaunch()

        assertEquals(SpotifyLauncher.Launch.NOT_LAUNCHED, result)
        assertEquals(null, ring.launchedAtMs)
    }

    @Test
    fun `a playlist that opened paused gets a PLAY key`() = runTest {
        val ring = Ring(screenUpAtMs = 0)

        val nudged = ring.launcher(this).nudgeIfSilent()

        assertTrue(nudged)
        assertEquals(1, ring.playKeys)
        assertEquals(SpotifyLauncher.PLAY_NUDGE_DELAY_MS, currentTime)
    }

    @Test
    fun `a playlist that is already playing is left alone`() = runTest {
        val ring = Ring(screenUpAtMs = 0, playingAtMs = 1_000)

        assertFalse(ring.launcher(this).nudgeIfSilent())
        assertEquals(0, ring.playKeys)
    }

    @Test
    fun `no PLAY key after the alarm was snoozed or dismissed`() = runTest {
        val ring = Ring(screenUpAtMs = 0, ringEndsAtMs = 1_000)

        assertFalse(ring.launcher(this).nudgeIfSilent())
        assertEquals(0, ring.playKeys)
    }

    @Test
    fun `the PLAY key goes to Spotify alone and can't pause what's playing`() {
        val intents = SpotifyLauncher.playKeyIntents()

        assertEquals(2, intents.size)
        val events = intents.map {
            assertEquals(Intent.ACTION_MEDIA_BUTTON, it.action)
            assertEquals(SpotifyLauncher.PACKAGE, it.`package`)
            @Suppress("DEPRECATION")
            it.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)!!
        }
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), events.map { it.action })
        assertTrue(events.all { it.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY })
    }

    @Test
    fun `the link opens in Spotify with playback asked for`() {
        val intent = SpotifyLauncher.viewIntent(android.net.Uri.parse("spotify:playlist:abc:play"))

        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(SpotifyLauncher.PACKAGE, intent.`package`)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.getBooleanExtra("android.intent.extra.START_PLAYBACK", false))
    }
}
