package com.sysadmindoc.alarmclock.worker

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.service.AlarmService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * v1.2.0: Guardian Angel worker.
 *
 * If the alarm was not dismissed within `guardianDelaySec`, escalates to the
 * emergency contact. F-Droid builds can send automatic SMS after explicit user
 * opt-in. Play builds never use direct SMS; they post a high-priority
 * actionable notification (plus best-effort composer launch) and can place a
 * call via [TelecomManager] when `CALL_PHONE` is granted.
 */
@HiltWorker
class GuardianWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val rawPhone = inputData.getString("guardian_phone")?.trim().orEmpty()
        if (rawPhone.isBlank()) return Result.success()
        val phone = GuardianEscalationPolicy.sanitisePhone(rawPhone) ?: return Result.success()
        val label = GuardianEscalationPolicy.alarmName(
            inputData.getString("alarm_label"),
            applicationContext.getString(R.string.guardian_default_alarm_label)
        )
        val message = GuardianEscalationPolicy.buildMessage(applicationContext, label)
        val canSendDirectSms = GuardianEscalationPolicy.canSendDirectSms(
            canText = GuardianEscalationPolicy.canText(context),
            hasSendSmsPermission = hasPermission(Manifest.permission.SEND_SMS)
        )

        val directSmsSent = canSendDirectSms && sendDirectSms(phone, message)
        val callPlaced = if (hasPermission(Manifest.permission.CALL_PHONE)) {
            placeDirectCall(phone)
        } else {
            false
        }

        // Android 10-16 Background Activity Launch (BAL) restrictions silently
        // drop startActivity() from background workers. Always post an
        // actionable notification whenever interactive SMS/call is still needed
        // so the escalation surface isn't silently lost.
        if (!directSmsSent || !callPlaced) {
            postEscalationNotification(phone, label, message)
        }
        if (!directSmsSent) {
            openSmsComposer(phone, message)
        }
        if (!callPlaced && directSmsSent) {
            openEmergencyDialer(phone)
        }

        return Result.success()
    }

    private fun resolveSmsManager(): SmsManager? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }

    private fun sendDirectSms(phone: String, message: String): Boolean =
        try {
            val smsManager = resolveSmsManager() ?: return false
            val parts = smsManager.divideMessage(message)
            if (parts != null && parts.size > 1) {
                smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(phone, null, message, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }

    @SuppressLint("MissingPermission")
    private fun placeDirectCall(phone: String): Boolean {
        val uri = Uri.fromParts("tel", phone, null)
        // Prefer TelecomManager.placeCall() so calls work from a background
        // worker without relying on background activity launches.
        val placedViaTelecom = runCatching {
            val telecom = context.getSystemService(TelecomManager::class.java) ?: return@runCatching false
            telecom.placeCall(uri, Bundle())
            true
        }.getOrDefault(false)
        if (placedViaTelecom) return true

        return runCatching {
            val callIntent = Intent(Intent.ACTION_CALL, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(callIntent)
            true
        }.getOrDefault(false)
    }

    private fun smsComposerIntent(phone: String, message: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null)).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun openSmsComposer(phone: String, message: String): Boolean =
        try {
            context.startActivity(smsComposerIntent(phone, message))
            true
        } catch (_: Exception) {
            false
        }

    private fun openEmergencyDialer(phone: String) {
        try {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
        } catch (_: Exception) {
            // Best-effort fallback; the actionable notification stays visible.
        }
    }

    private fun postEscalationNotification(phone: String, label: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            return
        }
        runCatching {
            val smsPi = PendingIntent.getActivity(
                context,
                GUARDIAN_SMS_REQUEST_CODE,
                smsComposerIntent(phone, message),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val dialIntent = Intent(
                if (hasPermission(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                Uri.fromParts("tel", phone, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val callPi = PendingIntent.getActivity(
                context,
                GUARDIAN_CALL_REQUEST_CODE,
                dialIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, AlarmService.CHANNEL_MISSED)
                .setSmallIcon(R.drawable.ic_notif_guardian)
                .setContentTitle(context.getString(R.string.guardian_escalation_notif_title))
                .setContentText(context.getString(R.string.guardian_escalation_notif_text, label))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(smsPi)
                .addAction(R.drawable.ic_alarm, context.getString(R.string.guardian_escalation_action_sms), smsPi)
                .addAction(R.drawable.ic_alarm, context.getString(R.string.guardian_escalation_action_call), callPi)
                .build()
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                hasPermission(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                try {
                    NotificationManagerCompat.from(context).notify(GUARDIAN_NOTIFICATION_ID, notification)
                } catch (_: SecurityException) {
                    // Notification permission revoked between check and notify; keep worker successful.
                }
            }
        }
    }

    private fun hasPermission(name: String): Boolean =
        ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED

    companion object {
        internal const val GUARDIAN_NOTIFICATION_ID = 4001
        private const val GUARDIAN_SMS_REQUEST_CODE = 4002
        private const val GUARDIAN_CALL_REQUEST_CODE = 4003
    }
}
