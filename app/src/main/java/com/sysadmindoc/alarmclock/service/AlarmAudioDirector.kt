package com.sysadmindoc.alarmclock.service

import androidx.media3.common.Player
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.SpotifyUriNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Selected audio path for an alarm fire. */
internal sealed interface AlarmAudioSource {
    data object SilentOrHapticOnly : AlarmAudioSource
    data class Spotify(val normalizedUri: String) : AlarmAudioSource
    data class InternetRadio(val httpsUrl: String) : AlarmAudioSource
    data class Ringtone(
        val ringtoneUri: String,
        val fromPool: Boolean,
        val poolEntries: List<String>
    ) : AlarmAudioSource
}

/** Configuration computed for starting a Media3 ringtone player. */
internal data class Media3TonePlan(
    val repeatMode: Int,
    val fadeInMs: Long,
    val initialGain: Float,
    val initialRampGain: Float,
    val fadeSteps: Int = AlarmAudioDirector.DEFAULT_FADE_STEPS
) {
    val stepDelayMs: Long get() = if (fadeSteps > 0) fadeInMs / fadeSteps else 0L
}

/** Decision produced when the Spotify playback watchdog fires. */
internal enum class SpotifyWatchdogOutcome {
    IGNORE_STALE_OR_ACTIVE,
    CONFIRMED,
    FALLBACK_TO_TONE
}

/** Escalation plan when Media3 fails or stalls before reaching READY. */
internal data class Media3FallbackPlan(
    val forceBuiltInSpeaker: Boolean,
    val fallbackAlarm: Alarm
)

/**
 * Pure audio routing, watchdog, volume-ramp, and escalation decisions extracted
 * from [AlarmService] so they can be exercised directly on the JVM without
 * standing up a Robolectric service.
 */
internal object AlarmAudioDirector {

    const val DEFAULT_FADE_STEPS = 50
    const val PLAYBACK_START_TIMEOUT_MS = 8_000L

    fun parseRingtonePool(rawPool: String): List<String> =
        rawPool.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Picks the next track from [pool], preferring a different entry than
     * [excludeUri] whenever at least two distinct tracks exist.
     */
    fun pickNextPoolEntry(
        pool: List<String>,
        excludeUri: String? = null,
        random: Random = Random.Default
    ): String? {
        if (pool.isEmpty()) return null
        val candidates = if (!excludeUri.isNullOrBlank()) {
            pool.filterNot { it == excludeUri }.ifEmpty { pool }
        } else {
            pool
        }
        return candidates[random.nextInt(candidates.size)]
    }

    /**
     * Resolves a random entry from [Alarm.ringtonePool] onto [Alarm.ringtoneUri]
     * so fallback paths (e.g. Spotify or internet-radio stall/error fallback)
     * still play a track from the user's pool instead of dropping to the system
     * default tone.
     */
    fun resolvePooledFallback(
        alarm: Alarm,
        random: Random = Random.Default
    ): Alarm {
        val pool = parseRingtonePool(alarm.ringtonePool)
        val picked = pickNextPoolEntry(pool, excludeUri = null, random = random)
        return if (picked != null) alarm.copy(ringtoneUri = picked) else alarm
    }

    /**
     * Decides which audio source [alarm] should start with.
     *
     * Priority:
     * 1. Silent or haptic-only alarms skip audio entirely.
     * 2. Valid Spotify URIs when Spotify is installed.
     * 3. HTTPS internet radio streams (cleartext HTTP is rejected so playback
     *    fails fast instead of stalling until the watchdog fires).
     * 4. Ringtone pool entry (random pick) or the alarm's configured ringtoneUri.
     */
    fun selectSource(
        alarm: Alarm,
        spotifyInstalled: Boolean,
        random: Random = Random.Default
    ): AlarmAudioSource {
        if (alarm.ringtoneUri == "silent" || AlarmHapticController.usesMutedAlarmAudio(alarm)) {
            return AlarmAudioSource.SilentOrHapticOnly
        }
        val spotifyUri = SpotifyUriNormalizer.normalize(alarm.spotifyUri).orEmpty()
        if (spotifyUri.isNotBlank() && spotifyInstalled) {
            return AlarmAudioSource.Spotify(spotifyUri)
        }
        val radioUrl = alarm.internetRadioUrl.trim()
        if (radioUrl.startsWith("https://", ignoreCase = true)) {
            return AlarmAudioSource.InternetRadio(radioUrl)
        }
        val pool = parseRingtonePool(alarm.ringtonePool)
        val picked = pickNextPoolEntry(pool, excludeUri = null, random = random)
        return if (picked != null) {
            AlarmAudioSource.Ringtone(ringtoneUri = picked, fromPool = true, poolEntries = pool)
        } else {
            AlarmAudioSource.Ringtone(ringtoneUri = alarm.ringtoneUri, fromPool = false, poolEntries = emptyList())
        }
    }

