package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.remote.CurrentUnits
import com.sysadmindoc.alarmclock.data.remote.CurrentWeather
import com.sysadmindoc.alarmclock.data.remote.DailyWeather
import com.sysadmindoc.alarmclock.data.remote.WeatherCodes
import com.sysadmindoc.alarmclock.data.remote.WeatherResponse
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech

/**
 * #73: the announcement after dismiss promised time, date and weather, and
 * only ever said the time and date. The weather is now fetched for it, with a
 * hard bound so a slow network can't hold the announcement up.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class MorningAnnouncementTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ShadowTextToSpeech.reset()
    }

    @After
    fun tearDown() {
        ShadowTextToSpeech.reset()
    }

    private fun spoken(): String? {
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance() ?: return null
        shadowOf(tts).onInitListener.onInit(TextToSpeech.SUCCESS)
        return shadowOf(tts).lastSpokenText
    }

    @Test
    fun `the weather sentence names the conditions, the temperature and today's range`() {
        val weather = WeatherResponse(
            current = CurrentWeather(
                temperature = 54.4,
                humidity = 70,
                weatherCode = 0,
                windSpeed = 3.0,
                feelsLike = 53.0,
                uvIndex = 1.0
            ),
            hourly = null,
            daily = DailyWeather(
                time = listOf("2026-11-30"),
                maxTemp = listOf(61.2),
                minTemp = listOf(46.7),
                weatherCode = listOf(0),
                precipChance = listOf(0),
                sunrise = null,
                sunset = null,
                uvIndexMax = null
            ),
            currentUnits = CurrentUnits(temperature = "°F")
        )

        val text = AlarmPostDismissController.spokenWeatherText(
            weather = weather,
            nowTemplate = context.getString(R.string.briefing_spoken_weather_now),
            highLowTemplate = context.getString(R.string.briefing_spoken_high_low),
            describeCode = { context.getString(WeatherCodes.describeRes(it)) }
        )

        assertEquals("The weather is Clear sky, 54 degrees. The high today is 61 and the low is 47.", text)
    }

    @Test
    fun `no forecast leaves nothing to say about the weather`() {
        assertEquals(
            "",
            AlarmPostDismissController.spokenWeatherText(
                weather = null,
                nowTemplate = context.getString(R.string.briefing_spoken_weather_now),
                highLowTemplate = context.getString(R.string.briefing_spoken_high_low),
                describeCode = { "" }
            )
        )
    }

    @Test
    fun `the announcement speaks the weather after the time and date`() = runTest {
        MorningAnnouncement.announce(
            context = context,
            timeAndDate = "It is 7:00 AM.",
            weather = { "The weather is Clear sky, 54 degrees." },
            scope = this
        )
        advanceUntilIdle()

        assertEquals("It is 7:00 AM. The weather is Clear sky, 54 degrees.", spoken())
    }

    @Test
    fun `a forecast that never arrives holds the announcement only a few seconds`() = runTest {
        MorningAnnouncement.announce(
            context = context,
            timeAndDate = "It is 7:00 AM.",
            weather = { awaitCancellation() },
            scope = this
        )

        advanceTimeBy(MorningAnnouncement.WEATHER_WAIT_MILLIS - 1)
        assertNull("still waiting on the forecast", ShadowTextToSpeech.getLastTextToSpeechInstance())

        advanceTimeBy(2)
        assertEquals("It is 7:00 AM.", spoken())
    }

    @Test
    fun `with weather switched off it speaks right away`() = runTest {
        MorningAnnouncement.announce(
            context = context,
            timeAndDate = "It is 7:00 AM.",
            weather = null,
            scope = this
        )
        runCurrent()

        assertEquals("It is 7:00 AM.", spoken())
    }
}
