package com.sysadmindoc.alarmclock.data.local

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The next alarm is the soonest stored trigger still ahead. One whose stored
 * time already passed (ringing, a late inexact delivery, a failed re-arm)
 * never wins over the real next one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class NextAlarmQueryTest {

    private lateinit var database: AlarmDatabase
    private lateinit var repository: AlarmRepository

    private val now = System.currentTimeMillis()
    private val stale = Alarm(id = 1L, hour = 6, minute = 0, isEnabled = true, nextTriggerTime = now - 10 * 60_000L)
    private val ahead = Alarm(id = 2L, hour = 7, minute = 0, isEnabled = true, nextTriggerTime = now + 60 * 60_000L)
    private val later = Alarm(id = 3L, hour = 8, minute = 0, isEnabled = true, nextTriggerTime = now + 2 * 60 * 60_000L)
    private val off = Alarm(id = 4L, hour = 6, minute = 30, isEnabled = false, nextTriggerTime = now + 30 * 60_000L)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AlarmDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = AlarmRepository(database.alarmDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a stored time already behind us loses to the one ahead`() = runTest {
        listOf(later, stale, ahead, off).forEach { database.alarmDao().insert(it) }

        assertEquals(listOf(stale.id, ahead.id, later.id), database.alarmDao().getArmedAlarms().map { it.id })
        assertEquals(ahead.id, repository.getNextAlarm()?.id)
        assertEquals(ahead.id, repository.observeNextAlarm().first()?.id)
    }

    @Test
    fun `only past times means there is no next alarm`() = runTest {
        database.alarmDao().insert(stale)

        assertNull(repository.getNextAlarm())
        assertNull(repository.observeNextAlarm().first())
    }

    @Test
    fun `the pick is made fresh each time the list is read`() {
        val armed = listOf(stale, ahead, later)

        assertEquals(stale, AlarmRepository.nextOf(armed, stale.nextTriggerTime - 1))
        assertEquals(ahead, AlarmRepository.nextOf(armed, now))
        assertEquals(later, AlarmRepository.nextOf(armed, ahead.nextTriggerTime))
    }
}
