package com.sysadmindoc.alarmclock.data.backup

import android.content.Context
import android.net.Uri
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.DEFAULT_LIVE_COUNTDOWN_MINUTES
import com.sysadmindoc.alarmclock.data.preferences.DEFAULT_NEWS_FEED_URL
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.preferences.SUNRISE_MAX_LEVEL
import com.sysadmindoc.alarmclock.data.preferences.SUNRISE_NEUTRAL_KELVIN
import com.sysadmindoc.alarmclock.data.preferences.SUNRISE_WARM_KELVIN
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.BedtimeReminderScheduler
import com.sysadmindoc.alarmclock.domain.LongPressThreshold
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.domain.SnoozedAlarmLock
import com.sysadmindoc.alarmclock.service.AutomationApps
import com.sysadmindoc.alarmclock.worker.SettingsWork
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay

@JsonClass(generateAdapter = true)
data class AlarmBackup(
    /**
     * The row id this alarm had when the file was written.
     *
     * Everything the app learns about an alarm is keyed by it:
     * `alarm_events`, `alarm_incident_events` and the persisted snooze
     * counts. Without the id in the file, a restore inserted new rows and
     * left all of that pointing at alarms that no longer existed.
     *
     * Defaulted so a file written before version 19 still reads; those
     * carry 0 and behave as they always did.
     */
    val id: Long = 0L,
    val hour: Int,
    val minute: Int,
    val label: String,
    val isEnabled: Boolean,
    val repeatDays: List<String>, // DayOfWeek names
    val ringtoneUri: String,
    val vibrationEnabled: Boolean,
    val vibrationIntensity: Int,
    val volume: Int,
    val overrideSystemVolume: Boolean,
    val gradualVolumeSeconds: Int,
    val snoozeDurationMinutes: Int,
    val maxSnoozeCount: Int,
    val showOnLockScreen: Boolean,
    val challengeType: String,
    // F1-F17 feature fields
    val group: String = "",
    val flashWake: Boolean = false,
    val vibrationPattern: String = "default",
    val ttsEnabled: Boolean = false,
    val walkStepsRequired: Int = 30,
    val wakeConfirmEnabled: Boolean = false,
    val wakeConfirmDelayMinutes: Int = 10,
    val smartAlarmEnabled: Boolean = false,
    val smartAlarmWindowMinutes: Int = 30,
    val skipOnHolidays: Boolean = false,
    val nfcTagId: String = "",
    val barcodeValue: String = "",
    val spotifyUri: String = "",
    val hueEnabled: Boolean = false,
    val huePreWakeMinutes: Int = 30,
    val photoMatchUri: String = "",
    // v1.2.0 fields
    val challengeChain: String = "",
    val progressiveSnooze: Boolean = false,
    val backupSoundEnabled: Boolean = false,
    val backupSoundDelaySec: Int = 40,
    val sunriseSimulation: Boolean = false,
    val sunriseMinutes: Int = 15,
    val specificDate: String = "",
    val profileName: String = "",
    val earlyDismissMinutes: Int = 0,
    val guardianEnabled: Boolean = false,
    val guardianPhone: String = "",
    val guardianDelaySec: Int = 300,
    val locationDismissEnabled: Boolean = false,
    val locationDismissLat: Double = 0.0,
    val locationDismissLng: Double = 0.0,
    val locationDismissRadius: Int = 100,
    val wifiDismissSsid: String = "",
    val internetRadioUrl: String = "",
    val flashlightStrobe: Boolean = false,
    val morningRoutine: String = "",
    // v1.4.0 fields
    val hardwareButtonAction: String = "NONE",
    val dismissAtRingtoneEnd: Boolean = false,
    val ringtonePool: String = "",
    // v1.5.0 fields
    val solarOffsetMinutes: Int = 0,
    val solarAnchor: String = "SUNRISE",
    // v1.10.3 fields
    val holdToDismissEnabled: Boolean = false,
    // v1.12.0 fields (roadmap N7): per-alarm pre-vibration delay (seconds).
    val vibrationDelaySeconds: Int = 0,
    val weatherEarlyMinutes: Int = 0,
    // v1.14.19: configurable squat challenge count.
    val requiredSquats: Int = 10,
    // v1.15.1: per-alarm dismiss action.
    val dismissActionType: String = "NONE",
    val dismissActionPayload: String = "",
    // v1.15.12: optional firing-screen background image.
    val firingBackgroundImageEnabled: Boolean = false,
    val firingBackgroundImageUri: String = "",
    val firingBackgroundBlurEnabled: Boolean = true,
    // v1.15.13: manual alarm-list order.
    val sortOrder: Int = 0,
    // v1.15.27: rotating shift schedule gate.
    val shiftPattern: String = "",
    val shiftPatternStartDate: String = "",
    // v1.15.28: optional IANA zone pin. Older backups follow the device zone.
    val timezonePolicy: String = Alarm.TIMEZONE_POLICY_LOCAL,
    val fixedTimezoneId: String = "",
    // v20: calendar tag skip, mission chain repeats and the per-alarm snooze
    // switch. Older backups get no tag, one round and snooze on.
    val skipCalendarTag: String = "",
    val challengeRepeatCount: Int = 1,
    val snoozeEnabled: Boolean = true,
    // v21: monthly repeat with its reminders, and the barcode step's open
    // link switch. Older backups get no monthly day and the link off.
    val monthlyDay: Int = 0,
    val monthlyNoticeDays: Int = 0,
    val monthlyHeadsUpDays: Int = 0,
    val barcodeOpenLink: Boolean = false,
    // v22: challenge sizes (#80). Older backups get the sizes those
    // challenges always had.
    val memoryGridSize: Int = 3,
    val memoryPatternLength: Int = 4,
    val simonSequenceLength: Int = 0,
    val emojiPairs: Int = 8,
    // v23: "pause until a date". Older backups come back unpaused, and
    // shares and the new-alarm template never carry it.
    val pausedUntilMillis: Long = 0L,
    // v25: optional auto-delete after dismiss for one-time alarms.
    val autoDeleteAfterDismiss: Boolean = false,
    // v28: alternating-week cadence and Nth-weekday-of-month recurrence.
    val repeatWeekInterval: Int = 1,
    val repeatWeekAnchorDate: String = "",
    val monthlyWeekdayOrdinal: Int = 0,
    val monthlyWeekday: Int = 0,
    // v31: snooze cutoff, delayed sound, wake check answer time and rounds,
    // the way out of place-bound challenges (off for older backups), the
    // spoken name, a random saved target and a one-off next ring. Shares and
    // the new-alarm template never carry the one-off.
    val snoozeCutoffMinute: Int = Alarm.NO_SNOOZE_CUTOFF,
    val soundDelaySeconds: Int = 0,
    val wakeConfirmAnswerSeconds: Int = Alarm.DEFAULT_WAKE_CONFIRM_ANSWER_SECONDS,
    val wakeConfirmRounds: Int = Alarm.DEFAULT_WAKE_CONFIRM_ROUNDS,
    val placeChallengeExitEnabled: Boolean = false,
    val speakLabelWhileRinging: Boolean = false,
    val randomSavedTarget: Boolean = false,
    val oneOffRingAt: String = "",
    val oneOffReplacesDate: String = "",
    val skipPlaceEnabled: Boolean = false,
    val skipPlaceLat: Double = 0.0,
    val skipPlaceLng: Double = 0.0,
    val skipPlaceRadius: Int = SkipPlacePolicy.DEFAULT_RADIUS_METERS
)

