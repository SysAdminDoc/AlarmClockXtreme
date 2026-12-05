package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.net.URI
import java.util.Locale

/**
 * The barcode step's "open the link" option (#69). The app opens the alarm's
 * own saved value, never what the camera read, and only a plain web address:
 * intent:, file:, content: and javascript: values could start other apps or
 * reach private files, so they are refused here and in [Alarm.sanitized].
 */
object BarcodeLinkPolicy {
    private val WEB_SCHEMES = setOf("http", "https")

    /** The trimmed address when [value] is an http or https URL with a host, else null. */
    fun openableUrl(value: String): String? {
        val candidate = value.trim()
        if (candidate.isEmpty()) return null
        if (candidate.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme !in WEB_SCHEMES) return null
        if (uri.isOpaque) return null
        val authority = uri.rawAuthority.orEmpty()
        val host = uri.host ?: authority.substringAfterLast('@').substringBefore(':')
        if (host.isBlank()) return null
        return candidate
    }

    /**
     * The address to open after a dismiss, or null. It takes a real scan of the
     * saved code ([barcodeScanned]) and a fully cleared dismiss
     * ([challengeSolved]): a bypass timer or a math step swapped in after a
     * camera failure never opens anything.
     */
    fun linkToOpen(alarm: Alarm?, barcodeScanned: Boolean, challengeSolved: Boolean): String? {
        if (alarm == null || !alarm.barcodeOpenLink) return null
        if (!barcodeScanned || !challengeSolved) return null
        return openableUrl(alarm.barcodeValue)
    }
}
