package com.sysadmindoc.alarmclock.domain

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import dagger.hilt.android.EntryPointAccessors
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the phone can do to an alarm that's already set: move the clock or the
 * time zone, take a permission away, restart, or kill the app.
 *
 * The clock tests run by themselves. The rest need something done from outside
 * the app's process between two runs, so they only run when
 * scripts/emulator_smoke.py asks for them with `-e phase <name>`. Emulators only.
 */
@RunWith(AndroidJUnit4::class)
class AlarmRecoveryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val app = EntryPointAccessors.fromApplication(context, AlarmClockApp.AppEntryPoint::class.java)
    private val alarms = app.alarmRepository()
    private val scheduler = app.alarmScheduler()

    @Test
    fun aNewTimeZoneKeepsTheRingOnTheWallClock() = runBlocking {
        val home = TimeZone.getDefault().id
        val away = if (home == "Asia/Tokyo") "Europe/Berlin" else "Asia/Tokyo"
        val id = saveDaily(LocalTime.of(7, 30))
        try {
            shell("cmd alarm set-timezone $away")

            assertEquals(LocalTime.of(7, 30), waitForRing(id, ZoneId.of(away)))
        } finally {
            shell("cmd alarm set-timezone $home")
            alarms.deleteById(id)
            scheduler.cancel(id)
        }
    }

    @Test
    fun aClockSetPastTheRingArmsTheNextDay() = runBlocking {
        val autoTime = shell("settings get global auto_time").trim()
        val before = System.currentTimeMillis()
        val id = saveDaily(LocalTime.now().plusMinutes(90).withSecond(0).withNano(0))
        val firstRing = alarms.getById(id)!!.nextTriggerTime
        try {
            shell("settings put global auto_time 0")
            shell("cmd alarm set-time ${firstRing + 3_600_000L}")

            var next = firstRing
            repeat(60) {
                if (next > firstRing) return@repeat
                delay(500L)
                next = alarms.getById(id)!!.nextTriggerTime
            }
            assertTrue("Still armed for the day that's over", next > System.currentTimeMillis())
            assertEquals(ringTime(firstRing, ZoneId.systemDefault()), ringTime(next, ZoneId.systemDefault()))
        } finally {
            shell("cmd alarm set-time ${before + 60_000L}")
            shell("settings put global auto_time $autoTime")
            alarms.deleteById(id)
            scheduler.cancel(id)
        }
    }

    /** Run after `pm revoke … POST_NOTIFICATIONS`. The sound matters more than the notice. */
    @Test
    fun ringsWithoutNotificationPermission() = runBlocking {
        assumeTrue(phase() == "no-notifications")
        assertFalse(context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
        app.alarmIncidentRepository().clearHistory()
        val at = System.currentTimeMillis() + 8_000L
        val ring = Calendar.getInstance().apply { timeInMillis = at }
        val id = alarms.save(
            quiet(ring.get(Calendar.HOUR_OF_DAY), ring.get(Calendar.MINUTE), "No notifications")
        )
        try {
            assertTrue(scheduler.scheduleAt(alarms.getById(id)!!, at))
            var codes = emptyList<String>()
            repeat(50) {
                if (codes.any { it in PLAYING }) return@repeat
                delay(500L)
                codes = app.alarmIncidentRepository().getRecent(100)
                    .filter { it.alarmId == id }.map(AlarmIncidentEvent::reasonCode)
            }
            assertTrue("The alarm made no sound: $codes", codes.any { it in PLAYING })
        } finally {
            context.startService(AlarmFireDismissContract.dismissServiceIntent(context, id, at))
            delay(1_500L)
            scheduler.cancel(id)
            alarms.deleteById(id)
        }
    }

    /** Run after `appops set … SCHEDULE_EXACT_ALARM deny`, which only Android 12 and 12L allow. */
    @Test
    fun claimsNoRingWithoutExactAlarmAccess() = runBlocking {
        assumeTrue(phase() == "no-exact-alarms")
        assertTrue(Build.VERSION.SDK_INT in 31..32)
        assertFalse(context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())

        val id = saveDaily(LocalTime.of(5, 45), RECOVERY_LABEL)

        assertEquals("The list would promise a ring Android refused", 0L, alarms.getById(id)!!.nextTriggerTime)
        assertTrue("The alarm itself has to stay on for when access comes back", alarms.getById(id)!!.isEnabled)
    }

    /** Leaves one alarm behind for a restart from outside. */
    @Test
    fun leaveAnAlarmBehind() = runBlocking {
        assumeTrue(phase() == "prepare")
        // A run that failed halfway leaves one that would be counted again.
        leftBehind().forEach { clear(it.id) }
        saveDaily(LocalTime.now().plusHours(3).withSecond(0).withNano(0), RECOVERY_LABEL)
        Unit
    }

    /** The host has already checked `dumpsys alarm`; this checks what the app itself believes, then cleans up. */
    @Test
    fun theAlarmLeftBehindIsStillArmed() = runBlocking {
        assumeTrue(phase() == "verify")
        val left = leftBehind()
        try {
            assertEquals("Exactly one alarm was left behind", 1, left.size)
            assertTrue(left.single().isEnabled)
            assertTrue("Not armed: ${left.single().nextTriggerTime}", left.single().nextTriggerTime > System.currentTimeMillis())
        } finally {
            left.forEach { clear(it.id) }
        }
    }

    private suspend fun leftBehind() = alarms.getAll().filter { it.label == RECOVERY_LABEL }

    private suspend fun clear(id: Long) {
        scheduler.cancel(id)
        alarms.deleteById(id)
    }

    private suspend fun saveDaily(time: LocalTime, label: String = "Recovery check"): Long {
        val id = alarms.save(quiet(time.hour, time.minute, label).copy(repeatDays = DayOfWeek.entries.toSet()))
        scheduler.schedule(alarms.getById(id)!!)
        return id
    }

    private fun quiet(hour: Int, minute: Int, label: String) = Alarm(
        hour = hour,
        minute = minute,
        label = label,
        isEnabled = true,
        vibrationEnabled = false,
        overrideSystemVolume = false,
        gradualVolumeSeconds = 0,
        challengeType = "NONE"
    )

    /** The wall-clock time of the ring once the app has re-armed it for [zone]. */
    private suspend fun waitForRing(id: Long, zone: ZoneId): LocalTime {
        val before = alarms.getById(id)!!.nextTriggerTime
        repeat(60) {
            val now = alarms.getById(id)!!.nextTriggerTime
            if (now != before) return ringTime(now, zone)
            delay(500L)
        }
        return ringTime(before, zone)
    }

    private fun ringTime(millis: Long, zone: ZoneId): LocalTime = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()

    private fun phase(): String? = InstrumentationRegistry.getArguments().getString("phase")

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private companion object {
        const val RECOVERY_LABEL = "Left behind for the smoke run"
        val PLAYING = setOf(
            "MEDIA3_PLAYER_STARTED", "MEDIA_PLAYER_STARTED", "DEFAULT_FALLBACK_STARTED", "BUNDLED_FALLBACK_TONE_STARTED"
        )
    }
}
