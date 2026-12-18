package com.sysadmindoc.alarmclock

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmReceiver
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmService
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.AlarmStreamVolume
import com.sysadmindoc.alarmclock.ui.components.isAllowedWindyEmbedUri
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AuditFixesTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun callAudioModeMatchesRingingAndActiveCallsOnly() {
        assertTrue(AlarmService.isCallAudioMode(AudioManager.MODE_RINGTONE))
        assertTrue(AlarmService.isCallAudioMode(AudioManager.MODE_IN_CALL))
        assertTrue(AlarmService.isCallAudioMode(AudioManager.MODE_CALL_SCREENING))
        assertFalse(AlarmService.isCallAudioMode(AudioManager.MODE_NORMAL))
        // A VoIP or voice-chat session can last all night; it must not mute the alarm.
        assertFalse(AlarmService.isCallAudioMode(AudioManager.MODE_IN_COMMUNICATION))
    }

    @Test
    fun ensureAudibleIfZeroRaisesSilentAlarmStream() {
        val audioManager = mockk<AudioManager>(relaxed = true)
        every { audioManager.isVolumeFixed } returns false
        every { audioManager.getStreamVolume(AudioManager.STREAM_ALARM) } returns 0
        every { audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM) } returns 10

        val streamVolume = AlarmStreamVolume(audioManager)
        assertTrue(streamVolume.ensureAudibleIfZero())
        verify { audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0) }
    }

    @Test
    fun ensureAudibleIfZeroDoesNotTouchAudibleOrFixedStreams() {
        val audible = mockk<AudioManager>(relaxed = true)
        every { audible.isVolumeFixed } returns false
        every { audible.getStreamVolume(AudioManager.STREAM_ALARM) } returns 3
        assertFalse(AlarmStreamVolume(audible).ensureAudibleIfZero())

        val fixed = mockk<AudioManager>(relaxed = true)
        every { fixed.isVolumeFixed } returns true
        every { fixed.getStreamVolume(AudioManager.STREAM_ALARM) } returns 0
        assertFalse(AlarmStreamVolume(fixed).ensureAudibleIfZero())
    }

    @Test
    fun windyEmbedAllowlistAcceptsOnlyHttpsEmbedHost() {
        assertTrue(isAllowedWindyEmbedUri(Uri.parse("https://embed.windy.com/embed2.html?lat=39.5")))
        assertFalse(isAllowedWindyEmbedUri(Uri.parse("http://embed.windy.com/embed2.html")))
        assertFalse(isAllowedWindyEmbedUri(Uri.parse("https://www.windy.com/")))
        assertFalse(isAllowedWindyEmbedUri(Uri.parse("https://evil.example/")))
        assertFalse(isAllowedWindyEmbedUri(Uri.parse("javascript:alert(1)")))
    }

    @Test
    fun restoreAlarmAgentDefersRescheduleWhenAppIsNotWorkManagerProvider() {
        val prefs = context.getSharedPreferences(RestoreAlarmAgent.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val agent = RestoreAlarmAgent()
        val attach = android.content.ContextWrapper::class.java
            .getDeclaredMethod("attachBaseContext", Context::class.java)
        attach.isAccessible = true
        attach.invoke(agent, context)

        agent.onRestoreFinished()

        assertTrue(prefs.getBoolean(RestoreAlarmAgent.KEY_PENDING_RESTORE_RESCHEDULE, false))
    }

    @Test
    fun directBootAlarmServiceSatisfiesForegroundContractOnInvalidStart() {
        val controller = Robolectric.buildService(DirectBootAlarmService::class.java).create()
        try {
            val badStart = Intent(context, DirectBootAlarmService::class.java)
                .setAction(DirectBootAlarmService.ACTION_START)
                .putExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, -1L)

            controller.get().onStartCommand(badStart, 0, 1)

            val shadow = shadowOf(controller.get())
            assertTrue(shadow.isForegroundStopped)
            assertTrue(shadow.isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }
}
