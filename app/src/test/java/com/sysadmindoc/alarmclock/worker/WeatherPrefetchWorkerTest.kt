package com.sysadmindoc.alarmclock.worker

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.remote.AirQualityApi
import com.sysadmindoc.alarmclock.data.remote.AirQualityResponse
import com.sysadmindoc.alarmclock.data.remote.CurrentUnits
import com.sysadmindoc.alarmclock.data.remote.CurrentWeather
import com.sysadmindoc.alarmclock.data.remote.WeatherApi
import com.sysadmindoc.alarmclock.data.remote.WeatherResponse
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #73/#75: a forecast saved the evening before is too old for the ringing
 * screen, so the weather is refreshed half an hour ahead of each alarm. It has
 * to work from saved coordinates alone (a manual city, no location permission)
 * and stay off the network when weather is switched off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class WeatherPrefetchWorkerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val api = CountingWeatherApi()
    private val preferences = mockk<PreferencesManager>()
    private var settings = AppSettings()
    private lateinit var repository: WeatherRepository

    private val manualCity = AppSettings(
        useManualLocation = true,
        locationName = "Portland",
        lastKnownLatitude = 45.51,
        lastKnownLongitude = -122.68
    )

    @Before
    fun setUp() {
        context.filesDir.resolve("weather_last_good_v1.json").delete()
        coEvery { preferences.getCurrentSettings() } answers { settings }
        every { preferences.getCachedSettings() } answers { settings }
        repository = WeatherRepository(
            context = context,
            api = api,
            airQualityApi = NoAirQuality,
            moshi = Moshi.Builder().build()
        )
    }

    private fun run(triggerAt: Long = System.currentTimeMillis() + 30 * 60_000L): Result = runBlocking {
        TestListenableWorkerBuilder<WeatherPrefetchWorker>(context)
            .setInputData(
                workDataOf(
                    WeatherPrefetchWorker.KEY_ALARM_ID to 42L,
                    WeatherPrefetchWorker.KEY_TRIGGER_AT to triggerAt
                )
            )
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters
                    ) = WeatherPrefetchWorker(appContext, workerParameters, preferences, repository)
                }
            )
            .build()
            .doWork()
    }

    @Test
    fun `with a manual city and no location permission it saves the morning forecast`() {
        settings = manualCity

        assertEquals(Result.success(), run())

        assertEquals(1, api.calls)
        assertTrue(repository.hasFreshCache(WeatherRepository.queryFor(settings)!!))
    }

    @Test
    fun `with weather switched off it never calls the network`() {
        settings = manualCity.copy(showWeatherOnDashboard = false)

        assertEquals(Result.success(), run())
        assertEquals(0, api.calls)
    }

    @Test
    fun `with no saved location it does nothing`() {
        assertEquals(Result.success(), run())
        assertEquals(0, api.calls)
    }

    @Test
    fun `a forecast fetched minutes ago is left alone`() {
        settings = manualCity
        runBlocking { repository.refreshForAlarm(WeatherRepository.queryFor(settings)!!) }

        assertEquals(Result.success(), run())
        assertEquals(1, api.calls)
    }

    @Test
    fun `offline before the alarm it tries again, and gives up once the alarm is due`() {
        settings = manualCity
        api.failing = true

        assertEquals(Result.retry(), run())
        assertEquals(Result.success(), run(triggerAt = System.currentTimeMillis() - 1_000))
    }

    private class CountingWeatherApi : WeatherApi {
        var calls = 0
        var failing = false

        override suspend fun getForecast(
            latitude: Double,
            longitude: Double,
            current: String,
            hourly: String,
            daily: String,
            tempUnit: String,
            windUnit: String,
            days: Int,
            forecastHours: Int,
            timezone: String
        ): WeatherResponse {
            calls++
            if (failing) throw IOException("offline")
            return WeatherResponse(
                current = CurrentWeather(
                    temperature = 50.0,
                    humidity = 80,
                    weatherCode = 3,
                    windSpeed = 4.0,
                    feelsLike = 48.0,
                    uvIndex = 0.0
                ),
                hourly = null,
                daily = null,
                currentUnits = CurrentUnits(temperature = "°F")
            )
        }
    }

    private object NoAirQuality : AirQualityApi {
        override suspend fun getCurrentAirQuality(
            latitude: Double,
            longitude: Double,
            current: String,
            timezone: String,
            forecastDays: Int
        ): AirQualityResponse = AirQualityResponse(current = null, currentUnits = null)
    }
}