@JsonClass(generateAdapter = true)
data class BackupData(
    val version: Int = 31,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val exportedAt: Long = System.currentTimeMillis(),
    val alarms: List<AlarmBackup>,
    val settings: SettingsBackup?
)

@JsonClass(generateAdapter = true)
data class SettingsBackup(
    val is24HourFormat: Boolean,
    val defaultSnoozeDuration: Int,
    val defaultGradualVolume: Int,
    val usePhoneSpeakers: Boolean,
    // Kept so older backups still parse; the setting itself is gone, because
    // an alarm the user cannot reach from the lock screen is a broken alarm.
    val showOnLockScreen: Boolean = true,
    val showAlarmClockIcon: Boolean = true,
    val hideAlarmLabelsOnPublicSurfaces: Boolean = false,
    val nextAlarmNotificationLeadMinutes: Int = 0,
    // v22: the ringing screen's one-tap snooze lengths. Older files get
    // the default set.
    val firingSnoozeChoices: String = "5,15,30,60",
    // v22: how long before the alarm the live countdown starts (#83).
    // Older files keep the two hours every earlier build used.
    val liveCountdownMinutes: Int = DEFAULT_LIVE_COUNTDOWN_MINUTES,
    val vacationModeEnabled: Boolean,
    val vacationStartMillis: Long,
    val vacationEndMillis: Long,
    val showWeatherOnDashboard: Boolean,
    val showCalendarOnDashboard: Boolean,
    val postDismissSummaryEnabled: Boolean = false,
    // Previously missing settings
    val temperatureUnit: String = "fahrenheit",
    val bedtimeEnabled: Boolean = false,
    val bedtimeHour: Int = 23,
    val bedtimeMinute: Int = 0,
    val sleepGoalHours: Int = 8,
    val sleepGoalMinutes: Int = 0,
    val bedtimeReminderMinutes: Int = 30,
    val chronotypeAnswers: String = "",
    val jetLagTargetWakeMinutes: Int = 8 * 60,
    val jetLagAdjustmentDays: Int = 4,
    val jetLagDirection: String = "auto",
    val bedtimeDndEnabled: Boolean = false,
    val flipToSnoozeEnabled: Boolean = false,
    val webhookEnabled: Boolean = false,
    val webhookUrl: String = "",
    val webhookIncludeLabel: Boolean = true,
    val webhookSigningSecret: String = "",
    // v27: local Home Assistant REST action target (bearer token stays device-local).
    val homeAssistantEnabled: Boolean = false,
    val homeAssistantBaseUrl: String = "",
    val homeAssistantRingService: String = "",
    val homeAssistantSnoozeService: String = "",
    val homeAssistantDismissService: String = "",
    val holidayAutoSkipEnabled: Boolean = false,
    val holidayCountryCode: String = "",
    // v29: the state or region whose own holidays count too.
    val holidayRegionCode: String = "",
    // v30: the automation apps that get alarm events.
    val alarmEventPackages: String = "",
    val hueBridgeIp: String = "",
    val hueApiKey: String = "",
    val hueLightIds: String = "",
    // The hub's access token and pinned certificate stay on the device: a
    // restore has to pair again with a press of the hub button.
    val dirigeraHubIp: String = "",
    val dirigeraLightIds: String = "",
    // v1.2.0 settings
    val accentColor: String = "#5B9EF4",
    val adaptiveDifficultyEnabled: Boolean = false,
    val calendarAutoAlarmEnabled: Boolean = false,
    val calendarAutoAlarmMinutesBefore: Int = 60,
    val calendarCommuteAwareEnabled: Boolean = false,
    val calendarCommuteBaselineMinutes: Int = 0,
    val calendarCommuteWeatherExtraMinutes: Int = 15,
    val googleRoutesApiKey: String = "",
    val guardianContactName: String = "",
    val guardianContactPhone: String = "",
    val customTypingPhrases: String = "",
    val customPhrasesOnly: Boolean = false,
    val nightClockEnabled: Boolean = false,
    val showMotivationalQuotes: Boolean = true,
    // v1.4.0 settings
    val dynamicColorEnabled: Boolean = false,
    val expressiveModeEnabled: Boolean = false,
    val coverToSnoozeEnabled: Boolean = false,
    val pocketGuardEnabled: Boolean = false,
    val bedtimeChecklist: String = "",
    val sleepSoundTimerMinutes: Int = 0,
    val sleepSoundFadeSeconds: Int = 60,
    val repeatMissedAlarms: Boolean = true,
    val napDefaultMinutes: Int = 20,
    // v1.11.6 (roadmap N6): pause-alarms timestamp. Round-trips through
    // backup so a restore of "I'm pausing for 3 days" survives device
    // swaps; stale restored values are harmless because the scheduler
    // checks `> now` per fire.
    val pauseUntilMillis: Long = 0,
    // v1.13.1 (roadmap N12): Health Connect opt-in survives backup so a
    // user who restores onto a new Play-flavor device doesn't have to
    // re-tap the toggle. F-Droid restore ignores it.
    val healthConnectEnabled: Boolean = false,
    // v1.13.3 (roadmap X2): round-trip the user's selected feed URL and warn
    // before readable exports when custom/private feed endpoints are present.
    val newsFeedUrl: String = DEFAULT_NEWS_FEED_URL,
    // Backup v9+: AppSettings fields that previously never made it into the
    // backup, so every restore silently reset them to defaults — the same
    // drift class as the v1.1.0 backup data loss. Defaults below match
    // AppSettings so v1-v9 backups import unchanged.
    val upcomingAlarmMinutes: Int = 60,
    val showNoAlarmsWarning: Boolean = true,
    val autoSilenceMinutes: Int = 10,
    val autoSnoozeOnTimeout: Boolean = false,
    val lowBatteryFailsafeEnabled: Boolean = false,
    val lowBatteryFailsafeThresholdPercent: Int = 15,
    val lowBatteryFailsafeWindowHours: Int = 8,
    val locationName: String = "",
    val useManualLocation: Boolean = false,
    val lastKnownLatitude: Double = 0.0,
    val lastKnownLongitude: Double = 0.0,
    val showDashboardTab: Boolean = true,
    val showTimerTab: Boolean = true,
    val showWorldClockTab: Boolean = true,
    val showNewsTab: Boolean = true,
    val showRadarEmbed: Boolean = true,
    val cancellationLockMinutes: Int = 0,
    val holdToDismissMillis: Int = LongPressThreshold.DEFAULT_MILLIS,
    val hueBridgeCertFingerprint: String = "",
    val firingControlMode: String = "hybrid",
    val challengeBypassEnabled: Boolean = false,
    val challengeBypassDelaySeconds: Int = 30,
    val updateCheckEnabled: Boolean = false,
    val alarmVolumeLockEnabled: Boolean = false,
    val speakTimerNames: Boolean = false,
    val nextAlarmNotificationEnabled: Boolean = true,
    val bedtimeFromNextAlarm: Boolean = false,
    // Backup v21+: the setup new alarms start from, carried like any alarm
    // so the same media and contact rules apply to it on import.
    val newAlarmTemplate: AlarmBackup? = null,
    // Backup v21+: tags, codes, networks and photos saved for any alarm.
    val savedChallengeReferences: List<SavedReference> = emptyList(),
    // v21: where the sunrise ends on each hub's lamps.
    val hueSunriseMaxLevel: Int = SUNRISE_MAX_LEVEL,
    val hueSunriseEndKelvin: Int = SUNRISE_WARM_KELVIN,
    val dirigeraSunriseMaxLevel: Int = SUNRISE_MAX_LEVEL,
    val dirigeraSunriseEndKelvin: Int = SUNRISE_NEUTRAL_KELVIN
)

