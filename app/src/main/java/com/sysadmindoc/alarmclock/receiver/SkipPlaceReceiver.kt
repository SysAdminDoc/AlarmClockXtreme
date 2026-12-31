package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.domain.SkippedOccurrences
import com.sysadmindoc.alarmclock.service.SkipPlaceNotice
import com.sysadmindoc.alarmclock.worker.SkipPlaceWorker
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.LocalDateTime

/**
 * Starts the "don't ring here" check a few minutes before a ring, and puts the
 * ring back for "Ring anyway".
 *
 * The check rides an exact allow-while-idle alarm like the sunrise does, since
 * Doze would hold delayed work past the ring. [SkipPlaceWorker] does the
 * looking. If any of it goes wrong the alarm rings.
 */
class SkipPlaceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val ringAt = intent.getLongExtra(EXTRA_RING_AT, 0L)
        if (alarmId <= 0L || ringAt <= 0L) return
        when (intent.action) {
            ACTION_CHECK -> SkipPlaceWorker.enqueue(context.applicationContext, alarmId, ringAt)
            ACTION_RING_ANYWAY -> {
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        withTimeout(8_000L) { ringAnyway(context.applicationContext, intent) }
                    } catch (e: Exception) {
                        Log.e(TAG, "Couldn't put back the ring of alarm $alarmId", e)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_CHECK = "com.sysadmindoc.alarmclock.action.SKIP_PLACE_CHECK"
        const val ACTION_RING_ANYWAY = "com.sysadmindoc.alarmclock.action.SKIP_PLACE_RING_ANYWAY"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_RING_AT = "ring_at"
        private const val EXTRA_EVENT_ID = "event_id"
        private const val EXTRA_DONE_BEFORE = "done_before"
        private const val EXTRA_ONE_OFF_AT = "one_off_at"
        private const val EXTRA_ONE_OFF_REPLACES = "one_off_replaces"
        private const val TAG = "SkipPlaceReceiver"
        private const val PREFS_NAME = "skip_place"

        /** Sets the check for the ring at [ringAt], or takes an older one down when it needs none. */
        fun sync(context: Context, alarm: Alarm, ringAt: Long, snoozedRing: Boolean) {
            val now = System.currentTimeMillis()
            // A snooze was asked for right here, and it rings when it said it would.
            val at = if (snoozedRing || !SkipPlacePolicy.isActive(alarm) || ringsWherever(context, alarm.id, ringAt)) {
                null
            } else {
                SkipPlacePolicy.checkAt(alarm, ringAt, now)
            }
            if (at == null) {
                cancel(context, alarm.id)
                return
            }
            val manager = context.getSystemService(AlarmManager::class.java) ?: return
            val check = checkIntent(context, alarm.id, ringAt, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, check)
            } catch (e: SecurityException) {
                // No exact alarms. It may come late, and then the alarm rings.
                Log.w(TAG, "The place check for alarm ${alarm.id} isn't exact", e)
                runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, check) }
            }
        }

        /** Takes the check down. A notice about a ring already skipped stays. */
        fun cancel(context: Context, alarmId: Long) {
            checkIntent(context, alarmId, 0L, PendingIntent.FLAG_NO_CREATE)?.let { check ->
                context.getSystemService(AlarmManager::class.java)?.cancel(check)
                check.cancel()
            }
        }

        /** Undoes the skip in [intent], unless its time has passed or the alarm was switched off by hand since. */
        internal suspend fun ringAnyway(context: Context, intent: Intent) {
            val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
            val ringAt = intent.getLongExtra(EXTRA_RING_AT, 0L)
            SkipPlaceNotice.cancel(context, alarmId)
            if (ringAt <= System.currentTimeMillis()) {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, R.string.skip_place_too_late, Toast.LENGTH_LONG).show()
                }
                return
            }
            val app = EntryPointAccessors.fromApplication(context, AlarmClockApp.AppEntryPoint::class.java)
            val alarm = app.alarmRepository().getById(alarmId) ?: return
            // Skipping switches a one-time alarm off. A repeating one that's
            // off was switched off by hand.
            if (!alarm.isEnabled && alarm.isRecurringSchedule) return
            ringWhereverUntil(context, alarmId, ringAt)
            SkippedOccurrences.clear(context, alarmId)
            intent.getStringExtra(EXTRA_DONE_BEFORE)
                ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
                ?.let { SkippedOccurrences.set(context, alarmId, it) }
            if (!alarm.isEnabled) app.alarmRepository().setEnabled(alarmId, enabled = true, nextTrigger = ringAt)
            // The skipped ring may have been a changed one, and the skip took the
            // change with it. The normal time of that day can be behind us by now.
            val changedTo = intent.getStringExtra(EXTRA_ONE_OFF_AT).orEmpty()
            val back = if (changedTo.isBlank() || alarm.oneOffRingAt.isNotBlank()) {
                alarm
            } else {
                alarm.copy(
                    oneOffRingAt = changedTo,
                    oneOffReplacesDate = intent.getStringExtra(EXTRA_ONE_OFF_REPLACES).orEmpty()
                )
            }
            app.alarmScheduler().restoreNextRing(back.copy(isEnabled = true))
            intent.getLongExtra(EXTRA_EVENT_ID, 0L).takeIf { it > 0L }?.let { app.alarmEventRepository().delete(it) }
        }

        fun ringAnywayIntent(
            context: Context,
            alarm: Alarm,
            ringAt: Long,
            eventId: Long,
            doneBefore: LocalDateTime?
        ): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            intent(context, ACTION_RING_ANYWAY, alarm.id, ringAt)
                .putExtra(EXTRA_EVENT_ID, eventId)
                .putExtra(EXTRA_DONE_BEFORE, doneBefore?.toString())
                .putExtra(EXTRA_ONE_OFF_AT, alarm.oneOffRingAt)
                .putExtra(EXTRA_ONE_OFF_REPLACES, alarm.oneOffReplacesDate),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        private fun checkIntent(context: Context, alarmId: Long, ringAt: Long, flag: Int): PendingIntent? =
            PendingIntent.getBroadcast(
                context,
                0,
                intent(context, ACTION_CHECK, alarmId, ringAt),
                flag or PendingIntent.FLAG_IMMUTABLE
            )

        // The address tells two alarms' intents apart. Extras don't.
        private fun intent(context: Context, action: String, alarmId: Long, ringAt: Long) =
            Intent(context, SkipPlaceReceiver::class.java)
                .setAction(action)
                .setData(Uri.parse("acx-skip-place://alarm/$alarmId"))
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_RING_AT, ringAt)

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        /** Setting the alarm again must not look the place up again and skip what was just put back. */
        fun ringWhereverUntil(context: Context, alarmId: Long, ringAt: Long) =
            prefs(context).edit().putLong("ring_$alarmId", ringAt).apply()

        // The hour covers a ring that moves a little, for snow or by hand.
        private fun ringsWherever(context: Context, alarmId: Long, ringAt: Long): Boolean =
            ringAt <= prefs(context).getLong("ring_$alarmId", 0L).let { if (it > 0L) it + 60 * 60_000L else 0L }
    }
}
