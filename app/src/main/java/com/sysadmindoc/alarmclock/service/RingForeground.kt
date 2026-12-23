package com.sysadmindoc.alarmclock.service

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build

/**
 * Puts a ringing service in the foreground, in the first minute after a restart
 * too.
 *
 * While an app runs on the allowance it gets for the boot broadcast, Android 15
 * and later refuse a foreground service that is only for media playback. The
 * ring services therefore also declare the type kept for apps that set exact
 * alarms, which Android lets through at any time. It checks for one allowed type
 * among those given, so starting with everything the manifest declares is
 * enough. The second try is for a phone that refuses any start with playback in
 * it.
 */
internal object RingForeground {
    /** Throws what Android threw when it refuses both. */
    fun start(service: Service, notificationId: Int, notification: Notification) {
        try {
            service.startForeground(notificationId, notification)
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) throw e
            service.startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        }
    }

    /**
     * Puts the same notification up with no service behind it. It gets a group
     * of its own, because Android 16 files loose ones together without sound or
     * their full screen.
     */
    fun postAlone(context: Context, notificationId: Int, notification: Notification) {
        val alone = Notification.Builder.recoverBuilder(context, notification)
            .setGroup("acx_ring_without_service_$notificationId")
            .setGroupAlertBehavior(Notification.GROUP_ALERT_ALL)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(notificationId, alone)
    }
}
