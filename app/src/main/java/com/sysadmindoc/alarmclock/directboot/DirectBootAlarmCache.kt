package com.sysadmindoc.alarmclock.directboot

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import android.util.Log
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter

object DirectBootAlarmCache {
    private const val TAG = "DirectBootAlarmCache"
    private const val PREFS_NAME = "direct_boot_next_alarm"
    private const val KEY_SCHEMA_VERSION = "schema_version"
    private const val KEY_ALARM_ID = "alarm_id"
    private const val KEY_TRIGGER_TIME = "trigger_time"
    private const val KEY_LABEL = "label"
    private const val KEY_TIME_LABEL = "time_label"
    private const val KEY_PLAY_DEFAULT_SOUND = "play_default_sound"
    private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
    private const val KEY_UPDATED_AT = "updated_at"
    private const val KEY_TIMEZONE_POLICY = "timezone_policy"
    private const val KEY_FIXED_TIMEZONE_ID = "fixed_timezone_id"
    private const val KEY_FIRED_ALARM_ID = "fired_alarm_id"
    private const val KEY_FIRED_TRIGGER_TIME = "fired_trigger_time"
    private const val KEY_FIRED_AT = "fired_at"
    private const val KEY_INCIDENT_ALARM_ID = "pending_incident_alarm_id"
    private const val KEY_INCIDENT_TRIGGER_TIME = "pending_incident_trigger_time"
    private const val KEY_INCIDENT_FIRED_AT = "pending_incident_fired_at"
    private const val KEY_INCIDENT_ENDED_AT = "pending_incident_ended_at"
    private const val KEY_INCIDENT_AUTO_STOPPED = "pending_incident_auto_stopped"
    private const val DIRECT_BOOT_SHOW_REQUEST_CODE = 91_700

    // The ring that is going, in a file of its own: the cache above moves on to
    // the next alarm while this one still rings.
    private const val RINGING_PREFS_NAME = "direct_boot_ringing"
    private const val KEY_RING_STARTED_AT = "started_at"
    private const val KEY_RING_ENDED_AT = "ended_at"
    private const val KEY_RING_STOPPED_BY_HAND = "stopped_by_hand"

    /** A ring a restart cut off comes back for this long after it began. */
    const val CUT_OFF_RING_MAX_AGE_MS = 60 * 60_000L

    /** An alarm that came due while the phone was off still rings this late. */
    const val LATE_RING_MAX_AGE_MS = 15 * 60_000L

    // A phone without a screen lock is unlocked within seconds of starting, and
    // then the real ring takes over.
    private const val RING_AFTER_RESTART_DELAY_MS = 20_000L

    data class Ringing(
        val snapshot: DirectBootAlarmSnapshot,
        val startedAt: Long,
        val endedAt: Long = 0L,
        val stoppedByHand: Boolean = false
    )

    data class DirectBootFiredRecord(
        val alarmId: Long,
        val triggerTime: Long,
        val firedAt: Long,
        val endedAt: Long = 0L,
        val autoStopped: Boolean = false
    )

    /**
     * Keeps [alarm] when it rings before whatever the cache holds, or when the
     * cache already holds this alarm (its new time replaces the old one).
     *
     * @return true when this alarm held the cache and moved later. A different
     * enabled alarm may ring first now, and the caller should offer it with
     * [offerIfEarlier], or it stays unprotected before first unlock.
     */
    fun saveIfEarlier(
        context: Context,
        alarm: Alarm,
        triggerTime: Long,
        now: Long = System.currentTimeMillis(),
        is24Hour: Boolean = DateFormat.is24HourFormat(context)
    ): Boolean {
        if (triggerTime <= now || alarm.id <= 0L) return false

        val snapshot = snapshotOf(alarm, triggerTime, now, is24Hour)
        val current = read(context)?.takeIf { it.isSchedulable(now) }
        if (current == null ||
            current.alarmId == snapshot.alarmId ||
            snapshot.triggerTime < current.triggerTime
        ) {
            write(context, snapshot)
        }
        return current != null &&
            current.alarmId == snapshot.alarmId &&
            snapshot.triggerTime > current.triggerTime
    }

