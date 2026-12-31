package com.sysadmindoc.alarmclock.data.model

import androidx.annotation.StringRes
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.NfcTagList
import com.sysadmindoc.alarmclock.domain.BarcodeLinkPolicy
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.domain.SpotifyUriNormalizer
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * Core alarm entity stored in Room database.
 * Maps directly to the alarm list UI and scheduling engine.
 */
@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val hour: Int = 9,
    val minute: Int = 0,
    val label: String = "",
    val isEnabled: Boolean = true,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val ringtoneUri: String = "",           // Empty = device default
    val vibrationEnabled: Boolean = true,
    val vibrationIntensity: Int = 2,        // 0=off, 1=gentle, 2=intense
    val volume: Int = 100,                  // 0-100
    val overrideSystemVolume: Boolean = true,
    val gradualVolumeSeconds: Int = 60,     // Fade-in duration in seconds
    val snoozeDurationMinutes: Int = 10,
    val maxSnoozeCount: Int = 3,            // 0 = unlimited
    val showOnLockScreen: Boolean = true,
    val challengeType: String = "NONE",     // ChallengeType enum name
    val group: String = "",                  // User-defined group tag
    val flashWake: Boolean = false,          // Gradually increase screen brightness
    val vibrationPattern: String = "default", // default, gentle, heartbeat, escalating, sos
    val createdAt: Long = System.currentTimeMillis(),
    val nextTriggerTime: Long = 0,          // Epoch millis of next scheduled fire
    // F11: TTS morning announcement
    val ttsEnabled: Boolean = false,
    // F4: Walk-steps dismiss challenge
    val walkStepsRequired: Int = 30,
    // F5: Post-alarm wake confirmation
    val wakeConfirmEnabled: Boolean = false,
    val wakeConfirmDelayMinutes: Int = 10,
    // F7: Smart alarm window (light-sleep detection)
    val smartAlarmEnabled: Boolean = false,
    val smartAlarmWindowMinutes: Int = 30,
    // F13: Public holiday auto-skip
    val skipOnHolidays: Boolean = false,
    // F2: NFC tag dismiss challenge. An ordered list of tags (NfcTagList);
    // a single id saved before lists existed is a list of one.
    val nfcTagId: String = "",
    // F1: Barcode/QR scan dismiss challenge
    val barcodeValue: String = "",
    // F14: Spotify as alarm ringtone
    val spotifyUri: String = "",
    // F15: Philips Hue sunrise
    val hueEnabled: Boolean = false,
    val huePreWakeMinutes: Int = 30,
    // F16: Photo/location match dismiss challenge
    val photoMatchUri: String = "",
    // v1.2.0: Mission chaining (comma-separated ChallengeType names)
    val challengeChain: String = "",
    // v1.2.0: Progressive snooze (each snooze shortens by 1 min)
    val progressiveSnooze: Boolean = false,
    // v1.2.0: Backup sound escalation (ultra-loud after delay).
    // On by default since v1.15.36: it is the safety net for an alarm that
    // rings silently, and the people who most needed it were the ones who
    // never found the setting. Existing rows keep whatever they were saved
    // with, because Room reads the stored column rather than this default.
    val backupSoundEnabled: Boolean = true,
    val backupSoundDelaySec: Int = 40,
    // v1.2.0: Sunrise screen simulation (color transition)
    val sunriseSimulation: Boolean = false,
    val sunriseMinutes: Int = 15,
    // v1.2.0: Date-specific alarm (ISO date, empty = use repeatDays)
    val specificDate: String = "",
    // v1.2.0: Alarm profile tag
    val profileName: String = "",
    // v1.2.0: Early dismiss (minutes before alarm can be cancelled, 0=disabled)
    val earlyDismissMinutes: Int = 0,
    // v1.2.0: Guardian Angel (emergency contact if not dismissed)
    val guardianEnabled: Boolean = false,
    val guardianPhone: String = "",
    val guardianDelaySec: Int = 300,
    // v1.2.0: Location-based auto-dismiss
    val locationDismissEnabled: Boolean = false,
    val locationDismissLat: Double = 0.0,
    val locationDismissLng: Double = 0.0,
    val locationDismissRadius: Int = 100,
    // v1.2.0: Wi-Fi network dismiss challenge
    val wifiDismissSsid: String = "",
    // v1.2.0: Internet radio stream URL as alarm sound
    val internetRadioUrl: String = "",
    // v1.2.0: Flashlight strobe during alarm
    val flashlightStrobe: Boolean = false,
    // v1.2.0: Morning routine checklist (newline-separated items)
    val morningRoutine: String = "",
    // v1.4.0: Hardware-button action during firing ("NONE" / "SNOOZE" / "DISMISS").
    // Volume keys honour the user's choice; NONE leaves volume at system default.
    val hardwareButtonAction: String = "NONE",
    // v1.4.0: Auto-dismiss when the chosen ringtone / track finishes naturally
    // (skips the default infinite loop). Ignored for internet radio.
    val dismissAtRingtoneEnd: Boolean = false,
    // v1.10.3: Require a deliberate hold gesture before the firing screen can
    // dismiss. This protects users who accidentally swipe a ready alarm away.
    val holdToDismissEnabled: Boolean = false,
    // v1.4.0: Random pick from comma-separated ringtone URIs.
    // When set, supersedes [ringtoneUri] on each fire.
    val ringtonePool: String = "",
    // v1.5.0: Sunrise/sunset-relative firing — when non-zero, the alarm's
    // clock time is overridden by solar anchor + offset (minutes, can be
    // negative). Uses last known location. 0 = use [hour]/[minute] directly.
    val solarOffsetMinutes: Int = 0,
    // v1.5.0: Solar anchor — "SUNRISE" or "SUNSET"
    val solarAnchor: String = "SUNRISE",
    // v1.12.0 (roadmap N7): Delay before vibration starts, in seconds.
    // Pairs with the existing [gradualVolumeSeconds] audio fade-in to let
    // users build a "gentle wake" preset that ramps audio first and only
    // adds haptic intensity after a configurable window. 0 = vibrate as
    // soon as the alarm fires (preserves prior behaviour).
    val vibrationDelaySeconds: Int = 0,
    val weatherEarlyMinutes: Int = 0,
    val requiredSquats: Int = 10,
    // v1.15.1: Per-alarm dismiss action — fires a webhook, Hue scene, or
    // broadcast on successful dismiss. Inspired by AlarmKit (iOS 26).
    // "NONE" / "WEBHOOK" / "HUE_SCENE" / "BROADCAST"
    val dismissActionType: String = "NONE",
    // Payload for the dismiss action: URL for webhook, scene name for Hue,
    // or package/ACTION for broadcast. Empty when dismissActionType is NONE.
    val dismissActionPayload: String = "",
    // v1.15.12: Optional per-alarm firing-screen image. Disabled by default
    // and ignored unless a persisted image URI is present.
    val firingBackgroundImageEnabled: Boolean = false,
    val firingBackgroundImageUri: String = "",
    // Blur is applied only on Android 12+ where RenderEffect is available.
    val firingBackgroundBlurEnabled: Boolean = true,
    // v1.15.13: User-defined alarm list order. 0 means "not assigned yet".
    val sortOrder: Int = 0,
    // v1.15.27: Optional rotating shift pattern. When set, the alarm fires
    // only on D/N/W days in the selected preset, or on the days on of a custom
    // cycle ("CYCLE:1-2"). Empty = regular schedule.
    val shiftPattern: String = "",
    // ISO local date that marks day 0 of [shiftPattern].
    val shiftPatternStartDate: String = "",
    // LOCAL follows the device wall clock. FIXED keeps the alarm's wall clock
    // anchored to [fixedTimezoneId] while the user travels.
    val timezonePolicy: String = TIMEZONE_POLICY_LOCAL,
    val fixedTimezoneId: String = "",
    // Skip any day a calendar event title contains this text. Empty = off.
    val skipCalendarTag: String = "",
    // How many times the whole mission chain runs before dismiss unlocks.
    val challengeRepeatCount: Int = 1,
    // Off removes snoozing entirely. Kept apart from maxSnoozeCount, whose
    // 0 already means unlimited.
    val snoozeEnabled: Boolean = true,
    // Repeats on this day of the month: 1..31, or MONTHLY_LAST_DAY for the
    // month's last day. 0 = off. A day past a short month's end rings on that
    // month's last day. Takes the place of repeatDays and the shift pattern.
    val monthlyDay: Int = 0,
    // Days ahead of each monthly ring to post a silent notice and a floating
    // heads-up, at the alarm's own time of day. 0 = off.
    val monthlyNoticeDays: Int = 0,
    val monthlyHeadsUpDays: Int = 0,
    // After a dismiss the barcode step cleared, open the saved barcode value.
    // Only kept while that value is an http or https address.
    val barcodeOpenLink: Boolean = false,
    // #80: how big the memory, Simon Says and emoji memory challenges are.
    // The defaults are the sizes they always had. simonSequenceLength 0 keeps
    // the old random 4 to 6.
    val memoryGridSize: Int = 3,
    val memoryPatternLength: Int = 4,
    val simonSequenceLength: Int = 0,
    val emojiPairs: Int = 8,
    // "Pause until a date": held back until this instant (the start of the
    // day picked), then rings at its first occurrence from then on. 0 = not
    // paused. A pause that has run out stays here and holds nothing.
    val pausedUntilMillis: Long = 0L,
    // Delete this one-time alarm automatically once dismissed. Ignored for
    // recurring alarms; preserved on snooze, auto-silence, or skip.
    val autoDeleteAfterDismiss: Boolean = false,
    // Alternating-week cadence (1 = every week, 2..4 = every Nth week anchored
    // to repeatWeekAnchorDate). Only active when repeatDays is non-empty.
    val repeatWeekInterval: Int = 1,
    val repeatWeekAnchorDate: String = "",
    // Nth-weekday-of-month recurrence: ordinal 1..4 or MONTHLY_ORDINAL_LAST (5),
    // paired with ISO DayOfWeek.value (1..7). 0 = off. Mutually exclusive with
    // monthlyDay, repeatDays, and shiftPattern.
    val monthlyWeekdayOrdinal: Int = 0,
    val monthlyWeekday: Int = 0,
    // "No snoozing after": minute of the day (0..1439) no snooze may end
    // past. [NO_SNOOZE_CUTOFF] = off.
    val snoozeCutoffMinute: Int = NO_SNOOZE_CUTOFF,
    // Vibrate and flash first, and start the sound this many seconds later.
    // 0 = sound at once.
    val soundDelaySeconds: Int = 0,
    // How long the wake check waits for an answer, and how many times it asks.
    val wakeConfirmAnswerSeconds: Int = DEFAULT_WAKE_CONFIRM_ANSWER_SECONDS,
    val wakeConfirmRounds: Int = DEFAULT_WAKE_CONFIRM_ROUNDS,
    // "I can't get to it" on barcode, NFC, photo and Wi-Fi challenges swaps
    // in typed sentences. New alarms offer it. Alarms saved before it existed
    // keep it off, so none gets easier by itself.
    val placeChallengeExitEnabled: Boolean = true,
    // Say the alarm's name out loud while it rings.
    val speakLabelWhileRinging: Boolean = false,
    // Pick one of the saved barcodes, tags or photos at ring time.
    val randomSavedTarget: Boolean = false,
    // "Change only the next ring": the local date and time it moves to, and
    // the local date of the ring it stands in for. Both empty = no change.
    val oneOffRingAt: String = "",
    val oneOffReplacesDate: String = "",
    // "Don't ring at a saved place": skips one ring when the phone is surely there.
    val skipPlaceEnabled: Boolean = false,
    val skipPlaceLat: Double = 0.0,
    val skipPlaceLng: Double = 0.0,
    val skipPlaceRadius: Int = SkipPlacePolicy.DEFAULT_RADIUS_METERS
) {
    /** True when nothing that decides which days and times it rings differs. */
    fun ringsOnTheSameScheduleAs(other: Alarm): Boolean =
        sanitized().scheduleKey() == other.sanitized().scheduleKey()

    private fun scheduleKey(): List<Any> = listOf(
        hour, minute, repeatDays, specificDate, monthlyDay, monthlyWeekdayOrdinal, monthlyWeekday,
        repeatWeekInterval, repeatWeekAnchorDate, shiftPattern, shiftPatternStartDate,
        solarOffsetMinutes, solarAnchor, timezonePolicy, fixedTimezoneId
    )

    /** The same alarm with no "change only the next ring" on it. */
    fun withoutOneOffRing(): Alarm = copy(oneOffRingAt = "", oneOffReplacesDate = "")

    /** The same alarm ringing once at [at] in place of its normal time on [replaces]. */
    fun withOneOffRing(at: LocalDateTime, replaces: LocalDate): Alarm =
        copy(oneOffRingAt = at.toString(), oneOffReplacesDate = replaces.toString())

    /** Its own pause still holds at [now]. */
    fun isPausedAt(now: Long = System.currentTimeMillis()): Boolean = pausedUntilMillis > now

    companion object {
        const val TIMEZONE_POLICY_LOCAL = "LOCAL"
        const val TIMEZONE_POLICY_FIXED = "FIXED"
        /** [monthlyDay] value for "the last day of every month". */
        const val MONTHLY_LAST_DAY = 32
        /** [monthlyWeekdayOrdinal] value for "the last <weekday> of every month". */
        const val MONTHLY_ORDINAL_LAST = 5
        const val MIN_WEEK_INTERVAL = 1
        const val MAX_WEEK_INTERVAL = 4
        const val MAX_MONTHLY_REMINDER_DAYS = 14
        const val MIN_MEMORY_GRID = 3
        const val MAX_MEMORY_GRID = 5
        const val MIN_MEMORY_PATTERN = 3
        const val MAX_MEMORY_PATTERN = 10
        const val MIN_SIMON_LENGTH = 3
        const val MAX_SIMON_LENGTH = 12
        const val MIN_EMOJI_PAIRS = 4
        const val MAX_EMOJI_PAIRS = 10
        const val MAX_SMART_ALARM_WINDOW_MINUTES = 60
        const val MAX_CALENDAR_TAG_CHARS = 64
        const val MAX_CHALLENGE_REPEAT_COUNT = 10
        /** [snoozeCutoffMinute] value for "snooze at any time". */
        const val NO_SNOOZE_CUTOFF = -1
        const val MAX_SOUND_DELAY_SECONDS = 24 * 60
        const val DEFAULT_WAKE_CONFIRM_ANSWER_SECONDS = 60
        const val MIN_WAKE_CONFIRM_ANSWER_SECONDS = 30
        const val MAX_WAKE_CONFIRM_ANSWER_SECONDS = 300
        const val DEFAULT_WAKE_CONFIRM_ROUNDS = 3
        const val MAX_WAKE_CONFIRM_ROUNDS = 10
        private const val MAX_LABEL_CHARS = 120
        private const val MAX_GROUP_CHARS = 40
        private const val MAX_PHONE_CHARS = 40
        private const val MAX_BARCODE_CHARS = 512
        private const val MAX_URI_CHARS = 2_048
        private const val MAX_WIFI_SSID_CHARS = 64
        private const val MAX_ROUTINE_ITEMS = 12
        private const val MAX_ROUTINE_ITEM_CHARS = 80
        private const val MAX_RINGTONE_POOL_ITEMS = 20

        // Must stay in lockstep with ChallengeType (see ChallengeGenerator.kt).
        // Adding a new ChallengeType without listing it here causes sanitized()
        // to silently rewrite it back to "NONE" on every backup/share/DataStore
        // round-trip — that bug shipped between v1.6.0 (when RPS / EmojiMemory
        // / TypingSpeed / Wordle landed) and v1.12 (when this guard was fixed).
        // A ChallengeType round-trip property test guards against regression.
        private val VALID_CHALLENGE_TYPES = setOf(
            "NONE",
            "MATH_EASY",
            "MATH_MEDIUM",
            "MATH_HARD",
            "SHAKE",
            "SEQUENCE",
            "MEMORY_PATTERN",
            "TYPING",
            "VOICE_PHRASE",
            "HANDWRITING",
            "WALK_STEPS",
            "NFC_SCAN",
            "BARCODE_SCAN",
            "PHOTO_MATCH",
            "SQUAT",
            "WIFI_CONNECT",
            "MAZE",
            "COUNT_SHEEP",
            "SIMON_SAYS",
            "DATE_BACKWARDS",
            "STROOP",
            "ROCK_PAPER_SCISSORS",
            "EMOJI_MEMORY",
            "TYPING_SPEED",
            "WORDLE",
            "PVT",
            "SPOT_DIFFERENCE",
            "CHESS_MATE",
            "RSVP_READING",
            "PUSH_UP",
            "PLANK_HOLD"
        )
        private val VALID_VIBRATION_PATTERNS = setOf(
            "default",
            "gentle",
            "heartbeat",
            "escalating",
            "sos"
        )
    }

    val time: LocalTime get() = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    val usesFixedTimezone: Boolean
        get() = timezonePolicy == TIMEZONE_POLICY_FIXED && fixedTimezoneId.isNotBlank()

    /** Resolve the schedule's wall-clock zone, falling back safely for corrupt imports. */
    fun schedulingZone(deviceZone: ZoneId): ZoneId {
        if (!usesFixedTimezone) return deviceZone
        return runCatching { ZoneId.of(fixedTimezoneId) }.getOrDefault(deviceZone)
    }

    val hasMonthlyWeekdayRule: Boolean
        get() = monthlyWeekdayOrdinal in 1..MONTHLY_ORDINAL_LAST && monthlyWeekday in 1..7

    val isMonthlySchedule: Boolean
        get() = monthlyDay > 0 || hasMonthlyWeekdayRule

    val hasValidShiftPattern: Boolean
        get() = ShiftPattern.fromKey(shiftPattern) != null &&
            runCatching { LocalDate.parse(shiftPatternStartDate) }.isSuccess

    val hasWeekInterval: Boolean
        get() = !isMonthlySchedule &&
            !hasValidShiftPattern &&
            repeatDays.isNotEmpty() &&
            repeatWeekInterval in 2..MAX_WEEK_INTERVAL &&
            runCatching { LocalDate.parse(repeatWeekAnchorDate) }.isSuccess

    val isRecurringSchedule: Boolean
        get() = isMonthlySchedule || repeatDays.isNotEmpty() || hasValidShiftPattern

    /**
     * Preset name for [repeatDays] alone (ignoring monthly / multi-week overlays)
     * so both the editor and the alarm list can render "Every 2w · Weekdays"
     * consistently.
     */
    @get:StringRes
    val repeatDaysLabelRes: Int? get() = when {
        repeatDays.isEmpty() -> R.string.alarm_repeat_once
        repeatDays.size == 7 -> R.string.alarm_repeat_every_day
        repeatDays == setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY) -> R.string.alarm_repeat_weekdays
        repeatDays == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> R.string.alarm_repeat_weekend
        else -> null
    }

    /**
     * The resource naming this schedule, or null when it is an arbitrary set of
     * days and there is nothing to name. Callers fall back to [repeatDayNames].
     *
     * An id rather than a sentence because this is a Room entity: it is read
     * from a ViewModel, a Compose screen and a support bundle, and only two of
     * those have a Context. The alarm card used to show "Once" and "Weekdays"
     * in English on every phone because of it.
     */
    @get:StringRes
    val repeatLabelRes: Int? get() = when {
        // Monthly and multi-week cadences need dynamic formatting by the caller.
        isMonthlySchedule || hasWeekInterval -> null
        else -> repeatDaysLabelRes
    }

    /** "Mon, Wed, Fri" in the reader's language, for a schedule with no name. */
    fun repeatDayNames(locale: Locale = Locale.getDefault()): String =
        repeatDays.sortedBy { it.value }
            .joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }

    /**
     * A stable, machine-readable form for the support bundle. Deliberately not
     * the display label: a supporter reading a diagnostics dump should see the
     * same token whatever language the phone was set to.
     */
    val repeatWireLabel: String get() = when {
        hasMonthlyWeekdayRule -> {
            val ord = if (monthlyWeekdayOrdinal >= MONTHLY_ORDINAL_LAST) "LAST" else monthlyWeekdayOrdinal.toString()
            val dow = DayOfWeek.of(monthlyWeekday).name.take(3)
            "MONTHLY_${ord}_$dow"
        }
        monthlyDay >= MONTHLY_LAST_DAY -> "MONTHLY_LAST"
        monthlyDay > 0 -> "MONTHLY_$monthlyDay"
        repeatDays.isEmpty() && hasValidShiftPattern -> ShiftPattern.normalizedKey(shiftPattern)
        repeatDays.isEmpty() -> "ONCE"
        hasWeekInterval -> "EVERY_${repeatWeekInterval}W_" +
            repeatDays.sortedBy { it.value }.joinToString(",") { it.name.take(3) }
        repeatDays.size == 7 -> "DAILY"
        else -> repeatDays.sortedBy { it.value }.joinToString(",") { it.name.take(3) }
    }

    /**
     * Defensive normalisation for anything that bypasses the UI layer:
     * backup restore, future migrations, corrupted persistence, or tests that
     * construct alarms manually. Keeps the persisted shape predictable and
     * prevents obviously-invalid values from crashing scheduling.
     */
    fun sanitized(): Alarm {
        val normalizedPool = ringtonePool.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.take(MAX_URI_CHARS) }
            .distinct()
            .take(MAX_RINGTONE_POOL_ITEMS)
            .joinToString(",")
        val normalizedSpecificDate = specificDate.trim().takeIf {
            it.isNotBlank() && runCatching { LocalDate.parse(it) }.isSuccess
        }.orEmpty()
        val normalizedChallengeType = challengeType
            .trim()
            .uppercase(Locale.US)
            .takeIf { it in VALID_CHALLENGE_TYPES }
            ?: "NONE"
        val normalizedChallengeChain = challengeChain.split(",")
            .map { it.trim().uppercase(Locale.US) }
            .filter { it in VALID_CHALLENGE_TYPES && it != "NONE" }
            .distinct()
            .joinToString(",")
        val normalizedVibrationPattern = vibrationPattern
            .trim()
            .lowercase(Locale.US)
            .takeIf { it in VALID_VIBRATION_PATTERNS }
            ?: "default"
        // A pasted share link opens Spotify without playing far more often than
        // the spotify: scheme does, so canonicalise here rather than at fire
        // time. An unrecognisable value is dropped: a Spotify field that cannot
        // be opened is worse than an empty one, because the alarm would wait
        // out the delegation timeout before falling back to a tone.
        val normalizedSpotifyUri = (SpotifyUriNormalizer.normalize(spotifyUri) ?: "")
            .take(MAX_URI_CHARS)
        val normalizedFiringBackgroundImageUri = firingBackgroundImageUri.trim().take(MAX_URI_CHARS)
        val hasValidMonthlyWeekday = monthlyWeekdayOrdinal in 1..MONTHLY_ORDINAL_LAST &&
            monthlyWeekday in 1..7
        val normalizedMonthlyWeekdayOrdinal = if (hasValidMonthlyWeekday) monthlyWeekdayOrdinal else 0
        val normalizedMonthlyWeekday = if (hasValidMonthlyWeekday) monthlyWeekday else 0
        val normalizedMonthlyDay = when {
            hasValidMonthlyWeekday -> 0
            monthlyDay <= 0 -> 0
            monthlyDay > 31 -> MONTHLY_LAST_DAY
            else -> monthlyDay
        }
        val isMonthly = normalizedMonthlyDay > 0 || hasValidMonthlyWeekday
        // Monthly replaces the weekday chips and the shift pattern rather than
        // stacking with them, so only one schedule ever decides the next ring.
        val normalizedShiftPatternKey = if (isMonthly) "" else ShiftPattern.normalizedKey(shiftPattern)
        val normalizedShiftPatternStartDate = shiftPatternStartDate.trim().takeIf {
            normalizedShiftPatternKey.isNotBlank() &&
                it.isNotBlank() &&
                runCatching { LocalDate.parse(it) }.isSuccess
        }.orEmpty()
        val normalizedShiftPattern = normalizedShiftPatternKey.takeIf {
            normalizedShiftPatternStartDate.isNotBlank()
        }.orEmpty()
        val rawWeekInterval = repeatWeekInterval.coerceIn(MIN_WEEK_INTERVAL, MAX_WEEK_INTERVAL)
        val normalizedWeekAnchor = repeatWeekAnchorDate.trim().takeIf {
            !isMonthly &&
                normalizedShiftPattern.isBlank() &&
                repeatDays.isNotEmpty() &&
                rawWeekInterval > 1 &&
                it.isNotBlank() &&
                runCatching { LocalDate.parse(it) }.isSuccess
        }.orEmpty()
        val normalizedWeekInterval = if (normalizedWeekAnchor.isNotBlank()) rawWeekInterval else 1
        val normalizedFixedTimezoneId = fixedTimezoneId.trim().takeIf {
            it.isNotBlank() && runCatching { ZoneId.of(it) }.isSuccess
        }.orEmpty()
        val normalizedTimezonePolicy = if (
            timezonePolicy.equals(TIMEZONE_POLICY_FIXED, ignoreCase = true) &&
            normalizedFixedTimezoneId.isNotBlank()
        ) TIMEZONE_POLICY_FIXED else TIMEZONE_POLICY_LOCAL
        // A one-off time only means something together with the ring it replaces.
        val hasOneOffRing = runCatching {
            LocalDateTime.parse(oneOffRingAt.trim())
            LocalDate.parse(oneOffReplacesDate.trim())
        }.isSuccess

        return copy(
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            label = label.trim().take(MAX_LABEL_CHARS),
            ringtoneUri = ringtoneUri.trim().take(MAX_URI_CHARS),
            vibrationIntensity = vibrationIntensity.coerceIn(0, 2),
            volume = volume.coerceIn(0, 100),
            gradualVolumeSeconds = gradualVolumeSeconds.coerceIn(0, 300),
            repeatDays = if (isMonthly) emptySet() else repeatDays,
            snoozeDurationMinutes = snoozeDurationMinutes.coerceIn(1, SnoozeLength.MAX_MINUTES),
            maxSnoozeCount = maxSnoozeCount.coerceIn(0, 20),
            challengeType = normalizedChallengeType,
            group = group.trim().take(MAX_GROUP_CHARS),
            vibrationPattern = normalizedVibrationPattern,
            walkStepsRequired = walkStepsRequired.coerceIn(1, 10_000),
            wakeConfirmDelayMinutes = wakeConfirmDelayMinutes.coerceIn(1, 180),
            smartAlarmWindowMinutes = smartAlarmWindowMinutes.coerceIn(0, MAX_SMART_ALARM_WINDOW_MINUTES),
            // An ordered tag list; a single id from before lists is a list of one.
            nfcTagId = NfcTagList.canonical(nfcTagId),
            barcodeValue = barcodeValue.trim().take(MAX_BARCODE_CHARS),
            spotifyUri = normalizedSpotifyUri,
            huePreWakeMinutes = huePreWakeMinutes.coerceIn(0, 180),
            photoMatchUri = photoMatchUri.trim().take(MAX_URI_CHARS),
            challengeChain = normalizedChallengeChain,
            backupSoundDelaySec = backupSoundDelaySec.coerceIn(5, 900),
            sunriseMinutes = sunriseMinutes.coerceIn(0, 120),
            specificDate = normalizedSpecificDate,
            profileName = profileName.trim().take(MAX_GROUP_CHARS),
            earlyDismissMinutes = earlyDismissMinutes.coerceIn(0, 180),
            guardianPhone = guardianPhone.trim().take(MAX_PHONE_CHARS),
            guardianDelaySec = guardianDelaySec.coerceIn(30, 3600),
            locationDismissRadius = locationDismissRadius.coerceIn(25, 5_000),
            wifiDismissSsid = wifiDismissSsid.trim().take(MAX_WIFI_SSID_CHARS),
            internetRadioUrl = internetRadioUrl.trim().take(MAX_URI_CHARS),
            morningRoutine = morningRoutine.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { it.take(MAX_ROUTINE_ITEM_CHARS) }
                .take(MAX_ROUTINE_ITEMS)
                .joinToString("\n"),
            hardwareButtonAction = when (hardwareButtonAction.uppercase(Locale.US)) {
                "SNOOZE", "DISMISS" -> hardwareButtonAction.uppercase(Locale.US)
                else -> "NONE"
            },
            ringtonePool = normalizedPool,
            solarOffsetMinutes = solarOffsetMinutes.coerceIn(-720, 720),
            solarAnchor = if (solarAnchor.equals("SUNSET", ignoreCase = true)) "SUNSET" else "SUNRISE",
            // v1.12.0 (roadmap N7): 0..600 s (10 min hard cap matches the
            // ceiling on gradualVolumeSeconds so the two can pair cleanly).
            vibrationDelaySeconds = vibrationDelaySeconds.coerceIn(0, 600),
            weatherEarlyMinutes = weatherEarlyMinutes.coerceIn(0, 60),
            requiredSquats = requiredSquats.coerceIn(1, 100),
            dismissActionType = when (dismissActionType.uppercase(Locale.US)) {
                "WEBHOOK", "HUE_SCENE", "BROADCAST" -> dismissActionType.uppercase(Locale.US)
                else -> "NONE"
            },
            dismissActionPayload = dismissActionPayload.trim().take(MAX_URI_CHARS),
            firingBackgroundImageEnabled = firingBackgroundImageEnabled &&
                normalizedFiringBackgroundImageUri.isNotBlank(),
            firingBackgroundImageUri = normalizedFiringBackgroundImageUri,
            sortOrder = sortOrder.coerceIn(0, Int.MAX_VALUE),
            shiftPattern = normalizedShiftPattern,
            shiftPatternStartDate = normalizedShiftPatternStartDate,
            timezonePolicy = normalizedTimezonePolicy,
            fixedTimezoneId = if (normalizedTimezonePolicy == TIMEZONE_POLICY_FIXED) {
                normalizedFixedTimezoneId
            } else {
                ""
            },
            skipCalendarTag = skipCalendarTag.trim().take(MAX_CALENDAR_TAG_CHARS),
            challengeRepeatCount = challengeRepeatCount.coerceIn(1, MAX_CHALLENGE_REPEAT_COUNT),
            monthlyDay = normalizedMonthlyDay,
            monthlyNoticeDays = if (isMonthly) monthlyNoticeDays.coerceIn(0, MAX_MONTHLY_REMINDER_DAYS) else 0,
            monthlyHeadsUpDays = if (isMonthly) monthlyHeadsUpDays.coerceIn(0, MAX_MONTHLY_REMINDER_DAYS) else 0,
            barcodeOpenLink = barcodeOpenLink && BarcodeLinkPolicy.openableUrl(barcodeValue) != null,
            memoryGridSize = memoryGridSize.coerceIn(MIN_MEMORY_GRID, MAX_MEMORY_GRID),
            // Every tile in the pattern is a different one, so it can't outgrow the grid.
            memoryPatternLength = memoryPatternLength.coerceIn(
                MIN_MEMORY_PATTERN,
                minOf(MAX_MEMORY_PATTERN, memoryGridSize.coerceIn(MIN_MEMORY_GRID, MAX_MEMORY_GRID).let { it * it })
            ),
            simonSequenceLength = if (simonSequenceLength == 0) {
                0
            } else {
                simonSequenceLength.coerceIn(MIN_SIMON_LENGTH, MAX_SIMON_LENGTH)
            },
            emojiPairs = emojiPairs.coerceIn(MIN_EMOJI_PAIRS, MAX_EMOJI_PAIRS),
            pausedUntilMillis = pausedUntilMillis.coerceAtLeast(0L),
            repeatWeekInterval = normalizedWeekInterval,
            repeatWeekAnchorDate = normalizedWeekAnchor,
            monthlyWeekdayOrdinal = normalizedMonthlyWeekdayOrdinal,
            monthlyWeekday = normalizedMonthlyWeekday,
            snoozeCutoffMinute = snoozeCutoffMinute.takeIf { it in 0..1439 } ?: NO_SNOOZE_CUTOFF,
            soundDelaySeconds = soundDelaySeconds.coerceIn(0, MAX_SOUND_DELAY_SECONDS),
            wakeConfirmAnswerSeconds = wakeConfirmAnswerSeconds.coerceIn(
                MIN_WAKE_CONFIRM_ANSWER_SECONDS,
                MAX_WAKE_CONFIRM_ANSWER_SECONDS
            ),
            wakeConfirmRounds = wakeConfirmRounds.coerceIn(1, MAX_WAKE_CONFIRM_ROUNDS),
            oneOffRingAt = if (hasOneOffRing) oneOffRingAt.trim() else "",
            oneOffReplacesDate = if (hasOneOffRing) oneOffReplacesDate.trim() else "",
            skipPlaceRadius = SkipPlacePolicy.coerceRadius(skipPlaceRadius)
        )
    }
}
