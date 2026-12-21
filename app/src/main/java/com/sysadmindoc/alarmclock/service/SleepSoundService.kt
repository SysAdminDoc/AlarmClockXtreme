package com.sysadmindoc.alarmclock.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.SleepNoisePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground mediaPlayback service that hosts [SleepSoundPlayer].
 *
 * Android 17 enforces background audio hardening for all apps regardless of
 * targetSdk, silently muting USAGE_MEDIA playback once no Activity is visible
 * unless it runs under a non-SHORT_SERVICE foreground service started while
 * the app is in use.
 */
class SleepSoundService : Service() {

    internal var player: SleepSoundPlayer = SleepSoundPlayer()
    private var isForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val rawKey = intent.getStringExtra(EXTRA_PRESET_KEY).orEmpty()
                if (rawKey.isBlank()) {
                    stopPlaybackAndSelf()
                    return START_NOT_STICKY
                }
                val preset = SleepNoisePreset.fromKey(rawKey)
                val fadeMinutes = intent.getIntExtra(EXTRA_FADE_MINUTES, 30).coerceAtLeast(0)
                val fadeSeconds = intent.getIntExtra(EXTRA_FADE_SECONDS, 60).coerceIn(5, 600)

                createChannel()
                promoteToForeground(buildNotification(preset))
                val started = player.play(
                    preset = preset,
                    fadeOutMinutes = fadeMinutes,
                    fadeDurationSeconds = fadeSeconds,
                    onAutoStopped = { stopPlaybackAndSelf() }
                )
                if (started) {
                    _activePresetKey.value = preset.key
                } else {
                    stopPlaybackAndSelf()
                }
            }
            ACTION_STOP, null -> {
                stopPlaybackAndSelf()
            }
            else -> {
                if (!isForeground) {
                    stopSelfResult(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        player.release()
        _activePresetKey.value = ""
        isForeground = false
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        isForeground = true
    }

    private fun stopPlaybackAndSelf() {
        player.stop()
        _activePresetKey.value = ""
        if (isForeground) {
            isForeground = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_sleep_sound_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_sleep_sound_channel_description)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    internal fun buildNotification(preset: SleepNoisePreset): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            NOTIFICATION_ID + 1,
            Intent(this, SleepSoundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sleep_sound)
            .setContentTitle(getString(R.string.notif_sleep_sound_title))
            .setContentText(getString(presetLabelRes(preset)))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .addAction(
                R.drawable.ic_notif_sleep_sound,
                getString(R.string.notif_sleep_sound_stop),
                stopIntent
            )
            .build()
    }

    private fun presetLabelRes(preset: SleepNoisePreset): Int = when (preset) {
        SleepNoisePreset.WHITE -> R.string.sleep_sound_white_noise
        SleepNoisePreset.RAIN -> R.string.sleep_sound_rain
        SleepNoisePreset.BROWN -> R.string.sleep_sound_brown_noise
        SleepNoisePreset.OCEAN -> R.string.sleep_sound_ocean
        SleepNoisePreset.FAN -> R.string.sleep_sound_fan
        SleepNoisePreset.PINK -> R.string.sleep_sound_pink_noise
        SleepNoisePreset.VIOLET -> R.string.sleep_sound_violet_noise
    }

    companion object {
        private const val TAG = "SleepSoundService"
        const val CHANNEL_ID = "sleep_sound_channel"
        const val NOTIFICATION_ID = 2005
        const val ACTION_START = "com.sysadmindoc.alarmclock.action.SLEEP_SOUND_START"
        const val ACTION_STOP = "com.sysadmindoc.alarmclock.action.SLEEP_SOUND_STOP"
        const val EXTRA_PRESET_KEY = "sleep_sound_preset_key"
        const val EXTRA_FADE_MINUTES = "sleep_sound_fade_minutes"
        const val EXTRA_FADE_SECONDS = "sleep_sound_fade_seconds"

        private val _activePresetKey = MutableStateFlow("")
        val activePresetKey: StateFlow<String> = _activePresetKey.asStateFlow()

        fun start(
            context: Context,
            preset: SleepNoisePreset,
            fadeOutMinutes: Int,
            fadeDurationSeconds: Int
        ): Boolean {
            val intent = Intent(context, SleepSoundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PRESET_KEY, preset.key)
                putExtra(EXTRA_FADE_MINUTES, fadeOutMinutes)
                putExtra(EXTRA_FADE_SECONDS, fadeDurationSeconds)
            }
            return runCatching {
                context.startForegroundService(intent)
                true
            }.getOrElse { error ->
                Log.w(TAG, "Could not start sleep sound foreground service", error)
                false
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SleepSoundService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
                .onFailure { Log.w(TAG, "Could not stop sleep sound service", it) }
            _activePresetKey.value = ""
        }
    }
}
