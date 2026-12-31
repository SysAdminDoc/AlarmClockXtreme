package com.sysadmindoc.alarmclock.util

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.domain.PlaceFix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaceFixesTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val manager = app.getSystemService(LocationManager::class.java)
    private val places = PlaceFixes(app)

    @Before
    fun setUp() {
        SystemClock.sleep(Duration.ofHours(1).toMillis())
        LocationManager.GPS_PROVIDER.let { shadowOf(manager).setProviderEnabled(it, true) }
        shadowOf(manager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    @Test
    fun `the last known fix comes with its age and the look ends by itself`() {
        shadowOf(manager).simulateLocation(gps(latitude = 51.5, accuracy = 12f, minutesAgo = 4))
        val fix = fixes().first()
        assertEquals(51.5, fix.latitude, 0.0)
        assertEquals(12f, fix.accuracyMeters)
        assertEquals(4L, Duration.ofMillis(fix.ageMillis).toMinutes())
    }

    @Test
    fun `without permission or a source there is nothing to go on`() {
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        assertEquals(emptyList<PlaceFix>(), fixes())
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals(emptyList<PlaceFix>(), fixes())
    }

    @Test
    fun `the background needs its own permission from Android 10 on`() {
        assertTrue(places.allowed())
        assertFalse(places.allowedInBackground())
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        assertTrue(places.allowedInBackground())
    }

    private fun gps(latitude: Double, accuracy: Float, minutesAgo: Long) = Location(LocationManager.GPS_PROVIDER).apply {
        this.latitude = latitude
        longitude = -0.125
        this.accuracy = accuracy
        time = System.currentTimeMillis() - Duration.ofMinutes(minutesAgo).toMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - Duration.ofMinutes(minutesAgo).toNanos()
    }

    /** Android gives up on a source after half a minute, which the test's clock runs through at once. */
    private fun fixes(): List<PlaceFix> {
        val job = CoroutineScope(Dispatchers.IO).async { places.fixes().toList() }
        val deadline = System.currentTimeMillis() + 10_000L
        while (!job.isCompleted) {
            check(System.currentTimeMillis() < deadline) { "the look never ended" }
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        }
        return runBlocking { job.await() }
    }
}
