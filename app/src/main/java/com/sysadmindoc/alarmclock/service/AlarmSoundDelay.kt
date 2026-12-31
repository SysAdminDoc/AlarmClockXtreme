package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.provider.Settings
import com.sysadmindoc.alarmclock.data.model.Alarm
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** An alarm that vibrates or flashes first and plays its sound later. */
internal object AlarmSoundDelay {
    const val REASON_DELAYED = "SOUND_DELAYED"

    data class Wait(val alarmId: Long, val soundAt: Long)

    private val _waiting = MutableStateFlow<Wait?>(null)

    /** The ring holding its sound back right now, so its screen can say so. */
    val waiting: StateFlow<Wait?> = _waiting.asStateFlow()

    fun begin(alarmId: Long, soundAt: Long) {
        _waiting.value = Wait(alarmId, soundAt)
    }

    fun end() {
        _waiting.value = null
    }

    fun soundStartsAt(alarmId: Long): Long? = waiting.value?.takeIf { it.alarmId == alarmId }?.soundAt

    /**
     * How much longer the sound has to wait, 0 when it plays now. Counted from
     * [ringStartedAt], so a ring that a restart interrupted doesn't wait all
     * over again. [wakeCheckRing] is the ring after an unanswered wake check:
     * that person slept on, and the quiet start already failed once.
     */
    fun millisLeft(alarm: Alarm, ringStartedAt: Long, nowMillis: Long, wakeCheckRing: Boolean): Long {
        val hasNoSound = alarm.ringtoneUri == "silent" || AlarmHapticController.usesMutedAlarmAudio(alarm)
        if (wakeCheckRing || hasNoSound) return 0L
        val delayMillis = alarm.soundDelaySeconds.coerceIn(0, Alarm.MAX_SOUND_DELAY_SECONDS) * 1000L
        // A clock set back mid-ring must not make the wait longer.
        val waited = (nowMillis - ringStartedAt).coerceAtLeast(0L)
        return (delayMillis - waited).coerceAtLeast(0L)
    }

    /**
     * Returns when the sound is due, or as soon as [onlySignal] ends. Silence
     * with nothing to feel or see is a failed alarm, not a delayed one.
     */
    suspend fun await(waitMillis: Long, onlySignal: Job?) {
        if (onlySignal == null) delay(waitMillis) else withTimeoutOrNull(waitMillis) { onlySignal.join() }
    }

    /**
     * Android drops an app's vibration without a word while the phone's own
     * vibration switch, or its strength for alarms, is off. Neither setting has
     * a public name; a phone without them reads as allowed.
     */
    fun vibrationAllowed(context: Context): Boolean =
        listOf("vibrate_on", "alarm_vibration_intensity").none { name ->
            runCatching { Settings.System.getInt(context.contentResolver, name, 1) }.getOrDefault(1) == 0
        }
}
