package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.util.Log
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Tells the automation apps named in Settings, like Tasker, what an alarm did. */
@Singleton
class AlarmEventBroadcaster @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager
) {
    // Outlives AlarmService, which stops itself right after a dismissal.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun fireAsync(event: WebhookEvent, alarmId: Long, label: String, displayTime: String, fireId: String?) {
        scope.launch {
            try {
                fire(event, alarmId, label, displayTime, fireId)
            } catch (e: Exception) {
                Log.w("AlarmEventBroadcaster", "Couldn't broadcast ${event.wireName}", e)
            }
        }
    }

    internal suspend fun fire(
        event: WebhookEvent,
        alarmId: Long,
        label: String,
        displayTime: String,
        fireId: String?
    ) {
        val action = AlarmBroadcastContract.actionFor(event) ?: return
        val apps = AutomationApps.parse(preferencesManager.getCurrentSettings().alarmEventPackages)
        AlarmBroadcastContract.send(context, apps, action, alarmId, label, displayTime, fireId.orEmpty())
    }
}
