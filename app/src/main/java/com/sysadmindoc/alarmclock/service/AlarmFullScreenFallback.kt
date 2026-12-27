package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.AlarmScheduler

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
 *
 * That notification is on the alarm channel, which is silent because the
 * service plays the ring. With no service, two things make the sound: the
 * screen starts the ring once it opens, which Android allows from a screen
 * that's showing, and until then a second notification plays a tone of its own.
 */
object AlarmFullScreenFallback {
    private const val TAG = "AlarmFullScreenFallback"
    const val CHANNEL_TONE = "alarm_backup_tone_channel"
    const val TONE_NOTIFICATION_ID = 1007
    private const val EXTRA_POSTED_AT = "com.sysadmindoc.alarmclock.extra.FALLBACK_POSTED_AT"

    // Someone who finds the notification later is up already.
    private const val START_RING_WINDOW_MILLIS = 5 * 60_000L

    // The same ten minutes a ring gets by default. The notification with the
    // alarm on it stays.
    private const val TONE_LIMIT_MILLIS = 10 * 60_000L

    /**
     * Posts the fallback for [alarm]. Returns false when notifications are not
     * permitted or the post itself failed, so the caller can record that too.
     */
    fun post(
        context: Context,
        alarm: Alarm,
        scheduledAt: Long,
        fireId: String,
        hideLabel: Boolean,
        wakeConfirmRefireCount: Int = 0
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
                .putExtra(EXTRA_POSTED_AT, System.currentTimeMillis())
                .putExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, wakeConfirmRefireCount)
            val fullScreenPi = PendingIntent.getActivity(
                context,
                alarm.id.toInt() + 30000,
                firingIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            // Android 16 groups a post with no group of its own as it goes up,
            // and a grouped post is silent and opens no screen. One in its own
            // group, with no summary, is only moved three seconds later, after
            // its screen has opened.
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
            // An alarm set to make no sound keeps to that.
            if (alarm.ringtoneUri != "silent" && !AlarmHapticController.usesMutedAlarmAudio(alarm)) {
                postTone(context, alarm.id, fullScreenPi)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Full-screen fallback failed for ${alarm.id}", e)
            false
        }
    }

    /**
     * Starts the ring for a screen this fallback opened. Returns false when the
     * screen came from anywhere else, something already rings, or the start was
     * refused again, in which case the tone keeps going.
     */
    fun startMissingRing(context: Context, intent: Intent?): Boolean {
        val postedAt = intent?.getLongExtra(EXTRA_POSTED_AT, 0L) ?: 0L
        if (intent == null || postedAt == 0L) return false
        // One ring per notification, however often this screen is opened.
        intent.removeExtra(EXTRA_POSTED_AT)
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        if (System.currentTimeMillis() - postedAt !in 0..START_RING_WINDOW_MILLIS) return false
        val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
        if (alarmId == -1L || AlarmService.activeAlarmId != -1L) return false
        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
        val start = AlarmFireDismissContract.startServiceIntent(
            context = context,
            alarmId = alarmId,
            scheduledAt = scheduledAt,
            fireId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
                ?: AlarmFireDismissContract.fireId(alarmId, scheduledAt)
        ).putExtra(
            AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT,
            intent.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, 0)
        )
        return try {
            context.startForegroundService(start)
            true
        } catch (e: Exception) {
            Log.e(TAG, "The ringing screen couldn't start the ring for $alarmId", e)
            false
        }
    }

    /** The ring has its own sound, or the alarm was answered. */
    fun stopTone(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(TONE_NOTIFICATION_ID) }
    }

    /** A repeating tone that needs no service. Tapping it opens [open]. */
    @SuppressLint("MissingPermission") // Android drops the post without it.
    fun postTone(context: Context, alarmId: Long, open: PendingIntent) {
        val notification = NotificationCompat.Builder(context, CHANNEL_TONE)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(context.getString(R.string.notif_alarm_ringing))
            .setContentText(context.getString(R.string.notif_backup_tone_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup("acx_backup_tone_$alarmId")
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(TONE_LIMIT_MILLIS)
            .build()
        // Repeat the tone until someone answers it.
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        NotificationManagerCompat.from(context).notify(TONE_NOTIFICATION_ID, notification)
    }
}
