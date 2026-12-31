package com.sysadmindoc.alarmclock.ui.worldclock

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.time.ZoneId

/** The cities on the World Clock screen, as time zone ids. The widget shows the same list. */
internal object SavedCities {
    private const val KEY = "zones"

    private val DEFAULT_ZONES = listOf(
        "America/New_York",
        "America/Los_Angeles",
        "Europe/London",
        "Asia/Tokyo"
    )

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("world_clock_prefs", Context.MODE_PRIVATE)

    /** The starter cities only show until the list is first changed, so an emptied list stays empty. */
    fun read(context: Context): List<String> {
        val stored = prefs(context).getString(KEY, null) ?: return DEFAULT_ZONES
        // A zone this phone doesn't know can't be shown, and ZoneId.of() would throw on it.
        val available = ZoneId.getAvailableZoneIds()
        return stored.split('|').filter { it in available }
    }

    fun write(context: Context, zoneIds: List<String>) {
        prefs(context).edit().putString(KEY, zoneIds.joinToString("|")).apply()
    }

    fun watch(context: Context): Flow<List<String>> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY) trySend(read(context))
        }
        prefs(context).registerOnSharedPreferenceChangeListener(listener)
        trySend(read(context))
        awaitClose { prefs(context).unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun cityName(zoneId: String): String = zoneId.substringAfterLast("/").replace("_", " ")
}
