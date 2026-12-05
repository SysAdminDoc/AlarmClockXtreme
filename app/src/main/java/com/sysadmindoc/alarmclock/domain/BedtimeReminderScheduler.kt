package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.receiver.BedtimeReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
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
     * Bedtime for a full [sleepGoalMinutes] of sleep before the alarm at
     * [nextAlarmMillis]. Counted in real time, so the night the clocks change
     * still gets the whole goal.
     */
    fun derivedBedtime(
        nextAlarmMillis: Long,
        sleepGoalMinutes: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): LocalTime = Instant.ofEpochMilli(nextAlarmMillis)
        .atZone(zone)
        .minusMinutes(sleepGoalMinutes.coerceAtLeast(0).toLong())
        .toLocalTime()
        .withSecond(0)
        .withNano(0)

    /**
     * With "Set bedtime from my next alarm" on, moves bedtime to the alarm
     * that ends the coming night minus the sleep goal, and re-arms the
     * reminder when that changes it. A snoozed ring isn't a new morning: a
     * snoozed one-off ends with it, and a snoozed repeating alarm counts from
     * its next regular day. Bedtime stays put when that bedtime has already
     * gone by (an alarm later today) or is more than a day off (nothing rings
     * until after the weekend). Returns the settings as they stand afterwards.
     */
    suspend fun followNextAlarm(
        context: Context,
        preferencesManager: PreferencesManager,
        repository: AlarmRepository,
        nowMillis: Long = System.currentTimeMillis()
    ): AppSettings {
        val settings = preferencesManager.getCurrentSettings()
        if (!settings.bedtimeFromNextAlarm) return settings
        val wake = nextWake(context, repository.getEnabled(), settings, nowMillis) ?: return settings
        val goalMinutes = (settings.sleepGoalHours * 60 + settings.sleepGoalMinutes).coerceAtLeast(0)
        val bedtimeAt = wake - goalMinutes * 60_000L
        if (bedtimeAt <= nowMillis || bedtimeAt > nowMillis + DAY_MS) return settings
        val bedtime = derivedBedtime(wake, goalMinutes)
        if (bedtime.hour == settings.bedtimeHour && bedtime.minute == settings.bedtimeMinute) return settings
        preferencesManager.update { it.copy(bedtimeHour = bedtime.hour, bedtimeMinute = bedtime.minute) }
        val updated = settings.copy(bedtimeHour = bedtime.hour, bedtimeMinute = bedtime.minute)
        rearm(context, updated, nowMillis)
        return updated
    }

    /** The earliest ring among [alarms] that starts a day rather than ending a snooze. */
    private fun nextWake(
        context: Context,
        alarms: List<Alarm>,
        settings: AppSettings,
        nowMillis: Long
    ): Long? {
        val calculator = NextAlarmCalculator(settings)
        return alarms.mapNotNull { alarm ->
            val snoozedUntil = AlarmRuntimeState.snoozedUntil(context, alarm.id)
            when {
                snoozedUntil <= nowMillis -> alarm.nextTriggerTime
                !alarm.isRecurringSchedule -> null
                else -> calculator.calculate(
                    alarm,
                    Instant.ofEpochMilli(snoozedUntil).atZone(ZoneId.systemDefault())
                )
            }?.takeIf { it > nowMillis }
        }.minOrNull()
    }

    private const val DAY_MS = 24 * 60 * 60_000L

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
