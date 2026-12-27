package com.sysadmindoc.alarmclock.domain

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.service.AlarmNotificationSemantics
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import com.sysadmindoc.alarmclock.worker.HeldAlarmWorker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One-time alarms whose date falls inside "Pause alarms".
 *
 * There is no later day to move them to, and they used to be switched off the
 * moment the pause was set, so ending it early didn't bring them back. They
 * stay on instead, with nothing armed. Ending the pause arms them for their
 * date. If the date goes by first, [HeldAlarmWorker] has them switched off and
 * says which one it was.
 */
object HeldByPause {
    private const val PREFS_NAME = "held_by_pause"
    private const val TAG = "HeldByPause"
    const val NOTICE_ID = 1_014

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(alarmId: Long) = "due_$alarmId"

    /** When the alarm would have rung, or 0 when no pause holds it. */
    fun dueAt(context: Context, alarmId: Long): Long = prefs(context).getLong(key(alarmId), 0L)

    fun hold(context: Context, alarmId: Long, dueAt: Long) {
        if (alarmId <= 0L) return
        prefs(context).edit().putLong(key(alarmId), dueAt).apply()
        HeldAlarmWorker.enqueue(context, alarmId, dueAt)
    }

    fun release(context: Context, alarmId: Long) {
        val store = prefs(context)
        if (!store.contains(key(alarmId))) return
        store.edit().remove(key(alarmId)).apply()
        HeldAlarmWorker.cancel(context, alarmId)
    }

    fun noticeTag(alarmId: Long) = "held_$alarmId"

    @SuppressLint("MissingPermission") // Android drops the post without it.
    fun postNotice(context: Context, alarm: Alarm, dueAt: Long, settings: AppSettings) {
        // The calendar's own row moves on to the next meeting by itself.
        if (alarm.profileName == CalendarAutoAlarmWorker.AUTO_PROFILE) return
        // The row's own date and time, which hold in any time zone.
        val due = runCatching { LocalDate.parse(alarm.specificDate).atTime(alarm.hour, alarm.minute) }
            .getOrElse { Instant.ofEpochMilli(dueAt).atZone(ZoneId.systemDefault()).toLocalDateTime() }
        val locale = Locale.getDefault()
        val text = context.getString(
            R.string.notif_held_by_pause_text,
            AlarmPublicText.requiredAlarmLabel(context, alarm.label, settings.hideAlarmLabelsOnPublicSurfaces),
            due.format(
                DateTimeFormatter.ofPattern(AlarmTimeFormatter.bestPattern("EEEMMMd", "EEE, MMM d", locale), locale)
            ),
            due.format(AlarmTimeFormatter.formatter(settings.is24HourFormat))
        )
        val open = PendingIntent.getActivity(
            context,
            NOTICE_ID,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        AlarmService.createNotificationChannels(context)
        val notice = NotificationCompat.Builder(context, AlarmService.CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(
                AlarmNotificationSemantics.styled(
                    text = context.getString(R.string.notif_held_by_pause_title),
                    urgency = AlarmNotificationSemantics.Urgency.DANGER
                )
            )
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(noticeTag(alarm.id), NOTICE_ID, notice)
        } catch (e: Exception) {
            Log.w(TAG, "The notice about a paused alarm couldn't be posted", e)
        }
    }
}
