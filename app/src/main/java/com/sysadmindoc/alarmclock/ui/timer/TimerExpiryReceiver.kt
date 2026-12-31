package com.sysadmindoc.alarmclock.ui.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log

/** A timer reaching its end, and the buttons on its notification until then. */
class TimerExpiryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val timerId = intent.getIntExtra(TimerAlarmScheduler.EXTRA_TIMER_ID, -1)
        if (timerId <= 0) return
        val appContext = context.applicationContext
        when (intent.action) {
            TimerAlarmScheduler.ACTION_TIMER_EXPIRED -> onExpired(
                appContext,
                timerId,
                endedAt = intent.getLongExtra(TimerAlarmScheduler.EXTRA_END_ELAPSED, 0L).takeIf { it > 0L }
                    ?.let { maxOf(it, SystemClock.elapsedRealtime()) }
            )
            ACTION_ADD_MINUTE -> run(appContext, TimerStore(appContext).addTime(timerId, ADDED_MILLIS))
            ACTION_RESUME -> run(appContext, TimerStore(appContext).resume(timerId))
            ACTION_PAUSE -> TimerStore(appContext).pause(timerId)?.let { paused ->
                TimerAlarmScheduler.cancel(appContext, timerId)
                TimerNotifications.postPaused(appContext, paused)
                TimerStore.announceChange()
            }
        }
    }

    private fun onExpired(appContext: Context, timerId: Int, endedAt: Long?) {
        val store = TimerStore(appContext)
        val finished = store.markFinished(timerId, endedAt)
        if (finished == null) {
            Log.d("TimerExpiryReceiver", "Timer $timerId expiry was already claimed, moved or canceled")
            // "+1 minute" was tapped as this went out. It set the alarm for the
            // new end itself, so this only makes sure of it.
            store.runningEnd(timerId)?.let { TimerAlarmScheduler.schedule(appContext, timerId, it) }
            return
        }
        val deliveryWakeLock = TimerDeliveryWakeLock.acquire(appContext)
        if (!TimerAlarmService.fire(appContext, finished.id, finished.label)) {
            TimerDeliveryWakeLock.release(deliveryWakeLock)
        }
    }

    /** The stored end is written by now; the system alarm and the countdown follow it. */
    private fun run(appContext: Context, timer: PersistedTimerRecord?) {
        if (timer == null) return
        TimerAlarmScheduler.schedule(appContext, timer.id, timer.endElapsedRealtime)
        TimerNotifications.postRunning(appContext, timer)
        TimerStore.announceChange()
    }

    companion object {
        const val ACTION_ADD_MINUTE = "com.sysadmindoc.alarmclock.action.TIMER_ADD_MINUTE"
        const val ACTION_PAUSE = "com.sysadmindoc.alarmclock.action.TIMER_PAUSE"
        const val ACTION_RESUME = "com.sysadmindoc.alarmclock.action.TIMER_RESUME"
        internal const val ADDED_MILLIS = 60_000L
    }
}
