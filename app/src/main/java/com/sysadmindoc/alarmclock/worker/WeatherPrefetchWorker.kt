package com.sysadmindoc.alarmclock.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Refreshes the saved forecast shortly before an alarm rings, so the ringing
 * screen and the spoken announcement have the morning's weather instead of
 * last night's (#73, #75). Enqueued by the scheduler with a network
 * constraint, once per armed alarm.
 */
@HiltWorker
class WeatherPrefetchWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val preferencesManager: PreferencesManager,
    private val weatherRepository: WeatherRepository
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        // Weather switched off, or no saved location (manual or detected).
        val query = WeatherRepository.queryFor(preferencesManager.getCurrentSettings())
            ?: return Result.success()
        if (weatherRepository.hasFreshCache(query, FRESH_ENOUGH_MILLIS)) return Result.success()
        val refreshed = weatherRepository.refreshForAlarm(query).getOrNull()
        if (refreshed != null && !refreshed.isStale) return Result.success()
        // Offline or the request failed. Try again while the alarm is still
        // ahead. The ringing screen and the announcement fetch on their own
        // at ring time anyway, so giving up here never costs the alarm.
        val triggerAt = inputData.getLong(KEY_TRIGGER_AT, 0L)
        val alarmStillAhead = System.currentTimeMillis() < triggerAt
        return if (alarmStillAhead && runAttemptCount < MAX_ATTEMPTS - 1) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val KEY_ALARM_ID = "alarm_id"
        const val KEY_TRIGGER_AT = "trigger_at"

        /** How far ahead of the ring the forecast is refreshed. */
        const val LEAD_MILLIS = 30L * 60 * 1000

        /** A forecast this young is left alone. */
        const val FRESH_ENOUGH_MILLIS = 20L * 60 * 1000

        const val MAX_ATTEMPTS = 3

        fun uniqueName(alarmId: Long) = "weather_prefetch_$alarmId"
    }
}
