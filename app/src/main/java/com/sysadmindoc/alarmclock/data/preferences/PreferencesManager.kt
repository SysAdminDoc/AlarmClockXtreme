package com.sysadmindoc.alarmclock.data.preferences

import android.content.Context
import android.graphics.Color
import android.text.format.DateFormat
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sysadmindoc.alarmclock.domain.ChronotypeEstimator
import com.sysadmindoc.alarmclock.domain.JetLagDirection
import com.sysadmindoc.alarmclock.domain.LongPressThreshold
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.domain.VacationDates
import com.sysadmindoc.alarmclock.service.AutomationApps
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import java.io.IOException
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "alarm_settings")

const val DEFAULT_NEWS_FEED_URL = "https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en"

data class AppSettings(
    val is24HourFormat: Boolean = false,
    val defaultSnoozeDuration: Int = 10,
    // One-tap snooze lengths shown under Snooze on the ringing screen,
    // stored as "5,15,30,60" (SnoozeLength.encodeFiringChoices). Empty
    // means the user turned them all off.
    val firingSnoozeChoices: String = SnoozeLength.encodeFiringChoices(SnoozeLength.DEFAULT_FIRING_CHOICES),
    val defaultGradualVolume: Int = 60,
    // The setup new alarms start from (NewAlarmTemplate JSON), or blank for
    // the plain defaults above.
    val newAlarmTemplate: String = "",
    // Tags, codes, networks and photos saved for any alarm to pick
    // (SavedReferences JSON).
    val savedChallengeReferences: String = "",
    val usePhoneSpeakers: Boolean = false,
    // Alarm-clock scheduling normally shows the next alarm in the status bar.
    // Users who prefer a quieter status bar can opt into the exact-idle path.
    val showAlarmClockIcon: Boolean = true,
    val hideAlarmLabelsOnPublicSurfaces: Boolean = false,
    // 0 keeps the next-alarm notification up all the time; otherwise it only
    // appears this many minutes before the alarm.
    val nextAlarmNotificationLeadMinutes: Int = 0,
    // How long before the alarm the next-alarm notification becomes a live
    // countdown on Android 16 and newer. 0 keeps it a plain notification (#83).
    val liveCountdownMinutes: Int = DEFAULT_LIVE_COUNTDOWN_MINUTES,
    // Vacation mode
    val vacationModeEnabled: Boolean = false,
    val vacationStartMillis: Long = 0,
    val vacationEndMillis: Long = 0,
    // Dashboard
    val showWeatherOnDashboard: Boolean = true,
    val showCalendarOnDashboard: Boolean = true,
    val postDismissSummaryEnabled: Boolean = false,
    val lastKnownLatitude: Double = 0.0,
    val lastKnownLongitude: Double = 0.0,
    // Auto-silence
    val autoSilenceMinutes: Int = 10, // 0 = never, 5/10/15/30
    val autoSnoozeOnTimeout: Boolean = false,
    // Low-battery overnight failsafe warning before scheduled alarms
    val lowBatteryFailsafeEnabled: Boolean = false,
    val lowBatteryFailsafeThresholdPercent: Int = 15,
    val lowBatteryFailsafeWindowHours: Int = 8,
    // Temperature unit
    val temperatureUnit: String = "fahrenheit", // "fahrenheit" or "celsius"
    // Manual location for weather
    val locationName: String = "", // e.g. "Dallas, Texas, United States"
    val useManualLocation: Boolean = false,
    // Bedtime
    val bedtimeEnabled: Boolean = false,
    val bedtimeHour: Int = 23,
    val bedtimeMinute: Int = 0,
    val sleepGoalHours: Int = 8,
    val sleepGoalMinutes: Int = 0,
    val bedtimeReminderMinutes: Int = 30,
    val chronotypeAnswers: String = "",
    val jetLagTargetWakeMinutes: Int = 8 * 60,
    val jetLagAdjustmentDays: Int = 4,
    val jetLagDirection: String = JetLagDirection.AUTO.storageKey,
    // v1.10.5: Own an app-created alarms-only DND rule for the sleep window.
    val bedtimeDndEnabled: Boolean = false,
    // On-call mode is device-local: it temporarily changes this device's DND
    // filter and must not silently migrate that policy to another device.
    val onCallModeEnabled: Boolean = false,
    // v1.15.0: "Stay up late tonight" — delay tonight's bedtime reminder
    // by N hours. Stored as an epoch-millis deadline; once System.currentTimeMillis()
    // exceeds this value the field is treated as expired and the next reminder
    // fires at the normal time. 0 = no override active.
    val bedtimeStayUpLateUntilMillis: Long = 0,
    // F2: Flip-to-snooze (global toggle)
    val flipToSnoozeEnabled: Boolean = false,
    // F11: Webhook integrations
    val webhookEnabled: Boolean = false,
    val webhookUrl: String = "",
    val webhookIncludeLabel: Boolean = true,
    val webhookSigningSecret: String = "",
    val webhookLastDeliveryStatus: String = "",
    val webhookLastDeliveryAtMillis: Long = 0,
    // Rolling newline-delimited delivery log (newest first), capped for the UI.
    val webhookDeliveryLog: String = "",
    // Local Home Assistant REST API action target (bearer token stays Keystore-encrypted and backup-exempt).
    val homeAssistantEnabled: Boolean = false,
    val homeAssistantBaseUrl: String = "",
    val homeAssistantAccessToken: String = "",
    val homeAssistantRingService: String = "",
    val homeAssistantSnoozeService: String = "",
    val homeAssistantDismissService: String = "",
    /** What came of the last call, as [com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantLastCall] writes it. */
    val homeAssistantLastCall: String = "",
    // Automation apps, like Tasker, that get a broadcast for every alarm event.
    val alarmEventPackages: String = "",
    // F13: Public holiday auto-skip
    val holidayAutoSkipEnabled: Boolean = false,
    val holidayCountryCode: String = "",  // ISO 3166-1 alpha-2 (e.g. "US", "GB")
    val holidayRegionCode: String = "",  // ISO 3166-2 without the country (e.g. "CA", "ENG")
    // F15: Philips Hue
    val hueBridgeIp: String = "",
    val hueApiKey: String = "",
    val hueLightIds: String = "",         // Comma-separated Hue light IDs
    val hueBridgeCertFingerprint: String = "",  // SHA-256 hex of bridge TLS cert (TOFU)
    // IKEA DIRIGERA hub, driven by the same per-alarm sunrise switch as Hue
    val dirigeraHubIp: String = "",
    val dirigeraAccessToken: String = "",       // Issued by the hub at pairing; never backed up
    val dirigeraLightIds: String = "",          // Comma-separated DIRIGERA device IDs
    val dirigeraCertFingerprint: String = "",   // SHA-256 hex of hub TLS cert (TOFU)
    // v1.2.0: Accent color (hex)
    val accentColor: String = "#5B9EF4",
    // v1.2.0: Adaptive challenge difficulty
    val adaptiveDifficultyEnabled: Boolean = false,
    // v1.2.0: Calendar auto-alarm
    val calendarAutoAlarmEnabled: Boolean = false,
    val calendarAutoAlarmMinutesBefore: Int = 60,
    val calendarCommuteAwareEnabled: Boolean = false,
    val calendarCommuteBaselineMinutes: Int = 0,
    val calendarCommuteWeatherExtraMinutes: Int = 15,
    val googleRoutesApiKey: String = "",
    // v1.2.0: Guardian defaults
    // v1.2.0: Custom typing phrases (newline-separated, appended to built-in)
    val customTypingPhrases: String = "",
    // Typing and voice challenges draw only from customTypingPhrases (when there are any).
    val customPhrasesOnly: Boolean = false,
    // v1.2.0: Night clock mode
    // v1.2.0: Motivational quotes on alarm screen
    val showMotivationalQuotes: Boolean = true,
    // v1.4.0: Use Android 12+ Material You dynamic color palette (overrides accent)
    val dynamicColorEnabled: Boolean = false,
    // v1.10.9: M3 Expressive shape rhythm and accent semantics. Default-on
    // since Compose BOM 2026.06+ ships stable M3 1.4.x without opt-in.
    val expressiveModeEnabled: Boolean = true,
    // Device-local accessibility companion to Android's Remove animations setting.
    val reduceMotionAndFlashing: Boolean = false,
    // v1.4.0: Proximity-sensor "cover phone to snooze" (global toggle, pairs with flip-to-snooze)
    val coverToSnoozeEnabled: Boolean = false,
    // Ignore taps on the ringing screen while the proximity sensor is covered (pocket, bedding).
    val pocketGuardEnabled: Boolean = false,
    // v1.4.0: Pre-sleep bedtime checklist (newline-separated items; shown on Bedtime tab)
    val bedtimeChecklist: String = "",
    // v1.4.0: Sleep-sound auto-fade timer in minutes (0 = disabled)
    val sleepSoundTimerMinutes: Int = 0,
    // v1.4.0: Fade-out duration of the sleep-sound timer in seconds
    val sleepSoundFadeSeconds: Int = 60,
    // v1.4.0/v1.15.20: Repeat missed alarms — re-fire on unlock or unplug after a recent miss
    val repeatMissedAlarms: Boolean = true,
    // v1.4.0: Nap mode default duration (minutes) surfaced from the dashboard FAB
    val napDefaultMinutes: Int = 20,
    // v1.7.1: Bottom-nav visibility — Alarms and Settings always show; the
    // other three tabs can be hidden by users who don't use them.
    val showDashboardTab: Boolean = true,
    val showTimerTab: Boolean = true,
    val showWorldClockTab: Boolean = true,
    // v1.8.0: Show News tab (RSS feed reader, Google News default).
    val showNewsTab: Boolean = true,
    // v1.8.0: Show the Windy radar embed at the bottom of the Weather tab.
    val showRadarEmbed: Boolean = true,
    // v1.8.0: News feed source URL. Defaults to Google News top stories,
    // but power users can paste any RSS/Atom URL — Rome handles all three
    // major feed flavors.
    val newsFeedUrl: String = DEFAULT_NEWS_FEED_URL,
    // v1.11.6 (roadmap N6): "Pause all alarms" single-tap suspend. Distinct
    // from vacation mode — vacation requires a start+end date and only
    // touches repeating alarms; this hard-suspends every alarm (one-shots
    // included) until [pauseUntilMillis]. 0 = not paused. Once `pauseUntilMillis`
    // is in the past, the value is treated as expired and alarms resume on the
    // next reschedule pass.
    val pauseUntilMillis: Long = 0,
    // v1.13.1 (roadmap N12 + N13): user opt-in for Health Connect sleep
    // session reads. Defaults false because Health Connect requires its
    // own per-data-type permission grant (handled in a future release;
    // the first-pass UI surfaces the toggle + a status row but does not
    // yet pull data — see HealthConnectGateway). The Play Console health
    // permissions policy refresh required to actually ship the data path
    // is tracked alongside (roadmap N13).
    val healthConnectEnabled: Boolean = false,
    val cancellationLockMinutes: Int = 0,
    val holdToDismissMillis: Int = LongPressThreshold.DEFAULT_MILLIS,
    val firingControlMode: String = "hybrid",
    val challengeBypassEnabled: Boolean = false,
    val challengeBypassDelaySeconds: Int = 30,
    val challengeAudioDuckingEnabled: Boolean = false,
    val challengeAudioDuckPercent: Int = 35,
    // #78: seconds without a tap before a quieted alarm rings at full volume
    // again until the next tap. 0 keeps it quiet for the whole challenge.
    val challengeAudioIdleResumeSeconds: Int = 0,
    // v1.14.19: YouTube engine provenance (Play flavor only; F-Droid ignores).
    val ytEngineBundledVersion: String = "",
    val ytEngineActiveVersion: String = "",
    val ytEngineLastUpdateMs: Long = 0,
    val ytEngineLastUpdateStatus: String = "",
    val ytEngineLastUpdateSource: String = "",
    val ytEngineLastFailureReason: String = "",
    /** Opt-in daily check of GitHub Releases. Off by default: the app makes no call until asked. */
    val updateCheckEnabled: Boolean = false,
    /** The last release tag a notice was posted for, so each release notifies once. */
    val updateCheckLastNotifiedTag: String = "",
    /** When GitHub last answered, and the latest release it named, for the row in Settings. */
    val updateCheckLastMillis: Long = 0L,
    val updateCheckLatestTag: String = "",
    /**
     * Opt-in: while an alarm rings, a turned-down alarm stream goes back to
     * the level the alarm should be at right now (#67). Off by default.
     */
    val alarmVolumeLockEnabled: Boolean = false,
    /** A finished timer says its name once a minute while it rings. */
    val speakTimerNames: Boolean = false,
    /** Off hides the persistent next-alarm notification and drops its lead wakeup. */
    val nextAlarmNotificationEnabled: Boolean = true,
    /** Keeps bedtime at the next alarm minus the sleep goal, re-derived whenever alarms change. */
    val bedtimeFromNextAlarm: Boolean = false,
    // Where the sunrise ends on each hub's lamps: the top level (1-100) and
    // the white it warms up to, in kelvin. The defaults are what the sunrise
    // always did: Hue stays at its 2000 K warm white, DIRIGERA cools to 4000 K.
    val hueSunriseMaxLevel: Int = SUNRISE_MAX_LEVEL,
    val hueSunriseEndKelvin: Int = SUNRISE_WARM_KELVIN,
    val dirigeraSunriseMaxLevel: Int = SUNRISE_MAX_LEVEL,
    val dirigeraSunriseEndKelvin: Int = SUNRISE_NEUTRAL_KELVIN
)

