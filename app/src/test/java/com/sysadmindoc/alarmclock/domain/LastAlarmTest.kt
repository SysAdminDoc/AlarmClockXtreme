package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.repository.ExitAlarmOutcome
import com.sysadmindoc.alarmclock.data.repository.ProcessExit
import com.sysadmindoc.alarmclock.data.repository.ProcessExitCause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The history and the incident log only named the reason in code. */
class LastAlarmTest {
    private val due = 1_766_480_400_000L

    @Test
    fun `an unanswered ring says how long it went on`() {
        val last = LastAlarm.from(
            events = listOf(event(AlarmEvent.ACTION_MISSED, endedAt = due + 10 * MINUTE)),
            incidents = listOf(incident("AUTO_SILENCED_AFTER_10_MINUTES", at = due + 10 * MINUTE))
        )!!

        assertEquals(AlarmReason.STOPPED_UNANSWERED, last.reason)
        assertEquals(10, last.minutes)
        assertEquals("Work", last.label)
        assertEquals(due, last.dueAt)
        assertEquals(emptyList<AlarmReason>(), last.alsoWrong)
    }

    @Test
    fun `one missed with the phone off is filed hours later and still found`() {
        val last = LastAlarm.from(
            events = listOf(event(AlarmEvent.ACTION_MISSED, firedAt = due, endedAt = due)),
            incidents = listOf(incident("MISSED_WHILE_PHONE_OFF", at = due + 5 * HOUR, failed = true))
        )!!

        assertEquals(AlarmReason.PHONE_OFF, last.reason)
        assertNull(last.minutes)
    }

    @Test
    fun `a ring left out because of the place says so`() {
        val skipped = event(AlarmEvent.ACTION_SKIPPED, firedAt = due, endedAt = due - 3 * MINUTE)
        assertEquals(AlarmReason.SKIPPED, LastAlarm.from(listOf(skipped), emptyList())!!.reason)

        val atPlace = LastAlarm.from(listOf(skipped), listOf(incident("SKIPPED_AT_PLACE", at = due - 3 * MINUTE)))!!
        assertEquals(AlarmReason.SKIPPED_AT_PLACE, atPlace.reason)
        assertEquals(due, atPlace.dueAt)
    }

    @Test
    fun `each snooze is judged on its own ring`() {
        val second = due + 12 * MINUTE
        val events = listOf(
            event(AlarmEvent.ACTION_SNOOZED, endedAt = due + 2 * MINUTE),
            event(AlarmEvent.ACTION_DISMISSED, firedAt = second, endedAt = second + MINUTE)
        )
        val incidents = listOf(
            incident("AUTO_SNOOZED_AFTER_2_MINUTES", at = due + 2 * MINUTE),
            incident("MEDIA_PLAYER_FAILED_IOEXCEPTION", at = due, failed = true),
            incident("DISMISSED", scheduledAt = second, at = second + MINUTE)
        )

        val last = LastAlarm.from(events, incidents)!!
        assertEquals(AlarmReason.DISMISSED, last.reason)
        assertEquals("the first ring's broken sound isn't this one's", emptyList<AlarmReason>(), last.alsoWrong)

        val first = LastAlarm.from(events.take(1), incidents)!!
        assertEquals(AlarmReason.SNOOZED_UNANSWERED, first.reason)
        assertEquals(listOf(AlarmReason.BACKUP_SOUND), first.alsoWrong)
    }

    @Test
    fun `another alarm's trouble stays with the other alarm`() {
        val last = LastAlarm.from(
            events = listOf(event(AlarmEvent.ACTION_DISMISSED, endedAt = due + MINUTE)),
            incidents = listOf(incident("FIRING_SCREEN_NOT_SHOWN", at = due, alarmId = 8L, failed = true))
        )!!

        assertEquals(emptyList<AlarmReason>(), last.alsoWrong)
    }

    @Test
    fun `an alarm Android refused to start leaves no history and is still the last one`() {
        val later = due + 24 * HOUR
        val last = LastAlarm.from(
            events = listOf(event(AlarmEvent.ACTION_DISMISSED, endedAt = due + MINUTE)),
            incidents = listOf(
                incident(
                    "START_FOREGROUND_SERVICE_FAILED_FOREGROUNDSERVICESTARTNOTALLOWEDEXCEPTION",
                    scheduledAt = later,
                    at = later,
                    failed = true
                )
            )
        )!!

        assertEquals(AlarmReason.START_REFUSED, last.reason)
        assertEquals(later, last.dueAt)
        assertEquals(7L, last.alarmId)
    }

