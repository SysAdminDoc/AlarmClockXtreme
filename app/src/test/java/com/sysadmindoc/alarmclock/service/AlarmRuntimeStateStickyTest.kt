package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.app.Service
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.wear.WearNextAlarmBridge
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlarmRuntimeStateStickyTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AlarmRuntimeState.clearActiveRing(context)
        AlarmService.activeAlarm.set(null)
    }

    @After
    fun tearDown() {
        AlarmRuntimeState.clearActiveRing(context)
        AlarmService.activeAlarm.set(null)
    }

    @Test
    fun `active ring round-trips and survives preemption cleanup for another alarm`() {
        AlarmRuntimeState.setActiveRing(
            context = context,
            alarmId = 42L,
            scheduledAt = 1_700_000_000_000L,
            fireId = "alarm-42-1700000000000",
            wakeConfirmRefireCount = 1,
            startedAtMillis = 1_000_000L,
            startedElapsedMillis = 5_000L
        )

        // Finalizing an older preempted alarm must not erase the active ring.
        AlarmRuntimeState.clear(context, 7L)
        AlarmRuntimeState.clearActiveRing(context, expectedAlarmId = 7L)

        val restored = AlarmRuntimeState.readActiveRing(
            context = context,
            nowMillis = 1_060_000L,
            elapsedRealtimeMillis = 65_000L
        )
        assertNotNull(restored)
        assertEquals(42L, restored!!.alarmId)
        assertEquals(1_700_000_000_000L, restored.scheduledAt)
        assertEquals("alarm-42-1700000000000", restored.fireId)
        assertEquals(1, restored.wakeConfirmRefireCount)

        // Clearing the active alarm's runtime state clears the persisted ring too.
        AlarmRuntimeState.clear(context, 42L)
        assertNull(
            AlarmRuntimeState.readActiveRing(
                context = context,
                nowMillis = 1_060_000L,
                elapsedRealtimeMillis = 65_000L
            )
        )
    }

    @Test
    fun `active ring is ignored and cleared after reboot or expiry`() {
        AlarmRuntimeState.setActiveRing(
            context = context,
            alarmId = 11L,
            scheduledAt = 1_700_000_000_000L,
            fireId = "alarm-11-1700000000000",
            startedAtMillis = 1_000_000L,
            startedElapsedMillis = 50_000L
        )
        // Elapsed realtime going backwards indicates a reboot.
        assertNull(
            AlarmRuntimeState.readActiveRing(
                context = context,
                nowMillis = 1_010_000L,
                elapsedRealtimeMillis = 1_000L
            )
        )

        AlarmRuntimeState.setActiveRing(
            context = context,
            alarmId = 12L,
            scheduledAt = 1_700_000_000_000L,
            fireId = "alarm-12-1700000000000",
            startedAtMillis = 1_000_000L,
            startedElapsedMillis = 10_000L
        )
        assertNull(
            AlarmRuntimeState.readActiveRing(
                context = context,
                nowMillis = 1_000_000L + AlarmRuntimeState.ACTIVE_RING_MAX_AGE_MS + 1L,
                elapsedRealtimeMillis = 10_000L + AlarmRuntimeState.ACTIVE_RING_MAX_AGE_MS + 1L
            )
        )
    }

    @Test
    fun `null intent sticky restart stops itself when no active ring is persisted`() {
        val service = buildService()
        val result = service.onStartCommand(null, 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(true, shadowOf(service).isStoppedBySelf)
        assertNull(AlarmService.activeAlarm.get())
    }

    @Test
    fun `null intent sticky restart revives persisted active ring and stays sticky`() {
        val originalStartedAt = System.currentTimeMillis() - 30_000L
        val originalElapsed = android.os.SystemClock.elapsedRealtime()
        AlarmRuntimeState.setActiveRing(
            context = context,
            alarmId = 77L,
            scheduledAt = 1_700_000_000_000L,
            fireId = "alarm-77-1700000000000",
            wakeConfirmRefireCount = 2,
            startedAtMillis = originalStartedAt,
            startedElapsedMillis = originalElapsed
        )

        val service = buildService()
        val result = service.onStartCommand(null, Service.START_FLAG_RETRY, 3)

        assertEquals(Service.START_STICKY, result)
        val snapshot = AlarmService.activeAlarm.get()
        assertNotNull(snapshot)
        assertEquals(77L, snapshot!!.alarmId)
        assertEquals(1_700_000_000_000L, snapshot.scheduledAt)
        assertEquals("alarm-77-1700000000000", snapshot.fireId)
        assertEquals(false, snapshot.isTestRun)
        // Sticky restart must preserve original start timestamps so the 2h expiry cap is not reset.
        val persistedAfter = requireNotNull(AlarmRuntimeState.readActiveRing(context))
        assertEquals(originalStartedAt, persistedAfter.startedAtMillis)
        assertEquals(originalElapsed, persistedAfter.startedElapsedMillis)
        service.destroyAndWait()
    }

    @Test
    fun `real alarm start returns START_STICKY and late test or ducking commands preserve sticky mode`() {
        val service = buildService()
        val startIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, 88L)
            putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 1_700_000_000_000L)
            putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, "alarm-88-1700000000000")
        }
        assertEquals(Service.START_STICKY, service.onStartCommand(startIntent, 0, 1))
        assertEquals(88L, AlarmRuntimeState.readActiveRing(context)?.alarmId)

        val duckIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_SET_CHALLENGE_DUCKING
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, 88L)
            putExtra(AlarmService.EXTRA_CHALLENGE_DUCKING_ACTIVE, true)
        }
        assertEquals(Service.START_STICKY, service.onStartCommand(duckIntent, 0, 2))

        val lateEndTestIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_END_TEST
        }
        assertEquals(Service.START_STICKY, service.onStartCommand(lateEndTestIntent, 0, 3))
        service.destroyAndWait()
    }

    @Test
    fun `test run returns START_NOT_STICKY and never persists an active ring`() {
        val service = buildService()
        val testIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, 99L)
            putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 1_700_000_000_000L)
            putExtra(AlarmTestRun.EXTRA_TEST_RUN, true)
        }
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(testIntent, 0, 1))
        assertNull(AlarmRuntimeState.readActiveRing(context))
        service.destroyAndWait()
    }

    private fun buildService(): AlarmService {
        val service = Robolectric.buildService(AlarmService::class.java).get()
        AlarmService.createNotificationChannels(service)
        service.repository = mockk<AlarmRepository>(relaxed = true).apply {
            coEvery { getById(any()) } coAnswers { awaitCancellation() }
        }
        service.eventRepository = mockk<AlarmEventRepository>(relaxed = true)
        service.alarmIncidentRepository = mockk<AlarmIncidentRepository>(relaxed = true)
        service.preferencesManager = mockk<PreferencesManager>(relaxed = true).apply {
            every { getCachedSettings() } returns AppSettings()
            coEvery { getCurrentSettings() } returns AppSettings()
        }
        service.alarmScheduler = mockk<AlarmScheduler>(relaxed = true)
        service.webhookService = mockk<WebhookService>(relaxed = true)
        service.dismissActionExecutor = mockk<DismissActionExecutor>(relaxed = true)
        service.wearNextAlarmBridge = mockk<WearNextAlarmBridge>(relaxed = true)
        service.weatherRepository = mockk<WeatherRepository>(relaxed = true)
        service.calendarRepository = mockk<CalendarRepository>(relaxed = true)
        return service
    }
}
