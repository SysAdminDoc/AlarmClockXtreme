package com.sysadmindoc.alarmclock.worker

import android.Manifest
import android.content.Context
import com.sysadmindoc.alarmclock.R
import android.content.pm.PackageManager

enum class GuardianSmsPath {
    INACTIVE,
    DIRECT_SMS,
    NEEDS_SEND_SMS_PERMISSION,
    SMS_COMPOSER
}

data class GuardianReadiness(
    val enabledAlarmCount: Int,
    val smsPath: GuardianSmsPath,
    val hasSendSmsPermission: Boolean,
    val hasCallPhonePermission: Boolean
) {
    val hasEnabledAlarms: Boolean
        get() = enabledAlarmCount > 0

    val needsSmsPermission: Boolean
        get() = smsPath == GuardianSmsPath.NEEDS_SEND_SMS_PERMISSION

    val needsCallPermission: Boolean
        get() = hasEnabledAlarms && !hasCallPhonePermission

    val needsUserAction: Boolean
        get() = needsSmsPermission || needsCallPermission

    /** The runtime permissions to ask for, texts first since they go out first. */
    val missingPermissions: List<String>
        get() = buildList {
            if (needsSmsPermission) add(Manifest.permission.SEND_SMS)
            if (needsCallPermission) add(Manifest.permission.CALL_PHONE)
        }
}

internal object GuardianEscalationPolicy {
    /**
     * Every build can send the alert text itself once SEND_SMS is granted.
     * A tablet with no SMS hardware only gets the prefilled composer, so it
     * is never asked for a permission it can't use.
     */
    fun canText(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    fun canSendDirectSms(canText: Boolean, hasSendSmsPermission: Boolean): Boolean =
        canText && hasSendSmsPermission

    fun readiness(
        canText: Boolean,
        enabledAlarmCount: Int,
        hasSendSmsPermission: Boolean,
        hasCallPhonePermission: Boolean
    ): GuardianReadiness {
        val count = enabledAlarmCount.coerceAtLeast(0)
        val smsPath = when {
            count == 0 -> GuardianSmsPath.INACTIVE
            canSendDirectSms(canText, hasSendSmsPermission) -> GuardianSmsPath.DIRECT_SMS
            canText -> GuardianSmsPath.NEEDS_SEND_SMS_PERMISSION
            else -> GuardianSmsPath.SMS_COMPOSER
        }
        return GuardianReadiness(
            enabledAlarmCount = count,
            smsPath = smsPath,
            hasSendSmsPermission = hasSendSmsPermission,
            hasCallPhonePermission = hasCallPhonePermission
        )
    }

    /**
     * The name the alert uses for the alarm. Most alarms have no label, and
     * the service passes that through as an empty string, which read
     * "Guardian Alert:  was not dismissed".
     */
    fun alarmName(label: String?, fallback: String): String =
        label?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

    fun buildMessage(context: Context, label: String): String =
        context.getString(R.string.guardian_sms_message, label)

    /**
     * Keep only characters that are safe in tel:/smsto: targets. Returns null
     * when fewer than three digits remain, so the worker never opens garbage.
     */
    fun sanitisePhone(raw: String): String? {
        val cleaned = buildString {
            for (c in raw) {
                if (c.isDigit() || c == '+' || c == '-') append(c)
            }
        }
        return if (cleaned.count { it.isDigit() } >= 3) cleaned else null
    }
}
