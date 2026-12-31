package com.sysadmindoc.alarmclock.ui.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.LiveUpdateCountdown
import com.sysadmindoc.alarmclock.service.PromotedOngoingNotification

object TimerNotifications {
    private const val TAG = "TimerNotifications"
    private const val TIMER_NOTIFICATION_BASE_ID = 7_000

    // Kept outside the open-ended 7000+timerId band (the old 7_999 collided
    // with a running timer's notification at timer id 999).
    private const val TIMER_REBOOT_NOTIFICATION_ID = 6_502
    private const val CHANNEL_RUNNING_TIMER = "running_timer_channel"
    private const val ANDROID_16_API = 36
    internal const val ANDROID_17_API = 37
    internal const val METRIC_CAUTION_WINDOW_MS = 60_000L

    fun postRunning(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean = shouldHidePublicLabels(context),
        nowElapsedRealtime: Long = SystemClock.elapsedRealtime(),
        nowWallClockMillis: Long = System.currentTimeMillis()
    ) {
        if (timer.state != TimerState.RUNNING || timer.endElapsedRealtime <= nowElapsedRealtime) return
        notifyRunning(context, timer, hidePublicLabel, nowElapsedRealtime, nowWallClockMillis)
        refreshPromotion(context)
    }

    private fun notifyRunning(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean = shouldHidePublicLabels(context),
        nowElapsedRealtime: Long = SystemClock.elapsedRealtime(),
        nowWallClockMillis: Long = System.currentTimeMillis()
    ) {
        createRunningChannel(context)
        val notification = buildRunningNotification(
            context = context,
            timer = timer,
            hidePublicLabel = hidePublicLabel,
            nowElapsedRealtime = nowElapsedRealtime,
            nowWallClockMillis = nowWallClockMillis,
            promoted = promotedTimerId(context).let { it == null || it == timer.id }
        )
        try {
            NotificationManagerCompat.from(context).notify(notificationId(timer.id), notification)
        } catch (_: SecurityException) {
            // The exact alarm remains scheduled even when notification access is denied.
        } catch (error: Exception) {
            Log.w(TAG, "Failed to post running timer notification", error)
        }
    }

    private fun promotedTimerId(context: Context): Int? =
        endingFirst(TimerStore(context).loadRecords())?.id

    /** The one running timer that asks to be the phone's Live Update. */
    internal fun endingFirst(timers: List<PersistedTimerRecord>): PersistedTimerRecord? =
        timers.filter { it.state == TimerState.RUNNING }.minByOrNull { it.endElapsedRealtime }

    /**
     * Hands the Live Update on after a timer started, stopped or moved. With
     * several asking for it the phone swapped between them. Only notifications
     * still in the shade and asking for the wrong thing are posted again.
     */
    fun refreshPromotion(context: Context) {
        if (Build.VERSION.SDK_INT < ANDROID_16_API) return
        runCatching {
            val asking = context.getSystemService(NotificationManager::class.java).activeNotifications
                .associate { it.id to PromotedOngoingNotification.isRequested(it.notification) }
            staleRequests(TimerStore(context).loadRecords(), asking).forEach { notifyRunning(context, it) }
        }.onFailure { Log.w(TAG, "Could not hand on the Live Update", it) }
    }

    /** @param asking what each notification in the shade asks for now, by notification id. */
    internal fun staleRequests(
        timers: List<PersistedTimerRecord>,
        asking: Map<Int, Boolean>
    ): List<PersistedTimerRecord> {
        val first = endingFirst(timers)?.id
        return timers.filter { timer ->
            timer.state == TimerState.RUNNING &&
                asking[notificationId(timer.id)]?.let { it != (timer.id == first) } == true
        }
    }

    /** Stands in for the countdown while a timer paused from its notification waits. */
    fun postPaused(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean = shouldHidePublicLabels(context)
    ) {
        createRunningChannel(context)
        val left = context.getString(
            R.string.notif_timer_paused_text,
            DateUtils.formatElapsedTime(timer.remainingMillis / 1_000L)
        )
        fun builder(title: String) = NotificationCompat.Builder(context, CHANNEL_RUNNING_TIMER)
            .setSmallIcon(R.drawable.ic_notif_timer)
            .setContentTitle(title)
            .setContentText(left)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(openAppIntent(context, notificationId(timer.id)))
            .addAction(
                R.drawable.ic_alarm,
                context.getString(R.string.notif_timer_resume_action),
                timerActionIntent(context, timer.id, TimerExpiryReceiver.ACTION_RESUME)
            )
        val generic = context.getString(R.string.notif_timer_generic)
        val publicVersion = builder(generic).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()
        try {
            NotificationManagerCompat.from(context).notify(
                notificationId(timer.id),
                applyPublicLabelPolicy(
                    builder(timer.label.ifBlank { generic }), hidePublicLabel, publicVersion
                ).build()
            )
        } catch (_: SecurityException) {
            // Notification permission denied; the timer waits in the app.
        } catch (error: Exception) {
            Log.w(TAG, "Failed to post paused timer notification", error)
        }
        refreshPromotion(context)
    }

