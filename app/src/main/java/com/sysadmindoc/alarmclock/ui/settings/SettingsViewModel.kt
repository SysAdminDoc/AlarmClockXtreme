package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.data.backup.BackupImportOptions
import com.sysadmindoc.alarmclock.data.backup.BackupImportPreview
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.backup.BackupExportWarning
import com.sysadmindoc.alarmclock.data.backup.BackupManager
import com.sysadmindoc.alarmclock.data.backup.FossifyImportErrorKind
import com.sysadmindoc.alarmclock.data.backup.FossifyImportException
import com.sysadmindoc.alarmclock.data.backup.FossifyImportManager
import com.sysadmindoc.alarmclock.data.backup.FossifyImportPreview
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepRepository
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.local.CommuteHistoryStore
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.ChallengeAudioDuckLimits
import com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.readiness.TestAlarmProof
import com.sysadmindoc.alarmclock.data.readiness.TestAlarmProofStore
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.ProcessExit
import com.sysadmindoc.alarmclock.data.repository.ProcessExitRepository
import com.sysadmindoc.alarmclock.data.support.SupportExportFile
import com.sysadmindoc.alarmclock.data.support.SupportExportManager
import com.sysadmindoc.alarmclock.domain.AlarmMuteRiskPolicy
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.LongPressThreshold
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraClient
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraLight
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraLightsResult
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraPairResult
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraTrustStore
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantClient
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantTestResult
import com.sysadmindoc.alarmclock.integration.hue.HueBridgeClient
import com.sysadmindoc.alarmclock.integration.hue.HueConnectionResult
import com.sysadmindoc.alarmclock.integration.hue.HuePinResult
import com.sysadmindoc.alarmclock.integration.hue.HueTrustStore
import com.sysadmindoc.alarmclock.service.WebhookService
import com.sysadmindoc.alarmclock.util.AlarmAlertAccess
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission
import com.sysadmindoc.alarmclock.util.ManufacturerCompat
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import com.sysadmindoc.alarmclock.worker.SunriseLightController
import com.sysadmindoc.alarmclock.worker.SunriseLightHub
import com.sysadmindoc.alarmclock.worker.SunriseTestResult
import com.sysadmindoc.alarmclock.worker.UpdateCheckWorker
import com.sysadmindoc.alarmclock.worker.UpdateChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    // Battery optimization
    val isIgnoringBatteryOptimizations: Boolean = false,
    val needsBatteryGuidance: Boolean = false,
    val manufacturerName: String = "",
    val batteryGuidanceSteps: List<String> = emptyList(),
    val batteryGuidanceTitle: String = "",
    val batteryGuidanceUrl: String = "",
    // Device info
    val androidVersion: String = "",
    val deviceModel: String = "",
    val appVersion: String = "",
    // Webhook test result
    val webhookTestResult: String? = null,
    val webhookTestSucceeded: Boolean? = null,
    val isWebhookTesting: Boolean = false,
    // Hue test result
    val hueTestResult: String? = null,
    val hueTestSucceeded: Boolean? = null,
    val isHueTesting: Boolean = false,
    // Wake readiness
    val hasNotificationPermission: Boolean = true,
    val alarmCategoryOn: Boolean = true,
    val canScheduleExactAlarms: Boolean = true,
    val canUseFullScreenIntent: Boolean? = null,
    val alarmMutedByDnd: Boolean = false,
    val hasLocalNetworkPermission: Boolean = true,
    val guardianReadiness: GuardianReadiness = GuardianReadiness(
        enabledAlarmCount = 0,
        smsPath = GuardianSmsPath.INACTIVE,
        hasSendSmsPermission = false,
        hasCallPhonePermission = false
    ),
    // v1.11.3 (roadmap N3): App Standby bucket awareness. UsageStatsManager
    // returns one of STANDBY_BUCKET_ACTIVE / WORKING_SET / FREQUENT / RARE /
    // RESTRICTED on API 28+. ACTIVE and WORKING_SET are the alarm-friendly
    // states; FREQUENT and worse mean Android is throttling our background
    // work, which can delay or drop the alarm-schedule path. UNKNOWN (-1)
    // means the API isn't available on this device or returned no data —
    // we surface a generic "Standby bucket unknown" in that case.
    val appStandbyBucket: Int = AppStandbyBucket.UNKNOWN,
    val testAlarmProof: TestAlarmProof = TestAlarmProof(),
    val healthConnectSleepSummary: HealthConnectSleepSummary = HealthConnectSleepSummary(),
    val incidentTimeline: SettingsIncidentTimelineState = SettingsIncidentTimelineState(),
    /** Android's own record of why the process ended, newest first (Android 11+). */
    val processExits: List<ProcessExit> = emptyList(),
    /** Stored Keystore-encrypted integration secrets that cannot decrypt on this device. */
    val undecryptableSecrets: Set<EncryptedSecretKind> = emptySet()
)

object AppStandbyBucket {
    const val UNKNOWN: Int = -1
    /** True when the bucket actively throttles alarm scheduling. */
    fun isDegraded(bucket: Int): Boolean = bucket >= 30  // FREQUENT == 30
}

data class SettingsIncidentTimelineState(
    val recentCount: Int = 0,
    val latestType: String? = null,
    val latestStatus: String? = null,
    val latestReason: String? = null,
    val latestEventAt: Long? = null,
    val latestElapsedMs: Long? = null,
    val latestIsDegraded: Boolean = false
) {
    val hasIncidents: Boolean
        get() = recentCount > 0

    companion object {
        fun from(events: List<AlarmIncidentEvent>): SettingsIncidentTimelineState {
            val sanitized = events.map { it.sanitized() }
            val notable = sanitized.firstOrNull { it.isNotable() }
            val latest = notable ?: sanitized.firstOrNull()
            return SettingsIncidentTimelineState(
                recentCount = sanitized.size,
                latestType = latest?.type,
                latestStatus = latest?.status,
                latestReason = latest?.reasonCode,
                latestEventAt = latest?.eventAt,
                latestElapsedMs = latest?.elapsedMs,
                latestIsDegraded = notable != null
            )
        }

        private fun AlarmIncidentEvent.isNotable(): Boolean {
            if (status == AlarmIncidentEvent.STATUS_FAILED ||
                status == AlarmIncidentEvent.STATUS_SKIPPED
            ) {
                return true
            }
            return type == AlarmIncidentEvent.TYPE_AUTO_SILENCE ||
                reasonCode.contains("FALLBACK") ||
                reasonCode.contains("MISSING") ||
                reasonCode.contains("BLOCKED")
        }
    }
}

/** Pairing and light picking for the IKEA DIRIGERA card. */
data class DirigeraUiState(
    val isBusy: Boolean = false,
    /** The hub handed out a pairing code and is waiting for its button. */
    val waitingForButton: Boolean = false,
    val message: String? = null,
    val succeeded: Boolean? = null,
    val lights: List<DirigeraLight> = emptyList(),
    val lightsLoaded: Boolean = false
)

/** A "Test sunrise" run on one hub's lamps. */
data class SunriseTestUiState(
    val isRunning: Boolean = false,
    val message: String? = null,
    val succeeded: Boolean? = null
)

/** What "Check now" is doing. The answer itself is in the settings, with its time. */
enum class UpdateCheckUiState { IDLE, CHECKING, NO_ANSWER }

