package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.receiver.BedtimeReceiver
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The one place the bedtime reminder is armed from. Boot, app updates, time
 * and zone changes and exact-alarm access all come through the alarm
 * reschedule, and the reminder itself, the Bedtime screen and a backup
 * restore call [rearm] directly. Every time is worked out on the wall clock
 * from the settings, so a clock change never shifts it and a stay-up-late
 * override only ever moves one night's reminder.
 */
object BedtimeReminderScheduler {

    /** The flag [BedtimeReceiver] falls back on when the settings can't be read. */
    const val MIRROR_PREFS = "app_prefs"
    const val MIRROR_KEY = "bedtime_reschedule"
    private const val MAX_LEAD_MINUTES = 24 * 60

    /** Why the reminder may not show up on time, for the Bedtime screen's warning. */
    enum class BlockReason { EXACT_ALARM, NOTIFICATIONS_OFF, CHANNEL_BLOCKED }

    /**
     * The next reminder after [nowMillis]: bedtime minus the reminder lead on
     * the wall clock, or the end of a stay-up-late override that runs past
     * it. Null when bedtime is off.
     */
    fun nextReminderAt(
        settings: AppSettings,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (!settings.bedtimeEnabled) return null
        val bedtime = LocalTime.of(
            settings.bedtimeHour.coerceIn(0, 23),
            settings.bedtimeMinute.coerceIn(0, 59)
        )
        val lead = settings.bedtimeReminderMinutes.coerceIn(0, MAX_LEAD_MINUTES).toLong()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        // A lead can put the reminder on the day before its bedtime, so the
        // search starts a day back.
        val natural = (-1L..2L).asSequence()
            .map { offset -> reminderFor(today.plusDays(offset), bedtime, lead, zone) }
            .firstOrNull { it > nowMillis } ?: return null
        val stayUpUntil = settings.bedtimeStayUpLateUntilMillis
        return if (stayUpUntil > nowMillis && natural < stayUpUntil) stayUpUntil else natural
    }

    private fun reminderFor(date: LocalDate, bedtime: LocalTime, leadMinutes: Long, zone: ZoneId): Long =
        LocalDateTime.of(date, bedtime)
            .minusMinutes(leadMinutes)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    /**
     * Arms the next reminder from [settings], or takes it down when bedtime is
     * off, and keeps the fallback flag in step. Returns the time it armed.
     */
    fun rearm(
        context: Context,
        settings: AppSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        val at = nextReminderAt(settings, nowMillis)
        if (at == null) {
            BedtimeReceiver.cancelScheduled(context)
        } else {
            BedtimeReceiver.schedule(context, at)
        }
        context.getSharedPreferences(MIRROR_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(MIRROR_KEY, settings.bedtimeEnabled)
            .apply()
        return at
    }

    /** What keeps the reminder from showing, or from showing on time. Null when nothing does. */
    fun blockReason(context: Context): BlockReason? {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return BlockReason.NOTIFICATIONS_OFF
        }
        val channel = context.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(BedtimeReceiver.CHANNEL_BEDTIME)
        if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
            return BlockReason.CHANNEL_BLOCKED
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == false
        ) {
            return BlockReason.EXACT_ALARM
        }
        return null
    }
}
