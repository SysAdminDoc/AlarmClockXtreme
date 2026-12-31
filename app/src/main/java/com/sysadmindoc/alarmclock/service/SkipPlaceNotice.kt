package com.sysadmindoc.alarmclock.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.receiver.SkipPlaceReceiver
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Says that a ring was left out because of where the phone is, with "Ring
 * anyway". Silent: the point of the setting is a quiet phone at that place.
 */
object SkipPlaceNotice {
    private const val TAG = "SkipPlaceNotice"
    private const val NOTIFICATION_ID_BASE = 700_000
    private const val ID_BAND = 100_000L

    /** Its own number: WorkManager takes this one down as the check ends, and the notice has to stay. */
    const val CHECKING_ID = 1_015

    fun notificationId(alarmId: Long): Int = NOTIFICATION_ID_BASE + (alarmId % ID_BAND).toInt()

    @SuppressLint("MissingPermission") // Android drops the post without it.
    fun post(
        context: Context,
        alarm: Alarm,
        ringAt: Long,
        eventId: Long,
        doneBefore: LocalDateTime?,
        settings: AppSettings
    ) {
        val text = context.getString(
            R.string.skip_place_notice_text,
            AlarmPublicText.requiredAlarmLabel(context, alarm.label, settings.hideAlarmLabelsOnPublicSurfaces),
            Instant.ofEpochMilli(ringAt).atZone(ZoneId.systemDefault())
                .format(AlarmTimeFormatter.formatter(settings.is24HourFormat))
        )
        val open = PendingIntent.getActivity(
            context,
            notificationId(alarm.id),
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse("acx://navigate/alarm_edit/${alarm.id}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notice = builder(context, R.string.skip_place_notice_title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(
                R.drawable.ic_alarm,
                context.getString(R.string.skip_place_ring_anyway),
                SkipPlaceReceiver.ringAnywayIntent(context, alarm.id, ringAt, eventId, doneBefore)
            )
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId(alarm.id), notice)
        } catch (e: Exception) {
            Log.w(TAG, "The notice about a skipped ring couldn't be posted", e)
        }
    }

    fun cancel(context: Context, alarmId: Long) =
        NotificationManagerCompat.from(context).cancel(notificationId(alarmId))

    /** Shown for the seconds the check takes on Android 11 and older. */
    fun checking(context: Context): Notification = builder(context, R.string.skip_place_checking).build()

    private fun builder(context: Context, title: Int): NotificationCompat.Builder {
        AlarmService.createNotificationChannels(context)
        return NotificationCompat.Builder(context, AlarmService.CHANNEL_UPCOMING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(context.getString(title))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setSilent(true)
    }
}
