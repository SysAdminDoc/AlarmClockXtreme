package com.sysadmindoc.alarmclock.receiver

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LowBatteryFailsafeTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val nowMillis = 1_750_000_000_000L

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        LowBatteryFailsafeNotifier.clearCycle(context)
    }

    @After
    fun tearDown() {
        LowBatteryFailsafeNotifier.clearCycle(context)
    }

    @Test
    fun `policy enforces enabled, unplugged, threshold, lookahead window, and single alert per cycle`() {
        val alarmIn4Hours = nowMillis + 4 * 3_600_000L
        val alarmIn12Hours = nowMillis + 12 * 3_600_000L

        assertFalse(
            LowBatteryFailsafePolicy.shouldWarn(
                enabled = false, isCharging = false, batteryPercent = 12,
                thresholdPercent = 15, windowHours = 8,
                nextAlarmTriggerMillis = alarmIn4Hours, nowMillis = nowMillis,
                alreadyWarnedInDischargeCycle = false
            )
        )
        assertFalse(
            LowBatteryFailsafePolicy.shouldWarn(
                enabled = true, isCharging = true, batteryPercent = 12,
                thresholdPercent = 15, windowHours = 8,
                nextAlarmTriggerMillis = alarmIn4Hours, nowMillis = nowMillis,
                alreadyWarnedInDischargeCycle = false
            )
        )
        assertFalse(
            LowBatteryFailsafePolicy.shouldWarn(
                enabled = true, isCharging = false, batteryPercent = 16,
                thresholdPercent = 15, windowHours = 8,
                nextAlarmTriggerMillis = alarmIn4Hours, nowMillis = nowMillis,
                alreadyWarnedInDischargeCycle = false
            )
        )
        assertFalse(
            LowBatteryFailsafePolicy.shouldWarn(
                enabled = true, isCharging = false, batteryPercent = 10,
                thresholdPercent = 15, windowHours = 8,
                nextAlarmTriggerMillis = alarmIn12Hours, nowMillis = nowMillis,
                alreadyWarnedInDischargeCycle = false
            )
        )
        assertTrue(
            LowBatteryFailsafePolicy.shouldWarn(
                enabled = true, isCharging = false, batteryPercent = 15,
                thresholdPercent = 15, windowHours = 8,
                nextAlarmTriggerMillis = alarmIn4Hours, nowMillis = nowMillis,
                alreadyWarnedInDischargeCycle = false
            )
        )
        assertFalse(
            LowBatteryFailsafePolicy.shouldWarn(
                enabled = true, isCharging = false, batteryPercent = 10,
                thresholdPercent = 15, windowHours = 8,
                nextAlarmTriggerMillis = alarmIn4Hours, nowMillis = nowMillis,
                alreadyWarnedInDischargeCycle = true
            )
        )
    }

    @Test
    fun `evaluator posts once per discharge cycle and resets when charging resumes`() {
        val nm = shadowOf(context.getSystemService(NotificationManager::class.java))
        val settings = AppSettings(
            lowBatteryFailsafeEnabled = true,
            lowBatteryFailsafeThresholdPercent = 15,
            lowBatteryFailsafeWindowHours = 8
        )
        val alarmIn3Hours = nowMillis + 3 * 3_600_000L

        assertTrue(
            LowBatteryFailsafeEvaluator.evaluate(
                context = context,
                settings = settings,
                nextAlarmTriggerMillis = alarmIn3Hours,
                batterySnapshot = BatterySnapshot(percent = 14, isCharging = false),
                nowMillis = nowMillis
            )
        )
        assertNotNull(nm.getNotification(LowBatteryFailsafeNotifier.NOTIFICATION_ID))
        assertTrue(LowBatteryFailsafeNotifier.wasWarnedInCycle(context))

        // Second drop during the same discharge cycle does not spam.
        assertFalse(
            LowBatteryFailsafeEvaluator.evaluate(
                context = context,
                settings = settings,
                nextAlarmTriggerMillis = alarmIn3Hours,
                batterySnapshot = BatterySnapshot(percent = 10, isCharging = false),
                nowMillis = nowMillis + 60_000L
            )
        )

        // Plugging in resets the discharge cycle and dismisses the notification.
        assertFalse(
            LowBatteryFailsafeEvaluator.evaluate(
                context = context,
                settings = settings,
                nextAlarmTriggerMillis = alarmIn3Hours,
                batterySnapshot = BatterySnapshot(percent = 11, isCharging = true),
                nowMillis = nowMillis + 120_000L
            )
        )
        assertFalse(LowBatteryFailsafeNotifier.wasWarnedInCycle(context))
        assertNull(nm.getNotification(LowBatteryFailsafeNotifier.NOTIFICATION_ID))

        // Unplugging again while still low can warn once in the new cycle.
        assertTrue(
            LowBatteryFailsafeEvaluator.evaluate(
                context = context,
                settings = settings,
                nextAlarmTriggerMillis = alarmIn3Hours,
                batterySnapshot = BatterySnapshot(percent = 11, isCharging = false),
                nowMillis = nowMillis + 180_000L
            )
        )
    }

    @Test
    fun `reads battery snapshot accurately from sticky battery intent`() {
        val intent = Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, 12)
            .putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
            .putExtra(BatteryManager.EXTRA_PLUGGED, 0)

        val snapshot = LowBatteryFailsafePolicy.readBatterySnapshot(intent)
        assertNotNull(snapshot)
        assertEquals(12, snapshot!!.percent)
        assertFalse(snapshot.isCharging)
    }
}
