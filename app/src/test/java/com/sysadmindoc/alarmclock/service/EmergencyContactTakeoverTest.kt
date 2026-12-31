package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.worker.GuardianCountdown
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

/**
 * Two alarms close together: the second takes over the ringing, the person
 * gets up and dismisses it, and the first one's emergency contact was still
 * texted and called.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmergencyContactTakeoverTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val due = System.currentTimeMillis()
    private lateinit var service: AlarmService

    private val withContact = Alarm(
        id = 1L,
        hour = 7,
        minute = 0,
        label = "First",
        guardianEnabled = true,
        guardianPhone = "+15555550100",
        guardianDelaySec = 600
    )
    private val without = Alarm(id = 2L, hour = 7, minute = 1, label = "Second")
    private val otherContact =
        withContact.copy(id = 3L, label = "Third", guardianPhone = "+15555550199", guardianDelaySec = 1_200)

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build()
        )
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        AlarmService.createNotificationChannels(context)
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        listOf(withContact, without, otherContact).forEach { coEvery { alarms.getById(it.id) } returns it }
        // Not created: onCreate asks Hilt for what is handed over here.
        service = Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = mockk(relaxed = true)
            it.eventRepository = mockk(relaxed = true)
            it.alarmIncidentRepository = mockk(relaxed = true)
            it.preferencesManager = preferences
            it.webhookService = mockk(relaxed = true)
            it.homeAssistantClient = mockk(relaxed = true)
            it.wearNextAlarmBridge = mockk(relaxed = true)
            it.dismissActionExecutor = mockk(relaxed = true)
            it.weatherRepository = mockk(relaxed = true)
            it.calendarRepository = mockk(relaxed = true)
        }
    }

    @After
    fun tearDown() {
        service.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun `the rest of the wait moves to the alarm that took over`() {
        ring(withContact)
        await("the contact's wait never started") { waiting(1L) != null }
        val alertAt = waiting(1L)!!.nextScheduleTimeMillis

        ring(without)
        await("the first alarm still alerts its contact") { waiting(1L) == null }
        await("nobody would be alerted any more") { waiting(2L) != null }

        assertEquals(alertAt.toDouble(), waiting(2L)!!.nextScheduleTimeMillis.toDouble(), 2_000.0)
    }

    @Test
    fun `dismissing the alarm that took over calls it off`() {
        ring(withContact)
        await("the contact's wait never started") { waiting(1L) != null }
        ring(without)
        await("the wait never moved") { waiting(2L) != null }

        service.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(context, 2L, due, "fire-2"), 0, 3)

        await("the contact is still alerted after the dismissal") { waiting(2L) == null }
        assertNull(waiting(1L))
    }

    @Test
    fun `so does snoozing it by hand`() {
        ring(withContact)
        await("the contact's wait never started") { waiting(1L) != null }
        ring(without)
        await("the wait never moved") { waiting(2L) != null }

        service.onStartCommand(
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_SNOOZE)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 2L)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, due)
                .putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, "fire-2"),
            0,
            3
        )

        await("the contact is still alerted after the snooze") { waiting(2L) == null }
    }

    @Test
    fun `an alarm with a contact of its own keeps its own wait`() {
        ring(withContact)
        await("the contact's wait never started") { waiting(1L) != null }

        ring(otherContact)
        await("the first alarm still alerts its contact") { waiting(1L) == null }
        await("the second alarm's own wait never started") { waiting(3L) != null }

        assertTrue("guardian_owner_3" in waiting(3L)!!.tags)
    }

    @Test
    fun `a third alarm takes the first one's contact along`() = runTest {
        GuardianCountdown.start(context, withContact)
        val alertAt = waiting(1L)!!.nextScheduleTimeMillis

        handOver(1L, 2L)
        handOver(2L, 4L)

        assertNull(waiting(1L))
        assertNull(waiting(2L))
        assertTrue("guardian_owner_1" in waiting(4L)!!.tags)
        assertEquals(alertAt.toDouble(), waiting(4L)!!.nextScheduleTimeMillis.toDouble(), 2_000.0)
    }

    @Test
    fun `a new alarm that is over already leaves nothing waiting`() = runTest {
        GuardianCountdown.start(context, withContact)

        handOver(1L, 2L, stillRinging = false)

        assertNull(waiting(1L))
        assertNull(waiting(2L))
    }

    @Test
    fun `starting a test alarm ends the wait, the person is plainly up`() = runTest {
        GuardianCountdown.start(context, withContact)

        handOver(1L, null)

        assertNull(waiting(1L))
    }

    private suspend fun handOver(from: Long, to: Long?, stillRinging: Boolean = true) =
        GuardianCountdown.handOver(
            context,
            from,
            to,
            alarmById = { id -> listOf(withContact, without, otherContact).firstOrNull { it.id == id } },
            stillRinging = { stillRinging }
        )

    private fun ring(alarm: Alarm) {
        service.onStartCommand(
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_START_ALARM)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, due)
                .putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, "fire-${alarm.id}"),
            0,
            alarm.id.toInt()
        )
    }

    private fun waiting(alarmId: Long): WorkInfo? = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(GuardianCountdown.uniqueName(alarmId)).get()
        .firstOrNull { it.state == WorkInfo.State.ENQUEUED }

    private fun await(failure: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(failure, done())
    }
}
