package com.sysadmindoc.alarmclock.util

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.sysadmindoc.alarmclock.service.AlarmService

/** What Android's own switches let a ringing alarm show. */
object AlarmAlertAccess {
    /** Covers the switch in system settings on every version, and the permission from Android 13 on. */
    fun notificationsOn(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() != false

    /**
     * False when the alarm's own notification category is blocked or turned
     * down. Android opens an alarm's screen only from one at High. A category
     * that doesn't exist yet is created at High.
     */
    fun alarmCategoryOn(context: Context): Boolean {
        val channel = context.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(AlarmService.CHANNEL_ALARM) ?: return true
        return channel.importance >= NotificationManager.IMPORTANCE_HIGH
    }

    /** Null before Android 14, where there's nothing to grant, and when it can't be read. */
    fun canUseFullScreenIntent(context: Context): Boolean? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent()
            }.getOrNull()
        } else {
            null
        }
}
