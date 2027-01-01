package com.sysadmindoc.alarmclock.service

import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import com.sysadmindoc.alarmclock.data.preferences.ChallengeAudioDuckLimits
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

internal interface AlarmPlaybackPlayer {
    fun setVolume(left: Float, right: Float)
    fun durationMs(): Long
    fun seekTo(positionMs: Long)
    fun stopAndRelease()
}

internal fun randomRingtoneStartOffsetMs(durationMs: Long, randomUnit: Double): Long {
    if (durationMs < 30_000L) return 0L
    val latestStart = (durationMs - 15_000L).coerceAtLeast(0L)
    return (latestStart * randomUnit.coerceIn(0.0, 1.0)).toLong()
}

/** How much of its level an alarm keeps during a phone call: enough to wake someone, not to drown the call. */
internal const val PHONE_CALL_GAIN = 1f / 8f

internal fun alarmPlaybackGain(
    onCall: Boolean,
    challengeDuckingActive: Boolean,
    challengeDuckPercent: Int,
    rampGain: Float
): Float {
    val duckGain = if (challengeDuckingActive) {
        challengeDuckPercent.coerceIn(
            ChallengeAudioDuckLimits.MIN_PERCENT,
            ChallengeAudioDuckLimits.MAX_PERCENT
        ) / 100f
    } else 1f
    val callGain = if (onCall) PHONE_CALL_GAIN else 1f
    return rampGain.coerceIn(0f, 1f) * duckGain * callGain
}

/** What went wrong, for the ring log: IO_FILE_NOT_FOUND. Every failure has the same class. */
internal fun PlaybackException.reason(): String = errorCodeName.removePrefix("ERROR_CODE_")

private object PlaybackMainThread {
    private val handler = Handler(Looper.getMainLooper())

    fun run(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            handler.post(block)
        }
    }

    fun runBlocking(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            return
        }

        val result = AtomicReference<Result<Unit>>()
        val latch = CountDownLatch(1)
        handler.post {
            result.set(runCatching(block))
            latch.countDown()
        }
        latch.await()
        result.get().getOrThrow()
    }

    fun <T> callBlocking(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return block()
        }

        val result = AtomicReference<Result<T>>()
        val latch = CountDownLatch(1)
        handler.post {
            result.set(runCatching(block))
            latch.countDown()
        }
        latch.await()
        return result.get().getOrThrow()
    }
}

internal fun <T> callOnPlaybackMainThread(block: () -> T): T {
    return PlaybackMainThread.callBlocking(block)
}

internal class MediaPlayerAlarmPlaybackPlayer(
    private val player: MediaPlayer
) : AlarmPlaybackPlayer {
    override fun setVolume(left: Float, right: Float) {
        player.setVolume(left, right)
    }

    override fun durationMs(): Long = runCatching { player.duration.toLong() }.getOrDefault(0L)

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
    }

    override fun stopAndRelease() {
        try {
            if (player.isPlaying) {
                player.stop()
            }
        } catch (_: Exception) {
            // Some platform players throw when queried after an async error.
        } finally {
            player.release()
        }
    }
}

internal class Media3AlarmPlaybackPlayer(
    private val player: ExoPlayer
) : AlarmPlaybackPlayer {
    // Main thread only. A fade step or seek posted from a worker thread can
    // run after the stall watchdog released the player; each one would hit
    // ExoPlayer's dead playback thread. The watchdog and the fallback can
    // also both release the same player.
    private var released = false

    override fun setVolume(left: Float, right: Float) {
        PlaybackMainThread.run {
            if (!released) player.volume = minOf(left, right).coerceIn(0f, 1f)
        }
    }

    override fun durationMs(): Long = callOnPlaybackMainThread {
        if (released) 0L else player.duration.coerceAtLeast(0L)
    }

    override fun seekTo(positionMs: Long) {
        PlaybackMainThread.run { if (!released) player.seekTo(positionMs.coerceAtLeast(0L)) }
    }

    override fun stopAndRelease() {
        PlaybackMainThread.runBlocking {
            if (released) return@runBlocking
            released = true
            try {
                player.stop()
            } finally {
                player.release()
            }
        }
    }
}