data class BackupExportWarning(
    val categories: List<String> = emptyList()
) {
    val shouldWarn: Boolean
        get() = categories.isNotEmpty()
}

enum class BackupImportMode {
    Append,
    Replace
}

data class BackupImportOptions(
    val mode: BackupImportMode = BackupImportMode.Append,
    val importEnabledAsDisabled: Boolean = false,
    /** Apply the backup's global settings, not just its alarms. */
    val importSettings: Boolean = true,
    /**
     * Apply the webhook endpoint and secret, Hue bridge and key, Routes key and
     * Guardian contact carried in the file.
     *
     * Off by default: a backup from an untrusted source would otherwise point
     * every alarm event at someone else's endpoint and install a phone number
     * that gets texted and called after a missed alarm, with nothing shown to
     * the user. The share-link importer already strips exactly these.
     */
    val keepIntegrationsAndContacts: Boolean = false
)

data class BackupImportPreview(
    val version: Int,
    val appVersion: String,
    val exportedAt: Long,
    val alarmCount: Int,
    val enabledAlarmCount: Int,
    val invalidAlarmCount: Int,
    val settingsIncluded: Boolean,
    val privateDataCategories: List<String>,
    /**
     * Concrete values the file would install if integrations are kept, so the
     * preview can name the endpoint and phone number rather than a category.
     */
    val riskyImportValues: List<String>,
    /**
     * Sounds and images the file names that this device cannot open.
     * These are dropped whatever the user decides about integrations, so
     * they are listed apart from [riskyImportValues].
     */
    val unusableMedia: List<String>,
    val compatibilityStatus: String,
    val canImport: Boolean
)

