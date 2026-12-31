package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log

/**
 * Says the ringing alarm's or timer's name over its own sound, a few seconds
 * in and then once a minute.
 *
 * The ring never waits for this. The sound steps down only from the moment a
 * voice reports it started talking, and comes back when it ends, fails or runs
 * past [MAX_SPEECH_MILLIS]. An engine that misbehaves is given up on for the
 * rest of the ring.
 *
 * [onToneChange] runs whenever [toneGain] changed.
 */
internal class RingNameSpeaker(
    private val context: Context,
    private val voiceVolume: () -> Float = { 1f },
    private val onToneChange: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val sayName = Runnable(::speakOrOpen)
    private val overdue = Runnable { giveUp("the voice never finished") }

    private var name: () -> String? = { null }
    private var running = false
    private var engine: TextToSpeech? = null
    private var ready = false

    /** Names one opened engine, so a late callback of a closed one is ignored. */
    private var session = 0

    @Volatile
    private var speaking = false

    /** What the ring keeps of its level right now. */
    val toneGain: Float get() = if (speaking) TONE_GAIN_WHILE_SPEAKING else 1f

    /** [name] is asked each time, so it can go quiet or change mid-ring. Null or blank says nothing. */
    @Synchronized
    fun start(name: () -> String?) {
        this.name = name
        if (running) return
        running = true
        handler.postDelayed(sayName, FIRST_DELAY_MILLIS)
    }

    /** Ends with the ring. The sound is up to the caller from here. */
    @Synchronized
    fun stop() {
        running = false
        speaking = false
        ready = false
        session++
        handler.removeCallbacks(sayName)
        handler.removeCallbacks(overdue)
        val closing = engine
        engine = null
        runCatching { closing?.stop() }
        runCatching { closing?.shutdown() }
    }

    /** Cuts off what is being said, for a phone call. The next minute asks again. */
    @Synchronized
    fun hush() {
        runCatching { engine?.stop() }
        setSpeaking(false)
    }

    @Synchronized
    private fun speakOrOpen() {
        if (!running) return
        handler.postDelayed(sayName, REPEAT_MILLIS)
        val text = textToSay() ?: return
        val open = engine
        if (open != null) {
            if (ready) speak(open, text)
            return
        }
        val mine = ++session
        // The constructor can throw where no engine is installed, and can
        // report a failure before it returns.
        try {
            val opened = TextToSpeech(context.applicationContext) { status -> onEngineReady(mine, status) }
            if (session == mine) engine = opened else runCatching { opened.shutdown() }
        } catch (e: Exception) {
            giveUp("no voice: ${e.javaClass.simpleName}")
        }
    }

    @Synchronized
    private fun onEngineReady(mine: Int, status: Int) {
        if (session != mine) return
        val open = engine
        if (status != TextToSpeech.SUCCESS || open == null) {
            giveUp("the voice didn't start")
            return
        }
        ready = try {
            open.setAudioAttributes(AlarmAudioRouting.alarmSpeechAttributes())
            val language = MorningAnnouncement.language(context)
            if (open.isLanguageAvailable(language) >= TextToSpeech.LANG_AVAILABLE) open.setLanguage(language)
            open.setOnUtteranceProgressListener(progress(mine))
            usesVoiceOnThePhone(open)
        } catch (e: Exception) {
            Log.w(TAG, "The voice couldn't be set up", e)
            false
        }
        if (!ready) {
            giveUp("no voice on this phone")
            return
        }
        textToSay()?.let { speak(open, it) }
    }

    /** False when only a voice that needs the internet is left. */
    private fun usesVoiceOnThePhone(engine: TextToSpeech): Boolean {
        val voice = engine.voice ?: return true
        if (!voice.isNetworkConnectionRequired) return true
        val local = engine.voices.orEmpty()
            .filter {
                !it.isNetworkConnectionRequired && it.locale.language == voice.locale.language &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }
            .maxByOrNull { it.quality } ?: return false
        return engine.setVoice(local) == TextToSpeech.SUCCESS
    }

    private fun speak(engine: TextToSpeech, text: String) {
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, voiceVolume().coerceIn(MIN_VOICE_VOLUME, 1f))
        }
        handler.removeCallbacks(overdue)
        handler.postDelayed(overdue, MAX_SPEECH_MILLIS)
        val result = try {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, UTTERANCE_ID)
        } catch (e: Exception) {
            TextToSpeech.ERROR
        }
        if (result != TextToSpeech.SUCCESS) giveUp("the voice refused to talk")
    }

    private fun progress(mine: Int) = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = onProgress(mine, talking = true)
        override fun onDone(utteranceId: String?) = onProgress(mine, talking = false)
        @Deprecated("legacy", ReplaceWith(""))
        override fun onError(utteranceId: String?) = onProgress(mine, talking = false)
        override fun onError(utteranceId: String?, errorCode: Int) = onProgress(mine, talking = false)
        override fun onStop(utteranceId: String?, interrupted: Boolean) = onProgress(mine, talking = false)
    }

    @Synchronized
    private fun onProgress(mine: Int, talking: Boolean) {
        if (session != mine || !running) return
        if (!talking) handler.removeCallbacks(overdue)
        setSpeaking(talking)
    }

    private fun giveUp(why: String) {
        Log.w(TAG, "The name isn't spoken: $why")
        val wasSpeaking = speaking
        stop()
        if (wasSpeaking) onToneChange()
    }

    private fun setSpeaking(talking: Boolean) {
        if (speaking == talking) return
        speaking = talking
        onToneChange()
    }

    private fun textToSay(): String? = try {
        name()?.trim()?.takeIf { it.isNotEmpty() }
    } catch (e: Exception) {
        null
    }

    internal companion object {
        private const val TAG = "RingNameSpeaker"
        private const val UTTERANCE_ID = "ring_name"

        /** Long enough that the ring is what wakes, not a voice. */
        const val FIRST_DELAY_MILLIS = 5_000L
        const val REPEAT_MILLIS = 60_000L

        /** A name at its longest, read slowly. */
        const val MAX_SPEECH_MILLIS = 20_000L
        const val TONE_GAIN_WHILE_SPEAKING = 0.25f
        private const val MIN_VOICE_VOLUME = 0.2f
    }
}
