package com.sysadmindoc.alarmclock.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sysadmindoc.alarmclock.MainActivity

/** Opens "An alarm didn't ring?" from a notice about one. */
internal object AlarmHelpLink {
    const val ROUTE = "alarm_help"
    private const val REQUEST_CODE = 1_021

    fun pendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CODE,
        Intent(context, MainActivity::class.java)
            .setData(Uri.parse("acx://navigate/$ROUTE"))
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