    internal fun buildRunningNotification(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean,
        nowElapsedRealtime: Long,
        nowWallClockMillis: Long,
        promoted: Boolean = true
    ): Notification {
        val endWallClock = LiveUpdateCountdown.elapsedEndToWallClock(
            endElapsedRealtime = timer.endElapsedRealtime,
            nowElapsedRealtime = nowElapsedRealtime,
            nowWallClockMillis = nowWallClockMillis
        )
        val contentIntent = openAppIntent(context, notificationId(timer.id))
        return when {
            Build.VERSION.SDK_INT >= ANDROID_17_API -> buildMetricStyleNotification(
                context = context,
                timer = timer,
                hidePublicLabel = hidePublicLabel,
                endWallClock = endWallClock,
                contentIntent = contentIntent,
                nowElapsedRealtime = nowElapsedRealtime,
                promoted = promoted
            )
            Build.VERSION.SDK_INT >= ANDROID_16_API -> buildLiveUpdateNotification(
                context = context,
                timer = timer,
                hidePublicLabel = hidePublicLabel,
                endWallClock = endWallClock,
                contentIntent = contentIntent,
                nowElapsedRealtime = nowElapsedRealtime,
                promoted = promoted
            )
            else -> buildCompatRunningNotification(
                context = context,
                timer = timer,
                hidePublicLabel = hidePublicLabel,
                endWallClock = endWallClock,
                contentIntent = contentIntent
            )
        }
    }

    private fun buildCompatRunningNotification(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean,
        endWallClock: Long,
        contentIntent: PendingIntent
    ): Notification {
        val privateBuilder = compatRunningBuilder(
            context = context,
            timerId = timer.id,
            title = timer.label.ifBlank { context.getString(R.string.notif_timer_generic) },
            endWallClock = endWallClock,
            contentIntent = contentIntent
        )
        val publicVersion = compatRunningBuilder(
            context = context,
            timerId = timer.id,
            title = context.getString(R.string.notif_timer_generic),
            endWallClock = endWallClock,
            contentIntent = contentIntent
        ).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()
        return applyPublicLabelPolicy(privateBuilder, hidePublicLabel, publicVersion).build()
    }

