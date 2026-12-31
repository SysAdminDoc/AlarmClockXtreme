package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import android.speech.RecognizerIntent
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeGenerator
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeType
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.voicePhraseIntent
import com.sysadmindoc.alarmclock.ui.alarmfiring.locationDismissStatusText
import com.sysadmindoc.alarmclock.ui.alarmlist.historyTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime
import java.util.Locale

/**
 * AM and PM came after the time in Japanese, an unnamed alarm's history was
 * titled "18:30" on a 12-hour phone, distances were in meters in the US, and
 * the voice challenge listened for English in the phone's language.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LocaleClockAndDistanceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val evening = LocalTime.of(18, 5)
    private val unnamed = Alarm(id = 1L, hour = 18, minute = 30)

    @Test
    fun `the marker goes where the language puts it`() {
        val english = AlarmTimeFormatter.split(evening, is24Hour = false, locale = Locale.US)
        assertEquals(AlarmTimeFormatter.SplitTime("6:05", "PM", meridiemFirst = false), english)

        val british = AlarmTimeFormatter.split(evening, is24Hour = false, locale = Locale.UK)
        assertEquals("6:05", british.digits)
        assertEquals("pm", british.meridiem.lowercase(Locale.UK))
        assertFalse(british.meridiemFirst)

        val japanese = AlarmTimeFormatter.split(evening, is24Hour = false, locale = Locale.JAPAN)
        assertEquals(AlarmTimeFormatter.SplitTime("6:05", "午後", meridiemFirst = true), japanese)
    }

    @Test
    fun `a 24-hour clock has no marker`() {
        listOf(Locale.US, Locale.UK, Locale.JAPAN).forEach { locale ->
            val time = AlarmTimeFormatter.split(evening, is24Hour = true, locale = locale)
            assertEquals("18:05", time.digits)
            assertEquals("", time.meridiem)
        }
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun `American history titles and distances`() {
        assertEquals("6:30 PM", unnamed.historyTitle(is24Hour = false))
        assertEquals("18:30", unnamed.historyTitle(is24Hour = true))
        assertEquals("Work", unnamed.copy(label = "Work").historyTitle(is24Hour = false))
        assertEquals(
            "Location confirmed: 820 ft from the saved place. Dismiss is unlocked.",
            locationDismissStatusText(context, outsideFence = true, distanceMeters = 250, remainingMeters = 0)
        )
        assertEquals(
            "Still inside the saved area: 130 ft away. Move about 200 ft farther to unlock dismiss.",
            locationDismissStatusText(context, outsideFence = false, distanceMeters = 40, remainingMeters = 60)
        )
    }

    @Test
    @Config(qualifiers = "en-rGB")
    fun `British history titles and distances`() {
        assertEquals("6:30 pm", unnamed.historyTitle(is24Hour = false).lowercase(Locale.UK))
        assertEquals(
            "Location confirmed: 250 m from the saved place. Dismiss is unlocked.",
            locationDismissStatusText(context, outsideFence = true, distanceMeters = 250, remainingMeters = 0)
        )
    }

    @Test
    @Config(qualifiers = "ja-rJP")
    fun `Japanese history titles and distances`() {
        assertEquals("午後6:30", unnamed.historyTitle(is24Hour = false))
        assertEquals(
            "位置を確認しました。保存した場所から 250 m 離れています。アラームを止められます。",
            locationDismissStatusText(context, outsideFence = true, distanceMeters = 250, remainingMeters = 0)
        )
    }

    @Test
    fun `every saved radius reads as a round number of feet`() {
        assertEquals(
            listOf("160 feet", "330 feet", "490 feet", "820 feet", "1,600 feet", "3,300 feet"),
            listOf(50, 100, 150, 250, 500, 1_000).map { DistanceText.wide(it, Locale.US) }
        )
        assertEquals("3.1 mi", DistanceText.short(5_000, Locale.US))
        assertEquals("5.2 km", DistanceText.short(5_200, Locale.UK))
        assertEquals("1,000 m", DistanceText.short(1_000, Locale.UK))
    }

    @Test
    fun `the phone's own measurement setting wins over its region`() {
        assertFalse(DistanceText.usesFeet(Locale.forLanguageTag("en-US-u-ms-metric")))
        assertTrue(DistanceText.usesFeet(Locale.forLanguageTag("en-GB-u-ms-ussystem")))
    }

    @Test
    @Config(qualifiers = "ja-rJP")
    fun `the recognizer listens for English while the phrases are English`() {
        val phrase = (ChallengeGenerator.generate(ChallengeType.VOICE_PHRASE) as Challenge.VoicePhraseChallenge).phrase

        assertEquals("en-US", voicePhraseIntent(phrase).getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        // A phrase typed by the user is in whatever language they speak.
        assertNull(voicePhraseIntent("起きる時間です").getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
    }
}
