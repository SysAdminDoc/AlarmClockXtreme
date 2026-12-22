package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.MonthlyReminderPlanner
import com.sysadmindoc.alarmclock.domain.MonthlyReminderTier
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The two notes a monthly alarm can post ahead of its ring (#66): a silent
 * notice and a floating heads-up, each a chosen number of days early at the
 * alarm's own time of day. Neither is a full-screen takeover; the ring itself
 * stays the normal alarm.
 *
 * Armed from AlarmScheduler's supporting work, so every path that schedules
 * the alarm (save, boot, package replace, time change, after a ring, skip
 * next) re-arms them, and every cancel path disarms them. AlarmManager with
 * allow-while-idle keeps them on time in Doze without an exact-alarm grant.
 */
class MonthlyReminderReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "MonthlyReminder"
        const val CHANNEL_NOTICE = "monthly_notice_channel"
        const val CHANNEL_HEADS_UP = "monthly_heads_up_channel"
        const val ACTION_REMINDER = "com.sysadmindoc.alarmclock.MONTHLY_REMINDER"
        private const val EXTRA_ALARM_ID = "monthly_reminder_alarm_id"
        private const val EXTRA_TIER = "monthly_reminder_tier"
        private const val NOTIFICATION_ID_BASE = 600_000
        private const val ID_BAND = 100_000L

        /** One slot per alarm, so the heads-up replaces the earlier notice. */
        fun notificationId(alarmId: Long): Int = NOTIFICATION_ID_BASE + (alarmId % ID_BAND).toInt()

        /**
         * Arms each reminder for the ring at [occurrenceMillis] and disarms any
         * that are off, already past or no longer monthly. A posted note whose
         * ring moved out of reach (it rang, was skipped or edited) is cleared.
         */
        fun sync(
            context: Context,
            alarm: Alarm,
            occurrenceMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ) {
            val appContext = context.applicationContext
            val zone = alarm.schedulingZone(ZoneId.systemDefault())
            val plan = MonthlyReminderPlanner.plan(alarm, occurrenceMillis, zone, nowMillis)
            val alarmManager = appContext.getSystemService(AlarmManager::class.java)
            MonthlyReminderTier.entries.forEach { tier ->
                val at = plan[tier]
                if (at == null) {
                    existingPendingIntent(appContext, alarm.id, tier)?.let { operation ->
                        alarmManager?.cancel(operation)
                        operation.cancel()
                    }
                } else if (alarmManager != null) {
                    arm(alarmManager, at, pendingIntent(appContext, alarm.id, tier))
                }
            }
            val stillInWindow = alarm.isEnabled && alarm.isMonthlySchedule && (
                MonthlyReminderPlanner.shouldPost(occurrenceMillis, alarm.monthlyNoticeDays, nowMillis) ||
                    MonthlyReminderPlanner.shouldPost(occurrenceMillis, alarm.monthlyHeadsUpDays, nowMillis)
                )
            if (!stillInWindow) {
                appContext.getSystemService(NotificationManager::class.java)?.cancel(notificationId(alarm.id))
            }
        }

        /** Disarms both reminders and clears a posted one, for disable, delete and edits. */
        fun cancel(context: Context, alarmId: Long) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(AlarmManager::class.java)
            MonthlyReminderTier.entries.forEach { tier ->
                existingPendingIntent(appContext, alarmId, tier)?.let { operation ->
                    alarmManager?.cancel(operation)
                    operation.cancel()
                }
            }
            appContext.getSystemService(NotificationManager::class.java)?.cancel(notificationId(alarmId))
        }

        /**
         * Posts [tier]'s note when it still applies to the alarm as stored now,
         * and returns whether it did. A ring that moved further out, an alarm
         * turned off or a reminder switched off since arming stays quiet.
         */
        fun postIfDue(
            context: Context,
            alarm: Alarm,
            tier: MonthlyReminderTier,
            nowMillis: Long,
            is24Hour: Boolean = DateFormat.is24HourFormat(context),
            hideLabel: Boolean = false
        ): Boolean {
            if (!alarm.isEnabled || !alarm.isMonthlySchedule) return false
            val daysBefore = when (tier) {
                MonthlyReminderTier.NOTICE -> alarm.monthlyNoticeDays
                MonthlyReminderTier.HEADS_UP -> alarm.monthlyHeadsUpDays
            }
            if (!MonthlyReminderPlanner.shouldPost(alarm.nextTriggerTime, daysBefore, nowMillis)) return false

            val appContext = context.applicationContext
            val notificationManager = appContext.getSystemService(NotificationManager::class.java) ?: return false
            createChannels(appContext, notificationManager)

            val channel = if (tier == MonthlyReminderTier.HEADS_UP) CHANNEL_HEADS_UP else CHANNEL_NOTICE
            val fallbackTitle = appContext.getString(R.string.monthly_reminder_title_fallback)
            val title = alarm.label.ifBlank { fallbackTitle }
            val text = dueText(appContext, alarm, is24Hour)
            val openAlarm = openAlarmIntent(appContext, alarm.id)
            val priority = if (tier == MonthlyReminderTier.HEADS_UP) {
                NotificationCompat.PRIORITY_HIGH
            } else {
                NotificationCompat.PRIORITY_LOW
            }
            val builder = NotificationCompat.Builder(appContext, channel)
                .setSmallIcon(R.drawable.ic_notif_monthly)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(priority)
                .setContentIntent(openAlarm)
                .setAutoCancel(true)
                .setShowWhen(false)
                .setSilent(tier == MonthlyReminderTier.NOTICE)
            if (hideLabel && alarm.label.isNotBlank()) {
                val publicVersion = NotificationCompat.Builder(appContext, channel)
                    .setSmallIcon(R.drawable.ic_notif_monthly)
                    .setContentTitle(fallbackTitle)
                    .setContentText(text)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setContentIntent(openAlarm)
                    .setAutoCancel(true)
                    .build()
                builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            } else {
                builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            }
            return runCatching {
                notificationManager.notify(notificationId(alarm.id), builder.build())
                true
            }.getOrElse {
                Log.w(TAG, "Couldn't post the monthly reminder for ${alarm.id}", it)
                false
            }
        }

        private fun dueText(context: Context, alarm: Alarm, is24Hour: Boolean): String {
            val locale = Locale.getDefault()
            val due = Instant.ofEpochMilli(alarm.nextTriggerTime).atZone(ZoneId.systemDefault())
            val datePattern = AlarmTimeFormatter.bestPattern("EEEMMMd", "EEE, MMM d", locale)
            val date = due.format(DateTimeFormatter.ofPattern(datePattern, locale))
            val time = due.format(AlarmTimeFormatter.formatter(is24Hour, locale))
            return context.getString(R.string.monthly_reminder_text, date, time)
        }

        private fun arm(alarmManager: AlarmManager, triggerAtMillis: Long, operation: PendingIntent) {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                }
            } catch (e: SecurityException) {
                // The exact-alarm grant can vanish between the check and the call.
                runCatching {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                }.onFailure { Log.w(TAG, "Couldn't arm a monthly reminder", e) }
            }
        }

        private fun pendingIntent(context: Context, alarmId: Long, tier: MonthlyReminderTier): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCode(alarmId, tier),
                reminderIntent(context, alarmId, tier),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        /** Null when nothing is armed, so a sync of a weekly alarm creates nothing. */
        private fun existingPendingIntent(context: Context, alarmId: Long, tier: MonthlyReminderTier): PendingIntent? =
            PendingIntent.getBroadcast(
                context,
                requestCode(alarmId, tier),
                reminderIntent(context, alarmId, tier),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )

        private fun requestCode(alarmId: Long, tier: MonthlyReminderTier): Int =
            (alarmId % ID_BAND).toInt() * 2 + tier.ordinal

        private fun reminderIntent(context: Context, alarmId: Long, tier: MonthlyReminderTier): Intent =
            Intent(context, MonthlyReminderReceiver::class.java).apply {
                action = ACTION_REMINDER
                // Unique per alarm and tier, so the two never replace each other.
                data = Uri.parse("acx-monthly-reminder://alarm/$alarmId/${tier.name}")
                putExtra(EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_TIER, tier.name)
            }

        private fun openAlarmIntent(context: Context, alarmId: Long): PendingIntent {
            // The same acx://navigate route the launcher shortcuts and the
            // system "set alarm" intent use to land in the editor.
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("acx://navigate/alarm_edit/$alarmId")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                notificationId(alarmId),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createChannels(context: Context, notificationManager: NotificationManager) {
            val notice = NotificationChannel(
                CHANNEL_NOTICE,
                context.getString(R.string.notif_channel_monthly_notice),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_monthly_notice_desc)
                enableVibration(false)
                setSound(null, null)
            }
            val headsUp = NotificationChannel(
                CHANNEL_HEADS_UP,
                context.getString(R.string.notif_channel_monthly_heads_up),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_monthly_heads_up_desc)
            }
            notificationManager.createNotificationChannels(listOf(notice, headsUp))
        }
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMINDER) return
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val tier = MonthlyReminderTier.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_TIER) }
        if (alarmId < 0L || tier == null) return

        val pending = goAsync()
        val appContext = context.applicationContext
        scope.launch {
            try {
                // Same 8 s ceiling as the other goAsync receivers: the window
                // is about 10 s and a locked database must not ANR the app.
                withTimeout(8_000L) {
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appContext,
                        AlarmClockApp.AppEntryPoint::class.java
                    )
                    val alarm = entryPoint.alarmRepository().getById(alarmId) ?: return@withTimeout
                    val settings = entryPoint.preferencesManager().getCurrentSettings()
                    postIfDue(
                        appContext,
                        alarm,
                        tier,
                        System.currentTimeMillis(),
                        is24Hour = settings.is24HourFormat,
                        hideLabel = settings.hideAlarmLabelsOnPublicSurfaces
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Monthly reminder for $alarmId failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
