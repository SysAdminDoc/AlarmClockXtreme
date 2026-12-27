package com.sysadmindoc.alarmclock.receiver

import android.app.ActivityManager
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
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.BedtimeReminderScheduler
import com.sysadmindoc.alarmclock.domain.EnvironmentalNoiseBaselinePolicy
import com.sysadmindoc.alarmclock.service.BedtimeNotificationTiming
import com.sysadmindoc.alarmclock.service.BedtimeNoiseBaselineSampler
import com.sysadmindoc.alarmclock.service.PromotedOngoingNotification
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.ZoneId

/**
 * Fires when bedtime reminder triggers.
 * Shows a gentle notification reminding the user to go to sleep.
 */
class BedtimeReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_BEDTIME_REMINDER = "com.sysadmindoc.alarmclock.BEDTIME_REMINDER"
        private const val ACTION_BEDTIME_COUNTDOWN_UPDATE =
            "com.sysadmindoc.alarmclock.BEDTIME_COUNTDOWN_UPDATE"
        const val CHANNEL_BEDTIME = "bedtime_channel"
        private const val CHANNEL_BEDTIME_COUNTDOWN = "bedtime_countdown_channel"
        const val NOTIFICATION_ID = 3001
        private const val NOTIFICATION_ID_COUNTDOWN = 3002
        private const val REQUEST_CODE_REMINDER = 9999
        private const val REQUEST_CODE_COUNTDOWN = 10000
        private const val EXTRA_REMINDER_TIME_MILLIS =
            "com.sysadmindoc.alarmclock.extra.REMINDER_TIME_MILLIS"
        private const val ANDROID_16_API = 36
        private const val SETTINGS_READ_TIMEOUT_MS = 5_000L

        /**
         * Arms the reminder. Without exact alarm access it is armed inexact,
         * which can come a little late, and the Bedtime screen says why.
         */
        fun schedule(context: Context, reminderTimeMillis: Long) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            scheduleExact(
                context = context,
                alarmManager = alarmManager,
                action = ACTION_BEDTIME_REMINDER,
                requestCode = REQUEST_CODE_REMINDER,
                triggerAtMillis = reminderTimeMillis,
                reminderTimeMillis = reminderTimeMillis
            )
            scheduleCountdownStart(
                context = context,
                alarmManager = alarmManager,
                reminderTimeMillis = reminderTimeMillis,
                now = System.currentTimeMillis()
            )
        }

        fun cancelScheduled(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.cancel(
                pendingIntent(
                    context = context,
                    action = ACTION_BEDTIME_REMINDER,
                    requestCode = REQUEST_CODE_REMINDER,
                    reminderTimeMillis = 0L
                )
            )
            alarmManager.cancel(
                pendingIntent(
                    context = context,
                    action = ACTION_BEDTIME_COUNTDOWN_UPDATE,
                    requestCode = REQUEST_CODE_COUNTDOWN,
                    reminderTimeMillis = 0L
                )
            )
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID_COUNTDOWN)
        }

        private fun scheduleCountdownStart(
            context: Context,
            alarmManager: AlarmManager,
            reminderTimeMillis: Long,
            now: Long
        ) {
            if (Build.VERSION.SDK_INT < ANDROID_16_API) return
            val firstUpdate = BedtimeNotificationTiming.firstCountdownUpdateAt(
                nowMillis = now,
                reminderTimeMillis = reminderTimeMillis
            )
            if (firstUpdate <= 0L) return
            scheduleExact(
                context = context,
                alarmManager = alarmManager,
                action = ACTION_BEDTIME_COUNTDOWN_UPDATE,
                requestCode = REQUEST_CODE_COUNTDOWN,
                triggerAtMillis = firstUpdate,
                reminderTimeMillis = reminderTimeMillis
            )
        }

        private fun scheduleNextCountdownRefresh(
            context: Context,
            reminderTimeMillis: Long,
            now: Long
        ) {
            if (Build.VERSION.SDK_INT < ANDROID_16_API) return
            val delay = BedtimeNotificationTiming.millisUntilNextRefresh(
                nowMillis = now,
                reminderTimeMillis = reminderTimeMillis
            )
            if (delay <= 0L) return
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            scheduleExact(
                context = context,
                alarmManager = alarmManager,
                action = ACTION_BEDTIME_COUNTDOWN_UPDATE,
                requestCode = REQUEST_CODE_COUNTDOWN,
                triggerAtMillis = now + delay,
                reminderTimeMillis = reminderTimeMillis
            )
        }

        private fun scheduleExact(
            context: Context,
            alarmManager: AlarmManager,
            action: String,
            requestCode: Int,
            triggerAtMillis: Long,
            reminderTimeMillis: Long
        ) {
            val operation = pendingIntent(context, action, requestCode, reminderTimeMillis)
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()
            try {
                if (exact) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                }
            } catch (e: Exception) {
                // Exact access can be revoked between the check and the call.
                Log.w("BedtimeReceiver", "Exact bedtime registration failed, trying inexact", e)
                try {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                } catch (inexact: Exception) {
                    Log.w("BedtimeReceiver", "Bedtime registration failed", inexact)
                }
            }
        }

        private fun pendingIntent(
            context: Context,
            action: String,
            requestCode: Int,
            reminderTimeMillis: Long
        ): PendingIntent {
            val intent = Intent(action).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_REMINDER_TIME_MILLIS, reminderTimeMillis)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        val notificationManager = context.getSystemService(NotificationManager::class.java)

        createChannel(context, notificationManager)

        when (action) {
            ACTION_BEDTIME_REMINDER -> handleReminder(context, intent, notificationManager)
            ACTION_BEDTIME_COUNTDOWN_UPDATE -> handleCountdownUpdate(context, intent, notificationManager)
        }
    }

    private fun createChannel(context: Context, notificationManager: NotificationManager) {
        val reminderChannel = NotificationChannel(
            CHANNEL_BEDTIME,
            context.getString(R.string.bedtime_notification_channel),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_bedtime_desc)
        }
        val countdownChannel = NotificationChannel(
            CHANNEL_BEDTIME_COUNTDOWN,
            context.getString(R.string.notif_channel_bedtime_countdown),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_bedtime_countdown_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannels(listOf(reminderChannel, countdownChannel))
    }

    private fun handleReminder(
        context: Context,
        intent: Intent,
        notificationManager: NotificationManager
    ) {
        notificationManager.cancel(NOTIFICATION_ID_COUNTDOWN)
        // Reads the last in-app measurement rather than taking one. A
        // broadcast receiver is background, and from API 30 a background app
        // gets silence from AudioRecord, so sampling here stored RMS 0 with a
        // fresh timestamp every single bedtime: the card would say the room
        // was quiet no matter how loud it was, and a real measurement taken on
        // the Bedtime screen was overwritten by the next reminder.
        val reminderText = context.getString(
            EnvironmentalNoiseBaselinePolicy.notificationTextRes(
                BedtimeNoiseBaselineSampler.readSnapshot(context).baseline
            )
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_BEDTIME)
            .setSmallIcon(R.drawable.ic_notif_bedtime)
            .setContentTitle(context.getString(R.string.bedtime_reminder_title))
            .setContentText(reminderText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminderText))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)

        // The next one comes from the settings on the wall clock, not this
        // one plus 24 hours: that drifted an hour at each clock change and
        // kept a stay-up-late time for every night after.
        val firedFor = intent.getLongExtra(EXTRA_REMINDER_TIME_MILLIS, 0L)
        val appContext = context.applicationContext
        // Null when onReceive is called outside a real broadcast.
        // With the app open the room can be heard, so the reminder takes a
        // fresh measurement for the Bedtime card. Never in the background,
        // where AudioRecord hands back silence (see above).
        val measureRoom = appIsInForeground()
        val pending: PendingResult? = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                rearmAfterReminder(appContext, firedFor)
            } catch (e: Exception) {
                Log.w("BedtimeReceiver", "Could not arm the next bedtime reminder", e)
            }
            try {
                if (measureRoom) BedtimeNoiseBaselineSampler.sampleAndPersist(appContext)
            } catch (e: Exception) {
                Log.w("BedtimeReceiver", "Could not measure the room", e)
            } finally {
                pending?.finish()
            }
        }
    }

    private fun appIsInForeground(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private suspend fun rearmAfterReminder(context: Context, firedFor: Long) {
        // Past the one that just fired, even if the clock reads a hair early.
        val now = maxOf(System.currentTimeMillis(), firedFor)
        val settings = try {
            withTimeout(SETTINGS_READ_TIMEOUT_MS) {
                EntryPointAccessors.fromApplication(context, AlarmClockApp.AppEntryPoint::class.java)
                    .preferencesManager()
                    .getCurrentSettings()
            }
        } catch (e: Exception) {
            Log.w("BedtimeReceiver", "Settings unreadable, keeping the reminder's time", e)
            null
        }
        if (settings != null) {
            BedtimeReminderScheduler.rearm(context, settings, now)
            return
        }
        // Fallback: the same wall-clock time on the next day still to come.
        val prefs = context.getSharedPreferences(BedtimeReminderScheduler.MIRROR_PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(BedtimeReminderScheduler.MIRROR_KEY, true) || firedFor <= 0L) return
        var next = Instant.ofEpochMilli(firedFor).atZone(ZoneId.systemDefault()).plusDays(1)
        while (next.toInstant().toEpochMilli() <= now) next = next.plusDays(1)
        schedule(context, next.toInstant().toEpochMilli())
    }

    private fun handleCountdownUpdate(
        context: Context,
        intent: Intent,
        notificationManager: NotificationManager
    ) {
        if (Build.VERSION.SDK_INT < ANDROID_16_API) return
        val reminderTime = intent.getLongExtra(EXTRA_REMINDER_TIME_MILLIS, 0L)
        val now = System.currentTimeMillis()
        if (reminderTime <= now) {
            notificationManager.cancel(NOTIFICATION_ID_COUNTDOWN)
            return
        }

        if (BedtimeNotificationTiming.shouldUseLiveUpdate(now, reminderTime)) {
            notificationManager.notify(
                NOTIFICATION_ID_COUNTDOWN,
                buildCountdownNotification(context, reminderTime, now)
            )
        }
        scheduleNextCountdownRefresh(context, reminderTime, now)
    }

    @RequiresApi(ANDROID_16_API)
    private fun buildCountdownNotification(
        context: Context,
        reminderTimeMillis: Long,
        now: Long
    ): Notification {
        val progressStyle = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress(
                BedtimeNotificationTiming.liveUpdateProgress(
                    nowMillis = now,
                    reminderTimeMillis = reminderTimeMillis
                )
            )
            .setProgressSegments(
                listOf(
                    Notification.ProgressStyle.Segment(
                        BedtimeNotificationTiming.LIVE_UPDATE_PROGRESS_MAX
                    )
                )
            )
            .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_alarm))

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL_BEDTIME_COUNTDOWN)
            .setSmallIcon(R.drawable.ic_notif_bedtime)
            .setContentTitle(context.getString(R.string.bedtime_countdown_title))
            .setContentText(formatRemaining(context, reminderTimeMillis - now))
            .setSubText(context.getString(R.string.bedtime_countdown_subtext))
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(reminderTimeMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openAppPendingIntent)
            .setStyle(progressStyle)

        PromotedOngoingNotification.request(notification)
        return notification.build()
    }

    private fun formatRemaining(context: Context, remainingMillis: Long): String {
        val minutes = ((remainingMillis + 59_999L) / 60_000L).coerceAtLeast(1L).toInt()
        return context.resources.getQuantityString(R.plurals.bedtime_countdown_remaining, minutes, minutes)
    }
}