    /**
     * Writes [alarm] only when the cache is empty or holds a later trigger.
     * Unlike [saveIfEarlier] it never moves the cached alarm later, so a refill
     * that read the database before an edit can't undo that edit.
     */
    fun offerIfEarlier(
        context: Context,
        alarm: Alarm,
        triggerTime: Long,
        now: Long = System.currentTimeMillis(),
        is24Hour: Boolean = DateFormat.is24HourFormat(context)
    ) {
        if (triggerTime <= now || alarm.id <= 0L) return
        val current = read(context)?.takeIf { it.isSchedulable(now) }
        if (current == null || triggerTime < current.triggerTime) {
            write(context, snapshotOf(alarm, triggerTime, now, is24Hour))
        }
    }

    private fun snapshotOf(alarm: Alarm, triggerTime: Long, now: Long, is24Hour: Boolean) =
        DirectBootAlarmSnapshot.fromAlarm(
            alarm = alarm,
            triggerTime = triggerTime,
            timeLabel = AlarmTimeFormatter.format(triggerTime, is24Hour),
            now = now
        )

    /**
     * Forgets the cached alarm and cancels the pre-unlock fallback armed for it
     * at locked boot, if there is one. The reschedule after unlock clears the
     * cache and re-arms only enabled alarms, so a fallback left armed for one
     * that went off since would still ring.
     */
    fun clear(context: Context) {
        read(context)?.let { cancelScheduledFallback(context, it.alarmId) }
        prefs(context).edit()
            .remove(KEY_SCHEMA_VERSION)
            .remove(KEY_ALARM_ID)
            .remove(KEY_TRIGGER_TIME)
            .remove(KEY_LABEL)
            .remove(KEY_TIME_LABEL)
            .remove(KEY_PLAY_DEFAULT_SOUND)
            .remove(KEY_VIBRATION_ENABLED)
            .remove(KEY_UPDATED_AT)
            .remove(KEY_TIMEZONE_POLICY)
            .remove(KEY_FIXED_TIMEZONE_ID)
            .apply()
    }

    /** @return true when [alarmId] was the cached alarm and the cache is now empty. */
    fun removeIfMatches(context: Context, alarmId: Long): Boolean {
        val current = read(context)
        if (current?.alarmId != alarmId) return false
        clear(context)
        return true
    }

    /**
     * Arms what has to ring before the first unlock: the next alarm at its
     * time, and shortly from now a ring the restart cut off or one that came
     * due while the phone was off.
     */
    fun scheduleCachedAlarm(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val snapshot = read(context)
        val upcoming = snapshot?.takeIf { it.isSchedulable(now) }
        val late = snapshot?.takeIf { it.isLate(now) }
        if (upcoming == null && late == null) clear(context)
        val cutOff = readRinging(context)
            ?.takeIf { it.endedAt == 0L && now - it.startedAt in 0L..CUT_OFF_RING_MAX_AGE_MS }
            ?.snapshot
        val overdue = listOfNotNull(cutOff, late).maxByOrNull { it.triggerTime }

        return try {
            upcoming?.let { scheduleFallback(context, it, it.triggerTime) }
            overdue?.let {
                scheduleFallback(context, it, now + RING_AFTER_RESTART_DELAY_MS, afterRestart = true)
            }
            upcoming != null || overdue != null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule direct-boot fallback alarm", e)
            false
        }
    }

    private fun DirectBootAlarmSnapshot.isLate(now: Long): Boolean =
        schemaVersion == DirectBootAlarmSnapshot.CURRENT_SCHEMA_VERSION &&
            now - triggerTime in 0L..LATE_RING_MAX_AGE_MS

    /** Once the phone is unlocked the full ring takes over from an overdue one that hasn't begun. */
    fun cancelRingAfterRestart(context: Context) {
        listOfNotNull(read(context), readRinging(context)?.snapshot).forEach {
            cancelFallback(context, it.alarmId, afterRestart = true)
        }
    }

    /** Keeps what the screen before first unlock needs, should the phone restart during this ring. */
    fun saveRinging(
        context: Context,
        alarm: Alarm,
        scheduledAt: Long,
        startedAt: Long,
        now: Long = System.currentTimeMillis(),
        is24Hour: Boolean = DateFormat.is24HourFormat(context)
    ) {
        if (alarm.id <= 0L || scheduledAt <= 0L) return
        writeRinging(context, snapshotOf(alarm, scheduledAt, now, is24Hour), startedAt)
    }

