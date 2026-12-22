package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm

/**
 * Last resort when a background component cannot start the alarm service.
 *
 * On API 31+ a foreground-service start from the background is refused unless
 * the app holds a battery-optimisation exemption, and on background-restricted
 * OEMs it is refused outright. Both of the safety nets that exist for a
 * silently missed alarm (the fire watchdog and the wake-confirmation re-fire)
 * used to swallow that failure and do nothing visible. A high-importance
 * full-screen-intent notification still gets through, so the alarm surfaces
 * over the lock screen and one tap opens the firing screen.
 */
object AlarmFullScreenFallback {
    private const val TAG = "AlarmFullScreenFallback"

    /**
     * Posts the fallback for [alarm]. Returns false when notifications are not
     * permitted or the post itself failed, so the caller can record that too.
     */
    fun post(
        context: Context,
        alarm: Alarm,
        scheduledAt: Long,
        fireId: String,
        hideLabel: Boolean
    ): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false

        return try {
            val firingIntent = AlarmFireDismissContract.firingActivityIntent(
                context, alarm.id, scheduledAt, fireId
            )
            val fullScreenPi = PendingIntent.getActivity(
                context,
                alarm.id.toInt() + 30000,
                firingIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            // Explicit unique group + GROUP_ALERT_ALL keeps this plain notify()
            // post out of Android 16's silent auto-group (GroupHelper only
            // auto-groups ungrouped posts), so SystemUI still allows its FSI.
            val builder = NotificationCompat.Builder(context, AlarmService.CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle(
                    AlarmNotificationSemantics.styled(
                        text = context.getString(R.string.notif_alarm_title),
                        urgency = AlarmNotificationSemantics.Urgency.DANGER
                    )
                )
                .setContentText(alarm.label.ifBlank { context.getString(R.string.notif_alarm_title) })
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setGroup("acx_fsi_fallback_${alarm.id}")
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
                .setFullScreenIntent(fullScreenPi, true)
                .setContentIntent(fullScreenPi)
                .setAutoCancel(true)
                .setOngoing(false)
            // Honor the hide-labels-on-public-surfaces setting like every
            // other alarm/timer notification: keep the label private and
            // publish a generic lockscreen version.
            if (hideLabel) {
                val publicVersion = NotificationCompat.Builder(context, AlarmService.CHANNEL_ALARM)
                    .setSmallIcon(R.drawable.ic_alarm)
                    .setContentTitle(
                        AlarmNotificationSemantics.styled(
                            text = context.getString(R.string.notif_alarm_title),
                            urgency = AlarmNotificationSemantics.Urgency.DANGER
                        )
                    )
                    .setContentText(context.getString(R.string.notif_alarm_ringing))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setContentIntent(fullScreenPi)
                    .setAutoCancel(true)
                    .setOngoing(false)
                    .build()
                builder
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(publicVersion)
            } else {
                builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            }
            // Deliberately the live alarm notification id: this fallback stands
            // in for the foreground service that could not start, so it should
            // occupy the same slot rather than sit beside a notification that
            // does not exist.
            NotificationManagerCompat.from(context)
                .notify(AlarmService.NOTIFICATION_ID, builder.build())
            true
        } catch (e: Exception) {
            Log.e(TAG, "Full-screen fallback failed for ${alarm.id}", e)
            false
        }
    }
}
