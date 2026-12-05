package com.sysadmindoc.alarmclock.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.worker.HueSunriseWorker

/**
 * Starts a sunrise when its exact alarm goes off at the start of the ramp.
 *
 * WorkManager's delayed work waits for a maintenance window while the phone
 * dozes, so a sunrise queued that way could start after the alarm and then be
 * skipped. An exact allow-while-idle alarm wakes the phone on time and puts the
 * app on the temporary allowlist long enough to hand the ramp to expedited work,
 * which Doze doesn't hold back.
 */
class SunriseStartReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_START_SUNRISE) return
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val rampStart = intent.getLongExtra(EXTRA_RAMP_START, 0L)
        val rampEnd = intent.getLongExtra(EXTRA_RAMP_END, 0L)
        if (alarmId < 0 || rampStart <= 0L || rampEnd <= rampStart) return

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            HueSunriseWorker.uniqueName(alarmId),
            ExistingWorkPolicy.REPLACE,
            HueSunriseWorker.request(alarmId, rampStart, rampEnd)
        )
        Log.i(TAG, "Sunrise for alarm $alarmId started on time")
    }

    companion object {
        const val ACTION_START_SUNRISE = "com.sysadmindoc.alarmclock.action.START_SUNRISE"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_RAMP_START = "ramp_start"
        const val EXTRA_RAMP_END = "ramp_end"
        private const val TAG = "SunriseStartReceiver"
    }
}
