package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
                listOf(timeAndDate, weatherText).filter { it.isNotBlank() }.joinToString(" ")
            )
        }
    }

    // v1.5.1: the TextToSpeech cleanup used to run in the service scope; when
    // the service was destroyed right after dismiss that coroutine was
    // cancelled before it could call shutdown(), leaking the engine. The hard
    // 30 s safety net runs on its own executor so a backend that never
    // reports completion still gets shut down.
    private fun speak(context: Context, text: String) {
        val ttsRef = AtomicReference<TextToSpeech?>()
        val safetyCancel = AtomicReference<ScheduledFuture<*>?>()
        val safetyExecutor = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "AlarmTtsSafety").apply { isDaemon = true }
        }

        fun shutdownAll() {
            try { safetyCancel.getAndSet(null)?.cancel(false) } catch (_: Exception) {}
            try { ttsRef.getAndSet(null)?.shutdown() } catch (_: Exception) {}
            try { safetyExecutor.shutdownNow() } catch (_: Exception) {}
        }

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
}
