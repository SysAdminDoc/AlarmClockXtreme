package com.sysadmindoc.alarmclock.directboot

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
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
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (triggerTime <= now || alarm.id <= 0L) return false

        val snapshot = snapshotOf(context, alarm, triggerTime, now)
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
        now: Long = System.currentTimeMillis()
    ) {
        if (triggerTime <= now || alarm.id <= 0L) return
        val current = read(context)?.takeIf { it.isSchedulable(now) }
        if (current == null || triggerTime < current.triggerTime) {
            write(context, snapshotOf(context, alarm, triggerTime, now))
        }
    }

    private fun snapshotOf(context: Context, alarm: Alarm, triggerTime: Long, now: Long) =
        DirectBootAlarmSnapshot.fromAlarm(
            alarm = alarm,
            triggerTime = triggerTime,
            timeLabel = formatTriggerTime(context, triggerTime),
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

    fun scheduleCachedAlarm(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val snapshot = read(context)
        if (snapshot?.isSchedulable(now) != true) {
            clear(context)
            return false
        }

        return try {
            scheduleFallback(context, snapshot)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule direct-boot fallback alarm", e)
            false
        }
    }

    fun cancelScheduledFallback(context: Context, alarmId: Long) {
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
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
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
        read(context)?.let { current ->
            if (current.alarmId == alarmId) {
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

    fun read(context: Context): DirectBootAlarmSnapshot? {
        val prefs = prefs(context)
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

    private fun write(context: Context, snapshot: DirectBootAlarmSnapshot) {
        prefs(context).edit()
            .putInt(KEY_SCHEMA_VERSION, snapshot.schemaVersion)
            .putLong(KEY_ALARM_ID, snapshot.alarmId)
            .putLong(KEY_TRIGGER_TIME, snapshot.triggerTime)
            .putString(KEY_LABEL, snapshot.label)
            .putString(KEY_TIME_LABEL, snapshot.timeLabel)
            .putBoolean(KEY_PLAY_DEFAULT_SOUND, snapshot.playDefaultSound)
            .putBoolean(KEY_VIBRATION_ENABLED, snapshot.vibrationEnabled)
            .putLong(KEY_UPDATED_AT, snapshot.updatedAt)
            .putString(KEY_TIMEZONE_POLICY, snapshot.timezonePolicy)
            .putString(KEY_FIXED_TIMEZONE_ID, snapshot.fixedTimezoneId)
            .apply()
    }

    private fun scheduleFallback(context: Context, snapshot: DirectBootAlarmSnapshot) {
        val protectedContext = protectedContext(context)
        val alarmManager = protectedContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val operation = DirectBootAlarmReceiver.pendingIntent(protectedContext, snapshot)
            ?: return

        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(snapshot.triggerTime, showIntent(protectedContext)),
                operation
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "setAlarmClock denied during Direct Boot; using exact fallback", e)
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    snapshot.triggerTime,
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

    private fun protectedContext(context: Context): Context {
        return context.applicationContext.createDeviceProtectedStorageContext()
    }

    private fun formatTriggerTime(context: Context, triggerTime: Long): String =
        AlarmTimeFormatter.format(triggerTime, DateFormat.is24HourFormat(context))
}
