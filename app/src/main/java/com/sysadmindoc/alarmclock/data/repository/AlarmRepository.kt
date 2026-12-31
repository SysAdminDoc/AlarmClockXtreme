package com.sysadmindoc.alarmclock.data.repository

import com.sysadmindoc.alarmclock.data.local.AlarmDao
import com.sysadmindoc.alarmclock.data.model.Alarm
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlarmRepository @Inject constructor(
    private val dao: AlarmDao
) {
    fun observeAll(): Flow<List<Alarm>> = dao.observeAll()
    fun observeEnabled(): Flow<List<Alarm>> = dao.observeEnabled()
    /**
     * The enabled alarm whose stored trigger is the soonest one still ahead,
     * picked again every time the alarms change. A time already behind us
     * (a ring in progress, a late inexact delivery, a failed re-arm) never
     * wins over the real next one.
     */
    fun observeNextAlarm(): Flow<Alarm?> = dao.observeArmedAlarms()
        .map { armed -> nextOf(armed, System.currentTimeMillis()) }

    suspend fun getById(id: Long): Alarm? = dao.getById(id)
    suspend fun getEnabled(): List<Alarm> = dao.getEnabled()
    /** [observeNextAlarm]'s pick, read once. */
    suspend fun getNextAlarm(): Alarm? = nextOf(dao.getArmedAlarms(), System.currentTimeMillis())
    suspend fun getAll(): List<Alarm> = dao.getAll()

    internal companion object {
        /** [armed] comes soonest first, from [AlarmDao.getArmedAlarms] or [AlarmDao.observeArmedAlarms]. */
        fun nextOf(armed: List<Alarm>, nowMillis: Long): Alarm? =
            armed.firstOrNull { it.nextTriggerTime > nowMillis }
    }

    suspend fun save(alarm: Alarm): Long {
        val sanitized = alarm.sanitized()
        val ordered = if (sanitized.id == 0L && sanitized.sortOrder == 0) {
            sanitized.copy(sortOrder = nextSortOrder())
        } else {
            sanitized
        }
        return dao.insert(ordered)
    }

    suspend fun importDisabledAtomically(alarms: List<Alarm>): List<Long> =
        dao.insertAllWithStableOrder(
            alarms.map {
                it.copy(id = 0L, isEnabled = false, nextTriggerTime = 0L).sanitized()
            }
        )
    suspend fun update(alarm: Alarm) = dao.update(alarm.sanitized())
    suspend fun delete(alarm: Alarm) = dao.delete(alarm)
    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun setEnabled(id: Long, enabled: Boolean, nextTrigger: Long) =
        dao.setEnabled(id, enabled, nextTrigger)

    suspend fun updateNextTrigger(id: Long, nextTrigger: Long) =
        dao.updateNextTrigger(id, nextTrigger)

    suspend fun updatePausedUntil(id: Long, pausedUntil: Long) =
        dao.updatePausedUntil(id, pausedUntil.coerceAtLeast(0L))

    /** "Change only the next ring". Two empty strings put the alarm back to normal. */
    suspend fun updateOneOffRing(id: Long, ringAt: String, replacesDate: String) =
        dao.updateOneOffRing(id, ringAt, replacesDate)

    suspend fun nextSortOrder(): Int = dao.maxSortOrder() + AlarmDao.SORT_ORDER_STEP

    suspend fun updateSortOrders(idsInOrder: List<Long>) =
        dao.updateSortOrders(idsInOrder)
}
