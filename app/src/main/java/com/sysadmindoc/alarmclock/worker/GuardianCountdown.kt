package com.sysadmindoc.alarmclock.worker

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.sysadmindoc.alarmclock.data.model.Alarm
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The wait before an unanswered alarm texts or calls its emergency contact.
 *
 * It belongs to one alarm and ends when that alarm is snoozed by hand or
 * dismissed. When another alarm takes over the ringing, [handOver] passes the
 * rest of the wait on to it, so dismissing that one ends it too.
 */
internal object GuardianCountdown {
    // A misconfigured 0-second delay must not alert anyone before the user had
    // a reasonable chance to reach the phone.
    private const val SHORTEST_DELAY_SECONDS = 30

    /** Marks a wait passed on, with the alarm whose contact it's for. */
    private const val OWNER_TAG = "guardian_owner_"

    private val handingOver = Mutex()

    fun uniqueName(alarmId: Long) = "guardian_$alarmId"

    fun hasContact(alarm: Alarm): Boolean = alarm.guardianEnabled && alarm.guardianPhone.isNotBlank()

    /**
     * Does nothing for an alarm without a contact, or while its last wait still
     * runs. An alarm that holds its sound back for [soundDelayMillis] gives the
     * person that much longer before anyone is called.
     */
    fun start(context: Context, alarm: Alarm, soundDelayMillis: Long = 0L) {
        if (!hasContact(alarm)) return
        val delay = alarm.guardianDelaySec.coerceAtLeast(SHORTEST_DELAY_SECONDS)
        enqueue(context, alarm.id, alarm, soundDelayMillis + TimeUnit.SECONDS.toMillis(delay.toLong()))
    }

    fun cancel(context: Context, alarmId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(alarmId))
    }

    /**
     * Ends the wait of [fromAlarmId], which stopped ringing because
     * [toAlarmId] took over. The person may get up and dismiss only the new
     * one, and must not have someone called for the old one. Unless the new
     * alarm has a contact of its own, it carries on with what was left.
     *
     * @param toAlarmId null when nothing should carry on.
     * @param stillRinging whether [toAlarmId] is the ring on the screen. It can
     * be over by the time the wait is moved, and nothing would end it then.
     */
    suspend fun handOver(
        context: Context,
        fromAlarmId: Long,
        toAlarmId: Long?,
        alarmById: suspend (Long) -> Alarm?,
        stillRinging: () -> Boolean
    ) = handingOver.withLock {
        val workManager = WorkManager.getInstance(context)
        val waiting = workManager.getWorkInfosForUniqueWorkFlow(uniqueName(fromAlarmId)).first()
            .firstOrNull { it.state == WorkInfo.State.ENQUEUED }
        cancel(context, fromAlarmId)
        if (waiting == null || toAlarmId == null) return@withLock

        val ownerId = waiting.tags.firstOrNull { it.startsWith(OWNER_TAG) }
            ?.removePrefix(OWNER_TAG)?.toLongOrNull()
            ?: fromAlarmId
        val owner = alarmById(ownerId)?.takeIf(::hasContact) ?: return@withLock
        if (alarmById(toAlarmId)?.let(::hasContact) == true) return@withLock

        val left = (waiting.nextScheduleTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        enqueue(context, toAlarmId, owner, left)
        if (!stillRinging()) cancel(context, toAlarmId)
    }

    private fun enqueue(context: Context, ringingId: Long, owner: Alarm, delayMillis: Long) {
        val request = OneTimeWorkRequestBuilder<GuardianWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    "alarm_id" to owner.id,
                    "guardian_phone" to owner.guardianPhone,
                    "alarm_label" to owner.label
                )
            )
            .addTag(OWNER_TAG + owner.id)
            .build()
        // KEEP (not REPLACE): manual snooze and dismiss cancel this unique
        // work explicitly, so an existing job means the previous burst
        // ended via unanswered auto-snooze and its countdown must keep
        // running rather than resetting on each re-fire.
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(ringingId),
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
