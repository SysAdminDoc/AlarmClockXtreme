package com.sysadmindoc.alarmclock.ui.alarmedit

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.references.referenceType
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.BarcodeLinkPolicy
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.domain.NfcTag
import com.sysadmindoc.alarmclock.domain.NfcTagIds
import com.sysadmindoc.alarmclock.domain.NfcTagList
import com.sysadmindoc.alarmclock.domain.OneOffRing
import com.sysadmindoc.alarmclock.domain.SkipPlacePolicy
import com.sysadmindoc.alarmclock.domain.SkippedOccurrences
import com.sysadmindoc.alarmclock.domain.SnoozeCapPolicy
import com.sysadmindoc.alarmclock.domain.SnoozedAlarmLock
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import com.sysadmindoc.alarmclock.util.PlaceFixes
import com.sysadmindoc.alarmclock.service.AutomationApps
import com.sysadmindoc.alarmclock.worker.SunriseLightHub
import com.squareup.moshi.JsonClass
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

/**
 * The editor's draft. It's written to JSON in the saved state so it outlives
 * the process ([AlarmEditDraftSaver]); the @Transient fields are screen state
 * that starts fresh.
 */
@JsonClass(generateAdapter = true)
data class AlarmEditUiState(
    val hour: Int = 9,
    val minute: Int = 0,
    val label: String = "",
    val repeatDays: Set<DayOfWeek> = emptySet(),
    // Alternating-week cadence (1 = every week, 2..4 = every Nth week).
    val repeatWeekInterval: Int = 1,
    val repeatWeekAnchorDate: String = "",
    // Day of the month (1..31, Alarm.MONTHLY_LAST_DAY for the last day), 0 = off.
    val monthlyDay: Int = 0,
    // Nth-weekday-of-month (ordinal 1..4 or MONTHLY_ORDINAL_LAST, weekday 1..7), 0 = off.
    val monthlyWeekdayOrdinal: Int = 0,
    val monthlyWeekday: Int = 0,
    val monthlyNoticeDays: Int = 0,
    val monthlyHeadsUpDays: Int = 0,
    val ringtoneUri: String = "",
    val vibrationEnabled: Boolean = true,
    val vibrationIntensity: Int = 2,
    val volume: Int = 100,
    val overrideSystemVolume: Boolean = true,
    val gradualVolumeSeconds: Int = 60,
    val snoozeDurationMinutes: Int = 10,
    val maxSnoozeCount: Int = 3,
    val showOnLockScreen: Boolean = true,
    val challengeType: String = "NONE",
    val group: String = "",
    val flashWake: Boolean = false,
    val vibrationPattern: String = "default",
    val isEditing: Boolean = false,
    @Transient val isSaving: Boolean = false,
    @Transient val saveError: String? = null,
    val isEnabled: Boolean = true,
    val createdAt: Long = 0,
    val is24HourFormat: Boolean = false,
    @Transient val notFound: Boolean = false,
    // F3: TTS morning announcement
    val ttsEnabled: Boolean = false,
    // F4: Walk-steps challenge
    val walkStepsRequired: Int = 30,
    // Squat challenge
    val requiredSquats: Int = 10,
    // #80: memory, Simon Says and emoji memory sizes
    val memoryGridSize: Int = 3,
    val memoryPatternLength: Int = 4,
    val simonSequenceLength: Int = 0,
    val emojiPairs: Int = 8,
    // F5: Wake confirmation
    val wakeConfirmEnabled: Boolean = false,
    val wakeConfirmDelayMinutes: Int = 10,
    // F6: Smart alarm (light-sleep detection)
    val smartAlarmEnabled: Boolean = false,
    val smartAlarmWindowMinutes: Int = 30,
    // F13: Holiday skip
    val skipOnHolidays: Boolean = false,
    // F7: NFC tag challenge
    val nfcTagId: String = "",
    // F8: Barcode challenge
    val barcodeValue: String = "",
    val barcodeOpenLink: Boolean = false,
    // F14: Spotify ringtone
    val spotifyUri: String = "",
    // Fires once the alarm is dismissed: NONE, WEBHOOK, HUE_SCENE or BROADCAST.
    val dismissActionType: String = "NONE",
    val dismissActionPayload: String = "",
    // F15: Philips Hue sunrise
    val hueEnabled: Boolean = false,
    val huePreWakeMinutes: Int = 30,
    // F16: Photo match challenge
    val photoMatchUri: String = "",
    // v1.2.0 new features
    val challengeChain: String = "",
    val progressiveSnooze: Boolean = false,
    // Matches Alarm.backupSoundEnabled so a new alarm opens with the safety
    // net already armed.
    val backupSoundEnabled: Boolean = true,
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
    // v1.4.0: Hardware button action during firing (NONE/SNOOZE/DISMISS)
    val hardwareButtonAction: String = "NONE",
    // v1.4.0: Auto-dismiss when the chosen ringtone finishes naturally
    val dismissAtRingtoneEnd: Boolean = false,
    // v1.10.3: Require a deliberate hold before dismiss on the firing screen
    val holdToDismissEnabled: Boolean = false,
    // v1.4.0: Random ringtone pool (comma-separated URIs)
    val ringtonePool: String = "",
    // v1.5.0: Sunrise/sunset-relative firing (minutes offset; 0 = use fixed time)
    val solarOffsetMinutes: Int = 0,
    // v1.5.0: Solar-offset anchor: "SUNRISE" or "SUNSET"
    val solarAnchor: String = "SUNRISE",
    // v1.12.0 (roadmap N7): pre-vibration delay in seconds (pairs with
    // gradualVolumeSeconds for a "gentle wake" preset).
    val vibrationDelaySeconds: Int = 0,
    val weatherEarlyMinutes: Int = 0,
    val firingBackgroundImageEnabled: Boolean = false,
    val firingBackgroundImageUri: String = "",
    val firingBackgroundBlurEnabled: Boolean = true,
    val shiftPattern: String = "",
    val shiftPatternStartDate: String = "",
    val timezonePolicy: String = Alarm.TIMEZONE_POLICY_LOCAL,
    val fixedTimezoneId: String = "",
    val skipCalendarTag: String = "",
    val challengeRepeatCount: Int = 1,
    val snoozeEnabled: Boolean = true,
    val autoDeleteAfterDismiss: Boolean = false,
    val snoozeCutoffMinute: Int = Alarm.NO_SNOOZE_CUTOFF,
    val soundDelaySeconds: Int = 0,
    val wakeConfirmAnswerSeconds: Int = Alarm.DEFAULT_WAKE_CONFIRM_ANSWER_SECONDS,
    val wakeConfirmRounds: Int = Alarm.DEFAULT_WAKE_CONFIRM_ROUNDS,
    val placeChallengeExitEnabled: Boolean = true,
    val speakLabelWhileRinging: Boolean = false,
    val randomSavedTarget: Boolean = false,
    val skipPlaceEnabled: Boolean = false,
    val skipPlaceLat: Double = 0.0,
    val skipPlaceLng: Double = 0.0,
    val skipPlaceRadius: Int = SkipPlacePolicy.DEFAULT_RADIUS_METERS,
    @Transient val forecastDates: List<ForecastEntry> = emptyList(),
    @Transient val hasUnsavedChanges: Boolean = false
) {
    val hasMonthlyWeekdayRule: Boolean
        get() = monthlyWeekdayOrdinal in 1..Alarm.MONTHLY_ORDINAL_LAST && monthlyWeekday in 1..7

    val isMonthlySchedule: Boolean
        get() = monthlyDay > 0 || hasMonthlyWeekdayRule

    val isRecurringSchedule: Boolean
        get() = isMonthlySchedule || repeatDays.isNotEmpty() ||
            (ShiftPattern.fromKey(shiftPattern) != null &&
                runCatching { LocalDate.parse(shiftPatternStartDate) }.isSuccess)
}

