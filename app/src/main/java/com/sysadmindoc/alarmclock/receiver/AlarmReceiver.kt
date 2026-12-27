package com.sysadmindoc.alarmclock.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmFullScreenFallback
import com.sysadmindoc.alarmclock.service.AlarmService
import kotlinx.coroutines.CancellationException

/**
 * Receives the alarm broadcast from AlarmManager and starts the foreground
 * AlarmService, which handles audio playback, vibration, and launching the
 * full-screen dismiss/snooze UI.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId == -1L) return
        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
        val fireId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
            ?: AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt)
        val incidents = mutableListOf(
            ReceiverAlarmIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_BROADCAST,
                status = AlarmIncidentEvent.STATUS_RECEIVED,
                reasonCode = AlarmIncidentEvent.REASON_ALARM_MANAGER_DELIVERED,
                source = "AlarmReceiver"
            )
        )

        val refires = intent.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, 0)
        val serviceIntent = AlarmFireDismissContract.startServiceIntent(context, alarmId, scheduledAt, fireId)
            .putExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, refires)
            .putExtra(
                AlarmService.EXTRA_RING_STARTED_AT,
                intent.getLongExtra(AlarmService.EXTRA_RING_STARTED_AT, 0L)
            )
        val deliveryWakeLock = AlarmDeliveryWakeLock.acquire(context)
        var serviceStartSucceeded = false
        try {
            context.startForegroundService(serviceIntent)
            serviceStartSucceeded = true
            incidents += ReceiverAlarmIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "START_FOREGROUND_SERVICE",
                source = "AlarmReceiver"
            )
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException (API 31+) when the app is
            // background-restricted at the exact moment AlarmManager wakes it.
            // The AlarmManager exact-alarm guarantee means this is extremely rare,
            // but nothing tries again soon, so the fallback below stands in.
            Log.e("AlarmReceiver", "startForegroundService failed for alarm $alarmId", e)
            incidents += ReceiverAlarmIncident(
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "START_FOREGROUND_SERVICE_FAILED_${e.javaClass.simpleName}",
                source = "AlarmReceiver"
            )
        } finally {
            if (serviceStartSucceeded) {
                recordAlarmIncidentsAsync(context, incidents)
            } else {
                recordAlarmIncidentsAsync(context, incidents) { entryPoint ->
                    try {
                        listOf(postFallback(context, entryPoint, alarmId, scheduledAt, fireId, refires))
                    } finally {
                        AlarmDeliveryWakeLock.release(deliveryWakeLock)
                    }
                }
            }
        }
    }

    private suspend fun postFallback(
        context: Context,
        entryPoint: AlarmClockApp.AppEntryPoint,
        alarmId: Long,
        scheduledAt: Long,
        fireId: String,
        refires: Int
    ): ReceiverAlarmIncident {
        // With storage unreadable the screen and the tone still come up, without the label.
        val alarm = try {
            entryPoint.alarmRepository().getById(alarmId)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e("AlarmReceiver", "alarm $alarmId couldn't be read for the fallback", e)
            Alarm(id = alarmId)
        }
        val hideLabel = try {
            entryPoint.preferencesManager().getCurrentSettings().hideAlarmLabelsOnPublicSurfaces
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e("AlarmReceiver", "settings couldn't be read for the fallback", e)
            true
        }
        val posted = alarm != null && AlarmFullScreenFallback.post(
            context = context,
            alarm = alarm,
            scheduledAt = scheduledAt,
            fireId = fireId,
            hideLabel = hideLabel,
            wakeConfirmRefireCount = refires
        )
        return ReceiverAlarmIncident(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = scheduledAt,
            type = AlarmIncidentEvent.TYPE_NOTIFICATION,
            status = if (posted) AlarmIncidentEvent.STATUS_SUCCEEDED else AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = if (posted) "ALARM_FSI_FALLBACK" else "ALARM_FSI_FALLBACK_FAILED",
            source = "AlarmReceiver"
        )
    }
}
