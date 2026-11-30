package com.sysadmindoc.alarmclock.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.remote.AirQualityApi
import com.sysadmindoc.alarmclock.data.remote.AirQualityResponse
import com.sysadmindoc.alarmclock.data.remote.CurrentUnits
import com.sysadmindoc.alarmclock.data.remote.CurrentWeather
import com.sysadmindoc.alarmclock.data.remote.DailyWeather
import com.sysadmindoc.alarmclock.data.remote.HourlyWeather
import com.sysadmindoc.alarmclock.data.remote.WeatherApi
import com.sysadmindoc.alarmclock.data.remote.WeatherResponse
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WeatherRepositoryTest {
    private lateinit var context: Context
    private val moshi = Moshi.Builder().build()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.filesDir.resolve("weather_last_good_v1.json").delete()
    }

    @Test
    fun getWeatherReturnsStaleDiskCacheWhenRefreshFails() = runTest {
        val freshResponse = weatherResponse(temp = 72.4)
        val writer = repository(QueueWeatherApi(listOf(Result.success(freshResponse))))

        val fresh = writer.getWeather(
            latitude = 45.51,
            longitude = -122.68,
            tempUnit = "fahrenheit",
            windUnit = "mph"
        ).getOrThrow()

        assertFalse(fresh.isStale)
        assertEquals(freshResponse, fresh.response)

        val offline = repository(QueueWeatherApi(listOf(Result.failure(IOException("offline")))))
            .getWeather(
                latitude = 45.51,
                longitude = -122.68,
                tempUnit = "fahrenheit",
                windUnit = "mph"
            )
            .getOrThrow()

        assertTrue(offline.isStale)
        assertEquals(freshResponse, offline.response)
        assertTrue(offline.refreshError is IOException)
    }

    @Test
    fun getWeatherDoesNotServeCacheForDifferentLocation() = runTest {
        repository(QueueWeatherApi(listOf(Result.success(weatherResponse(temp = 68.0)))))
            .getWeather(
                latitude = 45.51,
                longitude = -122.68,
                tempUnit = "fahrenheit",
                windUnit = "mph"
            )
            .getOrThrow()

        val result = repository(QueueWeatherApi(listOf(Result.failure(IOException("offline")))))
            .getWeather(
                latitude = 40.71,
                longitude = -74.00,
                tempUnit = "fahrenheit",
                windUnit = "mph"
            )

        assertTrue(result.isFailure)
    }

    // #73/#75: the ringing screen and the announcement only read a cache under
    // an hour old, and nothing refreshed it overnight, so a morning alarm had
    // no weather at all.
    @Test
    fun `an overnight-old forecast is refreshed for the alarm instead of dropped`() = runBlocking<Unit> {
        writeCache(weatherResponse(temp = 41.0), fetchedAt = System.currentTimeMillis() - TEN_HOURS)
        val repo = repository(QueueWeatherApi(listOf(Result.success(weatherResponse(temp = 55.0)))))

        val weather = repo.freshForAlarm(portland, waitMillis = 5_000)

        assertEquals(55.0, weather?.current?.temperature)
        assertEquals(
            "the ringing screen reads the refreshed cache",
            55.0,
            repo.getCachedWeather(portland.latitude, portland.longitude)?.current?.temperature
        )
    }

    @Test
    fun `offline at alarm time, an old forecast is never passed off as now`() = runBlocking<Unit> {
        writeCache(weatherResponse(temp = 41.0), fetchedAt = System.currentTimeMillis() - TEN_HOURS)
        val repo = repository(QueueWeatherApi(listOf(Result.failure(IOException("offline")))))

        assertNull(repo.freshForAlarm(portland, waitMillis = 5_000))
    }

    @Test
    fun `the prefetch, the ringing screen and the announcement share one request`() = runBlocking<Unit> {
        val api = GatedWeatherApi(weatherResponse(temp = 60.0))
        val repo = repository(api)

        val prefetch = repo.refreshShared(portland)
        assertSame(prefetch, repo.refreshShared(portland))
        val ringingScreen = async(Dispatchers.IO) { repo.freshForAlarm(portland, waitMillis = 5_000) }
        delay(200)
        api.release()

        assertEquals(60.0, ringingScreen.await()?.current?.temperature)
        assertTrue(prefetch.await().isSuccess)
        assertEquals(1, api.calls.get())
    }

    @Test
    fun `a ringing screen that stops waiting doesn't cancel the fetch`() = runBlocking<Unit> {
        val api = GatedWeatherApi(weatherResponse(temp = 48.0))
        val repo = repository(api)

        assertNull(repo.freshForAlarm(portland, waitMillis = 100))
        api.release()
        val landed = withTimeoutOrNull(5_000) {
            while (!repo.hasFreshCache(portland)) delay(20)
            true
        }

        assertEquals("the fetch still lands in the cache", true, landed)
        assertEquals(1, api.calls.get())
    }

    @Test
    fun `an alarm's forecast needs weather switched on and a saved location`() {
        assertNull(WeatherRepository.queryFor(AppSettings()))
        assertNull(
            WeatherRepository.queryFor(
                AppSettings(showWeatherOnDashboard = false, lastKnownLatitude = 45.51, lastKnownLongitude = -122.68)
            )
        )
        // A manual city needs no location permission: its coordinates are saved.
        assertEquals(
            WeatherRepository.WeatherQuery(45.51, -122.68, "celsius", "kmh"),
            WeatherRepository.queryFor(
                AppSettings(
                    useManualLocation = true,
                    locationName = "Portland",
                    lastKnownLatitude = 45.51,
                    lastKnownLongitude = -122.68,
                    temperatureUnit = "celsius"
                )
            )
        )
    }

    private fun writeCache(response: WeatherResponse, fetchedAt: Long) {
        val envelope = WeatherCacheEnvelope(
            latitude = portland.latitude,
            longitude = portland.longitude,
            tempUnit = portland.tempUnit,
            windUnit = portland.windUnit,
            fetchedAtMillis = fetchedAt,
            response = response
        )
        context.filesDir.resolve("weather_last_good_v1.json")
            .writeText(moshi.adapter(WeatherCacheEnvelope::class.java).toJson(envelope))
    }

    private class GatedWeatherApi(private val response: WeatherResponse) : WeatherApi {
        val calls = AtomicInteger()
        private val gate = CompletableDeferred<Unit>()

        fun release() {
            gate.complete(Unit)
        }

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
            calls.incrementAndGet()
            gate.await()
            return response
        }
    }

    private val portland = WeatherRepository.WeatherQuery(45.51, -122.68, "fahrenheit", "mph")

    private companion object {
        const val TEN_HOURS = 10L * 60 * 60 * 1000
    }

    private fun repository(api: WeatherApi): WeatherRepository =
        WeatherRepository(
            context = context,
            api = api,
            airQualityApi = FakeAirQualityApi,
            moshi = moshi
        )

    private fun weatherResponse(temp: Double): WeatherResponse = WeatherResponse(
        current = CurrentWeather(
            temperature = temp,
            humidity = 57,
            weatherCode = 1,
            windSpeed = 8.0,
            feelsLike = temp - 1.0,
            uvIndex = 3.0
        ),
        hourly = HourlyWeather(
            time = listOf("2026-07-02T07:00"),
            temperature = listOf(temp),
            weatherCode = listOf(1),
            precipChance = listOf(10)
        ),
        daily = DailyWeather(
            time = listOf("2026-07-02"),
            maxTemp = listOf(temp + 6),
            minTemp = listOf(temp - 7),
            weatherCode = listOf(1),
            precipChance = listOf(10),
            sunrise = listOf("2026-07-02T05:30"),
            sunset = listOf("2026-07-02T20:50"),
            uvIndexMax = listOf(5.0)
        ),
        currentUnits = CurrentUnits(temperature = "°F")
    )

    private class QueueWeatherApi(
        responses: List<Result<WeatherResponse>>
    ) : WeatherApi {
        private val responses = ArrayDeque(responses)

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
        ): WeatherResponse = responses.removeFirst().getOrThrow()
    }

    private object FakeAirQualityApi : AirQualityApi {
        override suspend fun getCurrentAirQuality(
            latitude: Double,
            longitude: Double,
            current: String,
            timezone: String,
            forecastDays: Int
        ): AirQualityResponse = AirQualityResponse(current = null, currentUnits = null)
    }
}
