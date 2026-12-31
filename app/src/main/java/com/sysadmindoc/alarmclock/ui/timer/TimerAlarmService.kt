package com.sysadmindoc.alarmclock.ui.timer

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.AlarmAudioFocus
import com.sysadmindoc.alarmclock.service.AlarmAudioRouting
import com.sysadmindoc.alarmclock.service.AlarmToneFallback
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.RingNameSpeaker
import com.sysadmindoc.alarmclock.service.RingSwipeWatcher
import com.sysadmindoc.alarmclock.service.setPutBack
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dedicated broadcast-to-FGS delivery wake lock for timer expiries so timer
 * handoffs and dismissals never race with [AlarmDeliveryWakeLock] held by
 * alarm or Direct Boot receivers.
 */
internal object TimerDeliveryWakeLock {
    private const val TIMEOUT_MS = 15_000L
    private const val TAG = "TimerDeliveryWakeLock"
    private const val LOCK_TAG = "AlarmClockXtreme::TimerDeliveryWakeLock"
    private val activeWakeLock = AtomicReference<PowerManager.WakeLock?>(null)

    fun acquire(context: Context): PowerManager.WakeLock? {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return null
        val wakeLock = try {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, LOCK_TAG).apply {
                setReferenceCounted(false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Timer delivery wake lock creation failed", e)
            return null
        }
        return try {
            wakeLock.acquire(TIMEOUT_MS)
            val previous = activeWakeLock.getAndSet(wakeLock)
            if (previous != null && previous !== wakeLock) release(previous)
            wakeLock
        } catch (e: Exception) {
            release(wakeLock)
            Log.w(TAG, "Timer delivery wake lock acquisition failed", e)
            null
        }
    }

    fun release(wakeLock: PowerManager.WakeLock?) {
        if (wakeLock != null) activeWakeLock.compareAndSet(wakeLock, null)
        try {
            if (wakeLock?.isHeld == true) wakeLock.release()
        } catch (e: Exception) {
            Log.w(TAG, "Timer delivery wake lock release failed", e)
        }
    }

    fun releaseActive() {
        release(activeWakeLock.getAndSet(null))
    }
}

internal data class TimerAlert(val id: Int, val label: String)

/** One line naming what finished: the label of a lone timer, a count for several.
 *  The ringing notification and the finished screen both show it. */
internal fun finishedTimersText(context: Context, alerts: List<TimerAlert>): String = when {
    alerts.size > 1 -> context.resources.getQuantityString(
        R.plurals.notif_timers_finished_count, alerts.size, alerts.size
    )
    alerts.size == 1 -> alerts.single().label.ifBlank {
        context.getString(R.string.notif_timer_generic)
    }
    else -> context.getString(R.string.notif_timer_generic)
}

/** Small deterministic state holder so duplicate and simultaneous expiry
 * deliveries can be tested without constructing audio hardware. */
internal class TimerAlertBatch {
    private val alerts = linkedMapOf<Int, TimerAlert>()

    val count: Int get() = alerts.size
    val isEmpty: Boolean get() = alerts.isEmpty()

    fun add(id: Int, label: String): Boolean {
        if (id <= 0) return false
        val isNew = id !in alerts
        alerts[id] = TimerAlert(id, label)
        return isNew
    }

    fun remove(id: Int): TimerAlert? = alerts.remove(id)

    fun snapshot(): List<TimerAlert> = alerts.values.toList()

    fun clear(): List<TimerAlert> = snapshot().also { alerts.clear() }

    fun notificationText(context: Context): String = finishedTimersText(context, snapshot())

    fun publicNotificationText(context: Context): String = when {
        count > 1 -> context.resources.getQuantityString(
            R.plurals.notif_timers_finished_count, count, count
        )
        else -> context.getString(R.string.notif_timer_generic)
    }
}

/**
 * Sole audible/vibration owner for finished countdown timers. Every expiry is
 * atomically claimed in [TimerStore] before it reaches this service, so UI and
 * AlarmManager delivery races cannot create two players. Multiple timers share
 * one foreground notification, one looping player, and one vibration waveform.
 */
class TimerAlarmService : Service() {