@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AlarmRepository,
    private val preferencesManager: PreferencesManager,
    private val scheduler: AlarmScheduler
) {
    private val moshi = Moshi.Builder().build()

    private val adapter = moshi.adapter(BackupData::class.java).indent("  ")

    companion object {
        /** Highest backup format version we know how to read end-to-end. */
        const val MAX_SUPPORTED_BACKUP_VERSION = 31

        /**
         * Ceiling on an imported file. A full export of the maximum alarm count
         * plus settings lands well under this; anything larger is a corrupt or
         * hostile file, and reading it whole would take the app down.
         */
        const val MAX_IMPORT_CHARS = 4 * 1_048_576
        const val MAX_IMPORT_ALARMS = 1_000

        private const val READ_BACK_ATTEMPTS = 5
        private const val READ_BACK_WAIT_MILLIS = 600L

        /**
         * Media a backup can still resolve on this device.
         *
         * A `content://` URI names a provider on the machine that wrote the
         * file. The system media store and this app's own provider come back
         * anywhere, and an `android.resource://` tone ships in the ROM.
         * Anything else points at another app's provider that this app holds
         * no grant for: the alarm would fall silent at fire time with no
         * warning, and the file would have told us which apps the exporter had
         * installed.
         */
        fun isPortableMediaUri(raw: String): Boolean {
            val value = raw.trim()
            // Blank means "device default"; "silent" is the app's own sentinel.
            if (value.isBlank() || value == "silent") return true
            val lower = value.lowercase(Locale.US)
            val scheme = lower.substringBefore("://", missingDelimiterValue = "")
            if (scheme != "content" && scheme != "android.resource") return false
            val authority = lower.substringAfter("://").substringBefore('/')
            if (authority.isBlank()) return false
            if (scheme == "content" && authority in PORTABLE_SYSTEM_AUTHORITIES) return true
            return isOwnAuthority(authority)
        }

        /**
         * Whether [authority] is one this app actually publishes.
         *
         * Matched exactly against the two authorities in the manifest, not by
         * prefix. Android reserves nothing about authority namespaces, so any
         * app may register `com.sysadmindoc.alarmclock.anything`; a prefix test
         * would let it in. It also, without anyone hostile, matched the debug
         * build's `<id>.debug` against release, so a debug backup restored into
         * release kept a URI release cannot open.
         */
        private fun isOwnAuthority(authority: String): Boolean {
            val own = BuildConfig.APPLICATION_ID.lowercase(Locale.US)
            return authority == own || authority == "$own.fileprovider"
        }

        private val PORTABLE_SYSTEM_AUTHORITIES = setOf("media", "settings")

        /** The media fields an imported alarm carries, in one place. */
        private fun Alarm.mediaUris(): List<String> = buildList {
            add(ringtoneUri)
            add(photoMatchUri)
            add(firingBackgroundImageUri)
            addAll(ringtonePool.split(",").map { it.trim() })
        }.filter { it.isNotBlank() }

        /**
         * Blanks the media this device cannot open, leaving the alarm on the
         * default tone rather than on a URI that fails silently.
         */
        fun withoutUnportableMedia(alarm: Alarm): Alarm {
            val pool = alarm.ringtonePool.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() && isPortableMediaUri(it) }
            return alarm.copy(
                ringtoneUri = alarm.ringtoneUri.takeIf { isPortableMediaUri(it) }.orEmpty(),
                photoMatchUri = alarm.photoMatchUri.takeIf { isPortableMediaUri(it) }.orEmpty(),
                firingBackgroundImageUri =
                    alarm.firingBackgroundImageUri.takeIf { isPortableMediaUri(it) }.orEmpty(),
                ringtonePool = pool.joinToString(",")
            ).let {
                // The flag is meaningless once the image behind it is gone.
                if (it.firingBackgroundImageUri.isBlank()) {
                    it.copy(firingBackgroundImageEnabled = false)
                } else {
                    it
                }
            }
        }

        /**
         * Values a backup would install into the app's integrations. Named
         * concretely in the import preview so "settings" is not a blank cheque.
         */
        fun riskyImportValues(
            context: Context,
            settings: SettingsBackup?,
            alarms: List<Alarm> = emptyList()
        ): List<String> {
            return buildList {
                alarms.mapNotNull { it.guardianPhone.trim().takeIf { p -> p.isNotBlank() } }
                    .distinct()
                    .forEach { add(context.getString(R.string.backup_risky_guardian_alarm, it)) }
                val template = settings?.newAlarmTemplate
                (
                    alarms.map { dismissTargetOf(it.dismissActionType, it.dismissActionPayload) } +
                        template?.let { dismissTargetOf(it.dismissActionType, it.dismissActionPayload) }
                    )
                    .filterNotNull()
                    .distinct()
                    .forEach { add(context.getString(R.string.backup_risky_dismiss_action, it)) }
                if (settings == null) return@buildList
                settings.newAlarmTemplate?.guardianPhone?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(context.getString(R.string.backup_risky_guardian_template, it)) }
                if (settings.webhookUrl.isNotBlank()) {
                    add(context.getString(R.string.backup_risky_webhook_endpoint, hostOf(settings.webhookUrl)))
                }
                if (settings.webhookSigningSecret.isNotBlank()) {
                    add(context.getString(R.string.backup_private_webhook_secret))
                }
                if (settings.homeAssistantBaseUrl.isNotBlank()) {
                    add(context.getString(R.string.backup_risky_home_assistant, hostOf(settings.homeAssistantBaseUrl)))
                }
                AutomationApps.parse(settings.alarmEventPackages).takeIf { it.isNotEmpty() }
                    ?.let { add(context.getString(R.string.backup_risky_event_apps, it.joinToString())) }
                if (settings.hueBridgeIp.isNotBlank()) {
                    add(context.getString(R.string.backup_risky_hue_bridge, settings.hueBridgeIp))
                }
                if (settings.hueApiKey.isNotBlank()) {
                    add(context.getString(R.string.backup_risky_hue_api_key))
                }
                if (settings.dirigeraHubIp.isNotBlank()) {
                    add(context.getString(R.string.backup_risky_dirigera_hub, settings.dirigeraHubIp))
                }
                if (settings.googleRoutesApiKey.isNotBlank()) {
                    add(context.getString(R.string.backup_private_google_routes_key))
                }
                if (settings.newsFeedUrl.isCustomFeedUrl()) {
                    add(context.getString(R.string.backup_risky_news_feed, hostOf(settings.newsFeedUrl)))
                }
            }
        }

        /**
         * Media the file names that this device cannot open. Surfaced in the
         * preview so a silent alarm is not the first sign of it.
         */
        fun unportableMediaWarnings(alarms: List<Alarm>): List<String> =
            alarms.flatMap { it.mediaUris() }
                .filterNot { isPortableMediaUri(it) }
                .distinct()
                .map(::authorityOf)

        private fun authorityOf(uri: String): String =
            runCatching { Uri.parse(uri).authority }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: uri.take(60)

        private fun hostOf(url: String): String =
            runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: url

        /**
         * Puts back everything the app reaches out with, so what this phone
         * had set up stays and nothing in an untrusted file takes its place.
         */
        private fun AppSettings.keepingIntegrationsOf(current: AppSettings): AppSettings = copy(
            webhookEnabled = current.webhookEnabled,
            webhookUrl = current.webhookUrl,
            webhookIncludeLabel = current.webhookIncludeLabel,
            webhookSigningSecret = current.webhookSigningSecret,
            homeAssistantEnabled = current.homeAssistantEnabled,
            homeAssistantBaseUrl = current.homeAssistantBaseUrl,
            homeAssistantRingService = current.homeAssistantRingService,
            homeAssistantSnoozeService = current.homeAssistantSnoozeService,
            homeAssistantDismissService = current.homeAssistantDismissService,
            alarmEventPackages = current.alarmEventPackages,
            hueBridgeIp = current.hueBridgeIp,
            hueApiKey = current.hueApiKey,
            hueLightIds = current.hueLightIds,
            // Goes with the bridge: another one's certificate would lock it out.
            hueBridgeCertFingerprint = current.hueBridgeCertFingerprint,
            dirigeraHubIp = current.dirigeraHubIp,
            dirigeraLightIds = current.dirigeraLightIds,
            googleRoutesApiKey = current.googleRoutesApiKey,
            // The app fetches and renders this feed unattended, so a
            // crafted backup must not be able to point it somewhere else.
            newsFeedUrl = current.newsFeedUrl
        )

        /** What an alarm sends out by itself: the Guardian contact and the action after a dismissal. */
        private fun Alarm.withoutContactsAndActions(): Alarm = copy(
            guardianEnabled = false,
            guardianPhone = "",
            dismissActionType = "NONE",
            dismissActionPayload = ""
        )

        /** Where a dismissal of this alarm goes, or null when it goes nowhere. */
        private fun dismissTargetOf(type: String, payload: String): String? = when {
            payload.isBlank() || type.equals("NONE", ignoreCase = true) -> null
            type.equals("WEBHOOK", ignoreCase = true) -> hostOf(payload.trim())
            else -> payload.trim()
        }

        fun assessExportWarning(
            context: Context,
            settings: AppSettings,
            alarms: List<Alarm>
        ): BackupExportWarning {
            // The template for new alarms holds the same kind of details an alarm does.
            val alarmsAndTemplate = alarms + listOfNotNull(NewAlarmTemplate.decode(settings.newAlarmTemplate))
            // So do the tags, codes, networks and photos saved in Settings.
            val saved = SavedReferences.decode(settings.savedChallengeReferences)
            val categories = buildList {
                if (settings.webhookUrl.isNotBlank()) {
                    add(context.getString(R.string.backup_private_webhook_url))
                }
                if (settings.webhookSigningSecret.isNotBlank()) {
                    add(context.getString(R.string.backup_private_webhook_secret))
                }
                if (settings.homeAssistantBaseUrl.isNotBlank()) {
                    add(context.getString(R.string.backup_private_home_assistant))
                }
                if (
                    settings.hueBridgeIp.isNotBlank() ||
                    settings.hueApiKey.isNotBlank() ||
                    settings.hueLightIds.isNotBlank()
                ) {
                    add(context.getString(R.string.backup_private_hue))
                }
                if (settings.dirigeraHubIp.isNotBlank() || settings.dirigeraLightIds.isNotBlank()) {
                    add(context.getString(R.string.backup_private_dirigera))
                }
                if (settings.newsFeedUrl.isCustomFeedUrl()) {
                    add(context.getString(R.string.backup_private_news_feed))
                }
                if (settings.googleRoutesApiKey.isNotBlank()) {
                    add(context.getString(R.string.backup_private_google_routes_key))
                }
                // Backup v9+ carries the saved weather location; surface it the
                // same way the per-alarm location-dismiss coordinates are.
                if (settings.locationName.isNotBlank() ||
                    settings.lastKnownLatitude != 0.0 ||
                    settings.lastKnownLongitude != 0.0
                ) {
                    add(context.getString(R.string.backup_private_weather_location))
                }
                if (alarmsAndTemplate.any { it.internetRadioUrl.isNotBlank() }) {
                    add(context.getString(R.string.backup_private_radio_urls))
                }
                if (alarmsAndTemplate.any { it.hasDeviceLocalUris() } ||
                    saved.any { it.type == SavedReferenceType.PHOTO.name && it.value.hasDeviceLocalUriScheme() }
                ) {
                    add(context.getString(R.string.backup_private_local_uris))
                }
                if (alarmsAndTemplate.any { it.hasPrivateAlarmDetails() } ||
                    saved.any { it.type == SavedReferenceType.WIFI.name }
                ) {
                    add(context.getString(R.string.backup_private_contact_details))
                }
                if (alarmsAndTemplate.any { it.nfcTagId.isNotBlank() || it.barcodeValue.isNotBlank() } ||
                    saved.any { it.type == SavedReferenceType.NFC.name || it.type == SavedReferenceType.BARCODE.name }
                ) {
                    add(context.getString(R.string.backup_private_challenge_values))
                }
                if (alarmsAndTemplate.any { dismissTargetOf(it.dismissActionType, it.dismissActionPayload) != null }) {
                    add(context.getString(R.string.backup_private_dismiss_actions))
                }
            }
            return BackupExportWarning(categories)
        }

        private fun String.isCustomFeedUrl(): Boolean {
            val value = trim()
            return value.isNotEmpty() && !value.equals(DEFAULT_NEWS_FEED_URL, ignoreCase = true)
        }

        private fun Alarm.hasDeviceLocalUris(): Boolean {
            val poolHasLocalUri = ringtonePool
                .split(",")
                .any { it.hasDeviceLocalUriScheme() }
            return ringtoneUri.hasDeviceLocalUriScheme() ||
                photoMatchUri.hasDeviceLocalUriScheme() ||
                firingBackgroundImageUri.hasDeviceLocalUriScheme() ||
                poolHasLocalUri
        }

        private fun Alarm.hasPrivateAlarmDetails(): Boolean =
            guardianPhone.isNotBlank() ||
                wifiDismissSsid.isNotBlank() ||
                (locationDismissEnabled && (locationDismissLat != 0.0 || locationDismissLng != 0.0)) ||
                SkipPlacePolicy.hasPlace(this)

        private fun String.hasDeviceLocalUriScheme(): Boolean {
            val value = trim()
            if (value.isEmpty()) return false
            val lower = value.lowercase(Locale.US)
            return lower.startsWith("content://") ||
                lower.startsWith("file://") ||
                lower.startsWith("/") ||
                Regex("^[a-z]:[\\\\/].*").matches(lower)
        }
    }

    suspend fun inspectExportWarning(): BackupExportWarning {
        val alarms = repository.getAll()
        val settings = preferencesManager.getCurrentSettings()
        return assessExportWarning(context, settings, alarms)
    }

    suspend fun export(): String {
        val alarms = repository.getAll()
        val settings = preferencesManager.getCurrentSettings()

        val backup = BackupData(
            alarms = alarms.map { alarm -> alarm.toAlarmBackup() },
            settings = SettingsBackup(
                is24HourFormat = settings.is24HourFormat,
                defaultSnoozeDuration = settings.defaultSnoozeDuration,
                defaultGradualVolume = settings.defaultGradualVolume,
                newAlarmTemplate = NewAlarmTemplate.decode(settings.newAlarmTemplate)?.toAlarmBackup(),
                savedChallengeReferences = SavedReferences.decode(settings.savedChallengeReferences),
                usePhoneSpeakers = settings.usePhoneSpeakers,
                showAlarmClockIcon = settings.showAlarmClockIcon,
                hideAlarmLabelsOnPublicSurfaces = settings.hideAlarmLabelsOnPublicSurfaces,
                nextAlarmNotificationLeadMinutes = settings.nextAlarmNotificationLeadMinutes,
                firingSnoozeChoices = settings.firingSnoozeChoices,
                liveCountdownMinutes = settings.liveCountdownMinutes,
                vacationModeEnabled = settings.vacationModeEnabled,
                vacationStartMillis = settings.vacationStartMillis,
                vacationEndMillis = settings.vacationEndMillis,
                showWeatherOnDashboard = settings.showWeatherOnDashboard,
                showCalendarOnDashboard = settings.showCalendarOnDashboard,
                postDismissSummaryEnabled = settings.postDismissSummaryEnabled,
                temperatureUnit = settings.temperatureUnit,
                bedtimeEnabled = settings.bedtimeEnabled,
                bedtimeHour = settings.bedtimeHour,
                bedtimeMinute = settings.bedtimeMinute,
                sleepGoalHours = settings.sleepGoalHours,
                sleepGoalMinutes = settings.sleepGoalMinutes,
                bedtimeReminderMinutes = settings.bedtimeReminderMinutes,
                chronotypeAnswers = settings.chronotypeAnswers,
                jetLagTargetWakeMinutes = settings.jetLagTargetWakeMinutes,
                jetLagAdjustmentDays = settings.jetLagAdjustmentDays,
                jetLagDirection = settings.jetLagDirection,
                bedtimeDndEnabled = settings.bedtimeDndEnabled,
                flipToSnoozeEnabled = settings.flipToSnoozeEnabled,
                webhookEnabled = settings.webhookEnabled,
                webhookUrl = settings.webhookUrl,
                webhookIncludeLabel = settings.webhookIncludeLabel,
                webhookSigningSecret = settings.webhookSigningSecret,
                homeAssistantEnabled = settings.homeAssistantEnabled,
                homeAssistantBaseUrl = settings.homeAssistantBaseUrl,
                homeAssistantRingService = settings.homeAssistantRingService,
                homeAssistantSnoozeService = settings.homeAssistantSnoozeService,
                homeAssistantDismissService = settings.homeAssistantDismissService,
                holidayAutoSkipEnabled = settings.holidayAutoSkipEnabled,
                holidayCountryCode = settings.holidayCountryCode,
                holidayRegionCode = settings.holidayRegionCode,
                alarmEventPackages = settings.alarmEventPackages,
                hueBridgeIp = settings.hueBridgeIp,
                hueApiKey = settings.hueApiKey,
                hueLightIds = settings.hueLightIds,
                dirigeraHubIp = settings.dirigeraHubIp,
                dirigeraLightIds = settings.dirigeraLightIds,
                accentColor = settings.accentColor,
                adaptiveDifficultyEnabled = settings.adaptiveDifficultyEnabled,
                calendarAutoAlarmEnabled = settings.calendarAutoAlarmEnabled,
                calendarAutoAlarmMinutesBefore = settings.calendarAutoAlarmMinutesBefore,
                calendarCommuteAwareEnabled = settings.calendarCommuteAwareEnabled,
                calendarCommuteBaselineMinutes = settings.calendarCommuteBaselineMinutes,
                calendarCommuteWeatherExtraMinutes = settings.calendarCommuteWeatherExtraMinutes,
                googleRoutesApiKey = settings.googleRoutesApiKey,
                customTypingPhrases = settings.customTypingPhrases,
                customPhrasesOnly = settings.customPhrasesOnly,
                showMotivationalQuotes = settings.showMotivationalQuotes,
                dynamicColorEnabled = settings.dynamicColorEnabled,
                expressiveModeEnabled = settings.expressiveModeEnabled,
                coverToSnoozeEnabled = settings.coverToSnoozeEnabled,
                pocketGuardEnabled = settings.pocketGuardEnabled,
                bedtimeChecklist = settings.bedtimeChecklist,
                sleepSoundTimerMinutes = settings.sleepSoundTimerMinutes,
                sleepSoundFadeSeconds = settings.sleepSoundFadeSeconds,
                repeatMissedAlarms = settings.repeatMissedAlarms,
                napDefaultMinutes = settings.napDefaultMinutes,
                pauseUntilMillis = settings.pauseUntilMillis,
                healthConnectEnabled = settings.healthConnectEnabled,
                newsFeedUrl = settings.newsFeedUrl,
                autoSilenceMinutes = settings.autoSilenceMinutes,
                autoSnoozeOnTimeout = settings.autoSnoozeOnTimeout,
                lowBatteryFailsafeEnabled = settings.lowBatteryFailsafeEnabled,
                lowBatteryFailsafeThresholdPercent = settings.lowBatteryFailsafeThresholdPercent,
                lowBatteryFailsafeWindowHours = settings.lowBatteryFailsafeWindowHours,
                locationName = settings.locationName,
                useManualLocation = settings.useManualLocation,
                lastKnownLatitude = settings.lastKnownLatitude,
                lastKnownLongitude = settings.lastKnownLongitude,
                showDashboardTab = settings.showDashboardTab,
                showTimerTab = settings.showTimerTab,
                showWorldClockTab = settings.showWorldClockTab,
                showNewsTab = settings.showNewsTab,
                showRadarEmbed = settings.showRadarEmbed,
                cancellationLockMinutes = settings.cancellationLockMinutes,
                holdToDismissMillis = settings.holdToDismissMillis,
                hueBridgeCertFingerprint = settings.hueBridgeCertFingerprint,
                firingControlMode = settings.firingControlMode,
                challengeBypassEnabled = settings.challengeBypassEnabled,
                challengeBypassDelaySeconds = settings.challengeBypassDelaySeconds,
                updateCheckEnabled = settings.updateCheckEnabled,
                alarmVolumeLockEnabled = settings.alarmVolumeLockEnabled,
                speakTimerNames = settings.speakTimerNames,
                nextAlarmNotificationEnabled = settings.nextAlarmNotificationEnabled,
                bedtimeFromNextAlarm = settings.bedtimeFromNextAlarm,
                hueSunriseMaxLevel = settings.hueSunriseMaxLevel,
                hueSunriseEndKelvin = settings.hueSunriseEndKelvin,
                dirigeraSunriseMaxLevel = settings.dirigeraSunriseMaxLevel,
                dirigeraSunriseEndKelvin = settings.dirigeraSunriseEndKelvin
            )
        )

        return adapter.toJson(backup)
    }

    suspend fun exportToUri(uri: Uri): Result<Int> {
        return try {
            // The text comes first: opening the file empties it, so nothing
            // may fail between that and the write.
            val json = export()
            Result.success(alarmsIn(writeAndReadBack(uri, json)))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportEncryptedToUri(uri: Uri, passphrase: String): Result<Int> {
        if (passphrase.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup passphrase is required"))
        }

        return try {
            val encryptedJson = EncryptedBackupCodec.encrypt(export(), passphrase)
            Result.success(alarmsIn(decryptJson(writeAndReadBack(uri, encryptedJson), passphrase)))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Saves [text] over whatever [uri] holds and returns what the file holds
     * afterwards. Throws unless that is exactly [text]. When the write itself
     * breaks off, the old contents go back.
     */
    private suspend fun writeAndReadBack(uri: Uri, text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val before = runCatching { contentsOf(uri) }.getOrNull()?.takeIf { it.isNotEmpty() }
        try {
            write(uri, bytes)
        } catch (e: Exception) {
            if (before != null) runCatching { write(uri, before) }
            throw e
        }
        // A cloud folder can take a moment to show what it was handed.
        repeat(READ_BACK_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(READ_BACK_WAIT_MILLIS)
            val saved = runCatching { contentsOf(uri) }.getOrNull()
            if (saved != null && saved.contentEquals(bytes)) return String(saved, Charsets.UTF_8)
        }
        throw IOException("The saved backup reads back differently")
    }

    /** The whole file, or null when it's larger than any backup. */
    private fun contentsOf(uri: Uri): ByteArray? = context.contentResolver.openInputStream(uri)?.use { input ->
        val contents = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            contents.write(buffer, 0, read)
            if (contents.size() > MAX_IMPORT_CHARS) return@use null
        }
        contents.toByteArray()
    }

    private fun write(uri: Uri, bytes: ByteArray) {
        // "wt" empties the file first. A plain "w" may leave the end of a
        // longer old backup behind, which import then refuses. A storage app
        // that doesn't know "wt" gets "w", and the read-back judges the result.
        val stream = try {
            context.contentResolver.openOutputStream(uri, "wt")
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            context.contentResolver.openOutputStream(uri, "w")
        } ?: throw IOException("Unable to open file for writing")
        stream.use { it.write(bytes) }
    }

    private fun alarmsIn(json: String): Int = adapter.fromJson(json)?.alarms?.size ?: 0

    suspend fun inspectImportFromUri(uri: Uri): Result<BackupImportPreview> {
        return try {
            inspectImportJson(readJsonFromUri(uri))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun inspectEncryptedImportFromUri(
        uri: Uri,
        passphrase: String
    ): Result<BackupImportPreview> {
        if (passphrase.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup passphrase is required"))
        }

        return try {
            val json = decryptJson(readJsonFromUri(uri), passphrase)
            inspectImportJson(json)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        options: BackupImportOptions = BackupImportOptions()
    ): Result<Int> {
        return try {
            importFromJson(readJsonFromUri(uri), options)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importEncryptedFromUri(
        uri: Uri,
        passphrase: String,
        options: BackupImportOptions = BackupImportOptions()
    ): Result<Int> {
        if (passphrase.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup passphrase is required"))
        }

        return try {
            val json = decryptJson(readJsonFromUri(uri), passphrase)
            importFromJson(json, options)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun readJsonFromUri(uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw Exception("Unable to read file")
        // Bounded so a hostile or corrupt file cannot be read straight into
        // memory until the process dies.
        return stream.use { input ->
            val reader = input.bufferedReader()
            val buffer = CharArray(8 * 1024)
            val text = StringBuilder()
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                text.append(buffer, 0, read)
                if (text.length > MAX_IMPORT_CHARS) {
                    throw Exception(
                        "Backup file is too large (over ${MAX_IMPORT_CHARS / 1_048_576} MB)."
                    )
                }
            }
            text.toString()
        }
    }

    private fun decryptJson(encryptedJson: String, passphrase: String): String =
        runCatching {
            EncryptedBackupCodec.decrypt(encryptedJson, passphrase)
        }.getOrElse {
            throw Exception("Unable to decrypt backup. Check the passphrase.")
        }

    private fun inspectImportJson(json: String): Result<BackupImportPreview> {
        return try {
            val backup = adapter.fromJson(json)
                ?: return Result.failure(Exception("Invalid backup format"))

            Result.success(buildImportPreview(backup))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun buildImportPreview(backup: BackupData): BackupImportPreview {
        val importedAlarms = backup.alarms.mapNotNull { it.toAlarmOrNull() }
        val settings = backup.settings?.let { AppSettings().applyBackup(it) } ?: AppSettings()
        val privateCategories = assessExportWarning(context, settings, importedAlarms).categories
        val canImport = backup.version in 1..MAX_SUPPORTED_BACKUP_VERSION
        val compatibility = when {
            backup.version < 1 ->
                context.getString(R.string.backup_version_unsupported, backup.version)
            backup.version > MAX_SUPPORTED_BACKUP_VERSION -> context.getString(
                R.string.backup_version_too_new,
                backup.version,
                MAX_SUPPORTED_BACKUP_VERSION
            )
            backup.version < MAX_SUPPORTED_BACKUP_VERSION ->
                context.getString(R.string.backup_version_older, backup.version)
            else -> context.getString(R.string.backup_version_current, backup.version)
        }
        return BackupImportPreview(
            version = backup.version,
            appVersion = backup.appVersion,
            exportedAt = backup.exportedAt,
            alarmCount = importedAlarms.size,
            enabledAlarmCount = importedAlarms.count { it.isEnabled },
            invalidAlarmCount = backup.alarms.size - importedAlarms.size,
            settingsIncluded = backup.settings != null,
            privateDataCategories = privateCategories,
            riskyImportValues = riskyImportValues(context, backup.settings, importedAlarms),
            unusableMedia = unportableMediaWarnings(importedAlarms),
            compatibilityStatus = compatibility,
            canImport = canImport
        )
    }

    private fun AppSettings.applyBackup(
        s: SettingsBackup,
        // Alarms made from the template inherit what it holds, so it is
        // cleaned the same way as an imported alarm.
        forTemplate: (Alarm) -> Alarm = { it }
    ): AppSettings = copy(
        is24HourFormat = s.is24HourFormat,
        defaultSnoozeDuration = s.defaultSnoozeDuration,
        defaultGradualVolume = s.defaultGradualVolume,
        // Same media rule as an imported alarm: a file path from another
        // install can't be opened here.
        newAlarmTemplate = s.newAlarmTemplate?.toAlarmOrNull()
            ?.let { NewAlarmTemplate.encode(withoutUnportableMedia(forTemplate(it))) }
            .orEmpty(),
        // A saved photo follows that rule too. Rather than keep a name with
        // no picture behind it, the entry goes.
        savedChallengeReferences = SavedReferences.encode(
            s.savedChallengeReferences.filter {
                it.type != SavedReferenceType.PHOTO.name || isPortableMediaUri(it.value)
            }
        ),
        usePhoneSpeakers = s.usePhoneSpeakers,
        showAlarmClockIcon = s.showAlarmClockIcon,
        hideAlarmLabelsOnPublicSurfaces = s.hideAlarmLabelsOnPublicSurfaces,
        nextAlarmNotificationLeadMinutes = s.nextAlarmNotificationLeadMinutes,
        firingSnoozeChoices = s.firingSnoozeChoices,
        liveCountdownMinutes = s.liveCountdownMinutes,
        vacationModeEnabled = s.vacationModeEnabled,
        vacationStartMillis = s.vacationStartMillis,
        vacationEndMillis = s.vacationEndMillis,
        showWeatherOnDashboard = s.showWeatherOnDashboard,
        showCalendarOnDashboard = s.showCalendarOnDashboard,
        postDismissSummaryEnabled = s.postDismissSummaryEnabled,
        temperatureUnit = s.temperatureUnit,
        bedtimeEnabled = s.bedtimeEnabled,
        bedtimeHour = s.bedtimeHour,
        bedtimeMinute = s.bedtimeMinute,
        sleepGoalHours = s.sleepGoalHours,
        sleepGoalMinutes = s.sleepGoalMinutes,
        bedtimeReminderMinutes = s.bedtimeReminderMinutes,
        chronotypeAnswers = s.chronotypeAnswers,
        jetLagTargetWakeMinutes = s.jetLagTargetWakeMinutes,
        jetLagAdjustmentDays = s.jetLagAdjustmentDays,
        jetLagDirection = s.jetLagDirection,
        bedtimeDndEnabled = s.bedtimeDndEnabled,
        flipToSnoozeEnabled = s.flipToSnoozeEnabled,
        webhookEnabled = s.webhookEnabled,
        webhookUrl = s.webhookUrl,
        webhookIncludeLabel = s.webhookIncludeLabel,
        webhookSigningSecret = s.webhookSigningSecret,
        homeAssistantEnabled = s.homeAssistantEnabled,
        homeAssistantBaseUrl = s.homeAssistantBaseUrl,
        homeAssistantRingService = s.homeAssistantRingService,
        homeAssistantSnoozeService = s.homeAssistantSnoozeService,
        homeAssistantDismissService = s.homeAssistantDismissService,
        holidayAutoSkipEnabled = s.holidayAutoSkipEnabled,
        holidayCountryCode = s.holidayCountryCode,
        holidayRegionCode = s.holidayRegionCode,
        alarmEventPackages = s.alarmEventPackages,
        hueBridgeIp = s.hueBridgeIp,
        hueApiKey = s.hueApiKey,
        hueLightIds = s.hueLightIds,
        dirigeraHubIp = s.dirigeraHubIp,
        dirigeraLightIds = s.dirigeraLightIds,
        accentColor = s.accentColor,
        adaptiveDifficultyEnabled = s.adaptiveDifficultyEnabled,
        calendarAutoAlarmEnabled = s.calendarAutoAlarmEnabled,
        calendarAutoAlarmMinutesBefore = s.calendarAutoAlarmMinutesBefore,
        calendarCommuteAwareEnabled = s.calendarCommuteAwareEnabled,
        calendarCommuteBaselineMinutes = s.calendarCommuteBaselineMinutes,
        calendarCommuteWeatherExtraMinutes = s.calendarCommuteWeatherExtraMinutes,
        googleRoutesApiKey = s.googleRoutesApiKey,
        customTypingPhrases = s.customTypingPhrases,
        customPhrasesOnly = s.customPhrasesOnly,
        showMotivationalQuotes = s.showMotivationalQuotes,
        dynamicColorEnabled = s.dynamicColorEnabled,
        expressiveModeEnabled = s.expressiveModeEnabled,
        coverToSnoozeEnabled = s.coverToSnoozeEnabled,
        pocketGuardEnabled = s.pocketGuardEnabled,
        bedtimeChecklist = s.bedtimeChecklist,
        sleepSoundTimerMinutes = s.sleepSoundTimerMinutes,
        sleepSoundFadeSeconds = s.sleepSoundFadeSeconds,
        repeatMissedAlarms = s.repeatMissedAlarms,
        napDefaultMinutes = s.napDefaultMinutes,
        pauseUntilMillis = s.pauseUntilMillis,
        healthConnectEnabled = s.healthConnectEnabled,
        newsFeedUrl = s.newsFeedUrl,
        autoSilenceMinutes = s.autoSilenceMinutes,
        autoSnoozeOnTimeout = s.autoSnoozeOnTimeout,
        lowBatteryFailsafeEnabled = s.lowBatteryFailsafeEnabled,
        lowBatteryFailsafeThresholdPercent = s.lowBatteryFailsafeThresholdPercent,
        lowBatteryFailsafeWindowHours = s.lowBatteryFailsafeWindowHours,
        locationName = s.locationName,
        useManualLocation = s.useManualLocation,
        lastKnownLatitude = s.lastKnownLatitude,
        lastKnownLongitude = s.lastKnownLongitude,
        showDashboardTab = s.showDashboardTab,
        showTimerTab = s.showTimerTab,
        showWorldClockTab = s.showWorldClockTab,
        showNewsTab = s.showNewsTab,
        showRadarEmbed = s.showRadarEmbed,
        cancellationLockMinutes = s.cancellationLockMinutes,
        holdToDismissMillis = s.holdToDismissMillis,
        hueBridgeCertFingerprint = s.hueBridgeCertFingerprint,
        firingControlMode = s.firingControlMode,
        challengeBypassEnabled = s.challengeBypassEnabled,
        challengeBypassDelaySeconds = s.challengeBypassDelaySeconds,
        updateCheckEnabled = s.updateCheckEnabled,
        alarmVolumeLockEnabled = s.alarmVolumeLockEnabled,
        speakTimerNames = s.speakTimerNames,
        nextAlarmNotificationEnabled = s.nextAlarmNotificationEnabled,
        bedtimeFromNextAlarm = s.bedtimeFromNextAlarm,
        hueSunriseMaxLevel = s.hueSunriseMaxLevel,
        hueSunriseEndKelvin = s.hueSunriseEndKelvin,
        dirigeraSunriseMaxLevel = s.dirigeraSunriseMaxLevel,
        dirigeraSunriseEndKelvin = s.dirigeraSunriseEndKelvin
    )

    private suspend fun importFromJson(
        json: String,
        options: BackupImportOptions = BackupImportOptions()
    ): Result<Int> {
        return try {
            val backup = adapter.fromJson(json)
                ?: return Result.failure(Exception("Invalid backup format"))

            // Version sanity. We tolerate older backups (1/2 -> 3 with defaults
            // for missing fields, a deliberate Moshi behavior) but reject
            // anything outside the known range so a random JSON file can't be
            // mistaken for a backup and silently wipe nothing into the app.
            if (backup.version !in 1..MAX_SUPPORTED_BACKUP_VERSION) {
                return Result.failure(
                    Exception(
                        "Unsupported backup version ${backup.version}. " +
                            "This app understands versions 1-$MAX_SUPPORTED_BACKUP_VERSION."
                    )
                )
            }

            if (backup.alarms.size > MAX_IMPORT_ALARMS) {
                return Result.failure(
                    Exception(
                        "Backup contains ${backup.alarms.size} alarms, " +
                            "more than the $MAX_IMPORT_ALARMS this app will import."
                    )
                )
            }

            val importedAlarms = backup.alarms.mapNotNull { it.toAlarmOrNull() }

            // Replace used to delete every alarm and only then start inserting.
            // A crash in that window, or an import whose rows all turn out to be
            // unreadable, left the user with no alarms at all and nothing to
            // roll back to. Snapshot what is there, write the new rows over the
            // old ones, and remove only what the file no longer contains.
            val replacedIds = if (options.mode == BackupImportMode.Replace) {
                val current = repository.getAll()
                // Replacing would drop a snoozed ring that needs its challenge
                // to stop. Adding alarms leaves it alone, so only this waits.
                if (current.any { SnoozedAlarmLock.isLocked(context, it) }) {
                    return Result.failure(
                        Exception(context.getString(R.string.backup_restore_snoozed_challenge))
                    )
                }
                current.map { it.id }
            } else {
                emptyList()
            }

            // Import settings
            if (options.importSettings) {
                backup.settings?.let { s ->
                    preferencesManager.update { current ->
                        if (options.keepIntegrationsAndContacts) {
                            current.applyBackup(s)
                        } else {
                            current.applyBackup(s, forTemplate = { it.withoutContactsAndActions() })
                                .keepingIntegrationsOf(current)
                        }
                    }
                }
            }

            // v1.6.3: Make import per-alarm-resilient. The previous loop had
            // no per-alarm try/catch despite the original specification
            // claiming "individual alarm failures don't abort the batch."
            // A single corrupt alarm row (e.g. an `Uri.parse`-hostile
            // ringtone URI from a much older backup) would now fail the
            // entire import after partially saving earlier rows. Wrap each
            // save+schedule so genuine bad rows are skipped with a log
            // entry while the rest of the backup still lands.
            var count = 0
            val savedIds = mutableSetOf<Long>()
            val alarmsToSchedule = mutableListOf<Alarm>()
            for (alarm in importedAlarms) {
                try {
                    val alarmToSave = alarm.prepareForImport(options)
                    val savedId = repository.save(alarmToSave)
                    savedIds += savedId
                    val savedAlarm = alarmToSave.copy(id = savedId)
                    if (savedAlarm.isEnabled) {
                        alarmsToSchedule += savedAlarm
                    }
                    count++
                } catch (e: Exception) {
                    android.util.Log.w(
                        "BackupManager",
                        "Skipped one alarm during import",
                        e
                    )
                }
            }

            // Removals first, so a large restore never holds the old and the new
            // alarms in AlarmManager at once (there is a per-app cap).
            //
            // A file that genuinely contains no alarms clears the list, as
            // Replace should. A file whose rows all failed to parse does not:
            // that is a broken import, not an instruction to delete everything.
            val importIsUsable = count > 0 || backup.alarms.isEmpty()
            if (importIsUsable) {
                // Every row this restore wrote over keeps its id now, so it no
                // longer falls into the removal set below and nothing would
                // have torn down what the old alarm had armed. A restored
                // alarm that arrives disabled is never rescheduled either, so
                // the phone would go on ringing at the old time for an alarm
                // the list shows as off. Cancel first, unconditionally: the
                // enabled ones are rearmed a few lines down, and cancel also
                // clears the snooze tally and the guardian and wake-confirm
                // work that were keyed to that id.
                replacedIds.filter { it in savedIds }.forEach { id ->
                    try {
                        scheduler.cancel(id)
                    } catch (e: Exception) {
                        android.util.Log.w(
                            "BackupManager",
                            "Failed to disarm replaced alarm $id",
                            e
                        )
                    }
                }
                replacedIds.filterNot { it in savedIds }.forEach { id ->
                    try {
                        scheduler.cancel(id)
                        repository.deleteById(id)
                    } catch (e: Exception) {
                        android.util.Log.w(
                            "BackupManager",
                            "Failed to remove replaced alarm $id",
                            e
                        )
                    }
                }
            }

            alarmsToSchedule.forEach { alarm ->
                try {
                    scheduler.schedule(alarm)
                } catch (e: Exception) {
                    // The alarm row was saved successfully — only the schedule
                    // attempt failed. The user can re-enable it from the list.
                    android.util.Log.w(
                        "BackupManager",
                        "Saved but failed to schedule alarm ${alarm.id}",
                        e
                    )
                }
            }
            if (options.importSettings && backup.settings != null) {
                // Vacation, pause and holidays also decide when the alarms that
                // were already here ring next.
                afterRestore("reschedule the alarms already here") {
                    scheduler.rescheduleAll(forceRecalculate = true)
                }
                afterRestore("start the background checks") {
                    SettingsWork.sync(context, preferencesManager.getCurrentSettings(), "restore")
                }
            }
            // The restored settings can turn bedtime on or move it, and its
            // reminder is armed outside the alarm rows.
            afterRestore("arm the bedtime reminder") {
                BedtimeReminderScheduler.rearm(context, preferencesManager.getCurrentSettings())
            }

            val skipped = importedAlarms.size - count
            if (skipped > 0) {
                android.util.Log.w("BackupManager", "Skipped $skipped alarm(s) during import")
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** The restore itself is saved by now, so a failing [step] is logged and the rest still runs. */
    private suspend fun afterRestore(what: String, step: suspend () -> Unit) {
        try {
            step()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("BackupManager", "Restored but failed to $what", e)
        }
    }

    private fun Alarm.prepareForImport(options: BackupImportOptions): Alarm {
        // Replace means "make this device look like the file", so the alarm
        // keeps the id it had. Everything the app recorded about it, the fire
        // history, the incident log and the snooze counts, is keyed by that id
        // and reattaches. The DAO inserts with REPLACE, so writing a row that
        // is already there overwrites it rather than colliding, and the tables
        // holding that history carry no foreign key, so nothing cascades.
        //
        // Append is merging someone else's alarms into a list that already has
        // its own, where reusing an id would overwrite a live alarm. Those get
        // new rows and start their history fresh, which is correct there.
        val keepsIdentity = options.mode == BackupImportMode.Replace
        var imported = copy(
            id = if (keepsIdentity) id else 0L,
            nextTriggerTime = 0L
        )
        if (!options.keepIntegrationsAndContacts) {
            imported = imported.withoutContactsAndActions()
        }
        // Not tied to that switch. Whether this install can open a provider is
        // a fact about the device, not a question of trusting the file, and
        // the switch’s own hint tells someone restoring their own backup to
        // turn it on, which would have kept exactly the URIs that ring silent.
        imported = withoutUnportableMedia(imported)
        return if (options.importEnabledAsDisabled) {
            imported.copy(isEnabled = false)
        } else {
            imported
        }
    }
}
