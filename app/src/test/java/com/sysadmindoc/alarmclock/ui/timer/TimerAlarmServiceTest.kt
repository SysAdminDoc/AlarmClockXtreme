package com.sysadmindoc.alarmclock.ui.timer

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
import org.robolectric.shadows.ShadowPowerManager
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.service.AlarmService
import java.time.Duration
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

// A plain Application, not AlarmClockApp: the real app seeds a 6:00 weekday
// alarm from Dispatchers.IO on first launch, and under a loaded machine that
// ALARM_FIRE landed after setUp's drain and inside the restart assertion.
// TimerAlarmService needs nothing the app's startup provides, and the label
// policy fails closed without AlarmClockApp exactly as it does before
// preferences load.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class TimerAlarmServiceTest {
    private lateinit var context: Context
    private lateinit var controller: ServiceController<TimerAlarmService>
    private lateinit var service: TimerAlarmService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        context.getSharedPreferences("timer_state", Context.MODE_PRIVATE).edit().clear().commit()
        // Robolectric reuses the Application (and its ShadowAlarmManager)
        // across methods in a class, so a prior test that scheduled a timer
        // alarm would otherwise inflate scheduledAlarms.size assertions here.
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        while (alarmManager.peekNextScheduledAlarm() != null) {
            alarmManager.getNextScheduledAlarm()
        }
        controller = Robolectric.buildService(TimerAlarmService::class.java).create()
        service = controller.get()
    }

    @After
    fun tearDown() {
        controller.destroy()
        TimerStore(context).replace(emptyList())
    }

    /**
     * Everything the shadow is holding, timer alarm or not. A bare count told
     * us nothing the one time this assertion failed: the point of naming each
     * alarm is that the next failure says which one arrived uninvited.
     */
    private fun scheduledAlarmSummary(): String =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .joinToString(prefix = "[", postfix = "]") { alarm ->
                val intent = alarm.operation?.let { shadowOf(it).savedIntent }
                when {
                    intent == null -> "listener@${alarm.triggerAtTime}"
                    intent.action == TimerAlarmScheduler.ACTION_TIMER_EXPIRED ->
                        "timer#${intent.getIntExtra(TimerAlarmScheduler.EXTRA_TIMER_ID, -1)}"
                    else -> "${intent.action ?: intent.component?.className}@${alarm.triggerAtTime}"
                }
            }

    @Test
    fun `simultaneous and duplicate expiries share one foreground alert`() {
        service.onStartCommand(fireIntent(1, "Tea"), 0, 1)
        service.onStartCommand(fireIntent(1, "Tea"), 0, 2)
        service.onStartCommand(fireIntent(2, "Rice"), 0, 3)

        val notification = shadowOf(service).lastForegroundNotification

        assertNotNull(notification)
        assertEquals(
            "2 timers finished",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
        assertEquals(TimerAlarmService.NOTIFICATION_ID, shadowOf(service).lastForegroundNotificationId)
    }

    @Test
    fun `the finished-timer alert is colorized`() {
        // Colorized foreground-service posts stay out of Android 16's auto-grouping,
        // which marks grouped posts silent and drops their full-screen intent.
        service.onStartCommand(fireIntent(1, "Tea"), 0, 1)

        val notification = requireNotNull(shadowOf(service).lastForegroundNotification)

        assertTrue(notification.extras.getBoolean(Notification.EXTRA_COLORIZED))
        assertEquals(AlarmService.ALARM_NOTIFICATION_COLOR, notification.color)
    }

    @Test
    fun `foreground alert keeps private label but publishes generic lock screen content`() {
        service.onStartCommand(fireIntent(4, "Medication"), 0, 1)

        val notification = service.buildNotification(hidePublicLabel = true)

        assertEquals(
            "Medication",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        assertEquals(
            "Timer",
            notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.publicVersion.visibility)
    }

    @Test
    fun `passive finished notification uses the same public label policy`() {
        val notification = TimerNotifications.buildFinishedNotification(
            context = context,
            timerId = 5,
            label = "Laundry",
            hidePublicLabel = true
        )

        assertEquals(
            "Laundry",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        assertEquals(
            "Timer",
            notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.publicVersion.visibility)
        assertEquals("Restart", notification.actions.single().title.toString())
        assertEquals("Restart", notification.publicVersion.actions.single().title.toString())
        val restartIntent = shadowOf(notification.actions.single().actionIntent).savedIntent
        assertEquals(TimerAlarmService.ACTION_RESTART, restartIntent.action)
        assertEquals(5, restartIntent.getIntExtra(TimerAlarmService.EXTRA_TIMER_ID, -1))
    }

    @Test
    fun `single ringing timer notification offers restart`() {
        service.onStartCommand(fireIntent(4, "Tea"), 0, 1)

        val notification = service.buildNotification(hidePublicLabel = false)

        assertEquals(listOf("Stop", "Restart"), notification.actions.map { it.title.toString() })
    }

    @Test
    fun `two ringing timers offer labeled restart actions`() {
        service.onStartCommand(fireIntent(1, "Tea"), 0, 1)
        service.onStartCommand(fireIntent(2, "Rice"), 0, 2)

        val notification = service.buildNotification(hidePublicLabel = false)

        assertEquals(
            listOf("Stop", "Restart Tea", "Restart Rice"),
            notification.actions.map { it.title.toString() }
        )
    }

    @Test
    fun `late joining timer re-arms the auto-stop window`() {
        service.onStartCommand(fireIntent(1, "Tea"), 0, 1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        service.onStartCommand(fireIntent(2, "Rice"), 0, 2)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        assertTrue(!shadowOf(service).isStoppedBySelf)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun `ui start allocates ids from the store so a restarted timer survives`() {
        // A finished timer restarted from its notification allocates store-side.
        TimerStore(context).upsert(
            PersistedTimerRecord(1, "Tea", 60, 0, TimerState.FINISHED)
        )
        service.onStartCommand(restartIntent(1), 0, 1)
        val restartedId = TimerStore(context).loadRecords().single().id

        // The UI's next allocation must not reuse the restarted timer's id.
        assertEquals(restartedId + 1, TimerStore(context).nextId())
    }

    @Test
    fun `restart action creates and schedules exactly one fresh timer without ui`() {
        TimerStore(context).upsert(
            PersistedTimerRecord(3, "Pasta", 60, 0, TimerState.FINISHED)
        )
        service.onStartCommand(fireIntent(3, "Pasta"), 0, 1)

        service.onStartCommand(restartIntent(3), 0, 2)
        service.onStartCommand(restartIntent(3), 0, 3)

        val records = TimerStore(context).loadRecords()
        val running = records.single()
        assertEquals(4, running.id)
        assertEquals("Pasta", running.label)
        assertEquals(60L, running.totalSeconds)
        assertEquals(TimerState.RUNNING, running.state)
        // Asserting the whole summary rather than the timer ids alone: an
        // uninvited alarm (the app's seeded 6:00 default, before this class
        // stopped booting AlarmClockApp) must fail here by name, not slip past
        // a filter on timer alarms.
        assertEquals("[timer#4]", scheduledAlarmSummary())
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        assertNull(notifications.getNotification(TimerNotifications.notificationId(3)))
        assertNotNull(notifications.getNotification(TimerNotifications.notificationId(4)))
    }

    @Test
    fun `labels remain public when privacy control is disabled`() {
        val notification = TimerNotifications.buildFinishedNotification(
            context = context,
            timerId = 6,
            label = "Laundry",
            hidePublicLabel = false
        )

        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(
            "Laundry",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
    }

    @Test
    fun `running timer fallback is ongoing private and counts down to elapsed deadline`() {
        val notification = TimerNotifications.buildRunningNotification(
            context = context,
            timer = PersistedTimerRecord(
                id = 8,
                label = "Medication",
                totalSeconds = 600,
                remainingMillis = 300_000,
                state = TimerState.RUNNING,
                endElapsedRealtime = 500_000L
            ),
            hidePublicLabel = true,
            nowElapsedRealtime = 200_000L,
            nowWallClockMillis = 1_000_000L
        )

        assertEquals(1_300_000L, notification.`when`)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals("Medication", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(
            "Timer",
            notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        )
    }

    @Test
    fun `posting and canceling a running timer owns its stable notification id`() {
        val timer = PersistedTimerRecord(
            id = 9,
            label = "Tea",
            totalSeconds = 60,
            remainingMillis = 60_000,
            state = TimerState.RUNNING,
            endElapsedRealtime = 260_000L
        )
        val manager = shadowOf(context.getSystemService(NotificationManager::class.java))

        TimerNotifications.postRunning(
            context = context,
            timer = timer,
            hidePublicLabel = false,
            nowElapsedRealtime = 200_000L,
            nowWallClockMillis = 1_000_000L
        )

        val running = manager.getNotification(TimerNotifications.notificationId(timer.id))
        assertNotNull(running)
        assertEquals(com.sysadmindoc.alarmclock.R.drawable.ic_notif_timer, running!!.smallIcon.resId)
        TimerNotifications.cancelTimer(context, timer.id)
        assertNull(manager.getNotification(TimerNotifications.notificationId(timer.id)))
    }

    @Test
    fun `public label policy fails closed before preferences load`() {
        assertTrue(PreferencesManager(context).shouldHideLabelsOnPublicSurfaces())
    }

    @Test
    fun `auto stop preserves finished state and leaves a passive notification`() {
        TimerStore(context).upsert(
            PersistedTimerRecord(3, "Pasta", 60, 0, TimerState.FINISHED)
        )
        service.onStartCommand(fireIntent(3, "Pasta"), 0, 1)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(3))

        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(TimerState.FINISHED, TimerStore(context).loadRecords().single().state)
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        assertNotNull(notifications.getNotification(7_003))
        assertTrue("auto-silence closes the finished screen", TimerAlarmService.finished.value.isEmpty())
    }

    @Test
    fun `a ringing timer opens the finished screen and a tap still opens the app`() {
        service.onStartCommand(fireIntent(4, "Tea"), 0, 1)

        val notification = service.buildNotification(hidePublicLabel = true)

        assertEquals(
            TimerFinishedActivity::class.java.name,
            shadowOf(notification.fullScreenIntent).savedIntent.component?.className
        )
        assertEquals(
            MainActivity::class.java.name,
            shadowOf(notification.contentIntent).savedIntent.component?.className
        )
        assertEquals(
            MainActivity::class.java.name,
            shadowOf(notification.publicVersion.contentIntent).savedIntent.component?.className
        )
    }

    @Test
    fun `the finished screen's list follows what is ringing`() {
        val store = TimerStore(context)
        listOf(1 to "Tea", 2 to "Rice", 3 to "Eggs").forEach { (id, label) ->
            store.upsert(PersistedTimerRecord(id, label, 60, 0, TimerState.FINISHED))
        }
        service.onStartCommand(fireIntent(1, "Tea"), 0, 1)
        service.onStartCommand(fireIntent(2, "Rice"), 0, 2)
        service.onStartCommand(fireIntent(3, "Eggs"), 0, 3)
        assertEquals(listOf(1, 2, 3), TimerAlarmService.finished.value.map { it.id })

        service.onStartCommand(
            Intent(context, TimerAlarmService::class.java)
                .setAction(TimerAlarmService.ACTION_DISMISS)
                .putExtra(TimerAlarmService.EXTRA_TIMER_ID, 1),
            0,
            4
        )
        service.onStartCommand(restartIntent(2), 0, 5)
        assertEquals(listOf(TimerAlert(3, "Eggs")), TimerAlarmService.finished.value)

        service.onStartCommand(
            Intent(context, TimerAlarmService::class.java).setAction(TimerAlarmService.ACTION_DISMISS_ALL),
            0,
            6
        )
        assertTrue(TimerAlarmService.finished.value.isEmpty())
    }

    // Android 14 is where an ongoing notification can be swiped away.
    @Test
    @Config(sdk = [34])
    fun `swiped away while it rings the notification comes back quietly, and never after stop`() {
        val manager = context.getSystemService(NotificationManager::class.java)
        service.onStartCommand(fireIntent(4, "Tea"), 0, 1)
        val posted = requireNotNull(shadowOf(service).lastForegroundNotification)
        manager.cancel(TimerAlarmService.NOTIFICATION_ID)

        posted.deleteIntent.send()
        shadowOf(Looper.getMainLooper()).idle()

        val back = shadowOf(manager).getNotification(TimerAlarmService.NOTIFICATION_ID)
        assertNotNull("a ringing timer was left without Stop", back)
        assertNull("it opened the finished screen again", back!!.fullScreenIntent)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, back.groupAlertBehavior)
        assertEquals(posted.actions.map { it.title.toString() }, back.actions.map { it.title.toString() })

        service.onStartCommand(
            Intent(context, TimerAlarmService::class.java).setAction(TimerAlarmService.ACTION_DISMISS_ALL),
            0,
            2
        )
        manager.cancel(TimerAlarmService.NOTIFICATION_ID)
        back.deleteIntent.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(manager).getNotification(TimerAlarmService.NOTIFICATION_ID))
    }

    @Test
    fun `the finished text names a lone timer and counts several`() {
        assertEquals("Timer", finishedTimersText(context, emptyList()))
        assertEquals("Tea", finishedTimersText(context, listOf(TimerAlert(1, "Tea"))))
        assertEquals("Timer", finishedTimersText(context, listOf(TimerAlert(1, " "))))
        assertEquals(
            "2 timers finished",
            finishedTimersText(context, listOf(TimerAlert(1, "Tea"), TimerAlert(2, "Rice")))
        )
    }

    @Test
    fun `ringing timer requests alarm audio focus, holds wake lock, and releases both on dismiss`() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val shadowAudio = shadowOf(audioManager)

        service.onStartCommand(fireIntent(11, "Bread"), 0, 1)

        val focusReq = shadowAudio.lastAudioFocusRequest?.audioFocusRequest
        assertNotNull("TimerAlarmService must request alarm audio focus", focusReq)
        assertEquals(AudioAttributes.USAGE_ALARM, focusReq!!.audioAttributes.usage)
        val wakeLock = ShadowPowerManager.getLatestWakeLock()
        assertNotNull("TimerAlarmService must acquire a partial wake lock while ringing", wakeLock)
        assertTrue("Wake lock must be held while timer rings", wakeLock!!.isHeld)

        service.onStartCommand(
            Intent(context, TimerAlarmService::class.java).setAction(TimerAlarmService.ACTION_DISMISS_ALL),
            0,
            2
        )

        assertEquals(focusReq, shadowAudio.lastAbandonedAudioFocusRequest)
        assertTrue("Wake lock must be released once timer stops", !wakeLock.isHeld)
    }

    @Test
    fun `second timer fire releases its delivery wake lock without touching AlarmDeliveryWakeLock`() {
        val alarmLock = com.sysadmindoc.alarmclock.receiver.AlarmDeliveryWakeLock.acquire(context)
        try {
            service.onStartCommand(fireIntent(12, "Tea"), 0, 1)
            val secondDelivery = TimerDeliveryWakeLock.acquire(context)
            assertTrue("Second timer delivery lock should start held", secondDelivery?.isHeld == true)

            service.onStartCommand(fireIntent(13, "Pasta"), 0, 2)
            assertTrue("Second timer delivery lock must be released on ACTION_FIRED", secondDelivery?.isHeld == false)

            service.onStartCommand(
                Intent(context, TimerAlarmService::class.java).setAction(TimerAlarmService.ACTION_DISMISS_ALL),
                0,
                3
            )
            assertTrue("Dismissing a timer must not release AlarmDeliveryWakeLock", alarmLock?.isHeld == true)
        } finally {
            com.sysadmindoc.alarmclock.receiver.AlarmDeliveryWakeLock.releaseActive()
            TimerDeliveryWakeLock.releaseActive()
        }
    }

    private fun fireIntent(id: Int, label: String): Intent =
        Intent(context, TimerAlarmService::class.java)
            .setAction(TimerAlarmService.ACTION_FIRED)
            .putExtra(TimerAlarmService.EXTRA_TIMER_ID, id)
            .putExtra(TimerAlarmService.EXTRA_LABEL, label)

    private fun restartIntent(id: Int): Intent =
        Intent(context, TimerAlarmService::class.java)
            .setAction(TimerAlarmService.ACTION_RESTART)
            .putExtra(TimerAlarmService.EXTRA_TIMER_ID, id)
}
