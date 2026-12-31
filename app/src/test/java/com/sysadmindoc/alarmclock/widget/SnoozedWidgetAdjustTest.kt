package com.sysadmindoc.alarmclock.widget

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.receiver.SnoozeCountdownReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import dagger.hilt.android.EntryPointAccessors
import io.mockk.mockk
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Issues #67 and #68: the widget's minus and plus buttons move the next
 * alarm, and for a snoozed one that meant moving its snoozed ring. A plain
 * alarm kept its countdown to the old time, and an alarm that needs a
 * challenge to stop could be pushed out of the way without solving it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SnoozedWidgetAdjustTest {

    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private val ids = mutableListOf<Long>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        repository = EntryPointAccessors.fromApplication(
            context,
            AlarmClockApp.AppEntryPoint::class.java
        ).alarmRepository()
        clearFirstLaunchAlarm()
    }

    /**
     * The widget acts on whichever alarm is next, and a fresh install seeds a
     * weekday alarm from a background job that races the test's own. Wait for
     * that job, then remove what it added, so the only alarm is the test's.
     */
    private fun clearFirstLaunchAlarm() {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val deadline = System.currentTimeMillis() + 10_000L
        while (!prefs.getBoolean("default_alarm_seeded", false)) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) fail("the first-launch alarm was never seeded")
            Thread.sleep(10)
        }
        await { repository.getAll().forEach { repository.deleteById(it.id) } }
    }

    @After
    fun tearDown() {
        SnoozeCountdownReceiver.cancel(context)
        ids.forEach { AlarmRuntimeState.clear(context, it) }
    }

    /** Runs a database call off the main thread while the main looper keeps turning. */
    private fun <T> await(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        val deadline = System.currentTimeMillis() + 10_000L
        while (!job.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) {
                job.cancel()
                fail("timed out waiting for the database")
            }
            Thread.sleep(10)
        }
        return runBlocking { job.await() }
    }

    private fun snoozedAlarm(challenge: String): Alarm {
        val end = System.currentTimeMillis() + 9 * 60_000L
        val alarm = Alarm(
            hour = 7,
            minute = 0,
            isEnabled = true,
            repeatDays = setOf(DayOfWeek.MONDAY),
            challengeType = challenge,
            nextTriggerTime = end
        )
        val id = await { repository.save(alarm) }
        ids += id
        AlarmRuntimeState.setSnoozeCount(context, id, 1)
        AlarmRuntimeState.setSnoozedUntil(context, id, end)
        SnoozeCountdownReceiver.schedule(context, System.currentTimeMillis(), end, id)
        return alarm.copy(id = id)
    }

    /** The widget's +10 button. */
    private fun tapPlusTen() {
        val parameters = actionParametersOf(ActionParameters.Key<Int>("adjust_minutes") to 10)
        val outcome = await {
            runCatching { AdjustAlarmAction().onAction(context, mockk<GlanceId>(), parameters) }
        }
        // No widget is placed in a test, so only the refresh after the change
        // may fail, and only because the id isn't a real widget's.
        outcome.exceptionOrNull()?.let { error ->
            assertTrue("unexpected failure: $error", error is IllegalArgumentException)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `the widget can't move a snoozed alarm that needs a challenge`() {
        val gated = snoozedAlarm("MATH_HARD")

        tapPlusTen()

        assertEquals(
            context.getString(R.string.snoozed_challenge_refused),
            ShadowToast.getTextOfLatestToast()
        )
        val after = await { repository.getById(gated.id) }!!
        assertEquals(gated.nextTriggerTime, after.nextTriggerTime)
        assertEquals(1, AlarmRuntimeState.snoozeCount(context, gated.id))
    }

    @Test
    fun `moving a snoozed alarm from the widget ends its snooze`() {
        val plain = snoozedAlarm("NONE")

        tapPlusTen()

        val after = await { repository.getById(plain.id) }!!
        assertEquals(plain.nextTriggerTime + 10 * 60_000L, after.nextTriggerTime)
        assertEquals(0, AlarmRuntimeState.snoozeCount(context, plain.id))
        assertEquals(0L, AlarmRuntimeState.snoozedUntil(context, plain.id))
    }

    /** Any pass that worked the ring out again put the old time back. */
    @Test
    fun `a repeating alarm keeps the ten minutes through a full reschedule`() {
        val scheduler = EntryPointAccessors.fromApplication(
            context,
            AlarmClockApp.AppEntryPoint::class.java
        ).alarmScheduler()
        val at = LocalTime.now().plusHours(12)
        val id = await {
            repository.save(Alarm(hour = at.hour, minute = at.minute, repeatDays = DayOfWeek.entries.toSet()))
        }
        ids += id
        await { scheduler.schedule(repository.getById(id)!!) }
        val normal = await { repository.getById(id) }!!.nextTriggerTime

        tapPlusTen()
        await { scheduler.rescheduleAll(forceRecalculate = true) }

        assertEquals(normal + 10 * 60_000L, await { repository.getById(id) }!!.nextTriggerTime)
        await { scheduler.handleAlarmFired(id, firedScheduledAt = normal + 10 * 60_000L) }
        val after = await { repository.getById(id) }!!
        assertEquals("", after.oneOffRingAt)
        assertTrue("the next day, at its own time", after.nextTriggerTime > normal + 12 * 60 * 60_000L)
    }
}
