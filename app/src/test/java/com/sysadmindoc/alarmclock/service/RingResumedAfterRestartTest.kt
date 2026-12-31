package com.sysadmindoc.alarmclock.service

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.receiver.AlarmReceiver
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

/**
 * A ring brought back after a restart is still the first ring: how long ago it
 * began and how many wake-up checks it has been through go along with it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RingResumedAfterRestartTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val alarmManager = app.getSystemService(AlarmManager::class.java)

    @After
    fun tearDown() {
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(app)
        app.getSystemService(NotificationManager::class.java).cancelAll()
    }

    @Test
    fun `the ring keeps its start and its wake-up checks from the alarm to the service`() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        val due = System.currentTimeMillis() - 20 * 60_000L
        scheduler().ringAfterRestart(
            AlarmRuntimeState.ActiveRingState(
                alarmId = 9L,
                scheduledAt = due,
                fireId = "fire-9",
                wakeConfirmRefireCount = 2,
                startedAtMillis = due + 5_000L
            )
        )
        val alarm = shadowOf(alarmManager).scheduledAlarms
            .map { shadowOf(it.operation).savedIntent }
            .single { it.component?.className == AlarmReceiver::class.java.name }

        AlarmReceiver().onReceive(app, alarm)
        val start = generateSequence { shadowOf(app).nextStartedService }
            .first { it.component?.className == AlarmService::class.java.name }
        val service = service()
        service.onStartCommand(start, 0, 1)

        val ring = AlarmRuntimeState.readActiveRing(app)!!
        assertEquals(9L, ring.alarmId)
        assertEquals(due, ring.scheduledAt)
        assertEquals("fire-9", ring.fireId)
        assertEquals(2, ring.wakeConfirmRefireCount)
        assertEquals(due + 5_000L, ring.startedAtMillis)

        val deadline = System.nanoTime() + 20_000_000_000L
        while (DirectBootAlarmCache.readRinging(app) == null && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val beforeUnlock = DirectBootAlarmCache.readRinging(app)
        assertEquals("a second restart brings it back too", due + 5_000L, beforeUnlock?.startedAt)
        assertEquals(due, beforeUnlock?.snapshot?.triggerTime)

        service.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9"), 0, 2)
        while (DirectBootAlarmCache.readRinging(app) != null && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals("dismissed, so it stays gone", null, DirectBootAlarmCache.readRinging(app))
        assertTrue(AlarmRuntimeState.readActiveRing(app) == null)
        service.destroyAndWait()
    }

    private fun scheduler(): AlarmScheduler = EntryPointAccessors
        .fromApplication(app, AlarmClockApp.AppEntryPoint::class.java)
        .alarmScheduler()

    private fun service(): AlarmService {
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns Alarm(id = 9L, hour = 7, minute = 0)
        // Not created: onCreate asks Hilt for what is handed over here.
        return Robolectric.buildService(AlarmService::class.java).get().also {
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
}
