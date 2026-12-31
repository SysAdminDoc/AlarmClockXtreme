package com.sysadmindoc.alarmclock.service

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import com.sysadmindoc.alarmclock.R

/**
 * Alarm sounds shipped inside the APK next to [AlarmToneFallback]'s melodic chime: classic
 * alarm clock sounds (most synthesized by `scripts/tones/make_classic_tones.py`, four recorded)
 * and wake-up songs (a chorus of each, faded out with a short rest so the looping player
 * repeats it like a ringtone).
 *
 * An alarm saves one by name, `android.resource://<package>/raw/<name>`, because numeric
 * resource ids move between builds. `BackupManager.isPortableMediaUri` already treats this
 * app's own android.resource URIs as portable, so backups and share links keep them.
 */
object BundledAlarmTones {

    enum class Kind { CLASSIC, SONG }

    data class Tone(
        val resourceName: String,
        @RawRes val resId: Int,
        @StringRes val titleRes: Int,
        @StringRes val subtitleRes: Int,
        val kind: Kind,
        val explicit: Boolean = false
    )

    // Listing each file through R.raw keeps resource shrinking from dropping tones that the
    // rest of the app only reaches by name.
    val all: List<Tone> = listOf(
        Tone("classic_digital_beep", R.raw.classic_digital_beep, R.string.tone_classic_digital_beep, R.string.tone_classic_digital_beep_subtitle, Kind.CLASSIC),
        Tone("classic_clock_radio_buzzer", R.raw.classic_clock_radio_buzzer, R.string.tone_classic_clock_radio_buzzer, R.string.tone_classic_clock_radio_buzzer_subtitle, Kind.CLASSIC),
        Tone("classic_low_tone", R.raw.classic_low_tone, R.string.tone_classic_low_tone, R.string.tone_classic_low_tone_subtitle, Kind.CLASSIC),
        Tone("classic_twin_bell", R.raw.classic_twin_bell, R.string.tone_classic_twin_bell, R.string.tone_classic_twin_bell_subtitle, Kind.CLASSIC),
        Tone("classic_rotary_phone", R.raw.classic_rotary_phone, R.string.tone_classic_rotary_phone, R.string.tone_classic_rotary_phone_subtitle, Kind.CLASSIC),
        Tone("classic_school_bell", R.raw.classic_school_bell, R.string.tone_classic_school_bell, R.string.tone_classic_school_bell_subtitle, Kind.CLASSIC),
        Tone("classic_cuckoo", R.raw.classic_cuckoo, R.string.tone_classic_cuckoo, R.string.tone_classic_cuckoo_subtitle, Kind.CLASSIC),
        Tone("classic_rooster", R.raw.classic_rooster, R.string.tone_classic_rooster, R.string.tone_classic_rooster_subtitle, Kind.CLASSIC),
        Tone("classic_car_horn", R.raw.classic_car_horn, R.string.tone_classic_car_horn, R.string.tone_classic_car_horn_subtitle, Kind.CLASSIC),
        Tone("classic_brass_band", R.raw.classic_brass_band, R.string.tone_classic_brass_band, R.string.tone_classic_brass_band_subtitle, Kind.CLASSIC),
        Tone("classic_eight_bit_rise", R.raw.classic_eight_bit_rise, R.string.tone_classic_eight_bit_rise, R.string.tone_classic_eight_bit_rise_subtitle, Kind.CLASSIC),
        Tone("song_wake_the_fuck_up", R.raw.song_wake_the_fuck_up, R.string.tone_song_wake_the_fuck_up, R.string.tone_song_wake_the_fuck_up_subtitle, Kind.SONG, explicit = true),
        Tone("song_get_your_ass_out_of_bed", R.raw.song_get_your_ass_out_of_bed, R.string.tone_song_get_your_ass_out_of_bed, R.string.tone_song_get_your_ass_out_of_bed_subtitle, Kind.SONG, explicit = true),
        Tone("song_boots_on_the_floor", R.raw.song_boots_on_the_floor, R.string.tone_song_boots_on_the_floor, R.string.tone_song_boots_on_the_floor_subtitle, Kind.SONG),
        Tone("song_coffee_coffee_coffee", R.raw.song_coffee_coffee_coffee, R.string.tone_song_coffee_coffee_coffee, R.string.tone_song_coffee_coffee_coffee_subtitle, Kind.SONG),
        Tone("song_your_boss_already_called", R.raw.song_your_boss_already_called, R.string.tone_song_your_boss_already_called, R.string.tone_song_your_boss_already_called_subtitle, Kind.SONG),
        Tone("song_hallelujah_youre_late", R.raw.song_hallelujah_youre_late, R.string.tone_song_hallelujah_youre_late, R.string.tone_song_hallelujah_youre_late_subtitle, Kind.SONG),
        Tone("song_heave_ho_out_of_bed", R.raw.song_heave_ho_out_of_bed, R.string.tone_song_heave_ho_out_of_bed, R.string.tone_song_heave_ho_out_of_bed_subtitle, Kind.SONG),
        Tone("song_drop_the_blanket", R.raw.song_drop_the_blanket, R.string.tone_song_drop_the_blanket, R.string.tone_song_drop_the_blanket_subtitle, Kind.SONG),
        Tone("song_five_more_minutes", R.raw.song_five_more_minutes, R.string.tone_song_five_more_minutes, R.string.tone_song_five_more_minutes_subtitle, Kind.SONG),
        Tone("song_snooze_button_blues", R.raw.song_snooze_button_blues, R.string.tone_song_snooze_button_blues, R.string.tone_song_snooze_button_blues_subtitle, Kind.SONG),
        Tone("song_monday_again", R.raw.song_monday_again, R.string.tone_song_monday_again, R.string.tone_song_monday_again_subtitle, Kind.SONG),
    )

    fun uri(packageName: String, tone: Tone): Uri =
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/raw/${tone.resourceName}")

    /**
     * The bundled tone a saved sound points at, matched on the resource name alone. Labels use
     * this; playback opens the saved URI as it is and falls back like any other tone.
     */
    fun find(uri: String): Tone? {
        val prefix = "${ContentResolver.SCHEME_ANDROID_RESOURCE}://"
        if (!uri.startsWith(prefix)) return null
        val path = uri.removePrefix(prefix).substringAfter('/', missingDelimiterValue = "")
        if (!path.startsWith("raw/")) return null
        val name = path.removePrefix("raw/")
        return all.firstOrNull { it.resourceName == name }
    }

    /** Any sound that ships in the APK, the melodic chime included. */
    fun isBuiltIn(packageName: String, uri: String): Boolean =
        find(uri) != null || AlarmToneFallback.isBundledMelodicTone(packageName, uri)
}
