package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.LiveUpdateCountdown
import com.sysadmindoc.alarmclock.service.PromotedOngoingNotification
import com.sysadmindoc.alarmclock.service.SnoozeCountdownTiming
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Owns the persistent countdown surface for the currently snoozed alarm. */
class SnoozeCountdownReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SNOOZE_COUNTDOWN_UPDATE =
            "com.sysadmindoc.alarmclock.SNOOZE_COUNTDOWN_UPDATE"
        const val CHANNEL_SNOOZE_COUNTDOWN = "snooze_countdown_channel"
        const val NOTIFICATION_ID = 3003

        private const val REQUEST_CODE = 10001
        private const val ANDROID_16_API = 36
        private const val PREFS_NAME = "snooze_countdown"
        private const val PREF_START_AT = "start_at_millis"
        private const val PREF_END_AT = "end_at_millis"
        private const val PREF_ALARM_ID = "alarm_id"
        private const val PREF_IS_24_HOUR = "is_24_hour"
        private const val EXTRA_START_AT =
            "com.sysadmindoc.alarmclock.extra.SNOOZE_START_AT_MILLIS"
        private const val EXTRA_END_AT =
            "com.sysadmindoc.alarmclock.extra.SNOOZE_END_AT_MILLIS"

        fun schedule(
            context: Context,
            startAtMillis: Long,
            endAtMillis: Long,
            alarmId: Long = 0L,
            is24Hour: Boolean = DateFormat.is24HourFormat(context)
        ) {
            val now = System.currentTimeMillis()
            val end = endAtMillis.coerceAtLeast(now + 1_000L)
            val start = startAtMillis.coerceAtMost(now)
            val appContext = context.applicationContext

            createChannel(appContext)
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(PREF_START_AT, start)
                .putLong(PREF_END_AT, end)
                .putLong(PREF_ALARM_ID, alarmId)
                .putBoolean(PREF_IS_24_HOUR, is24Hour)
                .apply()

            val notificationManager =
                appContext.getSystemService(NotificationManager::class.java)
            notificationManager?.notify(
                NOTIFICATION_ID,
                buildNotification(appContext, start, end, now, is24Hour, alarmId)
            )
            scheduleNextUpdate(appContext, start, end, now)
        }

        /**
         * Takes the countdown down when it belongs to [alarmId]. A countdown
         * posted before the alarm id was stored counts as this alarm's when
         * [snoozedHere] says the alarm had a snooze going.
         */
        fun cancelFor(context: Context, alarmId: Long, snoozedHere: Boolean = false) {
            if (alarmId <= 0L) return
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getLong(PREF_END_AT, 0L) <= 0L) return
            val owner = prefs.getLong(PREF_ALARM_ID, 0L)
            if (owner == alarmId || (owner == 0L && snoozedHere)) cancel(context)
        }

        fun cancel(context: Context) {
            val appContext = context.applicationContext
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
            val alarmManager = appContext.getSystemService(AlarmManager::class.java)
            alarmManager?.cancel(pendingIntent(appContext, 0L, 0L))
            appContext.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
        }

        /** When the snooze on show ends, or 0 when there is none. */
        fun pendingEndAt(context: Context): Long =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(PREF_END_AT, 0L)

        /**
         * Puts the countdown back after a reboot or an app update took the
         * notification and its update alarm away. Only while the snooze it
         * counts down to is still armed and still ahead; otherwise the stored
         * countdown is cleared so it can never come back stale.
         */
        fun restore(
            context: Context,
            snoozeStillArmed: Boolean,
            nowMillis: Long = System.currentTimeMillis()
        ) {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val end = prefs.getLong(PREF_END_AT, 0L)
            if (!snoozeStillArmed || end <= nowMillis) {
                cancel(appContext)
                return
            }
            val start = prefs.getLong(PREF_START_AT, nowMillis).coerceAtMost(nowMillis)
            val is24Hour = prefs.getBoolean(PREF_IS_24_HOUR, DateFormat.is24HourFormat(appContext))
            createChannel(appContext)
            appContext.getSystemService(NotificationManager::class.java)?.notify(
                NOTIFICATION_ID,
                buildNotification(appContext, start, end, nowMillis, is24Hour, prefs.getLong(PREF_ALARM_ID, 0L))
            )
            scheduleNextUpdate(appContext, start, end, nowMillis)
        }

        private fun scheduleNextUpdate(
            context: Context,
            startAtMillis: Long,
            endAtMillis: Long,
            now: Long
        ) {
            val delay = if (Build.VERSION.SDK_INT >= ANDROID_16_API) {
                SnoozeCountdownTiming.millisUntilNextRefresh(now, endAtMillis)
            } else {
                (endAtMillis - now).coerceAtLeast(0L)
            }
            if (delay <= 0L) return

            val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
            val triggerAtMillis = now + delay
            val updateIntent = pendingIntent(context, startAtMillis, endAtMillis)
            try {
                if (canScheduleExactAlarms(alarmManager)) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        updateIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        updateIntent
                    )
                }
            } catch (_: Exception) {
                runCatching {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        updateIntent
                    )
                }
            }
        }

        private fun canScheduleExactAlarms(alarmManager: AlarmManager): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

        private fun pendingIntent(
            context: Context,
            startAtMillis: Long,
            endAtMillis: Long
        ): PendingIntent {
            val intent = Intent(ACTION_SNOOZE_COUNTDOWN_UPDATE).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_START_AT, startAtMillis)
                putExtra(EXTRA_END_AT, endAtMillis)
            }
            return PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_SNOOZE_COUNTDOWN,
                context.getString(R.string.notif_channel_snooze_countdown),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_snooze_countdown_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            context.getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(channel)
        }

        private fun buildNotification(
            context: Context,
            startAtMillis: Long,
            endAtMillis: Long,
            now: Long,
            is24Hour: Boolean,
            alarmId: Long
        ): Notification = if (Build.VERSION.SDK_INT >= ANDROID_16_API) {
            buildAndroid16Notification(context, startAtMillis, endAtMillis, now, is24Hour, alarmId)
        } else {
            NotificationCompat.Builder(context, CHANNEL_SNOOZE_COUNTDOWN)
                .setSmallIcon(R.drawable.ic_notif_snooze)
                .setContentTitle(context.getString(R.string.notif_snooze_countdown_title))
                .setContentText(countdownText(context, endAtMillis, now, is24Hour))
                .setSubText(context.getString(R.string.notif_snooze_countdown_subtext))
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(endAtMillis)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(openAppPendingIntent(context))
                .setSilent(true)
                .apply {
                    if (alarmId > 0L) {
                        addAction(
                            R.drawable.ic_alarm,
                            context.getString(R.string.early_dismiss_action),
                            AlarmFireDismissContract.earlyDismissPendingIntent(context, alarmId, endAtMillis)
                        )
                    }
                }
                .build()
        }

        @RequiresApi(ANDROID_16_API)
        private fun buildAndroid16Notification(
            context: Context,
            startAtMillis: Long,
            endAtMillis: Long,
            now: Long,
            is24Hour: Boolean,
            alarmId: Long
        ): Notification {
            val builder = Notification.Builder(context, CHANNEL_SNOOZE_COUNTDOWN)
                .setSmallIcon(R.drawable.ic_notif_snooze)
                .setContentTitle(context.getString(R.string.notif_snooze_countdown_title))
                .setContentText(countdownText(context, endAtMillis, now, is24Hour))
                .setSubText(context.getString(R.string.notif_snooze_countdown_subtext))
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(endAtMillis)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openAppPendingIntent(context))
                .setStyle(
                    LiveUpdateCountdown.progressStyle(
                        context = context,
                        progress = LiveUpdateCountdown.progress(startAtMillis, endAtMillis, now),
                        trackerIcon = R.drawable.ic_alarm
                    )
                )
            // #84: end the alarm now with its challenge instead of waiting for
            // it to ring again. A countdown from before the alarm id was saved
            // has no alarm to open.
            if (alarmId > 0L) {
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_alarm),
                        context.getString(R.string.early_dismiss_action),
                        AlarmFireDismissContract.earlyDismissPendingIntent(context, alarmId, endAtMillis)
                    ).build()
                )
            }
            PromotedOngoingNotification.request(builder)
            return builder.build()
        }

        private fun openAppPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        /**
         * "Rings again in 9 minutes" for a short snooze. Past an hour a minute
         * count stops being useful ("in 1,437 minutes"), so a long snooze names
         * the clock time instead, with the weekday when it isn't today.
         */
        private fun countdownText(context: Context, endAtMillis: Long, now: Long, is24Hour: Boolean): String {
            if (!SnoozeLength.countdownShowsClockTime(endAtMillis - now)) {
                return context.getString(
                    R.string.notif_snooze_countdown_text,
                    formatRemaining(context, endAtMillis - now)
                )
            }
            val zone = ZoneId.systemDefault()
            val locale = Locale.getDefault()
            val end = Instant.ofEpochMilli(endAtMillis).atZone(zone)
            val sameDay = end.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val timePattern = AlarmTimeFormatter.pattern(is24Hour)
            val pattern = if (sameDay) timePattern else "EEE $timePattern"
            return context.getString(
                R.string.notif_snooze_countdown_at,
                end.format(DateTimeFormatter.ofPattern(pattern, locale))
            )
        }

        private fun formatRemaining(context: Context, remainingMillis: Long): String {
            val minutes = ((remainingMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
            return context.resources.getQuantityString(
                R.plurals.notif_snooze_countdown_minutes,
                minutes.toInt(),
                minutes
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SNOOZE_COUNTDOWN_UPDATE) return

        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedEnd = prefs.getLong(PREF_END_AT, 0L)
        val endAtMillis = intent.getLongExtra(EXTRA_END_AT, storedEnd)
        val storedStart = prefs.getLong(PREF_START_AT, 0L)
        val startAtMillis = intent.getLongExtra(EXTRA_START_AT, storedStart)
        if (endAtMillis <= 0L || storedEnd != endAtMillis) return

        val now = System.currentTimeMillis()
        if (endAtMillis <= now) {
            cancel(appContext)
            return
        }

        createChannel(appContext)
        appContext.getSystemService(NotificationManager::class.java)?.notify(
            NOTIFICATION_ID,
            buildNotification(
                appContext,
                startAtMillis,
                endAtMillis,
                now,
                prefs.getBoolean(PREF_IS_24_HOUR, DateFormat.is24HourFormat(appContext)),
                prefs.getLong(PREF_ALARM_ID, 0L)
            )
        )
        scheduleNextUpdate(appContext, startAtMillis, endAtMillis, now)
    }
}
