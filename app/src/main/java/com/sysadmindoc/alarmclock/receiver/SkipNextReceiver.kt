package com.sysadmindoc.alarmclock.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.SnoozedAlarmLock
import com.sysadmindoc.alarmclock.service.WebhookEvent
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Handles the "Skip this alarm" action from the persistent next-alarm notification.
 *
 * Performs the work in [goAsync] using a Hilt EntryPoint rather than starting a
 * foreground service: the previous implementation routed through DismissReceiver,
 * which incorrectly triggered TTS, the morning briefing, the wake-confirmation
 * worker and the dismiss webhook — none of which apply to "skip".
 *
 * A repeating alarm moves on to its next allowed ring, and the skipped one is
 * remembered so a later reschedule can't bring it back. For one-shot alarms it
 * disables the alarm entirely.
 *
 * The Quick Settings tile and the watch skip through [skip] too. A snoozed
 * alarm that needs a challenge to stop is refused with a toast, since a skip
 * would end it without the challenge.
 */
class SkipNextReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
        if (alarmId == -1L) return

        // Null when onReceive is called outside a real broadcast.
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                skip(context, alarmId)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        /**
         * Skips [alarmId]'s next ring. The tile and the watch call this rather
         * than send the broadcast: from Android 17 QPR2 a broadcast an app sends
         * itself doesn't keep it running, and the skip could come too late.
         *
         * Returns the history row it wrote (0 if that failed), or null when
         * nothing was skipped.
         */
        suspend fun skip(context: Context, alarmId: Long): Long? =
            try {
                // Match BootReceiver / MissedAlarmUnlockReceiver: goAsync()'s
                // BroadcastReceiver window is ~10 s on most Android versions;
                // a corrupt DB or storage lock could otherwise pin the
                // PendingResult past that ceiling and ANR. 8 s leaves headroom.
                withTimeout(8_000L) {
                    val ep = EntryPointAccessors.fromApplication(
                        context.applicationContext,
                        AlarmClockApp.AppEntryPoint::class.java
                    )
                    val repo = ep.alarmRepository()
                    val scheduler = ep.alarmScheduler()
                    val eventRepo = ep.alarmEventRepository()
                    val webhookService = ep.webhookService()

                    val alarm = repo.getById(alarmId) ?: return@withTimeout null
                    if (SnoozedAlarmLock.isLocked(context, alarm)) {
                        val appContext = context.applicationContext
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(
                                appContext,
                                R.string.snoozed_challenge_refused,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        return@withTimeout null
                    }

                    val eventId = runCatching {
                        eventRepo.record(
                            AlarmEvent(
                                alarmId = alarm.id,
                                alarmLabel = alarm.label,
                                scheduledTime = alarm.nextTriggerTime,
                                firedAt = alarm.nextTriggerTime,
                                action = AlarmEvent.ACTION_SKIPPED,
                                actionAt = System.currentTimeMillis(),
                                challengeType = alarm.challengeType,
                                dayOfWeek = Instant.ofEpochMilli(
                                    alarm.nextTriggerTime.coerceAtLeast(System.currentTimeMillis())
                                ).atZone(ZoneId.systemDefault()).dayOfWeek.value
                            )
                        )
                    }.getOrDefault(0L)

                    webhookService.fireAsync(
                        event = WebhookEvent.AlarmSkipped,
                        alarmId = alarm.id,
                        label = alarm.label,
                        timeFormatted = "%02d:%02d".format(Locale.US, alarm.hour, alarm.minute),
                        scheduledForMillis = alarm.nextTriggerTime.takeIf { it > 0L },
                        fireId = null
                    )
                    ep.alarmEventBroadcaster().fireAsync(
                        event = WebhookEvent.AlarmSkipped,
                        alarmId = alarm.id,
                        label = alarm.label,
                        displayTime = "%02d:%02d".format(Locale.US, alarm.hour, alarm.minute),
                        fireId = null
                    )

                    if (!alarm.isRecurringSchedule) {
                        repo.setEnabled(alarm.id, enabled = false, nextTrigger = 0)
                        scheduler.cancel(alarm.id, keepFollowUps = true)
                    } else {
                        scheduler.cancel(alarm.id, keepFollowUps = true)
                        // Route through the full scheduling policy so the
                        // replacement occurrence honors holiday auto-skip,
                        // vacation mode, and weather lead adjustments instead
                        // of landing raw on a policy-skipped day.
                        scheduler.schedule(alarm, notBeforeMillis = scheduler.markSkipped(alarm))
                    }
                    eventId
                }
            } catch (e: TimeoutCancellationException) {
                Log.e("SkipNextReceiver", "Timed out skipping alarm $alarmId", e)
                null
            } catch (e: Exception) {
                Log.e("SkipNextReceiver", "Failed to skip alarm $alarmId", e)
                null
            }
    }
}