    fun clearRinging(context: Context, alarmId: Long) {
        val prefs = ringingPrefs(context)
        if (prefs.getLong(KEY_ALARM_ID, -1L) == alarmId) prefs.edit().clear().apply()
    }

    fun readRinging(context: Context): Ringing? {
        val prefs = ringingPrefs(context)
        val snapshot = snapshotFrom(prefs) ?: return null
        return Ringing(
            snapshot = snapshot,
            startedAt = prefs.getLong(KEY_RING_STARTED_AT, 0L),
            endedAt = prefs.getLong(KEY_RING_ENDED_AT, 0L),
            stoppedByHand = prefs.getBoolean(KEY_RING_STOPPED_BY_HAND, false)
        )
    }

    /** True when the alarm set for [triggerTime] already rang before the first unlock. */
    fun rangBeforeUnlock(context: Context, alarmId: Long, triggerTime: Long): Boolean {
        val prefs = prefs(context)
        return prefs.getLong(KEY_FIRED_ALARM_ID, -1L) == alarmId &&
            prefs.getLong(KEY_FIRED_TRIGGER_TIME, 0L) == triggerTime
    }

    /** For a ring that starts over after the unlock, so its end is what counts. */
    fun forgetRangBeforeUnlock(context: Context, alarmId: Long) {
        val prefs = prefs(context)
        if (prefs.getLong(KEY_FIRED_ALARM_ID, -1L) != alarmId) return
        prefs.edit()
            .remove(KEY_FIRED_ALARM_ID)
            .remove(KEY_FIRED_TRIGGER_TIME)
            .remove(KEY_FIRED_AT)
            .apply()
    }

    private fun writeRinging(context: Context, snapshot: DirectBootAlarmSnapshot, startedAt: Long) {
        put(ringingPrefs(context).edit().clear(), snapshot)
            .putLong(KEY_RING_STARTED_AT, startedAt)
            .apply()
    }

    fun cancelScheduledFallback(context: Context, alarmId: Long) =
        cancelFallback(context, alarmId, afterRestart = false)

