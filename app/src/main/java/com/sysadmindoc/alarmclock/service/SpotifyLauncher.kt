package com.sysadmindoc.alarmclock.service

import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import kotlinx.coroutines.delay

/**
 * Opens an alarm's Spotify link and makes sure it plays (#53, #82).
 *
 * At ring time on a locked or sleeping phone the service is the only part of
 * the app running, and Android drops an activity start from the background
 * without an error. The full-screen ringing screen comes up a few hundred
 * milliseconds later, so the launch waits for it (up to [SCREEN_WAIT_MS]) and
 * goes out while one of the app's windows is visible.
 *
 * Spotify also ignores the link's autoplay when that playlist is already its
 * paused queue: it opens the playlist and stays paused. A PLAY key sent to
 * Spotify alone after [PLAY_NUDGE_DELAY_MS] resumes it. PLAY rather than
 * PLAY_PAUSE, so a playlist that did start keeps playing.
 *
 * The 8 s watchdog in [AlarmService] still rings the backup tone when none of
 * this gets Spotify going.
 */
internal class SpotifyLauncher(
    private val screenShowing: () -> Boolean,
    private val stillRinging: () -> Boolean,
    private val launch: () -> Unit,
    private val playbackStarted: () -> Boolean,
    private val sendPlayKey: () -> Unit,
) {
    enum class Launch { OVER_RINGING_SCREEN, WITHOUT_RINGING_SCREEN, NOT_LAUNCHED }

    /** Waits for the ringing screen, then opens Spotify unless the ring ended meanwhile. */
    suspend fun awaitScreenThenLaunch(): Launch {
        var waited = 0L
        while (!screenShowing() && waited < SCREEN_WAIT_MS) {
            if (!stillRinging()) return Launch.NOT_LAUNCHED
            delay(SCREEN_POLL_MS)
            waited += SCREEN_POLL_MS
        }
        if (!stillRinging()) return Launch.NOT_LAUNCHED
        val overScreen = screenShowing()
        launch()
        return if (overScreen) Launch.OVER_RINGING_SCREEN else Launch.WITHOUT_RINGING_SCREEN
    }

    /** Sends Spotify a PLAY key when nothing new is playing a moment after the launch. */
    suspend fun nudgeIfSilent(): Boolean {
        delay(PLAY_NUDGE_DELAY_MS)
        if (!stillRinging() || playbackStarted()) return false
        sendPlayKey()
        return true
    }

    companion object {
        const val PACKAGE = "com.spotify.music"
        const val SCREEN_WAIT_MS = 3_000L
        const val SCREEN_POLL_MS = 100L
        const val PLAY_NUDGE_DELAY_MS = 2_500L

        fun viewIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("android.intent.extra.START_PLAYBACK", true)
        }

        /** A PLAY key press for Spotify only, as the down and up broadcasts a headset button sends. */
        fun playKeyIntents(): List<Intent> = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { action ->
            Intent(Intent.ACTION_MEDIA_BUTTON)
                .setPackage(PACKAGE)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
    }
}
