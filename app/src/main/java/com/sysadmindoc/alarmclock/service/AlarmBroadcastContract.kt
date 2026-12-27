package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.content.Intent

/** What the automation apps named in Settings receive. The README documents it. */
object AlarmBroadcastContract {
    private const val PREFIX = "com.sysadmindoc.alarmclock.action"
    const val ACTION_ALARM_FIRED = "$PREFIX.ALARM_FIRED"
    const val ACTION_ALARM_SNOOZED = "$PREFIX.ALARM_SNOOZED"
    const val ACTION_ALARM_DISMISSED = "$PREFIX.ALARM_DISMISSED"
    const val ACTION_ALARM_MISSED = "$PREFIX.ALARM_MISSED"
    const val ACTION_ALARM_SKIPPED = "$PREFIX.ALARM_SKIPPED"

    const val EXTRA_ALARM_ID = "alarmId"
    const val EXTRA_LABEL = "label"
    const val EXTRA_DISPLAY_TIME = "displayTime"
    const val EXTRA_OCCURRED_AT = "occurredAt"
    const val EXTRA_FIRE_ID = "fireId"

    fun actionFor(event: WebhookEvent): String? = when (event) {
        WebhookEvent.AlarmFired -> ACTION_ALARM_FIRED
        WebhookEvent.AlarmSnoozed -> ACTION_ALARM_SNOOZED
        WebhookEvent.AlarmDismissed -> ACTION_ALARM_DISMISSED
        WebhookEvent.AlarmMissed -> ACTION_ALARM_MISSED
        WebhookEvent.AlarmSkipped -> ACTION_ALARM_SKIPPED
        WebhookEvent.Test -> null
    }

    /** One broadcast per app in [packages]. One without a package would show every app the alarm's name. */
    fun send(
        context: Context,
        packages: List<String>,
        action: String,
        alarmId: Long,
        label: String = "",
        displayTime: String = "",
        fireId: String = ""
    ) {
        val occurredAt = System.currentTimeMillis()
        packages.forEach { target ->
            context.sendBroadcast(
                Intent(action).apply {
                    setPackage(target)
                    putExtra(EXTRA_ALARM_ID, alarmId)
                    putExtra(EXTRA_LABEL, label)
                    putExtra(EXTRA_DISPLAY_TIME, displayTime)
                    putExtra(EXTRA_OCCURRED_AT, occurredAt)
                    if (fireId.isNotBlank()) putExtra(EXTRA_FIRE_ID, fireId)
                }
            )
        }
    }
}
