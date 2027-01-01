package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringActivity
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * The alarm fire path on a real Android build, end to end. An exact alarm set
 * through AlarmScheduler reaches AlarmReceiver, the receiver starts
 * AlarmService in the foreground, the service posts the ringing notification,
 * and the ringing screen comes up. Each case changes one condition a phone
 * meets overnight.
 *
 * This rings. Run it only on a headless emulator started with -no-audio,
 * through `adb -s <emulator> shell am instrument`, never through
 * connectedAndroidTest while a phone is attached.
 */
@RunWith(AndroidJUnit4::class)
class AlarmFireReliabilitySmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val entryPoint = EntryPointAccessors.fromApplication(
        context,
        AlarmClockApp.AppEntryPoint::class.java
    )
    private val powerManager = context.getSystemService(PowerManager::class.java)!!
    private val notificationManager = context.getSystemService(NotificationManager::class.java)!!
    private val restoreCommands = mutableListOf<String>()
    private var alarmId = 0L
    private var triggerAt = 0L

    @Before
    fun setUp(): Unit = runBlocking {
        grantNotificationPermission()
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        entryPoint.alarmIncidentRepository().clearHistory()
    }

    @After
    fun tearDown(): Unit = runBlocking {
        if (alarmId != 0L) {
            runCatching {
                context.startService(
                    AlarmFireDismissContract.dismissServiceIntent(context, alarmId, triggerAt)
                )
            }
            delay(1_500L)
            entryPoint.alarmScheduler().cancel(alarmId)
            entryPoint.alarmRepository().deleteById(alarmId)
        }
        finishFiringActivities()
        restoreCommands.asReversed().forEach { shell(it) }
        shell("input keyevent KEYCODE_WAKEUP")
    }

    @Test
    fun screenOffFireWakesIntoTheRingingScreen() = runBlocking {
        scheduleSmokeAlarm("Fire smoke, screen off")
        screenOff()

        assertRangOnScreen()
    }

    @Test
    fun fireWithTheLauncherOnTopBringsUpTheRingingScreen() = runBlocking {
        scheduleSmokeAlarm("Fire smoke, launcher on top")
        shell("input keyevent KEYCODE_HOME")
        delay(750L)

        assertRangOnScreen()
    }

    @Test
    fun deepDozeDoesNotHoldTheAlarmBack() = runBlocking {
        // Android won't go idle with an alarm due in the next half hour, so the
        // phone sleeps first and the alarm is set while it does.
        screenOff()
        restoreCommands += "dumpsys battery reset"
        shell("dumpsys battery unplug")
        restoreCommands += "dumpsys deviceidle unforce"
        shell("dumpsys deviceidle force-idle deep")
        assertEquals(
            "The emulator did not enter deep Doze",
            "IDLE",
            shellOutput("dumpsys deviceidle get deep").trim()
        )
        scheduleSmokeAlarm("Fire smoke, deep Doze")

        assertRangOnScreen()
    }

    @Test
    fun deniedFullScreenIntentStillPostsTheRingingNotification() = runBlocking {
        assumeTrue(
            "The full-screen intent app-op exists from Android 14",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        val originalMode = fullScreenIntentMode()
        // Settings writes this one for the whole app ID, which outranks the package's own mode.
        restoreCommands += "appops set --uid ${context.packageName} USE_FULL_SCREEN_INTENT $originalMode"
        shell("appops set --uid ${context.packageName} USE_FULL_SCREEN_INTENT deny")
        assertFalse(
            "The full-screen intent permission was not revoked",
            notificationManager.canUseFullScreenIntent()
        )
        scheduleSmokeAlarm("Fire smoke, no full-screen intent")
        screenOff()

        val events = waitForEvents { codes -> "ALARM_NOTIFICATION_POSTED" in codes }
        assertDeliveredOnTime(events)
        val codes = events.map { it.reasonCode }
        assertTrue("The receiver never started the alarm service: $codes", "START_FOREGROUND_SERVICE" in codes)
        assertTrue("The ringing notification was never posted: $codes", "ALARM_NOTIFICATION_POSTED" in codes)
        assertRingingNotificationShowing()
        val channel = notificationManager.getNotificationChannel(AlarmService.CHANNEL_ALARM)
        assertNotNull("The alarm notification channel is missing", channel)
        assertTrue(
            "The alarm channel can't show a heads-up notification (importance ${channel!!.importance})",
            channel.importance >= NotificationManager.IMPORTANCE_HIGH
        )
    }

    private suspend fun scheduleSmokeAlarm(label: String) {
        triggerAt = System.currentTimeMillis() + FIRE_DELAY_MS
        val trigger = Calendar.getInstance().apply { timeInMillis = triggerAt }
        val alarm = Alarm(
            hour = trigger.get(Calendar.HOUR_OF_DAY),
            minute = trigger.get(Calendar.MINUTE),
            label = label,
            isEnabled = true,
            vibrationEnabled = false,
            overrideSystemVolume = false,
            gradualVolumeSeconds = 0,
            challengeType = "NONE"
        )
        alarmId = entryPoint.alarmRepository().save(alarm)
        val scheduled = entryPoint.alarmScheduler().scheduleAt(alarm.copy(id = alarmId), triggerAt)
        assertTrue("AlarmScheduler refused the exact alarm (exact alarms or pause)", scheduled)
    }

    private suspend fun assertRangOnScreen() {
        val events = waitForEvents { codes -> "FIRING_ACTIVITY_LAUNCHED" in codes }
        assertDeliveredOnTime(events)
        val codes = events.map { it.reasonCode }
        assertTrue("The receiver never started the alarm service: $codes", "START_FOREGROUND_SERVICE" in codes)
        assertTrue("The ringing notification was never posted: $codes", "ALARM_NOTIFICATION_POSTED" in codes)
        assertTrue("The service never launched the ringing screen: $codes", "FIRING_ACTIVITY_LAUNCHED" in codes)
        assertNotNull("The ringing screen never came up: $codes", waitForFiringActivity())
        assertTrue("The screen is still off while the alarm rings", powerManager.isInteractive)
        assertRingingNotificationShowing()
    }

    private fun assertDeliveredOnTime(events: List<AlarmIncidentEvent>) {
        val delivered = events.firstOrNull {
            it.reasonCode == AlarmIncidentEvent.REASON_ALARM_MANAGER_DELIVERED
        }
        assertNotNull(
            "AlarmManager never delivered the alarm: ${events.map { it.reasonCode }}",
            delivered
        )
        val lateMs = delivered!!.eventAt - triggerAt
        assertTrue("The alarm was delivered $lateMs ms early", lateMs >= -EARLY_TOLERANCE_MS)
        assertTrue("The alarm was delivered $lateMs ms late", lateMs <= MAX_LATE_MS)
    }

    private fun assertRingingNotificationShowing() {
        val ringing = notificationManager.activeNotifications.firstOrNull {
            it.id == AlarmService.NOTIFICATION_ID
        }
        assertNotNull("No ringing notification is showing", ringing)
        assertEquals(
            "The ringing notification isn't in the alarm category",
            Notification.CATEGORY_ALARM,
            ringing!!.notification.category
        )
    }

    private suspend fun waitForEvents(
        done: (List<String>) -> Boolean
    ): List<AlarmIncidentEvent> {
        val incidents = entryPoint.alarmIncidentRepository()
        val deadline = triggerAt + MAX_LATE_MS + EVENT_WAIT_MS
        var events = emptyList<AlarmIncidentEvent>()
        while (System.currentTimeMillis() < deadline) {
            events = incidents.getRecent(200).filter { it.alarmId == alarmId }.sortedBy { it.eventAt }
            if (done(events.map { it.reasonCode })) return events
            delay(500L)
        }
        return events
    }

    private suspend fun waitForFiringActivity(): AlarmFiringActivity? {
        repeat(40) {
            resumedFiringActivity()?.let { return it }
            delay(250L)
        }
        return resumedFiringActivity()
    }

    private fun resumedFiringActivity(): AlarmFiringActivity? {
        var activity: AlarmFiringActivity? = null
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<AlarmFiringActivity>()
                .firstOrNull()
        }
        return activity
    }

    private fun finishFiringActivities() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            listOf(Stage.RESUMED, Stage.PAUSED, Stage.STOPPED)
                .flatMap { stage -> monitor.getActivitiesInStage(stage) }
                .filterIsInstance<AlarmFiringActivity>()
                .forEach { it.finish() }
        }
    }

    private suspend fun screenOff() {
        shell("input keyevent KEYCODE_SLEEP")
        repeat(10) {
            if (!powerManager.isInteractive) return
            delay(250L)
        }
        assertFalse("The screen did not turn off before the alarm", powerManager.isInteractive)
    }

    private fun fullScreenIntentMode(): String {
        val line = shellOutput("appops get ${context.packageName} USE_FULL_SCREEN_INTENT")
        return listOf("allow", "ignore", "deny", "foreground")
            .firstOrNull { mode -> line.contains("USE_FULL_SCREEN_INTENT: $mode") }
            ?: "default"
    }

    private fun grantNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName,
            Manifest.permission.POST_NOTIFICATIONS
        )
    }

    private fun shell(command: String) {
        shellOutput(command)
    }

    private fun shellOutput(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }

    private companion object {
        const val FIRE_DELAY_MS = 10_000L
        const val EARLY_TOLERANCE_MS = 250L
        const val MAX_LATE_MS = 5_000L
        const val EVENT_WAIT_MS = 20_000L
    }
}