    private fun cancelFallback(context: Context, alarmId: Long, afterRestart: Boolean) {
        val protectedContext = protectedContext(context)
        val pendingIntent = DirectBootAlarmReceiver.pendingIntent(
            context = protectedContext,
            snapshot = DirectBootAlarmSnapshot(
                alarmId = alarmId,
                triggerTime = 1L,
                label = "",
                timeLabel = "",
                playDefaultSound = true,
                vibrationEnabled = true,
                updatedAt = 0L
            ),
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            afterRestart = afterRestart
        ) ?: return
        val alarmManager = protectedContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    fun recordFired(context: Context, alarmId: Long, triggerTime: Long, firedAt: Long) {
        val edit = prefs(context).edit()
            .putLong(KEY_FIRED_ALARM_ID, alarmId)
            .putLong(KEY_FIRED_TRIGGER_TIME, triggerTime)
            .putLong(KEY_FIRED_AT, firedAt)
            .putLong(KEY_INCIDENT_ALARM_ID, alarmId)
            .putLong(KEY_INCIDENT_TRIGGER_TIME, triggerTime)
            .putLong(KEY_INCIDENT_FIRED_AT, firedAt)
            .remove(KEY_INCIDENT_ENDED_AT)
            .remove(KEY_INCIDENT_AUTO_STOPPED)
        // A ring brought back after a restart keeps the time it first began.
        val ringing = readRinging(context)?.snapshot
        val known = ringing?.alarmId == alarmId && ringing.triggerTime == triggerTime
        read(context)?.takeIf { it.alarmId == alarmId }?.let { current ->
            if (!known) writeRinging(context, current.copy(triggerTime = triggerTime), firedAt)
            // It may already hold this alarm's next day, which is still to come.
            if (current.triggerTime <= triggerTime) {
                edit
                    .remove(KEY_SCHEMA_VERSION)
                    .remove(KEY_ALARM_ID)
                    .remove(KEY_TRIGGER_TIME)
                    .remove(KEY_LABEL)
                    .remove(KEY_TIME_LABEL)
                    .remove(KEY_PLAY_DEFAULT_SOUND)
                    .remove(KEY_VIBRATION_ENABLED)
                    .remove(KEY_UPDATED_AT)
                    .remove(KEY_TIMEZONE_POLICY)
                    .remove(KEY_FIXED_TIMEZONE_ID)
            }
        }
        edit.apply()
    }

    /** Records when the pre-unlock Direct Boot ring stopped (user Stop or auto-stop). */
    fun recordFiredEnded(
        context: Context,
        alarmId: Long,
        endedAt: Long,
        autoStopped: Boolean
    ) {
        if (alarmId <= 0L || endedAt <= 0L) return
        val ringing = ringingPrefs(context)
        if (ringing.getLong(KEY_ALARM_ID, -1L) == alarmId) {
            ringing.edit()
                .putLong(KEY_RING_ENDED_AT, endedAt)
                .putBoolean(KEY_RING_STOPPED_BY_HAND, !autoStopped)
                .apply()
        }
        val p = prefs(context)
        if (p.getLong(KEY_INCIDENT_ALARM_ID, -1L) != alarmId) return
        p.edit()
            .putLong(KEY_INCIDENT_ENDED_AT, endedAt)
            .putBoolean(KEY_INCIDENT_AUTO_STOPPED, autoStopped)
            .apply()
    }

    /**
     * Reads the pre-unlock ring record kept in device-protected storage without
     * clearing it, so callers only clear after the Room write succeeds.
     */
    fun peekPendingFiredIncident(context: Context): DirectBootFiredRecord? {
        val p = prefs(context)
        val alarmId = p.getLong(KEY_INCIDENT_ALARM_ID, -1L)
        val triggerTime = p.getLong(KEY_INCIDENT_TRIGGER_TIME, 0L)
        val firedAt = p.getLong(KEY_INCIDENT_FIRED_AT, 0L)
        if (alarmId <= 0L || firedAt <= 0L) return null
        val endedAt = p.getLong(KEY_INCIDENT_ENDED_AT, 0L)
        val autoStopped = p.getBoolean(KEY_INCIDENT_AUTO_STOPPED, false)
        return DirectBootFiredRecord(
            alarmId = alarmId,
            triggerTime = triggerTime,
            firedAt = firedAt,
            endedAt = endedAt,
            autoStopped = autoStopped
        )
    }

    /** Clears the pending Direct Boot incident record only if it matches what was persisted. */
    fun clearPendingFiredIncident(context: Context, alarmId: Long, firedAt: Long) {
        val p = prefs(context)
        if (p.getLong(KEY_INCIDENT_ALARM_ID, -1L) != alarmId ||
            p.getLong(KEY_INCIDENT_FIRED_AT, 0L) != firedAt
        ) {
            return
        }
        p.edit()
            .remove(KEY_INCIDENT_ALARM_ID)
            .remove(KEY_INCIDENT_TRIGGER_TIME)
            .remove(KEY_INCIDENT_FIRED_AT)
            .remove(KEY_INCIDENT_ENDED_AT)
            .remove(KEY_INCIDENT_AUTO_STOPPED)
            .apply()
    }

    /**
     * Reads and clears the pre-unlock ring record kept in device-protected
     * storage so it can be copied into the credential-encrypted incident table
     * once the phone is unlocked.
     */
    fun consumePendingFiredIncident(context: Context): DirectBootFiredRecord? {
        val record = peekPendingFiredIncident(context) ?: return null
        clearPendingFiredIncident(context, record.alarmId, record.firedAt)
        return record
    }

    fun consumeFiredOneShotMarker(context: Context, alarm: Alarm, now: Long): Boolean {
        if (alarm.isRecurringSchedule) return false

        val prefs = prefs(context)
        val firedAlarmId = prefs.getLong(KEY_FIRED_ALARM_ID, -1L)
        val firedTriggerTime = prefs.getLong(KEY_FIRED_TRIGGER_TIME, 0L)
        if (firedAlarmId != alarm.id || firedTriggerTime <= 0L || firedTriggerTime > now) {
            return false
        }

        val matchesPersistedTrigger = alarm.nextTriggerTime <= 0L ||
            alarm.nextTriggerTime == firedTriggerTime ||
            alarm.nextTriggerTime <= now
        if (!matchesPersistedTrigger) return false

        prefs.edit()
            .remove(KEY_FIRED_ALARM_ID)
            .remove(KEY_FIRED_TRIGGER_TIME)
            .remove(KEY_FIRED_AT)
            .apply()
        return true
    }

    fun read(context: Context): DirectBootAlarmSnapshot? = snapshotFrom(prefs(context))

    private fun snapshotFrom(prefs: SharedPreferences): DirectBootAlarmSnapshot? {
        val alarmId = prefs.getLong(KEY_ALARM_ID, -1L)
        val triggerTime = prefs.getLong(KEY_TRIGGER_TIME, 0L)
        if (alarmId <= 0L || triggerTime <= 0L) return null

        return DirectBootAlarmSnapshot(
            alarmId = alarmId,
            triggerTime = triggerTime,
            label = prefs.getString(KEY_LABEL, "").orEmpty(),
            timeLabel = prefs.getString(KEY_TIME_LABEL, "").orEmpty(),
            playDefaultSound = prefs.getBoolean(KEY_PLAY_DEFAULT_SOUND, true),
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION_ENABLED, true),
            updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L),
            timezonePolicy = prefs.getString(
                KEY_TIMEZONE_POLICY,
                Alarm.TIMEZONE_POLICY_LOCAL
            ).orEmpty(),
            fixedTimezoneId = prefs.getString(KEY_FIXED_TIMEZONE_ID, "").orEmpty(),
            schemaVersion = prefs.getInt(
                KEY_SCHEMA_VERSION,
                DirectBootAlarmSnapshot.CURRENT_SCHEMA_VERSION
            )
        )
    }

    private fun write(context: Context, snapshot: DirectBootAlarmSnapshot) =
        put(prefs(context).edit(), snapshot).apply()

    private fun put(edit: SharedPreferences.Editor, snapshot: DirectBootAlarmSnapshot) =
        edit.putInt(KEY_SCHEMA_VERSION, snapshot.schemaVersion)
            .putLong(KEY_ALARM_ID, snapshot.alarmId)
            .putLong(KEY_TRIGGER_TIME, snapshot.triggerTime)
            .putString(KEY_LABEL, snapshot.label)
            .putString(KEY_TIME_LABEL, snapshot.timeLabel)
            .putBoolean(KEY_PLAY_DEFAULT_SOUND, snapshot.playDefaultSound)
            .putBoolean(KEY_VIBRATION_ENABLED, snapshot.vibrationEnabled)
            .putLong(KEY_UPDATED_AT, snapshot.updatedAt)
            .putString(KEY_TIMEZONE_POLICY, snapshot.timezonePolicy)
            .putString(KEY_FIXED_TIMEZONE_ID, snapshot.fixedTimezoneId)

    private fun scheduleFallback(
        context: Context,
        snapshot: DirectBootAlarmSnapshot,
        ringAt: Long,
        afterRestart: Boolean = false
    ) {
        val protectedContext = protectedContext(context)
        val alarmManager = protectedContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val operation = DirectBootAlarmReceiver.pendingIntent(
            protectedContext,
            snapshot,
            afterRestart = afterRestart
        ) ?: return

        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(ringAt, showIntent(protectedContext)),
                operation
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "setAlarmClock denied during Direct Boot; using exact fallback", e)
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    ringAt,
                    operation
                )
            } catch (fallback: Exception) {
                Log.e(TAG, "Direct-Boot exact fallback also failed", fallback)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Direct-Boot alarm registration failed", e)
        }
    }

    private fun showIntent(context: Context): PendingIntent {
        val snapshot = read(context)
        val launch = DirectBootAlarmActivity.intent(
            context = context,
            alarmId = snapshot?.alarmId ?: -1L,
            timeLabel = snapshot?.timeLabel.orEmpty()
        )
        return PendingIntent.getActivity(
            context,
            DIRECT_BOOT_SHOW_REQUEST_CODE,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun prefs(context: Context) = protectedContext(context).getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private fun ringingPrefs(context: Context) = protectedContext(context).getSharedPreferences(
        RINGING_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private fun protectedContext(context: Context): Context {
        return context.applicationContext.createDeviceProtectedStorageContext()
    }
}
