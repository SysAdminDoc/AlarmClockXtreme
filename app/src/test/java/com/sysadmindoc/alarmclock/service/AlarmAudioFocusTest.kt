package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The alarm asks for transient, duckable focus as an alarm, and a denial or a
 * throw from the platform never stops it ringing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlarmAudioFocusTest {

    @Test
    fun `the request is transient, duckable and marked as an alarm`() {
        val sent = slot<AudioFocusRequest>()
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.requestAudioFocus(capture(sent)) } returns AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, AlarmAudioFocus(audioManager).request())

        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, sent.captured.focusGain)
        assertEquals(AudioAttributes.USAGE_ALARM, sent.captured.audioAttributes.usage)
    }

    @Test
    fun `a denied request is reported, not thrown`() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.requestAudioFocus(any<AudioFocusRequest>()) } returns AudioManager.AUDIOFOCUS_REQUEST_FAILED

        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED, AlarmAudioFocus(audioManager).request())
    }

    @Test
    fun `a request that throws reads as a denial`() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.requestAudioFocus(any<AudioFocusRequest>()) } throws SecurityException("no focus")

        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED, AlarmAudioFocus(audioManager).request())
    }

    @Test
    fun `abandon gives back the same request, once`() {
        val sent = slot<AudioFocusRequest>()
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.requestAudioFocus(capture(sent)) } returns AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        val focus = AlarmAudioFocus(audioManager)

        focus.request()
        focus.abandon()
        focus.abandon()

        verify(exactly = 1) { audioManager.abandonAudioFocusRequest(sent.captured) }
    }
}
