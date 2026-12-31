package com.sysadmindoc.alarmclock.data.local

import androidx.room.*
import com.sysadmindoc.alarmclock.data.model.Alarm
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmDao {

    @Query("SELECT * FROM alarms ORDER BY sortOrder ASC, hour ASC, minute ASC, id ASC")
    fun observeAll(): Flow<List<Alarm>>

    @Query("SELECT * FROM alarms WHERE isEnabled = 1 ORDER BY nextTriggerTime ASC")
    fun observeEnabled(): Flow<List<Alarm>>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun getById(id: Long): Alarm?

    @Query("SELECT * FROM alarms WHERE isEnabled = 1")
    suspend fun getEnabled(): List<Alarm>

    @Query("SELECT * FROM alarms ORDER BY sortOrder ASC, hour ASC, minute ASC, id ASC")
    suspend fun getAll(): List<Alarm>

    // Every armed alarm, soonest first. The repository picks the next one with
    // a trigger still ahead (AlarmRepository.nextOf), the same way for both, so
    // the "next alarm" surfaces never latch onto a stored time already behind
    // us. A query bound to "now" would never move on by itself as a Flow.
    @Query("SELECT * FROM alarms WHERE isEnabled = 1 AND nextTriggerTime > 0 ORDER BY nextTriggerTime ASC")
    suspend fun getArmedAlarms(): List<Alarm>

    @Query("SELECT * FROM alarms WHERE isEnabled = 1 AND nextTriggerTime > 0 ORDER BY nextTriggerTime ASC")
    fun observeArmedAlarms(): Flow<List<Alarm>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alarm: Alarm): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(alarms: List<Alarm>): List<Long>

    @Update
    suspend fun update(alarm: Alarm)

    @Delete
    suspend fun delete(alarm: Alarm)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE alarms SET isEnabled = :enabled, nextTriggerTime = :nextTrigger WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, nextTrigger: Long)

    @Query("UPDATE alarms SET nextTriggerTime = :nextTrigger WHERE id = :id")
    suspend fun updateNextTrigger(id: Long, nextTrigger: Long)

    @Query("UPDATE alarms SET pausedUntilMillis = :pausedUntil WHERE id = :id")
    suspend fun updatePausedUntil(id: Long, pausedUntil: Long)

    @Query("UPDATE alarms SET oneOffRingAt = :ringAt, oneOffReplacesDate = :replacesDate WHERE id = :id")
    suspend fun updateOneOffRing(id: Long, ringAt: String, replacesDate: String)

    // Moves a stored photo path without writing the rest of the row, so a
    // trigger the scheduler stores meanwhile isn't put back to an older one.
    @Query("UPDATE alarms SET photoMatchUri = :to WHERE photoMatchUri = :from")
    suspend fun replacePhotoMatchUri(from: String, to: String): Int

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM alarms")
    suspend fun maxSortOrder(): Int

    @Query("UPDATE alarms SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: Long, sortOrder: Int)

    @Transaction
    suspend fun updateSortOrders(idsInOrder: List<Long>) {
        idsInOrder.forEachIndexed { index, id ->
            updateSortOrder(id, (index + 1) * SORT_ORDER_STEP)
        }
    }

    @Transaction
    suspend fun insertAllWithStableOrder(alarms: List<Alarm>): List<Long> {
        val start = maxSortOrder()
        return insertAll(
            alarms.mapIndexed { index, alarm ->
                alarm.copy(sortOrder = start + (index + 1) * SORT_ORDER_STEP)
            }
        )
    }

    companion object {
        const val SORT_ORDER_STEP = 1_000
    }
}
