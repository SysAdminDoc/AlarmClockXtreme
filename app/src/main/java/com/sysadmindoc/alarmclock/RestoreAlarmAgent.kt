package com.sysadmindoc.alarmclock

import android.app.backup.BackupAgentHelper
import android.content.Context
import android.util.Log
import androidx.work.Configuration
import com.sysadmindoc.alarmclock.worker.BootRescheduleWorker

class RestoreAlarmAgent : BackupAgentHelper() {

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        val appContext = applicationContext
        // Android may instantiate BackupAgent with a plain android.app.Application
        // rather than AlarmClockApp (Configuration.Provider). Because the manifest
        // disables default WorkManagerInitializer, calling WorkManager.getInstance()
        // in that state throws IllegalStateException. Persist a marker so the next
        // unlocked app start reschedules alarms even if WorkManager isn't ready here.
        val enqueued = if (appContext is Configuration.Provider) {
            runCatching {
                BootRescheduleWorker.enqueue(
                    context = appContext,
                    sourceAction = "RESTORE_FINISHED",
                    forceRecalculate = true
                )
            }.onFailure { error ->
                Log.w(TAG, "Deferred restore reschedule until next app start", error)
            }.isSuccess
        } else {
            false
        }
        if (!enqueued) {
            // commit(), not apply(): the system can kill the process right
            // after a restore finishes, before an async write reaches disk.
            runCatching {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_PENDING_RESTORE_RESCHEDULE, true)
                    .commit()
            }
        }
    }

    companion object {
        private const val TAG = "RestoreAlarmAgent"
        internal const val PREFS_NAME = "app_prefs"
        internal const val KEY_PENDING_RESTORE_RESCHEDULE = "pending_restore_reschedule"
    }
}
