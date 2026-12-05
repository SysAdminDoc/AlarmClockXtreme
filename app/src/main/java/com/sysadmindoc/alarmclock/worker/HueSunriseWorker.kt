package com.sysadmindoc.alarmclock.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * F15: sunrise simulation on the lamps picked on a Philips Hue bridge and an
 * IKEA DIRIGERA hub, brightening from the first step to the top set in
 * Settings over [huePreWakeMinutes] minutes before the alarm. Input:
 * KEY_ALARM_ID, plus the ramp's wall-clock bounds.
 *
 * Hue is API v2 only (HTTPS, header auth) with a trust-on-first-use
 * certificate pin; the DIRIGERA hub has its own pin. [SunriseLightController]
 * opens each hub on its own and drives every lamp on its own, so one that is
 * offline or turns a command down doesn't stop the rest.
 */
@HiltWorker
class HueSunriseWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: AlarmRepository,
    private val preferencesManager: PreferencesManager,
    private val lights: SunriseLightController,
    private val clock: SunriseClock
) : CoroutineWorker(context, workerParams) {

    companion object {
        const val KEY_ALARM_ID = "alarm_id"

        /**
         * Wall-clock bounds of the ramp, carried across segments so a
         * continuation resumes at the right brightness instead of restarting.
         * Absent on the first run, which derives them from the alarm.
         */
        const val KEY_RAMP_START = "ramp_start"
        const val KEY_RAMP_END = "ramp_end"

        private const val TAG = "HueSunriseWorker"

        fun uniqueName(alarmId: Long): String = "hue_sunrise_$alarmId"

        /**
         * A run of the ramp from [rampStart] to [rampEnd]. With no delay it is
         * expedited, so a phone in Doze runs it now instead of at its next
         * maintenance window; WorkManager can't expedite delayed work.
         */
        fun request(
            alarmId: Long,
            rampStart: Long,
            rampEnd: Long,
            delayMillis: Long = 0L
        ): OneTimeWorkRequest {
            val builder = OneTimeWorkRequestBuilder<HueSunriseWorker>()
                .setInputData(
                    Data.Builder()
                        .putLong(KEY_ALARM_ID, alarmId)
                        .putLong(KEY_RAMP_START, rampStart)
                        .putLong(KEY_RAMP_END, rampEnd)
                        .build()
                )
            if (delayMillis > 0L) {
                builder.setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            } else {
                builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            return builder.build()
        }
    }

    override suspend fun doWork(): Result {
        // WorkManager's ten-minute clock starts here, not after the hubs
        // answer, so the hand-over budget has to be measured from here too.
        val runStartedAt = clock.now()
        val alarmId = inputData.getLong(KEY_ALARM_ID, -1)
        if (alarmId < 0) return Result.failure()

        val alarm = repository.getById(alarmId) ?: return Result.failure()
        if (!alarm.hueEnabled) return Result.success()

        val segmentStart = clock.now()
        val rampStart = inputData.getLong(KEY_RAMP_START, 0L).takeIf { it > 0L } ?: segmentStart
        val rampEnd = inputData.getLong(KEY_RAMP_END, 0L).takeIf { it > 0L }
            ?: (rampStart + alarm.huePreWakeMinutes * 60_000L)

        // A run that starts after the alarm has nothing useful to do. Touching
        // the lights here would snap them to full brightness hours later.
        if (HueSunriseRampPlan.isComplete(rampEnd, segmentStart)) {
            Log.w(TAG, "Sunrise for alarm ${alarm.id} started after the alarm, skipping it")
            HueSunriseNotifications.cancel(applicationContext, alarm.id)
            return Result.success()
        }

        val connection = lights.connect(preferencesManager.getCurrentSettings())
        if (connection.targets.isEmpty()) {
            Log.w(TAG, "No sunrise lamps answered for alarm ${alarm.id}: ${connection.problems}")
            HueSunriseNotifications.postProblem(applicationContext, alarm.id, connection.problems)
            return Result.failure()
        }

        // Hand over before WorkManager's ten-minute execution limit stops us.
        val handOverAt = HueSunriseRampPlan.segmentEndsAt(rampEnd, runStartedAt)
        var outcome: SunriseRampOutcome? = null
        try {
            outcome = lights.runRamp(connection.targets, rampStart, rampEnd, handOverAt) {
                HueSunriseNotifications.post(applicationContext, alarm.id, rampStart, rampEnd, clock.now())
            }
        } finally {
            // The next segment re-posts it; anything else means the ramp is over.
            if (outcome != SunriseRampOutcome.HANDED_OVER) {
                HueSunriseNotifications.cancel(applicationContext, alarm.id)
            }
        }
        return when (outcome) {
            SunriseRampOutcome.HANDED_OVER -> {
                enqueueContinuation(alarm.id, rampStart, rampEnd)
                Result.success()
            }
            SunriseRampOutcome.LOST_EVERY_LAMP -> {
                Log.w(TAG, "Every sunrise lamp stopped answering for alarm ${alarm.id}")
                HueSunriseNotifications.postProblem(
                    applicationContext,
                    alarm.id,
                    connection.problems + SunriseProblem.LAMPS_NOT_RESPONDING
                )
                Result.failure()
            }
            else -> Result.success()
        }
    }

    /**
     * Android 11 and older run expedited work as a foreground service, which
     * needs a notification; the sunrise's own "in progress" one does the job.
     */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val alarmId = inputData.getLong(KEY_ALARM_ID, 0L)
        val rampEnd = inputData.getLong(KEY_RAMP_END, 0L)
        return ForegroundInfo(
            HueSunriseNotifications.notificationId(alarmId),
            HueSunriseNotifications.foregroundNotification(applicationContext, alarmId, rampEnd)
        )
    }

    /**
     * Queues the next segment of the same ramp under the same unique name, so a
     * cancel or a reschedule still tears the whole chain down. It is expedited
     * like the first, or Doze could hold it until after the alarm.
     */
    private fun enqueueContinuation(alarmId: Long, rampStart: Long, rampEnd: Long) {
        // APPEND, not APPEND_OR_REPLACE: if the chain was cancelled while this
        // segment was finishing, the continuation must stay cancelled rather
        // than start a fresh ramp for an alarm that no longer exists.
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            uniqueName(alarmId),
            ExistingWorkPolicy.APPEND,
            request(alarmId, rampStart, rampEnd)
        )
    }
}
