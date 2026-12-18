package com.sysadmindoc.alarmclock.service

import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log

/**
 * The ringing alarm's audio focus: transient and duckable, with
 * `USAGE_ALARM` attributes, so a media app left playing at bedtime steps
 * down under the alarm. Focus is a courtesy to other apps, never a condition
 * for ringing: a denial or a throw is reported and playback goes on.
 */
internal class AlarmAudioFocus(private val audioManager: AudioManager) {
    private var request: AudioFocusRequest? = null

    /** The platform's answer, or [AudioManager.AUDIOFOCUS_REQUEST_FAILED] when the request threw. */
    fun request(): Int = try {
        val focusRequest = request ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AlarmAudioRouting.alarmSonificationAttributes())
            .setWillPauseWhenDucked(false)
            // Losing focus changes nothing: the alarm keeps ringing.
            .setOnAudioFocusChangeListener { }
            .build()
            .also { request = it }
        audioManager.requestAudioFocus(focusRequest)
    } catch (e: Exception) {
        Log.w(TAG, "Alarm audio focus request failed; continuing playback", e)
        AudioManager.AUDIOFOCUS_REQUEST_FAILED
    }

    fun abandon() {
        val focusRequest = request ?: return
        request = null
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
    }

    private companion object {
        const val TAG = "AlarmAudioFocus"
    }
}
