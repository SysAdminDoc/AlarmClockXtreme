package com.sysadmindoc.alarmclock.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.HeldByPause
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/** Runs once the date of an alarm held by [HeldByPause] has gone by. */
@HiltWorker
class HeldAlarmWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val scheduler: AlarmScheduler
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        scheduler.settleHeldAlarm(inputData.getLong(KEY_ALARM_ID, 0L))
        return Result.success()
    }

    companion object {
        const val KEY_ALARM_ID = "alarm_id"

        fun uniqueName(alarmId: Long) = "held_by_pause_$alarmId"

        fun enqueue(context: Context, alarmId: Long, dueAt: Long) {
            val delay = (dueAt - System.currentTimeMillis()).coerceAtLeast(0L) + 1_000L
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueName(alarmId),
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<HeldAlarmWorker>()
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(KEY_ALARM_ID to alarmId))
                    .build()
            )
        }

        fun cancel(context: Context, alarmId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueName(alarmId))
        }
    }
}
