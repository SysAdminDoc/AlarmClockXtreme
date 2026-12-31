package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

/**
 * A station that closes the connection ends the stream without an error. The
 * alarm then went on without a sound until it silenced itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RadioStreamEndTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val incidents = mockk<AlarmIncidentRepository>(relaxed = true)
    private lateinit var service: AlarmService

    @Before
    fun setUp() {
        val alarm = Alarm(id = 9L, hour = 7, minute = 0, internetRadioUrl = "https://radio.invalid/stream")
        val preferences = mockk<PreferencesManager>(relaxed = true)
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val alarms = mockk<AlarmRepository>(relaxed = true)
        coEvery { alarms.getById(9L) } returns alarm
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(30_000, 0) }
        // Not created: onCreate asks Hilt for what is handed over here.
        service = Robolectric.buildService(AlarmService::class.java).get().also {
            it.repository = alarms
            it.alarmScheduler = mockk(relaxed = true)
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
        AlarmService.createNotificationChannels(context)
    }

    @After
    fun tearDown() {
        service.destroyAndWait()
        AlarmService.activeAlarm.set(null)
        AlarmRuntimeState.clearActiveRing(context)
    }

    @Test
    fun `a stream that ends hands over to a tone`() {
        service.onStartCommand(
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_START_ALARM)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, 9L)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis()),
            0,
            1
        )
        await("the stream never started") { playback() is Media3AlarmPlaybackPlayer }

        // An empty playlist is how the player reports the end of what it had.
        exoPlayer(playback()!!).clearMediaItems()

        await("nothing took over from the stream") { playback() is MediaPlayerAlarmPlaybackPlayer }
        verify {
            incidents.recordAsync(
                9L, any(), any(), any(),
                AlarmIncidentEvent.TYPE_AUDIO,
                AlarmIncidentEvent.STATUS_FAILED,
                "MEDIA3_INTERNET_RADIO_ENDED",
                any(), any()
            )
        }
    }

    private fun await(failure: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(failure, done())
    }

    private fun playback(): AlarmPlaybackPlayer? = AlarmService::class.java.getDeclaredField("alarmPlayback")
        .apply { isAccessible = true }
        .get(service) as AlarmPlaybackPlayer?

    private fun exoPlayer(playback: AlarmPlaybackPlayer): ExoPlayer =
        Media3AlarmPlaybackPlayer::class.java.getDeclaredField("player")
            .apply { isAccessible = true }
            .get(playback) as ExoPlayer
}
