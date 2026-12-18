package com.sysadmindoc.alarmclock.util

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

/**
 * The pocket guard listens to every cover change, not the 1.5 second hold
 * that cover-to-snooze waits for: taps pause on the first covered reading
 * and come back on the first clear one.
 */
@RunWith(RobolectricTestRunner::class)
class ProximityCoverChangeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun installProximity(): Sensor {
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_PROXIMITY)
        shadowOf(context.getSystemService(Context.SENSOR_SERVICE) as SensorManager).addSensor(sensor)
        return sensor
    }

    private fun reading(sensor: Sensor, cm: Float) =
        SensorEventBuilder.newBuilder().setSensor(sensor).setValues(floatArrayOf(cm)).build()

    @Test
    fun `each change between covered and clear is reported once, straight away`() {
        val sensor = installProximity()
        val changes = mutableListOf<Boolean>()
        var snoozed = 0
        val detector = ProximityCoverDetector(context, onCovered = { snoozed++ }, onCoverChanged = { changes += it })
        detector.start()

        detector.onSensorChanged(reading(sensor, 0f))
        detector.onSensorChanged(reading(sensor, 0f))
        detector.onSensorChanged(reading(sensor, 5f))
        detector.onSensorChanged(reading(sensor, 5f))
        detector.onSensorChanged(reading(sensor, 0f))

        assertEquals(listOf(true, false, true), changes)
        // Brief covers never reach the hold, so the snooze stays out of it.
        assertEquals(0, snoozed)
        detector.stop()
    }

    @Test
    fun `a restarted detector reports the current state again`() {
        val sensor = installProximity()
        val changes = mutableListOf<Boolean>()
        val detector = ProximityCoverDetector(context, onCovered = {}, onCoverChanged = { changes += it })
        detector.start()
        detector.onSensorChanged(reading(sensor, 0f))
        detector.stop()
        detector.start()
        detector.onSensorChanged(reading(sensor, 0f))

        assertEquals(listOf(true, true), changes)
        detector.stop()
    }
}
