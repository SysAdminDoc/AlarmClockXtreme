package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.alarmfiring.WakeConfirmActivity
import com.sysadmindoc.alarmclock.worker.WakeConfirmWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowLog
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WakeConfirmReceiverTest {

    private lateinit var app: Application
    private lateinit var alarmManager: AlarmManager
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        alarmManager = app.getSystemService(AlarmManager::class.java)
        notificationManager = app.getSystemService(NotificationManager::class.java)
    }

    private fun mockEntryPoint(
        alarm: Alarm? = Alarm(id = 42L, hour = 7, minute = 0, label = "Gym", isEnabled = true),
        incidentRepo: AlarmIncidentRepository = mockk(relaxed = true)
    ): Triple<AlarmClockApp.AppEntryPoint, AlarmIncidentRepository, PreferencesManager> {
        val alarmRepo = mockk<AlarmRepository> {
            coEvery { getById(any()) } returns alarm
        }
        val prefsManager = mockk<PreferencesManager> {
            coEvery { getCurrentSettings() } returns AppSettings()
        }
        val entryPoint = mockk<AlarmClockApp.AppEntryPoint> {
            every { alarmRepository() } returns alarmRepo
            every { alarmIncidentRepository() } returns incidentRepo
            every { preferencesManager() } returns prefsManager
        }
        return Triple(entryPoint, incidentRepo, prefsManager)
    }

    @Test
    fun `schedule arms prompt without posting immediate notification or using setAlarmClock`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val alarm = Alarm(
            id = 42L,
            hour = 7,
            minute = 0,
            label = "Gym",
            wakeConfirmEnabled = true,
            wakeConfirmDelayMinutes = 10
        )
        val before = System.currentTimeMillis()

        WakeConfirmReceiver.schedule(
            context = app,
            alarm = alarm,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 0
        )

        // Original design: no notification appears immediately on dismissal.
        assertNull(Shadows.shadowOf(notificationManager).getNotification(WakeConfirmWorker.notificationId(42L)))

        val scheduled = Shadows.shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        // Must not overwrite system "next alarm" clock via setAlarmClock.
        assertNull(scheduled!!.showIntent)
        val scheduledIntent = Shadows.shadowOf(scheduled.operation).savedIntent
        assertEquals(WakeConfirmReceiver.ACTION_PROMPT, scheduledIntent.action)
        assertTrue(scheduled.triggerAtTime >= before + 10 * 60_000L - 1_000L)
    }

    @Test
    fun `schedule falls back to inexact alarm when exact alarms disallowed`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val alarm = Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmEnabled = true, wakeConfirmDelayMinutes = 5)

        WakeConfirmReceiver.schedule(
            context = app,
            alarm = alarm,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 0
        )

        val scheduled = Shadows.shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(WakeConfirmReceiver.ACTION_PROMPT, Shadows.shadowOf(scheduled!!.operation).savedIntent.action)
    }

    @Test
    fun `handlePrompt posts notification, schedules 60s refire, and logs incidents`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val (entryPoint, incidentRepo, _) = mockEntryPoint()
        val before = System.currentTimeMillis()

        WakeConfirmReceiver().handlePrompt(
            context = app,
            entryPoint = entryPoint,
            alarmId = 42L,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 0,
            testRun = false
        )

        val prompt = Shadows.shadowOf(notificationManager).getNotification(WakeConfirmWorker.notificationId(42L))
        assertNotNull(prompt)
        assertEquals(com.sysadmindoc.alarmclock.R.drawable.ic_notif_wake_check, prompt!!.smallIcon.resId)
        assertNotNull(prompt.fullScreenIntent)
        assertEquals("acx_wake_confirm_42_real", prompt.group)
        assertEquals(android.app.Notification.GROUP_ALERT_ALL, prompt.groupAlertBehavior)
        val scheduled = Shadows.shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(WakeConfirmReceiver.ACTION_REFIRE, Shadows.shadowOf(scheduled!!.operation).savedIntent.action)
        assertTrue(scheduled.triggerAtTime >= before + 59_000L)
        assertTrue(scheduled.triggerAtTime <= System.currentTimeMillis() + 60_000L)

        coVerify {
            incidentRepo.record(
                alarmId = 42L,
                fireId = "fire-42",
                scheduledAt = 1_000L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_WAKE_CONFIRM,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "WAKE_CONFIRM_PROMPT_REQUESTED",
                source = "WakeConfirmReceiver",
                algorithmVersion = any()
            )
            incidentRepo.record(
                alarmId = 42L,
                fireId = "fire-42",
                scheduledAt = 1_000L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_WAKE_CONFIRM,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "WAKE_CONFIRM_PROMPT_POSTED",
                source = "WakeConfirmReceiver",
                algorithmVersion = any()
            )
        }
    }

    @Test
    fun `handlePrompt for testRun uses test notification id and skips incident logging`() = runTest {
        val (entryPoint, incidentRepo, _) = mockEntryPoint()

        WakeConfirmReceiver().handlePrompt(
            context = app,
            entryPoint = entryPoint,
            alarmId = 42L,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 0,
            testRun = true
        )

        assertNotNull(Shadows.shadowOf(notificationManager).getNotification(AlarmTestRun.WAKE_CONFIRM_NOTIFICATION_ID))
        coVerify(exactly = 0) {
            incidentRepo.record(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `confirm cancels scheduled prompt, refire, and notification`() = runTest {
        val (entryPoint, _, _) = mockEntryPoint()
        WakeConfirmReceiver().handlePrompt(
            context = app,
            entryPoint = entryPoint,
            alarmId = 42L,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 0,
            testRun = false
        )

        WakeConfirmReceiver.confirm(app, 42L)

        assertNull(Shadows.shadowOf(notificationManager).getNotification(WakeConfirmWorker.notificationId(42L)))
        assertNull(Shadows.shadowOf(alarmManager).nextScheduledAlarm)
    }

    @Test
    fun `handleRefire starts AlarmService with incremented refireCount and logs timeout`() = runTest {
        val (entryPoint, incidentRepo, _) = mockEntryPoint()

        WakeConfirmReceiver().handleRefire(
            context = app,
            entryPoint = entryPoint,
            alarmId = 42L,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 1,
            testRun = false
        )

        val started = Shadows.shadowOf(app).nextStartedService
        assertNotNull(started)
        assertEquals(AlarmService.ACTION_START_ALARM, started.action)
        assertEquals(42L, started.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L))
        assertEquals(2, started.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, -1))

        coVerify {
            incidentRepo.record(
                alarmId = 42L,
                fireId = "fire-42",
                scheduledAt = 1_000L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_WAKE_CONFIRM,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "WAKE_CONFIRM_TIMED_OUT",
                source = "WakeConfirmReceiver",
                algorithmVersion = any()
            )
            incidentRepo.record(
                alarmId = 42L,
                fireId = "fire-42",
                scheduledAt = 1_000L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "WAKE_CONFIRM_REFIRE_REQUESTED",
                source = "WakeConfirmReceiver",
                algorithmVersion = any()
            )
        }
    }

    @Test
    fun `handleRefire skips when confirmed in prefs`() = runTest {
        val (entryPoint, incidentRepo, _) = mockEntryPoint()
        app.getSharedPreferences("wake_confirm", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(AlarmTestRun.wakeConfirmKey(42L, false), true)
            .commit()

        WakeConfirmReceiver().handleRefire(
            context = app,
            entryPoint = entryPoint,
            alarmId = 42L,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 0,
            testRun = false
        )

        assertNull(Shadows.shadowOf(app).nextStartedService)
        coVerify {
            incidentRepo.record(
                alarmId = 42L,
                fireId = "fire-42",
                scheduledAt = 1_000L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_WAKE_CONFIRM,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "WAKE_CONFIRM_CONFIRMED",
                source = "WakeConfirmReceiver",
                algorithmVersion = any()
            )
        }
    }

    @Test
    fun `handleRefire stops after three rings by default and logs cap`() = runTest {
        val (entryPoint, incidentRepo, _) = mockEntryPoint()

        WakeConfirmReceiver().handleRefire(
            context = app,
            entryPoint = entryPoint,
            alarmId = 42L,
            fireId = "fire-42",
            scheduledAt = 1_000L,
            refireCount = 3,
            testRun = false
        )

        assertNull(Shadows.shadowOf(app).nextStartedService)
        coVerify {
            incidentRepo.record(
                alarmId = 42L,
                fireId = "fire-42",
                scheduledAt = 1_000L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_WAKE_CONFIRM,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "WAKE_CONFIRM_REFIRE_CAP_REACHED",
                source = "WakeConfirmReceiver",
                algorithmVersion = any()
            )
        }
    }

    @Test
    fun `the alarm's own answer time and rounds are used up to the last ring`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val (entryPoint, _, _) = mockEntryPoint(
            Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmAnswerSeconds = 300, wakeConfirmRounds = 5)
        )
        val before = System.currentTimeMillis()

        WakeConfirmReceiver().handlePrompt(app, entryPoint, 42L, "fire-42", 1_000L, 4, testRun = false)

        val refire = Shadows.shadowOf(alarmManager).nextScheduledAlarm!!
        assertTrue(refire.triggerAtTime >= before + 300_000L)
        val prompt = Shadows.shadowOf(notificationManager).getNotification(WakeConfirmWorker.notificationId(42L))
        val screen = Shadows.shadowOf(prompt!!.fullScreenIntent).savedIntent
        assertEquals(300, screen.getIntExtra(WakeConfirmActivity.EXTRA_COUNTDOWN_SECONDS, -1))
        assertEquals(5, screen.getIntExtra(WakeConfirmActivity.EXTRA_ROUNDS, -1))

        // The fourth ring went unanswered: one more is left, and then no more.
        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 4, testRun = false)
        val ring = Shadows.shadowOf(app).nextStartedService
        assertEquals(5, ring.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, -1))

        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 5, testRun = false)
        assertNull(Shadows.shadowOf(app).nextStartedService)
    }

    @Test
    fun `one round rings once more and then stops`() = runTest {
        val (entryPoint, _, _) = mockEntryPoint(Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmRounds = 1))

        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 0, testRun = false)
        assertNotNull(Shadows.shadowOf(app).nextStartedService)

        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 1, testRun = false)
        assertNull(Shadows.shadowOf(app).nextStartedService)
    }

    @Test
    fun `a check that can't read the alarm still rings`() = runTest {
        val (entryPoint, _, _) = mockEntryPoint()
        coEvery { entryPoint.alarmRepository().getById(any()) } throws IllegalStateException("database locked")

        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 0, testRun = false)

        assertNotNull(Shadows.shadowOf(app).nextStartedService)
    }

    @Test
    fun `a restart between rounds keeps the count and the alarm's own answer time`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val now = System.currentTimeMillis()
        val (entryPoint, _, _) = mockEntryPoint(
            Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmAnswerSeconds = 180, wakeConfirmRounds = 7)
        )
        // Restarted two minutes into the check that follows the sixth ring.
        WakeConfirmReceiver.savePending(
            app, 42L, WakeConfirmReceiver.STEP_REFIRE, now + 60_000L, "fire-42", 1_000L, 6
        )

        WakeConfirmReceiver.restorePending(app, nowMillis = now)
        val prompt = Shadows.shadowOf(Shadows.shadowOf(alarmManager).nextScheduledAlarm!!.operation).savedIntent
        val refires = prompt.getIntExtra(WakeConfirmWorker.KEY_REFIRE_COUNT, -1)
        assertEquals(6, refires)
        WakeConfirmReceiver().handlePrompt(app, entryPoint, 42L, "fire-42", 1_000L, refires, testRun = false)

        val saved = WakeConfirmReceiver.loadPending(app, 42L)!!
        assertEquals(WakeConfirmReceiver.STEP_REFIRE, saved.step)
        assertEquals(6, saved.refireCount)
        assertTrue(saved.triggerAtMillis >= now + 180_000L)

        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 6, testRun = false)
        val ring = Shadows.shadowOf(app).nextStartedService
        assertEquals(7, ring.getIntExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, -1))
        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 7, testRun = false)
        assertNull(Shadows.shadowOf(app).nextStartedService)
    }

    @Test
    fun `schedule saves the pending check and confirm clears it`() {
        val alarm = Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmEnabled = true, wakeConfirmDelayMinutes = 5)

        WakeConfirmReceiver.schedule(app, alarm, "fire-42", 1_000L, refireCount = 1)

        val saved = WakeConfirmReceiver.loadPending(app, 42L)
        assertNotNull(saved)
        assertEquals(WakeConfirmReceiver.STEP_PROMPT, saved!!.step)
        assertEquals("fire-42", saved.fireId)
        assertEquals(1_000L, saved.scheduledAt)
        assertEquals(1, saved.refireCount)

        WakeConfirmReceiver.confirm(app, 42L)

        assertNull(WakeConfirmReceiver.loadPending(app, 42L))
    }

    @Test
    fun `a test run's check is never saved for restart`() {
        val alarm = Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmEnabled = true, wakeConfirmDelayMinutes = 5)

        WakeConfirmReceiver.schedule(app, alarm, "fire-42", 1_000L, refireCount = 0, testRun = true)

        assertNull(WakeConfirmReceiver.loadPending(app, 42L))
    }

    @Test
    fun `restore after reboot keeps a future prompt at its original time`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val now = 10_000_000L
        WakeConfirmReceiver.savePending(
            app, 42L, WakeConfirmReceiver.STEP_PROMPT, now + 3 * 60_000L, "fire-42", 1_000L, 2
        )

        WakeConfirmReceiver.restorePending(app, nowMillis = now)

        val scheduled = Shadows.shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(now + 3 * 60_000L, scheduled!!.triggerAtTime)
        val intent = Shadows.shadowOf(scheduled.operation).savedIntent
        assertEquals(WakeConfirmReceiver.ACTION_PROMPT, intent.action)
        assertEquals(2, intent.getIntExtra(WakeConfirmWorker.KEY_REFIRE_COUNT, -1))
        assertEquals("fire-42", intent.getStringExtra(WakeConfirmWorker.KEY_ALARM_FIRE_ID))
    }

    @Test
    fun `restore after reboot re-prompts a check that was inside its 60s window`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val now = 10_000_000L
        WakeConfirmReceiver.savePending(
            app, 42L, WakeConfirmReceiver.STEP_REFIRE, now - 20_000L, "fire-42", 1_000L, 1
        )

        WakeConfirmReceiver.restorePending(app, nowMillis = now)

        val scheduled = Shadows.shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(now, scheduled!!.triggerAtTime)
        val intent = Shadows.shadowOf(scheduled.operation).savedIntent
        // A fresh prompt, not a ring with no warning, and no extra ring added.
        assertEquals(WakeConfirmReceiver.ACTION_PROMPT, intent.action)
        assertEquals(1, intent.getIntExtra(WakeConfirmWorker.KEY_REFIRE_COUNT, -1))
        assertEquals(WakeConfirmReceiver.STEP_PROMPT, WakeConfirmReceiver.loadPending(app, 42L)!!.step)
    }

    @Test
    fun `restore drops a check that is more than an hour overdue`() {
        val now = 10_000_000L
        WakeConfirmReceiver.savePending(
            app, 42L, WakeConfirmReceiver.STEP_PROMPT,
            now - WakeConfirmReceiver.RESTORE_MAX_OVERDUE_MS - 1L, "fire-42", 1_000L, 0
        )

        WakeConfirmReceiver.restorePending(app, nowMillis = now)

        assertNull(Shadows.shadowOf(alarmManager).nextScheduledAlarm)
        assertNull(WakeConfirmReceiver.loadPending(app, 42L))
    }

    @Test
    @Config(application = Application::class)
    fun `a wake check step that fails is logged instead of crashing the app`() {
        // A plain Application has no Hilt graph, so the entry point lookup
        // throws inside the receiver's coroutine, as a failed read would.
        val uncaught = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        val receiver = WakeConfirmReceiver()
        app.registerReceiver(receiver, IntentFilter(WakeConfirmReceiver.ACTION_PROMPT), Context.RECEIVER_NOT_EXPORTED)
        try {
            app.sendBroadcast(
                Intent(WakeConfirmReceiver.ACTION_PROMPT)
                    .setPackage(app.packageName)
                    .putExtra(WakeConfirmWorker.KEY_ALARM_ID, 42L)
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val logged = { ShadowLog.getLogsForTag("WakeConfirmReceiver").any { it.type == Log.WARN } }
            val deadline = System.currentTimeMillis() + 10_000L
            while (uncaught.isEmpty() && !logged() && System.currentTimeMillis() < deadline) Thread.sleep(20)

            assertTrue("reached the crash handler: $uncaught", uncaught.isEmpty())
            assertTrue("the failure was not logged", logged())
        } finally {
            app.unregisterReceiver(receiver)
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun `handleRefire clears the saved check`() = runTest {
        val (entryPoint, _, _) = mockEntryPoint()
        WakeConfirmReceiver.savePending(
            app, 42L, WakeConfirmReceiver.STEP_REFIRE, 5_000L, "fire-42", 1_000L, 0
        )

        WakeConfirmReceiver().handleRefire(app, entryPoint, 42L, "fire-42", 1_000L, 0, testRun = false)

        assertNull(WakeConfirmReceiver.loadPending(app, 42L))
    }

    @Test
    fun `full-screen fallback sets explicit unique group and GROUP_ALERT_ALL to avoid Android 16 auto-grouping`() {
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val alarm = Alarm(id = 77L, hour = 6, minute = 30, label = "Train")
        val posted = com.sysadmindoc.alarmclock.service.AlarmFullScreenFallback.post(
            context = app,
            alarm = alarm,
            scheduledAt = 1_000L,
            fireId = "fire-77",
            hideLabel = false
        )
        assertTrue(posted)
        val notif = Shadows.shadowOf(notificationManager).getNotification(AlarmService.NOTIFICATION_ID)
        assertNotNull(notif)
        assertNotNull(notif!!.fullScreenIntent)
        assertEquals("acx_fsi_fallback_77", notif.group)
        assertEquals(android.app.Notification.GROUP_ALERT_ALL, notif.groupAlertBehavior)
    }
}
