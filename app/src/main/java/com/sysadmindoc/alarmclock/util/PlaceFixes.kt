package com.sysadmindoc.alarmclock.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.sysadmindoc.alarmclock.domain.PlaceFix
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import javax.inject.Inject

/** Where the phone is right now, from every location source it has. No Play services needed. */
class PlaceFixes @Inject constructor(@ApplicationContext private val context: Context) {

    /** Only a precise fix can tell a street from the next one. */
    fun allowed(): Boolean = LocationHelper.hasFineLocationPermission(context)

    /** Android 10 and later keep the location from an app that isn't open unless it may see it all the time. */
    fun allowedInBackground(): Boolean = allowed() && hasBackgroundPermission(context)

    /**
     * Fixes as they come in, ending once every source has answered or given up.
     * Android turns a check from the background away when it did one a while
     * ago, so each source's last known fix is offered too. Its age is in it.
     */
    @SuppressLint("MissingPermission") // Checked by allowed() on the first line.
    fun fixes(): Flow<PlaceFix> = callbackFlow {
        val manager = context.getSystemService(LocationManager::class.java)
        val sources = if (manager == null || !allowed()) emptyList() else sourcesOf(manager)
        if (sources.isEmpty()) {
            close()
            return@callbackFlow
        }
        val cancel = CancellationSignal()
        var waitingFor = sources.size
        sources.forEach { source ->
            try {
                manager.getLastKnownLocation(source)?.let { trySend(it.toFix()) }
                LocationManagerCompat.getCurrentLocation(manager, source, cancel, inOrder) { location ->
                    location?.let { trySend(it.toFix()) }
                    if (--waitingFor == 0) close()
                }
            } catch (e: Exception) {
                // One missing or refused source leaves the others.
                Log.w(TAG, "No fix from $source", e)
                inOrder.execute { if (--waitingFor == 0) close() }
            }
        }
        awaitClose { cancel.cancel() }
    }

    /** This spot, for saving it, or null when it can't be pinned down. */
    suspend fun here(): PlaceFix? {
        var best: PlaceFix? = null
        withTimeoutOrNull(HERE_TIMEOUT_MILLIS) {
            fixes().firstOrNull { fix ->
                val accuracy = fix.accuracyMeters
                if (accuracy != null && fix.ageMillis in 0L..HERE_MAX_AGE_MILLIS &&
                    accuracy < (best?.accuracyMeters ?: Float.MAX_VALUE)
                ) {
                    best = fix
                }
                (best?.accuracyMeters ?: Float.MAX_VALUE) <= HERE_GOOD_METERS
            }
        }
        return best?.takeIf { (it.accuracyMeters ?: Float.MAX_VALUE) <= HERE_ROUGHEST_METERS }
    }

    private val inOrder: Executor = ContextCompat.getMainExecutor(context)

    private fun sourcesOf(manager: LocationManager): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
    }.filter { source ->
        runCatching {
            LocationManagerCompat.hasProvider(manager, source) && manager.isProviderEnabled(source)
        }.getOrDefault(false)
    }

    private fun Location.toFix() = PlaceFix(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracy.takeIf { hasAccuracy() },
        ageMillis = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000L
    )

    companion object {
        private const val TAG = "PlaceFixes"
        private const val HERE_TIMEOUT_MILLIS = 25_000L
        private const val HERE_MAX_AGE_MILLIS = 60_000L
        private const val HERE_GOOD_METERS = 30f
        private const val HERE_ROUGHEST_METERS = 100f

        fun hasBackgroundPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
    }
}
