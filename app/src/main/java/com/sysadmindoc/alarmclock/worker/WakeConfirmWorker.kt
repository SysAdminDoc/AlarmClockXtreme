package com.sysadmindoc.alarmclock.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.service.AlarmFullScreenFallback
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.alarmfiring.WakeConfirmActivity
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay

/**
 * F5: Legacy post-alarm wake confirmation worker.
 *
 * New checks are scheduled by
 * [com.sysadmindoc.alarmclock.receiver.WakeConfirmReceiver] with exact
 * alarms, because WorkManager's initial delay can be deferred by Doze. This
 * class stays so a check queued by an older version before an update still
 * runs, and its constants are shared with the receiver and the screen.
 *
 * Fires `wakeConfirmDelayMinutes` after alarm dismiss. Posts a high-priority
 * notification with a full-screen intent that opens [WakeConfirmActivity].
 * Waits up to [CONFIRM_WAIT_MS] for the user to confirm via the activity
 * (which writes "confirmed_<id>=true" into SharedPreferences).
 * If still unconfirmed when the wait expires, re-fires the alarm.
 */
@HiltWorker
class WakeConfirmWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted workerParams: WorkerParameters,
    private val alarmRepository: AlarmRepository,
    private val preferencesManager: PreferencesManager,
    private val alarmIncidentRepository: AlarmIncidentRepository
) : CoroutineWorker(context, workerParams) {

    companion object {
        const val KEY_ALARM_ID = "alarm_id"
        const val KEY_ALARM_FIRE_ID = "alarm_fire_id"
        const val KEY_SCHEDULED_AT = "scheduled_at"
        const val KEY_REFIRE_COUNT = "refire_count"
        const val KEY_TEST_RUN = "test_run"
        const val CHANNEL_WAKE_CONFIRM = "wake_confirm_channel"
        // Far above the other per-id notification ranges (TimerFinished is
        // 7000 + timerId, also unbounded) so a long-lived install with alarm
        // ids past 2000 can't collide wake-confirm and timer notifications.
        const val NOTIF_ID_BASE = 500_000

        /**
         * Width of the wake-confirm band. Without it the id grew with the alarm
         * id and eventually reached the Hue sunrise band at 800000.
         */
        private const val NOTIF_ID_RANGE = 100_000L

        internal fun notificationId(alarmId: Long): Int =
            (NOTIF_ID_BASE + (alarmId % NOTIF_ID_RANGE)).toInt()
        // Time the user has to tap "I'm awake" before the alarm re-fires.
        const val CONFIRM_WAIT_SECONDS = 60
        private const val CONFIRM_WAIT_MS = CONFIRM_WAIT_SECONDS * 1_000L
        private const val POLL_INTERVAL_MS = 1_000L
        const val MAX_REFIRES = 3
    }

    // A test run's check prompts and re-rings like the real one but leaves no
    // incident behind and uses its own answer key and notification.
    private var testRun = false

    override suspend fun doWork(): Result {
        val alarmId = inputData.getLong(KEY_ALARM_ID, -1L)
        if (alarmId == -1L) return Result.success()
        testRun = inputData.getBoolean(KEY_TEST_RUN, false)
        val confirmKey = AlarmTestRun.wakeConfirmKey(alarmId, testRun)
        val promptId = if (testRun) AlarmTestRun.WAKE_CONFIRM_NOTIFICATION_ID else notificationId(alarmId)
        val scheduledAt = inputData.getLong(KEY_SCHEDULED_AT, 0L)
        val fireId = inputData.getString(KEY_ALARM_FIRE_ID)
            ?.takeIf { it.isNotBlank() }
            ?: AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt)

        val refireCount = inputData.getInt(KEY_REFIRE_COUNT, 0)

        val alarm = alarmRepository.getById(alarmId) ?: run {
            recordIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_ALARM_ROW_MISSING"
            )
            return Result.success()
        }
        // Skip only if a repeating alarm was manually disabled by the user.
        // One-shot alarms are auto-disabled by handleAlarmFired() before
        // this worker runs, so checking isEnabled on them would always
        // skip — defeating wake confirmation for the exact use case where
        // users need it most. A test runs whatever the alarm's switch says.
        val isOneShot = !alarm.isRecurringSchedule
        if (!testRun && !alarm.isEnabled && !isOneShot) {
            recordIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_ALARM_DISABLED"
            )
            return Result.success()
        }

        val prefs = context.getSharedPreferences("wake_confirm", Context.MODE_PRIVATE)
        // Clean any prior confirmation token before posting the prompt.
        prefs.edit().remove(confirmKey).apply()

        ensureChannel()
        recordIncident(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            status = AlarmIncidentEvent.STATUS_REQUESTED,
            reasonCode = "WAKE_CONFIRM_PROMPT_REQUESTED"
        )
        // One deadline, shared with the screen. Without it the countdown
        // restarted whenever the activity happened to open, so a user who
        // tapped the notification 40 seconds in was told they had a full minute
        // while the alarm was 20 seconds from re-firing.
        val deadline = System.currentTimeMillis() + CONFIRM_WAIT_MS
        val promptPosted = postPrompt(
            alarmId = alarmId,
            label = alarm.label,
            hideLabel = preferencesManager.getCurrentSettings().hideAlarmLabelsOnPublicSurfaces,
            fireId = fireId,
            scheduledAt = scheduledAt,
            refireCount = refireCount,
            deadlineMillis = deadline,
            promptId = promptId
        )
        recordIncident(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            status = if (promptPosted) AlarmIncidentEvent.STATUS_SUCCEEDED else AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = if (promptPosted) "WAKE_CONFIRM_PROMPT_POSTED" else "WAKE_CONFIRM_PROMPT_NO_NOTIFICATION_MANAGER"
        )

        // Poll for confirmation up to the shared deadline.
        while (System.currentTimeMillis() < deadline) {
            if (isStopped) {
                cancelPrompt(promptId)
                prefs.edit().remove(confirmKey).apply()
                recordIncident(
                    alarmId = alarmId,
                    fireId = fireId,
                    scheduledAt = scheduledAt,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "WAKE_CONFIRM_WORKER_CANCELLED"
                )
                return Result.failure()
            }
            if (prefs.getBoolean(confirmKey, false)) {
                prefs.edit().remove(confirmKey).apply()
                cancelPrompt(promptId)
                recordIncident(
                    alarmId = alarmId,
                    fireId = fireId,
                    scheduledAt = scheduledAt,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "WAKE_CONFIRM_CONFIRMED"
                )
                if (!testRun) {
                    com.sysadmindoc.alarmclock.receiver.WakeConfirmReceiver
                        .deleteIfAutoDeleteAfterWakeConfirm(context, alarmId)
                }
                return Result.success()
            }
            delay(POLL_INTERVAL_MS)
        }

        // No confirmation in time: clear the prompt and re-fire the alarm
        // unless the repeat cap has been reached.
        cancelPrompt(promptId)
        prefs.edit().remove(confirmKey).apply()
        recordIncident(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            status = AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = "WAKE_CONFIRM_TIMED_OUT"
        )

        if (refireCount >= MAX_REFIRES) {
            recordIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_REFIRE_CAP_REACHED"
            )
            return Result.success()
        }

        if (testRun && AlarmService.activeAlarm.get()?.isTestRun == false) {
            // A real alarm is ringing now; a test never rings over it.
            return Result.success()
        }

        val startIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
            putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, fireId)
            putExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, refireCount + 1)
            if (testRun) putExtra(AlarmTestRun.EXTRA_TEST_RUN, true)
        }
        try {
            context.startForegroundService(startIntent)
            recordIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "WAKE_CONFIRM_REFIRE_REQUESTED"
            )
        } catch (_: Exception) {
            // The fallback screen would ring the real alarm, which a test
            // must never do.
            if (testRun) return Result.success()
            // Same background foreground-service restriction as the fire
            // watchdog: fall back to a full-screen intent so a user who never
            // confirmed still gets woken.
            val alarm = alarmRepository.getById(alarmId)
            val fallbackPosted = alarm != null && AlarmFullScreenFallback.post(
                context = context,
                alarm = alarm,
                scheduledAt = scheduledAt,
                fireId = fireId,
                hideLabel = preferencesManager.getCurrentSettings()
                    .hideAlarmLabelsOnPublicSurfaces,
                wakeConfirmRefireCount = refireCount + 1
            )
            recordIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = if (fallbackPosted) AlarmIncidentEvent.STATUS_SUCCEEDED
                else AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = if (fallbackPosted) "WAKE_CONFIRM_FSI_FALLBACK"
                else "WAKE_CONFIRM_REFIRE_START_FAILED"
            )
        }
        return Result.success()
    }

    private fun ensureChannel() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_WAKE_CONFIRM) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_WAKE_CONFIRM,
                    context.getString(R.string.notif_wake_confirm_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.notif_wake_confirm_channel_description)
                    enableVibration(true)
                    setBypassDnd(true)
                }
            )
        }
    }

    private fun postPrompt(
        alarmId: Long,
        label: String,
        hideLabel: Boolean,
        fireId: String,
        scheduledAt: Long,
        refireCount: Int,
        deadlineMillis: Long,
        promptId: Int
    ): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val activityIntent = Intent(context, WakeConfirmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(WakeConfirmActivity.EXTRA_ALARM_ID, alarmId)
            putExtra(WakeConfirmActivity.EXTRA_ALARM_FIRE_ID, fireId)
            putExtra(WakeConfirmActivity.EXTRA_SCHEDULED_AT, scheduledAt)
            putExtra(WakeConfirmActivity.EXTRA_COUNTDOWN_SECONDS, CONFIRM_WAIT_SECONDS)
            putExtra(WakeConfirmActivity.EXTRA_DEADLINE_MILLIS, deadlineMillis)
            putExtra(WakeConfirmActivity.EXTRA_REFIRE_COUNT, refireCount)
            if (testRun) putExtra(AlarmTestRun.EXTRA_TEST_RUN, true)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            promptId,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = AlarmPublicText.wakeConfirmTitle(context, label, hideLabel)
        val contentText = AlarmPublicText.wakeConfirmText(
            context,
            CONFIRM_WAIT_SECONDS,
            MAX_REFIRES - refireCount
        )
        val groupKey = "acx_wake_confirm_${alarmId}_${if (testRun) "test" else "real"}"
        val notification = NotificationCompat.Builder(context, CHANNEL_WAKE_CONFIRM)
            .setSmallIcon(R.drawable.ic_notif_wake_check)
            .setContentTitle(
                com.sysadmindoc.alarmclock.service.AlarmNotificationSemantics.styled(
                    text = title,
                    urgency = com.sysadmindoc.alarmclock.service.AlarmNotificationSemantics.Urgency.CAUTION
                )
            )
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(groupKey)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .setAutoCancel(true)
            .setOngoing(true)
            .apply {
                if (testRun) {
                    addAction(
                        R.drawable.ic_alarm,
                        context.getString(R.string.alarm_test_end),
                        AlarmTestRun.actionPendingIntent(
                            context, AlarmTestRun.ACTION_END, alarmId, scheduledAt, fireId
                        )
                    )
                }
            }
            .build()

        nm.notify(promptId, notification)
        return true
    }

    private fun cancelPrompt(promptId: Int) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(promptId)
    }

    private suspend fun recordIncident(
        alarmId: Long,
        fireId: String,
        scheduledAt: Long,
        status: String,
        reasonCode: String,
        type: String = AlarmIncidentEvent.TYPE_WAKE_CONFIRM
    ) {
        if (testRun) return
        alarmIncidentRepository.record(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            type = type,
            status = status,
            reasonCode = reasonCode,
            source = "WakeConfirmWorker"
        )
    }
}
