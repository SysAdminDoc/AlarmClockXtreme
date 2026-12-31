package com.sysadmindoc.alarmclock.service

import android.app.Notification
import android.os.Bundle

internal object PromotedOngoingNotification {
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    fun isRequested(notification: Notification): Boolean =
        notification.extras.getBoolean(EXTRA_REQUEST_PROMOTED_ONGOING)

    fun request(builder: Notification.Builder) {
        builder.addExtras(Bundle().apply {
            putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        })
        runCatching {
            Notification.Builder::class.java
                .getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                .invoke(builder, true)
        }
    }
}