internal fun AlarmEditUiState.hasDraftChangesFrom(original: AlarmEditUiState): Boolean {
    fun AlarmEditUiState.comparableDraft() = copy(
        isSaving = false,
        saveError = null,
        notFound = false,
        forecastDates = emptyList(),
        hasUnsavedChanges = false
    )
    return comparableDraft() != original.comparableDraft()
}

/**
 * How many upcoming rings the editor lists. A one-time alarm rings once: the
 * calculator always answers "the next day" for it, so a week-long loop listed
 * six rings that would never happen.
 */
internal fun forecastRingCount(alarm: Alarm): Int = if (alarm.isRecurringSchedule) 7 else 1

/** The time a new alarm opens with: [now] rounded up to the next five minutes. */
internal fun defaultNewAlarmTime(now: LocalTime): Pair<Int, Int> {
    val roundedMinute = ((now.minute / 5) + 1) * 5
    val hour = if (roundedMinute >= 60) (now.hour + 1) % 24 else now.hour
    return hour to roundedMinute % 60
}

/**
 * Monthly (#66) takes over from weekday chips and the shift pattern, the same
 * way sanitized() stores it, so the editor never shows two schedules at once.
 * Day 0 turns monthly off and leaves the rest alone.
 */
internal fun AlarmEditUiState.withMonthlyDay(day: Int): AlarmEditUiState {
    if (day <= 0) return copy(monthlyDay = 0)
    return copy(
        monthlyDay = day.coerceAtMost(Alarm.MONTHLY_LAST_DAY),
        monthlyWeekdayOrdinal = 0,
        monthlyWeekday = 0,
        repeatDays = emptySet(),
        repeatWeekInterval = 1,
        repeatWeekAnchorDate = "",
        shiftPattern = "",
        shiftPatternStartDate = ""
    )
}

/** Nth-weekday-of-month takes over from day-of-month, weekday chips, and shift pattern. */
internal fun AlarmEditUiState.withMonthlyWeekday(ordinal: Int, weekday: Int): AlarmEditUiState {
    if (ordinal <= 0 || weekday !in 1..7) {
        return copy(monthlyWeekdayOrdinal = 0, monthlyWeekday = 0)
    }
    return copy(
        monthlyDay = 0,
        monthlyWeekdayOrdinal = ordinal.coerceIn(1, Alarm.MONTHLY_ORDINAL_LAST),
        monthlyWeekday = weekday,
        repeatDays = emptySet(),
        repeatWeekInterval = 1,
        repeatWeekAnchorDate = "",
        shiftPattern = "",
        shiftPatternStartDate = ""
    )
}

/**
 * A shift preset or a custom cycle takes over from monthly and from the week
 * interval. "Every 3 days" picked on a weekday alarm means every third day,
 * so a custom cycle clears the chips too; tapping one again narrows it. It
 * starts on the first day the alarm can still ring, a preset today.
 */
internal fun AlarmEditUiState.withShiftPattern(key: String, now: LocalDateTime): AlarmEditUiState {
    val pattern = ShiftPattern.fromKey(key) ?: return copy(shiftPattern = "", shiftPatternStartDate = "")
    val firstDay = if (pattern.isCustom && !LocalTime.of(hour, minute).isAfter(now.toLocalTime())) {
        now.toLocalDate().plusDays(1)
    } else {
        now.toLocalDate()
    }
    return copy(
        monthlyDay = 0,
        monthlyWeekdayOrdinal = 0,
        monthlyWeekday = 0,
        monthlyNoticeDays = 0,
        monthlyHeadsUpDays = 0,
        repeatDays = if (pattern.isCustom) emptySet() else repeatDays,
        repeatWeekInterval = 1,
        repeatWeekAnchorDate = "",
        shiftPattern = pattern.key,
        shiftPatternStartDate = shiftPatternStartDate.ifBlank { firstDay.toString() }
    )
}

/** A weekday chip turns monthly off, since the two can't both decide the next ring. */
internal fun AlarmEditUiState.withToggledDay(day: DayOfWeek): AlarmEditUiState {
    val updatedDays = if (day in repeatDays) repeatDays - day else repeatDays + day
    return copy(
        monthlyDay = 0,
        monthlyWeekdayOrdinal = 0,
        monthlyWeekday = 0,
        repeatDays = updatedDays,
        repeatWeekInterval = if (updatedDays.isEmpty()) 1 else repeatWeekInterval,
        repeatWeekAnchorDate = if (updatedDays.isEmpty()) "" else repeatWeekAnchorDate
    )
}

/** The "open the link" switch only makes sense for a saved web address (#69). */
internal val AlarmEditUiState.canOpenBarcodeLink: Boolean
    get() = BarcodeLinkPolicy.openableUrl(barcodeValue) != null

data class ForecastEntry(
    val timeMillis: Long,
    val skippedByVacation: Boolean = false
)

/** The forecast with [stored]'s changed next ring in place of the normal one that day. */
internal fun List<ForecastEntry>.withOneOffRing(stored: Alarm): List<ForecastEntry> {
    val oneOff = OneOffRing.of(stored)?.takeIf { it.isNextRingOf(stored) } ?: return this
    val zone = stored.schedulingZone(ZoneId.systemDefault())
    val others = filterNot {
        java.time.Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() == oneOff.replaces
    }
    return (listOf(ForecastEntry(oneOff.millis(stored))) + others).take(size.coerceAtLeast(1))
}

