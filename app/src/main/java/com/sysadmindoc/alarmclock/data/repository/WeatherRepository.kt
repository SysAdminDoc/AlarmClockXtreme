package com.sysadmindoc.alarmclock.data.repository

import android.content.Context
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.remote.AirQualityApi
import com.sysadmindoc.alarmclock.data.remote.AirQualityResponse
import com.sysadmindoc.alarmclock.data.remote.WeatherApi
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.remote.WeatherResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@JsonClass(generateAdapter = true)
data class WeatherCacheEnvelope(
    val latitude: Double,
    val longitude: Double,
    val tempUnit: String,
    val windUnit: String,
    val fetchedAtMillis: Long,
    val response: WeatherResponse
)

@Singleton
class WeatherRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: WeatherApi,
    private val airQualityApi: AirQualityApi,
    moshi: Moshi
) {
    @Volatile
    private var lastWeather: CachedWeather? = null

    private val cacheAdapter = moshi.adapter(WeatherCacheEnvelope::class.java).indent("  ")
    private val cacheFile: File
        get() = File(context.filesDir, CACHE_FILE_NAME)

    data class CachedWeather(
        val response: WeatherResponse,
        val fetchedAtMillis: Long,
        val latitude: Double? = null,
        val longitude: Double? = null
    )

    data class WeatherSnapshot(
        val response: WeatherResponse,
        val fetchedAtMillis: Long,
        val isStale: Boolean,
        val refreshError: Throwable? = null
    )

    /** Where and in which units an alarm wants its forecast. See [queryFor]. */
    data class WeatherQuery(
        val latitude: Double,
        val longitude: Double,
        val tempUnit: String,
        val windUnit: String
    )

    // Refreshes run here rather than in the caller's scope: a ringing screen
    // that stops waiting, or a service that stops right after dismiss, must
    // not cancel a fetch that the next reader of the cache is counting on.
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = HashMap<WeatherQuery, Deferred<Result<WeatherSnapshot>>>()

    /**
     * The forecast fetch for [query], shared with anyone already waiting on
     * the same one, so the prefetch, the ringing screen and the spoken
     * announcement never send the same request twice.
     */
    fun refreshShared(query: WeatherQuery): Deferred<Result<WeatherSnapshot>> {
        synchronized(inFlight) {
            inFlight[query]?.takeIf { it.isActive }?.let { return it }
            val refresh = refreshScope.async {
                getWeather(query.latitude, query.longitude, query.tempUnit, query.windUnit)
            }
            inFlight[query] = refresh
            refresh.invokeOnCompletion {
                synchronized(inFlight) {
                    if (inFlight[query] === refresh) inFlight.remove(query)
                }
            }
            return refresh
        }
    }

    /** Runs (or joins) the shared fetch for [query] and waits for its outcome. */
    suspend fun refreshForAlarm(query: WeatherQuery): Result<WeatherSnapshot> =
        refreshShared(query).await()

    /** True when the saved forecast for [query] is younger than [maxAgeMs]. */
    fun hasFreshCache(query: WeatherQuery, maxAgeMs: Long = FRESH_CACHE_MS): Boolean =
        freshCache(query, maxAgeMs) != null

    /**
     * A current forecast for a ringing alarm: the saved one when it is under
     * an hour old, otherwise a network refresh waited on for at most
     * [waitMillis]. Null when neither arrives in time. An old forecast is
     * never passed off as the weather right now.
     */
    suspend fun freshForAlarm(query: WeatherQuery, waitMillis: Long): WeatherResponse? =
        withContext(Dispatchers.IO) {
            freshCache(query, FRESH_CACHE_MS)
                ?: withTimeoutOrNull(waitMillis) { refreshShared(query).await() }
                    ?.getOrNull()
                    // A failed refresh hands back the last forecast as stale.
                    // Fine for a dashboard, wrong for "the weather is ... now".
                    ?.takeIf { !it.isStale }
                    ?.response
        }

    private fun freshCache(query: WeatherQuery, maxAgeMs: Long): WeatherResponse? {
        val cached = readCache(
            latitude = query.latitude,
            longitude = query.longitude,
            tempUnit = query.tempUnit,
            windUnit = query.windUnit,
            maxAgeMs = maxAgeMs
        ) ?: return null
        lastWeather = cached
        return cached.response
    }

    /**
     * Returns a fresh cached forecast, or null. When [latitude]/[longitude] are
     * supplied the cache is only used if it was fetched for that location (within
     * [LOCATION_CACHE_DELTA]); this prevents a recent cache from a previous
     * location from skewing weather-based alarm timing or the firing screen after
     * the user moves or changes their saved location. Callers that genuinely want
     * "any recent weather" can omit the coordinates.
     */
    fun getCachedWeather(latitude: Double? = null, longitude: Double? = null): WeatherResponse? {
        val cached = lastWeather
        if (cached != null &&
            System.currentTimeMillis() - cached.fetchedAtMillis <= FRESH_CACHE_MS &&
            cached.matchesLocation(latitude, longitude)
        ) {
            return cached.response
        }
        val disk = readCache(latitude = latitude, longitude = longitude, maxAgeMs = FRESH_CACHE_MS)
            ?: return null
        lastWeather = disk
        return disk.response
    }

    private fun CachedWeather.matchesLocation(latitude: Double?, longitude: Double?): Boolean {
        if (latitude == null || longitude == null) return true
        val lat = this.latitude ?: return false
        val lng = this.longitude ?: return false
        return abs(lat - latitude) <= LOCATION_CACHE_DELTA && abs(lng - longitude) <= LOCATION_CACHE_DELTA
    }

    suspend fun getWeather(
        latitude: Double,
        longitude: Double,
        tempUnit: String = "fahrenheit",
        windUnit: String = "mph"
    ): Result<WeatherSnapshot> = withContext(Dispatchers.IO) {
        try {
            val response = api.getForecast(latitude, longitude, tempUnit = tempUnit, windUnit = windUnit)
            val fetchedAt = System.currentTimeMillis()
            val cached = CachedWeather(response, fetchedAt, latitude, longitude)
            lastWeather = cached
            writeCache(
                WeatherCacheEnvelope(
                    latitude = latitude,
                    longitude = longitude,
                    tempUnit = tempUnit,
                    windUnit = windUnit,
                    fetchedAtMillis = fetchedAt,
                    response = response
                )
            )
            Result.success(
                WeatherSnapshot(
                    response = response,
                    fetchedAtMillis = fetchedAt,
                    isStale = false
                )
            )
        } catch (e: Exception) {
            val cached = readCache(
                latitude = latitude,
                longitude = longitude,
                tempUnit = tempUnit,
                windUnit = windUnit,
                maxAgeMs = MAX_STALE_CACHE_MS
            )
            if (cached != null) {
                lastWeather = cached
                Result.success(
                    WeatherSnapshot(
                        response = cached.response,
                        fetchedAtMillis = cached.fetchedAtMillis,
                        isStale = true,
                        refreshError = e
                    )
                )
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun getAirQuality(latitude: Double, longitude: Double): Result<AirQualityResponse> {
        return try {
            Result.success(airQualityApi.getCurrentAirQuality(latitude, longitude))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeCache(envelope: WeatherCacheEnvelope) {
        runCatching {
            cacheFile.writeText(cacheAdapter.toJson(envelope))
        }
    }

    private fun readCache(
        latitude: Double? = null,
        longitude: Double? = null,
        tempUnit: String? = null,
        windUnit: String? = null,
        maxAgeMs: Long
    ): CachedWeather? {
        return runCatching {
            if (!cacheFile.exists()) return null
            val envelope = cacheAdapter.fromJson(cacheFile.readText()) ?: return null
            val ageMs = System.currentTimeMillis() - envelope.fetchedAtMillis
            if (ageMs < 0 || ageMs > maxAgeMs) return null
            if (latitude != null && longitude != null) {
                val sameLocation = abs(envelope.latitude - latitude) <= LOCATION_CACHE_DELTA &&
                    abs(envelope.longitude - longitude) <= LOCATION_CACHE_DELTA
                if (!sameLocation) return null
            }
            if (tempUnit != null && envelope.tempUnit != tempUnit) return null
            if (windUnit != null && envelope.windUnit != windUnit) return null
            CachedWeather(envelope.response, envelope.fetchedAtMillis, envelope.latitude, envelope.longitude)
        }.getOrNull()
    }

    companion object {
        /**
         * The forecast an alarm should use, or null when weather is switched
         * off or no location was ever saved. It reads the saved coordinates
         * (a manual city or the last fix the dashboard stored), so it needs no
         * location permission at alarm time. Units match the dashboard's, so
         * both share one cache.
         */
        fun queryFor(settings: AppSettings): WeatherQuery? {
            if (!settings.showWeatherOnDashboard) return null
            if (settings.lastKnownLatitude == 0.0 && settings.lastKnownLongitude == 0.0) return null
            val celsius = settings.temperatureUnit == "celsius"
            return WeatherQuery(
                latitude = settings.lastKnownLatitude,
                longitude = settings.lastKnownLongitude,
                tempUnit = if (celsius) "celsius" else "fahrenheit",
                windUnit = if (celsius) "kmh" else "mph"
            )
        }

        private const val CACHE_FILE_NAME = "weather_last_good_v1.json"
        private const val FRESH_CACHE_MS = 60L * 60 * 1000
        private const val MAX_STALE_CACHE_MS = 72L * 60 * 60 * 1000
        private const val LOCATION_CACHE_DELTA = 0.1
    }
}
