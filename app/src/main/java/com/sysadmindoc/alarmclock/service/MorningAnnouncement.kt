package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.sysadmindoc.alarmclock.R
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The spoken time, date and weather after an alarm is dismissed.
 *
 * It runs in its own process-lifetime scope because the alarm service stops
 * itself right after dismiss, which would cancel a forecast still on its way.
 */
internal object MorningAnnouncement {
    /** The longest the announcement waits for a forecast before speaking without one. */
    const val WEATHER_WAIT_MILLIS = 4_000L

    private const val SAFETY_SHUTDOWN_SECONDS = 30L
    private const val UTTERANCE_ID = "morning_announcement"

    private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The announcement still waiting for its forecast. */
    private val waiting = AtomicReference<Job?>()

    /** Ends the announcement being spoken. */
    private val endSpeaking = AtomicReference<(() -> Unit)?>()

    /** Drops the announcement, waiting or speaking, for an alarm that starts ringing. */
    fun stop() {
        waiting.getAndSet(null)?.cancel()
        endSpeaking.getAndSet(null)?.invoke()
    }

    /**
     * The language the announcement is written in: the app's strings, which can
     * differ from the phone's language. A regional form of it, such as British
     * English, stays as the phone has it.
     */
    fun language(context: Context): Locale {
        val written = Locale.forLanguageTag(context.getString(R.string.briefing_spoken_language))
        val shown = context.resources.configuration.locales[0]
        return if (shown.language == written.language) shown else written
    }

    /**
     * Speaks [timeAndDate], followed by whatever [weather] returns within
     * [WEATHER_WAIT_MILLIS]. A null [weather] means weather is switched off or
     * no location is known.
     */
    fun announce(
        context: Context,
        timeAndDate: String,
        weather: (suspend () -> String?)?,
        scope: CoroutineScope = processScope
    ): Job {
        val appContext = context.applicationContext
        val language = language(context)
        return scope.launch {
            // Bounded: a slow or missing network delays the announcement by
            // a few seconds at most, and it then speaks without the weather.
            val weatherText = weather?.let { fetch ->
                withTimeoutOrNull(WEATHER_WAIT_MILLIS) {
                    try {
                        fetch()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
            }.orEmpty()
            speak(
                appContext,
                language,
                listOf(timeAndDate, weatherText).filter { it.isNotBlank() }.joinToString(" ")
            )
        }.also { waiting.set(it) }
    }

    // v1.5.1: the TextToSpeech cleanup used to run in the service scope; when
    // the service was destroyed right after dismiss that coroutine was
    // cancelled before it could call shutdown(), leaking the engine. The hard
    // 30 s safety net runs on its own executor so a backend that never
    // reports completion still gets shut down.
    private fun speak(context: Context, language: Locale, text: String) {
        val ttsRef = AtomicReference<TextToSpeech?>()
        val safetyCancel = AtomicReference<ScheduledFuture<*>?>()
        val safetyExecutor = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "AlarmTtsSafety").apply { isDaemon = true }
        }

        val audioManager = context.getSystemService(AudioManager::class.java)
        val focus = AtomicReference<AudioFocusRequest?>()

        fun shutdownAll() {
            try { focus.getAndSet(null)?.let { audioManager?.abandonAudioFocusRequest(it) } } catch (_: Exception) {}
            try { safetyCancel.getAndSet(null)?.cancel(false) } catch (_: Exception) {}
            try { ttsRef.getAndSet(null)?.shutdown() } catch (_: Exception) {}
            try { safetyExecutor.shutdownNow() } catch (_: Exception) {}
        }

        endSpeaking.getAndSet { shutdownAll() }?.invoke()

        val listener = TextToSpeech.OnInitListener { status ->
            if (status != TextToSpeech.SUCCESS) {
                shutdownAll()
                return@OnInitListener
            }
            val tts = ttsRef.get() ?: return@OnInitListener
            tts.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { shutdownAll() }
                    @Deprecated("legacy", ReplaceWith(""))
                    override fun onError(utteranceId: String?) { shutdownAll() }
                    override fun onError(utteranceId: String?, errorCode: Int) { shutdownAll() }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { shutdownAll() }
                }
            )
            // Speech plays at media volume unless told otherwise, and that is
            // often at zero overnight.
            tts.setAudioAttributes(AlarmAudioRouting.alarmSpeechAttributes())
            if (tts.isLanguageAvailable(language) >= TextToSpeech.LANG_AVAILABLE) tts.setLanguage(language)
            focus.set(requestFocus(audioManager) { shutdownAll() })
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
            safetyCancel.set(
                safetyExecutor.schedule({ shutdownAll() }, SAFETY_SHUTDOWN_SECONDS, TimeUnit.SECONDS)
            )
        }
        // v1.5.1: the constructor can throw on stripped-down AOSP or
        // managed-profile devices with no engine installed. The alarm is
        // already dismissed and the announcement is best effort.
        try {
            ttsRef.set(TextToSpeech(context, listener))
        } catch (_: Exception) {
            shutdownAll()
        }
    }

    /** Music steps down while it speaks. A phone call ends it; a refusal changes nothing. */
    private fun requestFocus(audioManager: AudioManager?, onLost: () -> Unit): AudioFocusRequest? = try {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AlarmAudioRouting.alarmSpeechAttributes())
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onLost()
            }
            .build()
            .also { audioManager?.requestAudioFocus(it) }
    } catch (e: Exception) {
        Log.w("MorningAnnouncement", "Audio focus request failed; speaking anyway", e)
        null
    }
}
