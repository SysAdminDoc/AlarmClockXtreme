package com.sysadmindoc.alarmclock.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy.Verdict
import com.sysadmindoc.alarmclock.domain.SkippedOccurrences
import com.sysadmindoc.alarmclock.receiver.SkipNextReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.SkipPlaceNotice
import com.sysadmindoc.alarmclock.util.PlaceFixes
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Looks where the phone is shortly before a ring and skips that one ring when
 * it is surely at the alarm's "don't ring here" place ([SkipPlacePolicy]).
 * Every other outcome, a crash included, leaves the alarm set.
 */
@HiltWorker
class SkipPlaceWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: AlarmRepository,
    private val preferencesManager: PreferencesManager,
    private val incidentRepository: AlarmIncidentRepository,
    private val placeFixes: PlaceFixes
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val alarmId = inputData.getLong(KEY_ALARM_ID, 0L)
        val ringAt = inputData.getLong(KEY_RING_AT, 0L)
        val alarm = alarmDue(alarmId, ringAt) ?: return Result.success()
        if (!placeFixes.allowedInBackground()) {
            Log.i(TAG, "Alarm $alarmId rings: no location access in the background")
            return Result.success()
        }
        val timeLeft = ringAt - System.currentTimeMillis() - SkipPlacePolicy.LATEST_SKIP_MILLIS
        val verdict = withTimeoutOrNull(minOf(timeLeft, FIX_TIMEOUT_MILLIS)) {
            placeFixes.fixes().map { SkipPlacePolicy.verdict(alarm, it) }.firstOrNull { it != Verdict.UNSURE }
        } ?: Verdict.UNSURE
        Log.i(TAG, "Alarm $alarmId place check: $verdict")
        // The fix can take most of a minute, and the alarm may have changed since.
        if (verdict == Verdict.INSIDE) alarmDue(alarmId, ringAt)?.let { skip(it, ringAt) }
        return Result.success()
    }

    private suspend fun alarmDue(alarmId: Long, ringAt: Long): Alarm? {
        val now = System.currentTimeMillis()
        if (AlarmRuntimeState.snoozedUntil(applicationContext, alarmId) > now) return null
        return repository.getById(alarmId)?.takeIf { SkipPlacePolicy.stillDue(it, ringAt, now) }
    }

    private suspend fun skip(alarm: Alarm, ringAt: Long) {
        val doneBefore = SkippedOccurrences.find(applicationContext, alarm.id)
        val eventId = SkipNextReceiver.skip(applicationContext, alarm.id) ?: return
        SkipPlaceNotice.post(
            applicationContext, alarm, ringAt, eventId, doneBefore, preferencesManager.getCurrentSettings()
        )
        // Only that it was a place. Never which one.
        incidentRepository.record(
            alarmId = alarm.id,
            fireId = AlarmIncidentEvent.fireIdFor(alarm.id, ringAt),
            scheduledAt = ringAt,
            type = AlarmIncidentEvent.TYPE_SCHEDULE,
            status = AlarmIncidentEvent.STATUS_SKIPPED,
            reasonCode = REASON_SKIPPED_AT_PLACE,
            source = TAG
        )
    }

    // Android 11 and older run expedited work as a foreground service.
    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(SkipPlaceNotice.CHECKING_ID, SkipPlaceNotice.checking(applicationContext))

    companion object {
        const val KEY_ALARM_ID = "alarm_id"
        const val KEY_RING_AT = "ring_at"
        const val REASON_SKIPPED_AT_PLACE = "SKIPPED_AT_PLACE"
        private const val FIX_TIMEOUT_MILLIS = 60_000L
        private const val TAG = "SkipPlaceWorker"

        fun uniqueName(alarmId: Long) = "skip_place_$alarmId"

        fun enqueue(context: Context, alarmId: Long, ringAt: Long) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueName(alarmId),
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SkipPlaceWorker>()
                    .setInputData(workDataOf(KEY_ALARM_ID to alarmId, KEY_RING_AT to ringAt))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            )
        }
    }
}
