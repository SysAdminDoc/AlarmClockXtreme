package com.sysadmindoc.alarmclock.util

import android.content.Context
import android.os.Build
import android.security.advancedprotection.AdvancedProtectionManager
import androidx.annotation.VisibleForTesting

/**
 * Android 17+ Advanced Protection Mode awareness.
 *
 * When the user turns on system-wide Advanced Protection Mode, ACX tightens
 * optional external attack surfaces to match its privacy-first design:
 * - Outbound webhook egress is paused so alarm metadata never leaves the device.
 * - Unknown-source ringtone imports (external SAF folders and YouTube audio
 *   downloads) are paused while built-in and system alarm tones stay available.
 */
object AdvancedProtectionPolicy {

    @VisibleForTesting
    internal var testOverride: Boolean? = null

    fun isEnabled(context: Context): Boolean {
        testOverride?.let { return it }
        if (Build.VERSION.SDK_INT < 37) return false
        return runCatching {
            val manager = context.getSystemService(AdvancedProtectionManager::class.java)
                ?: (context.getSystemService(Context.ADVANCED_PROTECTION_SERVICE) as? AdvancedProtectionManager)
            manager?.isAdvancedProtectionEnabled == true
        }.getOrDefault(false)
    }

    fun allowsWebhookEgress(context: Context): Boolean = !isEnabled(context)

    fun allowsExternalRingtoneImport(context: Context): Boolean = !isEnabled(context)
}
