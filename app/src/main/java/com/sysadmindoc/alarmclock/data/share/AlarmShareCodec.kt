package com.sysadmindoc.alarmclock.data.share

import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.data.backup.AlarmBackup
import com.sysadmindoc.alarmclock.data.backup.BackupManager
import com.sysadmindoc.alarmclock.data.backup.toAlarmBackup
import com.sysadmindoc.alarmclock.data.backup.toAlarmOrNull
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

@JsonClass(generateAdapter = true)
data class AlarmSharePayload(
    val version: Int = 1,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val alarm: AlarmBackup
)

object AlarmShareCodec {
    const val SCHEME = "acx"
    const val HOST = "alarm"
    const val DATA_PARAM = "data"
    private const val MAX_SUPPORTED_VERSION = 1
    private val REFERENCE_BACKED_CHALLENGES = setOf(
        "NFC_SCAN",
        "BARCODE_SCAN",
        "PHOTO_MATCH",
        "WIFI_CONNECT"
    )

    /**
     * Hard ceiling on the base64 token we'll attempt to decode. A real
     * AlarmBackup serialises to ~1-2 KB; even a worst-case alarm with the
     * maximum challenge chain, ringtone pool, and morning routine sits well
     * under 8 KB. 16 KB leaves comfortable headroom while ensuring a hostile
     * deep-link can't OOM the process by handing us a multi-megabyte token.
     */
    private const val MAX_TOKEN_LENGTH = 16 * 1024

    private val payloadAdapter = Moshi.Builder()
        .build()
        .adapter(AlarmSharePayload::class.java)

    fun createDeepLink(alarm: Alarm): String {
        return "$SCHEME://$HOST?$DATA_PARAM=${encodeToken(alarm)}"
    }

    fun encodeToken(alarm: Alarm): String {
        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(encodeJson(alarm).toByteArray(Charsets.UTF_8))
    }

    /**
     * The share payload as plain JSON, before a link turns it into base64.
     * The template for new alarms is stored in this form too, so a saved
     * setup reads back exactly the way a shared alarm does. A pause and a
     * changed next ring are the sender's own plan, so they stay behind.
     */
    fun encodeJson(alarm: Alarm): String =
        payloadAdapter.toJson(
            AlarmSharePayload(alarm = alarm.sanitized().copy(pausedUntilMillis = 0L).withoutOneOffRing().toAlarmBackup())
        )

    /** Reads what [encodeJson] wrote. Throws on anything else. */
    fun decodeJson(json: String): Alarm {
        val payload = payloadAdapter.fromJson(json)
            ?: throw IllegalArgumentException("Invalid shared alarm payload")
        require(payload.version in 1..MAX_SUPPORTED_VERSION) {
            "Unsupported shared alarm version ${payload.version}"
        }
        return payload.alarm.toAlarmOrNull()
            ?: throw IllegalArgumentException("Shared alarm payload is not usable")
    }

    fun decodeToken(token: String): Result<Alarm> {
        return runCatching {
            require(token.isNotBlank()) { "Empty share token" }
            require(token.length <= MAX_TOKEN_LENGTH) {
                "Shared alarm token exceeds maximum size"
            }
            decodeJson(String(Base64.getUrlDecoder().decode(token), Charsets.UTF_8))
        }
    }

    internal fun tokenStorageKey(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
        val hash = buildString(digest.size * 2) {
            digest.forEach { byte ->
                append("%02x".format(Locale.US, byte.toInt() and 0xff))
            }
        }
        return "${token.length}:$hash"
    }

    /**
     * @param defaultLabel what an unlabelled shared alarm is called. Passed in
     * rather than hardcoded because this object has no Context and the label is
     * shown to the person doing the import.
     */
    fun prepareImportedAlarm(
        alarm: Alarm,
        defaultLabel: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Alarm {
        return alarm.copy(
            id = 0,
            label = alarm.label.ifBlank { defaultLabel },
            isEnabled = false,
            createdAt = nowMillis,
            nextTriggerTime = 0,
            pausedUntilMillis = 0L
        ).withoutOneOffRing().sanitized()
    }

    /** What the receiving side keeps when it doesn't trust the sender: nothing that points anywhere. */
    fun stripRiskyImportedFields(alarm: Alarm): Alarm =
        withoutPrivateDetails(
            alarm.copy(
                ringtoneUri = "",
                spotifyUri = "",
                hueEnabled = false,
                ringtonePool = "",
                firingBackgroundImageEnabled = false,
                firingBackgroundImageUri = "",
                firingBackgroundBlurEnabled = true
            )
        )

    /**
     * What a link holds unless the sender chooses otherwise. A link gets
     * forwarded and stays in chats, so the phone numbers, places, networks,
     * codes and addresses of the person who made the alarm stay out of it.
     */
    fun withoutPrivateDetails(alarm: Alarm): Alarm {
        // A sound or photo picked from a folder carries the folder's name.
        return BackupManager.withoutUnportableMedia(alarm).copy(
            nfcTagId = "",
            barcodeValue = "",
            // Nothing left to open once the code is gone, and a shared alarm
            // must never point this phone at a stranger's address.
            barcodeOpenLink = false,
            photoMatchUri = "",
            guardianEnabled = false,
            guardianPhone = "",
            locationDismissEnabled = false,
            locationDismissLat = 0.0,
            locationDismissLng = 0.0,
            locationDismissRadius = 100,
            skipPlaceEnabled = false,
            skipPlaceLat = 0.0,
            skipPlaceLng = 0.0,
            wifiDismissSsid = "",
            internetRadioUrl = "",
            morningRoutine = "",
            challengeType = alarm.challengeType
                .takeUnless { it.uppercase(Locale.US) in REFERENCE_BACKED_CHALLENGES }
                ?: "NONE",
            challengeChain = alarm.challengeChain
                .split(",")
                .map { it.trim() }
                .filter {
                    it.isNotEmpty() && it.uppercase(Locale.US) !in REFERENCE_BACKED_CHALLENGES
                }
                .joinToString(","),
            dismissActionType = "NONE",
            dismissActionPayload = ""
        ).sanitized()
    }
}
