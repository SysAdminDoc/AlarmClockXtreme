package com.sysadmindoc.alarmclock.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.receiver.LowBatteryFailsafeEvaluator
import com.sysadmindoc.alarmclock.receiver.LowBatteryFailsafeNotifier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Periodically checks battery charge while the user has opted into the
 * overnight low-battery failsafe. Complements [com.sysadmindoc.alarmclock.receiver.LowBatteryFailsafeReceiver]
 * so custom thresholds above Android's 15% ACTION_BATTERY_LOW broadcast (such
 * as 20%) and process restarts still trigger the warning cleanly.
 */
@HiltWorker
class LowBatteryFailsafeWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val preferencesManager: PreferencesManager,
    private val alarmRepository: AlarmRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val settings = preferencesManager.getCurrentSettings()
        if (!settings.lowBatteryFailsafeEnabled) {
            LowBatteryFailsafeNotifier.clearCycle(applicationContext)
            return Result.success()
        }
        val nextAlarm = alarmRepository.getNextAlarm()
        val snapshot = LowBatteryFailsafeEvaluator.readCurrentBattery(applicationContext)
        LowBatteryFailsafeEvaluator.evaluate(
            context = applicationContext,
            settings = settings,
            nextAlarmTriggerMillis = nextAlarm?.nextTriggerTime,
            batterySnapshot = snapshot
        )
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "low_battery_failsafe"

        fun syncSchedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val request = PeriodicWorkRequestBuilder<LowBatteryFailsafeWorker>(
                    30,
                    TimeUnit.MINUTES
                ).build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } else {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
                LowBatteryFailsafeNotifier.clearCycle(context)
            }
        }
    }
}
