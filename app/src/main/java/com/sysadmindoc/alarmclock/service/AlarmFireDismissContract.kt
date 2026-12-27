package com.sysadmindoc.alarmclock.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringActivity
import java.time.Instant
import java.time.ZoneId

object AlarmFireDismissContract {

    fun fireId(alarmId: Long, scheduledAt: Long): String =
        AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt)

    fun startServiceIntent(
        context: Context,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String = fireId(alarmId, scheduledAt),
        testRun: Boolean = false
    ): Intent = Intent(context, AlarmService::class.java).apply {
        action = AlarmService.ACTION_START_ALARM
        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
        putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, fireId)
        markTestRun(testRun)
    }

    fun snoozeServiceIntent(
        context: Context,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String = fireId(alarmId, scheduledAt),
        customMinutes: Int? = null,
        snoozeAtMillis: Long? = null,
        testRun: Boolean = false
    ): Intent = Intent(context, AlarmService::class.java).apply {
        action = AlarmService.ACTION_SNOOZE
        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
        putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, fireId)
        if (customMinutes != null) {
            putExtra(AlarmService.EXTRA_CUSTOM_SNOOZE_MINUTES, customMinutes)
        }
        if (snoozeAtMillis != null) {
            putExtra(AlarmService.EXTRA_SNOOZE_UNTIL_MILLIS, snoozeAtMillis)
        }
        markTestRun(testRun)
    }

    fun dismissServiceIntent(
        context: Context,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String = fireId(alarmId, scheduledAt),
        challengeRetryCount: Int = 0,
        challengeSolveTimeMs: Long = 0L,
        testRun: Boolean = false
    ): Intent = Intent(context, AlarmService::class.java).apply {
        action = AlarmService.ACTION_DISMISS
        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
        putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, fireId)
        putExtra(AlarmService.EXTRA_CHALLENGE_RETRY_COUNT, challengeRetryCount.coerceAtLeast(0))
        putExtra(AlarmService.EXTRA_CHALLENGE_SOLVE_TIME_MS, challengeSolveTimeMs.coerceAtLeast(0L))
        markTestRun(testRun)
    }

    fun firingActivityIntent(
        context: Context,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String = fireId(alarmId, scheduledAt),
        testRun: Boolean = false
    ): Intent = Intent(context, AlarmFiringActivity::class.java).apply {
        addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        )
        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
        putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, fireId)
        markTestRun(testRun)
    }

    /**
     * The ringing screen for an alarm that is snoozed, opened by hand to end
     * it early (#84). Nothing rings: the screen shows the alarm's challenges
     * silently, and leaving it keeps the snooze. The occurrence is the snoozed
     * ring at [snoozedUntil], so a dismiss here ends exactly what would have
     * rung then.
     */
    fun earlyDismissActivityIntent(
        context: Context,
        alarmId: Long,
        snoozedUntil: Long
    ): Intent = firingActivityIntent(context, alarmId, snoozedUntil)
        .putExtra(EXTRA_EARLY_DISMISS, true)

    /** [earlyDismissActivityIntent] for the snooze countdown's Dismiss now action. */
    fun earlyDismissPendingIntent(
        context: Context,
        alarmId: Long,
        snoozedUntil: Long
    ): PendingIntent = PendingIntent.getActivity(
        context,
        EARLY_DISMISS_REQUEST_BASE + alarmId.toInt(),
        earlyDismissActivityIntent(context, alarmId, snoozedUntil),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun isEarlyDismiss(intent: Intent?): Boolean =
        intent?.getBooleanExtra(EXTRA_EARLY_DISMISS, false) == true

    const val EXTRA_EARLY_DISMISS = "com.sysadmindoc.alarmclock.extra.EARLY_DISMISS"
    private const val EARLY_DISMISS_REQUEST_BASE = 50_000

    /**
     * The ringing screen as a full-screen intent. The service's placeholder
     * and its labelled notification both use this one (request code = alarm
     * id), so the labelled post updates it in place. The full-screen
     * fallback posted when the service can't start (AlarmFullScreenFallback)
     * uses its own request code.
     */
    fun firingPendingIntent(
        context: Context,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String = fireId(alarmId, scheduledAt),
        testRun: Boolean = false
    ): PendingIntent = PendingIntent.getActivity(
        context,
        alarmId.toInt(),
        firingActivityIntent(context, alarmId, scheduledAt, fireId, testRun),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Only a test carries the extra, so every real intent stays exactly as it was. */
    private fun Intent.markTestRun(testRun: Boolean) {
        if (testRun) putExtra(AlarmTestRun.EXTRA_TEST_RUN, true)
    }

    /**
     * Hands a snooze or dismiss to the service. Android closes the app over a
     * foreground start that isn't answered with a notification, and neither of
     * these posts one, so that's only safe while the ring is in the foreground.
     * A plain start is allowed from a screen that's showing, from a
     * notification's button and during a ring.
     */
    fun deliver(context: Context, intent: Intent) {
        try {
            context.startService(intent)
        } catch (e: IllegalStateException) {
            context.startForegroundService(intent)
        }
    }

    fun alarmEvent(
        alarm: Alarm,
        scheduledAt: Long,
        firedAt: Long,
        action: String,
        actionAt: Long,
        challengeRetryCount: Int = 0,
        challengeSolveTimeMs: Long = 0L,
        snoozeCount: Int = 0
    ): AlarmEvent {
        val dayOfWeek = Instant.ofEpochMilli(actionAt.coerceAtLeast(0L))
            .atZone(ZoneId.systemDefault())
            .dayOfWeek
            .value
        return AlarmEvent(
            alarmId = alarm.id,
            alarmLabel = alarm.label,
            scheduledTime = scheduledAt,
            firedAt = firedAt,
            action = action,
            actionAt = actionAt,
            challengeType = alarm.challengeType,
            challengeSolveTimeMs = challengeSolveTimeMs.coerceAtLeast(0L),
            challengeRetryCount = challengeRetryCount.coerceAtLeast(0),
            snoozeCount = snoozeCount.coerceAtLeast(0),
            dayOfWeek = dayOfWeek
        )
    }
}
