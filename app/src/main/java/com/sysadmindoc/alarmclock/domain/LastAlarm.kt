package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.repository.ExitAlarmOutcome
import com.sysadmindoc.alarmclock.data.repository.ProcessExit
import kotlin.math.abs

/** The last alarm that was due, and how it went. */
data class LastAlarm(
    /** 0 when the record doesn't say which alarm it was. */
    val alarmId: Long,
    val label: String,
    val dueAt: Long,
    val reason: AlarmReason,
    /** How long it rang unanswered, when that's known. */
    val minutes: Int? = null,
    /** What else went wrong during the same ring. */
    val alsoWrong: List<AlarmReason> = emptyList()
) {
    companion object {
        /**
         * An alarm that rang leaves an [AlarmEvent]. One that never got that
         * far leaves only a refused start in the incident log, or nothing but
         * Android's own note that it closed the app, so the newest of the
         * three is the one that counts.
         */
        fun from(
            events: List<AlarmEvent>,
            incidents: List<AlarmIncidentEvent>,
            exits: List<ProcessExit> = emptyList()
        ): LastAlarm? {
            val event = events.maxByOrNull { it.endedAt }
            val refused = incidents
                .filter { it.status == AlarmIncidentEvent.STATUS_FAILED && it.reason == AlarmReason.START_REFUSED }
                .maxByOrNull { it.eventAt }
            val silent = exits
                .filter { it.alarmOutcome == ExitAlarmOutcome.NO_RING_RECORDED }
                .maxByOrNull { it.armedAlarmAt }
            val eventAt = event?.endedAt ?: 0L
            val refusedAt = refused?.eventAt ?: 0L
            val silentAt = silent?.armedAlarmAt ?: 0L
            val newest = maxOf(eventAt, refusedAt, silentAt)
            return when {
                newest == 0L -> null
                event != null && newest == eventAt -> fromEvent(event, incidents)
                refused != null && newest == refusedAt -> LastAlarm(
                    alarmId = refused.alarmId,
                    label = "",
                    dueAt = refused.scheduledAt.takeIf { it > 0L } ?: refused.eventAt,
                    reason = AlarmReason.START_REFUSED
                )
                else -> LastAlarm(0L, "", silentAt, AlarmReason.APP_CLOSED)
            }
        }

        private fun fromEvent(event: AlarmEvent, incidents: List<AlarmIncidentEvent>): LastAlarm {
            // Every snooze rings under a due time of its own, so the closest
            // one to this ring's start is what ties the two records together.
            val nearby = incidents.filter {
                it.alarmId == event.alarmId && abs(it.scheduledAt - event.firedAt) <= SAME_RING_MS
            }
            val ringAt = nearby.map { it.scheduledAt }.minByOrNull { abs(it - event.firedAt) }
            val sameRing = nearby.filter { it.scheduledAt == ringAt }
            val cause = sameRing.firstOrNull { it.reason in causesOf(event.action) }
            return LastAlarm(
                alarmId = event.alarmId,
                label = event.alarmLabel,
                dueAt = event.scheduledTime.takeIf { it > 0L } ?: event.firedAt,
                reason = cause?.reason ?: when (event.action) {
                    AlarmEvent.ACTION_DISMISSED -> AlarmReason.DISMISSED
                    AlarmEvent.ACTION_SNOOZED -> AlarmReason.SNOOZED
                    AlarmEvent.ACTION_SKIPPED -> AlarmReason.SKIPPED
                    else -> AlarmReason.MISSED
                },
                minutes = AlarmReason.minutesIn(cause?.reasonCode),
                alsoWrong = sameRing.mapNotNull { it.reason }.filter { it in ALSO_WRONG }.distinct().sorted()
            )
        }

        private fun causesOf(action: String): Set<AlarmReason> = when (action) {
            AlarmEvent.ACTION_MISSED -> WHY_MISSED
            AlarmEvent.ACTION_SNOOZED -> setOf(AlarmReason.SNOOZED_UNANSWERED)
            AlarmEvent.ACTION_SKIPPED -> setOf(AlarmReason.SKIPPED_AT_PLACE)
            else -> emptySet()
        }

        private val AlarmEvent.endedAt: Long get() = maxOf(actionAt, firedAt)
        private val AlarmIncidentEvent.reason: AlarmReason? get() = AlarmReason.fromCode(reasonCode)

        private const val SAME_RING_MS = 60L * 60L * 1000L

        private val WHY_MISSED = setOf(
            AlarmReason.STOPPED_UNANSWERED,
            AlarmReason.PHONE_OFF,
            AlarmReason.CUT_OFF_BY_RESTART,
            AlarmReason.OVERLAPPED
        )

        private val ALSO_WRONG = setOf(
            AlarmReason.START_REFUSED,
            AlarmReason.RANG_LATE,
            AlarmReason.SCREEN_FAILED,
            AlarmReason.NOTIFICATION_FAILED,
            AlarmReason.BACKUP_SOUND,
            AlarmReason.SOUND_BUSY,
            AlarmReason.SET_TO_SILENT,
            AlarmReason.SOUND_DELAYED
        )
    }
}
