package com.sysadmindoc.alarmclock.service

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Tells a ringing service that its notification was swiped away. Since Android
 * 14 that works on an unlocked phone even for an ongoing one, and the ring went
 * on with no buttons left to stop it.
 *
 * The swipe comes back as a broadcast to a receiver that lives only while the
 * ring does. Nobody listens after a dismissal, so nothing is posted again and
 * no service is started to hear about it. [deleteIntent] starts the listening,
 * [stop] ends it.
 */
internal class RingSwipeWatcher(
    private val service: Service,
    private val notificationId: Int,
    private val onSwiped: () -> Unit
) {
    private var receiver: BroadcastReceiver? = null
    private val action: String get() = "$ACTION_PREFIX$notificationId"

    @Synchronized
    fun deleteIntent(): PendingIntent {
        listen()
        return PendingIntent.getBroadcast(
            service,
            notificationId,
            Intent(action).setPackage(service.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @Synchronized
    fun stop() {
        receiver?.let { runCatching { service.unregisterReceiver(it) } }
        receiver = null
    }

    // The ring must not depend on this: without the receiver a swipe is just
    // not noticed, as before.
    private fun listen() {
        if (receiver != null) return
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onSwiped()
        }
        runCatching {
            ContextCompat.registerReceiver(
                service, listener, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.onSuccess { receiver = listener }
            .onFailure { Log.w(TAG, "Swipes on the ringing notification won't be noticed", it) }
    }

    companion object {
        private const val TAG = "RingSwipeWatcher"
        private const val ACTION_PREFIX = "com.sysadmindoc.alarmclock.action.RING_SWIPED_"
    }
}

/** Back in the shade without a card on top of what the user is doing now. */
internal fun NotificationCompat.Builder.setPutBack(): NotificationCompat.Builder = setSilent(true)
