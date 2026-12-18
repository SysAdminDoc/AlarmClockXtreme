package com.sysadmindoc.alarmclock.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.LiveUpdateCountdown
import com.sysadmindoc.alarmclock.service.PromotedOngoingNotification

internal object HueSunriseNotifications {
    private const val TAG = "HueSunriseNotify"
    private const val CHANNEL_ID = "hue_sunrise_channel"
    private const val NOTIFICATION_BASE_ID = 800_000
    private const val NOTIFICATION_ID_RANGE = 100_000L
    private const val ANDROID_16_API = 36

    fun post(
        context: Context,
        alarmId: Long,
        startWallClockMillis: Long,
        endWallClockMillis: Long,
        nowWallClockMillis: Long = System.currentTimeMillis()
    ) {
        createChannel(context)
        val notification = if (Build.VERSION.SDK_INT >= ANDROID_16_API) {
            buildLiveUpdate(
                context = context,
                alarmId = alarmId,
                startWallClockMillis = startWallClockMillis,
                endWallClockMillis = endWallClockMillis,
                nowWallClockMillis = nowWallClockMillis
            )
        } else {
            buildCompat(context, alarmId, endWallClockMillis)
        }
        try {
            NotificationManagerCompat.from(context).notify(notificationId(alarmId), notification)
        } catch (_: SecurityException) {
            // The light ramp is still useful when notification access is denied.
        } catch (error: Exception) {
            Log.w(TAG, "Failed to post Hue sunrise notification", error)
        }
    }

    /**
     * The notification an expedited sunrise run shows while WorkManager keeps
     * it in a foreground service, which it does on Android 11 and older.
     */
    fun foregroundNotification(context: Context, alarmId: Long, endWallClockMillis: Long): Notification {
        createChannel(context)
        return buildCompat(context, alarmId, endWallClockMillis)
    }

    /**
     * Says why the sunrise couldn't light any lamp, so a dark bedroom at alarm
     * time doesn't go unexplained. Quiet, like the progress one it replaces.
     */
    fun postProblem(context: Context, alarmId: Long, problems: List<SunriseProblem>) {
        val reasons = problems.distinct().ifEmpty { listOf(SunriseProblem.LAMPS_NOT_RESPONDING) }
            .joinToString("\n") { context.getString(it.message) }
        createChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sunrise)
            .setContentTitle(context.getString(R.string.notif_sunrise_problem_title))
            .setContentText(reasons)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reasons))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, alarmId))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId(alarmId), notification)
        } catch (_: SecurityException) {
            // Without notification access the log line is all there is.
        } catch (error: Exception) {
            Log.w(TAG, "Failed to post sunrise problem notification", error)
        }
    }

    internal fun buildCompat(
        context: Context,
        alarmId: Long,
        endWallClockMillis: Long
    ): Notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notif_sunrise)
        .setContentTitle(context.getString(R.string.notif_hue_sunrise_title))
        .setContentText(context.getString(R.string.notif_hue_sunrise_text))
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(true)
        .setWhen(endWallClockMillis)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)
        .setContentIntent(openAppIntent(context, alarmId))
        .build()

    @RequiresApi(ANDROID_16_API)
    private fun buildLiveUpdate(
        context: Context,
        alarmId: Long,
        startWallClockMillis: Long,
        endWallClockMillis: Long,
        nowWallClockMillis: Long
    ): Notification {
        val progress = LiveUpdateCountdown.progress(
            startMillis = startWallClockMillis,
            endMillis = endWallClockMillis,
            nowMillis = nowWallClockMillis
        )
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sunrise)
            .setContentTitle(context.getString(R.string.notif_hue_sunrise_title))
            .setContentText(context.getString(R.string.notif_hue_sunrise_text))
            .setSubText(context.getString(R.string.notif_hue_sunrise_subtext))
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(endWallClockMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(openAppIntent(context, alarmId))
            .setStyle(LiveUpdateCountdown.progressStyle(context, progress, R.drawable.ic_alarm))
        PromotedOngoingNotification.request(builder)
        return builder.build()
    }

    fun cancel(context: Context, alarmId: Long) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId(alarmId))
        }
    }

    private fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_hue_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_hue_channel_description)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
    }

    private fun openAppIntent(context: Context, alarmId: Long): PendingIntent =
        PendingIntent.getActivity(
            context,
            notificationId(alarmId),
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    internal fun notificationId(alarmId: Long): Int =
        NOTIFICATION_BASE_ID + (alarmId % NOTIFICATION_ID_RANGE).toInt()
}
