package com.sysadmindoc.alarmclock.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Utility to trigger widget refresh when alarm state changes.
 * Call from AlarmScheduler, AlarmService, etc.
 *
 * Uses a single process-scoped [SupervisorJob] instead of allocating a fresh
 * unrooted CoroutineScope per call (which leaked a Job each time the user
 * toggled an alarm).
 */
object WidgetUpdater {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                NextAlarmWidget().updateAll(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // updateAll() does nothing when no widget is placed, so anything
                // thrown here is a real failure (#85 stayed on "Loading…"
                // without a trace). Log it; a widget refresh never stops the
                // alarm work that asked for it.
                Log.w(TAG, "Widget refresh failed", e)
            }
        }
    }

    private const val TAG = "WidgetUpdater"
}