data class HomeAssistantTestUiState(
    val isRunning: Boolean = false,
    val message: String? = null,
    val succeeded: Boolean? = null
)

/** Something Settings cleared at once, and how to put it back exactly. */
class SettingsUndo(@StringRes val messageRes: Int, internal val restore: suspend () -> Unit)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    application: Application,
    private val preferencesManager: PreferencesManager,
    private val alarmScheduler: AlarmScheduler,
    private val backupManager: BackupManager,
    private val webhookService: WebhookService,
    private val homeAssistantClient: HomeAssistantClient,
    private val healthConnectSleepRepository: HealthConnectSleepRepository,
    private val supportExportManager: SupportExportManager,
    private val alarmRepository: AlarmRepository,
    private val alarmIncidentRepository: AlarmIncidentRepository,
    private val processExitRepository: ProcessExitRepository,
    private val hueBridgeClient: HueBridgeClient,
    private val hueTrustStore: HueTrustStore,
    private val dirigeraClient: DirigeraClient,
    private val dirigeraTrustStore: DirigeraTrustStore,
    private val commuteHistoryStore: CommuteHistoryStore,
    private val fossifyImportManager: FossifyImportManager,
    private val sunriseLightController: SunriseLightController,
    private val updateChecker: UpdateChecker
) : AndroidViewModel(application) {
    /** For strings that end up in UI state built here rather than on screen. */
    private val appContext: android.content.Context get() = getApplication()


    private val _batteryState = MutableStateFlow(
        BatteryState(
            isIgnoring = ManufacturerCompat.isIgnoringBatteryOptimizations(application),
            needsGuidance = ManufacturerCompat.needsBatteryGuidance()
        )
    )
    private val _webhookTestState = MutableStateFlow(IntegrationTestState())
    private val _homeAssistantTestState = MutableStateFlow(IntegrationTestState())
    val homeAssistantTestState: StateFlow<HomeAssistantTestUiState> = _homeAssistantTestState
        .map { HomeAssistantTestUiState(isRunning = it.isRunning, message = it.message, succeeded = it.succeeded) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeAssistantTestUiState())
    private val _hueTestState = MutableStateFlow(IntegrationTestState())
    private val _dirigeraState = MutableStateFlow(DirigeraUiState())
    val dirigeraState: StateFlow<DirigeraUiState> = _dirigeraState.asStateFlow()
    private val _sunriseTests = MutableStateFlow<Map<SunriseLightHub, SunriseTestUiState>>(emptyMap())
    val sunriseTests: StateFlow<Map<SunriseLightHub, SunriseTestUiState>> = _sunriseTests.asStateFlow()
    private val _wakeReadinessState = MutableStateFlow(WakeReadinessState.from(application))
    private val _healthConnectSleepState = MutableStateFlow(HealthConnectSleepSummary())

    /**
     * True once a permission request came back without sleep access. Health
     * Connect stops showing its screen after the user says no, so from then
     * on the card sends them to Health Connect itself instead of a request
     * that would return at once (#72).
     */
    private val _healthConnectRequestUnanswered = MutableStateFlow(false)
    val healthConnectRequestUnanswered: StateFlow<Boolean> = _healthConnectRequestUnanswered.asStateFlow()

    private val incidentTimelineState = alarmIncidentRepository.observeRecent(limit = 10)
        .map { SettingsIncidentTimelineState.from(it) }
        .catch { emit(SettingsIncidentTimelineState()) }

    private val guardianAlarmCountState = alarmRepository.observeAll()
        .map { alarms -> alarms.count { it.isEnabled && it.guardianEnabled } }
        .distinctUntilChanged()
        .catch { emit(0) }

    // Android's exit record can't change while this process is alive, so only the
    // incident log it's matched against can move the outcomes (Clear history included).
    private val processExitState = alarmIncidentRepository.observeRecent(limit = 1)
        .map { processExitRepository.recentExits() }
        .catch { emit(emptyList()) }

    private val processExitAndSecretState = combine(
        processExitState,
        preferencesManager.undecryptableSecrets.catch { emit(emptySet()) }
    ) { exits, undecryptable -> exits to undecryptable }

    private val auxiliaryState = combine(
        _wakeReadinessState,
        _healthConnectSleepState,
        incidentTimelineState,
        guardianAlarmCountState,
        processExitAndSecretState
    ) { wakeReadiness, healthConnectSleep, incidentTimeline, guardianAlarmCount, (processExits, undecryptableSecrets) ->
        SettingsAuxiliaryState(
            wakeReadiness,
            healthConnectSleep,
            incidentTimeline,
            guardianAlarmCount,
            processExits,
            undecryptableSecrets
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesManager.settings,
        _batteryState,
        _webhookTestState,
        _hueTestState,
        auxiliaryState
    ) { settings, battery, webhookState, hueState, auxiliary ->
        val wakeReadiness = auxiliary.wakeReadiness
        val guidance = ManufacturerCompat.getGuidance()
        SettingsUiState(
            settings = settings,
            isIgnoringBatteryOptimizations = battery.isIgnoring,
            needsBatteryGuidance = battery.needsGuidance,
            manufacturerName = guidance?.manufacturer ?: Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            batteryGuidanceSteps = guidance?.stepRes
                ?.map { getApplication<Application>().getString(it) }
                ?: emptyList(),
            batteryGuidanceTitle = guidance?.let { getApplication<Application>().getString(it.titleRes) }.orEmpty(),
            batteryGuidanceUrl = guidance?.dontKillMyAppUrl ?: "",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            appVersion = BuildConfig.VERSION_NAME,
            webhookTestResult = webhookState.message,
            webhookTestSucceeded = webhookState.succeeded,
            isWebhookTesting = webhookState.isRunning,
            hueTestResult = hueState.message,
            hueTestSucceeded = hueState.succeeded,
            isHueTesting = hueState.isRunning,
            hasNotificationPermission = wakeReadiness.hasNotificationPermission,
            alarmCategoryOn = wakeReadiness.alarmCategoryOn,
            canScheduleExactAlarms = wakeReadiness.canScheduleExactAlarms,
            canUseFullScreenIntent = wakeReadiness.canUseFullScreenIntent,
            hasLocalNetworkPermission = wakeReadiness.hasLocalNetworkPermission,
            alarmMutedByDnd = wakeReadiness.alarmMutedByDnd,
            guardianReadiness = GuardianEscalationPolicy.readiness(
                canText = GuardianEscalationPolicy.canText(appContext),
                enabledAlarmCount = auxiliary.guardianAlarmCount,
                hasSendSmsPermission = wakeReadiness.hasSendSmsPermission,
                hasCallPhonePermission = wakeReadiness.hasCallPhonePermission
            ),
            appStandbyBucket = wakeReadiness.appStandbyBucket,
            testAlarmProof = wakeReadiness.testAlarmProof,
            healthConnectSleepSummary = auxiliary.healthConnectSleep,
            incidentTimeline = auxiliary.incidentTimeline,
            processExits = auxiliary.processExits,
            undecryptableSecrets = auxiliary.undecryptableSecrets
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    private val _pendingUndo = MutableStateFlow<SettingsUndo?>(null)

    /** The last thing cleared here, on offer until its message goes away. */
    val pendingUndo: StateFlow<SettingsUndo?> = _pendingUndo.asStateFlow()

    init {
        refreshHealthConnectSleep()
    }

    fun undo(cleared: SettingsUndo) {
        undoShown(cleared)
        viewModelScope.launch {
            // Leaving Settings right after Undo must not stop the data going back.
            withContext(NonCancellable) {
                runCatching { cleared.restore() }
                    // Still in memory, so offer Undo again.
                    .onFailure { _pendingUndo.value = cleared }
            }
        }
    }

    fun undoShown(cleared: SettingsUndo) {
        _pendingUndo.compareAndSet(cleared, null)
    }

    fun requestBatteryExemption() {
        val context = getApplication<Application>()
        ManufacturerCompat.openBatterySettings(context)
    }

    fun refreshWakeReadiness() {
        val context = getApplication<Application>()
        _batteryState.value = BatteryState(
            isIgnoring = ManufacturerCompat.isIgnoringBatteryOptimizations(context),
            needsGuidance = ManufacturerCompat.needsBatteryGuidance()
        )
        _wakeReadinessState.value = WakeReadinessState.from(context)
    }

    // v1.2.0 personalization — these settings exist in PreferencesManager but
    // had no UI surface until this audit pass. Setters live alongside the
    // existing toggle helpers so the SettingsScreen call-site stays uniform.
    fun toggleShowMotivationalQuotes(enabled: Boolean) =
        updateSettings { it.copy(showMotivationalQuotes = enabled) }
    fun toggleAdaptiveDifficulty(enabled: Boolean) =
        updateSettings { it.copy(adaptiveDifficultyEnabled = enabled) }
    fun updateAccentColor(hex: String) {
        // Defensive: only persist a value that parses cleanly so a corrupt
        // input can't blank-out the entire theme.
        val sanitised = hex.trim()
        val parses = runCatching { android.graphics.Color.parseColor(sanitised) }.isSuccess
        if (parses && sanitised.startsWith("#")) {
            updateSettings { it.copy(accentColor = sanitised) }
        }
    }
    fun updateCustomTypingPhrases(phrases: String) =
        updateSettings { it.copy(customTypingPhrases = phrases) }
    fun updateCustomPhrasesOnly(enabled: Boolean) =
        updateSettings { it.copy(customPhrasesOnly = enabled) }

    // v1.4.0 personalization + wake-up settings
    fun toggleDynamicColor(enabled: Boolean) =
        updateSettings { it.copy(dynamicColorEnabled = enabled) }
    fun toggleExpressiveMode(enabled: Boolean) =
        updateSettings { it.copy(expressiveModeEnabled = enabled) }
    fun toggleReduceMotionAndFlashing(enabled: Boolean) =
        updateSettings { it.copy(reduceMotionAndFlashing = enabled) }
    fun toggleCoverToSnooze(enabled: Boolean) =
        updateSettings { it.copy(coverToSnoozeEnabled = enabled) }
    fun togglePocketGuard(enabled: Boolean) =
        updateSettings { it.copy(pocketGuardEnabled = enabled) }
    fun toggleRepeatMissed(enabled: Boolean) =
        updateSettings { it.copy(repeatMissedAlarms = enabled) }
    fun updateCancellationLockMinutes(minutes: Int) =
        updateSettings { it.copy(cancellationLockMinutes = minutes.coerceIn(0, 120)) }
    fun updateHoldToDismissMillis(millis: Int) =
        updateSettings { it.copy(holdToDismissMillis = LongPressThreshold.coerceMillis(millis)) }
    fun updateFiringControlMode(mode: String) =
        updateSettings { it.copy(firingControlMode = mode) }
    fun updateChallengeBypassEnabled(enabled: Boolean) =
        updateSettings { it.copy(challengeBypassEnabled = enabled) }
    fun updateChallengeBypassDelay(seconds: Int) =
        updateSettings { it.copy(challengeBypassDelaySeconds = seconds) }
    fun updateChallengeAudioDuckingEnabled(enabled: Boolean) =
        updateSettings { it.copy(challengeAudioDuckingEnabled = enabled) }
    fun updateChallengeAudioDuckPercent(percent: Int) =
        updateSettings {
            it.copy(
                challengeAudioDuckPercent = percent.coerceIn(
                    ChallengeAudioDuckLimits.MIN_PERCENT,
                    ChallengeAudioDuckLimits.MAX_PERCENT
                )
            )
        }
    fun updateChallengeAudioIdleResumeSeconds(seconds: Int) =
        updateSettings {
            it.copy(
                challengeAudioIdleResumeSeconds = seconds.coerceIn(
                    0,
                    ChallengeAudioDuckLimits.MAX_IDLE_RESUME_SECONDS
                )
            )
        }
    fun toggleOnCallMode(enabled: Boolean) =
        updateSettings { it.copy(onCallModeEnabled = enabled) }
    fun updateBedtimeChecklist(items: String) =
        updateSettings { it.copy(bedtimeChecklist = items) }

    // v1.7.1: Bottom-nav visibility toggles
    fun toggleShowDashboardTab(enabled: Boolean) =
        updateSettings { it.copy(showDashboardTab = enabled) }
    fun toggleShowTimerTab(enabled: Boolean) =
        updateSettings { it.copy(showTimerTab = enabled) }
    fun toggleShowWorldClockTab(enabled: Boolean) =
        updateSettings { it.copy(showWorldClockTab = enabled) }
    // v1.8.0
    fun toggleShowNewsTab(enabled: Boolean) =
        updateSettings { it.copy(showNewsTab = enabled) }
    fun toggleShowRadarEmbed(enabled: Boolean) =
        updateSettings { it.copy(showRadarEmbed = enabled) }

    fun toggle24Hour(enabled: Boolean) = updateSettings { it.copy(is24HourFormat = enabled) }
    fun togglePhoneSpeakers(enabled: Boolean) = updateSettings { it.copy(usePhoneSpeakers = enabled) }
    fun toggleAlarmVolumeLock(enabled: Boolean) = updateSettings { it.copy(alarmVolumeLockEnabled = enabled) }
    fun toggleSpeakTimerNames(enabled: Boolean) = updateSettings { it.copy(speakTimerNames = enabled) }
    fun toggleAlarmClockIcon(enabled: Boolean) =
        updateSettingsAndReschedule { it.copy(showAlarmClockIcon = enabled) }
    fun toggleHideAlarmLabelsOnPublicSurfaces(enabled: Boolean) =
        updateSettings { it.copy(hideAlarmLabelsOnPublicSurfaces = enabled) }
    /** Choosing a lead time also turns the notification back on. */
    fun updateNextAlarmNotificationLead(minutes: Int) = updateSettings {
        it.copy(nextAlarmNotificationLeadMinutes = minutes, nextAlarmNotificationEnabled = true)
    }

    /** Hides the next-alarm notification. The lead time is kept for when it comes back. */
    fun turnOffNextAlarmNotification() =
        updateSettings { it.copy(nextAlarmNotificationEnabled = false) }

    /** How long before the alarm the next-alarm notification turns into a live countdown; 0 is off (#83). */
    fun updateLiveCountdown(minutes: Int) = updateSettings { it.copy(liveCountdownMinutes = minutes) }
    fun updateDefaultSnooze(minutes: Int) = updateSettings { it.copy(defaultSnoozeDuration = minutes) }

    /** Adds [minutes] to the ringing screen's snooze choices, or takes it off. */
    fun toggleFiringSnoozeChoice(minutes: Int) = updateSettings { settings ->
        val current = SnoozeLength.decodeFiringChoices(settings.firingSnoozeChoices)
        val next = if (minutes in current) current - minutes else current + minutes
        settings.copy(firingSnoozeChoices = SnoozeLength.encodeFiringChoices(next))
    }
    fun updateDefaultGradualVolume(seconds: Int) = updateSettings { it.copy(defaultGradualVolume = seconds) }

    /**
     * Clears the saved setup new alarms start from and hands back what it
     * was, so the screen can offer Undo. The template's photo stays on disk
     * until the next save replaces or drops it, so Undo gets it back too.
     */
    fun clearNewAlarmTemplate(onCleared: (String) -> Unit) {
        viewModelScope.launch {
            var previous = ""
            preferencesManager.update {
                previous = it.newAlarmTemplate
                it.copy(newAlarmTemplate = "")
            }
            if (previous.isNotEmpty()) onCleared(previous)
        }
    }

    fun restoreNewAlarmTemplate(json: String) {
        if (json.isNotEmpty()) updateSettings { it.copy(newAlarmTemplate = json) }
    }

    fun toggleShowWeather(enabled: Boolean) = updateSettings { it.copy(showWeatherOnDashboard = enabled) }
    fun toggleShowCalendar(enabled: Boolean) = updateSettings { it.copy(showCalendarOnDashboard = enabled) }
    fun togglePostDismissSummary(enabled: Boolean) =
        updateSettings { it.copy(postDismissSummaryEnabled = enabled) }
    fun toggleCalendarAutoAlarm(enabled: Boolean) = updateCalendarAutoAlarmSettings {
        it.copy(calendarAutoAlarmEnabled = enabled)
    }
    fun updateCalendarAutoAlarmMinutes(minutes: Int) = updateCalendarAutoAlarmSettings {
        it.copy(calendarAutoAlarmMinutesBefore = minutes.coerceIn(0, 720))
    }
    fun toggleCalendarCommuteAware(enabled: Boolean) = updateCalendarAutoAlarmSettings {
        it.copy(calendarCommuteAwareEnabled = enabled)
    }
    fun updateCalendarCommuteBaselineMinutes(minutes: Int) = updateCalendarAutoAlarmSettings {
        it.copy(calendarCommuteBaselineMinutes = minutes.coerceIn(0, 240))
    }
    fun updateCalendarCommuteWeatherExtraMinutes(minutes: Int) = updateCalendarAutoAlarmSettings {
        it.copy(calendarCommuteWeatherExtraMinutes = minutes.coerceIn(0, 120))
    }
    fun clearLearnedCommuteHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val cleared = commuteHistoryStore.clear()
            if (cleared.isNotEmpty()) {
                _pendingUndo.value = SettingsUndo(R.string.settings_commute_history_cleared) {
                    withContext(Dispatchers.IO) { commuteHistoryStore.restore(cleared) }
                }
            }
        }
    }
    fun updateGoogleRoutesApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            viewModelScope.launch {
                preferencesManager.clearSecret(
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.GOOGLE_ROUTES_API_KEY
                )
            }
        }
        updateCalendarAutoAlarmSettings {
            it.copy(googleRoutesApiKey = trimmed)
        }
    }
    fun updateAutoSilence(minutes: Int) = updateSettings { it.copy(autoSilenceMinutes = minutes) }
    fun toggleAutoSnoozeOnTimeout(enabled: Boolean) = updateSettings {
        it.copy(autoSnoozeOnTimeout = enabled)
    }
    fun toggleLowBatteryFailsafe(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.update { it.copy(lowBatteryFailsafeEnabled = enabled) }
            com.sysadmindoc.alarmclock.worker.LowBatteryFailsafeWorker.syncSchedule(appContext, enabled)
        }
    }
    fun updateLowBatteryFailsafeThreshold(percent: Int) = updateSettings {
        it.copy(lowBatteryFailsafeThresholdPercent = percent.coerceIn(5, 50))
    }
    fun updateLowBatteryFailsafeWindowHours(hours: Int) = updateSettings {
        it.copy(lowBatteryFailsafeWindowHours = hours.coerceIn(1, 24))
    }
    fun toggleTemperatureUnit() = updateSettings {
        it.copy(temperatureUnit = if (it.temperatureUnit == "fahrenheit") "celsius" else "fahrenheit")
    }
    // F2
    fun toggleFlipToSnooze(enabled: Boolean) = updateSettings { it.copy(flipToSnoozeEnabled = enabled) }
    // F11: Webhooks
    fun toggleWebhook(enabled: Boolean) = updateSettings { it.copy(webhookEnabled = enabled) }
    fun updateWebhookUrl(url: String) = updateSettings { it.copy(webhookUrl = url) }
    fun toggleWebhookLabelSharing(enabled: Boolean) = updateSettings { it.copy(webhookIncludeLabel = enabled) }
    fun updateWebhookSigningSecret(secret: String) {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) {
            viewModelScope.launch {
                preferencesManager.clearSecret(
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.WEBHOOK_SIGNING_SECRET
                )
            }
        }
        updateSettings {
            it.copy(webhookSigningSecret = trimmed)
        }
    }
    fun testWebhook() {
        viewModelScope.launch(Dispatchers.IO) {
            _webhookTestState.value = IntegrationTestState(
                message = appContext.getString(R.string.settings_checking_webhook_endpoint),
                isRunning = true
            )
            val settings = preferencesManager.getCurrentSettings()
            val url = settings.webhookUrl
            val result = when {
                url.isBlank() -> appContext.getString(R.string.settings_webhook_failed_add_an_https_url)
                !webhookService.isAllowedUrl(url) && url.trim().startsWith("http://", ignoreCase = true) ->
                    appContext.getString(R.string.settings_webhook_failed_use_https_cleartext_http)
                !webhookService.isAllowedUrl(url) -> appContext.getString(R.string.settings_webhook_failed_enter_a_valid_https)
                LocalNetworkPermission.requiresPermissionForUrl(url) &&
                    !LocalNetworkPermission.isGranted(getApplication()) ->
                    appContext.getString(R.string.settings_webhook_failed_allow_local_network_access)
                webhookService.test(
                    url = url,
                    includeLabel = settings.webhookIncludeLabel,
                    signingSecret = settings.webhookSigningSecret
                ) -> appContext.getString(R.string.settings_webhook_ok)
                else -> appContext.getString(R.string.settings_webhook_failed_endpoint_did_not_return)
            }
            val webhookOk = result == appContext.getString(R.string.settings_webhook_ok)
            _webhookTestState.value =
                IntegrationTestState(message = result, isRunning = false, succeeded = webhookOk)
            kotlinx.coroutines.delay(4000)
            if (_webhookTestState.value.message == result) {
                _webhookTestState.value = IntegrationTestState()
            }
        }
    }
    // Home Assistant REST action target
    fun toggleHomeAssistant(enabled: Boolean) =
        updateSettings { it.copy(homeAssistantEnabled = enabled) }
    fun updateHomeAssistantBaseUrl(url: String) =
        updateHomeAssistant { it.copy(homeAssistantBaseUrl = url) }
    fun updateHomeAssistantAccessToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            viewModelScope.launch {
                preferencesManager.clearSecret(EncryptedSecretKind.HOME_ASSISTANT_TOKEN)
            }
        }
        updateHomeAssistant { it.copy(homeAssistantAccessToken = trimmed) }
    }
    fun updateHomeAssistantRingService(service: String) =
        updateHomeAssistant { it.copy(homeAssistantRingService = service) }
    fun updateHomeAssistantSnoozeService(service: String) =
        updateHomeAssistant { it.copy(homeAssistantSnoozeService = service) }
    fun updateHomeAssistantDismissService(service: String) =
        updateHomeAssistant { it.copy(homeAssistantDismissService = service) }

    /** A failed test's message stays up until something it could be about changes. */
    private fun updateHomeAssistant(change: (AppSettings) -> AppSettings) {
        if (!_homeAssistantTestState.value.isRunning) _homeAssistantTestState.value = IntegrationTestState()
        updateSettings(change)
    }
    fun updateAlarmEventPackages(packages: String) =
        updateSettings { it.copy(alarmEventPackages = packages) }
    fun testHomeAssistant() {
        viewModelScope.launch(Dispatchers.IO) {
            _homeAssistantTestState.value = IntegrationTestState(
                message = appContext.getString(R.string.settings_ha_checking),
                isRunning = true
            )
            val settings = preferencesManager.getCurrentSettings()
            val services = listOf(
                settings.homeAssistantRingService,
                settings.homeAssistantSnoozeService,
                settings.homeAssistantDismissService
            )
            val outcome = homeAssistantClient.testConnection(
                rawBaseUrl = settings.homeAssistantBaseUrl,
                rawToken = settings.homeAssistantAccessToken,
                services = services
            )
            val succeeded = outcome == HomeAssistantTestResult.Success
            val message = when {
                !succeeded -> homeAssistantResultText(appContext, outcome)
                services.all { it.isBlank() } -> appContext.getString(R.string.settings_ha_ok)
                else -> appContext.getString(R.string.settings_ha_ok_services)
            }
            _homeAssistantTestState.value = IntegrationTestState(
                message = message,
                isRunning = false,
                succeeded = succeeded
            )
            // What went wrong stays up: it takes longer to read, and names what to fix.
            if (!succeeded) return@launch
            kotlinx.coroutines.delay(5000)
            if (_homeAssistantTestState.value.message == message) {
                _homeAssistantTestState.value = IntegrationTestState()
            }
        }
    }
    // F13: Holidays
    fun toggleHolidayAutoSkip(enabled: Boolean) =
        updateSettingsAndReschedule { it.copy(holidayAutoSkipEnabled = enabled) }
    fun updateHolidayCountryCode(code: String) = updateSettingsAndReschedule { it.withHolidayCountry(code) }
    fun updateHolidayRegionCode(code: String) = updateSettingsAndReschedule {
        it.copy(holidayRegionCode = code.trim().uppercase(Locale.US))
    }
    // F15: Hue
    fun updateHueBridgeIp(ip: String) = updateSettings { it.copy(hueBridgeIp = ip.trim()) }
    fun updateHueApiKey(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            viewModelScope.launch {
                preferencesManager.clearSecret(
                    com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.HUE_API_KEY
                )
            }
        }
        updateSettings { it.copy(hueApiKey = trimmed) }
    }
    fun updateHueLightIds(ids: String) = updateSettings { it.copy(hueLightIds = ids.trim()) }
    fun clearHueCertificatePin() {
        viewModelScope.launch {
            var forgotten = ""
            preferencesManager.update {
                forgotten = it.hueBridgeCertFingerprint
                it.copy(hueBridgeCertFingerprint = "")
            }
            if (forgotten.isNotEmpty()) {
                _pendingUndo.value = SettingsUndo(R.string.settings_hue_forgotten) {
                    preferencesManager.update { it.copy(hueBridgeCertFingerprint = forgotten) }
                }
            }
        }
    }
    fun testHue() {
        viewModelScope.launch(Dispatchers.IO) {
            _hueTestState.value = IntegrationTestState(
                message = appContext.getString(R.string.settings_checking_hue_bridge),
                isRunning = true
            )
            val settings = preferencesManager.getCurrentSettings()
            if (LocalNetworkPermission.isRuntimeRequired() &&
                !LocalNetworkPermission.isGranted(getApplication())
            ) {
                val result = appContext.getString(R.string.settings_hue_needs_local_network)
                _hueTestState.value =
                    IntegrationTestState(message = result, isRunning = false, succeeded = false)
                kotlinx.coroutines.delay(4000)
                if (_hueTestState.value.message == result) {
                    _hueTestState.value = IntegrationTestState()
                }
                return@launch
            }
            val connection = hueBridgeClient.testConnection(
                rawBridgeHost = settings.hueBridgeIp,
                rawApiKey = settings.hueApiKey,
                pinnedFingerprint = settings.hueBridgeCertFingerprint
            )
            var hueReachable = false
            val result = when (connection) {
                is HueConnectionResult.V2Reachable -> when (
                    val pin = hueTrustStore.rememberFirstUse(connection.observedFingerprint)
                ) {
                    is HuePinResult.Accepted -> {
                        hueReachable = true
                        if (pin.newlyPinned) {
                            appContext.getString(R.string.settings_hue_reachable_certificate_saved)
                        } else {
                            appContext.getString(R.string.settings_hue_reachable)
                        }
                    }
                    is HuePinResult.Changed ->
                        appContext.getString(R.string.settings_hue_certificate_changed_verify_the_bridge)
                    HuePinResult.Invalid -> appContext.getString(R.string.settings_hue_bridge_returned_an_invalid_certificate)
                }
                is HueConnectionResult.CertificateChanged ->
                    appContext.getString(R.string.settings_hue_certificate_changed_verify_the_bridge)
                HueConnectionResult.InvalidConfiguration ->
                    appContext.getString(R.string.settings_hue_bridge_not_checked_enter_a)
                is HueConnectionResult.Unreachable ->
                    appContext.getString(R.string.settings_hue_bridge_not_found_check_the)
            }
            _hueTestState.value =
                IntegrationTestState(message = result, isRunning = false, succeeded = hueReachable)
            kotlinx.coroutines.delay(4000)
            if (_hueTestState.value.message == result) {
                _hueTestState.value = IntegrationTestState()
            }
        }
    }

    // IKEA DIRIGERA. Changing the address keeps the pairing: if it now points
    // at a different hub, the certificate pin says so on the next call.
    fun updateDirigeraHubIp(ip: String) = updateSettings { it.copy(dirigeraHubIp = ip.trim()) }

    fun pairDirigera() {
        if (_dirigeraState.value.isBusy) return
        _dirigeraState.update {
            it.copy(
                isBusy = true,
                waitingForButton = false,
                message = appContext.getString(R.string.settings_dirigera_connecting),
                succeeded = null
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (!LocalNetworkPermission.isGranted(appContext)) {
                finishDirigera(R.string.settings_dirigera_needs_local_network, succeeded = false)
                return@launch
            }
            val settings = preferencesManager.getCurrentSettings()
            val result = dirigeraClient.pair(
                rawHost = settings.dirigeraHubIp,
                session = dirigeraClient.openSession(settings.dirigeraCertFingerprint),
                clientName = DirigeraClient.CLIENT_NAME,
                onPressButton = {
                    _dirigeraState.update {
                        it.copy(
                            waitingForButton = true,
                            message = appContext.getString(R.string.settings_dirigera_press_button)
                        )
                    }
                }
            )
            when (result) {
                is DirigeraPairResult.Paired -> {
                    when (result.observedFingerprint?.let { dirigeraTrustStore.rememberFirstUse(it) }) {
                        is HuePinResult.Accepted -> {
                            preferencesManager.update { it.copy(dirigeraAccessToken = result.accessToken) }
                            loadDirigeraLightsNow(R.string.settings_dirigera_paired)
                        }
                        is HuePinResult.Changed ->
                            finishDirigera(R.string.settings_dirigera_cert_changed, succeeded = false)
                        else -> finishDirigera(R.string.settings_dirigera_unreachable, succeeded = false)
                    }
                }
                DirigeraPairResult.ButtonNotPressed ->
                    finishDirigera(R.string.settings_dirigera_button_timeout, succeeded = false)
                is DirigeraPairResult.CertificateChanged ->
                    finishDirigera(R.string.settings_dirigera_cert_changed, succeeded = false)
                DirigeraPairResult.InvalidHost ->
                    finishDirigera(R.string.settings_dirigera_ip_not_local, succeeded = false)
                is DirigeraPairResult.Failed ->
                    finishDirigera(R.string.settings_dirigera_unreachable, succeeded = false)
            }
        }
    }

    fun loadDirigeraLights() {
        if (_dirigeraState.value.isBusy) return
        _dirigeraState.update { it.copy(isBusy = true) }
        viewModelScope.launch(Dispatchers.IO) { loadDirigeraLightsNow() }
    }

    private suspend fun loadDirigeraLightsNow(@StringRes successMessage: Int? = null) {
        if (!LocalNetworkPermission.isGranted(appContext)) {
            finishDirigera(R.string.settings_dirigera_needs_local_network, succeeded = false)
            return
        }
        val settings = preferencesManager.getCurrentSettings()
        val result = dirigeraClient.listLights(
            settings.dirigeraHubIp,
            settings.dirigeraAccessToken,
            dirigeraClient.openSession(settings.dirigeraCertFingerprint)
        )
        when (result) {
            is DirigeraLightsResult.Loaded -> {
                when (result.observedFingerprint?.let { dirigeraTrustStore.rememberFirstUse(it) }) {
                    is HuePinResult.Accepted -> Unit
                    is HuePinResult.Changed -> {
                        finishDirigera(R.string.settings_dirigera_cert_changed, succeeded = false)
                        return
                    }
                    else -> {
                        finishDirigera(R.string.settings_dirigera_lights_failed, succeeded = false)
                        return
                    }
                }
                val empty = result.lights.isEmpty()
                _dirigeraState.update {
                    it.copy(
                        isBusy = false,
                        waitingForButton = false,
                        lights = result.lights,
                        lightsLoaded = true,
                        message = when {
                            empty -> appContext.getString(R.string.settings_dirigera_no_lights)
                            successMessage != null -> appContext.getString(successMessage)
                            else -> null
                        },
                        succeeded = if (empty) false else successMessage?.let { true }
                    )
                }
            }
            DirigeraLightsResult.Unauthorized ->
                finishDirigera(R.string.settings_dirigera_unauthorized, succeeded = false)
            is DirigeraLightsResult.CertificateChanged ->
                finishDirigera(R.string.settings_dirigera_cert_changed, succeeded = false)
            is DirigeraLightsResult.Failed ->
                finishDirigera(R.string.settings_dirigera_lights_failed, succeeded = false)
        }
    }

    private fun finishDirigera(@StringRes message: Int, succeeded: Boolean) {
        _dirigeraState.update {
            it.copy(
                isBusy = false,
                waitingForButton = false,
                message = appContext.getString(message),
                succeeded = succeeded
            )
        }
    }

    fun updateSunriseMaxLevel(hub: SunriseLightHub, level: Int) = updateSettings {
        when (hub) {
            SunriseLightHub.HUE -> it.copy(hueSunriseMaxLevel = level)
            SunriseLightHub.DIRIGERA -> it.copy(dirigeraSunriseMaxLevel = level)
        }
    }

    fun updateSunriseEndKelvin(hub: SunriseLightHub, kelvin: Int) = updateSettings {
        when (hub) {
            SunriseLightHub.HUE -> it.copy(hueSunriseEndKelvin = kelvin)
            SunriseLightHub.DIRIGERA -> it.copy(dirigeraSunriseEndKelvin = kelvin)
        }
    }

    /**
     * Fades [hub]'s picked lamps up to the look set for it over half a
     * minute, then puts them back, and says plainly what stood in the way
     * when it couldn't (#63).
     */
    fun testSunrise(hub: SunriseLightHub) {
        if (_sunriseTests.value[hub]?.isRunning == true) return
        _sunriseTests.update {
            it + (hub to SunriseTestUiState(isRunning = true, message = appContext.getString(R.string.settings_sunrise_testing)))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = sunriseLightController.testSunrise(preferencesManager.getCurrentSettings(), hub)
            val done = when (result) {
                SunriseTestResult.Finished -> SunriseTestUiState(
                    message = appContext.getString(R.string.settings_sunrise_test_done),
                    succeeded = true
                )
                is SunriseTestResult.Failed -> SunriseTestUiState(
                    message = result.problems.distinct().joinToString("\n") { appContext.getString(it.message) },
                    succeeded = false
                )
            }
            _sunriseTests.update { it + (hub to done) }
        }
    }

    fun setDirigeraLightSelected(id: String, selected: Boolean) = updateSettings { current ->
        val ids = DirigeraClient.parseLightIds(current.dirigeraLightIds)
        val next = if (selected) (ids + id).distinct() else ids - id
        current.copy(dirigeraLightIds = next.joinToString(","))
    }

    /**
     * Forgets the pairing on this phone. The hub keeps its entry for the app
     * until it is removed in the IKEA app, which does no harm.
     */
    fun unpairDirigera() {
        viewModelScope.launch {
            preferencesManager.clearSecret(
                com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind.DIRIGERA_ACCESS_TOKEN
            )
        }
        updateSettings {
            it.copy(dirigeraAccessToken = "", dirigeraCertFingerprint = "", dirigeraLightIds = "")
        }
        _dirigeraState.value = DirigeraUiState()
    }

    fun setVacationMode(enabled: Boolean, startMillis: Long = 0, endMillis: Long = 0) {
        viewModelScope.launch {
            // Validate: end must be after start when enabling
            val validEnabled = enabled && startMillis > 0 && endMillis > 0 && endMillis > startMillis

            preferencesManager.update {
                it.copy(
                    vacationModeEnabled = validEnabled,
                    vacationStartMillis = startMillis,
                    vacationEndMillis = endMillis
                )
            }
            // Reschedule all alarms to apply/remove vacation filter
            alarmScheduler.rescheduleAll(forceRecalculate = true)
        }
    }

    /**
     * v1.11.6 (roadmap N6): pause alarms for N days, distinct from
     * vacation. `days` of 0 (or negative) clears the pause and resumes
     * normal scheduling. Otherwise the pause expires at midnight `days`
     * days from now (so "Pause for 1 day" means "skip tonight's and
     * tomorrow morning's alarms; resume the morning after"). Reschedule
     * is always called so the cancellation propagates immediately.
     */
    fun pauseAlarmsForDays(days: Int) {
        viewModelScope.launch {
            val expiry = if (days <= 0) 0L else {
                val nowMs = System.currentTimeMillis()
                val endOfDay = java.time.ZonedDateTime.now()
                    .plusDays(days.toLong())
                    .toLocalDate()
                    .atTime(java.time.LocalTime.MAX)
                    .atZone(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                // Defensive: never go backwards.
                maxOf(endOfDay, nowMs + 60_000L)
            }
            preferencesManager.update { it.copy(pauseUntilMillis = expiry) }
            alarmScheduler.rescheduleAll(forceRecalculate = true)
        }
    }

    /**
     * v1.13.2 (roadmap X1): toggles the local Health Connect opt-in. The
     * Play flavor requests only READ_SLEEP and reads recent sessions in
     * foreground UI; the F-Droid flavor keeps the value only for backup
     * compatibility.
     */
    fun updateHealthConnectEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.update { it.copy(healthConnectEnabled = enabled) }
            refreshHealthConnectSleep()
        }
    }

    fun healthConnectPermissionContract() =
        healthConnectSleepRepository.createPermissionRequestContract()

    fun requestHealthConnectPermissions(launch: (Set<String>) -> Unit) {
        val permissions = healthConnectSleepRepository.requiredPermissions
        if (permissions.isNotEmpty()) {
            launch(permissions)
        }
    }

    fun healthConnectManageAccessIntents() = healthConnectSleepRepository.manageAccessIntents()

    fun healthConnectInstallIntents() = healthConnectSleepRepository.installIntents()

    fun onHealthConnectPermissionsResult(grantedPermissions: Set<String>) {
        viewModelScope.launch {
            val granted = grantedPermissions.containsAll(healthConnectSleepRepository.requiredPermissions)
            _healthConnectRequestUnanswered.value = !granted
            if (granted) {
                preferencesManager.update { it.copy(healthConnectEnabled = true) }
            }
            refreshHealthConnectSleep()
        }
    }

    fun refreshHealthConnectSleep() {
        viewModelScope.launch(Dispatchers.IO) {
            val enabled = preferencesManager.getCurrentSettings().healthConnectEnabled
            val summary = healthConnectSleepRepository.readRecentSleepSummary(includeRecords = enabled)
            _healthConnectSleepState.value = summary
            // Access granted in Health Connect itself ends the "said no" state.
            if (summary.permissionGranted) _healthConnectRequestUnanswered.value = false
        }
    }

    /** v1.11.6: Clear an active pause and re-arm alarms. */
    fun resumeAlarms() {
        viewModelScope.launch {
            preferencesManager.update { it.copy(pauseUntilMillis = 0L) }
            alarmScheduler.rescheduleAll(forceRecalculate = true)
        }
    }

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            preferencesManager.update(transform)
        }
    }

    private fun updateSettingsAndReschedule(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            preferencesManager.update(transform)
            alarmScheduler.rescheduleAll(forceRecalculate = true)
        }
    }

    private fun updateCalendarAutoAlarmSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            preferencesManager.update(transform)
            val context = getApplication<Application>()
            val settings = preferencesManager.getCachedSettings()
            if (settings.calendarAutoAlarmEnabled) {
                CalendarAutoAlarmWorker.schedulePeriodic(context)
            } else {
                CalendarAutoAlarmWorker.cancelPeriodic(context)
            }
            CalendarAutoAlarmWorker.enqueueRefresh(context, "settings")
        }
    }

    fun toggleUpdateCheck(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.update { it.copy(updateCheckEnabled = enabled) }
            val context = getApplication<Application>()
            if (enabled) UpdateCheckWorker.schedule(context) else UpdateCheckWorker.cancel(context)
        }
    }

    private val _updateCheck = MutableStateFlow(UpdateCheckUiState.IDLE)
    val updateCheck: StateFlow<UpdateCheckUiState> = _updateCheck.asStateFlow()

    /** Works with the daily check switched off too: the tap is the request. */
    fun checkForUpdateNow() {
        if (_updateCheck.value == UpdateCheckUiState.CHECKING) return
        _updateCheck.value = UpdateCheckUiState.CHECKING
        viewModelScope.launch {
            _updateCheck.value =
                if (updateChecker.check() == null) UpdateCheckUiState.NO_ANSWER else UpdateCheckUiState.IDLE
        }
    }

    // Backup/restore
    private val _backupResult = MutableStateFlow<BackupStatusMessage?>(null)
    val backupResult: StateFlow<BackupStatusMessage?> = _backupResult.asStateFlow()
    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()
    private val _supportExportResult = MutableStateFlow<BackupStatusMessage?>(null)
    val supportExportResult: StateFlow<BackupStatusMessage?> = _supportExportResult.asStateFlow()
    private val _supportExportBusy = MutableStateFlow(false)
    val supportExportBusy: StateFlow<Boolean> = _supportExportBusy.asStateFlow()

    suspend fun inspectBackupExportWarning(): BackupExportWarning =
        backupManager.inspectExportWarning()

    suspend fun inspectBackupImport(uri: Uri): Result<BackupImportPreview> =
        backupManager.inspectImportFromUri(uri)

    suspend fun inspectEncryptedBackupImport(
        uri: Uri,
        passphrase: String
    ): Result<BackupImportPreview> = backupManager.inspectEncryptedImportFromUri(uri, passphrase)

    suspend fun inspectFossifyImport(uri: Uri): Result<FossifyImportPreview> =
        fossifyImportManager.inspect(uri)

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                backupManager.exportToUri(uri)
                    .onSuccess { count ->
                        setBackupResult(
                            backupSuccessMessage(
                                getApplication<Application>().resources,
                                BackupStatusKind.PlainExport,
                                count
                            )
                        )
                    }
                    .onFailure { setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.PlainExport, it)) }
            } catch (e: Exception) {
                setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.PlainExport, e))
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun exportEncryptedBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                backupManager.exportEncryptedToUri(uri, passphrase)
                    .onSuccess { count ->
                        setBackupResult(
                            backupSuccessMessage(
                                getApplication<Application>().resources,
                                BackupStatusKind.EncryptedExport,
                                count
                            )
                        )
                    }
                    .onFailure { setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.EncryptedExport, it)) }
            } catch (e: Exception) {
                setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.EncryptedExport, e))
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun importBackup(
        uri: Uri,
        options: BackupImportOptions = BackupImportOptions()
    ) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                backupManager.importFromUri(uri, options)
                    .onSuccess { count ->
                        setBackupResult(
                            backupSuccessMessage(
                                getApplication<Application>().resources,
                                BackupStatusKind.PlainImport,
                                count
                            )
                        )
                    }
                    .onFailure { setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.PlainImport, it)) }
            } catch (e: Exception) {
                setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.PlainImport, e))
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun importEncryptedBackup(
        uri: Uri,
        passphrase: String,
        options: BackupImportOptions = BackupImportOptions()
    ) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                backupManager.importEncryptedFromUri(uri, passphrase, options)
                    .onSuccess { count ->
                        setBackupResult(
                            backupSuccessMessage(
                                getApplication<Application>().resources,
                                BackupStatusKind.EncryptedImport,
                                count
                            )
                        )
                    }
                    .onFailure { setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.EncryptedImport, it)) }
            } catch (e: Exception) {
                setBackupResult(backupFailureMessage(appContext.resources, BackupStatusKind.EncryptedImport, e))
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun importFossifyAlarms(uri: Uri, expectedFingerprint: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                fossifyImportManager.import(uri, expectedFingerprint)
                    .onSuccess { count ->
                        setBackupResult(
                            BackupStatusMessage(
                                appContext.resources.getQuantityString(
                                    R.plurals.settings_fossify_import_success,
                                    count,
                                    count
                                ),
                                isFailure = false
                            )
                        )
                    }
                    .onFailure { setBackupResult(fossifyImportFailureMessage(it)) }
            } catch (e: Exception) {
                setBackupResult(fossifyImportFailureMessage(e))
            } finally {
                _backupBusy.value = false
            }
        }
    }

    /**
     * Fixed calm copy per sanitized failure kind — raw exception text (JSON
     * parser internals, storage paths) never reaches a user-facing notice.
     */
    private fun fossifyImportFailureMessage(error: Throwable?): BackupStatusMessage {
        val res = when ((error as? FossifyImportException)?.kind) {
            FossifyImportErrorKind.NOT_FOSSIFY_EXPORT -> R.string.settings_fossify_import_failed_not_export
            FossifyImportErrorKind.UNREADABLE -> R.string.settings_fossify_import_failed_unreadable
            FossifyImportErrorKind.CHANGED_AFTER_PREVIEW -> R.string.settings_fossify_import_failed_changed
            FossifyImportErrorKind.NO_ALARMS -> R.string.settings_fossify_import_failed_no_alarms
            null -> R.string.settings_fossify_import_failed_generic
        }
        return BackupStatusMessage(appContext.getString(res), isFailure = true)
    }

    fun showBackupResult(message: BackupStatusMessage) {
        setBackupResult(message)
    }

    private fun setBackupResult(message: BackupStatusMessage) {
        _backupResult.value = message
        viewModelScope.launch {
            kotlinx.coroutines.delay(5000)
            if (_backupResult.value == message) {
                _backupResult.value = null
            }
        }
    }

    fun clearBackupResult() { _backupResult.value = null }

    suspend fun createSupportExport(): Result<SupportExportFile> = createDiagnosticExport(
        successMessage = R.string.settings_support_bundle_ready,
        exporter = supportExportManager::createSupportExport
    )

    suspend fun createCrashLogExport(): Result<SupportExportFile> = createDiagnosticExport(
        successMessage = R.string.settings_crash_log_ready,
        exporter = supportExportManager::createCrashLogExport
    )

    private suspend fun createDiagnosticExport(
        @StringRes successMessage: Int,
        exporter: suspend () -> SupportExportFile
    ): Result<SupportExportFile> {
        _supportExportBusy.value = true
        return try {
            val export = withContext(Dispatchers.IO) {
                exporter()
            }
            setSupportExportResult(
                BackupStatusMessage(appContext.getString(successMessage), isFailure = false)
            )
            Result.success(export)
        } catch (e: Exception) {
            val message = backupFailureMessage(appContext.resources, BackupStatusKind.SupportExport, e)
            setSupportExportResult(message)
            Result.failure(e)
        } finally {
            _supportExportBusy.value = false
        }
    }

    fun setSupportExportShareFailed() {
        setSupportExportResult(
            BackupStatusMessage(
                appContext.getString(R.string.settings_support_no_share_target),
                isFailure = true
            )
        )
    }

    fun clearSupportExportResult() { _supportExportResult.value = null }

    fun clearIncidentHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val cleared = alarmIncidentRepository.clearHistory()
            if (cleared.isNotEmpty()) {
                _pendingUndo.value = SettingsUndo(R.string.settings_diagnostics_cleared) {
                    alarmIncidentRepository.restoreHistory(cleared)
                }
            }
        }
    }

    private fun setSupportExportResult(message: BackupStatusMessage) {
        _supportExportResult.value = message
        viewModelScope.launch {
            kotlinx.coroutines.delay(5000)
            if (_supportExportResult.value == message) {
                _supportExportResult.value = null
            }
        }
    }

    fun clearUndecryptableSecrets() {
        viewModelScope.launch {
            preferencesManager.clearUndecryptableSecrets()
        }
    }

    private data class BatteryState(val isIgnoring: Boolean, val needsGuidance: Boolean)
    private data class IntegrationTestState(
        val message: String? = null,
        val isRunning: Boolean = false,
        /**
         * Null while idle or still running. Carried rather than derived: the
         * status chip used to pick its colour by searching [message] for
         * "OK" or "reachable", which only ever worked in English.
         */
        val succeeded: Boolean? = null
    )

    private data class SettingsAuxiliaryState(
        val wakeReadiness: WakeReadinessState,
        val healthConnectSleep: HealthConnectSleepSummary,
        val incidentTimeline: SettingsIncidentTimelineState,
        val guardianAlarmCount: Int,
        val processExits: List<ProcessExit>,
        val undecryptableSecrets: Set<EncryptedSecretKind>
    )

    private data class WakeReadinessState(
        val hasNotificationPermission: Boolean,
        val alarmCategoryOn: Boolean,
        val canScheduleExactAlarms: Boolean,
        val canUseFullScreenIntent: Boolean?,
        val hasLocalNetworkPermission: Boolean,
        val hasSendSmsPermission: Boolean,
        val hasCallPhonePermission: Boolean,
        val appStandbyBucket: Int,
        val alarmMutedByDnd: Boolean,
        val testAlarmProof: TestAlarmProof
    ) {
        companion object {
            fun from(context: Context): WakeReadinessState {
                val exactAlarmsReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
                } else {
                    true
                }
                val localNetworkReady = LocalNetworkPermission.isGranted(context)
                val sendSmsGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.SEND_SMS
                ) == PackageManager.PERMISSION_GRANTED
                val callPhoneGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CALL_PHONE
                ) == PackageManager.PERMISSION_GRANTED
                // UsageStatsManager.getAppStandbyBucket() is API 28+. We never
                // require PACKAGE_USAGE_STATS for the self-query — the system
                // returns the calling app's own bucket without it.
                val bucket = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        (context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager)
                            ?.appStandbyBucket
                            ?: AppStandbyBucket.UNKNOWN
                    }.getOrDefault(AppStandbyBucket.UNKNOWN)
                } else {
                    AppStandbyBucket.UNKNOWN
                }
                // Total-silence DND mutes even USAGE_ALARM streams. Reading the
                // current filter needs no policy-access grant; treat a failed or
                // unknown read as no-risk so we never nag on a bad read.
                val alarmMutedByDnd = runCatching {
                    val filter = context.getSystemService(NotificationManager::class.java)
                        ?.currentInterruptionFilter ?: 0
                    AlarmMuteRiskPolicy.alarmsMutedByDnd(filter)
                }.getOrDefault(false)
                return WakeReadinessState(
                    hasNotificationPermission = AlarmAlertAccess.notificationsOn(context),
                    alarmCategoryOn = AlarmAlertAccess.alarmCategoryOn(context),
                    canScheduleExactAlarms = exactAlarmsReady,
                    canUseFullScreenIntent = AlarmAlertAccess.canUseFullScreenIntent(context),
                    hasLocalNetworkPermission = localNetworkReady,
                    hasSendSmsPermission = sendSmsGranted,
                    hasCallPhonePermission = callPhoneGranted,
                    appStandbyBucket = bucket,
                    alarmMutedByDnd = alarmMutedByDnd,
                    testAlarmProof = TestAlarmProofStore.lastProof(context)
                )
            }
        }
    }
}

/** A region belongs to its country: "CA" is California in one and Cádiz in another. */
internal fun AppSettings.withHolidayCountry(code: String): AppSettings {
    val country = code.trim().uppercase(Locale.US)
    return copy(
        holidayCountryCode = country,
        holidayRegionCode = if (country == holidayCountryCode) holidayRegionCode else ""
    )
}
