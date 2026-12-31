package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.Vibrator
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.ConcurrentHashMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

/** The service asks for audio focus right before it plays, so that marks the sound here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SoundDelayRingTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Suppress("DEPRECATION")
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    /** Reason code to the time it was logged. */
    private val logged = ConcurrentHashMap<String, Long>()
    private var service: AlarmService? = null
    private var rangAt = 0L

    private val soundPlays get() = shadowOf(audio).lastAudioFocusRequest != null

    @Before
    fun setUp() {
        shadowOf(vibrator).setHasVibrator(true)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(SynchronousExecutor())
                .build()
        )
    }

    @After
    fun tearDown() {
        service?.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
        AlarmRuntimeState.clear(context, 1L)
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun `it vibrates at once and the sound comes after the delay`() {
        ring(alarm(delaySeconds = 4).copy(vibrationDelaySeconds = 600))

        await("nothing vibrated") { shadowOf(vibrator).isVibrating }
        await("the delay was never logged") { logged.containsKey(AlarmSoundDelay.REASON_DELAYED) }
        assertTrue("the sound didn't wait", !soundPlays)
        await("the screen has nothing to show") { AlarmSoundDelay.soundStartsAt(1L) != null }

        await("the sound never came") { soundPlays }
        val waited = System.nanoTime() / 1_000_000 - rangAt
        assertTrue("the sound came after only $waited ms", waited >= 3_900)
        assertNull(AlarmSoundDelay.soundStartsAt(1L))
    }

    @Test
    fun `snoozing during the wait cancels the sound`() = endsBeforeTheSound(AlarmService.ACTION_SNOOZE)

    @Test
    fun `dismissing during the wait cancels the sound`() = endsBeforeTheSound(AlarmService.ACTION_DISMISS)

    @Test
    fun `without a vibrator or a flash the sound starts at once`() {
        shadowOf(vibrator).setHasVibrator(false)
        ring(alarm(delaySeconds = 600))
        await("the alarm rang in silence") { soundPlays }
        assertNull(AlarmSoundDelay.soundStartsAt(1L))
    }

    @Test
    fun `with vibration switched off in the phone's settings the sound starts at once`() {
        Settings.System.putInt(context.contentResolver, "vibrate_on", 0)
        ring(alarm(delaySeconds = 600))
        await("the alarm rang in silence") { soundPlays }
    }

    @Test
    fun `with only a flash that can't run the sound starts at once`() {
        // Robolectric's phone has no camera, like one whose torch is in use.
        ring(alarm(delaySeconds = 600).copy(vibrationEnabled = false, flashlightStrobe = true))
        await("the alarm rang in silence") { soundPlays }
    }

    @Test
    fun `the backup sound counts from the delayed sound`() {
        ring(alarm(delaySeconds = 2).copy(backupSoundEnabled = true, backupSoundDelaySec = 5))
        await("the sound never came") { soundPlays }
        val soundAt = System.nanoTime() / 1_000_000
        await("the backup sound never came") { logged.containsKey("BACKUP_SOUND_ESCALATED") }
        val after = logged.getValue("BACKUP_SOUND_ESCALATED") - soundAt
        assertTrue("the backup sound came $after ms after the sound", after >= 4_500)
    }

    private fun endsBeforeTheSound(action: String) {
        val service = ring(alarm(delaySeconds = 4))
        await("the sound never started waiting") { AlarmSoundDelay.soundStartsAt(1L) != null }
        val soundAt = AlarmSoundDelay.soundStartsAt(1L)!!

        service.onStartCommand(command(action), 0, 2)
        await("the ring never ended") { AlarmSoundDelay.soundStartsAt(1L) == null }

        while (System.currentTimeMillis() < soundAt + 500L) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertEquals("the sound came after the alarm was over", false, soundPlays)
    }

    private fun alarm(delaySeconds: Int) = Alarm(
        id = 1L,
        hour = 7,
        minute = 0,
        vibrationEnabled = true,
        backupSoundEnabled = false,
        gradualVolumeSeconds = 0,
        soundDelaySeconds = delaySeconds
    )

    private fun command(action: String) = Intent(context, AlarmService::class.java)
        .setAction(action)
        .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 1L)
        .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        .putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, "fire-1")

    private fun ring(alarm: Alarm): AlarmService {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        AlarmService.createNotificationChannels(context)
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(1L) } returns alarm
        val scheduler = mockk<AlarmScheduler>(relaxed = true)
        coEvery { scheduler.scheduleSnoozeAt(any(), any()) } returns true
        val incidents = mockk<AlarmIncidentRepository>(relaxed = true)
        coEvery {
            incidents.record(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            logged[arg<String>(6)] = System.nanoTime() / 1_000_000
            1L
        }
        every {
            incidents.recordAsync(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            logged[arg<String>(6)] = System.nanoTime() / 1_000_000
        }
        // Not created: onCreate asks Hilt for what is handed over here.
        val created = Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = scheduler
            it.eventRepository = mockk(relaxed = true)
            it.alarmIncidentRepository = incidents
            it.preferencesManager = preferences
            it.webhookService = mockk(relaxed = true)
            it.homeAssistantClient = mockk(relaxed = true)
            it.wearNextAlarmBridge = mockk(relaxed = true)
            it.dismissActionExecutor = mockk(relaxed = true)
            it.weatherRepository = mockk(relaxed = true)
            it.calendarRepository = mockk(relaxed = true)
        }
        service = created
        rangAt = System.nanoTime() / 1_000_000
        created.onStartCommand(command(AlarmService.ACTION_START_ALARM), 0, 1)
        await("the alarm never rang") { AlarmService.activeAlarm.get()?.alarmId == 1L }
        return created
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
