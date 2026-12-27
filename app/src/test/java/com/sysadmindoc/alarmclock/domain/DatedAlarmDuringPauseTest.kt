package com.sysadmindoc.alarmclock.domain

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import com.sysadmindoc.alarmclock.worker.HeldAlarmWorker
import io.mockk.slot
import io.mockk.verify
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * "Pause alarms" switched a one-time alarm off when its date fell inside the
 * pause, so ending the pause early left Thursday's flight alarm silent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "en-rUS")
class DatedAlarmDuringPauseTest {

    private lateinit var context: Context
    private lateinit var harness: SchedulerHarness
    private val date = LocalDate.now().plusDays(3)
    private val flight = Alarm(id = 7L, hour = 5, minute = 40, label = "Flight", specificDate = date.toString())

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        harness = SchedulerHarness(context)
    }

    @After
    fun tearDown() {
        HeldByPause.release(context, flight.id)
        harness.close()
    }

    private fun millis(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** What Settings does: store the end of the pause, then set every alarm again. */
    private suspend fun pauseUntil(end: Long) {
        harness.settings = AppSettings(pauseUntilMillis = end)
        harness.scheduler.rescheduleAll(forceRecalculate = true)
    }

    private fun armedCount() = shadowOf(
        context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
    ).scheduledAlarms.count { it.alarmClockInfo != null }

    private fun notice(id: Long = flight.id): Notification? = shadowOf(
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    ).getNotification(HeldByPause.noticeTag(id), HeldByPause.NOTICE_ID)

    /** An alarm due in this minute or the next, held by a pause, whose time then goes by. */
    private suspend fun heldAlarmWhoseTimePassed(alarm: Alarm): Alarm {
        harness.save(alarm)
        pauseUntil(millis(LocalDate.now().plusDays(7).atStartOfDay()))
        val past = LocalDateTime.now().minusHours(1).truncatedTo(ChronoUnit.MINUTES)
        val row = harness.rows.getValue(alarm.id).copy(
            specificDate = past.toLocalDate().toString(), hour = past.hour, minute = past.minute
        )
        harness.rows[alarm.id] = row
        HeldByPause.hold(context, alarm.id, millis(past))
        return row
    }

    private suspend fun runWorker(id: Long) = TestListenableWorkerBuilder<HeldAlarmWorker>(context)
        .setInputData(workDataOf(HeldAlarmWorker.KEY_ALARM_ID to id))
        .setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(c: Context, name: String, params: WorkerParameters) =
                HeldAlarmWorker(c, params, harness.scheduler)
        })
        .build()
        .doWork()

    @Test
    fun `a pause past its date leaves the alarm on with nothing set`() = runBlocking {
        harness.save(flight)
        assertEquals(1, armedCount())

        pauseUntil(millis(date.plusDays(4).atStartOfDay()))

        val row = harness.rows.getValue(flight.id)
        assertTrue("the pause switched the alarm off", row.isEnabled)
        assertEquals(0L, row.nextTriggerTime)
        assertEquals("it would ring during the pause", 0, armedCount())
        assertNull(notice())
        assertEquals(millis(date.atTime(5, 40)), HeldByPause.dueAt(context, flight.id))
    }

    @Test
    fun `ending the pause early sets the alarm for its date`() = runBlocking {
        harness.save(flight)
        pauseUntil(millis(date.plusDays(4).atStartOfDay()))

        pauseUntil(0L)

        assertTrue(harness.rows.getValue(flight.id).isEnabled)
        assertEquals(date.atTime(5, 40), harness.ring(flight.id))
        assertEquals(1, armedCount())
        assertEquals("nothing is left to settle", 0L, HeldByPause.dueAt(context, flight.id))
    }

    @Test
    fun `a shorter pause sets it again too`() = runBlocking {
        harness.save(flight)
        pauseUntil(millis(date.plusDays(4).atStartOfDay()))

        pauseUntil(millis(LocalDate.now().plusDays(1).atStartOfDay()))

        assertEquals(date.atTime(5, 40), harness.ring(flight.id))
    }

    @Test
    fun `work waits for the date and is replaced, not repeated`() = runBlocking {
        harness.save(flight)
        pauseUntil(millis(date.plusDays(4).atStartOfDay()))

        val request = slot<OneTimeWorkRequest>()
        verify {
            harness.workManager.enqueueUniqueWork(
                HeldAlarmWorker.uniqueName(flight.id), ExistingWorkPolicy.REPLACE, capture(request)
            )
        }
        val runsAt = System.currentTimeMillis() + request.captured.workSpec.initialDelay
        val due = millis(date.atTime(5, 40))
        assertTrue("runs at $runsAt, due $due", runsAt in due - 60_000L..due + 60_000L)
        assertEquals(flight.id, request.captured.workSpec.input.getLong(HeldAlarmWorker.KEY_ALARM_ID, 0L))
    }

    @Test
    fun `a date that passes during the pause switches it off and says which one`() = runBlocking {
        val row = heldAlarmWhoseTimePassed(flight)

        assertEquals(ListenableWorker.Result.success(), runWorker(flight.id))

        assertFalse(harness.rows.getValue(flight.id).isEnabled)
        assertEquals(0L, HeldByPause.dueAt(context, flight.id))
        val text = notice()!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.startsWith("Flight was set for "))
        assertTrue(text, text.contains(row.minute.toString().padStart(2, '0')))
        assertTrue(text, text.endsWith("while alarms were paused. It’s switched off now."))
    }

    @Test
    fun `a restart after the date settles it the same way`() = runBlocking {
        heldAlarmWhoseTimePassed(flight)

        harness.scheduler.rescheduleAll()

        assertFalse(harness.rows.getValue(flight.id).isEnabled)
        assertTrue(notice() != null)
    }

    @Test
    fun `work that runs before the date changes nothing`() = runBlocking {
        harness.save(flight)
        pauseUntil(millis(date.plusDays(4).atStartOfDay()))

        runWorker(flight.id)

        assertTrue(harness.rows.getValue(flight.id).isEnabled)
        assertTrue(HeldByPause.dueAt(context, flight.id) > 0L)
        assertNull(notice())
    }

    @Test
    fun `hidden labels stay out of the notice`() = runBlocking {
        heldAlarmWhoseTimePassed(flight)
        harness.settings = harness.settings.copy(hideAlarmLabelsOnPublicSurfaces = true)

        runWorker(flight.id)

        val text = notice()!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertFalse(text, text.contains("Flight"))
    }

    @Test
    fun `the calendar alarm goes off without a notice`() = runBlocking {
        val meeting = flight.copy(profileName = CalendarAutoAlarmWorker.AUTO_PROFILE)
        heldAlarmWhoseTimePassed(meeting)

        runWorker(meeting.id)

        assertFalse(harness.rows.getValue(meeting.id).isEnabled)
        assertNull(notice())
    }

    @Test
    fun `switching it off or deleting it forgets the hold`() = runBlocking {
        harness.save(flight)
        pauseUntil(millis(date.plusDays(4).atStartOfDay()))

        harness.scheduler.cancel(flight.id)

        assertEquals(0L, HeldByPause.dueAt(context, flight.id))
        verify { harness.workManager.cancelUniqueWork(HeldAlarmWorker.uniqueName(flight.id)) }
    }

    @Test
    fun `an alarm with no date still moves to the first ring after the pause`() = runBlocking {
        harness.save(flight.copy(specificDate = ""))
        val end = LocalDate.now().plusDays(5)

        pauseUntil(millis(end.atStartOfDay()))

        assertEquals(end.atTime(LocalTime.of(5, 40)), harness.ring(flight.id))
        assertEquals(0L, HeldByPause.dueAt(context, flight.id))
    }

    @Test
    fun `a dated alarm whose day is simply over is switched off without a notice`() = runBlocking {
        harness.rows[flight.id] = flight.copy(specificDate = LocalDate.now().minusDays(1).toString())

        harness.scheduler.rescheduleAll()

        assertFalse(harness.rows.getValue(flight.id).isEnabled)
        assertNull(notice())
    }
}
