package com.sysadmindoc.alarmclock.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat

/** The name of the Wi-Fi network the phone is on, for saving it as a dismiss network. */
object CurrentWifi {
    private const val UNKNOWN_SSID = "<unknown ssid>"

    /**
     * Android 12+ hides the network name without precise location, and
     * older releases without coarse location, the same rule the Wi-Fi
     * challenge follows when it rings.
     */
    val requiredPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.ACCESS_FINE_LOCATION
        } else {
            Manifest.permission.ACCESS_COARSE_LOCATION
        }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, requiredPermission) == PackageManager.PERMISSION_GRANTED

    /** The network's name, or blank when there's none, it's hidden, or the app may not read it. */
    fun ssid(context: Context): String {
        if (!hasPermission(context)) return ""
        val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java) ?: return ""
        @Suppress("DEPRECATION")
        val raw = try {
            wifiManager.connectionInfo?.ssid
        } catch (_: SecurityException) {
            null
        }
        val name = raw.orEmpty().removeSurrounding("\"")
        return if (name == UNKNOWN_SSID) "" else name.trim()
    }
}
