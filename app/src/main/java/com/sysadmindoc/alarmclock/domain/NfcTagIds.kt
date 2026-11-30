package com.sysadmindoc.alarmclock.domain

import java.util.Locale

/**
 * NFC tag ids as the app stores, shows and compares them.
 *
 * The phone hands over a tag's UID as raw bytes, which the ringing screen turns
 * into bare lowercase hex. People also type or paste ids from other apps: NFC
 * Tools prints `04:A2:3B:1C:5D:80:00`, others use spaces or dashes, and some
 * print the bytes in reverse. All of those name the same tag, so every
 * comparison goes through [matches], which normalizes both sides and also
 * accepts the reversed byte order (issue #67).
 */
object NfcTagIds {
    const val MAX_ID_CHARS = 64

    private val TOKEN_SPLIT = Regex("[^A-Za-z0-9]+")

    /**
     * Lowercase letters and digits only. Separators of any kind go, a `0x`
     * prefix on the whole id or on each byte goes, and a single hex digit
     * between separators gets its leading zero back (`4:A2` is `04a2`).
     */
    fun normalize(raw: String): String {
        val tokens = raw.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
        val several = tokens.size > 1
        return tokens.joinToString("") { token ->
            val lower = token.lowercase(Locale.US)
            val bare = if (lower.length > 2 && lower.startsWith("0x")) lower.substring(2) else lower
            if (several && bare.length == 1 && bare[0].isHexDigit()) "0$bare" else bare
        }.take(MAX_ID_CHARS)
    }

    /** The UID bytes Android reports, as the lowercase hex the app stores. */
    fun fromBytes(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
    }

    /** True when [id] normalizes to whole bytes of hex, the shape every real UID has. */
    fun looksLikeTagId(id: String): Boolean {
        val normalized = normalize(id)
        return normalized.length >= 2 &&
            normalized.length % 2 == 0 &&
            normalized.all { it.isHexDigit() }
    }

    /**
     * True when [scanned] and [registered] name the same tag: equal once both
     * are normalized, or equal with the registered id's bytes reversed.
     */
    fun matches(scanned: String, registered: String): Boolean {
        val a = normalize(scanned)
        val b = normalize(registered)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return a.length == b.length && looksLikeTagId(b) && reverseBytes(b) == a
    }

    /** NFC Tools style for showing an id: `04:A2:3B`. Anything that isn't whole hex bytes shows as typed, uppercased. */
    fun display(id: String): String {
        val normalized = normalize(id)
        if (!looksLikeTagId(normalized)) return normalized.uppercase(Locale.US)
        return normalized.chunked(2).joinToString(":").uppercase(Locale.US)
    }

    private fun reverseBytes(hex: String): String = hex.chunked(2).reversed().joinToString("")

    private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    private const val HEX = "0123456789abcdef"
}