/** The next-alarm live countdown starts two hours out unless Settings says otherwise (#83). */
const val DEFAULT_LIVE_COUNTDOWN_MINUTES = 120
const val SUNRISE_MAX_LEVEL = 100
const val SUNRISE_WARM_KELVIN = 2000
const val SUNRISE_NEUTRAL_KELVIN = 4000
private const val SUNRISE_COOLEST_KELVIN = 6500

private const val LEGACY_VIOLET_ACCENT = "#7C5CFF"
private const val VIOLET_ACCENT = "#8F73FF"

/** Challenge ducking limits, shared by Settings, the ringing screen and the alarm service. */
object ChallengeAudioDuckLimits {
    /** 0 mutes the alarm while a challenge is being worked on (#78). */
    const val MIN_PERCENT = 0
    const val MAX_PERCENT = 80
    const val MAX_IDLE_RESUME_SECONDS = 120
}

private fun AppSettings.sanitized(): AppSettings {
    val vacation = VacationDates.repair(vacationStartMillis, vacationEndMillis)
    val normalizedVacationStart = vacation.startMillis.coerceAtLeast(0)
    val normalizedVacationEnd = vacation.endMillis.coerceAtLeast(0)
    val vacationWindowValid =
        normalizedVacationStart > 0 && normalizedVacationEnd > normalizedVacationStart
    val normalizedAccent = accentColor.trim()
        // The violet preset was brightened so it clears WCAG AA as label text
        // on a card. Remap the old value or a user who picked violet sees no
        // swatch selected and keeps the unreadable shade.
        .let { if (it.equals(LEGACY_VIOLET_ACCENT, ignoreCase = true)) VIOLET_ACCENT else it }
        .takeIf {
            it.startsWith("#") && runCatching { Color.parseColor(it) }.isSuccess
        } ?: "#5B9EF4"
    val normalizedTemperatureUnit =
        if (temperatureUnit.equals("celsius", ignoreCase = true)) "celsius" else "fahrenheit"
    val normalizedHolidayCountryCode = holidayCountryCode
        .trim()
        .uppercase(Locale.US)
        .filter(Char::isLetter)
        .take(2)
    val normalizedHolidayRegionCode = holidayRegionCode
        .trim()
        .substringAfterLast('-')
        .uppercase(Locale.US)
        .filter(Char::isLetterOrDigit)
        .take(3)
    val normalizedCustomTypingPhrases = customTypingPhrases
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    val normalizedBedtimeChecklist = bedtimeChecklist
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    val normalizedLocationName = locationName.trim().take(120)
    val normalizedGoogleRoutesApiKey = googleRoutesApiKey.trim().take(200)
    val normalizedWebhookStatus = webhookLastDeliveryStatus.trim().take(160)
    // Cap the rolling log so a runaway retry loop can't grow DataStore unbounded.
    val normalizedWebhookLog = webhookDeliveryLog.lineSequence().take(20).joinToString("\n").take(2_000)

    val normalizedPauseUntil = pauseUntilMillis.coerceAtLeast(0)
    return copy(
        defaultSnoozeDuration = defaultSnoozeDuration.coerceIn(1, SnoozeLength.MAX_MINUTES),
        firingSnoozeChoices = SnoozeLength.encodeFiringChoices(
            SnoozeLength.decodeFiringChoices(firingSnoozeChoices)
        ),
        defaultGradualVolume = defaultGradualVolume.coerceIn(0, 300),
        vacationModeEnabled = vacationModeEnabled && vacationWindowValid,
        vacationStartMillis = normalizedVacationStart,
        vacationEndMillis = normalizedVacationEnd,
        lastKnownLatitude = lastKnownLatitude.coerceIn(-90.0, 90.0),
        lastKnownLongitude = lastKnownLongitude.coerceIn(-180.0, 180.0),
        autoSilenceMinutes = autoSilenceMinutes.coerceIn(0, 240),
        lowBatteryFailsafeThresholdPercent = lowBatteryFailsafeThresholdPercent.coerceIn(5, 50),
        lowBatteryFailsafeWindowHours = lowBatteryFailsafeWindowHours.coerceIn(1, 24),
        nextAlarmNotificationLeadMinutes = nextAlarmNotificationLeadMinutes.coerceIn(0, 1_440),
        liveCountdownMinutes = liveCountdownMinutes.coerceIn(0, 1_440),
        temperatureUnit = normalizedTemperatureUnit,
        locationName = normalizedLocationName,
        useManualLocation = useManualLocation && normalizedLocationName.isNotBlank(),
        bedtimeHour = bedtimeHour.coerceIn(0, 23),
        bedtimeMinute = bedtimeMinute.coerceIn(0, 59),
        sleepGoalHours = sleepGoalHours.coerceIn(1, 16),
        sleepGoalMinutes = sleepGoalMinutes.coerceIn(0, 59),
        bedtimeReminderMinutes = bedtimeReminderMinutes.coerceIn(0, 180),
        chronotypeAnswers = ChronotypeEstimator.sanitizeAnswers(chronotypeAnswers),
        jetLagTargetWakeMinutes = jetLagTargetWakeMinutes.coerceIn(0, 1_439),
        jetLagAdjustmentDays = jetLagAdjustmentDays.coerceIn(1, 14),
        jetLagDirection = JetLagDirection.fromKey(jetLagDirection).storageKey,
        webhookUrl = webhookUrl.trim(),
        webhookSigningSecret = webhookSigningSecret.trim().take(256),
        webhookLastDeliveryStatus = normalizedWebhookStatus,
        webhookLastDeliveryAtMillis = webhookLastDeliveryAtMillis.coerceAtLeast(0),
        homeAssistantBaseUrl = homeAssistantBaseUrl.trim().trimEnd('/'),
        homeAssistantAccessToken = homeAssistantAccessToken.trim().take(512),
        homeAssistantRingService = homeAssistantRingService.trim().lowercase(Locale.US).take(256),
        homeAssistantSnoozeService = homeAssistantSnoozeService.trim().lowercase(Locale.US).take(256),
        homeAssistantDismissService = homeAssistantDismissService.trim().lowercase(Locale.US).take(256),
        homeAssistantLastCall = homeAssistantLastCall.trim().take(320),
        alarmEventPackages = alarmEventPackages.trim().take(AutomationApps.MAX_CHARS),
        webhookDeliveryLog = normalizedWebhookLog,
        holidayCountryCode = normalizedHolidayCountryCode,
        holidayRegionCode = normalizedHolidayRegionCode,
        hueBridgeIp = hueBridgeIp.trim(),
        hueApiKey = hueApiKey.trim(),
        hueLightIds = hueLightIds.trim(),
        hueBridgeCertFingerprint = hueBridgeCertFingerprint.trim(),
        dirigeraHubIp = dirigeraHubIp.trim(),
        dirigeraAccessToken = dirigeraAccessToken.trim(),
        dirigeraLightIds = dirigeraLightIds.trim(),
        dirigeraCertFingerprint = dirigeraCertFingerprint.trim(),
        accentColor = normalizedAccent,
        calendarAutoAlarmMinutesBefore = calendarAutoAlarmMinutesBefore.coerceIn(0, 720),
        calendarCommuteBaselineMinutes = calendarCommuteBaselineMinutes.coerceIn(0, 240),
        calendarCommuteWeatherExtraMinutes = calendarCommuteWeatherExtraMinutes.coerceIn(0, 120),
        googleRoutesApiKey = normalizedGoogleRoutesApiKey,
        customTypingPhrases = normalizedCustomTypingPhrases,
        bedtimeChecklist = normalizedBedtimeChecklist,
        sleepSoundTimerMinutes = sleepSoundTimerMinutes.coerceIn(0, 240),
        sleepSoundFadeSeconds = sleepSoundFadeSeconds.coerceIn(5, 600),
        napDefaultMinutes = napDefaultMinutes.coerceIn(1, 180),
        pauseUntilMillis = normalizedPauseUntil,
        cancellationLockMinutes = cancellationLockMinutes.coerceIn(0, 120),
        holdToDismissMillis = LongPressThreshold.coerceMillis(holdToDismissMillis),
        firingControlMode = firingControlMode.takeIf {
            it in setOf("hybrid", "buttons", "swipe")
        } ?: "hybrid",
        challengeBypassDelaySeconds = challengeBypassDelaySeconds.coerceIn(10, 120),
        challengeAudioDuckPercent = challengeAudioDuckPercent.coerceIn(
            ChallengeAudioDuckLimits.MIN_PERCENT,
            ChallengeAudioDuckLimits.MAX_PERCENT
        ),
        challengeAudioIdleResumeSeconds = challengeAudioIdleResumeSeconds.coerceIn(
            0,
            ChallengeAudioDuckLimits.MAX_IDLE_RESUME_SECONDS
        ),
        ytEngineLastFailureReason = ytEngineLastFailureReason.take(200),
        hueSunriseMaxLevel = hueSunriseMaxLevel.coerceIn(1, SUNRISE_MAX_LEVEL),
        hueSunriseEndKelvin = hueSunriseEndKelvin.coerceIn(SUNRISE_WARM_KELVIN, SUNRISE_COOLEST_KELVIN),
        dirigeraSunriseMaxLevel = dirigeraSunriseMaxLevel.coerceIn(1, SUNRISE_MAX_LEVEL),
        dirigeraSunriseEndKelvin = dirigeraSunriseEndKelvin.coerceIn(SUNRISE_WARM_KELVIN, SUNRISE_COOLEST_KELVIN)
    )
}

