package com.sysadmindoc.alarmclock.directboot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.receiver.AlarmDeliveryWakeLock
import com.sysadmindoc.alarmclock.service.AlarmAudioFocus
import com.sysadmindoc.alarmclock.service.AlarmAudioRouting
import com.sysadmindoc.alarmclock.service.AlarmFullScreenFallback
import com.sysadmindoc.alarmclock.service.AlarmToneFallback
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.RingForeground

class DirectBootAlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val audioFocus: AlarmAudioFocus? by lazy {
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.let(::AlarmAudioFocus)
    }
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentAlarmId: Long = -1L
    private var currentTriggerTime: Long = 0L
    private var isForeground: Boolean = false
    private var ringEndRecorded: Boolean = false

    private val autoStop = Runnable {
        recordRingEnded(autoStopped = true)
        stopAlarm()
        DirectBootAlarmActivity.ringEnded(currentAlarmId)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel(this)
        acquireWakeLock()
        AlarmDeliveryWakeLock.releaseActive()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // A ring Android kept this service out of left nothing here.
                if (currentAlarmId <= 0L) {
                    currentAlarmId = intent.getLongExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, -1L)
                }
                recordRingEnded(autoStopped = false)
                stopAlarm()
                DirectBootAlarmActivity.ringEnded(currentAlarmId)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> startDirectBootAlarm(intent)
            else -> {
                if (!isForeground) enterForeground(notification(this, currentAlarmId, "", ""), ringing = false)
                stopAlarm()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAlarm()
        super.onDestroy()
    }

    private fun startDirectBootAlarm(intent: Intent) {
        val alarmId = intent.getLongExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, -1L)
        if (alarmId <= 0L) {
            if (!isForeground) enterForeground(notification(this, currentAlarmId, "", ""), ringing = false)
            stopAlarm()
            stopSelf()
            return
        }

        // Duplicate ACTION_START while already ringing: release the previous
        // player/focus/vibrator before taking over so a second ring cannot leak
        // a looping MediaPlayer, audio focus, or repeating vibration when the
        // new alarm disables sound or vibration.
        stopMediaAndFocus()
        stopVibration()
        acquireWakeLock()
        AlarmDeliveryWakeLock.releaseActive()

        currentAlarmId = alarmId
        currentTriggerTime = intent.getLongExtra(DirectBootAlarmReceiver.EXTRA_TRIGGER_TIME, 0L)
        val label = intent.getStringExtra(DirectBootAlarmReceiver.EXTRA_LABEL).orEmpty()
        val timeLabel = intent.getStringExtra(DirectBootAlarmReceiver.EXTRA_TIME_LABEL).orEmpty()
        val playDefaultSound = intent.getBooleanExtra(
            DirectBootAlarmReceiver.EXTRA_PLAY_DEFAULT_SOUND,
            true
        )
        val vibrationEnabled = intent.getBooleanExtra(
            DirectBootAlarmReceiver.EXTRA_VIBRATION_ENABLED,
            true
        )

        enterForeground(notification(this, alarmId, label, timeLabel), ringing = true)
        AlarmFullScreenFallback.stopTone(this)
        ringEndRecorded = false
        DirectBootAlarmCache.recordFired(
            context = this,
            alarmId = alarmId,
            triggerTime = currentTriggerTime,
            firedAt = System.currentTimeMillis()
        )

        if (playDefaultSound) startDefaultAlarmSound()
        if (vibrationEnabled) startVibration()
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)
    }

    /** Rings on without the foreground when Android refuses it, with the same notification up. */
    private fun enterForeground(notification: Notification, ringing: Boolean) {
        isForeground = try {
            RingForeground.start(this, NOTIFICATION_ID, notification)
            true
        } catch (e: Exception) {
            Log.w(TAG, "The alarm before first unlock couldn't enter the foreground", e)
            if (ringing) RingForeground.postAlone(this, NOTIFICATION_ID, notification)
            false
        }
    }

    private fun startDefaultAlarmSound() {
        audioFocus?.request()
        val player = AlarmToneFallback.startDefaultLooping(applicationContext) { reasonCode ->
            Log.w(TAG, "Direct-boot alarm sound did not start: $reasonCode")
        }
        if (player == null) {
            audioFocus?.abandon()
        }
        mediaPlayer = player
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator?.hasVibrator() != true) return

        val effect = VibrationEffect.createWaveform(
            longArrayOf(0, 500, 500, 500, 500),
            intArrayOf(0, 255, 0, 255, 0),
            0
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator?.vibrate(
                effect,
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
            )
        } else {
            val attributes = AlarmAudioRouting.alarmSonificationAttributes()
            @Suppress("DEPRECATION")
            vibrator?.vibrate(effect, attributes)
        }
    }

    private fun stopMediaAndFocus() {
        audioFocus?.abandon()
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    private fun stopVibration() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null
    }

    private fun recordRingEnded(autoStopped: Boolean) {
        if (ringEndRecorded || currentAlarmId <= 0L) return
        ringEndRecorded = true
        DirectBootAlarmCache.recordFiredEnded(
            context = this,
            alarmId = currentAlarmId,
            endedAt = System.currentTimeMillis(),
            autoStopped = autoStopped
        )
    }

    private fun stopAlarm() {
        handler.removeCallbacks(autoStop)
        stopMediaAndFocus()
        stopVibration()
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        if (isForeground) {
            isForeground = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        // Either can be up with no foreground service behind it.
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        AlarmFullScreenFallback.stopTone(this)
    }

    private fun acquireWakeLock() {
        val existing = wakeLock
        if (existing != null) {
            try {
                existing.acquire(AUTO_STOP_MS)
                return
            } catch (e: Exception) {
                Log.w(TAG, "Direct-boot wake lock refresh failed", e)
            }
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        try {
            wakeLock = pm?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "AlarmClockXtreme::DirectBootAlarmWakeLock"
            )?.apply {
                setReferenceCounted(false)
                acquire(AUTO_STOP_MS)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Direct-boot wake lock acquisition failed", e)
        }
    }

    companion object {
        const val ACTION_START = "com.sysadmindoc.alarmclock.directboot.START_ALARM"
        const val ACTION_STOP = "com.sysadmindoc.alarmclock.directboot.STOP_ALARM"

        private const val TAG = "DirectBootAlarmService"
        private const val CHANNEL_ID = "direct_boot_alarm_channel"
        private const val NOTIFICATION_ID = 1011
        private const val AUTO_STOP_MS = 10 * 60 * 1000L

        /** The full ring takes over: no more sound, screen or Stop button from here. */
        fun giveWay(context: Context) {
            context.stopService(Intent(context, DirectBootAlarmService::class.java))
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            AlarmFullScreenFallback.stopTone(context)
        }

        /**
         * For when Android won't start this service at all. The screen and its
         * Stop button come up, and a repeating tone stands in for the ring.
         */
        fun postWithoutService(context: Context, start: Intent) {
            val alarmId = start.getLongExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, -1L)
            if (alarmId <= 0L) return
            createNotificationChannel(context)
            val posted = notification(
                context,
                alarmId,
                start.getStringExtra(DirectBootAlarmReceiver.EXTRA_LABEL).orEmpty(),
                start.getStringExtra(DirectBootAlarmReceiver.EXTRA_TIME_LABEL).orEmpty()
            )
            RingForeground.postAlone(context, NOTIFICATION_ID, posted)
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                DirectBootAlarmCache.recordFired(
                    context = context,
                    alarmId = alarmId,
                    triggerTime = start.getLongExtra(DirectBootAlarmReceiver.EXTRA_TRIGGER_TIME, 0L),
                    firedAt = System.currentTimeMillis()
                )
            }
            if (start.getBooleanExtra(DirectBootAlarmReceiver.EXTRA_PLAY_DEFAULT_SOUND, true)) {
                AlarmService.createNotificationChannels(context)
                AlarmFullScreenFallback.postTone(context, alarmId, posted.contentIntent)
            }
        }

        private fun notification(
            context: Context,
            alarmId: Long,
            label: String,
            timeLabel: String
        ): Notification {
            val stopIntent = Intent(context, DirectBootAlarmService::class.java).apply {
                action = ACTION_STOP
                putExtra(DirectBootAlarmReceiver.EXTRA_ALARM_ID, alarmId)
            }
            val stopPendingIntent = PendingIntent.getService(
                context,
                alarmId.toInt(),
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val text = when {
                label.isNotBlank() -> label
                timeLabel.isNotBlank() -> timeLabel
                else -> context.getString(R.string.direct_boot_alarm_title)
            }

            val fullScreenIntent = DirectBootAlarmActivity.fullScreenIntent(
                context = context,
                alarmId = alarmId,
                timeLabel = timeLabel
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle(context.getString(R.string.direct_boot_alarm_title))
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                // Colorized for the same reason as the alarm's: keeps Android 16
                // from auto-grouping it silent, which drops the full-screen intent.
                .setColor(AlarmService.ALARM_NOTIFICATION_COLOR)
                .setColorized(true)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreenIntent)
                .setFullScreenIntent(fullScreenIntent, true)
                .addAction(R.drawable.ic_alarm, context.getString(R.string.direct_boot_alarm_stop), stopPendingIntent)
            return builder.build()
        }

        private fun createNotificationChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_direct_boot_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_direct_boot_channel_description)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
