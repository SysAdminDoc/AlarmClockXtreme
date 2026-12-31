package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

/**
 * The announcement played at media volume, so it was silent for anyone who
 * turns media down at night. It belongs with the alarm it follows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [30],
    application = Application::class,
    shadows = [MorningAnnouncementAudioTest.SpeechEngine::class]
)
class MorningAnnouncementAudioTest {

    /** Notes how the engine was set up at the moment it was told to speak. */
    @Implements(TextToSpeech::class)
    class SpeechEngine : ShadowTextToSpeech() {
        @RealObject
        private lateinit var engine: TextToSpeech

        @Implementation
        override fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String?): Int {
            audioWhenSpeaking = ReflectionHelpers.getField<Bundle>(engine, "mParams")
                .getParcelable("audioAttributes")
            languageWhenSpeaking = currentLanguage
            return super.speak(text, queueMode, params, utteranceId)
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))

    @Before
    fun setUp() {
        ShadowTextToSpeech.reset()
        audioWhenSpeaking = null
        languageWhenSpeaking = null
    }

    @After
    fun tearDown() {
        MorningAnnouncement.stop()
        ShadowTextToSpeech.reset()
    }

    @Test
    fun `it speaks on the alarm stream`() = runTest {
        announce()

        assertEquals("It is 7:00 AM.", shadowOf(engine()!!).lastSpokenText)
        assertEquals(AudioAttributes.USAGE_ALARM, audioWhenSpeaking?.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, audioWhenSpeaking?.contentType)
    }

    @Test
    fun `music steps down while it speaks and comes back after`() = runTest {
        announce()

        val request = focusRequest()!!
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, request.focusGain)
        assertEquals(AudioAttributes.USAGE_ALARM, request.audioAttributes.usage)
        assertNull("still speaking", audio.lastAbandonedAudioFocusRequest)

        shadowOf(Looper.getMainLooper()).idle()

        assertSame(request, audio.lastAbandonedAudioFocusRequest)
        assertTrue(shadowOf(engine()!!).isShutdown)
    }

    @Test
    fun `a phone call ends it and a notification sound does not`() = runTest {
        announce()
        val speech = shadowOf(engine()!!)

        focusChanges(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse(speech.isShutdown)

        focusChanges(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertTrue(speech.isShutdown)
    }

    @Test
    fun `it speaks even when the phone refuses to turn music down`() = runTest {
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        announce()

        assertEquals("It is 7:00 AM.", shadowOf(engine()!!).lastSpokenText)
    }

    @Test
    fun `an announcement waiting for its forecast is dropped when an alarm rings`() = runTest {
        MorningAnnouncement.announce(context, "It is 7:00 AM.", weather = { awaitCancellation() }, scope = this)
        runCurrent()

        MorningAnnouncement.stop()
        advanceUntilIdle()

        assertNull(engine())
    }

    @Test
    fun `an announcement whose voice is still loading is dropped when an alarm rings`() = runTest {
        MorningAnnouncement.announce(context, "It is 7:00 AM.", weather = null, scope = this)
        advanceUntilIdle()

        MorningAnnouncement.stop()
        voiceIsReady()

        assertNull(shadowOf(engine()!!).lastSpokenText)
        assertTrue(shadowOf(engine()!!).isShutdown)
    }

    @Test
    fun `the next alarm that rings cuts it off`() = runTest {
        MorningAnnouncement.announce(context, "It is 7:00 AM.", weather = null, scope = this)
        advanceUntilIdle()
        val speech = shadowOf(engine()!!)
        assertFalse(speech.isShutdown)

        val service = ringingService()
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!speech.isShutdown && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertNotNull(AlarmService.activeAlarm.get())
        assertTrue("it talked over the alarm", speech.isShutdown)
        service.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
    }

    @Test
    fun `Japanese text is read by a Japanese voice`() = runTest {
        ShadowTextToSpeech.addLanguageAvailability(Locale.JAPAN)

        announce(shownIn(Locale.JAPAN))

        assertEquals(Locale.JAPAN, languageWhenSpeaking)
    }

    @Test
    fun `English text on a French phone is read by an English voice`() = runTest {
        ShadowTextToSpeech.addLanguageAvailability(Locale.FRANCE)
        ShadowTextToSpeech.addLanguageAvailability(Locale.ENGLISH)

        announce(shownIn(Locale.FRANCE))

        assertEquals(Locale.ENGLISH, languageWhenSpeaking)
    }

    @Test
    fun `a British phone keeps its British voice`() {
        assertEquals(Locale.UK, MorningAnnouncement.language(shownIn(Locale.UK)))
    }

    @Test
    fun `with no voice for the language the engine keeps its own`() = runTest {
        announce(shownIn(Locale.JAPAN))

        assertNull(languageWhenSpeaking)
        assertEquals("It is 7:00 AM.", shadowOf(engine()!!).lastSpokenText)
    }

    @Test
    fun `the day is named in the language of the sentence`() {
        val text = AlarmPostDismissController.morningAnnouncementText(
            template = "It is %1\$s. Today is %2\$s, %3\$s %4\$d.",
            spokenTime = "7:00 AM",
            now = LocalTime.of(7, 0),
            today = LocalDate.of(2026, 12, 23),
            locale = Locale.ENGLISH
        )

        assertEquals("It is 7:00 AM. Today is Wednesday, December 23.", text)
    }

    private fun TestScope.announce(from: Context = context) {
        MorningAnnouncement.announce(from, "It is 7:00 AM.", weather = null, scope = this)
        advanceUntilIdle()
        voiceIsReady()
    }

    private fun engine(): TextToSpeech? = ShadowTextToSpeech.getLastTextToSpeechInstance()

    private fun voiceIsReady() = shadowOf(engine()!!).onInitListener.onInit(TextToSpeech.SUCCESS)

    private fun shownIn(locale: Locale): Context =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(locale) })

    private fun focusRequest(): AudioFocusRequest? = audio.lastAudioFocusRequest?.audioFocusRequest

    private fun focusChanges(change: Int) {
        ReflectionHelpers.callInstanceMethod<AudioManager.OnAudioFocusChangeListener>(
            focusRequest()!!,
            "getOnAudioFocusChangeListener"
        ).onAudioFocusChange(change)
    }

    private fun ringingService(): AlarmService {
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns Alarm(id = 9L, hour = 7, minute = 0)
        AlarmService.createNotificationChannels(context)
        // Not created: onCreate asks Hilt for what is handed over here.
        val service = Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = mockk(relaxed = true)
            it.eventRepository = mockk(relaxed = true)
            it.alarmIncidentRepository = mockk(relaxed = true)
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
        return service
    }

    private companion object {
        var audioWhenSpeaking: AudioAttributes? = null
        var languageWhenSpeaking: Locale? = null
    }
}
