package com.sysadmindoc.alarmclock.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Arms a ring that belongs to no saved alarm's own schedule: the wake check's
 * second ring and the test alarms.
 *
 * Only an alarm-clock alarm is kept to the minute everywhere. HyperOS and
 * ColorOS move the other exact kind by a few minutes to save battery.
 */
internal object RingArm {
    /** Returns false when Android took neither kind. */
    fun set(context: Context, atMillis: Long, ring: PendingIntent): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (exactAllowed) {
            try {
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(atMillis, openApp(context)), ring)
                return true
            } catch (e: Exception) {
                // The permission can go between the check and the call.
                Log.w(TAG, "No alarm-clock alarm, so the ring may be late", e)
            }
        }
        return try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, ring)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not arm a ring for $atMillis", e)
            false
        }
    }

    /** Where a tap on the phone's next-alarm display goes. */
    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        SHOW_REQUEST_CODE,
        context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setClassName(context.packageName, "com.sysadmindoc.alarmclock.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private const val TAG = "RingArm"
    private const val SHOW_REQUEST_CODE = 1_920
}