    fun shouldRaiseStreamFromZero(alarm: Alarm): Boolean =
        !alarm.overrideSystemVolume && alarm.volume > 0

    fun planMedia3Tone(
        alarm: Alarm,
        callMuted: Boolean,
        challengeDuckingActive: Boolean,
        challengeDuckPercent: Int,
        rotatePoolOnEnd: Boolean = false
    ): Media3TonePlan {
        val fadeInMs = alarm.gradualVolumeSeconds.coerceAtLeast(0) * 1000L
        val initialRampGain = if (fadeInMs > 0L) 0f else 1f
        val initialGain = if (fadeInMs > 0L) {
            0f
        } else {
            alarmPlaybackGain(
                callMuted = callMuted,
                challengeDuckingActive = challengeDuckingActive,
                challengeDuckPercent = challengeDuckPercent,
                rampGain = 1f
            )
        }
        val repeatMode = if (alarm.dismissAtRingtoneEnd || rotatePoolOnEnd) {
            Player.REPEAT_MODE_OFF
        } else {
            Player.REPEAT_MODE_ONE
        }
        return Media3TonePlan(
            repeatMode = repeatMode,
            fadeInMs = fadeInMs,
            initialGain = initialGain,
            initialRampGain = initialRampGain
        )
    }

    fun shouldEscalateMedia3Stall(
        playbackStarted: Boolean,
        currentAlarmId: Long,
        expectedAlarmId: Long,
        isCurrentPlayback: Boolean
    ): Boolean = !playbackStarted && currentAlarmId == expectedAlarmId && isCurrentPlayback

    fun evaluateSpotifyWatchdog(
        currentFireId: String,
        expectedFireId: String,
        hasInAppPlayback: Boolean,
        audioManagerAvailable: Boolean,
        otherAppStreamsNow: Int,
        streamsAtLaunch: Int
    ): SpotifyWatchdogOutcome {
        if (currentFireId != expectedFireId || hasInAppPlayback) {
            return SpotifyWatchdogOutcome.IGNORE_STALE_OR_ACTIVE
        }
        return if (audioManagerAvailable && otherAppStreamsNow > streamsAtLaunch) {
            SpotifyWatchdogOutcome.CONFIRMED
        } else {
            SpotifyWatchdogOutcome.FALLBACK_TO_TONE
        }
    }

    fun planMedia3Fallback(alarm: Alarm): Media3FallbackPlan = Media3FallbackPlan(
        forceBuiltInSpeaker = true,
        fallbackAlarm = alarm.copy(
            internetRadioUrl = "",
            spotifyUri = ""
        )
    )

    /**
     * Arms a stall watchdog coroutine on [scope]. Invokes [onStall] only if the
     * player has not reached READY after [timeoutMs] while [isStillCurrent] holds.
     */
    fun launchMedia3StallWatchdog(
        scope: CoroutineScope,
        timeoutMs: Long = PLAYBACK_START_TIMEOUT_MS,
        isPlaybackStarted: () -> Boolean,
        isStillCurrent: () -> Boolean,
        onStall: () -> Unit
    ): Job = scope.launch {
        delay(timeoutMs)
        if (!isPlaybackStarted() && isStillCurrent()) {
            onStall()
        }
    }

    /**
     * Arms a Spotify playback verification watchdog coroutine on [scope].
     */
    fun launchSpotifyWatchdog(
        scope: CoroutineScope,
        timeoutMs: Long = PLAYBACK_START_TIMEOUT_MS,
        evaluate: () -> SpotifyWatchdogOutcome,
        onConfirmed: () -> Unit,
        onFallback: () -> Unit
    ): Job = scope.launch {
        delay(timeoutMs)
        when (evaluate()) {
            SpotifyWatchdogOutcome.IGNORE_STALE_OR_ACTIVE -> Unit
            SpotifyWatchdogOutcome.CONFIRMED -> onConfirmed()
            SpotifyWatchdogOutcome.FALLBACK_TO_TONE -> onFallback()
        }
    }
}