    @Test
    fun `an alarm that never came up because the app was closed is the last one too`() {
        val later = due + 24 * HOUR
        val exit = ProcessExit(
            reasonCode = 10,
            timestamp = due + HOUR,
            description = "",
            cause = ProcessExitCause.entries.first(),
            alarmOutcome = ExitAlarmOutcome.NO_RING_RECORDED,
            armedAlarmAt = later
        )
        val events = listOf(event(AlarmEvent.ACTION_DISMISSED, endedAt = due + MINUTE))

        val last = LastAlarm.from(events, emptyList(), listOf(exit))!!
        assertEquals(AlarmReason.APP_CLOSED, last.reason)
        assertEquals(later, last.dueAt)

        val rang = LastAlarm.from(events, emptyList(), listOf(exit.copy(alarmOutcome = ExitAlarmOutcome.RANG)))!!
        assertEquals(AlarmReason.DISMISSED, rang.reason)
    }

    @Test
    fun `nothing on record is no alarm`() {
        assertNull(LastAlarm.from(emptyList(), emptyList()))
    }

    @Test
    fun `the codes the app writes read as their reasons`() {
        val reasons = mapOf(
            "AUTO_SILENCED_AFTER_10_MINUTES" to AlarmReason.STOPPED_UNANSWERED,
            "DIRECT_BOOT_AUTO_STOPPED" to AlarmReason.STOPPED_UNANSWERED,
            "RING_CUT_OFF_BY_RESTART" to AlarmReason.CUT_OFF_BY_RESTART,
            "PREEMPTED_BY_OVERLAPPING_ALARM" to AlarmReason.OVERLAPPED,
            "PLACEHOLDER_FOREGROUND_FAILED_SECURITYEXCEPTION" to AlarmReason.START_REFUSED,
            "ALARM_FSI_FALLBACK" to AlarmReason.START_REFUSED,
            "WAKE_CONFIRM_REFIRE_START_FAILED" to AlarmReason.START_REFUSED,
            "FIRE_WATCHDOG_REFIRE" to AlarmReason.RANG_LATE,
            "SNOOZE_AT_INEXACT_NO_EXACT_PERMISSION" to AlarmReason.INEXACT,
            "SET_AND_ALLOW_WHILE_IDLE" to AlarmReason.INEXACT,
            "FIRING_ACTIVITY_FAILED_SECURITYEXCEPTION" to AlarmReason.SCREEN_FAILED,
            "ALARM_NOTIFICATION_FAILED_SECURITYEXCEPTION" to AlarmReason.NOTIFICATION_FAILED,
            "MEDIA3_INTERNET_RADIO_SETUP_FAILED_IOEXCEPTION" to AlarmReason.BACKUP_SOUND,
            "MEDIA3_PLAYER_STALL_TIMEOUT" to AlarmReason.BACKUP_SOUND,
            "SPOTIFY_FALLBACK" to AlarmReason.BACKUP_SOUND,
            "AUDIO_FOCUS_DENIED_0" to AlarmReason.SOUND_BUSY,
            "SILENT_OR_HAPTIC_ONLY" to AlarmReason.SET_TO_SILENT,
            "SOUND_DELAYED" to AlarmReason.SOUND_DELAYED,
            "FIRE_WATCHDOG_ALARM_ROW_MISSING" to AlarmReason.ALARM_GONE,
            "WAKE_CONFIRM_ALARM_DISABLED" to AlarmReason.ALARM_GONE,
            "CANCELLED" to AlarmReason.TURNED_OFF,
            "MAX_SNOOZE_DISMISSED" to AlarmReason.DISMISSED,
            // These say something else went wrong, or nothing did.
            "SONAR_START_FAILED" to null,
            "SNOOZE_SERVICE_START_FAILED_SECURITYEXCEPTION" to null,
            "SPOTIFY_FALLBACK_SCREEN_RETURNED" to null,
            "SET_EXACT_ALLOW_WHILE_IDLE" to null,
            "MEDIA_PLAYER_STARTED" to null,
            "NONE" to null,
            "" to null
        )
        assertEquals(reasons, reasons.mapValues { AlarmReason.fromCode(it.key) })
    }

    private fun event(action: String, firedAt: Long = due + 1_500L, endedAt: Long) = AlarmEvent(
        alarmId = 7L,
        alarmLabel = "Work",
        scheduledTime = due,
        firedAt = firedAt,
        action = action,
        actionAt = endedAt
    )

    private fun incident(
        code: String,
        at: Long,
        scheduledAt: Long = due,
        alarmId: Long = 7L,
        failed: Boolean = false
    ) = AlarmIncidentEvent(
        fireId = AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt),
        alarmId = alarmId,
        scheduledAt = scheduledAt,
        eventAt = at,
        elapsedMs = at - scheduledAt,
        type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
        status = if (failed) AlarmIncidentEvent.STATUS_FAILED else AlarmIncidentEvent.STATUS_SUCCEEDED,
        reasonCode = code,
        source = "test",
        sdkInt = 35,
        standbyBucket = "ACTIVE",
        exactAlarmAllowed = "TRUE",
        notificationPermissionGranted = "TRUE",
        fullScreenIntentAllowed = "TRUE",
        batteryOptimizationsIgnored = "TRUE",
        algorithmVersion = "NONE"
    )

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