    private fun compatRunningBuilder(
        context: Context,
        timerId: Int,
        title: String,
        endWallClock: Long,
        contentIntent: PendingIntent
    ): NotificationCompat.Builder = NotificationCompat.Builder(context, CHANNEL_RUNNING_TIMER)
        .setSmallIcon(R.drawable.ic_notif_timer)
        .setContentTitle(title)
        .setContentText(context.getString(R.string.notif_timer_running_text))
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setOngoing(true)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(true)
        .setWhen(endWallClock)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)
        .setContentIntent(contentIntent)
        .apply {
            runningActions(context, timerId).forEach { (label, tap) -> addAction(R.drawable.ic_alarm, label, tap) }
        }

    /** "+1 minute" and Pause, on the lock screen's version of the notification too. */
    private fun runningActions(context: Context, timerId: Int): List<Pair<String, PendingIntent>> = listOf(
        context.getString(R.string.notif_timer_add_minute_action) to
            timerActionIntent(context, timerId, TimerExpiryReceiver.ACTION_ADD_MINUTE),
        context.getString(R.string.notif_timer_pause_action) to
            timerActionIntent(context, timerId, TimerExpiryReceiver.ACTION_PAUSE)
    )

    private fun Notification.Builder.addRunningActions(context: Context, timerId: Int): Notification.Builder =
        apply {
            val icon = Icon.createWithResource(context, R.drawable.ic_alarm)
            runningActions(context, timerId).forEach { (label, tap) ->
                addAction(Notification.Action.Builder(icon, label, tap).build())
            }
        }

    @RequiresApi(ANDROID_17_API)
    private fun buildMetricStyleNotification(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean,
        endWallClock: Long,
        contentIntent: PendingIntent,
        nowElapsedRealtime: Long,
        promoted: Boolean
    ): Notification {
        val remainingMs = (timer.endElapsedRealtime - nowElapsedRealtime).coerceAtLeast(0L)
        val semanticStyle = metricSemanticStyle(remainingMs)
        val publicVersion = platformMetricBuilder(
            context = context,
            timerId = timer.id,
            title = context.getString(R.string.notif_timer_generic),
            endWallClock = endWallClock,
            endElapsedRealtime = timer.endElapsedRealtime,
            contentIntent = contentIntent,
            semanticStyle = semanticStyle
        ).setVisibility(Notification.VISIBILITY_PUBLIC).build()
        val builder = platformMetricBuilder(
            context = context,
            timerId = timer.id,
            title = timer.label.ifBlank { context.getString(R.string.notif_timer_generic) },
            endWallClock = endWallClock,
            endElapsedRealtime = timer.endElapsedRealtime,
            contentIntent = contentIntent,
            semanticStyle = semanticStyle
        )
        if (hidePublicLabel) {
            builder
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(Notification.VISIBILITY_PUBLIC)
        }
        if (promoted) PromotedOngoingNotification.request(builder)
        return builder.build()
    }

    @RequiresApi(ANDROID_17_API)
    private fun platformMetricBuilder(
        context: Context,
        timerId: Int,
        title: String,
        endWallClock: Long,
        endElapsedRealtime: Long,
        contentIntent: PendingIntent,
        semanticStyle: Int
    ): Notification.Builder {
        val countdownValue = Notification.Metric.TimeDifference.forTimer(
            endElapsedRealtime,
            Notification.Metric.TimeDifference.FORMAT_CHRONOMETER
        )
        val metric = Notification.Metric(
            countdownValue,
            context.getString(R.string.notif_timer_generic),
            semanticStyle
        )
        val style = Notification.MetricStyle()
            .addMetric(metric)
            .setCriticalMetric(0)
        return Notification.Builder(context, CHANNEL_RUNNING_TIMER)
            .setSmallIcon(R.drawable.ic_notif_timer)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notif_timer_running_text))
            .setSubText(context.getString(R.string.notif_timer_generic))
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(endWallClock)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(contentIntent)
            .addRunningActions(context, timerId)
            .setStyle(style)
    }

    @RequiresApi(ANDROID_17_API)
    internal fun metricSemanticStyle(remainingMs: Long): Int =
        if (remainingMs <= METRIC_CAUTION_WINDOW_MS) {
            Notification.SEMANTIC_STYLE_CAUTION
        } else {
            Notification.SEMANTIC_STYLE_INFO
        }

    @RequiresApi(ANDROID_16_API)
    private fun buildLiveUpdateNotification(
        context: Context,
        timer: PersistedTimerRecord,
        hidePublicLabel: Boolean,
        endWallClock: Long,
        contentIntent: PendingIntent,
        nowElapsedRealtime: Long,
        promoted: Boolean
    ): Notification {
        val startElapsedRealtime = timer.endElapsedRealtime - timer.totalSeconds * 1_000L
        val progress = LiveUpdateCountdown.progress(
            startMillis = startElapsedRealtime,
            endMillis = timer.endElapsedRealtime,
            nowMillis = nowElapsedRealtime
        )
        val publicVersion = platformRunningBuilder(
            context = context,
            timerId = timer.id,
            title = context.getString(R.string.notif_timer_generic),
            endWallClock = endWallClock,
            contentIntent = contentIntent,
            progress = progress
        ).setVisibility(Notification.VISIBILITY_PUBLIC).build()
        val builder = platformRunningBuilder(
            context = context,
            timerId = timer.id,
            title = timer.label.ifBlank { context.getString(R.string.notif_timer_generic) },
            endWallClock = endWallClock,
            contentIntent = contentIntent,
            progress = progress
        )
        if (hidePublicLabel) {
            builder
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(Notification.VISIBILITY_PUBLIC)
        }
        if (promoted) PromotedOngoingNotification.request(builder)
        return builder.build()
    }

    @RequiresApi(ANDROID_16_API)
    private fun platformRunningBuilder(
        context: Context,
        timerId: Int,
        title: String,
        endWallClock: Long,
        contentIntent: PendingIntent,
        progress: Int
    ): Notification.Builder = Notification.Builder(context, CHANNEL_RUNNING_TIMER)
        .setSmallIcon(R.drawable.ic_notif_timer)
        .setContentTitle(title)
        .setContentText(context.getString(R.string.notif_timer_running_text))
        .setSubText(context.getString(R.string.notif_timer_generic))
        .setCategory(Notification.CATEGORY_PROGRESS)
        .setOngoing(true)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setShowWhen(true)
        .setWhen(endWallClock)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)
        .setContentIntent(contentIntent)
        .addRunningActions(context, timerId)
        .setStyle(LiveUpdateCountdown.progressStyle(context, progress, R.drawable.ic_alarm))

    private fun createRunningChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RUNNING_TIMER,
                context.getString(R.string.notif_channel_running_timers),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_running_timers_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
    }

    fun postFinished(
        context: Context,
        timerId: Int,
        label: String,
        hidePublicLabel: Boolean = shouldHidePublicLabels(context)
    ) {
        AlarmService.createNotificationChannels(context)
        try {
            NotificationManagerCompat.from(context).notify(
                notificationId(timerId),
                buildFinishedNotification(context, timerId, label, hidePublicLabel)
            )
        } catch (_: SecurityException) {
            // Notification permission denied; expiry is still persisted so the
            // timer shows as finished when the app is reopened.
        } catch (error: Exception) {
            Log.w(TAG, "Failed to post timer-finished notification", error)
        }
    }

    internal fun buildFinishedNotification(
        context: Context,
        timerId: Int,
        label: String,
        hidePublicLabel: Boolean
    ): Notification {
        val contentIntent = openAppIntent(context, notificationId(timerId))
        val restartIntent = restartPendingIntent(context, timerId, notificationId(timerId))
        val privateBuilder = NotificationCompat.Builder(context, AlarmService.CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_notif_timer)
            .setContentTitle(context.getString(R.string.notif_timer_finished_title))
            .setContentText(label.ifBlank { context.getString(R.string.notif_timer_generic) })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_alarm, context.getString(R.string.timer_restart), restartIntent)
        val publicVersion = NotificationCompat.Builder(context, AlarmService.CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_notif_timer)
            .setContentTitle(context.getString(R.string.notif_timer_finished_title))
            .setContentText(context.getString(R.string.notif_timer_generic))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_alarm, context.getString(R.string.timer_restart), restartIntent)
            .build()
        return applyPublicLabelPolicy(privateBuilder, hidePublicLabel, publicVersion).build()
    }

    internal fun applyPublicLabelPolicy(
        privateBuilder: NotificationCompat.Builder,
        hidePublicLabel: Boolean,
        publicVersion: Notification
    ): NotificationCompat.Builder {
        return if (hidePublicLabel) {
            privateBuilder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            privateBuilder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
    }

    internal fun shouldHidePublicLabels(context: Context): Boolean {
        val app = context.applicationContext as? AlarmClockApp ?: return true
        return runCatching {
            app.preferencesManager.shouldHideLabelsOnPublicSurfaces()
        }.getOrDefault(true)
    }

    /** Whether a finished timer says its name while it rings. */
    internal fun speaksNames(context: Context): Boolean {
        val app = context.applicationContext as? AlarmClockApp ?: return false
        return runCatching { app.preferencesManager.getCachedSettings().speakTimerNames }.getOrDefault(false)
    }

    fun postTimersCanceledAfterRestart(context: Context, canceledCount: Int) {
        if (canceledCount <= 0) return
        AlarmService.createNotificationChannels(context)
        try {
            NotificationManagerCompat.from(context).notify(
                TIMER_REBOOT_NOTIFICATION_ID,
                NotificationCompat.Builder(context, AlarmService.CHANNEL_TIMER)
                    .setSmallIcon(R.drawable.ic_notif_timer)
                    .setContentTitle(context.getString(R.string.notif_timers_canceled_title))
                    .setContentText(
                        context.resources.getQuantityString(
                            R.plurals.notif_timers_canceled_text,
                            canceledCount,
                            canceledCount
                        )
                    )
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent(context, TIMER_REBOOT_NOTIFICATION_ID))
                    .build()
            )
        } catch (_: SecurityException) {
            // Notification permission denied.
        } catch (error: Exception) {
            Log.w(TAG, "Failed to post timer restart notification", error)
        }
    }

    fun cancelTimer(context: Context, timerId: Int) {
        try {
            NotificationManagerCompat.from(context)
                .cancel(notificationId(timerId))
        } catch (_: Exception) {
            // Notification is already gone.
        }
    }

    fun cancelFinished(context: Context, timerId: Int) = cancelTimer(context, timerId)

    internal fun notificationId(timerId: Int): Int = TIMER_NOTIFICATION_BASE_ID + timerId

    internal fun restartPendingIntent(
        context: Context,
        timerId: Int,
        requestCode: Int
    ): PendingIntent = PendingIntent.getService(
        context,
        requestCode,
        Intent(context, TimerAlarmService::class.java)
            .setAction(TimerAlarmService.ACTION_RESTART)
            .putExtra(TimerAlarmService.EXTRA_TIMER_ID, timerId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun timerActionIntent(context: Context, timerId: Int, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            notificationId(timerId),
            Intent(context, TimerExpiryReceiver::class.java)
                .setAction(action)
                .putExtra(TimerAlarmScheduler.EXTRA_TIMER_ID, timerId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun openAppIntent(context: Context, requestCode: Int): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
