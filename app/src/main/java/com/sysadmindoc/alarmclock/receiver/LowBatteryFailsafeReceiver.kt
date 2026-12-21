package com.sysadmindoc.alarmclock.receiver

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.service.AlarmNotificationSemantics
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class BatterySnapshot(
    val percent: Int,
    val isCharging: Boolean
)

object LowBatteryFailsafePolicy {
    const val DEFAULT_THRESHOLD_PERCENT = 15
    const val DEFAULT_WINDOW_HOURS = 8
    val THRESHOLD_CHOICES = listOf(10, 15, 20)
    val WINDOW_HOUR_CHOICES = listOf(4, 6, 8, 10, 12)

    fun readBatterySnapshot(intent: Intent?): BatterySnapshot? {
        if (intent == null) return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val percent = ((level * 100) / scale).coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isCharging = plugged != 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return BatterySnapshot(percent = percent, isCharging = isCharging)
    }

    /**
     * Returns true when an unplugged device drops to or below [thresholdPercent]
     * while an enabled alarm is due within the next [windowHours] hours, and we
     * have not already warned during this discharge cycle.
     */
    fun shouldWarn(
        enabled: Boolean,
        isCharging: Boolean,
        batteryPercent: Int,
        thresholdPercent: Int,
        windowHours: Int,
        nextAlarmTriggerMillis: Long?,
        nowMillis: Long,
        alreadyWarnedInDischargeCycle: Boolean
    ): Boolean {
        if (!enabled || isCharging || alreadyWarnedInDischargeCycle) return false
        val clampedThreshold = thresholdPercent.coerceIn(5, 50)
        if (batteryPercent !in 1..clampedThreshold) return false
        val trigger = nextAlarmTriggerMillis ?: return false
        val deltaMillis = trigger - nowMillis
        val windowMillis = windowHours.coerceIn(1, 24) * 3_600_000L
        return deltaMillis in 1L..windowMillis
    }
}

object LowBatteryFailsafeNotifier {
    private const val TAG = "LowBatteryFailsafe"
    private const val PREFS_NAME = "low_battery_failsafe_prefs"
    private const val KEY_WARNED_CYCLE = "warned_in_discharge_cycle"
    const val CHANNEL_ID = "low_battery_failsafe_channel"
    const val NOTIFICATION_ID = 6504

    fun wasWarnedInCycle(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_WARNED_CYCLE, false)

    fun markWarnedInCycle(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WARNED_CYCLE, true)
            .apply()
    }

    fun clearCycle(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WARNED_CYCLE, false)
            .apply()
        cancel(context)
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    fun postWarning(context: Context, batteryPercent: Int): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        createChannel(context)
        val openIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = AlarmNotificationSemantics.styled(
            text = context.getString(R.string.notif_low_battery_failsafe_title),
            urgency = AlarmNotificationSemantics.Urgency.DANGER
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_warning)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notif_low_battery_failsafe_message, batteryPercent))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(context.getString(R.string.notif_low_battery_failsafe_message, batteryPercent))
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Low-battery failsafe notification permission denied", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post low-battery failsafe notification", e)
            false
        }
    }

    private fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_low_battery_failsafe_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_low_battery_failsafe_channel_desc)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }
}

object LowBatteryFailsafeEvaluator {
    fun evaluate(
        context: Context,
        settings: AppSettings,
        nextAlarmTriggerMillis: Long?,
        batterySnapshot: BatterySnapshot?,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val snapshot = batterySnapshot ?: return false
        if (snapshot.isCharging) {
            LowBatteryFailsafeNotifier.clearCycle(context)
            return false
        }
        val shouldWarn = LowBatteryFailsafePolicy.shouldWarn(
            enabled = settings.lowBatteryFailsafeEnabled,
            isCharging = false,
            batteryPercent = snapshot.percent,
            thresholdPercent = settings.lowBatteryFailsafeThresholdPercent,
            windowHours = settings.lowBatteryFailsafeWindowHours,
            nextAlarmTriggerMillis = nextAlarmTriggerMillis,
            nowMillis = nowMillis,
            alreadyWarnedInDischargeCycle = LowBatteryFailsafeNotifier.wasWarnedInCycle(context)
        )
        if (!shouldWarn) return false
        val posted = LowBatteryFailsafeNotifier.postWarning(context, snapshot.percent)
        if (posted) {
            LowBatteryFailsafeNotifier.markWarnedInCycle(context)
        }
        return posted
    }

    fun readCurrentBattery(context: Context): BatterySnapshot? {
        val sticky = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        return LowBatteryFailsafePolicy.readBatterySnapshot(sticky)
    }
}

/**
 * Context-registered receiver listening for ACTION_POWER_CONNECTED (to reset
 * the once-per-discharge-cycle flag and dismiss stale alerts) and
 * ACTION_BATTERY_LOW (for immediate evaluation when Android drops low).
 */
class LowBatteryFailsafeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> {
                LowBatteryFailsafeNotifier.clearCycle(appContext)
            }
            Intent.ACTION_BATTERY_LOW -> {
                val pending = goAsync()
                scope.launch {
                    try {
                        val entryPoint = EntryPointAccessors.fromApplication(
                            appContext,
                            AlarmClockApp.AppEntryPoint::class.java
                        )
                        val settings = entryPoint.preferencesManager().getCurrentSettings()
                        if (!settings.lowBatteryFailsafeEnabled) return@launch
                        val nextAlarm = entryPoint.alarmRepository().getNextAlarm()
                        val snapshot = LowBatteryFailsafeEvaluator.readCurrentBattery(appContext)
                        LowBatteryFailsafeEvaluator.evaluate(
                            context = appContext,
                            settings = settings,
                            nextAlarmTriggerMillis = nextAlarm?.nextTriggerTime,
                            batterySnapshot = snapshot
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Low-battery failsafe evaluation failed", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "LowBatteryFailsafeRx"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
