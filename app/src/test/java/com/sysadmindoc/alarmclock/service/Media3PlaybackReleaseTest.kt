package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Media3PlaybackReleaseTest {

    @Test
    fun `a fade step queued before release never reaches the released player`() {
        val exo = mockk<ExoPlayer>(relaxed = true)
        val playback = Media3AlarmPlaybackPlayer(exo)

        // The fade ramp runs off the main thread, so its step is posted and
        // waits while the main thread is busy.
        val worker = Thread { playback.setVolume(0.5f, 0.5f) }
        worker.start()
        worker.join()

        // The stall watchdog releases, then the fallback releases again.
        playback.stopAndRelease()
        playback.stopAndRelease()
        shadowOf(Looper.getMainLooper()).idle()

        verify(exactly = 1) { exo.release() }
        verify(exactly = 0) { exo.setVolume(any()) }
    }
}