@HiltViewModel
class AlarmEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val calculator: NextAlarmCalculator,
    private val preferencesManager: com.sysadmindoc.alarmclock.data.preferences.PreferencesManager,
    private val discardedDrafts: DiscardedAlarmDrafts = DiscardedAlarmDrafts()
) : ViewModel() {

    private val alarmId: Long = savedStateHandle.get<Long>("alarmId") ?: -1

    /** Where photo files are copied on save. Tests swap in one they drive. */
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    /** Rings the saved alarm now as a test; a new alarm has nothing saved to test yet. */
    fun testNow(): AlarmTestRun.StartResult {
        if (!_uiState.value.isEditing || alarmId <= 0L) return AlarmTestRun.StartResult.FAILED
        return AlarmTestRun.start(context, alarmId)
    }

    private val draftSaver = AlarmEditDraftSaver(savedStateHandle)

    // A draft saved before Android closed the app comes back here, before
    // anything suspends, so a camera or picker result lands on it rather than
    // on an empty editor that a load then writes over. One the user discarded
    // and then took back with Undo comes back the same way.
    private val restoredDraft = draftSaver.restore()
        ?: discardedDrafts.take(alarmId)?.let { AlarmEditDraftSaver.Restored(it.draft, it.loaded) }
    private val earlyResults = mutableListOf<(AlarmEditUiState) -> AlarmEditUiState>()
    private var loadedDraft: AlarmEditUiState? = restoredDraft?.loaded
    private val _uiState = MutableStateFlow(restoredDraft?.draft ?: AlarmEditUiState())
    val uiState: StateFlow<AlarmEditUiState> = _uiState
        .map { state ->
            state.copy(
                hasUnsavedChanges = loadedDraft?.let { state.hasDraftChangesFrom(it) } == true
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value)

    /** Light hubs set up in Settings that the sunrise switch would drive. */
    val sunriseHubs: StateFlow<List<SunriseLightHub>> = preferencesManager.settings
        .map { SunriseLightHub.configured(it) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether Settings names an app for a broadcast that names none itself. */
    val hasEventApps: StateFlow<Boolean> = preferencesManager.settings
        .map { AutomationApps.parse(it.alarmEventPackages).isNotEmpty() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Tags, codes, networks and photos saved in Settings, for the dismiss fields' Pick saved. */
    val savedReferences: StateFlow<List<SavedReference>> = preferencesManager.settings
        .map { SavedReferences.decode(it.savedChallengeReferences) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        // Every edit after the load goes into the saved state, so it outlives
        // the process the way the editor's screen state does.
        viewModelScope.launch {
            _uiState.collect { state -> loadedDraft?.let { draftSaver.save(state, it) } }
        }
        if (restoredDraft == null) loadAlarm()
    }

    /** The editor closes with unsaved changes; they stay on offer until the Undo message goes away. */
    fun discardChanges() {
        val loaded = loadedDraft ?: return
        discardedDrafts.offer(DiscardedAlarmDraft(alarmId, _uiState.value, loaded))
    }

    private fun loadAlarm() {
        viewModelScope.launch {
            val settings = preferencesManager.getCurrentSettings()
            val is24h = settings.is24HourFormat
            // A new alarm starts from the saved template when there is one,
            // at the usual time for a new alarm.
            val template = if (alarmId > 0) null else NewAlarmTemplate.decode(settings.newAlarmTemplate)

            if (alarmId > 0 || template != null) {
                val alarm = if (template != null) {
                    val (hour, minute) = defaultNewAlarmTime(LocalTime.now())
                    NewAlarmTemplate.newAlarm(template, hour, minute)
                } else {
                    repository.getById(alarmId)
                }
                if (alarm != null) {
                    _uiState.value = AlarmEditUiState(
                        hour = alarm.hour,
                        minute = alarm.minute,
                        label = alarm.label,
                        repeatDays = alarm.repeatDays,
                        ringtoneUri = alarm.ringtoneUri,
                        vibrationEnabled = alarm.vibrationEnabled,
                        vibrationIntensity = alarm.vibrationIntensity,
                        volume = alarm.volume,
                        overrideSystemVolume = alarm.overrideSystemVolume,
                        gradualVolumeSeconds = alarm.gradualVolumeSeconds,
                        snoozeDurationMinutes = alarm.snoozeDurationMinutes,
                        maxSnoozeCount = alarm.maxSnoozeCount,
                        showOnLockScreen = alarm.showOnLockScreen,
                        challengeType = alarm.challengeType,
                        group = alarm.group,
                        flashWake = alarm.flashWake,
                        vibrationPattern = alarm.vibrationPattern,
                        isEditing = template == null,
                        isEnabled = alarm.isEnabled,
                        createdAt = alarm.createdAt,
                        is24HourFormat = is24h,
                        ttsEnabled = alarm.ttsEnabled,
                        walkStepsRequired = alarm.walkStepsRequired,
                        requiredSquats = alarm.requiredSquats,
                        memoryGridSize = alarm.memoryGridSize,
                        memoryPatternLength = alarm.memoryPatternLength,
                        simonSequenceLength = alarm.simonSequenceLength,
                        emojiPairs = alarm.emojiPairs,
                        wakeConfirmEnabled = alarm.wakeConfirmEnabled,
                        wakeConfirmDelayMinutes = alarm.wakeConfirmDelayMinutes,
                        smartAlarmEnabled = alarm.smartAlarmEnabled,
                        smartAlarmWindowMinutes = alarm.smartAlarmWindowMinutes,
                        skipOnHolidays = alarm.skipOnHolidays,
                        nfcTagId = alarm.nfcTagId,
                        barcodeValue = alarm.barcodeValue,
                        spotifyUri = alarm.spotifyUri,
                        dismissActionType = alarm.dismissActionType,
                        dismissActionPayload = alarm.dismissActionPayload,
                        hueEnabled = alarm.hueEnabled,
                        huePreWakeMinutes = alarm.huePreWakeMinutes,
                        photoMatchUri = alarm.photoMatchUri,
                        challengeChain = alarm.challengeChain,
                        progressiveSnooze = alarm.progressiveSnooze,
                        backupSoundEnabled = alarm.backupSoundEnabled,
                        backupSoundDelaySec = alarm.backupSoundDelaySec,
                        sunriseSimulation = alarm.sunriseSimulation,
                        sunriseMinutes = alarm.sunriseMinutes,
                        specificDate = alarm.specificDate,
                        profileName = alarm.profileName,
                        earlyDismissMinutes = alarm.earlyDismissMinutes,
                        guardianEnabled = alarm.guardianEnabled,
                        guardianPhone = alarm.guardianPhone,
                        guardianDelaySec = alarm.guardianDelaySec,
                        locationDismissEnabled = alarm.locationDismissEnabled,
                        locationDismissLat = alarm.locationDismissLat,
                        locationDismissLng = alarm.locationDismissLng,
                        locationDismissRadius = alarm.locationDismissRadius,
                        wifiDismissSsid = alarm.wifiDismissSsid,
                        internetRadioUrl = alarm.internetRadioUrl,
                        flashlightStrobe = alarm.flashlightStrobe,
                        morningRoutine = alarm.morningRoutine,
                        hardwareButtonAction = alarm.hardwareButtonAction,
                        dismissAtRingtoneEnd = alarm.dismissAtRingtoneEnd,
                        holdToDismissEnabled = alarm.holdToDismissEnabled,
                        ringtonePool = alarm.ringtonePool,
                        solarOffsetMinutes = alarm.solarOffsetMinutes,
                        solarAnchor = alarm.solarAnchor,
                        vibrationDelaySeconds = alarm.vibrationDelaySeconds,
                        weatherEarlyMinutes = alarm.weatherEarlyMinutes,
                        firingBackgroundImageEnabled = alarm.firingBackgroundImageEnabled,
                        firingBackgroundImageUri = alarm.firingBackgroundImageUri,
                        firingBackgroundBlurEnabled = alarm.firingBackgroundBlurEnabled,
                        shiftPattern = alarm.shiftPattern,
                        shiftPatternStartDate = alarm.shiftPatternStartDate,
                        timezonePolicy = alarm.timezonePolicy,
                        fixedTimezoneId = alarm.fixedTimezoneId,
                        skipCalendarTag = alarm.skipCalendarTag,
                        challengeRepeatCount = alarm.challengeRepeatCount,
                        snoozeEnabled = alarm.snoozeEnabled,
                        monthlyDay = alarm.monthlyDay,
                        monthlyWeekdayOrdinal = alarm.monthlyWeekdayOrdinal,
                        monthlyWeekday = alarm.monthlyWeekday,
                        monthlyNoticeDays = alarm.monthlyNoticeDays,
                        monthlyHeadsUpDays = alarm.monthlyHeadsUpDays,
                        repeatWeekInterval = alarm.repeatWeekInterval,
                        repeatWeekAnchorDate = alarm.repeatWeekAnchorDate,
                        barcodeOpenLink = alarm.barcodeOpenLink,
                        autoDeleteAfterDismiss = alarm.autoDeleteAfterDismiss,
                        snoozeCutoffMinute = alarm.snoozeCutoffMinute,
                        soundDelaySeconds = alarm.soundDelaySeconds,
                        wakeConfirmAnswerSeconds = alarm.wakeConfirmAnswerSeconds,
                        wakeConfirmRounds = alarm.wakeConfirmRounds,
                        placeChallengeExitEnabled = alarm.placeChallengeExitEnabled,
                        speakLabelWhileRinging = alarm.speakLabelWhileRinging,
                        randomSavedTarget = alarm.randomSavedTarget,
                        skipPlaceEnabled = alarm.skipPlaceEnabled,
                        skipPlaceLat = alarm.skipPlaceLat,
                        skipPlaceLng = alarm.skipPlaceLng,
                        skipPlaceRadius = alarm.skipPlaceRadius
                    )
                    finishLoad(_uiState.value)
                } else {
                    _uiState.value = _uiState.value.copy(notFound = true, is24HourFormat = is24h)
                }
            } else {
                val (hour, minute) = defaultNewAlarmTime(LocalTime.now())
                // Settings > Defaults promises these apply to new alarms; the
                // editor used to ignore them and hardcode 10 min / 60 s.
                _uiState.value = AlarmEditUiState(
                    hour = hour,
                    minute = minute,
                    is24HourFormat = is24h,
                    snoozeDurationMinutes = settings.defaultSnoozeDuration,
                    gradualVolumeSeconds = settings.defaultGradualVolume
                )
                finishLoad(_uiState.value)
            }
        }
    }

    /**
     * Makes [loaded] the baseline for "unsaved changes", replays the results
     * that came back before it, and saves the draft so a process death from
     * here on brings it back.
     */
    private fun finishLoad(loaded: AlarmEditUiState) {
        loadedDraft = loaded
        _uiState.value = earlyResults.fold(loaded) { state, change -> change(state) }
        earlyResults.clear()
        draftSaver.save(_uiState.value, loaded)
    }

    /**
     * For what comes back from another screen: the camera, the photo picker,
     * the document picker and a location fix. After Android closes the app
     * behind one of those, the result can land before the alarm has loaded,
     * and the load used to write over it.
     */
    private fun applyResult(change: (AlarmEditUiState) -> AlarmEditUiState) {
        if (loadedDraft == null) earlyResults += change
        _uiState.value = change(_uiState.value)
    }

    // A new time or date turns a switched-off alarm back on, the way other
    // clock apps do. A one-time alarm that had rung (and so switched itself
    // off) got a new time on the emulator and stayed off, so it never rang.
    fun updateTime(hour: Int, minute: Int) {
        val s = _uiState.value
        val moved = hour != s.hour || minute != s.minute
        _uiState.value = s.copy(hour = hour, minute = minute, isEnabled = s.isEnabled || moved)
    }

    fun updateLabel(label: String) {
        _uiState.value = _uiState.value.copy(label = label)
    }

    fun toggleDay(day: DayOfWeek) {
        _uiState.value = _uiState.value.withToggledDay(day)
    }

    fun updateMonthlyDay(day: Int) {
        _uiState.value = _uiState.value.withMonthlyDay(day)
    }

    fun updateMonthlyWeekday(ordinal: Int, weekday: Int) {
        _uiState.value = _uiState.value.withMonthlyWeekday(ordinal, weekday)
    }

    fun updateRepeatWeekInterval(interval: Int) {
        val safeInterval = interval.coerceIn(Alarm.MIN_WEEK_INTERVAL, Alarm.MAX_WEEK_INTERVAL)
        val current = _uiState.value
        val anchor = if (safeInterval > 1) {
            current.repeatWeekAnchorDate.takeIf {
                it.isNotBlank() && runCatching { LocalDate.parse(it) }.isSuccess
            } ?: LocalDate.now().toString()
        } else {
            ""
        }
        _uiState.value = current.copy(
            repeatWeekInterval = safeInterval,
            repeatWeekAnchorDate = anchor
        )
    }

    fun updateRepeatWeekAnchorOffset(weeksFromToday: Int) {
        val current = _uiState.value
        if (current.repeatWeekInterval <= 1) return
        val safeOffset = weeksFromToday.coerceIn(0, current.repeatWeekInterval - 1)
        _uiState.value = current.copy(
            repeatWeekAnchorDate = LocalDate.now().plusWeeks(safeOffset.toLong()).toString()
        )
    }

    fun updateMonthlyNoticeDays(days: Int) {
        _uiState.value = _uiState.value.copy(
            monthlyNoticeDays = days.coerceIn(0, Alarm.MAX_MONTHLY_REMINDER_DAYS)
        )
    }

    fun updateMonthlyHeadsUpDays(days: Int) {
        _uiState.value = _uiState.value.copy(
            monthlyHeadsUpDays = days.coerceIn(0, Alarm.MAX_MONTHLY_REMINDER_DAYS)
        )
    }

    fun updateVibration(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(vibrationEnabled = enabled)
    }

    fun updateVibrationIntensity(intensity: Int) {
        _uiState.value = _uiState.value.copy(vibrationIntensity = intensity.coerceIn(1, 2))
    }

    fun updateVolume(volume: Int) {
        _uiState.value = _uiState.value.copy(volume = volume.coerceIn(0, 100))
    }

    fun updateGradualVolume(seconds: Int) {
        _uiState.value = _uiState.value.copy(gradualVolumeSeconds = seconds)
    }

    fun updateSoundDelay(seconds: Int) {
        _uiState.value = _uiState.value.copy(soundDelaySeconds = seconds.coerceIn(0, Alarm.MAX_SOUND_DELAY_SECONDS))
    }

    /** v1.12.0 (roadmap N7): set per-alarm vibration start-delay (seconds). */
    fun updateVibrationDelay(seconds: Int) {
        _uiState.value = _uiState.value.copy(vibrationDelaySeconds = seconds.coerceIn(0, 600))
    }

    fun updateWeatherEarlyMinutes(minutes: Int) {
        _uiState.value = _uiState.value.copy(weatherEarlyMinutes = minutes.coerceIn(0, 60))
    }

    fun updateOverrideVolume(override: Boolean) {
        _uiState.value = _uiState.value.copy(overrideSystemVolume = override)
    }

    fun applyDontWakePartnerProfile() {
        _uiState.value = _uiState.value.copy(
            ringtoneUri = "",
            overrideSystemVolume = true,
            volume = 0,
            gradualVolumeSeconds = 0,
            vibrationEnabled = true,
            vibrationIntensity = 1,
            vibrationPattern = "default",
            backupSoundEnabled = false
        )
    }

    fun updateSnoozeDuration(minutes: Int) {
        _uiState.value = _uiState.value.copy(snoozeDurationMinutes = minutes)
    }

    /** 0 means unlimited. */
    fun updateMaxSnoozeCount(count: Int) {
        _uiState.value = _uiState.value.copy(maxSnoozeCount = count.coerceAtLeast(0))
    }

    /** Minute of the day no snooze may end past, or [Alarm.NO_SNOOZE_CUTOFF]. */
    fun updateSnoozeCutoff(minute: Int) {
        _uiState.value = _uiState.value.copy(snoozeCutoffMinute = minute)
    }

    fun updateChallengeType(type: String) {
        _uiState.value = _uiState.value.copy(challengeType = type)
    }

    fun updateRingtoneUri(uri: String) {
        _uiState.value = _uiState.value.copy(ringtoneUri = uri)
    }

    fun updateGroup(group: String) {
        _uiState.value = _uiState.value.copy(group = group)
    }

    fun updateFlashWake(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(flashWake = enabled)
    }

    fun updateVibrationPattern(pattern: String) {
        _uiState.value = _uiState.value.copy(vibrationPattern = pattern)
    }

    fun updateTtsEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(ttsEnabled = enabled)
    }

    fun updateSpeakLabelWhileRinging(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(speakLabelWhileRinging = enabled)
    }

    fun updateWalkSteps(steps: Int) {
        _uiState.value = _uiState.value.copy(walkStepsRequired = steps)
    }

    fun updateRequiredSquats(count: Int) {
        _uiState.value = _uiState.value.copy(requiredSquats = count)
    }

    // A smaller grid can't hold a longer pattern, so the length follows it down.
    fun updateMemoryGridSize(size: Int) {
        val state = _uiState.value
        _uiState.value = state.copy(
            memoryGridSize = size,
            memoryPatternLength = state.memoryPatternLength.coerceAtMost(size * size)
        )
    }

    fun updateMemoryPatternLength(length: Int) {
        _uiState.value = _uiState.value.copy(memoryPatternLength = length)
    }

    fun updateSimonSequenceLength(length: Int) {
        _uiState.value = _uiState.value.copy(simonSequenceLength = length)
    }

    fun updateEmojiPairs(pairs: Int) {
        _uiState.value = _uiState.value.copy(emojiPairs = pairs)
    }

    fun updateWakeConfirm(enabled: Boolean, delayMinutes: Int? = null) {
        _uiState.value = _uiState.value.copy(
            wakeConfirmEnabled = enabled,
            wakeConfirmDelayMinutes = delayMinutes ?: _uiState.value.wakeConfirmDelayMinutes
        )
    }

    fun updateWakeConfirmAnswer(seconds: Int) {
        _uiState.value = _uiState.value.copy(
            wakeConfirmAnswerSeconds = seconds.coerceIn(
                Alarm.MIN_WAKE_CONFIRM_ANSWER_SECONDS,
                Alarm.MAX_WAKE_CONFIRM_ANSWER_SECONDS
            )
        )
    }

    fun updateWakeConfirmRounds(rounds: Int) {
        _uiState.value = _uiState.value.copy(
            wakeConfirmRounds = rounds.coerceIn(1, Alarm.MAX_WAKE_CONFIRM_ROUNDS)
        )
    }

    fun updateSmartAlarm(enabled: Boolean, windowMinutes: Int? = null) {
        _uiState.value = _uiState.value.copy(
            smartAlarmEnabled = enabled,
            smartAlarmWindowMinutes = (windowMinutes ?: _uiState.value.smartAlarmWindowMinutes)
                .coerceIn(0, Alarm.MAX_SMART_ALARM_WINDOW_MINUTES)
        )
    }

    fun updateSkipOnHolidays(skip: Boolean) {
        _uiState.value = _uiState.value.copy(skipOnHolidays = skip)
    }

    fun updateSkipCalendarTag(tag: String) {
        _uiState.value = _uiState.value.copy(
            skipCalendarTag = tag.take(Alarm.MAX_CALENDAR_TAG_CHARS)
        )
    }

    fun updateChallengeRepeatCount(count: Int) {
        _uiState.value = _uiState.value.copy(
            challengeRepeatCount = count.coerceIn(1, Alarm.MAX_CHALLENGE_REPEAT_COUNT)
        )
    }

    fun updateSnoozeEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(snoozeEnabled = enabled)
    }

    fun updateAutoDeleteAfterDismiss(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoDeleteAfterDismiss = enabled)
    }

    /** Adds a tag at the end of the scan order. False when the id is blank or the list is full. */
    fun addNfcTag(id: String, name: String = ""): Boolean {
        val before = _uiState.value.nfcTagId
        if (NfcTagIds.normalize(id).isEmpty() || NfcTagList.parse(before).size >= NfcTagList.MAX_TAGS) {
            return false
        }
        _uiState.value = _uiState.value.copy(nfcTagId = NfcTagList.add(before, NfcTag(id, name)))
        return true
    }

    /** Removes the tag at [index] and hands it back, so the editor can offer Undo. */
    fun removeNfcTag(index: Int): NfcTag? {
        val tags = NfcTagList.parse(_uiState.value.nfcTagId)
        val removed = tags.getOrNull(index) ?: return null
        _uiState.value = _uiState.value.copy(nfcTagId = NfcTagList.remove(_uiState.value.nfcTagId, index))
        return removed
    }

    /** Puts a removed tag back where it was. */
    fun restoreNfcTag(index: Int, tag: NfcTag) {
        val withTag = NfcTagList.add(_uiState.value.nfcTagId, tag)
        val last = NfcTagList.parse(withTag).lastIndex
        _uiState.value = _uiState.value.copy(
            nfcTagId = NfcTagList.move(withTag, last, index.coerceIn(0, last))
        )
    }

    fun moveNfcTag(from: Int, to: Int) {
        _uiState.value = _uiState.value.copy(nfcTagId = NfcTagList.move(_uiState.value.nfcTagId, from, to))
    }

    /**
     * Fills this alarm's own copy from a saved entry. A tag joins the end of
     * the scan order; a photo is copied to the alarm's own file on save.
     */
    fun applySavedReference(reference: SavedReference) {
        when (reference.referenceType) {
            SavedReferenceType.NFC -> addNfcTag(reference.value, reference.name)
            SavedReferenceType.BARCODE -> updateBarcodeValue(reference.value)
            SavedReferenceType.WIFI -> updateWifiDismissSsid(reference.value)
            SavedReferenceType.PHOTO -> updatePhotoMatchUri(reference.value)
            null -> Unit
        }
    }

    /**
     * Saves what's in a dismiss field to Settings for other alarms. A photo
     * gets a file of its own there, so retaking this alarm's photo leaves
     * the saved one alone.
     */
    fun saveReferenceForReuse(type: SavedReferenceType, value: String, name: String = "") {
        viewModelScope.launch {
            val id = UUID.randomUUID().toString()
            val stored = if (type == SavedReferenceType.PHOTO) {
                withContext(ioDispatcher) {
                    runCatching { PhotoMatcher.copyReference(context, value, PhotoMatcher.savedPhotoName(id)) }
                        .getOrNull()
                } ?: value
            } else {
                value
            }
            preferencesManager.update { settings ->
                val saved = SavedReferences.decode(settings.savedChallengeReferences)
                settings.copy(
                    savedChallengeReferences = SavedReferences.encode(
                        SavedReferences.add(saved, type, name = name, value = stored, id = id)
                    )
                )
            }
        }
    }

    fun updateBarcodeOpenLink(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(barcodeOpenLink = enabled)
    }

    fun updateRandomSavedTarget(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(randomSavedTarget = enabled)
    }

    fun updatePlaceChallengeExit(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(placeChallengeExitEnabled = enabled)
    }

    fun updateBarcodeValue(value: String) {
        _uiState.value = _uiState.value.copy(barcodeValue = value)
    }

    fun updateSpotifyUri(uri: String) {
        _uiState.value = _uiState.value.copy(spotifyUri = uri)
    }

    fun updateDismissAction(type: String, payload: String? = null) {
        _uiState.value = _uiState.value.copy(
            dismissActionType = type,
            dismissActionPayload = if (type == "NONE") {
                ""
            } else {
                payload ?: _uiState.value.dismissActionPayload
            }
        )
    }

    fun updateHue(enabled: Boolean, preWakeMinutes: Int? = null) {
        _uiState.value = _uiState.value.copy(
            hueEnabled = enabled,
            huePreWakeMinutes = preWakeMinutes ?: _uiState.value.huePreWakeMinutes
        )
    }

    fun updatePhotoMatchUri(uri: String) {
        applyResult { it.copy(photoMatchUri = uri) }
    }

    /**
     * Copies a gallery photo into app storage as the alarm's reference, so it
     * keeps working if the original is deleted or the picker's access runs
     * out. Runs in viewModelScope (off the main thread, since a gallery photo
     * can be big) so turning the phone mid-save doesn't lose it.
     */
    fun savePickedReferencePhoto(uri: Uri, referenceKey: Long, onDone: (saved: Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                PhotoMatcher.decodePicked(context, uri)?.let { bitmap ->
                    try {
                        runCatching { PhotoMatcher.saveReference(context, referenceKey, bitmap) }.getOrNull()
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            if (saved != null) updatePhotoMatchUri(saved)
            onDone(saved != null)
        }
    }

    fun updateChallengeChain(chain: String) { _uiState.value = _uiState.value.copy(challengeChain = chain) }
    fun updateProgressiveSnooze(enabled: Boolean) { _uiState.value = _uiState.value.copy(progressiveSnooze = enabled) }
    fun updateBackupSound(enabled: Boolean, delaySec: Int? = null) {
        _uiState.value = _uiState.value.copy(backupSoundEnabled = enabled, backupSoundDelaySec = delaySec ?: _uiState.value.backupSoundDelaySec)
    }
    fun updateSunriseSimulation(enabled: Boolean, minutes: Int? = null) {
        _uiState.value = _uiState.value.copy(sunriseSimulation = enabled, sunriseMinutes = minutes ?: _uiState.value.sunriseMinutes)
    }
    fun updateFiringBackgroundImage(uri: String) {
        val trimmed = uri.trim()
        applyResult {
            it.copy(
                firingBackgroundImageUri = trimmed,
                firingBackgroundImageEnabled = trimmed.isNotBlank()
            )
        }
    }
    fun updateFiringBackgroundImageEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(
            firingBackgroundImageEnabled = enabled && _uiState.value.firingBackgroundImageUri.isNotBlank()
        )
    }
    fun updateFiringBackgroundBlur(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(firingBackgroundBlurEnabled = enabled)
    }
    fun clearFiringBackgroundImage() {
        _uiState.value = _uiState.value.copy(
            firingBackgroundImageEnabled = false,
            firingBackgroundImageUri = "",
            firingBackgroundBlurEnabled = true
        )
    }
    fun updateSpecificDate(date: String) {
        val s = _uiState.value
        // Typed a character at a time, so only a whole new date counts.
        val moved = date != s.specificDate && runCatching { LocalDate.parse(date.trim()) }.isSuccess
        _uiState.value = s.copy(specificDate = date, isEnabled = s.isEnabled || moved)
    }
    fun updateProfileName(name: String) { _uiState.value = _uiState.value.copy(profileName = name) }
    fun updateShiftPattern(pattern: String) {
        _uiState.value = _uiState.value.withShiftPattern(pattern, LocalDateTime.now())
    }
    fun updateShiftPatternStartDate(date: String) {
        _uiState.value = _uiState.value.copy(shiftPatternStartDate = date)
    }
    fun updateTimezonePolicy(policy: String) {
        val fixed = policy == Alarm.TIMEZONE_POLICY_FIXED
        _uiState.value = _uiState.value.copy(
            timezonePolicy = if (fixed) Alarm.TIMEZONE_POLICY_FIXED else Alarm.TIMEZONE_POLICY_LOCAL,
            fixedTimezoneId = if (fixed) {
                _uiState.value.fixedTimezoneId.ifBlank { ZoneId.systemDefault().id }
            } else {
                ""
            }
        )
    }
    fun updateFixedTimezoneId(zoneId: String) {
        _uiState.value = _uiState.value.copy(fixedTimezoneId = zoneId)
    }
    fun updateEarlyDismiss(minutes: Int) { _uiState.value = _uiState.value.copy(earlyDismissMinutes = minutes) }
    fun updateGuardian(enabled: Boolean, phone: String? = null, delaySec: Int? = null) {
        _uiState.value = _uiState.value.copy(
            guardianEnabled = enabled,
            guardianPhone = phone ?: _uiState.value.guardianPhone,
            guardianDelaySec = delaySec ?: _uiState.value.guardianDelaySec
        )
    }
    fun updateLocationDismiss(enabled: Boolean) { _uiState.value = _uiState.value.copy(locationDismissEnabled = enabled) }
    fun updateLocationDismissTarget(latitude: Double, longitude: Double) {
        if (!LocationDismissPolicy.hasTarget(latitude, longitude)) return
        applyResult {
            it.copy(
                locationDismissEnabled = true,
                locationDismissLat = latitude,
                locationDismissLng = longitude
            )
        }
    }
    fun updateLocationDismissRadius(radiusMeters: Int) {
        _uiState.value = _uiState.value.copy(
            locationDismissRadius = LocationDismissPolicy.coerceRadius(radiusMeters)
        )
    }
    fun updateSkipPlace(enabled: Boolean) { _uiState.value = _uiState.value.copy(skipPlaceEnabled = enabled) }
    fun updateSkipPlaceTarget(latitude: Double, longitude: Double) {
        if (!LocationDismissPolicy.hasTarget(latitude, longitude)) return
        applyResult { it.copy(skipPlaceEnabled = true, skipPlaceLat = latitude, skipPlaceLng = longitude) }
    }
    private val _skipPlaceSaving = MutableStateFlow(SkipPlaceSaving.IDLE)
    val skipPlaceSaving: StateFlow<SkipPlaceSaving> = _skipPlaceSaving.asStateFlow()

    /** Saves where the phone is now as the place this alarm stays quiet at. */
    fun saveSkipPlaceHere() {
        if (_skipPlaceSaving.value == SkipPlaceSaving.LOOKING) return
        _skipPlaceSaving.value = SkipPlaceSaving.LOOKING
        viewModelScope.launch {
            val here = PlaceFixes(context).here()
            here?.let { updateSkipPlaceTarget(it.latitude, it.longitude) }
            _skipPlaceSaving.value = if (here == null) SkipPlaceSaving.FAILED else SkipPlaceSaving.SAVED
        }
    }
    fun updateSkipPlaceRadius(meters: Int) {
        _uiState.value = _uiState.value.copy(skipPlaceRadius = SkipPlacePolicy.coerceRadius(meters))
    }
    fun updateWifiDismissSsid(ssid: String) { _uiState.value = _uiState.value.copy(wifiDismissSsid = ssid) }
    fun updateInternetRadioUrl(url: String) { _uiState.value = _uiState.value.copy(internetRadioUrl = url) }
    fun updateFlashlightStrobe(enabled: Boolean) { _uiState.value = _uiState.value.copy(flashlightStrobe = enabled) }
    fun updateMorningRoutine(routine: String) { _uiState.value = _uiState.value.copy(morningRoutine = routine) }
    // v1.4.0 setters
    fun updateHardwareButtonAction(action: String) {
        val sanitized = when (action.uppercase()) {
            "SNOOZE", "DISMISS" -> action.uppercase()
            else -> "NONE"
        }
        _uiState.value = _uiState.value.copy(hardwareButtonAction = sanitized)
    }
    fun updateDismissAtRingtoneEnd(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(dismissAtRingtoneEnd = enabled)
    }
    fun updateHoldToDismiss(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(holdToDismissEnabled = enabled)
    }
    fun updateRingtonePool(pool: String) {
        // Normalise: trim each URI, drop blanks, dedupe while preserving order.
        val cleaned = pool.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(",")
        _uiState.value = _uiState.value.copy(ringtonePool = cleaned)
    }
    // v1.5.0 setters
    fun updateSolarOffset(minutes: Int) {
        // Clamp ±12h so a typo can't strand an alarm off the day grid.
        _uiState.value = _uiState.value.copy(solarOffsetMinutes = minutes.coerceIn(-720, 720))
    }
    fun updateSolarAnchor(anchor: String) {
        val sanitized = if (anchor.uppercase() == "SUNSET") "SUNSET" else "SUNRISE"
        _uiState.value = _uiState.value.copy(solarAnchor = sanitized)
    }

    fun clearSaveError() {
        _uiState.value = _uiState.value.copy(saveError = null)
    }

    fun computeForecast() {
        viewModelScope.launch {
            val s = _uiState.value
            val probe = Alarm(
                hour = s.hour,
                minute = s.minute,
                repeatDays = s.repeatDays,
                repeatWeekInterval = s.repeatWeekInterval,
                repeatWeekAnchorDate = s.repeatWeekAnchorDate,
                monthlyDay = s.monthlyDay,
                monthlyWeekdayOrdinal = s.monthlyWeekdayOrdinal,
                monthlyWeekday = s.monthlyWeekday,
                specificDate = s.specificDate,
                solarOffsetMinutes = s.solarOffsetMinutes,
                solarAnchor = s.solarAnchor,
                shiftPattern = s.shiftPattern,
                shiftPatternStartDate = s.shiftPatternStartDate,
                timezonePolicy = s.timezonePolicy,
                fixedTimezoneId = s.fixedTimezoneId,
                skipOnHolidays = s.skipOnHolidays,
                isEnabled = true
            ).sanitized()
            val settings = preferencesManager.getCurrentSettings()
            val zone = java.time.ZoneId.systemDefault()
            val entries = mutableListOf<ForecastEntry>()
            var cursor = java.time.ZonedDateTime.now()
            repeat(forecastRingCount(probe)) {
                val raw = calculator.calculate(probe, cursor)
                if (raw <= 0L) return@repeat
                val adj = com.sysadmindoc.alarmclock.domain.VacationAlarmPolicy
                    .adjustTrigger(probe, raw, settings, zone) { a, from ->
                        calculator.calculate(a, from)
                    }
                entries.add(ForecastEntry(adj.triggerTime, adj.skippedByVacation))
                cursor = java.time.Instant.ofEpochMilli(raw)
                    .atZone(zone)
                    .plusMinutes(1)
            }
            // Saving keeps a changed next ring while the schedule stays the same.
            val stored = if (s.isEditing) repository.getById(alarmId) else null
            val shown = if (stored?.ringsOnTheSameScheduleAs(probe) == true) entries.withOneOffRing(stored) else entries
            _uiState.value = _uiState.value.copy(forecastDates = shown)
        }
    }

    private fun String.toChallengeReferenceLabel(): String = context.getString(
        when (this) {
            "NFC_SCAN" -> R.string.alarm_edit_challenge_ref_nfc
            "BARCODE_SCAN" -> R.string.alarm_edit_challenge_ref_barcode
            "PHOTO_MATCH" -> R.string.alarm_edit_challenge_ref_photo
            "WIFI_CONNECT" -> R.string.alarm_edit_challenge_ref_wifi
            else -> R.string.alarm_edit_challenge_ref_generic
        }
    )

    fun save(onComplete: () -> Unit) = saveDraft(onComplete, asTemplate = false)

    /**
     * Stores this editor's setup as the one new alarms start from, under the
     * same checks as saving. The alarm itself isn't saved, and nothing that
     * makes it this alarm (id, on or off, next ring, one-off date) goes along.
     */
    fun saveAsNewAlarmTemplate(onSaved: () -> Unit) = saveDraft(onSaved, asTemplate = true)

    private suspend fun storeNewAlarmTemplate(alarm: Alarm) {
        // The template keeps a photo of its own, so retaking this alarm's
        // photo later doesn't change what new alarms start with.
        val photo = withContext(ioDispatcher) {
            if (alarm.photoMatchUri.isBlank()) {
                PhotoMatcher.deleteTemplatePhoto(context)
                ""
            } else {
                PhotoMatcher.copyReference(context, alarm.photoMatchUri, PhotoMatcher.TEMPLATE_PHOTO_FILE)
                    ?: alarm.photoMatchUri
            }
        }
        val json = NewAlarmTemplate.encode(alarm.copy(photoMatchUri = photo))
        preferencesManager.update { it.copy(newAlarmTemplate = json) }
    }

    private fun saveDraft(onComplete: () -> Unit, asTemplate: Boolean) {
        // Re-entrancy guard: a fast double-tap on the Save button would otherwise
        // create two alarm rows. The state flag still updates, but races against
        // recomposition; this synchronous check is reliable.
        if (_uiState.value.isSaving) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true, saveError = null)
            val s = _uiState.value

            // Physical-challenge readiness preflight: refuse to save an alarm whose
            // dismiss challenge has no registered reference, because it could never
            // be dismissed. Hardware/permission gaps only warn (handled in the UI);
            // missing references are a hard block.
            val missingReferences = missingChallengeReferences(
                challengeType = s.challengeType,
                challengeChain = s.challengeChain,
                references = ChallengeReferences(
                    nfcTagId = s.nfcTagId,
                    barcodeValue = s.barcodeValue,
                    photoMatchUri = s.photoMatchUri,
                    wifiDismissSsid = s.wifiDismissSsid
                )
            )
            if (missingReferences.isNotEmpty()) {
                val labels = missingReferences.joinToString(", ") { it.toChallengeReferenceLabel() }
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    saveError = context.getString(R.string.alarm_edit_save_error_missing_refs, labels)
                )
                return@launch
            }
            if (
                s.locationDismissEnabled &&
                !LocationDismissPolicy.hasTarget(s.locationDismissLat, s.locationDismissLng)
            ) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    saveError = context.getString(R.string.alarm_edit_save_error_location)
                )
                return@launch
            }
            if (s.skipPlaceEnabled && !LocationDismissPolicy.hasTarget(s.skipPlaceLat, s.skipPlaceLng)) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    saveError = context.getString(R.string.alarm_edit_save_error_skip_place)
                )
                return@launch
            }

            val alarm = Alarm(
                id = if (s.isEditing) alarmId else 0,
                hour = s.hour,
                minute = s.minute,
                label = s.label,
                isEnabled = if (s.isEditing) s.isEnabled else true,
                repeatDays = s.repeatDays,
                ringtoneUri = s.ringtoneUri,
                vibrationEnabled = s.vibrationEnabled,
                vibrationIntensity = s.vibrationIntensity,
                volume = s.volume,
                overrideSystemVolume = s.overrideSystemVolume,
                gradualVolumeSeconds = s.gradualVolumeSeconds,
                snoozeDurationMinutes = s.snoozeDurationMinutes,
                maxSnoozeCount = s.maxSnoozeCount,
                showOnLockScreen = s.showOnLockScreen,
                challengeType = s.challengeType,
                group = s.group,
                flashWake = s.flashWake,
                vibrationPattern = s.vibrationPattern,
                createdAt = if (s.isEditing && s.createdAt > 0) s.createdAt else System.currentTimeMillis(),
                ttsEnabled = s.ttsEnabled,
                walkStepsRequired = s.walkStepsRequired,
                requiredSquats = s.requiredSquats,
                memoryGridSize = s.memoryGridSize,
                memoryPatternLength = s.memoryPatternLength,
                simonSequenceLength = s.simonSequenceLength,
                emojiPairs = s.emojiPairs,
                wakeConfirmEnabled = s.wakeConfirmEnabled,
                wakeConfirmDelayMinutes = s.wakeConfirmDelayMinutes,
                smartAlarmEnabled = s.smartAlarmEnabled,
                smartAlarmWindowMinutes = s.smartAlarmWindowMinutes,
                skipOnHolidays = s.skipOnHolidays,
                nfcTagId = s.nfcTagId,
                barcodeValue = s.barcodeValue,
                spotifyUri = s.spotifyUri,
                dismissActionType = s.dismissActionType,
                dismissActionPayload = s.dismissActionPayload,
                hueEnabled = s.hueEnabled,
                huePreWakeMinutes = s.huePreWakeMinutes,
                photoMatchUri = s.photoMatchUri,
                challengeChain = s.challengeChain,
                progressiveSnooze = s.progressiveSnooze,
                backupSoundEnabled = s.backupSoundEnabled,
                backupSoundDelaySec = s.backupSoundDelaySec,
                sunriseSimulation = s.sunriseSimulation,
                sunriseMinutes = s.sunriseMinutes,
                specificDate = s.specificDate,
                profileName = s.profileName,
                earlyDismissMinutes = s.earlyDismissMinutes,
                guardianEnabled = s.guardianEnabled,
                guardianPhone = s.guardianPhone,
                guardianDelaySec = s.guardianDelaySec,
                locationDismissEnabled = s.locationDismissEnabled,
                locationDismissLat = s.locationDismissLat,
                locationDismissLng = s.locationDismissLng,
                locationDismissRadius = s.locationDismissRadius,
                wifiDismissSsid = s.wifiDismissSsid,
                internetRadioUrl = s.internetRadioUrl,
                flashlightStrobe = s.flashlightStrobe,
                morningRoutine = s.morningRoutine,
                hardwareButtonAction = s.hardwareButtonAction,
                dismissAtRingtoneEnd = s.dismissAtRingtoneEnd,
                holdToDismissEnabled = s.holdToDismissEnabled,
                ringtonePool = s.ringtonePool,
                solarOffsetMinutes = s.solarOffsetMinutes,
                solarAnchor = s.solarAnchor,
                vibrationDelaySeconds = s.vibrationDelaySeconds,
                weatherEarlyMinutes = s.weatherEarlyMinutes,
                firingBackgroundImageEnabled = s.firingBackgroundImageEnabled,
                firingBackgroundImageUri = s.firingBackgroundImageUri,
                firingBackgroundBlurEnabled = s.firingBackgroundBlurEnabled,
                shiftPattern = s.shiftPattern,
                shiftPatternStartDate = s.shiftPatternStartDate,
                timezonePolicy = s.timezonePolicy,
                fixedTimezoneId = s.fixedTimezoneId,
                skipCalendarTag = s.skipCalendarTag,
                challengeRepeatCount = s.challengeRepeatCount,
                snoozeEnabled = s.snoozeEnabled,
                monthlyDay = s.monthlyDay,
                monthlyWeekdayOrdinal = s.monthlyWeekdayOrdinal,
                monthlyWeekday = s.monthlyWeekday,
                monthlyNoticeDays = s.monthlyNoticeDays,
                monthlyHeadsUpDays = s.monthlyHeadsUpDays,
                repeatWeekInterval = s.repeatWeekInterval,
                repeatWeekAnchorDate = s.repeatWeekAnchorDate,
                barcodeOpenLink = s.barcodeOpenLink,
                autoDeleteAfterDismiss = s.autoDeleteAfterDismiss,
                snoozeCutoffMinute = s.snoozeCutoffMinute,
                soundDelaySeconds = s.soundDelaySeconds,
                wakeConfirmAnswerSeconds = s.wakeConfirmAnswerSeconds,
                wakeConfirmRounds = s.wakeConfirmRounds,
                placeChallengeExitEnabled = s.placeChallengeExitEnabled,
                speakLabelWhileRinging = s.speakLabelWhileRinging,
                randomSavedTarget = s.randomSavedTarget,
                skipPlaceEnabled = s.skipPlaceEnabled,
                skipPlaceLat = s.skipPlaceLat,
                skipPlaceLng = s.skipPlaceLng,
                skipPlaceRadius = s.skipPlaceRadius
            ).sanitized()

            // A snoozed alarm that needs its challenge to stop can't lose that
            // challenge before it rings again, or the next ring would end
            // without one. Stopping when the sound ends would do the same.
            val stored = if (s.isEditing) repository.getById(alarmId) else null
            if (stored != null && SnoozedAlarmLock.isLocked(context, stored) &&
                (!SnoozeCapPolicy.hasDismissGate(alarm) || alarm.dismissAtRingtoneEnd)
            ) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    saveError = context.getString(R.string.snoozed_challenge_refused)
                )
                return@launch
            }

            try {
                if (asTemplate) {
                    storeNewAlarmTemplate(alarm)
                    _uiState.value = _uiState.value.copy(isSaving = false)
                    onComplete()
                    return@launch
                }
                // A photo picked from the template is shared; this alarm gets its own copy.
                // The save replaces the stored row, so what the editor doesn't
                // show comes from that row: the list place under Manual sort,
                // a "pause until a date", and a changed next ring while the
                // days and times it belongs to are the same.
                val toSave = withContext(ioDispatcher) {
                    val keptOneOff = stored?.takeIf { it.ringsOnTheSameScheduleAs(alarm) }
                    alarm.copy(
                        photoMatchUri = PhotoMatcher.adoptForAlarm(context, alarm.photoMatchUri, alarm.createdAt),
                        sortOrder = stored?.sortOrder ?: 0,
                        pausedUntilMillis = stored?.pausedUntilMillis ?: 0L,
                        oneOffRingAt = keptOneOff?.oneOffRingAt.orEmpty(),
                        oneOffReplacesDate = keptOneOff?.oneOffReplacesDate.orEmpty()
                    )
                }
                val savedId = repository.save(toSave)
                val savedAlarm = toSave.copy(
                    id = if (s.isEditing) alarmId else savedId
                )
                if (stored != null && !stored.ringsOnTheSameScheduleAs(savedAlarm)) {
                    // A skip belongs to the times the alarm had. A new sound or
                    // label leaves it alone.
                    SkippedOccurrences.clear(context, savedAlarm.id)
                }
                if (savedAlarm.isEnabled) {
                    scheduler.schedule(savedAlarm)
                } else {
                    // Edit flow may have just disabled the alarm — make sure any
                    // previously-armed AlarmManager / worker entry is torn down.
                    if (s.isEditing) scheduler.cancel(alarmId)
                    scheduler.syncBedtimeDndRule()
                }
                onComplete()
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    saveError = context.getString(
                        if (asTemplate) R.string.alarm_edit_template_save_failed else R.string.alarm_edit_save_error_generic
                    )
                )
            }
        }
    }
}
