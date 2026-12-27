package com.sysadmindoc.alarmclock.domain

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmService
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmNotificationSemantics
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.worker.FireWatchdogWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Settles what a restart left open, once per boot and before the alarms are
 * set again: a ring the restart cut off, and alarms that came due while the
 * phone was off. One of them rings if it's recent enough. The rest go into the
 * history as missed, with one notice naming them.
 *
 * It runs on the boot's reschedule work, which a clock change at startup can
 * replace, so the boot is marked as owed until this has gone through.
 */
@Singleton
class RestartCatchUp @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AlarmRepository,
    private val eventRepository: AlarmEventRepository,
    private val incidentRepository: AlarmIncidentRepository,
    private val preferencesManager: PreferencesManager,
    private val scheduler: AlarmScheduler
) {
    private class Due(
        val alarm: Alarm,
        val ring: AlarmRuntimeState.ActiveRingState,
        val canRing: Boolean
    )

    /** @return the alarm that rings again, which nothing else should set or switch off meanwhile. */
    suspend fun run(now: Long = System.currentTimeMillis()): Long? {
        val prefs = prefs(context)
        if (!prefs.getBoolean(KEY_OWED, false)) return ringingAgain(now)

        val cutOff = AlarmRuntimeState.ringCutOffByRestart(context)
        val ringingNow = AlarmRuntimeState.readActiveRing(context)?.alarmId
        val due = listOfNotNull(cutOff?.let { dueAgain(it, now) }) +
            repository.getEnabled()
                .filter { it.id != cutOff?.alarmId && it.id != ringingNow }
                .mapNotNull { cameDueWhileOff(it, now) }

        // Two alarms in a row preempt each other when the phone is on, and the later one rings.
        val rings = due.filter { it.canRing && ringingNow == null }.maxByOrNull { it.ring.scheduledAt }
        val missed = due.filter { it !== rings }.sortedBy { it.ring.scheduledAt }
        missed.forEach { report(it) }
        if (missed.isNotEmpty()) postNotice(missed)

        AlarmRuntimeState.forgetRingCutOffByRestart(context)
        rings?.let { ringAgain(it) }
        prefs.edit()
            .remove(KEY_OWED)
            .putLong(KEY_RINGS_ALARM_ID, rings?.alarm?.id ?: 0L)
            .putLong(KEY_RINGS_FROM, now)
            .commitNow()
        return rings?.alarm?.id
    }

    private suspend fun dueAgain(ring: AlarmRuntimeState.ActiveRingState, now: Long): Due? {
        val age = now - ring.startedAtMillis
        if (age > REPORT_MAX_AGE_MS) return null
        val alarm = repository.getById(ring.alarmId) ?: return null
        val beforeUnlock = DirectBootAlarmCache.readRinging(context)?.takeIf {
            it.snapshot.alarmId == ring.alarmId && it.snapshot.triggerTime == ring.scheduledAt
        }
        // The screen before the first unlock has a plain Stop button. That ends
        // an alarm a tap would have ended anyway.
        if (beforeUnlock?.stoppedByHand == true && !SnoozeCapPolicy.hasDismissGate(alarm)) {
            AlarmRuntimeState.clear(context, ring.alarmId)
            scheduler.handleAlarmFired(ring.alarmId, ring.scheduledAt, ring.wakeConfirmRefireCount > 0)
            return null
        }
        return Due(alarm, ring, canRing = age <= DirectBootAlarmCache.CUT_OFF_RING_MAX_AGE_MS)
    }

    private fun cameDueWhileOff(alarm: Alarm, now: Long): Due? {
        val at = alarm.nextTriggerTime
        if (at <= 0L || now - at !in 0L..REPORT_MAX_AGE_MS) return null
        if (AlarmRuntimeState.lastEndedOccurrence(context, alarm.id) == at) return null
        if (DirectBootAlarmCache.rangBeforeUnlock(context, alarm.id, at)) return null
        return Due(
            alarm = alarm,
            ring = AlarmRuntimeState.ActiveRingState(
                alarmId = alarm.id,
                scheduledAt = at,
                fireId = AlarmIncidentEvent.fireIdFor(alarm.id, at),
                wakeConfirmRefireCount = 0,
                startedAtMillis = 0L
            ),
            canRing = now - at <= DirectBootAlarmCache.LATE_RING_MAX_AGE_MS
        )
    }

    private fun ringAgain(due: Due) {
        val id = due.alarm.id
        // It would find no delivery for this ring and start it a second time.
        WorkManager.getInstance(context).cancelUniqueWork(FireWatchdogWorker.uniqueName(id))
        DirectBootAlarmService.giveWay(context)
        DirectBootAlarmCache.forgetRangBeforeUnlock(context, id)
        scheduler.ringAfterRestart(due.ring)
    }

    private suspend fun report(due: Due) {
        val id = due.alarm.id
        val ring = due.ring
        val startedAt = ring.startedAtMillis.takeIf { it > 0L }
        val occurrence = AlarmRuntimeState.occurrenceTime(context, id, ring.scheduledAt)
        val snoozes = AlarmRuntimeState.snoozeCount(context, id)
        AlarmRuntimeState.clear(context, id)
        scheduler.handleAlarmFired(id, ring.scheduledAt, ring.wakeConfirmRefireCount > 0)
        // Filed at the time it was due, not at the time the phone came back on.
        val at = startedAt ?: ring.scheduledAt
        eventRepository.record(
            AlarmFireDismissContract.alarmEvent(
                alarm = due.alarm,
                scheduledAt = occurrence,
                firedAt = at,
                action = AlarmEvent.ACTION_MISSED,
                actionAt = at,
                snoozeCount = snoozes
            )
        )
        incidentRepository.record(
            alarmId = id,
            fireId = ring.fireId.ifBlank { AlarmIncidentEvent.fireIdFor(id, ring.scheduledAt) },
            scheduledAt = ring.scheduledAt,
            type = AlarmIncidentEvent.TYPE_SCHEDULE,
            status = AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = if (startedAt == null) "MISSED_WHILE_PHONE_OFF" else "RING_CUT_OFF_BY_RESTART",
            source = "RestartCatchUp"
        )
    }

    @SuppressLint("MissingPermission") // Android drops the post without it.
    private suspend fun postNotice(missed: List<Due>) {
        val settings = preferencesManager.getCurrentSettings()
        val lines = missed.map {
            context.getString(
                R.string.notif_missed_while_off_item,
                AlarmPublicText.requiredAlarmLabel(
                    context,
                    it.alarm.label,
                    settings.hideAlarmLabelsOnPublicSurfaces
                ),
                AlarmTimeFormatter.format(it.ring.scheduledAt, settings.is24HourFormat)
            )
        }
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
                    text = context.getString(R.string.notif_missed_while_off_title),
                    urgency = AlarmNotificationSemantics.Urgency.DANGER
                )
            )
            .setContentText(lines.joinToString(", "))
            .setStyle(NotificationCompat.InboxStyle().also { style -> lines.forEach(style::addLine) })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTICE_ID, notice)
        } catch (e: Exception) {
            Log.w("RestartCatchUp", "The missed alarm notice couldn't be posted", e)
        }
    }

    // The work can be retried or run a second time while that ring is going.
    private fun ringingAgain(now: Long): Long? {
        val prefs = prefs(context)
        val id = prefs.getLong(KEY_RINGS_ALARM_ID, 0L).takeIf { it > 0L } ?: return null
        val starting = now - prefs.getLong(KEY_RINGS_FROM, 0L) in 0L..STARTING_MS
        return id.takeIf { starting || AlarmRuntimeState.readActiveRing(context)?.alarmId == id }
    }

    companion object {
        const val NOTICE_ID = 1_013

        /** Older than this, a missed alarm is no longer news. */
        const val REPORT_MAX_AGE_MS = 24 * 60 * 60_000L

        private const val PREFS_NAME = "restart_catch_up"
        private const val KEY_OWED = "owed"
        private const val KEY_RINGS_ALARM_ID = "rings_alarm_id"
        private const val KEY_RINGS_FROM = "rings_from"
        private const val STARTING_MS = 30_000L

        /** Called when the phone has started. The next [run] does the work. */
        fun markOwed(context: Context) = prefs(context).edit().putBoolean(KEY_OWED, true).commitNow()

        private fun prefs(context: Context) =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // On disk before the work it guards can be replaced or killed.
        @SuppressLint("ApplySharedPref")
        private fun android.content.SharedPreferences.Editor.commitNow() {
            commit()
        }
    }
}
