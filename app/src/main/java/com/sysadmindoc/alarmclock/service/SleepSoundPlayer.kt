package com.sysadmindoc.alarmclock.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import com.sysadmindoc.alarmclock.domain.NoiseSynth
import com.sysadmindoc.alarmclock.domain.SleepNoisePreset
import kotlinx.coroutines.*
import kotlin.math.max

/**
 * F10: Sleep sound player with configurable auto-fade.
 * Renders continuous procedural noise and fades out over [fadeMinutes].
 */
class SleepSoundPlayer(
    private val trackFactory: (bufferBytes: Int) -> AudioTrack = ::createDefaultTrack
) {

    @Volatile
    private var audioTrack: AudioTrack? = null
    private var playbackJob: Job? = null
    private var fadeJob: Job? = null
    @Volatile
    private var playbackGeneration: Long = 0L
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    fun play(
        preset: SleepNoisePreset,
        fadeOutMinutes: Int,
        fadeDurationSeconds: Int = 60,
        onAutoStopped: (() -> Unit)? = null
    ): Boolean {
        stop()
        val generation = ++playbackGeneration
        var createdTrack: AudioTrack? = null
        try {
            val minBytes = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).takeIf { it > 0 } ?: (SAMPLE_RATE / 2)
            val bufferSamples = max(minBytes / BYTES_PER_SAMPLE, SAMPLE_RATE / 4)
            val track = trackFactory(bufferSamples * BYTES_PER_SAMPLE)

            createdTrack = track
            audioTrack = track
            track.setVolume(1f)
            track.play()
            playbackJob = scope.launch(Dispatchers.IO) {
                var unexpectedExit = false
                try {
                    unexpectedExit = !renderLoop(track, preset, bufferSamples)
                } finally {
                    // Release strictly after renderLoop exits so track.write()
                    // never races with native AudioTrack.release().
                    runCatching {
                        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            track.pause()
                            track.flush()
                        }
                    }
                    runCatching { track.release() }
                }
                if (unexpectedExit) {
                    withContext(Dispatchers.Main.immediate) {
                        if (playbackGeneration == generation) {
                            stop()
                            onAutoStopped?.invoke()
                        }
                    }
                }
            }
            if (fadeOutMinutes > 0) {
                scheduleFade(fadeOutMinutes, fadeDurationSeconds.coerceIn(5, 600), onAutoStopped)
            }
            return true
        } catch (error: Exception) {
            Log.w(TAG, "Failed to start sleep sound", error)
            if (playbackJob == null) {
                createdTrack?.let { runCatching { it.release() } }
            }
            stop()
            return false
        }
    }

    fun stop() {
        playbackGeneration++
        fadeJob?.cancel()
        fadeJob = null
        val job = playbackJob
        playbackJob = null
        val track = audioTrack
        audioTrack = null
        // Pause & flush first so any blocking track.write() on Dispatchers.IO
        // returns immediately instead of hanging; renderLoop's finally block
        // owns track.release() once write() exits.
        track?.let {
            runCatching {
                if (it.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    it.pause()
                    it.flush()
                }
            }
        }
        job?.cancel()
        if (job == null && track != null) {
            runCatching { track.release() }
        }
    }

    fun isPlaying() = audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING

    /**
     * Returns true when the loop ended via cancellation, or false when
     * AudioTrack failed mid-playback (e.g. ERROR_DEAD_OBJECT).
     */
    private suspend fun renderLoop(track: AudioTrack, preset: SleepNoisePreset, bufferSamples: Int): Boolean {
        val synth = NoiseSynth(
            preset = preset,
            seed = SystemClock.elapsedRealtimeNanos()
        )
        val buffer = ShortArray(bufferSamples)
        while (currentCoroutineContext().isActive) {
            synth.fill(buffer)
            val written = runCatching {
                track.write(buffer, 0, buffer.size)
            }.getOrElse { error ->
                Log.w(TAG, "Sleep sound render stopped", error)
                return !currentCoroutineContext().isActive
            }
            if (written < 0) return !currentCoroutineContext().isActive
        }
        return true
    }

    private fun scheduleFade(
        totalMinutes: Int,
        fadeDurationSeconds: Int,
        onAutoStopped: (() -> Unit)?
    ) {
        fadeJob = scope.launch {
            val totalMs = totalMinutes * 60 * 1000L
            val fadeMs = fadeDurationSeconds * 1000L
            val holdMs = totalMs - fadeMs
            if (holdMs > 0) delay(holdMs)

            val steps = 60
            val stepDelayMs = fadeMs / steps
            for (i in steps downTo 0) {
                val vol = i.toFloat() / steps
                audioTrack?.setVolume(vol)
                delay(stepDelayMs)
            }
            stop()
            onAutoStopped?.invoke()
        }
    }

    fun release() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val TAG = "SleepSoundPlayer"
        private const val SAMPLE_RATE = NoiseSynth.DEFAULT_SAMPLE_RATE
        private const val BYTES_PER_SAMPLE = 2

        private fun createDefaultTrack(bufferBytes: Int): AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }
}