    private val audioFocus: AlarmAudioFocus? by lazy {
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.let(::AlarmAudioFocus)
    }
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val alerts = TimerAlertBatch()
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { autoSilenceAndStop() }
    private val nameSpeaker = RingNameSpeaker(this) { applyNameGain() }
    private val swipeWatcher = RingSwipeWatcher(this, NOTIFICATION_ID) {
        if (!alerts.isEmpty) refreshNotification(putBack = true)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_FIRED -> {
                val id = intent.getIntExtra(EXTRA_TIMER_ID, -1)
                val label = intent.getStringExtra(EXTRA_LABEL).orEmpty()
                if (id <= 0) {
                    TimerDeliveryWakeLock.releaseActive()
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                // Acquire the service's own wake lock before releasing the
                // receiver handoff lock so there is no unguarded sleep window
                // on cold start, and concurrent second expiries release theirs.
                acquireOrRefreshWakeLock()
                TimerDeliveryWakeLock.releaseActive()
                TimerNotifications.cancelTimer(this, id)
                alerts.add(id, label)
                publishFinished()
                startForegroundAlert()
                ensureSoundPlaying()
                nameSpeaker.start { nameToSpeak() }
                scheduleAutoStop()
                TimerNotifications.refreshPromotion(this)
            }
            ACTION_DISMISS -> {
                val id = intent.getIntExtra(EXTRA_TIMER_ID, -1)
                if (id > 0) {
                    alerts.remove(id)
                    runCatching { TimerStore(this).remove(id) }
                    TimerNotifications.cancelFinished(this, id)
                }
                publishFinished()
                if (alerts.isEmpty) stopEverything() else refreshNotification()
            }
            ACTION_RESTART -> {
                val id = intent.getIntExtra(EXTRA_TIMER_ID, -1)
                val restarted = if (id > 0) {
                    runCatching { TimerStore(this).restartFinished(id) }
                        .onFailure { Log.w(TAG, "Could not restart finished timer $id", it) }
                        .getOrNull()
                } else {
                    null
                }
                if (id > 0) {
                    alerts.remove(id)
                    TimerNotifications.cancelFinished(this, id)
                }
                if (restarted != null) {
                    TimerAlarmScheduler.schedule(this, restarted.id, restarted.endElapsedRealtime)
                    TimerNotifications.postRunning(this, restarted)
                }
                publishFinished()
                if (alerts.isEmpty) stopEverything() else refreshNotification()
            }
            ACTION_DISMISS_ALL, null -> {
                dismissAllAndStop()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundAlert() {
        AlarmService.createNotificationChannels(this)
        runCatching { startForeground(NOTIFICATION_ID, buildNotification()) }
            .onFailure { Log.w(TAG, "startForeground for timer alert failed", it) }
    }

    /** Tells an open finished screen what is ringing now. Empty closes it. */
    private fun publishFinished() {
        ringing.value = alerts.snapshot()
    }

    private fun refreshNotification(putBack: Boolean = false) {
        runCatching {
            getSystemService(android.app.NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(putBack = putBack))
        }
    }

    internal fun buildNotification(
        hidePublicLabel: Boolean = TimerNotifications.shouldHidePublicLabels(this),
        putBack: Boolean = false
    ): android.app.Notification {
        // MainActivity can't show over the lock screen, so a locked phone woke
        // to its own lock screen with the app behind it. The full-screen intent
        // opens the finished screen instead; a tap on the notification still
        // opens the app.
        val fullScreen = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID + 2,
            Intent(this, TimerFinishedActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openApp = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            NOTIFICATION_ID + 1,
            Intent(this, TimerAlarmService::class.java).setAction(ACTION_DISMISS_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Up to two per-timer Restart actions (three-action notification limit
        // with Stop). Single timer keeps the plain "Restart" label; with two,
        // private actions carry the timer label so they're distinguishable.
        // The public version keeps Restart only for the unambiguous single case.
        val restartAlerts = alerts.snapshot().takeLast(2)
        val privateBuilder = NotificationCompat.Builder(this, AlarmService.CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_notif_timer)
            .setContentTitle(getString(R.string.notif_timer_finished_title))
            .setContentText(alerts.notificationText(this))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            // Colorized for the same reason as the alarm's: keeps Android 16
            // from auto-grouping it silent, which drops the full-screen intent.
            .setColor(AlarmService.ALARM_NOTIFICATION_COLOR)
            .setColorized(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .apply { if (putBack) setPutBack() else setFullScreenIntent(fullScreen, true) }
            .setDeleteIntent(swipeWatcher.deleteIntent())
            .setContentIntent(openApp)
            .addAction(R.drawable.ic_alarm, getString(R.string.notif_timer_stop_action), stop)
            .also { builder ->
                restartAlerts.forEach { alert ->
                    val label = if (restartAlerts.size > 1 && alert.label.isNotBlank()) {
                        getString(R.string.notif_timer_restart_labeled, alert.label)
                    } else {
                        getString(R.string.timer_restart)
                    }
                    builder.addAction(
                        R.drawable.ic_alarm,
                        label,
                        TimerNotifications.restartPendingIntent(
                            this, alert.id, TimerNotifications.notificationId(alert.id)
                        )
                    )
                }
            }
        val publicBuilder = NotificationCompat.Builder(this, AlarmService.CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_notif_timer)
            .setContentTitle(getString(R.string.notif_timer_finished_title))
            .setContentText(alerts.publicNotificationText(this))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openApp)
            .addAction(R.drawable.ic_alarm, getString(R.string.notif_timer_stop_action), stop)
            .also { builder ->
                restartAlerts.singleOrNull()?.let { alert ->
                    builder.addAction(
                        R.drawable.ic_alarm,
                        getString(R.string.timer_restart),
                        TimerNotifications.restartPendingIntent(
                            this, alert.id, TimerNotifications.notificationId(alert.id)
                        )
                    )
                }
            }
        val publicVersion = publicBuilder.build()
        return TimerNotifications.applyPublicLabelPolicy(
            privateBuilder = privateBuilder,
            hidePublicLabel = hidePublicLabel,
            publicVersion = publicVersion
        ).build()
    }

    private fun ensureSoundPlaying() {
        acquireOrRefreshWakeLock()
        if (mediaPlayer != null) return
        audioFocus?.request()
        val player = AlarmToneFallback.startDefaultLooping(this) { reasonCode ->
            Log.w(TAG, "Timer alert sound did not start: $reasonCode")
        }
        if (player == null) {
            audioFocus?.abandon()
        }
        mediaPlayer = player
        if (vibrator == null) {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 500, 500, 500, 500), 0)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    vibrator?.vibrate(
                        effect,
                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(effect, AlarmAudioRouting.alarmSonificationAttributes())
                }
            }
        }
    }

    /** Turns the tone down while a name is said, and back up after. */
    private fun applyNameGain() {
        val gain = nameSpeaker.toneGain
        runCatching { mediaPlayer?.setVolume(gain, gain) }
    }

    /** The finished timers' names, or null while [nameSpeaker] has to stay quiet. */
    private fun nameToSpeak(): String? {
        if (!TimerNotifications.speaksNames(this) || TimerNotifications.shouldHidePublicLabels(this)) return null
        val audio = getSystemService(AUDIO_SERVICE) as? AudioManager
        if (audio != null && AlarmService.isCallAudioMode(audio.mode)) return null
        return alerts.snapshot().map { it.label.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
    }

    private fun acquireOrRefreshWakeLock() {
        runCatching {
            val existing = wakeLock
            if (existing != null) {
                existing.acquire(AUTO_STOP_MS)
                return
            }
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "AlarmClockXtreme::TimerAlarmWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(AUTO_STOP_MS)
            }
        }.onFailure { error ->
            Log.w(TAG, "Timer wake lock acquisition failed", error)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        wakeLock = null
        TimerDeliveryWakeLock.releaseActive()
    }

    private fun scheduleAutoStop() {
        // Don't ring forever if nobody dismisses it. Re-armed on every new
        // expiry so a timer joining the batch late still gets a full audible
        // window instead of inheriting the first timer's nearly-spent one.
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)
    }

    private fun dismissAllAndStop() {
        val dismissed = alerts.clear()
        runCatching {
            val store = TimerStore(this)
            dismissed.forEach { alert ->
                store.remove(alert.id)
                TimerNotifications.cancelFinished(this, alert.id)
            }
        }
        stopEverything()
    }

    private fun autoSilenceAndStop() {
        // Auto-silence ends sound/vibration but is not a user dismissal. Keep
        // FINISHED records so process recreation still shows what elapsed, and
        // replace the foreground alert with per-timer passive notifications.
        alerts.clear().forEach { alert ->
            TimerNotifications.postFinished(this, alert.id, alert.label)
        }
        stopEverything()
    }

    private fun stopEverything() {
        handler.removeCallbacks(autoStop)
        nameSpeaker.stop()
        audioFocus?.abandon()
        runCatching {
            mediaPlayer?.let { if (it.isPlaying) it.stop(); it.release() }
        }
        mediaPlayer = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        releaseWakeLock()
        publishFinished()
        swipeWatcher.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        nameSpeaker.stop()
        audioFocus?.abandon()
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        runCatching { vibrator?.cancel() }
        releaseWakeLock()
        swipeWatcher.stop()
        // Nothing rings once the service is gone, so the screen closes too.
        ringing.value = emptyList()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TimerAlarmService"

        // Below the open-ended 7000+timerId per-timer band: heavy timer users
        // reach id 500+, where the old 7_500 collided with notificationId(500)
        // and silently replaced the ringing foreground alert.
        const val NOTIFICATION_ID = 6_501
        private const val AUTO_STOP_MS = 3L * 60 * 1000
        const val ACTION_FIRED = "com.sysadmindoc.alarmclock.action.TIMER_ALARM_FIRED"
        const val ACTION_DISMISS = "com.sysadmindoc.alarmclock.action.TIMER_ALARM_DISMISS"
        const val ACTION_RESTART = "com.sysadmindoc.alarmclock.action.TIMER_ALARM_RESTART"
        const val ACTION_DISMISS_ALL = "com.sysadmindoc.alarmclock.action.TIMER_ALARM_DISMISS_ALL"
        const val EXTRA_TIMER_ID = "timer_id"
        const val EXTRA_LABEL = "timer_label"

        private val ringing = MutableStateFlow<List<TimerAlert>>(emptyList())

        /** The timers ringing right now, oldest first. [TimerFinishedActivity]
         *  shows them and closes when the list empties. */
        internal val finished: StateFlow<List<TimerAlert>> = ringing.asStateFlow()

        fun fire(context: Context, timerId: Int, label: String): Boolean {
            val intent = Intent(context, TimerAlarmService::class.java)
                .setAction(ACTION_FIRED)
                .putExtra(EXTRA_TIMER_ID, timerId)
                .putExtra(EXTRA_LABEL, label)
            return runCatching {
                context.startForegroundService(intent)
                true
            }.onFailure {
                Log.w(TAG, "Could not start timer alert service", it)
            }.getOrDefault(false)
        }

        /** Called from the UI when the user dismisses a finished timer, so a
         *  service that is ringing for it (killed-process case) also stops. */
        fun dismiss(context: Context, timerId: Int) {
            val intent = Intent(context, TimerAlarmService::class.java)
                .setAction(ACTION_DISMISS)
                .putExtra(EXTRA_TIMER_ID, timerId)
            runCatching { context.startService(intent) }
        }
    }
}
