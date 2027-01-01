package com.sysadmindoc.alarmclock.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmIncidentEventDao {
    @Insert
    suspend fun insert(event: AlarmIncidentEvent): Long

    /** All or nothing, so a restore can't stop halfway. */
    @Insert
    suspend fun insertAll(events: List<AlarmIncidentEvent>)

    @Query("SELECT * FROM alarm_incident_events")
    suspend fun getAll(): List<AlarmIncidentEvent>

    /** Empties the table and returns the rows it held, for [insertAll] to put back. */
    @Transaction
    suspend fun takeAll(): List<AlarmIncidentEvent> = getAll().also { deleteAll() }

    @Query("SELECT * FROM alarm_incident_events ORDER BY eventAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 25): Flow<List<AlarmIncidentEvent>>

    @Query("SELECT * FROM alarm_incident_events ORDER BY eventAt DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 25): List<AlarmIncidentEvent>

    /**
     * Count incidents of a given [type] for a specific alarm occurrence. The
     * fire watchdog adds the `BROADCAST` and `FOREGROUND_SERVICE` counts for
     * `(alarmId, scheduledAt)`, and zero of both means the fire never reached
     * the alarm.
     */
    @Query(
        "SELECT COUNT(*) FROM alarm_incident_events " +
            "WHERE alarmId = :alarmId AND scheduledAt = :scheduledAt AND type = :type"
    )
    suspend fun countByOccurrenceAndType(alarmId: Long, scheduledAt: Long, type: String): Int

    /** Count incidents for one alarm occurrence whose reason is one of [reasonCodes]. */
    @Query(
        "SELECT COUNT(*) FROM alarm_incident_events " +
            "WHERE alarmId = :alarmId AND scheduledAt = :scheduledAt AND reasonCode IN (:reasonCodes)"
    )
    suspend fun countByOccurrenceAndReasons(
        alarmId: Long,
        scheduledAt: Long,
        reasonCodes: List<String>
    ): Int

    @Query("DELETE FROM alarm_incident_events WHERE eventAt < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)

    /**
     * Keeps the last [maxRows] scheduling rows and the last [maxRows] others,
     * in the order they were written. By `eventAt`, a clock that had been ahead
     * left rows nothing could push out, and each new row was deleted as soon as
     * it was written. Counted together, setting fifty alarms again pushed out
     * the rows that say one had just rung, and the fire watchdog rang it twice.
     */
    @Query(
        """
        DELETE FROM alarm_incident_events
        WHERE id NOT IN (
            SELECT id FROM alarm_incident_events WHERE type = 'SCHEDULE'
            ORDER BY id DESC LIMIT :maxRows
        ) AND id NOT IN (
            SELECT id FROM alarm_incident_events WHERE type != 'SCHEDULE'
            ORDER BY id DESC LIMIT :maxRows
        )
        """
    )
    suspend fun trimToLatest(maxRows: Int)

    @Query("DELETE FROM alarm_incident_events")
    suspend fun deleteAll()
}
