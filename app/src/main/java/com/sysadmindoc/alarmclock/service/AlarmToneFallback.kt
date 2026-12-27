package com.sysadmindoc.alarmclock.service

import android.content.ContentResolver
import android.content.Context
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import com.sysadmindoc.alarmclock.R

/**
 * Which tone a ring plays when the one it wanted is missing or won't play.
 *
 * `RingtoneManager.getDefaultUri` never returns null for an alarm: it hands
 * back the `content://settings/system/alarm_alert` alias. On a stripped AOSP
 * build or a managed profile that alias can point at nothing, so the default
 * fails to open exactly like a broken custom tone does. The last step is a
 * tone shipped inside the APK, which no setting or missing file can take away.
 */
internal object AlarmToneFallback {

    const val REASON_BUNDLED_FIRST = "BUNDLED_FALLBACK_TONE"
    const val REASON_DEFAULT_STARTED = "DEFAULT_FALLBACK_STARTED"
    const val REASON_BUNDLED_STARTED = "BUNDLED_FALLBACK_TONE_STARTED"
    private const val DEFAULT_FAILED_PREFIX = "DEFAULT_FALLBACK_FAILED_"
    private const val BUNDLED_FAILED_PREFIX = "BUNDLED_FALLBACK_TONE_FAILED_"

    private const val BUNDLED_MELODIC_RESOURCE_NAME = "melodic_wake_chime"

    // Keep an explicit R.raw reference so resource shrinking never strips the
    // raw asset while persisted URIs stay stable across APK rebuilds and flavors.
    internal val BUNDLED_MELODIC_RES_ID: Int = R.raw.melodic_wake_chime

    fun bundledTone(packageName: String): Uri =
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/${R.raw.alarm_fallback}")

    /** [bundledTone] by name. A notification channel keeps its first sound for good, and ids move between builds. */
    fun bundledToneByName(packageName: String): Uri =
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/raw/alarm_fallback")

    /** Optional offline melodic wake chime bundled inside the APK to reduce sleep inertia. */
    fun bundledMelodicTone(packageName: String): Uri =
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/raw/$BUNDLED_MELODIC_RESOURCE_NAME")

    fun isBundledMelodicTone(packageName: String, uri: String): Boolean =
        uri == bundledMelodicTone(packageName).toString() ||
            uri == "${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/$BUNDLED_MELODIC_RES_ID"

    fun systemDefault(): Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    /**
     * The sound behind the phone's default tone. MediaPlayer looks it up by itself,
     * but ExoPlayer opens `content://settings/system/alarm_alert` as a file, which
     * Android refuses, so every ring on the default tone failed once first.
     */
    fun forMedia3(context: Context, tone: Uri): Uri {
        val type = RingtoneManager.getDefaultType(tone)
        if (type == -1) return tone
        return runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, type) }.getOrNull() ?: tone
    }

    /** The alarm's own tone, else the phone's default, else the tone inside the app. */
    fun firstChoice(configured: String, systemDefault: Uri?, bundled: Uri): Uri =
        configured.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: systemDefault
            ?: bundled

    /** What to try, in order, after [failed] would not play. Never the tone that just failed. */
    fun fallbacks(failed: Uri?, systemDefault: Uri?, bundled: Uri): List<Uri> =
        listOfNotNull(systemDefault, bundled).distinct().filter { it != failed }

    /**
     * Starts the first of [tones] that plays and returns it, or null when none
     * did. [start] throws when a tone won't open; every attempt is reported.
     */
    fun playFirst(
        tones: List<Uri>,
        bundled: Uri,
        start: (Uri) -> Unit,
        report: (succeeded: Boolean, reasonCode: String) -> Unit
    ): Uri? {
        for (tone in tones) {
            val isBundled = tone == bundled
            try {
                start(tone)
                report(true, if (isBundled) REASON_BUNDLED_STARTED else REASON_DEFAULT_STARTED)
                return tone
            } catch (e: Exception) {
                val prefix = if (isBundled) BUNDLED_FAILED_PREFIX else DEFAULT_FAILED_PREFIX
                report(false, prefix + e.javaClass.simpleName)
            }
        }
        return null
    }

    /**
     * The phone's default tone, else the one inside the app, on a looping
     * player at alarm volume. For the direct-boot and timer services, which
     * have no tone of their own to try first. Returns null when neither plays.
     */
    fun startDefaultLooping(context: Context, onFailure: (reasonCode: String) -> Unit): MediaPlayer? {
        var started: MediaPlayer? = null
        val bundled = bundledTone(context.packageName)
        playFirst(
            tones = fallbacks(null, systemDefault(), bundled),
            bundled = bundled,
            start = { tone -> started = startLooping(context, tone) },
            report = { succeeded, reasonCode -> if (!succeeded) onFailure(reasonCode) }
        )
        return started
    }

    private fun startLooping(context: Context, tone: Uri): MediaPlayer {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(AlarmAudioRouting.alarmSonificationAttributes())
            player.setDataSource(context, tone)
            player.isLooping = true
            player.prepare()
            player.start()
            return player
        } catch (e: Exception) {
            runCatching { player.release() }
            throw e
        }
    }
}
