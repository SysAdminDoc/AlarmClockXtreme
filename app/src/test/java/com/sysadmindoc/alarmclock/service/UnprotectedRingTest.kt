package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmReceiver
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmService
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.receiver.AlarmReceiver
import com.sysadmindoc.alarmclock.receiver.DismissReceiver
import com.sysadmindoc.alarmclock.receiver.SnoozeReceiver
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowMediaPlayer

/**
 * An alarm that rings although Android refuses it the foreground still has to
 * be answerable, keep its sound until then, and leave nothing behind after.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [BootAllowanceService::class])
class UnprotectedRingTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val due = System.currentTimeMillis()

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        BootAllowanceService.refused = { true }
        // Robolectric has the app open unless told otherwise.
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(
            listOf(
                RunningAppProcessInfo().apply {
                    pid = Process.myPid()
                    processName = app.packageName
                    importance = RunningAppProcessInfo.IMPORTANCE_CACHED
                }
            )
        )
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
    fun `answering it never promises Android a notification`() {
        val starts = StartRecorder(app)
        val answer = Intent()
            .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 9L)
            .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, due)

        SnoozeReceiver().onReceive(starts, answer)
        DismissReceiver().onReceive(starts, answer)

        assertEquals(listOf(AlarmService.ACTION_SNOOZE, AlarmService.ACTION_DISMISS), starts.plain)
        assertEquals(emptyList<String>(), starts.foreground)
    }

    @Test
    fun `an answer Android won't take that way still goes through`() {
        val starts = StartRecorder(app, refusePlain = true)

        AlarmFireDismissContract.deliver(
            starts, AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9")
        )

        assertEquals(listOf(AlarmService.ACTION_DISMISS), starts.foreground)
    }

    @Test
    fun `when Android stops the service the tone goes on and the screen can ring again`() {
        val service = ring()

        service.destroyAndWait()

        assertNotNull("the alarm went quiet unanswered", tone())
        val screen = shadowOf(card()!!.fullScreenIntent).savedIntent
        assertTrue(AlarmFullScreenFallback.startMissingRing(app, Intent(screen)))
    }

    @Test
    fun `a dismissal after that takes the notification away`() {
        ring().destroyAndWait()
        assertNotNull(card())

        val next = service()
        next.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9"), 0, 1)

        await("the notification outlived the alarm") { card() == null }
        next.destroyAndWait()
    }

    @Test
    fun `an update keeps it out of the silent pile`() {
        val service = ring(Alarm(id = 9L, hour = 7, minute = 0, snoozeEnabled = false))
        notifications.cancel(AlarmService.NOTIFICATION_ID)

        service.onStartCommand(AlarmFireDismissContract.snoozeServiceIntent(app, 9L, due, "fire-9"), 0, 2)

        await("the refused snooze posted nothing") { card() != null }
        assertEquals("acx_ring_without_service_1001", card()!!.group)
        service.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9"), 0, 3)
        await("the notification outlived the alarm") { card() == null }
        service.destroyAndWait()
    }

    @Test
    fun `swiped away while it rings the notification comes back without a second alert`() {
        BootAllowanceService.refused = { false }
        val service = ring()
        await("a swipe would go unnoticed") { card()?.deleteIntent != null }
        val posted = card()!!

        swipeAway(posted)

        await("the ring was left without its buttons") { card() != null }
        val back = card()!!
        assertNull("it opened the ringing screen again", back.fullScreenIntent)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, back.groupAlertBehavior)
        assertNotNull(back.contentIntent)
        assertEquals(posted.actions.map { it.title.toString() }, back.actions.map { it.title.toString() })

        swipeAway(back)
        await("only the first swipe was undone") { card() != null }

        service.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9"), 0, 2)
        await("the notification outlived the alarm") { card() == null }
        service.destroyAndWait()
    }

    @Test
    fun `a swipe that arrives after the dismissal changes nothing`() {
        BootAllowanceService.refused = { false }
        val service = ring()
        await("a swipe would go unnoticed") { card()?.deleteIntent != null }
        val swiped = card()!!
        service.onStartCommand(AlarmFireDismissContract.dismissServiceIntent(app, 9L, due, "fire-9"), 0, 2)
        await("the notification outlived the alarm") { card() == null }
        while (shadowOf(app).nextStartedService != null) Unit

        swipeAway(swiped)

        assertNull("a dismissed alarm put its notification back", card())
        assertNull("a dismissed alarm started its service again", shadowOf(app).nextStartedService)
        service.destroyAndWait()
    }

    @Test
    fun `with storage unreadable the screen and the tone come up without the label`() {
        val entryPoint = mockk<AlarmClockApp.AppEntryPoint>(relaxed = true)
        coEvery { entryPoint.alarmRepository().getById(any()) } throws IllegalStateException("disk")
        coEvery { entryPoint.preferencesManager().getCurrentSettings() } throws IllegalStateException("disk")
        mockkStatic(EntryPointAccessors::class)
        try {
            every {
                EntryPointAccessors.fromApplication(any(), AlarmClockApp.AppEntryPoint::class.java)
            } returns entryPoint

            AlarmReceiver().onReceive(
                StartRecorder(app, refuseForeground = true),
                Intent(app, AlarmReceiver::class.java)
                    .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 9L)
                    .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, due)
            )

            await("nothing came up") { card()?.fullScreenIntent != null }
            await("nothing sounds") { tone() != null }
            assertEquals(
                app.getString(R.string.notif_alarm_title),
                card()!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            )
        } finally {
            unmockkStatic(EntryPointAccessors::class)
        }
    }

    @Test
    fun `before the first unlock it counts as rung, and Stop as the end`() {
        DirectBootAlarmReceiver().onReceive(
            StartRecorder(app, refuseForeground = true),
            Intent(app, DirectBootAlarmReceiver::class.java)
                .setAction(DirectBootAlarmReceiver.ACTION_FIRE_DIRECT_BOOT_ALARM)
                .putExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, 5L)
                .putExtra(DirectBootAlarmReceiver.EXTRA_TRIGGER_TIME, due)
                .putExtra(DirectBootAlarmReceiver.EXTRA_TIME_LABEL, "7:00 AM")
        )
        assertTrue("it would ring again tomorrow", DirectBootAlarmCache.rangBeforeUnlock(app, 5L, due))
        assertEquals(0L, DirectBootAlarmCache.peekPendingFiredIncident(app)!!.endedAt)

        val service = Robolectric.buildService(DirectBootAlarmService::class.java).create()
        service.get().onStartCommand(
            Intent(app, DirectBootAlarmService::class.java)
                .setAction(DirectBootAlarmService.ACTION_STOP)
                .putExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, 5L),
            0,
            1
        )

        val rung = DirectBootAlarmCache.peekPendingFiredIncident(app)!!
        assertTrue("the end was never written down", rung.endedAt > 0L)
        assertEquals(false, rung.autoStopped)
        assertNull(tone())
        service.destroy()
        DirectBootAlarmCache.clearPendingFiredIncident(app, 5L, rung.firedAt)
        DirectBootAlarmCache.forgetRangBeforeUnlock(app, 5L)
    }

    /** An alarm that has just started ringing without the foreground. */
    private fun ring(alarm: Alarm = Alarm(id = 9L, hour = 7, minute = 0)): AlarmService {
        val service = service(alarm)
        service.onStartCommand(AlarmFireDismissContract.startServiceIntent(app, 9L, due, "fire-9"), 0, 1)
        await("the alarm rang with nothing on screen") { card()?.fullScreenIntent != null }
        return service
    }

    private fun service(alarm: Alarm = Alarm(id = 9L, hour = 7, minute = 0)): AlarmService {
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns alarm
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

    /** What Android does with a swipe: the notification goes and its delete intent runs. */
    private fun swipeAway(notification: Notification) {
        notifications.cancel(AlarmService.NOTIFICATION_ID)
        notification.deleteIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun card(): Notification? = shadowOf(notifications).getNotification(AlarmService.NOTIFICATION_ID)

    private fun tone(): Notification? =
        shadowOf(notifications).getNotification(AlarmFullScreenFallback.TONE_NOTIFICATION_ID)

    private fun await(failure: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(failure, done())
    }

    private class StartRecorder(
        base: Context,
        private val refusePlain: Boolean = false,
        private val refuseForeground: Boolean = false
    ) : ContextWrapper(base) {
        val plain = mutableListOf<String?>()
        val foreground = mutableListOf<String?>()

        override fun startService(service: Intent): ComponentName? {
            if (refusePlain) throw IllegalStateException("app is in background")
            plain += service.action
            return service.component
        }

        override fun startForegroundService(service: Intent): ComponentName? {
            if (refuseForeground) throw IllegalStateException("not allowed to start from BOOT_COMPLETED")
            foreground += service.action
            return service.component
        }
    }
}
