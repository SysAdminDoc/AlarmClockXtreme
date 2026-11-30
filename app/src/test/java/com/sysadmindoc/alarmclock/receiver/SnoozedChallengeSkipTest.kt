package com.sysadmindoc.alarmclock.receiver

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import dagger.hilt.android.EntryPointAccessors
import java.time.DayOfWeek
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
 * Issue #67: Skip on the next-alarm notification, the Quick Settings tile and
 * the watch all land here, and each one ended a snoozed alarm that needs a
 * challenge to stop without the challenge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SnoozedChallengeSkipTest {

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
    }

    @After
    fun tearDown() {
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

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    private fun snoozedAlarm(challenge: String): Alarm {
        val alarm = Alarm(
            hour = 7,
            minute = 0,
            isEnabled = true,
            repeatDays = setOf(DayOfWeek.MONDAY),
            challengeType = challenge,
            nextTriggerTime = System.currentTimeMillis() + 9 * 60_000L
        )
        val id = await { repository.save(alarm) }
        ids += id
        AlarmRuntimeState.setSnoozeCount(context, id, 1)
        return alarm.copy(id = id)
    }

    private fun skip(alarmId: Long) {
        SkipNextReceiver().onReceive(
            context,
            Intent(context, SkipNextReceiver::class.java)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        )
    }

    @Test
    fun `skip refuses a snoozed alarm that needs a challenge`() {
        val gated = snoozedAlarm("MATH_HARD")

        skip(gated.id)

        val refusal = context.getString(R.string.snoozed_challenge_refused)
        waitFor("the refusal toast") { ShadowToast.getTextOfLatestToast() == refusal }
        // Give a skip that slipped through time to land before checking.
        Thread.sleep(300)
        val after = await { repository.getById(gated.id) }!!
        assertTrue(after.isEnabled)
        assertEquals(gated.nextTriggerTime, after.nextTriggerTime)
        assertEquals(1, AlarmRuntimeState.snoozeCount(context, gated.id))
    }

    @Test
    fun `a snoozed alarm without a challenge is still skipped`() {
        val plain = snoozedAlarm("NONE")

        skip(plain.id)

        waitFor("the skip to end the snooze") {
            AlarmRuntimeState.snoozeCount(context, plain.id) == 0
        }
    }
}
