package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.ui.timer.TimerAlarmService
import com.sysadmindoc.alarmclock.ui.timer.TimerNotifications
import com.sysadmindoc.alarmclock.ui.timer.TimerStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.time.Duration
import java.util.Collections
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowTextToSpeech
import org.robolectric.util.ReflectionHelpers

/** A ringing alarm or timer says its name, and its sound always comes back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [RingNameSpeakerTest.SpeechEngine::class])
class RingNameSpeakerTest {

    /** A voice that can hang, and that can live on a server. */
    @Implements(TextToSpeech::class)
    class SpeechEngine : ShadowTextToSpeech() {
        @RealObject
        private lateinit var engine: TextToSpeech

        @Implementation
        override fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String?): Int {
            spoken += text.toString()
            audio = ReflectionHelpers.getField<Bundle>(engine, "mParams").getParcelable("audioAttributes")
            volume = params?.getFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME)
            if (!hangs) return super.speak(text, queueMode, params, utteranceId)
            ReflectionHelpers.getField<UtteranceProgressListener>(engine, "mUtteranceProgressListener")
                .onStart(utteranceId)
            return TextToSpeech.SUCCESS
        }

        @Implementation
        override fun getVoice(): Voice? = current

        @Implementation
        override fun getVoices(): Set<Voice> = installed

        @Implementation
        override fun setVoice(voice: Voice): Int {
            current = voice
            return TextToSpeech.SUCCESS
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val main = shadowOf(Looper.getMainLooper())

    /** The tone's level each time it was set. */
    private val tone = mutableListOf<Float>()
    private var name: String? = "Work"
    private lateinit var speaker: RingNameSpeaker

    @Before
    fun setUp() {
        ShadowTextToSpeech.reset()
        spoken.clear()
        audio = null
        volume = null
        hangs = false
        current = null
        installed = emptySet()
        speaker = RingNameSpeaker(context, voiceVolume = { 0.5f }) { tone += speaker.toneGain }
    }

    @After
    fun tearDown() {
        speaker.stop()
        ShadowTextToSpeech.reset()
    }

    private fun engine(): TextToSpeech? = ShadowTextToSpeech.getLastTextToSpeechInstance()

    private fun voiceIsReady(status: Int = TextToSpeech.SUCCESS) =
        shadowOf(engine()!!).onInitListener.onInit(status)

    private fun seconds(count: Long) = main.idleFor(Duration.ofSeconds(count))

    private fun ringUntilItTalks() {
        speaker.start { name }
        seconds(5)
        voiceIsReady()
    }

    @Test
    fun `it says the name on the alarm stream with the tone turned down, once a minute`() {
        speaker.start { name }
        seconds(4)
        assertNull("it talked before the ring had a chance to", engine())
        seconds(1)
        voiceIsReady()

        assertEquals(listOf("Work"), spoken)
        assertEquals(AudioAttributes.USAGE_ALARM, audio?.usage)
        assertEquals(0.5f, volume!!, 0.001f)

        main.idle()
        assertEquals("the tone has to come back", listOf(RingNameSpeaker.TONE_GAIN_WHILE_SPEAKING, 1f), tone)

        name = "Gym"
        seconds(60)
        assertEquals(listOf("Work", "Gym"), spoken)
        assertEquals(1f, tone.last(), 0f)
    }

    @Test
    fun `a voice that won't start leaves the ring alone`() {
        speaker.start { name }
        seconds(5)
        val opened = shadowOf(engine()!!)
        voiceIsReady(TextToSpeech.ERROR)
        seconds(180)

        assertTrue(tone.isEmpty())
        assertTrue(spoken.isEmpty())
        assertTrue(opened.isShutdown)
        assertEquals(1f, speaker.toneGain, 0f)
    }

    @Test
    fun `a voice that hangs gives the tone back and isn't asked again`() {
        hangs = true
        ringUntilItTalks()
        assertEquals(RingNameSpeaker.TONE_GAIN_WHILE_SPEAKING, tone.last(), 0f)

        seconds(20)
        assertEquals(1f, tone.last(), 0f)
        assertEquals(1f, speaker.toneGain, 0f)
        seconds(180)

        assertEquals(listOf("Work"), spoken)
        assertTrue(shadowOf(engine()!!).isShutdown)
    }

    @Test
    fun `with nothing to say no voice is opened, and it can start later`() {
        name = "  "
        speaker.start { name }
        seconds(5)
        assertNull(engine())

        name = "Work"
        seconds(60)
        voiceIsReady()

        assertEquals(listOf("Work"), spoken)
    }

    @Test
    fun `a call or the end of the ring gives the tone back at once`() {
        hangs = true
        ringUntilItTalks()
        speaker.hush()
        assertEquals(1f, tone.last(), 0f)

        speaker.stop()
        val closed = shadowOf(engine()!!)
        assertTrue(closed.isShutdown)
        seconds(180)
        assertEquals(listOf("Work"), spoken)
        assertEquals(1f, speaker.toneGain, 0f)
    }

    @Test
    fun `an online voice gives way to one on the phone, or nothing is said`() {
        current = voice("online", network = true)
        installed = setOf(voice("online", network = true), voice("phone", network = false))
        ringUntilItTalks()
        assertEquals("phone", current?.name)
        assertEquals(listOf("Work"), spoken)
        speaker.stop()

        spoken.clear()
        current = voice("online", network = true)
        installed = setOf(voice("online", network = true))
        ringUntilItTalks()
        assertTrue(spoken.isEmpty())
        assertTrue(shadowOf(engine()!!).isShutdown)
    }

    @Test
    fun `a ringing alarm says its name only when asked to, and not when names are hidden`() {
        assertEquals(listOf("Work"), spokenDuringRing(Alarm(id = 9L, hour = 7, minute = 0, label = "Work", speakLabelWhileRinging = true)))
        spoken.clear()
        assertEquals(emptyList<String>(), spokenDuringRing(Alarm(id = 9L, hour = 7, minute = 0, label = "Work")))
        assertEquals(
            emptyList<String>(),
            spokenDuringRing(
                Alarm(id = 9L, hour = 7, minute = 0, label = "Work", speakLabelWhileRinging = true),
                hidden = true
            )
        )
    }

    private fun spokenDuringRing(alarm: Alarm, hidden: Boolean = false): List<String> {
        ShadowTextToSpeech.reset()
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        every { preferences.shouldHideLabelsOnPublicSurfaces() } returns hidden
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns alarm
        val reasons = Collections.synchronizedList(mutableListOf<String>())
        val incidents = mockk<AlarmIncidentRepository>(relaxed = true)
        every { incidents.recordAsync(any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            reasons += arg<String>(6)
        }
        AlarmService.createNotificationChannels(context)
        // Not created: onCreate asks Hilt for what is handed over here.
        val service = Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = mockk(relaxed = true)
            it.eventRepository = mockk(relaxed = true)
            it.alarmIncidentRepository = incidents
            it.preferencesManager = preferences
            it.webhookService = mockk(relaxed = true)
            it.homeAssistantClient = mockk(relaxed = true)
            it.wearNextAlarmBridge = mockk(relaxed = true)
            it.dismissActionExecutor = mockk(relaxed = true)
            it.weatherRepository = mockk(relaxed = true)
            it.calendarRepository = mockk(relaxed = true)
        }
        service.onStartCommand(
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_START_ALARM)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 9L)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis()),
            0,
            1
        )
        // The alarm loads and starts its sound on real threads. The player itself
        // can be gone again before anyone looks: nothing here can decode a tone.
        fun soundStarted() = "MEDIA3_PLAYER_PREPARING" in reasons
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!soundStarted() && System.nanoTime() < deadline) {
            main.idle()
            Thread.sleep(10)
        }
        assertTrue("the alarm never started its sound: $reasons", soundStarted())
        seconds(6)
        engine()?.let { voiceIsReady() }
        main.idle()
        service.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
        engine()?.let { assertTrue("the voice outlived the ring", shadowOf(it).isShutdown) }
        return spoken.toList()
    }

    @Test
    fun `a finished timer says its name when Settings asks for it`() {
        mockkObject(TimerNotifications)
        val controller = Robolectric.buildService(TimerAlarmService::class.java).create()
        try {
            every { TimerNotifications.speaksNames(any()) } returns false
            every { TimerNotifications.shouldHidePublicLabels(any()) } returns false
            fun fire(id: Int, label: String) = controller.get().onStartCommand(
                Intent(context, TimerAlarmService::class.java)
                    .setAction(TimerAlarmService.ACTION_FIRED)
                    .putExtra(TimerAlarmService.EXTRA_TIMER_ID, id)
                    .putExtra(TimerAlarmService.EXTRA_LABEL, label),
                0,
                id
            )
            fire(1, "Tea")
            seconds(6)
            assertNull("off by default", engine())

            every { TimerNotifications.speaksNames(any()) } returns true
            every { TimerNotifications.shouldHidePublicLabels(any()) } returns true
            seconds(60)
            assertNull("the name is hidden", engine())

            every { TimerNotifications.shouldHidePublicLabels(any()) } returns false
            fire(2, "Rice")
            seconds(60)
            voiceIsReady()
            assertEquals(listOf("Tea, Rice"), spoken)
        } finally {
            controller.destroy()
            unmockkObject(TimerNotifications)
            TimerStore(context).replace(emptyList())
        }
        assertTrue(shadowOf(engine()!!).isShutdown)
        assertFalse(TimerNotifications.speaksNames(context))
    }

    private fun voice(name: String, network: Boolean) =
        Voice(name, Locale.US, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, network, emptySet())

    private companion object {
        val spoken = mutableListOf<String>()
        var audio: AudioAttributes? = null
        var volume: Float? = null
        var hangs = false
        var current: Voice? = null
        var installed: Set<Voice> = emptySet()
    }
}
