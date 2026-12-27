package com.sysadmindoc.alarmclock.wear

import android.content.Intent
import android.util.Log
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.SnoozeCapPolicy
import com.sysadmindoc.alarmclock.receiver.DismissReceiver
import com.sysadmindoc.alarmclock.receiver.SkipNextReceiver
import com.sysadmindoc.alarmclock.receiver.SnoozeReceiver
import com.sysadmindoc.alarmclock.service.AlarmService
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WearAlarmActionListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WearAlarmData.PATH_ACTION_SYNC) {
            runCatching {
                EntryPointAccessors.fromApplication(
                    applicationContext,
                    AlarmClockApp.AppEntryPoint::class.java
                ).wearNextAlarmBridge().publishCurrentState()
            }.onFailure { error ->
                Log.w(TAG, "Failed to handle Wear sync request", error)
            }
            return
        }

        val alarmId = runCatching {
            DataMap.fromByteArray(messageEvent.data)
                .getLong(WearAlarmData.KEY_ALARM_ID, -1L)
        }.getOrDefault(-1L)
        if (alarmId <= 0L) return

        when (messageEvent.path) {
            WearAlarmData.PATH_ACTION_SKIP -> {
                scope.launch {
                    withContext(NonCancellable) { SkipNextReceiver.skip(applicationContext, alarmId) }
                }
            }
            WearAlarmData.PATH_ACTION_SNOOZE -> forwardFiringOnly(
                alarmId = alarmId,
                receiver = SnoozeReceiver::class.java,
                actionName = "snooze"
            )
            WearAlarmData.PATH_ACTION_DISMISS -> handleWearDismiss(alarmId)
        }
    }

    private fun handleWearDismiss(alarmId: Long) {
        if (AlarmService.activeAlarmId != alarmId) {
            Log.i(TAG, "Ignored Wear dismiss for non-firing alarm $alarmId")
            return
        }
        scope.launch {
            val hasGate = runCatching {
                val repo = EntryPointAccessors.fromApplication(
                    applicationContext,
                    AlarmClockApp.AppEntryPoint::class.java
                ).alarmRepository()
                val alarm = repo.getById(alarmId)
                alarm != null && SnoozeCapPolicy.hasDismissGate(alarm)
            }.getOrDefault(true) // Can't tell: refuse; the phone can still dismiss.
            if (hasGate) {
                Log.i(TAG, "Refused Wear dismiss for challenge-gated alarm $alarmId")
                return@launch
            }
            if (AlarmService.activeAlarmId != alarmId) return@launch
            sendBroadcast(Intent(applicationContext, DismissReceiver::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            })
        }
    }

    private fun forwardFiringOnly(
        alarmId: Long,
        receiver: Class<*>,
        actionName: String,
    ) {
        if (AlarmService.activeAlarmId != alarmId) {
            Log.i(TAG, "Ignored Wear $actionName for non-firing alarm $alarmId")
            return
        }
        sendBroadcast(Intent(applicationContext, receiver).apply {
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        })
    }

    companion object {
        private const val TAG = "WearAlarmAction"
    }
}
