package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

/** Every snooze button, gesture and other app's request reaches the ring through this one command. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SnoozeCutoffRingTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
    private val snoozedTo = CopyOnWriteArrayList<Long>()
    private val reasons = CopyOnWriteArrayList<String>()
    private val incidents = mockk<AlarmIncidentRepository>(relaxed = true)
    private var service: AlarmService? = null

    // A snooze by hand ends the emergency contact's wait, which is a WorkManager job.
    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(
        context,
        Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .setTaskExecutor(SynchronousExecutor())
            .build()
    )

    @After
    fun tearDown() {
        service?.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
        AlarmRuntimeState.clear(context, 1L)
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun `a longer snooze asked for by any path ends at the cutoff`() {
        val cutoff = now.plusMinutes(5)
        val service = ringing(alarmAt(now, cutoff))

        service.onStartCommand(
            command(AlarmService.ACTION_SNOOZE).putExtra(AlarmService.EXTRA_CUSTOM_SNOOZE_MINUTES, 60),
            0,
            2
        )

        await("the alarm was never snoozed") { snoozedTo.isNotEmpty() }
        assertEquals(cutoff.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), snoozedTo.single())
    }

    @Test
    fun `past the cutoff a challenge alarm keeps ringing`() {
        val alarm = alarmAt(now.minusMinutes(40), now.minusMinutes(10)).copy(challengeType = "MATH_EASY")
        val service = ringing(alarm)

        service.onStartCommand(command(AlarmService.ACTION_SNOOZE), 0, 2)

        await("the refusal was never logged") { reasons.contains("SNOOZE_CUTOFF_REACHED") }
        assertTrue("it was snoozed anyway", snoozedTo.isEmpty())
        assertNotNull("the ring ended", AlarmService.activeAlarm.get())
        assertEquals(0, AlarmRuntimeState.snoozeCount(context, 1L))
    }

    @Test
    fun `the ring after the last snooze has no Snooze button in its notification`() {
        val alarm = alarmAt(now, now).copy(snoozeCutoffMinute = -1, maxSnoozeCount = 1)

        ringing(alarm)
        assertEquals(listOf("Snooze 10 min", "Dismiss"), buttons { it.size == 2 })
        service!!.destroyAndWait()
        AlarmService.activeAlarm.set(null)

        AlarmRuntimeState.setSnoozeCount(context, 1L, 1)
        ringing(alarm)
        assertEquals(listOf("Dismiss"), buttons { it.size == 1 })
    }

    /** From the notification, a watch or another app, the ringing screen has to hear it too. */
    @Test
    fun `a snooze and a dismiss say the ring ended, a refusal doesn't`() {
        val ended = CopyOnWriteArrayList<String>()
        val listening = CoroutineScope(Dispatchers.Unconfined)
        listening.launch(start = CoroutineStart.UNDISPATCHED) { FiringScreenPresence.ringsEnded.collect { ended += it } }
        try {
            val locked = alarmAt(now.minusMinutes(40), now.minusMinutes(10)).copy(challengeType = "MATH_EASY")
            ringing(locked).onStartCommand(command(AlarmService.ACTION_SNOOZE), 0, 2)
            await("the refusal was never logged") { reasons.contains("SNOOZE_CUTOFF_REACHED") }
            assertEquals(emptyList<String>(), ended)
            service!!.destroyAndWait()

            for (action in listOf(AlarmService.ACTION_SNOOZE, AlarmService.ACTION_DISMISS)) {
                ended.clear()
                ringing(alarmAt(now, now).copy(snoozeCutoffMinute = -1)).onStartCommand(command(action), 0, 2)
                await("$action left the screen waiting") { ended.contains("fire-1") }
                service!!.destroyAndWait()
                AlarmService.activeAlarm.set(null)
            }
        } finally {
            listening.cancel()
        }
    }

    private fun buttons(done: (List<String>) -> Boolean): List<String> {
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        fun now() = notifications.getNotification(AlarmService.NOTIFICATION_ID)
            ?.actions.orEmpty().map { it.title.toString() }
        await("the notification's buttons stayed ${now()}") { done(now()) }
        return now()
    }

    @Test
    fun `a snoozed sunrise alarm counts its cutoff from the first ring`() {
        // Its own time changes daily, so only the first ring says which day
        // the cutoff is on. Counted from the snoozed ring it would be tomorrow's.
        val first = now.minusMinutes(40)
        AlarmRuntimeState.rememberOccurrence(context, 1L, first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        AlarmRuntimeState.setSnoozeCount(context, 1L, 1)
        val service = ringing(
            alarmAt(first, now.minusMinutes(1)).copy(challengeType = "MATH_EASY", solarOffsetMinutes = 15)
        )

        service.onStartCommand(command(AlarmService.ACTION_SNOOZE), 0, 2)

        await("the refusal was never logged") { reasons.contains("SNOOZE_CUTOFF_REACHED") }
        assertTrue("it was snoozed anyway", snoozedTo.isEmpty())
    }

    private fun alarmAt(time: LocalDateTime, cutoff: LocalDateTime) = Alarm(
        id = 1L,
        hour = time.hour,
        minute = time.minute,
        maxSnoozeCount = 0,
        snoozeDurationMinutes = 10,
        snoozeCutoffMinute = cutoff.hour * 60 + cutoff.minute
    )

    private fun command(action: String) = Intent(context, AlarmService::class.java)
        .setAction(action)
        .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 1L)
        .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        .putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, "fire-1")

    private fun ringing(alarm: Alarm): AlarmService {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        AlarmService.createNotificationChannels(context)
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(1L) } returns alarm
        val scheduler = mockk<AlarmScheduler>(relaxed = true)
        coEvery { scheduler.scheduleSnoozeAt(any(), any()) } answers {
            snoozedTo += secondArg<Long>()
            true
        }
        coEvery {
            incidents.record(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            reasons += arg<String>(6)
            1L
        }
        // Not created: onCreate asks Hilt for what is handed over here.
        val created = Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = scheduler
            it.eventRepository = mockk(relaxed = true)
            it.alarmIncidentRepository = incidents
            it.preferencesManager = preferences
            it.webhookService = mockk(relaxed = true)
            it.homeAssistantClient = mockk(relaxed = true)
            it.wearNextAlarmBridge = mockk(relaxed = true)
            it.dismissActionExecutor = mockk(relaxed = true)
            it.weatherRepository = mockk(relaxed = true)
            it.calendarRepository = mockk(relaxed = true)
        }
        service = created
        created.onStartCommand(command(AlarmService.ACTION_START_ALARM), 0, 1)
        await("the alarm never rang") { AlarmService.activeAlarm.get()?.alarmId == 1L }
        return created
    }

    private fun await(failure: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(failure, done())
    }
}
