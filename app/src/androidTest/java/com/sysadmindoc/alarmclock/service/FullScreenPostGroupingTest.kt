package com.sysadmindoc.alarmclock.service

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.receiver.WakeConfirmReceiver
import com.sysadmindoc.alarmclock.ui.alarmfiring.AlarmFiringActivity
import com.sysadmindoc.alarmclock.ui.alarmfiring.WakeConfirmActivity
import com.sysadmindoc.alarmclock.worker.WakeConfirmWorker
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android 16 bundles an app's notifications once it has a few up and silences
 * the bundled ones, and a silenced notification never opens its full-screen
 * page. The wake check and the ring's fallback both rely on that page, so each
 * has to open over a PIN lock with several of the app's notices already there.
 *
 * Run it only on a headless emulator started with -no-audio. It sets and
 * clears the emulator's PIN.
 */
@RunWith(AndroidJUnit4::class)
class FullScreenPostGroupingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val entryPoint = EntryPointAccessors.fromApplication(
        context,
        AlarmClockApp.AppEntryPoint::class.java
    )
    private val powerManager = context.getSystemService(PowerManager::class.java)!!
    private val keyguardManager = context.getSystemService(KeyguardManager::class.java)!!
    private val notificationManager = context.getSystemService(NotificationManager::class.java)!!
    private var alarmId = 0L

    @Before
    fun setUp(): Unit = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS
            )
        }
        alarmId = entryPoint.alarmRepository().save(
            Alarm(
                hour = 6,
                minute = 0,
                label = "Grouping",
                isEnabled = false,
                ringtoneUri = "silent",
                vibrationEnabled = false,
                wakeConfirmEnabled = true,
                challengeType = "NONE"
            )
        )
        shell("locksettings set-pin $PIN")
        fillTheShade()
        lock()
    }

    @After
    fun tearDown(): Unit = runBlocking {
        WakeConfirmReceiver.cancel(context, alarmId)
        AlarmFullScreenFallback.stopTone(context)
        // The screen the fallback opens starts the ring it stands in for.
        AlarmService.activeAlarm.get()?.let { ring ->
            context.startService(
                AlarmFireDismissContract.dismissServiceIntent(context, ring.alarmId, ring.scheduledAt, ring.fireId)
            )
            waitUntil { AlarmService.activeAlarm.get() == null }
        }
        finish(WakeConfirmActivity::class.java)
        finish(AlarmFiringActivity::class.java)
        notificationManager.cancelAll()
        entryPoint.alarmRepository().deleteById(alarmId)
        unlock()
        shell("locksettings clear --old $PIN")
    }

    @Test
    fun theWakeCheckOpensOverTheLockScreen() = runBlocking {
        WakeConfirmReceiver().handlePrompt(
            context = context,
            entryPoint = entryPoint,
            alarmId = alarmId,
            fireId = "grouping",
            scheduledAt = System.currentTimeMillis(),
            refireCount = 0,
            testRun = false
        )

        assertOpened(WakeConfirmActivity::class.java, WakeConfirmWorker.notificationId(alarmId))
    }

    @Test
    fun theFallbackOpensTheRingingScreenOverTheLockScreen() = runBlocking {
        val alarm = checkNotNull(entryPoint.alarmRepository().getById(alarmId))
        val posted = AlarmFullScreenFallback.post(
            context = context,
            alarm = alarm,
            scheduledAt = System.currentTimeMillis(),
            fireId = "grouping",
            hideLabel = false
        )
        assertTrue("The fallback wasn't posted", posted)

        assertOpened(AlarmFiringActivity::class.java, AlarmService.NOTIFICATION_ID)
    }

    /** Four plain notices, as a few timers and reminders leave them, and time for Android to bundle them. */
    private suspend fun fillTheShade() {
        repeat(FILLERS) { index ->
            notificationManager.notify(
                FILLER_ID + index,
                NotificationCompat.Builder(context, AlarmService.CHANNEL_ALARM)
                    .setSmallIcon(R.drawable.ic_alarm)
                    .setContentTitle("Notice ${index + 1}")
                    .build()
            )
        }
        delay(BUNDLE_WAIT_MS)
        assertEquals(
            "The four notices aren't all showing",
            FILLERS,
            notificationManager.activeNotifications.count { it.id in FILLER_ID until FILLER_ID + FILLERS }
        )
    }

    private suspend fun lock() {
        shell("input keyevent KEYCODE_SLEEP")
        waitUntil { !powerManager.isInteractive && keyguardManager.isDeviceLocked }
        assertTrue("The screen is still on", !powerManager.isInteractive)
        assertTrue("The PIN lock isn't up", keyguardManager.isDeviceLocked)
    }

    /** Comes before the PIN is removed: doing that to a locked phone leaves Android 16's lock screen stuck. */
    private suspend fun unlock() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        delay(1_000L)
        shell("input text $PIN")
        shell("input keyevent KEYCODE_ENTER")
        waitUntil { !keyguardManager.isKeyguardLocked }
    }

    private suspend fun assertOpened(screen: Class<out Activity>, notificationId: Int) {
        waitUntil { resumed(screen) != null }
        val post = notificationManager.activeNotifications.firstOrNull { it.id == notificationId }
        assertNotNull(
            "${screen.simpleName} never opened. Its notification: ${post?.notification?.describe()}",
            resumed(screen)
        )
        assertTrue("The screen stayed off", powerManager.isInteractive)
        assertTrue("The page opened by unlocking the phone", keyguardManager.isDeviceLocked)
    }

    private fun Notification.describe() =
        "group=$group flags=0x${flags.toString(16)} fullScreen=${fullScreenIntent != null}"

    private suspend fun waitUntil(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + OPEN_WAIT_MS
        while (!done() && System.currentTimeMillis() < deadline) delay(250L)
    }

    private fun resumed(screen: Class<out Activity>): Activity? {
        var found: Activity? = null
        instrumentation.runOnMainSync {
            found = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .firstOrNull(screen::isInstance)
        }
        return found
    }

    private fun finish(screen: Class<out Activity>) = instrumentation.runOnMainSync {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        listOf(Stage.RESUMED, Stage.PAUSED, Stage.STOPPED)
            .flatMap { monitor.getActivitiesInStage(it) }
            .filter(screen::isInstance)
            .forEach { it.finish() }
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).use { it.readBytes() }
    }

    private companion object {
        const val PIN = "1234"
        const val FILLERS = 4
        const val FILLER_ID = 41_000
        const val BUNDLE_WAIT_MS = 5_000L
        const val OPEN_WAIT_MS = 20_000L
    }
}
