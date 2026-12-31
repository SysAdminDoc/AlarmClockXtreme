package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmFullScreenFallback
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.service.RingArm
import com.sysadmindoc.alarmclock.ui.alarmfiring.WakeConfirmActivity
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.worker.WakeConfirmWorker
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Exact-alarm wake confirmation coordinator.
 *
 * Step 1 ([ACTION_PROMPT]): Fires `wakeConfirmDelayMinutes` after dismissal
 * via `setExactAndAllowWhileIdle` (falling back to `setAndAllowWhileIdle`
 * when exact alarms are disallowed). Posts the high-priority full-screen
 * notification opening [WakeConfirmActivity] with a `wakeConfirmAnswerSeconds`
 * countdown and arms [ACTION_REFIRE] with [RingArm] for the end of that window.
 * That step is an alarm in its own right; the prompt isn't, and stays off the
 * phone's next-alarm display.
 *
 * Step 2 ([ACTION_REFIRE]): Fires when the confirmation window expires. If
 * the user has not confirmed, re-fires [AlarmService] (up to
 * `wakeConfirmRounds` times) and falls back to [AlarmFullScreenFallback]
 * if foreground service startup is blocked.
 */
class WakeConfirmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "WakeConfirmReceiver"
        const val ACTION_PROMPT = "com.sysadmindoc.alarmclock.WAKE_CONFIRM_PROMPT"
        const val ACTION_REFIRE = "com.sysadmindoc.alarmclock.WAKE_CONFIRM_REFIRE"

        private const val REQUEST_CODE_PROMPT_BASE = 600_000
        private const val REQUEST_CODE_REFIRE_BASE = 700_000
        private const val REQUEST_CODE_TEST_PROMPT = 699_998
        private const val REQUEST_CODE_TEST_REFIRE = 799_998
        private const val REQUEST_CODE_RANGE = 50_000L

        /**
         * AlarmManager forgets everything on reboot, so every armed step of a
         * real (non-test) check is also written here and re-armed by
         * [restorePending] from BootReceiver.
         */
        private const val PENDING_PREFS = "wake_confirm_pending"
        private const val PENDING_KEY_PREFIX = "alarm_"
        internal const val STEP_PROMPT = "prompt"
        internal const val STEP_REFIRE = "refire"

        /** A check overdue by more than this after a restart is dropped. */
        internal const val RESTORE_MAX_OVERDUE_MS = 60 * 60_000L

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun schedule(
            context: Context,
            alarm: Alarm,
            fireId: String,
            scheduledAt: Long,
            refireCount: Int,
            testRun: Boolean = false
        ) {
            val appContext = context.applicationContext
            cancel(appContext, alarm.id, testRun)

            val delayMinutes = alarm.wakeConfirmDelayMinutes.coerceAtLeast(1).toLong()
            val promptAtMillis = System.currentTimeMillis() + delayMinutes * 60_000L
            val promptPi = createStepPendingIntent(
                context = appContext,
                action = ACTION_PROMPT,
                alarmId = alarm.id,
                fireId = fireId,
                scheduledAt = scheduledAt,
                refireCount = refireCount,
                testRun = testRun
            )
            scheduleExactOrAllowWhileIdle(appContext, promptAtMillis, promptPi)
            if (!testRun) {
                savePending(
                    context = appContext,
                    alarmId = alarm.id,
                    step = STEP_PROMPT,
                    triggerAtMillis = promptAtMillis,
                    fireId = fireId,
                    scheduledAt = scheduledAt,
                    refireCount = refireCount
                )
            }
        }

        fun confirm(context: Context, alarmId: Long, testRun: Boolean = false) {
            cancel(context, alarmId, testRun)
            if (!testRun) {
                val appContext = context.applicationContext
                confirmScope.launch {
                    deleteIfAutoDeleteAfterWakeConfirm(appContext, alarmId)
                }
            }
        }

        internal suspend fun deleteIfAutoDeleteAfterWakeConfirm(context: Context, alarmId: Long) {
            runCatching {
                val entryPoint = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    AlarmClockApp.AppEntryPoint::class.java
                )
                val repo = entryPoint.alarmRepository()
                val alarm = repo.getById(alarmId)?.sanitized() ?: return
                if (com.sysadmindoc.alarmclock.service.AlarmPostDismissController.shouldAutoDeleteAfterWakeConfirm(alarm)) {
                    entryPoint.alarmScheduler().cancel(alarm.id)
                    repo.delete(alarm)
                }
            }
        }

        private val confirmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun cancel(context: Context, alarmId: Long, testRun: Boolean = false) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(AlarmManager::class.java)
            if (alarmManager != null) {
                cancelPendingStep(appContext, alarmManager, ACTION_PROMPT, alarmId, testRun)
                cancelPendingStep(appContext, alarmManager, ACTION_REFIRE, alarmId, testRun)
            }
            val promptId = if (testRun) {
                AlarmTestRun.WAKE_CONFIRM_NOTIFICATION_ID
            } else {
                WakeConfirmWorker.notificationId(alarmId)
            }
            appContext.getSystemService(NotificationManager::class.java)?.cancel(promptId)
            if (!testRun) {
                runCatching {
                    WorkManager.getInstance(appContext).cancelUniqueWork("wake_confirm_$alarmId")
                }
                clearPending(appContext, alarmId)
            }
        }

        /**
         * Re-arms the checks that were pending when the phone restarted.
         *
         * A prompt that is still in the future keeps its time. One that came
         * due while the phone was off is shown now. A check that was inside its
         * answer window lost its on-screen prompt with the restart, so it is
         * prompted again rather than ringing with no warning; the saved re-ring
         * count is kept, so this never adds a ring. Anything overdue by more
         * than [RESTORE_MAX_OVERDUE_MS] no longer means anything and is dropped.
         */
        fun restorePending(context: Context, nowMillis: Long = System.currentTimeMillis()) {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
            for ((key, value) in prefs.all) {
                if (!key.startsWith(PENDING_KEY_PREFIX)) continue
                val entry = (value as? String)?.let(::parsePending)
                if (entry == null || nowMillis - entry.triggerAtMillis > RESTORE_MAX_OVERDUE_MS) {
                    prefs.edit().remove(key).apply()
                    continue
                }
                val promptAt = if (entry.step == STEP_PROMPT) {
                    maxOf(entry.triggerAtMillis, nowMillis)
                } else {
                    nowMillis
                }
                val promptPi = createStepPendingIntent(
                    context = appContext,
                    action = ACTION_PROMPT,
                    alarmId = entry.alarmId,
                    fireId = entry.fireId,
                    scheduledAt = entry.scheduledAt,
                    refireCount = entry.refireCount,
                    testRun = false
                )
                scheduleExactOrAllowWhileIdle(appContext, promptAt, promptPi)
                savePending(
                    context = appContext,
                    alarmId = entry.alarmId,
                    step = STEP_PROMPT,
                    triggerAtMillis = promptAt,
                    fireId = entry.fireId,
                    scheduledAt = entry.scheduledAt,
                    refireCount = entry.refireCount
                )
            }
        }

        internal data class PendingCheck(
            val alarmId: Long,
            val step: String,
            val triggerAtMillis: Long,
            val scheduledAt: Long,
            val refireCount: Int,
            val fireId: String
        )

        internal fun savePending(
            context: Context,
            alarmId: Long,
            step: String,
            triggerAtMillis: Long,
            fireId: String,
            scheduledAt: Long,
            refireCount: Int
        ) {
            // fireId goes last: it is the only free-form part.
            val value = listOf(alarmId, step, triggerAtMillis, scheduledAt, refireCount, fireId)
                .joinToString("|")
            context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
                .edit().putString(PENDING_KEY_PREFIX + alarmId, value).apply()
        }

        internal fun clearPending(context: Context, alarmId: Long) {
            context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
                .edit().remove(PENDING_KEY_PREFIX + alarmId).apply()
        }

        internal fun loadPending(context: Context, alarmId: Long): PendingCheck? =
            context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
                .getString(PENDING_KEY_PREFIX + alarmId, null)
                ?.let(::parsePending)

        private fun parsePending(value: String): PendingCheck? {
            val parts = value.split("|", limit = 6)
            if (parts.size != 6) return null
            val step = parts[1].takeIf { it == STEP_PROMPT || it == STEP_REFIRE } ?: return null
            return PendingCheck(
                alarmId = parts[0].toLongOrNull() ?: return null,
                step = step,
                triggerAtMillis = parts[2].toLongOrNull() ?: return null,
                scheduledAt = parts[3].toLongOrNull() ?: return null,
                refireCount = parts[4].toIntOrNull() ?: return null,
                fireId = parts[5]
            )
        }

        private fun cancelPendingStep(
            context: Context,
            alarmManager: AlarmManager,
            action: String,
            alarmId: Long,
            testRun: Boolean
        ) {
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode(alarmId, testRun, isRefire = action == ACTION_REFIRE),
                Intent(context, WakeConfirmReceiver::class.java).apply { this.action = action },
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }

        private fun scheduleExactOrAllowWhileIdle(
            context: Context,
            triggerAtMillis: Long,
            pendingIntent: PendingIntent
        ) {
            val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
            val canUseExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()
            try {
                if (canUseExact) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to schedule wake confirmation step at $triggerAtMillis", e)
            }
        }

        private fun requestCode(alarmId: Long, testRun: Boolean, isRefire: Boolean): Int {
            if (testRun) {
                return if (isRefire) REQUEST_CODE_TEST_REFIRE else REQUEST_CODE_TEST_PROMPT
            }
            val base = if (isRefire) REQUEST_CODE_REFIRE_BASE else REQUEST_CODE_PROMPT_BASE
            return (base + (alarmId % REQUEST_CODE_RANGE)).toInt()
        }

        private fun createStepPendingIntent(
            context: Context,
            action: String,
            alarmId: Long,
            fireId: String,
            scheduledAt: Long,
            refireCount: Int,
            testRun: Boolean
        ): PendingIntent {
            val intent = Intent(context, WakeConfirmReceiver::class.java).apply {
                this.action = action
                putExtra(WakeConfirmWorker.KEY_ALARM_ID, alarmId)
                putExtra(WakeConfirmWorker.KEY_ALARM_FIRE_ID, fireId)
                putExtra(WakeConfirmWorker.KEY_SCHEDULED_AT, scheduledAt)
                putExtra(WakeConfirmWorker.KEY_REFIRE_COUNT, refireCount)
                if (testRun) putExtra(AlarmTestRun.EXTRA_TEST_RUN, true)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode(alarmId, testRun, isRefire = action == ACTION_REFIRE),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(WakeConfirmWorker.CHANNEL_WAKE_CONFIRM) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        WakeConfirmWorker.CHANNEL_WAKE_CONFIRM,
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
            context: Context,
            alarm: Alarm,
            hideLabel: Boolean,
            fireId: String,
            scheduledAt: Long,
            refireCount: Int,
            deadlineMillis: Long,
            promptId: Int,
            testRun: Boolean
        ): Boolean {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            val alarmId = alarm.id
            val activityIntent = Intent(context, WakeConfirmActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(WakeConfirmActivity.EXTRA_ALARM_ID, alarmId)
                putExtra(WakeConfirmActivity.EXTRA_ALARM_FIRE_ID, fireId)
                putExtra(WakeConfirmActivity.EXTRA_SCHEDULED_AT, scheduledAt)
                putExtra(WakeConfirmActivity.EXTRA_COUNTDOWN_SECONDS, alarm.wakeConfirmAnswerSeconds)
                putExtra(WakeConfirmActivity.EXTRA_ROUNDS, alarm.wakeConfirmRounds)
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

            val title = AlarmPublicText.wakeConfirmTitle(context, alarm.label, hideLabel)
            val contentText = AlarmPublicText.wakeConfirmText(
                context,
                alarm.wakeConfirmAnswerSeconds,
                alarm.wakeConfirmRounds - refireCount
            )
            // Android 16 groups a post with no group of its own as it goes up,
            // and a grouped post is silent and opens no screen. One in its own
            // group, with no summary, is only moved three seconds later, after
            // its screen has opened.
            val groupKey = "acx_wake_confirm_${alarmId}_${if (testRun) "test" else "real"}"
            val notification = NotificationCompat.Builder(context, WakeConfirmWorker.CHANNEL_WAKE_CONFIRM)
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
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_PROMPT && action != ACTION_REFIRE) return

        val alarmId = intent.getLongExtra(WakeConfirmWorker.KEY_ALARM_ID, -1L)
        if (alarmId == -1L) return

        val testRun = AlarmTestRun.isTestRun(intent)
        val scheduledAt = intent.getLongExtra(WakeConfirmWorker.KEY_SCHEDULED_AT, 0L)
        val fireId = intent.getStringExtra(WakeConfirmWorker.KEY_ALARM_FIRE_ID)
            ?.takeIf { it.isNotBlank() }
            ?: AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt)
        val refireCount = intent.getIntExtra(WakeConfirmWorker.KEY_REFIRE_COUNT, 0)

        val pending = goAsync()
        receiverScope.launch {
            try {
                // Same 8 s ceiling as the other goAsync receivers: the window
                // is about 10 s, and a locked database or a failed read must
                // not ANR or crash the app, which may be ringing an alarm.
                withTimeout(8_000L) {
                    val appContext = context.applicationContext
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appContext,
                        AlarmClockApp.AppEntryPoint::class.java
                    )
                    when (action) {
                        ACTION_PROMPT -> handlePrompt(
                            context = appContext,
                            entryPoint = entryPoint,
                            alarmId = alarmId,
                            fireId = fireId,
                            scheduledAt = scheduledAt,
                            refireCount = refireCount,
                            testRun = testRun
                        )
                        ACTION_REFIRE -> handleRefire(
                            context = appContext,
                            entryPoint = entryPoint,
                            alarmId = alarmId,
                            fireId = fireId,
                            scheduledAt = scheduledAt,
                            refireCount = refireCount,
                            testRun = testRun
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Wake check step $action for $alarmId failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    internal suspend fun handlePrompt(
        context: Context,
        entryPoint: AlarmClockApp.AppEntryPoint,
        alarmId: Long,
        fireId: String,
        scheduledAt: Long,
        refireCount: Int,
        testRun: Boolean
    ) {
        if (!testRun) clearPending(context, alarmId)
        val incidentRepo = entryPoint.alarmIncidentRepository()
        val alarm = entryPoint.alarmRepository().getById(alarmId)?.sanitized() ?: run {
            recordIncident(
                repo = incidentRepo,
                testRun = testRun,
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_ALARM_ROW_MISSING"
            )
            return
        }

        val isOneShot = !alarm.isRecurringSchedule
        if (!testRun && !alarm.isEnabled && !isOneShot) {
            recordIncident(
                repo = incidentRepo,
                testRun = testRun,
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_ALARM_DISABLED"
            )
            return
        }

        val confirmKey = AlarmTestRun.wakeConfirmKey(alarmId, testRun)
        val promptId = if (testRun) AlarmTestRun.WAKE_CONFIRM_NOTIFICATION_ID else WakeConfirmWorker.notificationId(alarmId)
        val prefs = context.getSharedPreferences("wake_confirm", Context.MODE_PRIVATE)
        prefs.edit().remove(confirmKey).apply()

        ensureChannel(context)
        recordIncident(
            repo = incidentRepo,
            testRun = testRun,
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            status = AlarmIncidentEvent.STATUS_REQUESTED,
            reasonCode = "WAKE_CONFIRM_PROMPT_REQUESTED"
        )

        val deadlineMillis = System.currentTimeMillis() + alarm.wakeConfirmAnswerSeconds * 1_000L
        val hideLabel = entryPoint.preferencesManager().getCurrentSettings().hideAlarmLabelsOnPublicSurfaces
        val promptPosted = postPrompt(
            context = context,
            alarm = alarm,
            hideLabel = hideLabel,
            fireId = fireId,
            scheduledAt = scheduledAt,
            refireCount = refireCount,
            deadlineMillis = deadlineMillis,
            promptId = promptId,
            testRun = testRun
        )
        recordIncident(
            repo = incidentRepo,
            testRun = testRun,
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            status = if (promptPosted) AlarmIncidentEvent.STATUS_SUCCEEDED else AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = if (promptPosted) "WAKE_CONFIRM_PROMPT_POSTED" else "WAKE_CONFIRM_PROMPT_NO_NOTIFICATION_MANAGER"
        )

        val refirePi = createStepPendingIntent(
            context = context,
            action = ACTION_REFIRE,
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            refireCount = refireCount,
            testRun = testRun
        )
        RingArm.set(context, deadlineMillis, refirePi)
        if (!testRun) {
            savePending(
                context = context,
                alarmId = alarmId,
                step = STEP_REFIRE,
                triggerAtMillis = deadlineMillis,
                fireId = fireId,
                scheduledAt = scheduledAt,
                refireCount = refireCount
            )
        }
    }

    internal suspend fun handleRefire(
        context: Context,
        entryPoint: AlarmClockApp.AppEntryPoint,
        alarmId: Long,
        fireId: String,
        scheduledAt: Long,
        refireCount: Int,
        testRun: Boolean
    ) {
        if (!testRun) clearPending(context, alarmId)
        val incidentRepo = entryPoint.alarmIncidentRepository()
        val confirmKey = AlarmTestRun.wakeConfirmKey(alarmId, testRun)
        val promptId = if (testRun) AlarmTestRun.WAKE_CONFIRM_NOTIFICATION_ID else WakeConfirmWorker.notificationId(alarmId)
        val prefs = context.getSharedPreferences("wake_confirm", Context.MODE_PRIVATE)
        val confirmed = prefs.getBoolean(confirmKey, false)

        context.getSystemService(NotificationManager::class.java)?.cancel(promptId)
        prefs.edit().remove(confirmKey).apply()

        if (confirmed) {
            recordIncident(
                repo = incidentRepo,
                testRun = testRun,
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "WAKE_CONFIRM_CONFIRMED"
            )
            if (!testRun) {
                deleteIfAutoDeleteAfterWakeConfirm(context, alarmId)
            }
            return
        }

        recordIncident(
            repo = incidentRepo,
            testRun = testRun,
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            status = AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = "WAKE_CONFIRM_TIMED_OUT"
        )

        // A read that fails here must not swallow the ring, so it falls back to
        // the default rounds.
        val alarm = runCatching { entryPoint.alarmRepository().getById(alarmId)?.sanitized() }.getOrNull()
        if (refireCount >= (alarm?.wakeConfirmRounds ?: Alarm.DEFAULT_WAKE_CONFIRM_ROUNDS)) {
            recordIncident(
                repo = incidentRepo,
                testRun = testRun,
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_REFIRE_CAP_REACHED"
            )
            return
        }

        if (testRun && AlarmService.activeAlarm.get()?.isTestRun == false) {
            return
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
                repo = incidentRepo,
                testRun = testRun,
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "WAKE_CONFIRM_REFIRE_REQUESTED"
            )
        } catch (_: Exception) {
            if (testRun) return
            val fallbackPosted = alarm != null && AlarmFullScreenFallback.post(
                context = context,
                alarm = alarm,
                scheduledAt = scheduledAt,
                fireId = fireId,
                hideLabel = entryPoint.preferencesManager().getCurrentSettings()
                    .hideAlarmLabelsOnPublicSurfaces,
                wakeConfirmRefireCount = refireCount + 1
            )
            recordIncident(
                repo = incidentRepo,
                testRun = testRun,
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
    }

    private suspend fun recordIncident(
        repo: AlarmIncidentRepository,
        testRun: Boolean,
        alarmId: Long,
        fireId: String,
        scheduledAt: Long,
        status: String,
        reasonCode: String,
        type: String = AlarmIncidentEvent.TYPE_WAKE_CONFIRM
    ) {
        if (testRun) return
        repo.record(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            type = type,
            status = status,
            reasonCode = reasonCode,
            source = "WakeConfirmReceiver"
        )
    }
}
