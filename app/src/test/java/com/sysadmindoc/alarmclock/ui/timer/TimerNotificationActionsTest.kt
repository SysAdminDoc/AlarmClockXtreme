package com.sysadmindoc.alarmclock.ui.timer

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** "+1 minute", Pause and Resume in a timer's notification, and which timer is the Live Update. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TimerNotificationActionsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = TimerStore(app)
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))

    @Before
    fun setUp() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("timer_state", Context.MODE_PRIVATE).edit().clear().commit()
        while (alarms.peekNextScheduledAlarm() != null) alarms.nextScheduledAlarm
        while (shadowOf(app).nextStartedService != null) Unit
    }

    @After
    fun tearDown() {
        TimerDeliveryWakeLock.releaseActive()
        store.replace(emptyList())
    }

    @Test
    fun `plus one minute moves the stored end and the system alarm together`() {
        val end = startTimer(id = 1, seconds = 120)

        tap(1, "+1 minute")

        assertEquals(end + 60_000L, store.runningEnd(1))
        assertEquals(listOf(end + 60_000L), alarmTimes())
        assertEquals("Restart runs the length it was set to", 120L, store.loadRecords().single().totalSeconds)

        tap(1, "+1 minute")
        assertEquals(end + 120_000L, store.runningEnd(1))
        assertEquals(listOf(end + 120_000L), alarmTimes())
    }

    @Test
    fun `pause stops the system alarm and resume sets it for the time that was left`() {
        startTimer(id = 1, seconds = 120)
        pass(seconds = 30)

        tap(1, "Pause")

        assertEquals(TimerState.PAUSED, store.loadRecords().single().state)
        assertEquals(emptyList<Long>(), alarmTimes())
        val paused = card(1)!!
        assertEquals("Paused with 01:30 left", paused.extras.getCharSequence(Notification.EXTRA_TEXT).toString())

        pass(seconds = 600)
        tap(1, "Resume")

        val end = SystemClock.elapsedRealtime() + 90_000L
        assertEquals(end, store.runningEnd(1))
        assertEquals(listOf(end), alarmTimes())
        assertEquals(listOf("+1 minute", "Pause"), card(1)!!.actions.map { it.title.toString() })
    }

    @Test
    fun `the lock screen's version has the buttons too`() {
        startTimer(id = 1, seconds = 120)

        assertEquals(listOf("+1 minute", "Pause"), card(1)!!.publicVersion.actions.map { it.title.toString() })
    }

    @Test
    fun `an alarm that went out as the end moved doesn't ring early`() {
        val end = startTimer(id = 1, seconds = 120)
        val overtaken = shadowOf(alarms.peekNextScheduledAlarm()!!.operation).savedIntent.cloneFilter()
            .putExtra(TimerAlarmScheduler.EXTRA_TIMER_ID, 1)
            .putExtra(TimerAlarmScheduler.EXTRA_END_ELAPSED, end)
        pass(seconds = 119)
        tap(1, "+1 minute")
        pass(seconds = 1)

        TimerExpiryReceiver().onReceive(app, overtaken)

        assertNull("the timer rang a minute early", shadowOf(app).nextStartedService)
        assertEquals(end + 60_000L, store.runningEnd(1))
        assertEquals(listOf(end + 60_000L), alarmTimes())
    }

    @Test
    fun `a button tapped as the timer runs out never swallows the ring`() {
        val end = startTimer(id = 1, seconds = 60)
        pass(seconds = 60)

        tap(1, "+1 minute")
        tap(1, "Pause")

        assertEquals(end, store.runningEnd(1))
        TimerExpiryReceiver().onReceive(app, shadowOf(alarms.peekNextScheduledAlarm()!!.operation).savedIntent)
        assertEquals(TimerAlarmService.ACTION_FIRED, shadowOf(app).nextStartedService?.action)
    }

    @Test
    fun `with the Timer tab open the countdown follows the notification's buttons`() {
        val models = ViewModelStore()
        val tab = TimerViewModel(app).also { models.put("timer", it) }
        try {
            tab.selectPreset(TimerPreset(60))
            tab.start()
            val id = tab.uiState.value.activeTimers.single().id
            val end = store.runningEnd(id)!!
            pass(seconds = 30)

            tap(id, "+1 minute")
            pass(seconds = 45)

            // Past the first end: the tab used to finish it here and take the new system alarm along.
            assertEquals(TimerState.RUNNING, tab.uiState.value.activeTimers.single().state)
            assertEquals(listOf(end + 60_000L), alarmTimes())

            tap(id, "Pause")
            pass(seconds = 120)
            assertEquals(TimerState.PAUSED, tab.uiState.value.activeTimers.single().state)
            assertEquals(emptyList<Long>(), alarmTimes())

            tap(id, "Resume")
            pass(seconds = 46)
            assertEquals(TimerState.FINISHED, tab.uiState.value.activeTimers.single().state)
            assertEquals(TimerAlarmService.ACTION_FIRED, shadowOf(app).nextStartedService?.action)
        } finally {
            models.clear()
        }
    }

    @Test
    fun `only the timer ending first asks to be the Live Update`() {
        val tea = running(id = 1, end = 60_000L)
        val rice = running(id = 2, end = 30_000L)
        val paused = running(id = 3, end = 0L).copy(state = TimerState.PAUSED)
        val timers = listOf(tea, rice, paused)

        assertEquals(rice, TimerNotifications.endingFirst(timers))
        // Both ask, so the one ending later is posted again without asking.
        assertEquals(listOf(tea), TimerNotifications.staleRequests(timers, asking(1 to true, 2 to true)))
        assertEquals(
            emptyList<PersistedTimerRecord>(),
            TimerNotifications.staleRequests(timers, asking(1 to false, 2 to true))
        )
        // One swiped away stays gone, and the paused one never asks.
        assertEquals(
            emptyList<PersistedTimerRecord>(),
            TimerNotifications.staleRequests(timers, asking(2 to true, 3 to false))
        )
        // The first one finished: the next in line takes over.
        assertEquals(listOf(tea), TimerNotifications.staleRequests(listOf(tea), asking(1 to false)))
    }

    private fun asking(vararg ids: Pair<Int, Boolean>): Map<Int, Boolean> =
        ids.associate { (id, asks) -> TimerNotifications.notificationId(id) to asks }

    private fun running(id: Int, end: Long) =
        PersistedTimerRecord(id, "Timer $id", 60, 60_000L, TimerState.RUNNING, end)

    /** A timer running the way the app starts one. Returns its end. */
    private fun startTimer(id: Int, seconds: Long): Long {
        val end = SystemClock.elapsedRealtime() + seconds * 1_000L
        val timer = PersistedTimerRecord(id, "Tea", seconds, seconds * 1_000L, TimerState.RUNNING, end)
        store.upsert(timer)
        TimerAlarmScheduler.schedule(app, id, end)
        TimerNotifications.postRunning(app, timer, hidePublicLabel = true)
        return end
    }

    private fun tap(id: Int, button: String) {
        val action = card(id)!!.actions.first { it.title.toString() == button }
        TimerExpiryReceiver().onReceive(app, shadowOf(action.actionIntent).savedIntent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun card(id: Int): Notification? =
        notifications.getNotification(TimerNotifications.notificationId(id)).also { assertNotNull(it) }

    private fun alarmTimes(): List<Long> = alarms.scheduledAlarms.map { it.triggerAtTime }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
}
