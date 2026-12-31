package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.receiver.AlarmReceiver
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import io.mockk.coEvery
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * After a boot, an alarm that came due while the phone was off was moved on to
 * its next day or switched off without a word, and a ring the restart cut off
 * never came back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class RestartCatchUpTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val history = mutableListOf<AlarmEvent>()
    private val now = System.currentTimeMillis()
    private lateinit var phone: SchedulerHarness
    private lateinit var catchUp: RestartCatchUp

    @Before
    fun setUp() {
        phone = SchedulerHarness(context)
        val events = mockk<AlarmEventRepository>()
        coEvery { events.record(any()) } answers { history += firstArg<AlarmEvent>(); 1L }
        catchUp = RestartCatchUp(
            context = context,
            repository = phone.repository,
            eventRepository = events,
            incidentRepository = mockk(relaxed = true),
            preferencesManager = phone.preferencesManager,
            scheduler = phone.scheduler
        )
    }

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
        AlarmRuntimeState.forgetRingCutOffByRestart(context)
        DirectBootAlarmCache.clear(context)
        phone.close()
    }

    @Test
    fun `an alarm a minute or a quarter of an hour late rings once`() = runTest {
        for ((id, minutesLate) in listOf(1L to 1, 2L to 14)) {
            phone.rows.clear()
            cancelRings()
            val alarm = dueAt(id, now - minutesLate * MINUTE)

            restart()
            boot()
            boot()

            val ring = rings().single()
            assertEquals(id, ring.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, 0L))
            assertEquals(alarm.nextTriggerTime, ring.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L))
            assertTrue("switched off before it rang", phone.rows.getValue(id).isEnabled)
        }
        assertEquals(emptyList<AlarmEvent>(), history)
        assertNull(notice())
    }

    @Test
    fun `later than that it goes into the history with one notice`() = runTest {
        for ((id, late) in listOf(1L to 16 * MINUTE, 2L to 3 * HOUR)) {
            phone.rows.clear()
            history.clear()
            notifications.cancelAll()
            dueAt(id, now - late, label = "Bins")

            restart()
            boot()
            boot()

            assertEquals(emptyList<Intent>(), rings())
            val event = history.single()
            assertEquals(AlarmEvent.ACTION_MISSED, event.action)
            assertEquals(now - late, event.scheduledTime)
            assertEquals("listed at the time it was due", now - late, event.firedAt)
            assertEquals("nobody took that long to answer", 0L, event.responseTimeMs)
            assertEquals(1, notifications.activeNotifications.size)
            assertTrue(notice()!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("Bins at "))
            assertEquals(
                "tapping it says what happened",
                "acx://navigate/alarm_help",
                shadowOf(notice()!!.contentIntent).savedIntent.dataString
            )
            assertFalse("a one-time alarm is done", phone.rows.getValue(id).isEnabled)
        }
    }

    @Test
    fun `past a day it's no longer news`() = runTest {
        dueAt(1L, now - 24 * HOUR - MINUTE)

        restart()
        boot()

        assertEquals(emptyList<Intent>(), rings())
        assertEquals(emptyList<AlarmEvent>(), history)
        assertNull(notice())
    }

    @Test
    fun `a missed repeating alarm is set for its next day`() = runTest {
        dueAt(1L, now - 3 * HOUR, days = DayOfWeek.entries.toSet())

        restart()
        boot()

        assertEquals(1, history.size)
        val row = phone.rows.getValue(1L)
        assertTrue(row.isEnabled)
        assertEquals(phone.calculator.calculate(row), row.nextTriggerTime)
    }

    @Test
    fun `two late alarms give one ring and one notice`() = runTest {
        dueAt(1L, now - 10 * MINUTE, label = "First")
        dueAt(2L, now - 5 * MINUTE, label = "Second")
        dueAt(3L, now - 2 * HOUR, label = "Early")

        restart()
        boot()

        assertEquals(2L, rings().single().getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, 0L))
        assertEquals(listOf(3L, 1L), history.map { it.alarmId })
        val text = notice()!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.startsWith("Early at ") && ", First at " in text && "Second" !in text)
    }

    @Test
    fun `an alarm that already ended or already rang before the unlock stays quiet`() = runTest {
        val ended = dueAt(1L, now - 5 * MINUTE)
        AlarmRuntimeState.setLastEndedOccurrence(context, 1L, ended.nextTriggerTime)
        val rang = dueAt(2L, now - 4 * MINUTE, days = DayOfWeek.entries.toSet())
        DirectBootAlarmCache.recordFired(context, 2L, rang.nextTriggerTime, now - MINUTE)

        restart()
        boot()

        assertEquals(emptyList<Intent>(), rings())
        assertEquals(emptyList<AlarmEvent>(), history)
        assertNull(notice())
    }

    @Test
    fun `without a restart nothing is caught up`() = runTest {
        dueAt(1L, now - 5 * MINUTE)

        assertNull(catchUp.run())

        assertEquals(emptyList<Intent>(), rings())
        assertTrue(phone.rows.getValue(1L).isEnabled)
    }

    @Test
    fun `a ring the restart cut off comes back as the same ring`() = runTest {
        val days = DayOfWeek.entries.toSet()
        for ((id, alarm) in listOf(
            1L to dueAt(1L, now - 20 * MINUTE),
            2L to dueAt(2L, now - 20 * MINUTE).copy(specificDate = today()),
            3L to dueAt(3L, now - 20 * MINUTE, days = days)
        )) {
            phone.rows.clear()
            phone.rows[id] = alarm
            cancelRings()
            AlarmRuntimeState.setSnoozeCount(context, id, 2)
            ringing(id, startedAt = now - 20 * MINUTE, refires = 1)

            restart()
            boot()
            boot()

            val ring = rings().single()
            assertEquals(id, ring.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, 0L))
            assertEquals("fire-$id", ring.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID))
            assertEquals(alarm.nextTriggerTime, ring.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L))
            assertEquals(1, ring.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, 0))
            assertEquals(now - 20 * MINUTE, ring.getLongExtra(AlarmService.EXTRA_RING_STARTED_AT, 0L))
            assertEquals(2, AlarmRuntimeState.snoozeCount(context, id))
            assertTrue("switched off before it rang", phone.rows.getValue(id).isEnabled)
        }
        assertEquals(emptyList<AlarmEvent>(), history)
    }

    @Test
    fun `restarting over and over doesn't stretch the hour`() = runTest {
        dueAt(1L, now - 50 * MINUTE)
        ringing(1L, startedAt = now - 50 * MINUTE)
        restart()
        boot()
        // What the service writes when that ring starts.
        val again = rings().single()
        cancelRings()
        ringing(1L, startedAt = again.getLongExtra(AlarmService.EXTRA_RING_STARTED_AT, 0L))

        restart()
        RestartCatchUp.markOwed(context)
        assertNull(catchUp.run(now + 11 * MINUTE))

        assertEquals(emptyList<Intent>(), rings())
        val event = history.single()
        assertEquals(now - 50 * MINUTE, event.firedAt)
        assertNotNull(notice())
    }

    @Test
    fun `a ring that was dismissed or snoozed, or whose alarm is gone, stays gone`() = runTest {
        dueAt(1L, now - 5 * MINUTE)
        ringing(1L, startedAt = now - 5 * MINUTE)
        AlarmRuntimeState.clear(context, 1L)
        phone.scheduler.handleAlarmFired(1L, now - 5 * MINUTE)
        restart()
        boot()
        assertEquals("dismissed", emptyList<Intent>(), rings())

        val snoozed = dueAt(2L, now - 5 * MINUTE)
        ringing(2L, startedAt = now - 5 * MINUTE)
        AlarmRuntimeState.clearActiveRing(context, 2L)
        phone.scheduler.scheduleSnoozeAt(snoozed, now + 4 * MINUTE)
        restart()
        boot()
        assertEquals("snoozed", emptyList<Intent>(), rings())
        assertEquals(now + 4 * MINUTE, phone.rows.getValue(2L).nextTriggerTime)

        ringing(3L, startedAt = now - 5 * MINUTE)
        restart()
        boot()
        assertEquals("deleted", emptyList<Intent>(), rings())
        assertNull(AlarmRuntimeState.ringCutOffByRestart(context))
        assertEquals(emptyList<AlarmEvent>(), history)
        assertNull(notice())
    }

    @Test
    fun `a ring moved ahead and missed leaves the alarm's own time that day`() = runTest {
        val own = dueAt(1L, now + 90 * MINUTE, days = DayOfWeek.entries.toSet())
        val moved = now - 30 * MINUTE
        val row = own.copy(nextTriggerTime = moved)
            .withOneOffRing(clock(moved), clock(own.nextTriggerTime).toLocalDate())
        phone.rows[1L] = row
        ArmedOccurrences.set(
            context, 1L, ArmedOccurrences.Record(moved, own.nextTriggerTime, ZoneId.systemDefault().id)
        )

        restart()
        boot()

        assertEquals(emptyList<Intent>(), rings())
        assertEquals("it says the changed ring was missed", moved, history.single().scheduledTime)
        assertEquals(clock(own.nextTriggerTime).withSecond(0).withNano(0), phone.ring(1L))
        assertEquals("", phone.rows.getValue(1L).oneOffRingAt)
    }

    @Test
    fun `stopping it before the unlock counts, unless it takes a challenge to stop`() = runTest {
        for ((id, challenge, comesBack) in listOf(Triple(1L, "NONE", 0), Triple(2L, "MATH", 1))) {
            val alarm = dueAt(id, now - 10 * MINUTE).copy(challengeType = challenge)
            phone.rows[id] = alarm
            ringing(id, startedAt = now - 10 * MINUTE)
            DirectBootAlarmCache.saveRinging(context, alarm, alarm.nextTriggerTime, now - 10 * MINUTE)
            restart()
            DirectBootAlarmCache.recordFired(context, id, alarm.nextTriggerTime, now - MINUTE)
            DirectBootAlarmCache.recordFiredEnded(context, id, now, autoStopped = false)

            boot()

            assertEquals(challenge, comesBack, rings().size)
            assertEquals(challenge, comesBack == 1, phone.rows.getValue(id).isEnabled)
        }
        assertEquals(emptyList<AlarmEvent>(), history)
    }

    @Test
    fun `a ring from this start of the phone is left alone`() = runTest {
        dueAt(1L, now - 2 * MINUTE)
        restart()
        ringing(1L, startedAt = now - 2 * MINUTE)
        AlarmService.activeAlarm.set(
            AlarmService.Companion.ActiveAlarmSnapshot(1L, now - 2 * MINUTE, "fire-1")
        )

        boot()

        assertEquals(emptyList<Intent>(), rings())
        assertEquals(1L, AlarmRuntimeState.readActiveRing(context)?.alarmId)
        assertEquals(emptyList<AlarmEvent>(), history)
    }

    private fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime()

    private fun dueAt(id: Long, at: Long, label: String = "", days: Set<DayOfWeek> = emptySet()): Alarm {
        val clock = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        return Alarm(
            id = id,
            hour = clock.hour,
            minute = clock.minute,
            label = label,
            repeatDays = days,
            nextTriggerTime = at
        ).also { phone.rows[id] = it }
    }

    private fun today() = Instant.ofEpochMilli(now - 20 * MINUTE).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun ringing(id: Long, startedAt: Long, refires: Int = 0) = AlarmRuntimeState.setActiveRing(
        context = context,
        alarmId = id,
        scheduledAt = phone.rows[id]?.nextTriggerTime ?: startedAt,
        fireId = "fire-$id",
        wakeConfirmRefireCount = refires,
        startedAtMillis = startedAt
    )

    private fun restart() {
        val resolver = context.contentResolver
        val boots = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0)
        Settings.Global.putInt(resolver, Settings.Global.BOOT_COUNT, boots + 1)
        RestartCatchUp.markOwed(context)
    }

    /** What the boot work does. */
    private suspend fun boot() {
        val ringsAgain = catchUp.run()
        phone.scheduler.rescheduleAllInBatches(leaveAlone = ringsAgain)
    }

    private fun lateRings() = shadowOf(alarmManager).scheduledAlarms.filter {
        val intent = shadowOf(it.operation).savedIntent
        intent.component?.className == AlarmReceiver::class.java.name &&
            intent.hasExtra(AlarmService.EXTRA_RING_STARTED_AT)
    }

    private fun rings(): List<Intent> = lateRings().map {
        assertNotNull("the strongest call AlarmManager has", it.alarmClockInfo)
        assertTrue("it rings now", it.triggerAtMs - System.currentTimeMillis() <= 1_000L)
        shadowOf(it.operation).savedIntent
    }

    private fun cancelRings() = lateRings().forEach { alarmManager.cancel(it.operation!!) }

    private fun notice(): Notification? = shadowOf(notifications).getNotification(RestartCatchUp.NOTICE_ID)

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
