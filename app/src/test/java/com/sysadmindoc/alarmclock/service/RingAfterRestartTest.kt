package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmReceiver
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmService
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.receiver.AlarmReceiver
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowService

/**
 * While an app runs on its boot allowance, Android 15 and later refuse a
 * foreground service without a type from their list. The alarm then rang with
 * no notification and no way to stop it, or crashed before the first unlock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [BootAllowanceService::class])
class RingAfterRestartTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        BootAllowanceService.refused = { false }
        appInBackground()
        AlarmService.activeAlarm.set(null)
        AlarmService.createNotificationChannels(app)
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
    }

    @After
    fun tearDown() {
        BootAllowanceService.refused = { false }
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(app)
        notifications.cancelAll()
        ShadowActivityManager.reset()
    }

    @Test
    fun `both ring services declare the type Android lets through after a restart`() {
        listOf(AlarmService::class.java, DirectBootAlarmService::class.java).forEach { service ->
            val types = app.packageManager.getServiceInfo(ComponentName(app, service), 0).foregroundServiceType
            assertNotEquals(service.simpleName, 0, types and ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            assertNotEquals(service.simpleName, 0, types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }
        val declared = app.packageManager.getPackageInfo(
            app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS
        ).requestedPermissions.orEmpty()
        assertTrue(Manifest.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED in declared)
    }

    @Test
    fun `a phone that refuses playback of any kind still gets a foreground ring`() {
        BootAllowanceService.refused = { it != ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED }
        val service = Robolectric.buildService(DirectBootAlarmService::class.java).create()

        service.get().onStartCommand(beforeUnlock(), 0, 1)

        assertNotNull(shadowOf(service.get()).lastForegroundNotification)
        service.destroy()
    }

    @Test
    fun `refused outright before the first unlock, the ring and its screen stay up`() {
        BootAllowanceService.refused = { true }
        val service = Robolectric.buildService(DirectBootAlarmService::class.java).create()

        service.get().onStartCommand(beforeUnlock(), 0, 1)

        val posted = postedBeforeUnlock()!!
        assertNotNull(posted.fullScreenIntent)
        assertEquals(1, posted.actions.size)
        assertTrue(ringing())

        service.get().onStartCommand(
            Intent(app, DirectBootAlarmService::class.java).setAction(DirectBootAlarmService.ACTION_STOP), 0, 2
        )
        assertNull(postedBeforeUnlock())
        service.destroy()
    }

    @Test
    fun `a pre-unlock service that can't start at all leaves its screen and a tone`() {
        DirectBootAlarmReceiver().onReceive(
            refusingStarts(),
            beforeUnlock().setAction(DirectBootAlarmReceiver.ACTION_FIRE_DIRECT_BOOT_ALARM)
        )

        assertNotNull(postedBeforeUnlock()?.fullScreenIntent)
        assertNotNull(tone())
        assertNull("two screens would fight over the phone", tone()?.fullScreenIntent)
    }

    @Test
    fun `refused outright, the alarm keeps its notification until it's dismissed`() {
        BootAllowanceService.refused = { true }
        val alarm = Alarm(id = 9L, hour = 7, minute = 0)
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns alarm
        // Not created: onCreate asks Hilt for what is handed over here.
        val service = Robolectric.buildService(AlarmService::class.java).get().also {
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
        val now = System.currentTimeMillis()

        service.onStartCommand(
            AlarmFireDismissContract.startServiceIntent(app, 9L, now, "fire-9"), 0, 1
        )
        await("the alarm rang with nothing on screen") {
            shadowOf(notifications).getNotification(AlarmService.NOTIFICATION_ID)?.fullScreenIntent != null
        }

        service.onStartCommand(
            AlarmFireDismissContract.dismissServiceIntent(app, 9L, now, "fire-9"), 0, 2
        )
        await("the notification outlived the ring") {
            shadowOf(notifications).getNotification(AlarmService.NOTIFICATION_ID) == null
        }
        service.destroyAndWait()
    }

    @Test
    fun `an alarm whose service can't start at all leaves the last-resort screen`() {
        val repository = EntryPointAccessors
            .fromApplication(app, AlarmClockApp.AppEntryPoint::class.java)
            .alarmRepository()
        val id = runBlocking { repository.save(Alarm(hour = 7, minute = 0)) }

        AlarmReceiver().onReceive(
            refusingStarts(),
            Intent(app, AlarmReceiver::class.java)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, id)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 1_000L)
        )

        await("nothing came up") {
            shadowOf(notifications).getNotification(AlarmService.NOTIFICATION_ID)?.fullScreenIntent != null
        }
        await("nothing sounds") { tone() != null }
        runBlocking { repository.delete(repository.getById(id)!!) }
    }

    @Test
    fun `an alarm that starts normally posts no fallback`() {
        AlarmReceiver().onReceive(
            app,
            Intent(app, AlarmReceiver::class.java)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 5L)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 1_000L)
        )

        assertEquals(AlarmService.ACTION_START_ALARM, shadowOf(app).nextStartedService.action)
        assertNull(tone())
    }

    private fun beforeUnlock() = Intent(app, DirectBootAlarmService::class.java)
        .setAction(DirectBootAlarmService.ACTION_START)
        .putExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, 5L)
        .putExtra(DirectBootAlarmReceiver.EXTRA_TRIGGER_TIME, 1_700_000_000_000L)
        .putExtra(DirectBootAlarmReceiver.EXTRA_TIME_LABEL, "7:00 AM")
        .putExtra(DirectBootAlarmReceiver.EXTRA_VIBRATION_ENABLED, false)

    // Robolectric has the app open unless told otherwise, and an open app gets
    // no full-screen intent.
    private fun appInBackground() = shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(
        listOf(
            RunningAppProcessInfo().apply {
                pid = Process.myPid()
                processName = app.packageName
                importance = RunningAppProcessInfo.IMPORTANCE_CACHED
            }
        )
    )

    // By its group, since the app posts other notifications as it starts.
    private fun postedBeforeUnlock(): Notification? = notifications.activeNotifications
        .map { it.notification }
        .singleOrNull { it.group == "acx_ring_without_service_1011" }

    private fun tone(): Notification? =
        shadowOf(notifications).getNotification(AlarmFullScreenFallback.TONE_NOTIFICATION_ID)

    private fun ringing() = shadowOf(app.getSystemService(android.media.AudioManager::class.java))
        .lastAudioFocusRequest != null

    private fun refusingStarts(): Context = object : ContextWrapper(app) {
        override fun startForegroundService(service: Intent): ComponentName =
            throw IllegalStateException("not allowed to start from BOOT_COMPLETED")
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

/** Refuses a foreground start by its type, as Android does during the boot allowance. */
@Implements(Service::class)
class BootAllowanceService : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification) {
        if (refused(ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)) refuse()
        super.startForeground(id, notification)
    }

    @Implementation
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) {
        if (refused(foregroundServiceType)) refuse()
        // This one calls the start without a type, which has been answered already.
        val asked = refused
        refused = { false }
        try {
            super.startForeground(id, notification, foregroundServiceType)
        } finally {
            refused = asked
        }
    }

    private fun refuse(): Nothing = throw IllegalStateException("not allowed to start from BOOT_COMPLETED")

    companion object {
        var refused: (Int) -> Boolean = { false }
    }
}