/**
 * v1.11.6 (roadmap N6): true if the user has currently paused all alarms via
 * the "Pause for N days" Settings action. Stale pauses (the timestamp is in
 * the past) are treated as expired so resume happens lazily on the next
 * schedule pass without needing a scheduled wake-up to clear the flag.
 */
fun AppSettings.isPaused(now: Long = System.currentTimeMillis()): Boolean =
    pauseUntilMillis > now

enum class EncryptedSecretKind {
    WEBHOOK_SIGNING_SECRET,
    HUE_API_KEY,
    DIRIGERA_ACCESS_TOKEN,
    GOOGLE_ROUTES_API_KEY,
    HOME_ASSISTANT_TOKEN
}

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // v1.5.1: Lock-free latest-settings snapshot kept in sync by [settings]'s
    // collectors. Callers that can't suspend (scheduler math from a `combine`
    // block, sensor callbacks, receivers that need a quick peek) read this
    // instead of blocking DataStore. Initialised with defaults so the first
    // read before DataStore has emitted is still safe.
    @Volatile
    private var cachedSettings: AppSettings = AppSettings(is24HourFormat = DateFormat.is24HourFormat(context))
    @Volatile
    private var hasLoadedSettings = false

    private object Keys {
        val IS_24_HOUR = booleanPreferencesKey("is_24_hour")
        val DEFAULT_SNOOZE = intPreferencesKey("default_snooze")
        val FIRING_SNOOZE_CHOICES = stringPreferencesKey("firing_snooze_choices")
        val DEFAULT_GRADUAL_VOLUME = intPreferencesKey("default_gradual_volume")
        val NEW_ALARM_TEMPLATE = stringPreferencesKey("new_alarm_template")
        val SAVED_CHALLENGE_REFERENCES = stringPreferencesKey("saved_challenge_references")
        val USE_PHONE_SPEAKERS = booleanPreferencesKey("use_phone_speakers")
        val SHOW_ALARM_CLOCK_ICON = booleanPreferencesKey("show_alarm_clock_icon")
        val HIDE_ALARM_LABELS_PUBLIC = booleanPreferencesKey("hide_alarm_labels_public")
        val NEXT_ALARM_NOTIFICATION_LEAD = intPreferencesKey("next_alarm_notification_lead_minutes")
        val LIVE_COUNTDOWN_MINUTES = intPreferencesKey("live_countdown_minutes")
        val VACATION_ENABLED = booleanPreferencesKey("vacation_enabled")
        val VACATION_START = longPreferencesKey("vacation_start")
        val VACATION_END = longPreferencesKey("vacation_end")
        /** The zone the two instants above were saved in, so the days can follow the phone. */
        val VACATION_ZONE = stringPreferencesKey("vacation_zone")
        val SHOW_WEATHER = booleanPreferencesKey("show_weather")
        val SHOW_CALENDAR = booleanPreferencesKey("show_calendar")
        val POST_DISMISS_SUMMARY = booleanPreferencesKey("post_dismiss_summary")
        val LAST_LATITUDE = doublePreferencesKey("last_latitude")
        val LAST_LONGITUDE = doublePreferencesKey("last_longitude")
        val AUTO_SILENCE = intPreferencesKey("auto_silence_minutes")
        val TEMPERATURE_UNIT = stringPreferencesKey("temperature_unit")
        val LOCATION_NAME = stringPreferencesKey("location_name")
        val USE_MANUAL_LOCATION = booleanPreferencesKey("use_manual_location")
        val BEDTIME_ENABLED = booleanPreferencesKey("bedtime_enabled")
        val BEDTIME_HOUR = intPreferencesKey("bedtime_hour")
        val BEDTIME_MINUTE = intPreferencesKey("bedtime_minute")
        val SLEEP_GOAL_HOURS = intPreferencesKey("sleep_goal_hours")
        val SLEEP_GOAL_MINUTES = intPreferencesKey("sleep_goal_minutes")
        val BEDTIME_REMINDER_MINUTES = intPreferencesKey("bedtime_reminder_minutes")
        val CHRONOTYPE_ANSWERS = stringPreferencesKey("chronotype_answers")
        val JET_LAG_TARGET_WAKE_MINUTES = intPreferencesKey("jet_lag_target_wake_minutes")
        val JET_LAG_ADJUSTMENT_DAYS = intPreferencesKey("jet_lag_adjustment_days")
        val JET_LAG_DIRECTION = stringPreferencesKey("jet_lag_direction")
        val BEDTIME_DND_ENABLED = booleanPreferencesKey("bedtime_dnd_enabled")
        val ON_CALL_MODE_ENABLED = booleanPreferencesKey("on_call_mode_enabled")
        val FLIP_TO_SNOOZE = booleanPreferencesKey("flip_to_snooze")
        val WEBHOOK_ENABLED = booleanPreferencesKey("webhook_enabled")
        val WEBHOOK_URL = stringPreferencesKey("webhook_url")
        val WEBHOOK_INCLUDE_LABEL = booleanPreferencesKey("webhook_include_label")
        val WEBHOOK_SIGNING_SECRET = stringPreferencesKey("webhook_signing_secret")
        val WEBHOOK_LAST_DELIVERY_STATUS = stringPreferencesKey("webhook_last_delivery_status")
        val WEBHOOK_LAST_DELIVERY_AT = longPreferencesKey("webhook_last_delivery_at")
        val WEBHOOK_DELIVERY_LOG = stringPreferencesKey("webhook_delivery_log")
        val HOME_ASSISTANT_ENABLED = booleanPreferencesKey("home_assistant_enabled")
        val HOME_ASSISTANT_BASE_URL = stringPreferencesKey("home_assistant_base_url")
        val HOME_ASSISTANT_ACCESS_TOKEN = stringPreferencesKey("home_assistant_access_token")
        val HOME_ASSISTANT_RING_SERVICE = stringPreferencesKey("home_assistant_ring_service")
        val HOME_ASSISTANT_SNOOZE_SERVICE = stringPreferencesKey("home_assistant_snooze_service")
        val HOME_ASSISTANT_DISMISS_SERVICE = stringPreferencesKey("home_assistant_dismiss_service")
        val HOME_ASSISTANT_LAST_CALL = stringPreferencesKey("home_assistant_last_call")
        val ALARM_EVENT_PACKAGES = stringPreferencesKey("alarm_event_packages")
        val HOLIDAY_AUTO_SKIP = booleanPreferencesKey("holiday_auto_skip")
        val HOLIDAY_COUNTRY_CODE = stringPreferencesKey("holiday_country_code")
        val HOLIDAY_REGION_CODE = stringPreferencesKey("holiday_region_code")
        val HUE_BRIDGE_IP = stringPreferencesKey("hue_bridge_ip")
        val HUE_API_KEY = stringPreferencesKey("hue_api_key")
        val HUE_LIGHT_IDS = stringPreferencesKey("hue_light_ids")
        val HUE_BRIDGE_CERT_FINGERPRINT = stringPreferencesKey("hue_bridge_cert_fingerprint")
        val DIRIGERA_HUB_IP = stringPreferencesKey("dirigera_hub_ip")
        val DIRIGERA_ACCESS_TOKEN = stringPreferencesKey("dirigera_access_token")
        val DIRIGERA_LIGHT_IDS = stringPreferencesKey("dirigera_light_ids")
        val DIRIGERA_CERT_FINGERPRINT = stringPreferencesKey("dirigera_cert_fingerprint")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val ADAPTIVE_DIFFICULTY = booleanPreferencesKey("adaptive_difficulty")
        val CALENDAR_AUTO_ALARM = booleanPreferencesKey("calendar_auto_alarm")
        val CALENDAR_AUTO_ALARM_MINUTES = intPreferencesKey("calendar_auto_alarm_minutes")
        val CALENDAR_COMMUTE_AWARE = booleanPreferencesKey("calendar_commute_aware")
        val CALENDAR_COMMUTE_BASELINE_MINUTES = intPreferencesKey("calendar_commute_baseline_minutes")
        val CALENDAR_COMMUTE_WEATHER_EXTRA_MINUTES = intPreferencesKey("calendar_commute_weather_extra_minutes")
        val GOOGLE_ROUTES_API_KEY = stringPreferencesKey("google_routes_api_key")
        val CUSTOM_TYPING_PHRASES = stringPreferencesKey("custom_typing_phrases")
        val CUSTOM_PHRASES_ONLY = booleanPreferencesKey("custom_phrases_only")
        val SHOW_MOTIVATIONAL_QUOTES = booleanPreferencesKey("show_motivational_quotes")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val EXPRESSIVE_MODE = booleanPreferencesKey("expressive_mode")
        val REDUCE_MOTION_AND_FLASHING = booleanPreferencesKey("reduce_motion_and_flashing")
        val COVER_TO_SNOOZE = booleanPreferencesKey("cover_to_snooze")
        val POCKET_GUARD = booleanPreferencesKey("pocket_guard")
        val BEDTIME_CHECKLIST = stringPreferencesKey("bedtime_checklist")
        val SLEEP_SOUND_TIMER = intPreferencesKey("sleep_sound_timer_minutes")
        val SLEEP_SOUND_FADE = intPreferencesKey("sleep_sound_fade_seconds")
        val REPEAT_MISSED_ALARMS = booleanPreferencesKey("repeat_missed_alarms")
        val AUTO_SNOOZE_ON_TIMEOUT = booleanPreferencesKey("auto_snooze_on_timeout")
        val LOW_BATTERY_FAILSAFE_ENABLED = booleanPreferencesKey("low_battery_failsafe_enabled")
        val LOW_BATTERY_FAILSAFE_THRESHOLD = intPreferencesKey("low_battery_failsafe_threshold_percent")
        val LOW_BATTERY_FAILSAFE_WINDOW_HOURS = intPreferencesKey("low_battery_failsafe_window_hours")
        val NAP_DEFAULT_MINUTES = intPreferencesKey("nap_default_minutes")
        val SHOW_DASHBOARD_TAB = booleanPreferencesKey("show_dashboard_tab")
        val SHOW_TIMER_TAB = booleanPreferencesKey("show_timer_tab")
        val SHOW_WORLD_CLOCK_TAB = booleanPreferencesKey("show_world_clock_tab")
        val SHOW_NEWS_TAB = booleanPreferencesKey("show_news_tab")
        val SHOW_RADAR_EMBED = booleanPreferencesKey("show_radar_embed")
        val NEWS_FEED_URL = stringPreferencesKey("news_feed_url")
        val PAUSE_UNTIL = longPreferencesKey("pause_until_millis")
        val BEDTIME_STAY_UP_LATE_UNTIL = longPreferencesKey("bedtime_stay_up_late_until_millis")
        val HEALTH_CONNECT_ENABLED = booleanPreferencesKey("health_connect_enabled")
        val CANCELLATION_LOCK_MINUTES = intPreferencesKey("cancellation_lock_minutes")
        val HOLD_TO_DISMISS_MILLIS = intPreferencesKey("hold_to_dismiss_millis")
        val FIRING_CONTROL_MODE = stringPreferencesKey("firing_control_mode")
        val CHALLENGE_BYPASS_ENABLED = booleanPreferencesKey("challenge_bypass_enabled")
        val CHALLENGE_BYPASS_DELAY = intPreferencesKey("challenge_bypass_delay_seconds")
        val CHALLENGE_AUDIO_DUCKING_ENABLED = booleanPreferencesKey("challenge_audio_ducking_enabled")
        val CHALLENGE_AUDIO_DUCK_PERCENT = intPreferencesKey("challenge_audio_duck_percent")
        val CHALLENGE_AUDIO_IDLE_RESUME_SECONDS = intPreferencesKey("challenge_audio_idle_resume_seconds")
        val YT_ENGINE_BUNDLED_VERSION = stringPreferencesKey("yt_engine_bundled_version")
        val YT_ENGINE_ACTIVE_VERSION = stringPreferencesKey("yt_engine_active_version")
        val YT_ENGINE_LAST_UPDATE_MS = longPreferencesKey("yt_engine_last_update_ms")
        val YT_ENGINE_LAST_UPDATE_STATUS = stringPreferencesKey("yt_engine_last_update_status")
        val YT_ENGINE_LAST_UPDATE_SOURCE = stringPreferencesKey("yt_engine_last_update_source")
        val YT_ENGINE_LAST_FAILURE_REASON = stringPreferencesKey("yt_engine_last_failure_reason")
        val UPDATE_CHECK_ENABLED = booleanPreferencesKey("update_check_enabled")
        val UPDATE_CHECK_LAST_NOTIFIED_TAG = stringPreferencesKey("update_check_last_notified_tag")
        val UPDATE_CHECK_LAST_MILLIS = longPreferencesKey("update_check_last_millis")
        val UPDATE_CHECK_LATEST_TAG = stringPreferencesKey("update_check_latest_tag")
        val ALARM_VOLUME_LOCK_ENABLED = booleanPreferencesKey("alarm_volume_lock_enabled")
        val SPEAK_TIMER_NAMES = booleanPreferencesKey("speak_timer_names")
        val NEXT_ALARM_NOTIFICATION_ENABLED = booleanPreferencesKey("next_alarm_notification_enabled")
        val BEDTIME_FROM_NEXT_ALARM = booleanPreferencesKey("bedtime_from_next_alarm")
        val HUE_SUNRISE_MAX_LEVEL = intPreferencesKey("hue_sunrise_max_level")
        val HUE_SUNRISE_END_KELVIN = intPreferencesKey("hue_sunrise_end_kelvin")
        val DIRIGERA_SUNRISE_MAX_LEVEL = intPreferencesKey("dirigera_sunrise_max_level")
        val DIRIGERA_SUNRISE_END_KELVIN = intPreferencesKey("dirigera_sunrise_end_kelvin")
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { e ->
            if (e is IOException) {
                // v1.9.1: DataStore reports IOException on both transient I/O
                // failures and on a corrupted preferences file (which it
                // recovers from by emitting empty preferences). Either way the
                // user sees their settings reset to defaults, including
                // sensitive ones like webhookUrl/hueApiKey/newsFeedUrl. Log so
                // we have a breadcrumb instead of a silent factory-reset.
                Log.w(
                    "PreferencesManager",
                    "DataStore read failed; emitting defaults this collection",
                    e
                )
                emit(emptyPreferences())
            } else throw e
        }
        .map { it.toSettings().sanitized() }
        .onEach {
            cachedSettings = it
            hasLoadedSettings = true
        }

    /**
     * Integration secrets currently stored as `enc:v1:...` ciphertexts that
     * fail Keystore decryption on this device (e.g. after a phone transfer).
     */
    val undecryptableSecrets: Flow<Set<EncryptedSecretKind>> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs -> prefs.findUndecryptableSecrets() }
        .distinctUntilChanged()

    /** Clears only the stored ciphertexts that cannot be decrypted on this device. */
    suspend fun clearUndecryptableSecrets() {
        context.dataStore.edit { prefs ->
            val bad = prefs.findUndecryptableSecrets()
            if (EncryptedSecretKind.WEBHOOK_SIGNING_SECRET in bad) prefs[Keys.WEBHOOK_SIGNING_SECRET] = ""
            if (EncryptedSecretKind.HUE_API_KEY in bad) prefs[Keys.HUE_API_KEY] = ""
            if (EncryptedSecretKind.DIRIGERA_ACCESS_TOKEN in bad) prefs[Keys.DIRIGERA_ACCESS_TOKEN] = ""
            if (EncryptedSecretKind.GOOGLE_ROUTES_API_KEY in bad) prefs[Keys.GOOGLE_ROUTES_API_KEY] = ""
            if (EncryptedSecretKind.HOME_ASSISTANT_TOKEN in bad) prefs[Keys.HOME_ASSISTANT_ACCESS_TOKEN] = ""
        }
    }

    /**
     * Explicitly clears a stored integration secret, even when its existing
     * ciphertext cannot be decrypted on this device.
     */
    suspend fun clearSecret(kind: EncryptedSecretKind) {
        context.dataStore.edit { prefs ->
            when (kind) {
                EncryptedSecretKind.WEBHOOK_SIGNING_SECRET -> prefs[Keys.WEBHOOK_SIGNING_SECRET] = ""
                EncryptedSecretKind.HUE_API_KEY -> prefs[Keys.HUE_API_KEY] = ""
                EncryptedSecretKind.DIRIGERA_ACCESS_TOKEN -> prefs[Keys.DIRIGERA_ACCESS_TOKEN] = ""
                EncryptedSecretKind.GOOGLE_ROUTES_API_KEY -> prefs[Keys.GOOGLE_ROUTES_API_KEY] = ""
                EncryptedSecretKind.HOME_ASSISTANT_TOKEN -> prefs[Keys.HOME_ASSISTANT_ACCESS_TOKEN] = ""
            }
        }
    }

    private fun Preferences.findUndecryptableSecrets(): Set<EncryptedSecretKind> = buildSet {
        if (PreferenceSecretCipher.isUndecryptable(this@findUndecryptableSecrets[Keys.WEBHOOK_SIGNING_SECRET].orEmpty())) {
            add(EncryptedSecretKind.WEBHOOK_SIGNING_SECRET)
        }
        if (PreferenceSecretCipher.isUndecryptable(this@findUndecryptableSecrets[Keys.HUE_API_KEY].orEmpty())) {
            add(EncryptedSecretKind.HUE_API_KEY)
        }
        if (PreferenceSecretCipher.isUndecryptable(this@findUndecryptableSecrets[Keys.DIRIGERA_ACCESS_TOKEN].orEmpty())) {
            add(EncryptedSecretKind.DIRIGERA_ACCESS_TOKEN)
        }
        if (PreferenceSecretCipher.isUndecryptable(this@findUndecryptableSecrets[Keys.GOOGLE_ROUTES_API_KEY].orEmpty())) {
            add(EncryptedSecretKind.GOOGLE_ROUTES_API_KEY)
        }
        if (PreferenceSecretCipher.isUndecryptable(this@findUndecryptableSecrets[Keys.HOME_ASSISTANT_ACCESS_TOKEN].orEmpty())) {
            add(EncryptedSecretKind.HOME_ASSISTANT_TOKEN)
        }
    }

    suspend fun getCurrentSettings(): AppSettings = settings.first()

    /**
     * v1.5.1: Non-suspend snapshot for callers that cannot afford a DataStore
     * round-trip (e.g., [NextAlarmCalculator.solarTimeFor] invoked from a
     * ViewModel `combine { }` running on Dispatchers.Main). Writes refresh this
     * snapshot inside the same edit block so immediate reschedules see the new
     * settings without waiting for the next DataStore flow emission.
     */
    fun getCachedSettings(): AppSettings = cachedSettings

    /** Privacy-sensitive public surfaces fail closed during cold process start,
     *  before DataStore has emitted the user's persisted preference. */
    fun shouldHideLabelsOnPublicSurfaces(): Boolean {
        return !hasLoadedSettings || cachedSettings.hideAlarmLabelsOnPublicSurfaces
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val old = prefs.toSettings().sanitized()
            val new = transform(old).sanitized()
            cachedSettings = new
            hasLoadedSettings = true
            prefs.applySettings(new, before = old)
        }
    }

    /** Decode a Preferences snapshot into an AppSettings using the same defaults
     *  applied by the data class. Centralised so [settings] and [update] can't
     *  drift from each other (a previous source of bugs where new fields would
     *  reset to default during update because only [settings] knew about them). */
    private fun Preferences.toSettings(): AppSettings = AppSettings(
        // Nothing saved yet: the app starts out on the phone's own clock.
        is24HourFormat = this[Keys.IS_24_HOUR] ?: DateFormat.is24HourFormat(context),
        defaultSnoozeDuration = this[Keys.DEFAULT_SNOOZE] ?: 10,
        firingSnoozeChoices = this[Keys.FIRING_SNOOZE_CHOICES]
            ?: SnoozeLength.encodeFiringChoices(SnoozeLength.DEFAULT_FIRING_CHOICES),
        defaultGradualVolume = this[Keys.DEFAULT_GRADUAL_VOLUME] ?: 60,
        newAlarmTemplate = this[Keys.NEW_ALARM_TEMPLATE] ?: "",
        savedChallengeReferences = this[Keys.SAVED_CHALLENGE_REFERENCES] ?: "",
        usePhoneSpeakers = this[Keys.USE_PHONE_SPEAKERS] ?: false,
        showAlarmClockIcon = this[Keys.SHOW_ALARM_CLOCK_ICON] ?: true,
        hideAlarmLabelsOnPublicSurfaces = this[Keys.HIDE_ALARM_LABELS_PUBLIC] ?: false,
        nextAlarmNotificationLeadMinutes = this[Keys.NEXT_ALARM_NOTIFICATION_LEAD] ?: 0,
        liveCountdownMinutes = this[Keys.LIVE_COUNTDOWN_MINUTES]
            ?: DEFAULT_LIVE_COUNTDOWN_MINUTES,
        vacationModeEnabled = this[Keys.VACATION_ENABLED] ?: false,
        vacationStartMillis = vacationHere().startMillis,
        vacationEndMillis = vacationHere().endMillis,
        showWeatherOnDashboard = this[Keys.SHOW_WEATHER] ?: true,
        showCalendarOnDashboard = this[Keys.SHOW_CALENDAR] ?: true,
        postDismissSummaryEnabled = this[Keys.POST_DISMISS_SUMMARY] ?: false,
        lastKnownLatitude = this[Keys.LAST_LATITUDE] ?: 0.0,
        lastKnownLongitude = this[Keys.LAST_LONGITUDE] ?: 0.0,
        autoSilenceMinutes = this[Keys.AUTO_SILENCE] ?: 10,
        autoSnoozeOnTimeout = this[Keys.AUTO_SNOOZE_ON_TIMEOUT] ?: false,
        lowBatteryFailsafeEnabled = this[Keys.LOW_BATTERY_FAILSAFE_ENABLED] ?: false,
        lowBatteryFailsafeThresholdPercent = this[Keys.LOW_BATTERY_FAILSAFE_THRESHOLD] ?: 15,
        lowBatteryFailsafeWindowHours = this[Keys.LOW_BATTERY_FAILSAFE_WINDOW_HOURS] ?: 8,
        temperatureUnit = this[Keys.TEMPERATURE_UNIT] ?: "fahrenheit",
        locationName = this[Keys.LOCATION_NAME] ?: "",
        useManualLocation = this[Keys.USE_MANUAL_LOCATION] ?: false,
        bedtimeEnabled = this[Keys.BEDTIME_ENABLED] ?: false,
        bedtimeHour = this[Keys.BEDTIME_HOUR] ?: 23,
        bedtimeMinute = this[Keys.BEDTIME_MINUTE] ?: 0,
        sleepGoalHours = this[Keys.SLEEP_GOAL_HOURS] ?: 8,
        sleepGoalMinutes = this[Keys.SLEEP_GOAL_MINUTES] ?: 0,
        bedtimeReminderMinutes = this[Keys.BEDTIME_REMINDER_MINUTES] ?: 30,
        chronotypeAnswers = this[Keys.CHRONOTYPE_ANSWERS] ?: "",
        jetLagTargetWakeMinutes = this[Keys.JET_LAG_TARGET_WAKE_MINUTES] ?: 8 * 60,
        jetLagAdjustmentDays = this[Keys.JET_LAG_ADJUSTMENT_DAYS] ?: 4,
        jetLagDirection = this[Keys.JET_LAG_DIRECTION] ?: JetLagDirection.AUTO.storageKey,
        bedtimeDndEnabled = this[Keys.BEDTIME_DND_ENABLED] ?: false,
        onCallModeEnabled = this[Keys.ON_CALL_MODE_ENABLED] ?: false,
        bedtimeStayUpLateUntilMillis = this[Keys.BEDTIME_STAY_UP_LATE_UNTIL] ?: 0L,
        flipToSnoozeEnabled = this[Keys.FLIP_TO_SNOOZE] ?: false,
        webhookEnabled = this[Keys.WEBHOOK_ENABLED] ?: false,
        webhookUrl = this[Keys.WEBHOOK_URL] ?: "",
        webhookIncludeLabel = this[Keys.WEBHOOK_INCLUDE_LABEL] ?: true,
        webhookSigningSecret = PreferenceSecretCipher.decrypt(this[Keys.WEBHOOK_SIGNING_SECRET] ?: ""),
        webhookLastDeliveryStatus = this[Keys.WEBHOOK_LAST_DELIVERY_STATUS] ?: "",
        webhookLastDeliveryAtMillis = this[Keys.WEBHOOK_LAST_DELIVERY_AT] ?: 0L,
        webhookDeliveryLog = this[Keys.WEBHOOK_DELIVERY_LOG] ?: "",
        homeAssistantEnabled = this[Keys.HOME_ASSISTANT_ENABLED] ?: false,
        homeAssistantBaseUrl = this[Keys.HOME_ASSISTANT_BASE_URL] ?: "",
        homeAssistantAccessToken = PreferenceSecretCipher.decrypt(this[Keys.HOME_ASSISTANT_ACCESS_TOKEN] ?: ""),
        homeAssistantRingService = this[Keys.HOME_ASSISTANT_RING_SERVICE] ?: "",
        homeAssistantSnoozeService = this[Keys.HOME_ASSISTANT_SNOOZE_SERVICE] ?: "",
        homeAssistantDismissService = this[Keys.HOME_ASSISTANT_DISMISS_SERVICE] ?: "",
        homeAssistantLastCall = this[Keys.HOME_ASSISTANT_LAST_CALL] ?: "",
        alarmEventPackages = this[Keys.ALARM_EVENT_PACKAGES] ?: "",
        holidayAutoSkipEnabled = this[Keys.HOLIDAY_AUTO_SKIP] ?: false,
        holidayCountryCode = this[Keys.HOLIDAY_COUNTRY_CODE] ?: "",
        holidayRegionCode = this[Keys.HOLIDAY_REGION_CODE] ?: "",
        hueBridgeIp = this[Keys.HUE_BRIDGE_IP] ?: "",
        hueApiKey = PreferenceSecretCipher.decrypt(this[Keys.HUE_API_KEY] ?: ""),
        hueLightIds = this[Keys.HUE_LIGHT_IDS] ?: "",
        hueBridgeCertFingerprint = this[Keys.HUE_BRIDGE_CERT_FINGERPRINT] ?: "",
        dirigeraHubIp = this[Keys.DIRIGERA_HUB_IP] ?: "",
        dirigeraAccessToken = PreferenceSecretCipher.decrypt(this[Keys.DIRIGERA_ACCESS_TOKEN] ?: ""),
        dirigeraLightIds = this[Keys.DIRIGERA_LIGHT_IDS] ?: "",
        dirigeraCertFingerprint = this[Keys.DIRIGERA_CERT_FINGERPRINT] ?: "",
        accentColor = this[Keys.ACCENT_COLOR] ?: "#5B9EF4",
        adaptiveDifficultyEnabled = this[Keys.ADAPTIVE_DIFFICULTY] ?: false,
        calendarAutoAlarmEnabled = this[Keys.CALENDAR_AUTO_ALARM] ?: false,
        calendarAutoAlarmMinutesBefore = this[Keys.CALENDAR_AUTO_ALARM_MINUTES] ?: 60,
        calendarCommuteAwareEnabled = this[Keys.CALENDAR_COMMUTE_AWARE] ?: false,
        calendarCommuteBaselineMinutes = this[Keys.CALENDAR_COMMUTE_BASELINE_MINUTES] ?: 0,
        calendarCommuteWeatherExtraMinutes = this[Keys.CALENDAR_COMMUTE_WEATHER_EXTRA_MINUTES] ?: 15,
        googleRoutesApiKey = PreferenceSecretCipher.decrypt(this[Keys.GOOGLE_ROUTES_API_KEY] ?: ""),
        customTypingPhrases = this[Keys.CUSTOM_TYPING_PHRASES] ?: "",
        customPhrasesOnly = this[Keys.CUSTOM_PHRASES_ONLY] ?: false,
        showMotivationalQuotes = this[Keys.SHOW_MOTIVATIONAL_QUOTES] ?: true,
        dynamicColorEnabled = this[Keys.DYNAMIC_COLOR] ?: false,
        expressiveModeEnabled = this[Keys.EXPRESSIVE_MODE] ?: false,
        reduceMotionAndFlashing = this[Keys.REDUCE_MOTION_AND_FLASHING] ?: false,
        coverToSnoozeEnabled = this[Keys.COVER_TO_SNOOZE] ?: false,
        pocketGuardEnabled = this[Keys.POCKET_GUARD] ?: false,
        bedtimeChecklist = this[Keys.BEDTIME_CHECKLIST] ?: "",
        sleepSoundTimerMinutes = this[Keys.SLEEP_SOUND_TIMER] ?: 0,
        sleepSoundFadeSeconds = this[Keys.SLEEP_SOUND_FADE] ?: 60,
        repeatMissedAlarms = this[Keys.REPEAT_MISSED_ALARMS] ?: true,
        napDefaultMinutes = this[Keys.NAP_DEFAULT_MINUTES] ?: 20,
        showDashboardTab = this[Keys.SHOW_DASHBOARD_TAB] ?: true,
        showTimerTab = this[Keys.SHOW_TIMER_TAB] ?: true,
        showWorldClockTab = this[Keys.SHOW_WORLD_CLOCK_TAB] ?: true,
        showNewsTab = this[Keys.SHOW_NEWS_TAB] ?: true,
        showRadarEmbed = this[Keys.SHOW_RADAR_EMBED] ?: true,
        newsFeedUrl = this[Keys.NEWS_FEED_URL] ?: DEFAULT_NEWS_FEED_URL,
        pauseUntilMillis = this[Keys.PAUSE_UNTIL] ?: 0L,
        healthConnectEnabled = this[Keys.HEALTH_CONNECT_ENABLED] ?: false,
        cancellationLockMinutes = this[Keys.CANCELLATION_LOCK_MINUTES] ?: 0,
        holdToDismissMillis = this[Keys.HOLD_TO_DISMISS_MILLIS] ?: LongPressThreshold.DEFAULT_MILLIS,
        firingControlMode = this[Keys.FIRING_CONTROL_MODE] ?: "hybrid",
        challengeBypassEnabled = this[Keys.CHALLENGE_BYPASS_ENABLED] ?: false,
        challengeBypassDelaySeconds = this[Keys.CHALLENGE_BYPASS_DELAY] ?: 30,
        challengeAudioDuckingEnabled = this[Keys.CHALLENGE_AUDIO_DUCKING_ENABLED] ?: false,
        challengeAudioDuckPercent = this[Keys.CHALLENGE_AUDIO_DUCK_PERCENT] ?: 35,
        challengeAudioIdleResumeSeconds = this[Keys.CHALLENGE_AUDIO_IDLE_RESUME_SECONDS] ?: 0,
        ytEngineBundledVersion = this[Keys.YT_ENGINE_BUNDLED_VERSION] ?: "",
        ytEngineActiveVersion = this[Keys.YT_ENGINE_ACTIVE_VERSION] ?: "",
        ytEngineLastUpdateMs = this[Keys.YT_ENGINE_LAST_UPDATE_MS] ?: 0L,
        ytEngineLastUpdateStatus = this[Keys.YT_ENGINE_LAST_UPDATE_STATUS] ?: "",
        ytEngineLastUpdateSource = this[Keys.YT_ENGINE_LAST_UPDATE_SOURCE] ?: "",
        ytEngineLastFailureReason = this[Keys.YT_ENGINE_LAST_FAILURE_REASON] ?: "",
        updateCheckEnabled = this[Keys.UPDATE_CHECK_ENABLED] ?: false,
        updateCheckLastNotifiedTag = this[Keys.UPDATE_CHECK_LAST_NOTIFIED_TAG] ?: "",
        updateCheckLastMillis = this[Keys.UPDATE_CHECK_LAST_MILLIS] ?: 0L,
        updateCheckLatestTag = this[Keys.UPDATE_CHECK_LATEST_TAG] ?: "",
        alarmVolumeLockEnabled = this[Keys.ALARM_VOLUME_LOCK_ENABLED] ?: false,
        speakTimerNames = this[Keys.SPEAK_TIMER_NAMES] ?: false,
        nextAlarmNotificationEnabled = this[Keys.NEXT_ALARM_NOTIFICATION_ENABLED] ?: true,
        bedtimeFromNextAlarm = this[Keys.BEDTIME_FROM_NEXT_ALARM] ?: false,
        hueSunriseMaxLevel = this[Keys.HUE_SUNRISE_MAX_LEVEL] ?: SUNRISE_MAX_LEVEL,
        hueSunriseEndKelvin = this[Keys.HUE_SUNRISE_END_KELVIN] ?: SUNRISE_WARM_KELVIN,
        dirigeraSunriseMaxLevel = this[Keys.DIRIGERA_SUNRISE_MAX_LEVEL] ?: SUNRISE_MAX_LEVEL,
        dirigeraSunriseEndKelvin = this[Keys.DIRIGERA_SUNRISE_END_KELVIN] ?: SUNRISE_NEUTRAL_KELVIN,
    )

    /** The saved vacation days, in the zone the phone is in now. */
    private fun Preferences.vacationHere(): VacationDates.Window = VacationDates.follow(
        startMillis = this[Keys.VACATION_START] ?: 0,
        endMillis = this[Keys.VACATION_END] ?: 0,
        savedIn = this[Keys.VACATION_ZONE]?.let { id -> runCatching { ZoneId.of(id) }.getOrNull() }
    )

    /** [before] is what this write read back; secrets it didn't change keep their stored bytes. */
    private fun MutablePreferences.applySettings(s: AppSettings, before: AppSettings) {
        this[Keys.IS_24_HOUR] = s.is24HourFormat
        this[Keys.DEFAULT_SNOOZE] = s.defaultSnoozeDuration
        this[Keys.FIRING_SNOOZE_CHOICES] = s.firingSnoozeChoices
        this[Keys.DEFAULT_GRADUAL_VOLUME] = s.defaultGradualVolume
        this[Keys.NEW_ALARM_TEMPLATE] = s.newAlarmTemplate
        this[Keys.SAVED_CHALLENGE_REFERENCES] = s.savedChallengeReferences
        this[Keys.USE_PHONE_SPEAKERS] = s.usePhoneSpeakers
        this[Keys.SHOW_ALARM_CLOCK_ICON] = s.showAlarmClockIcon
        this[Keys.HIDE_ALARM_LABELS_PUBLIC] = s.hideAlarmLabelsOnPublicSurfaces
        this[Keys.NEXT_ALARM_NOTIFICATION_LEAD] = s.nextAlarmNotificationLeadMinutes
        this[Keys.LIVE_COUNTDOWN_MINUTES] = s.liveCountdownMinutes
        this[Keys.VACATION_ENABLED] = s.vacationModeEnabled
        this[Keys.VACATION_START] = s.vacationStartMillis
        this[Keys.VACATION_END] = s.vacationEndMillis
        this[Keys.VACATION_ZONE] = ZoneId.systemDefault().id
        this[Keys.SHOW_WEATHER] = s.showWeatherOnDashboard
        this[Keys.SHOW_CALENDAR] = s.showCalendarOnDashboard
        this[Keys.POST_DISMISS_SUMMARY] = s.postDismissSummaryEnabled
        this[Keys.LAST_LATITUDE] = s.lastKnownLatitude
        this[Keys.LAST_LONGITUDE] = s.lastKnownLongitude
        this[Keys.AUTO_SILENCE] = s.autoSilenceMinutes
        this[Keys.AUTO_SNOOZE_ON_TIMEOUT] = s.autoSnoozeOnTimeout
        this[Keys.LOW_BATTERY_FAILSAFE_ENABLED] = s.lowBatteryFailsafeEnabled
        this[Keys.LOW_BATTERY_FAILSAFE_THRESHOLD] = s.lowBatteryFailsafeThresholdPercent
        this[Keys.LOW_BATTERY_FAILSAFE_WINDOW_HOURS] = s.lowBatteryFailsafeWindowHours
        this[Keys.TEMPERATURE_UNIT] = s.temperatureUnit
        this[Keys.LOCATION_NAME] = s.locationName
        this[Keys.USE_MANUAL_LOCATION] = s.useManualLocation
        this[Keys.BEDTIME_ENABLED] = s.bedtimeEnabled
        this[Keys.BEDTIME_HOUR] = s.bedtimeHour
        this[Keys.BEDTIME_MINUTE] = s.bedtimeMinute
        this[Keys.SLEEP_GOAL_HOURS] = s.sleepGoalHours
        this[Keys.SLEEP_GOAL_MINUTES] = s.sleepGoalMinutes
        this[Keys.BEDTIME_REMINDER_MINUTES] = s.bedtimeReminderMinutes
        this[Keys.CHRONOTYPE_ANSWERS] = s.chronotypeAnswers
        this[Keys.JET_LAG_TARGET_WAKE_MINUTES] = s.jetLagTargetWakeMinutes
        this[Keys.JET_LAG_ADJUSTMENT_DAYS] = s.jetLagAdjustmentDays
        this[Keys.JET_LAG_DIRECTION] = s.jetLagDirection
        this[Keys.BEDTIME_DND_ENABLED] = s.bedtimeDndEnabled
        this[Keys.ON_CALL_MODE_ENABLED] = s.onCallModeEnabled
        this[Keys.BEDTIME_STAY_UP_LATE_UNTIL] = s.bedtimeStayUpLateUntilMillis
        this[Keys.FLIP_TO_SNOOZE] = s.flipToSnoozeEnabled
        this[Keys.WEBHOOK_ENABLED] = s.webhookEnabled
        this[Keys.WEBHOOK_URL] = s.webhookUrl
        this[Keys.WEBHOOK_INCLUDE_LABEL] = s.webhookIncludeLabel
        this[Keys.WEBHOOK_SIGNING_SECRET] = PreferenceSecretCipher.storedValue(
            this[Keys.WEBHOOK_SIGNING_SECRET], before.webhookSigningSecret, s.webhookSigningSecret
        )
        this[Keys.WEBHOOK_LAST_DELIVERY_STATUS] = s.webhookLastDeliveryStatus
        this[Keys.WEBHOOK_LAST_DELIVERY_AT] = s.webhookLastDeliveryAtMillis
        this[Keys.WEBHOOK_DELIVERY_LOG] = s.webhookDeliveryLog
        this[Keys.HOME_ASSISTANT_ENABLED] = s.homeAssistantEnabled
        this[Keys.HOME_ASSISTANT_BASE_URL] = s.homeAssistantBaseUrl
        this[Keys.HOME_ASSISTANT_ACCESS_TOKEN] = PreferenceSecretCipher.storedValue(
            this[Keys.HOME_ASSISTANT_ACCESS_TOKEN], before.homeAssistantAccessToken, s.homeAssistantAccessToken
        )
        this[Keys.HOME_ASSISTANT_RING_SERVICE] = s.homeAssistantRingService
        this[Keys.HOME_ASSISTANT_SNOOZE_SERVICE] = s.homeAssistantSnoozeService
        this[Keys.HOME_ASSISTANT_DISMISS_SERVICE] = s.homeAssistantDismissService
        this[Keys.HOME_ASSISTANT_LAST_CALL] = s.homeAssistantLastCall
        this[Keys.ALARM_EVENT_PACKAGES] = s.alarmEventPackages
        this[Keys.HOLIDAY_AUTO_SKIP] = s.holidayAutoSkipEnabled
        this[Keys.HOLIDAY_COUNTRY_CODE] = s.holidayCountryCode
        this[Keys.HOLIDAY_REGION_CODE] = s.holidayRegionCode
        this[Keys.HUE_BRIDGE_IP] = s.hueBridgeIp
        this[Keys.HUE_API_KEY] = PreferenceSecretCipher.storedValue(
            this[Keys.HUE_API_KEY], before.hueApiKey, s.hueApiKey
        )
        this[Keys.HUE_LIGHT_IDS] = s.hueLightIds
        this[Keys.HUE_BRIDGE_CERT_FINGERPRINT] = s.hueBridgeCertFingerprint
        this[Keys.DIRIGERA_HUB_IP] = s.dirigeraHubIp
        this[Keys.DIRIGERA_ACCESS_TOKEN] = PreferenceSecretCipher.storedValue(
            this[Keys.DIRIGERA_ACCESS_TOKEN], before.dirigeraAccessToken, s.dirigeraAccessToken
        )
        this[Keys.DIRIGERA_LIGHT_IDS] = s.dirigeraLightIds
        this[Keys.DIRIGERA_CERT_FINGERPRINT] = s.dirigeraCertFingerprint
        this[Keys.ACCENT_COLOR] = s.accentColor
        this[Keys.ADAPTIVE_DIFFICULTY] = s.adaptiveDifficultyEnabled
        this[Keys.CALENDAR_AUTO_ALARM] = s.calendarAutoAlarmEnabled
        this[Keys.CALENDAR_AUTO_ALARM_MINUTES] = s.calendarAutoAlarmMinutesBefore
        this[Keys.CALENDAR_COMMUTE_AWARE] = s.calendarCommuteAwareEnabled
        this[Keys.CALENDAR_COMMUTE_BASELINE_MINUTES] = s.calendarCommuteBaselineMinutes
        this[Keys.CALENDAR_COMMUTE_WEATHER_EXTRA_MINUTES] = s.calendarCommuteWeatherExtraMinutes
        this[Keys.GOOGLE_ROUTES_API_KEY] = PreferenceSecretCipher.storedValue(
            this[Keys.GOOGLE_ROUTES_API_KEY], before.googleRoutesApiKey, s.googleRoutesApiKey
        )
        this[Keys.CUSTOM_TYPING_PHRASES] = s.customTypingPhrases
        this[Keys.CUSTOM_PHRASES_ONLY] = s.customPhrasesOnly
        this[Keys.SHOW_MOTIVATIONAL_QUOTES] = s.showMotivationalQuotes
        this[Keys.DYNAMIC_COLOR] = s.dynamicColorEnabled
        this[Keys.EXPRESSIVE_MODE] = s.expressiveModeEnabled
        this[Keys.REDUCE_MOTION_AND_FLASHING] = s.reduceMotionAndFlashing
        this[Keys.COVER_TO_SNOOZE] = s.coverToSnoozeEnabled
        this[Keys.POCKET_GUARD] = s.pocketGuardEnabled
        this[Keys.BEDTIME_CHECKLIST] = s.bedtimeChecklist
        this[Keys.SLEEP_SOUND_TIMER] = s.sleepSoundTimerMinutes
        this[Keys.SLEEP_SOUND_FADE] = s.sleepSoundFadeSeconds
        this[Keys.REPEAT_MISSED_ALARMS] = s.repeatMissedAlarms
        this[Keys.NAP_DEFAULT_MINUTES] = s.napDefaultMinutes
        this[Keys.SHOW_DASHBOARD_TAB] = s.showDashboardTab
        this[Keys.SHOW_TIMER_TAB] = s.showTimerTab
        this[Keys.SHOW_WORLD_CLOCK_TAB] = s.showWorldClockTab
        this[Keys.SHOW_NEWS_TAB] = s.showNewsTab
        this[Keys.SHOW_RADAR_EMBED] = s.showRadarEmbed
        this[Keys.NEWS_FEED_URL] = s.newsFeedUrl
        this[Keys.PAUSE_UNTIL] = s.pauseUntilMillis
        this[Keys.HEALTH_CONNECT_ENABLED] = s.healthConnectEnabled
        this[Keys.CANCELLATION_LOCK_MINUTES] = s.cancellationLockMinutes
        this[Keys.HOLD_TO_DISMISS_MILLIS] = s.holdToDismissMillis
        this[Keys.FIRING_CONTROL_MODE] = s.firingControlMode
        this[Keys.CHALLENGE_BYPASS_ENABLED] = s.challengeBypassEnabled
        this[Keys.CHALLENGE_BYPASS_DELAY] = s.challengeBypassDelaySeconds
        this[Keys.CHALLENGE_AUDIO_DUCKING_ENABLED] = s.challengeAudioDuckingEnabled
        this[Keys.CHALLENGE_AUDIO_DUCK_PERCENT] = s.challengeAudioDuckPercent
        this[Keys.CHALLENGE_AUDIO_IDLE_RESUME_SECONDS] = s.challengeAudioIdleResumeSeconds
        this[Keys.YT_ENGINE_BUNDLED_VERSION] = s.ytEngineBundledVersion
        this[Keys.YT_ENGINE_ACTIVE_VERSION] = s.ytEngineActiveVersion
        this[Keys.YT_ENGINE_LAST_UPDATE_MS] = s.ytEngineLastUpdateMs
        this[Keys.YT_ENGINE_LAST_UPDATE_STATUS] = s.ytEngineLastUpdateStatus
        this[Keys.YT_ENGINE_LAST_UPDATE_SOURCE] = s.ytEngineLastUpdateSource
        this[Keys.YT_ENGINE_LAST_FAILURE_REASON] = s.ytEngineLastFailureReason
        this[Keys.UPDATE_CHECK_ENABLED] = s.updateCheckEnabled
        this[Keys.UPDATE_CHECK_LAST_NOTIFIED_TAG] = s.updateCheckLastNotifiedTag
        this[Keys.UPDATE_CHECK_LAST_MILLIS] = s.updateCheckLastMillis
        this[Keys.UPDATE_CHECK_LATEST_TAG] = s.updateCheckLatestTag
        this[Keys.ALARM_VOLUME_LOCK_ENABLED] = s.alarmVolumeLockEnabled
        this[Keys.SPEAK_TIMER_NAMES] = s.speakTimerNames
        this[Keys.NEXT_ALARM_NOTIFICATION_ENABLED] = s.nextAlarmNotificationEnabled
        this[Keys.BEDTIME_FROM_NEXT_ALARM] = s.bedtimeFromNextAlarm
        this[Keys.HUE_SUNRISE_MAX_LEVEL] = s.hueSunriseMaxLevel
        this[Keys.HUE_SUNRISE_END_KELVIN] = s.hueSunriseEndKelvin
        this[Keys.DIRIGERA_SUNRISE_MAX_LEVEL] = s.dirigeraSunriseMaxLevel
        this[Keys.DIRIGERA_SUNRISE_END_KELVIN] = s.dirigeraSunriseEndKelvin
    }
}
