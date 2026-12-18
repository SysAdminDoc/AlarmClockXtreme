package com.sysadmindoc.alarmclock.receiver

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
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
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The wake-up check follows the ring that just ended, not the next one.
 * Skipping the next ring from the notification, the tile or the watch used
 * to cancel a check that was still counting down, so "Still awake?" never
 * came for the ring the user had just dismissed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SkipKeepsWakeCheckTest {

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
        ids.forEach {
            WakeConfirmReceiver.cancel(context, it)
            AlarmRuntimeState.clear(context, it)
        }
    }

    private fun <T> await(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        val deadline = System.currentTimeMillis() + 10_000L
        while (!job.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.currentTimeMillis() < deadline) { "timed out waiting for the database" }
            Thread.sleep(10)
        }
        return runBlocking { job.await() }
    }

    @Test
    fun `skipping the next ring leaves a pending wake check in place`() {
        val draft = Alarm(
            hour = 7,
            minute = 0,
            isEnabled = true,
            repeatDays = setOf(DayOfWeek.MONDAY),
            wakeConfirmEnabled = true,
            wakeConfirmDelayMinutes = 3,
            nextTriggerTime = System.currentTimeMillis() + 9 * 60_000L
        )
        val id = await { repository.save(draft) }
        ids += id
        val alarm = draft.copy(id = id)
        WakeConfirmReceiver.schedule(context, alarm, "fire-skip", scheduledAt = 1_000L, refireCount = 0)
        assertNotNull(WakeConfirmReceiver.loadPending(context, id))

        SkipNextReceiver().onReceive(
            context,
            Intent(context, SkipNextReceiver::class.java)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, id)
        )

        val deadline = System.currentTimeMillis() + 10_000L
        while (await { repository.getById(id) }!!.nextTriggerTime == alarm.nextTriggerTime) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for the skip" }
            Thread.sleep(20)
        }
        val pending = WakeConfirmReceiver.loadPending(context, id)
        assertNotNull("the skip cancelled the wake check", pending)
        assertEquals("fire-skip", pending!!.fireId)
    }
}
