package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.references.SurpriseTargets
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.LongPressThreshold
import com.sysadmindoc.alarmclock.domain.NfcScanStep
import com.sysadmindoc.alarmclock.domain.NfcTagList
import com.sysadmindoc.alarmclock.domain.SnoozeCapPolicy
import com.sysadmindoc.alarmclock.domain.SnoozeCutoff
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmSoundDelay
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.*
import com.sysadmindoc.alarmclock.ui.components.touchExploration
import com.sysadmindoc.alarmclock.ui.references.savedReferenceTitle
import com.sysadmindoc.alarmclock.util.DistanceText
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import com.sysadmindoc.alarmclock.R

data class FiringUiState(
    val alarm: Alarm? = null,
    /** A "Test now" ring: the screen shows a Test marker and an End test button. */
    val isTestRun: Boolean = false,
    /**
     * Opened by hand on a snoozed alarm to end it early (#84): when the snooze
     * ends. 0 for a ring. Nothing rings and nothing snoozes on this screen.
     */
    val earlyDismissUntil: Long = 0L,
    /**
     * False until [AlarmFiringViewModel.loadAlarm] has resolved the alarm row and
     * decided whether a challenge is required.
     *
     * Dismiss MUST stay locked while this is false. The initial state has
     * `challenge == null`, which reads as "no challenge configured" — so before
     * this flag existed, Dismiss was live during the whole load window (a Room
     * read plus DataStore, event-stats and weather-cache reads). Tapping Dismiss
     * the instant the ringing screen appeared — exactly what a person reaching
     * for a screaming phone does — turned the alarm off without ever showing the
     * challenge (issue #43).
     */
    val alarmLoaded: Boolean = false,
    val challenge: Challenge? = null,
    val challengeSolved: Boolean = false,
    val shakeCount: Int = 0,
    val sequenceTappedIndices: Set<Int> = emptySet(),
    val memoryPhase: MemoryPhase = MemoryPhase.SHOWING,
    // While the pattern plays: the position in it whose tile is lit, or -1 between tiles.
    val memoryShowingStep: Int = -1,
    val memoryTappedIndices: Set<Int> = emptySet(),
    val wrongAttempts: Int = 0,
    val totalWrongAttempts: Int = 0,
    val challengeStartedAtMillis: Long = 0L,
    // F3: Typing challenge
    val typingInput: String = "",
    // Voice phrase challenge
    val voiceTranscript: String = "",
    val voiceStatus: String = "",
    val voiceStatusTone: ChallengeNoticeTone = ChallengeNoticeTone.PROGRESS,
    // Handwriting challenge
    val handwritingStatus: String = "",
    val handwritingStatusTone: ChallengeNoticeTone = ChallengeNoticeTone.PROGRESS,
    val handwritingBusy: Boolean = false,
    // F4: Walk-steps challenge
    val currentSteps: Int = 0,
    val walkStatus: String = "",
    val walkFallbackAllowed: Boolean = false,
    // F2: NFC scan status
    val nfcScanStatus: String = "",
    /** Tags of the current NFC step already read in order. */
    val nfcTagsScanned: Int = 0,
    // F1: Barcode scan status
    val barcodeScanStatus: String = "",
    /**
     * True once the camera read the alarm's saved code. A step swapped for
     * math after a camera failure never sets it, so the alarm's "open the
     * link" option (#69) only follows a real scan.
     */
    val barcodeScanned: Boolean = false,
    // F16: Photo match status
    val photoMatchStatus: String = "",
    // v1.2.0: Mission chaining. currentChallengeIndex and totalChallenges
    // count every step of every round.
    val currentChallengeIndex: Int = 0,
    val totalChallenges: Int = 1,
    /** How many times the whole chain runs, and how many steps one run has. */
    val challengeRounds: Int = 1,
    val stepsPerRound: Int = 1,
    // v1.2.0: Squat challenge
    val squatCount: Int = 0,
    // v1.2.0: Motivational quote
    val motivationalQuote: String = "",
    // v1.2.0: Maze challenge
    val mazeCurrentPos: Int = 0,
    // v1.2.0: Wi-Fi challenge
    val wifiCurrentSsid: String = "",
    val wifiStatus: String = "",
    // v1.4.0: Count-the-Sheep challenge
    val sheepTapped: Int = 0,
    val sheepWrongTaps: Int = 0,
    // v1.5.0: Simon-says state
    val simonPlayingIndex: Int = -1,       // -1 = idle; otherwise the lit pad
    val simonInputIndices: List<Int> = emptyList(),
    val simonErrorFlash: Boolean = false,
    // v1.5.0: Date-backwards input buffer
    val dateBackwardsInput: String = "",
    // v1.6.0: RPS challenge
    val rpsPlayerWins: Int = 0,
    val rpsComputerWins: Int = 0,
    val rpsRounds: List<RpsRoundResult> = emptyList(),
    // v1.6.0: Emoji memory challenge
    val emojiMemoryPhase: EmojiMemoryPhase = EmojiMemoryPhase.REVEALING,
    val emojiFlippedIndices: Set<Int> = emptySet(),
    val emojiMatchedIndices: Set<Int> = emptySet(),
    // v1.6.0: Typing speed challenge
    val typingSpeedInput: String = "",
    val typingSpeedStartTime: Long = 0L,
    // v1.6.0: Wordle challenge
    val wordleGuesses: List<String> = emptyList(),
    val wordleCurrentInput: String = "",
    val wordleGameOver: Boolean = false,
    // PVT challenge
    val pvtTrialIndex: Int = 0,
    val pvtReactionTimes: List<Long> = emptyList(),
    val pvtStimulusShown: Boolean = false,
    val pvtStimulusShownAt: Long = 0L,
    val pvtWaiting: Boolean = false,
    val pvtLastReaction: Long? = null,
    val pvtFailed: Boolean = false,
    // v1.15.0: Push-up challenge
    val pushUpCount: Int = 0,
    // v1.15.0: Plank hold challenge
    val plankHoldSeconds: Int = 0,
    val plankHoldActive: Boolean = false,
    // Sensor-backed exercise (squat/push-up) fallback when no accelerometer is present.
    val exerciseStatus: String = "",
    val exerciseFallbackAllowed: Boolean = false,
    val challengeBypassAvailable: Boolean = false,
    val challengeBypassRemainingSeconds: Int = -1,
    val locationDismissReady: Boolean = false,
    val locationDismissDistanceMeters: Float? = null,
    val locationDismissStatus: String = "",
    val weatherTemp: String? = null,
    val weatherDescription: String? = null,
    val firedEarlyForWeather: Boolean = false,
    // Snooze cap. snoozesRemaining is null when the alarm is uncapped.
    val snoozesUsed: Int = 0,
    val snoozesRemaining: Int? = null,
    val snoozeAllowed: Boolean = true,
    /** When this ring can no longer be snoozed ("No snoozing after 7:30"), or null. */
    val snoozeCutoffAt: Long? = null,
    /** The cutoff has come: Snooze is refused, or ends an alarm with no challenge. */
    val pastSnoozeCutoff: Boolean = false,
    /** When the held-back sound starts, or null once it plays or if it never waited. */
    val soundStartsAt: Long? = null,
    /** Set when a challenge was swapped out, so the screen can say why. */
    val challengeNotice: String = "",
    /** Sentences "I can't get to it" costs this ring, or 0 when the alarm doesn't offer it. */
    val placeExitCost: Int = 0,
    /** Which of the exit's sentences is up, out of how many. 0 when it wasn't used on this step. */
    val placeExitSentence: Int = 0,
    val placeExitSentences: Int = 0,
    /** Names of the saved targets "Surprise me" picked, by the challenge that asks for them. */
    val surpriseNames: Map<ChallengeType, String> = emptyMap()
) {
    /** Name of the saved code or photo the step on screen asks for, or "" when it's the alarm's own. */
    val surpriseName: String get() = surpriseNames[challenge?.type].orEmpty()
    val requiresLocationDismiss: Boolean get() = alarm?.locationDismissEnabled == true
    val requiresChallenge: Boolean get() {
        val type = alarm?.challengeType ?: "NONE"
        return challenge != null ||
            alarm?.challengeChain?.isNotBlank() == true ||
            type != "NONE" ||
            requiresLocationDismiss
    }
    // The accessibility bypass is deliberately outside the alarmLoaded gate: its
    // timer only starts once a challenge exists, and it is the escape hatch that
    // guarantees an alarm can always eventually be turned off.
    val wakeChallengeReady: Boolean get() =
        challengeBypassAvailable || (alarmLoaded && (challengeSolved || challenge == null))
    /** True while the step on screen only works in one place and typing can stand in for it. */
    val placeExitOffered: Boolean get() =
        placeExitCost > 0 && !challengeSolved && !canDismiss && PlaceChallengeExit.isPlaceBound(challenge?.type)
    val canDismiss: Boolean get() {
        val locationReady = !requiresLocationDismiss || locationDismissReady || challengeBypassAvailable
        return wakeChallengeReady && locationReady
    }
    /** 1-based round the current step belongs to. */
    val currentRound: Int get() = currentChallengeIndex / stepsPerRound.coerceAtLeast(1) + 1
    /** 1-based position of the current step inside its round. */
    val stepInRound: Int get() = currentChallengeIndex % stepsPerRound.coerceAtLeast(1) + 1
}

data class ChallengeAudioDuckingPreference(
    val enabled: Boolean = false,
    val volumePercent: Int = 35,
    /** #78: 0 keeps the alarm quiet for the whole challenge. */
    val idleResumeSeconds: Int = 0
)

/**
 * Builds the challenge for one chain step.
 *
 * Pure and top-level so the `customPhrases` wiring is directly testable — the
 * generator has always merged the user's phrases, but the firing path used to
 * call it without them, leaving `Settings → Custom typing phrases` inert (issue #43).
 */
internal fun buildChallenge(
    type: ChallengeType,
    alarm: Alarm,
    customPhrases: String,
    customPhrasesOnly: Boolean = false,
    photoReadable: Boolean = true
): Challenge? = when (type) {
    ChallengeType.NONE -> null
    ChallengeType.WALK_STEPS -> Challenge.WalkChallenge(requiredSteps = alarm.walkStepsRequired)
    // A reference-backed challenge with no reference matched anything, so it
    // was a no-op with a small grey hint. The editor blocks saving one, but a
    // backup or share import can still land it. Fall back to something the
    // user can actually solve instead of unlocking the alarm for free.
    ChallengeType.NFC_SCAN -> {
        val tags = NfcTagList.parse(alarm.nfcTagId)
        if (tags.isEmpty()) substituteChallenge(customPhrases)
        else Challenge.NfcChallenge(tags = tags)
    }
    ChallengeType.BARCODE_SCAN ->
        if (alarm.barcodeValue.isBlank()) substituteChallenge(customPhrases)
        else Challenge.BarcodeChallenge(registeredValue = alarm.barcodeValue)
    ChallengeType.PHOTO_MATCH ->
        if (alarm.photoMatchUri.isBlank() || !photoReadable) substituteChallenge(customPhrases)
        else Challenge.PhotoMatchChallenge(referencePhotoUri = alarm.photoMatchUri)
    ChallengeType.SQUAT -> Challenge.SquatChallenge(requiredSquats = alarm.requiredSquats)
    ChallengeType.MEMORY_PATTERN ->
        ChallengeGenerator.memoryPattern(alarm.memoryGridSize, alarm.memoryPatternLength)
    ChallengeType.SIMON_SAYS -> ChallengeGenerator.simonSays(alarm.simonSequenceLength)
    ChallengeType.EMOJI_MEMORY -> ChallengeGenerator.emojiMemory(alarm.emojiPairs)
    ChallengeType.PUSH_UP -> Challenge.PushUpChallenge(requiredPushUps = 10)
    ChallengeType.PLANK_HOLD -> Challenge.PlankHoldChallenge(requiredSeconds = 30)
    // The editor forces an SSID and stores it on the alarm, but the generator
    // has no access to it and built the challenge with a blank requirement, so
    // any connected network dismissed the alarm.
    ChallengeType.WIFI_CONNECT ->
        if (alarm.wifiDismissSsid.isBlank()) substituteChallenge(customPhrases)
        else Challenge.WifiChallenge(requiredSsid = alarm.wifiDismissSsid)
    else -> ChallengeGenerator.generate(type, customPhrases, customPhrasesOnly)
}

/** Stand-in for a challenge whose saved reference is missing. */
internal fun substituteChallenge(customPhrases: String): Challenge? =
    ChallengeGenerator.generate(ChallengeType.MATH_MEDIUM, customPhrases)

/**
 * True when [type] needs a saved reference that [alarm] does not have, so
 * [buildChallenge] will substitute something solvable.
 */
internal fun challengeReferenceMissing(type: ChallengeType, alarm: Alarm): Boolean = when (type) {
    ChallengeType.NFC_SCAN -> !NfcTagList.hasTags(alarm.nfcTagId)
    ChallengeType.BARCODE_SCAN -> alarm.barcodeValue.isBlank()
    ChallengeType.PHOTO_MATCH -> alarm.photoMatchUri.isBlank()
    ChallengeType.WIFI_CONNECT -> alarm.wifiDismissSsid.isBlank()
    else -> false
}

/** The line under a location-dismiss alarm that says how far the user still has to go. */
internal fun locationDismissStatusText(
    context: android.content.Context,
    outsideFence: Boolean,
    distanceMeters: Int,
    remainingMeters: Int
): String = if (outsideFence) {
    context.getString(R.string.alarmfiring_location_confirmed, DistanceText.short(distanceMeters))
} else {
    context.getString(
        R.string.alarmfiring_location_still_inside,
        DistanceText.short(distanceMeters),
        DistanceText.short(remainingMeters)
    )
}

@HiltViewModel
class AlarmFiringViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext
    private val appContext: android.content.Context,
    savedStateHandle: SavedStateHandle,
    private val repository: AlarmRepository,
    private val eventRepository: com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository,
    private val preferencesManager: com.sysadmindoc.alarmclock.data.preferences.PreferencesManager,
    private val weatherRepository: com.sysadmindoc.alarmclock.data.repository.WeatherRepository,
    private val digitalInkChallengeRecognizer: DigitalInkChallengeRecognizer
) : ViewModel() {

    private val alarmId: Long = savedStateHandle.get<Long>(AlarmScheduler.EXTRA_ALARM_ID) ?: -1
    private val scheduledAt: Long = savedStateHandle.get<Long>(AlarmScheduler.EXTRA_SCHEDULED_AT) ?: 0L
    private val isTestRun: Boolean = savedStateHandle.get<Boolean>(AlarmTestRun.EXTRA_TEST_RUN) == true

    private val earlyDismissUntil: Long =
        if (!isTestRun && savedStateHandle.get<Boolean>(AlarmFireDismissContract.EXTRA_EARLY_DISMISS) == true) {
            savedStateHandle.get<Long>(AlarmScheduler.EXTRA_SCHEDULED_AT) ?: 0L
        } else {
            0L
        }

    /** When this alarm first rang, the same through its snoozes and the wake check. 0 when unknown. */
    private val occurrenceAt: Long by lazy {
        AlarmRuntimeState.occurrenceTime(
            appContext,
            alarmId,
            savedStateHandle.get<Long>(AlarmScheduler.EXTRA_SCHEDULED_AT) ?: 0L
        )
    }
    private val placeExitRing: String get() = PlaceChallengeExit.ringKey(alarmId, occurrenceAt)

    private val _uiState = MutableStateFlow(FiringUiState(isTestRun = isTestRun, earlyDismissUntil = earlyDismissUntil))
    val uiState: StateFlow<FiringUiState> = _uiState.asStateFlow()

    /**
     * v1.5.1: One-shot signal that the firing activity should close itself
     * (alarm row disappeared between schedule and fire — DB corruption,
     * manual row delete, etc.). Without this the activity would render a
     * blank firing screen with no user feedback and no way to clear it.
     */
    private val _finish = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val finishEvents: SharedFlow<Unit> = _finish.asSharedFlow()

    /** False until the alarm loads, and for good when that alarm has snooze switched off. */
    private val alarmTakesSnooze: Flow<Boolean> = _uiState
        .map { it.alarm?.snoozeEnabled == true }
        .distinctUntilChanged()

    /** Exposes the global flip-to-snooze preference so the Activity only registers
     *  the orientation listener when the user has actually opted in and the
     *  ringing alarm can be snoozed at all. */
    val flipToSnoozeEnabled: StateFlow<Boolean> = combine(
        preferencesManager.settings.map { it.flipToSnoozeEnabled },
        alarmTakesSnooze
    ) { enabled, takesSnooze -> enabled && takesSnooze }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Whether the user has opted into motivational quotes on the firing screen. */
    val showMotivationalQuotes: StateFlow<Boolean> = preferencesManager.settings
        .map { it.showMotivationalQuotes }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val reduceMotionAndFlashing: StateFlow<Boolean> = preferencesManager.settings
        .map { it.reduceMotionAndFlashing }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val holdToDismissMillis: StateFlow<Int> = preferencesManager.settings
        .map { it.holdToDismissMillis }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LongPressThreshold.DEFAULT_MILLIS)

    /** v1.4.0: Whether "cover the phone" snooze is enabled globally. */
    val coverToSnoozeEnabled: StateFlow<Boolean> = combine(
        preferencesManager.settings.map { it.coverToSnoozeEnabled },
        alarmTakesSnooze
    ) { enabled, takesSnooze -> enabled && takesSnooze }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** "Ignore taps while covered": the activity drops touches while the sensor reads covered. */
    val pocketGuardEnabled: StateFlow<Boolean> = preferencesManager.settings
        .map { it.pocketGuardEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _screenCovered = MutableStateFlow(false)

    /** True while taps are being ignored because the proximity sensor is covered. */
    val screenCovered: StateFlow<Boolean> = _screenCovered.asStateFlow()

    fun setScreenCovered(covered: Boolean) {
        _screenCovered.value = covered
    }

    val firingControlMode: StateFlow<String> = preferencesManager.settings
        .map { it.firingControlMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "hybrid")

    /** One-tap snooze lengths shown under Snooze, as picked in Settings. */
    val snoozeChoices: StateFlow<List<Int>> = preferencesManager.settings
        .map { SnoozeLength.decodeFiringChoices(it.firingSnoozeChoices) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, SnoozeLength.DEFAULT_FIRING_CHOICES)

    val challengeAudioDucking: StateFlow<ChallengeAudioDuckingPreference> =
        preferencesManager.settings
            .map {
                ChallengeAudioDuckingPreference(
                    enabled = it.challengeAudioDuckingEnabled,
                    volumePercent = it.challengeAudioDuckPercent,
                    idleResumeSeconds = it.challengeAudioIdleResumeSeconds
                )
            }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                ChallengeAudioDuckingPreference()
            )

    // #78: with a resume time set, the alarm stays quiet only while someone is
    // working on the challenge. True from a tap, a typed letter or sensor
    // progress until that many seconds pass with none.
    private val _challengeRecentlyTouched = MutableStateFlow(false)
    val challengeRecentlyTouched: StateFlow<Boolean> = _challengeRecentlyTouched.asStateFlow()
    private var challengeIdleJob: kotlinx.coroutines.Job? = null

    fun noteChallengeInteraction() {
        val seconds = challengeAudioDucking.value.idleResumeSeconds
        if (seconds <= 0) return
        _challengeRecentlyTouched.value = true
        challengeIdleJob?.cancel()
        challengeIdleJob = viewModelScope.launch {
            kotlinx.coroutines.delay(seconds * 1_000L)
            _challengeRecentlyTouched.value = false
        }
    }

    // v1.2.0: Challenge chain list built from alarm config
    private var challengeChainTypes: List<ChallengeType> = emptyList()
    private var currentAlarm: Alarm? = null
    private var surpriseNames: Map<ChallengeType, String> = emptyMap()

    init {
        loadAlarm()
        viewModelScope.launch {
            AlarmSoundDelay.waiting.collect {
                _uiState.value = _uiState.value.copy(soundStartsAt = AlarmSoundDelay.soundStartsAt(alarmId))
            }
        }
    }

    private fun loadAlarm() {
        viewModelScope.launch {
            // Dismiss is locked until alarmLoaded flips true, so any failure to
            // resolve the alarm MUST still unlock it. A ringing alarm the user
            // cannot turn off is far worse than a skipped challenge — fail open.
            try {
                loadAlarmInternal()
            } catch (error: Exception) {
                android.util.Log.e("AlarmFiringViewModel", "Failed to load firing alarm", error)
                _uiState.value = _uiState.value.copy(alarmLoaded = true)
            }
        }
    }

    private suspend fun loadAlarmInternal() {
        // v1.5.1: Signal the activity to finish if the row disappeared
        // between schedule and fire. Also sanitise the row so corrupt
        // challengeType / vibrationPattern don't make it into the UI.
        val stored = repository.getById(alarmId)?.sanitized() ?: run {
            _uiState.value = _uiState.value.copy(alarmLoaded = true)
            _finish.tryEmit(Unit)
            return
        }
        currentAlarm = stored
        val challengeType = try {
            ChallengeType.valueOf(stored.challengeType)
        } catch (_: Exception) {
            ChallengeType.NONE
        }

        // v1.2.0: Build challenge chain or single challenge
        val chainTypes = if (stored.challengeChain.isNotBlank()) {
            stored.challengeChain.split(",").mapNotNull { name ->
                try { ChallengeType.valueOf(name.trim()) } catch (_: Exception) { null }
            }
        } else if (challengeType != ChallengeType.NONE) {
            listOf(challengeType)
        } else {
            emptyList()
        }
        // v1.2.0: Adaptive difficulty — escalate if user snoozes a lot
        // Read recent events to decide if we should bump difficulty
        val firingSettings = preferencesManager.getCurrentSettings()
        customPhrases = firingSettings.customTypingPhrases
        customPhrasesOnly = firingSettings.customPhrasesOnly
        val alarm = withSurpriseTargets(stored, chainTypes, firingSettings.savedChallengeReferences)
        currentAlarm = alarm
        val adaptiveDifficultyEnabled = firingSettings.adaptiveDifficultyEnabled
        val adaptedChain = if (adaptiveDifficultyEnabled && chainTypes.isNotEmpty()) {
            try {
                val recentStats = eventRepository.getStats()
                if (recentStats.snoozeRate > 50) {
                    chainTypes.map { type ->
                        when (type) {
                            ChallengeType.MATH_EASY -> ChallengeType.MATH_MEDIUM
                            ChallengeType.MATH_MEDIUM -> ChallengeType.MATH_HARD
                            else -> type
                        }
                    }
                } else chainTypes
            } catch (_: Exception) { chainTypes }
        } else chainTypes
        // The whole chain runs as one round, repeated as many times as the
        // alarm asks. Every repeat builds a fresh challenge, so a repeated
        // math step is a new problem each time.
        val rounds = if (adaptedChain.isEmpty()) {
            1
        } else {
            alarm.challengeRepeatCount.coerceIn(1, Alarm.MAX_CHALLENGE_REPEAT_COUNT)
        }
        challengeChainTypes = List(rounds) { adaptedChain }.flatten()

        if (ChallengeType.PHOTO_MATCH in adaptedChain && alarm.photoMatchUri.isNotBlank()) {
            photoReadable = canReadPhoto(alarm.photoMatchUri)
        }
        val firstChallenge = if (adaptedChain.isNotEmpty()) {
            buildChallengeForType(adaptedChain[0], alarm)
        } else {
            null
        }
        val firstChallengeNotice = adaptedChain.firstOrNull()
            ?.let { substituteNotice(it, alarm) }
            .orEmpty()
        val hasLocationDismissTarget = LocationDismissPolicy.hasTarget(
            alarm.locationDismissLat,
            alarm.locationDismissLng
        )
        val locationDismissActive = alarm.locationDismissEnabled && hasLocationDismissTarget

        // A translation supplies its own set rather than translating ours.
        val quotes = appContext.resources.getStringArray(R.array.motivational_quotes)
        val quote = quotes.randomOrNull().orEmpty()

        val weatherSettings = preferencesManager.getCachedSettings()
        val haveLocation = weatherSettings.lastKnownLatitude != 0.0 || weatherSettings.lastKnownLongitude != 0.0
        val cached = weatherRepository.getCachedWeather(
            latitude = weatherSettings.lastKnownLatitude.takeIf { haveLocation },
            longitude = weatherSettings.lastKnownLongitude.takeIf { haveLocation }
        )
        val weatherTemp = cached?.current?.temperature?.let { temp ->
            val unit = cached.currentUnits?.temperature ?: ""
            "${temp.toInt()}$unit"
        }
        val weatherDesc = cached?.current?.weatherCode?.let { code ->
            appContext.getString(
                com.sysadmindoc.alarmclock.data.remote.WeatherCodes.describeRes(code)
            )
        }

        // A test counts its snoozes apart from the real alarm's.
        val snoozesUsed = if (isTestRun) {
            AlarmTestRun.snoozeCount(appContext, alarm.id)
        } else {
            AlarmRuntimeState.snoozeCount(appContext, alarm.id)
        }
        // A test rings at any time of day, so the alarm's cutoff isn't used for it.
        val cutoffAt = if (isTestRun) null else AlarmRuntimeState.snoozeCutoffAt(appContext, alarm, scheduledAt)
        val untilCutoff = cutoffAt?.let { it - SNOOZE_CUTOFF_LEAD_MS - System.currentTimeMillis() }
        val pastCutoff = untilCutoff != null && untilCutoff <= 0L
        _uiState.value = FiringUiState(
            alarm = alarm,
            isTestRun = isTestRun,
            earlyDismissUntil = earlyDismissUntil,
            alarmLoaded = true,
            snoozesUsed = snoozesUsed,
            snoozesRemaining = SnoozeCapPolicy.snoozesRemaining(alarm, snoozesUsed),
            snoozeAllowed = SnoozeCapPolicy.canSnooze(alarm, snoozesUsed, pastCutoff),
            snoozeCutoffAt = cutoffAt,
            pastSnoozeCutoff = pastCutoff,
            soundStartsAt = AlarmSoundDelay.soundStartsAt(alarmId),
            challengeNotice = firstChallengeNotice,
            placeExitCost = if (alarm.placeChallengeExitEnabled) {
                PlaceChallengeExit.sentencesFor(appContext, placeExitRing)
            } else {
                0
            },
            surpriseNames = surpriseNames,
            challenge = firstChallenge,
            challengeSolved = adaptedChain.isEmpty(),
            challengeStartedAtMillis = if (firstChallenge != null) System.currentTimeMillis() else 0L,
            totalChallenges = maxOf(challengeChainTypes.size, 1),
            currentChallengeIndex = 0,
            challengeRounds = rounds,
            stepsPerRound = maxOf(adaptedChain.size, 1),
            motivationalQuote = quote,
            mazeCurrentPos = (firstChallenge as? Challenge.MazeChallenge)?.startPos ?: 0,
            locationDismissReady = !locationDismissActive,
            locationDismissStatus = when {
                !alarm.locationDismissEnabled -> ""
                !hasLocationDismissTarget -> appContext.getString(R.string.alarmfiring_no_saved_place_is_set_so)
                else -> appContext.getString(
                    R.string.alarmfiring_waiting_for_a_location_fix_leave,
                    DistanceText.short(LocationDismissPolicy.coerceRadius(alarm.locationDismissRadius))
                )
            },
            weatherTemp = weatherTemp,
            weatherDescription = weatherDesc,
            firedEarlyForWeather = alarm.weatherEarlyMinutes > 0 && weatherDesc != null &&
                com.sysadmindoc.alarmclock.domain.AlarmScheduler.isSnowOrIceCode(
                    cached?.current?.weatherCode ?: 0
                )
        )
        if (untilCutoff != null && !pastCutoff) {
            viewModelScope.launch {
                kotlinx.coroutines.delay(untilCutoff)
                _uiState.value = _uiState.value.copy(
                    pastSnoozeCutoff = true,
                    snoozeAllowed = SnoozeCapPolicy.canSnooze(alarm, snoozesUsed, pastCutoff = true)
                )
            }
        }
        // #75: the saved forecast only counts for an hour, so after a night
        // there was none and the weather chip stayed empty. Fetch one now.
        if (cached == null) {
            com.sysadmindoc.alarmclock.data.repository.WeatherRepository.queryFor(weatherSettings)
                ?.let { refreshFiringWeather(alarm, it) }
        }
        // Start Simon sequence playback when Simon is the very first challenge.
        if (firstChallenge is Challenge.SimonSaysChallenge) {
            playSimonSequence(firstChallenge)
        }
        // Start emoji reveal when emoji memory is the very first challenge.
        if (firstChallenge is Challenge.EmojiMemoryChallenge) {
            startEmojiReveal(firstChallenge)
        }
        if (firstChallenge is Challenge.MemoryPatternChallenge) {
            playMemoryPattern(firstChallenge)
        }
        if (firstChallenge != null) {
            launchChallengeBypassTimer()
        } else if (locationDismissActive) {
            launchChallengeBypassTimer()
        }
    }

    private fun launchChallengeBypassTimer() {
        viewModelScope.launch {
            val settings = preferencesManager.getCachedSettings()
            // Some challenges can't be done without seeing them, so with a screen
            // reader on the way past them is there whatever Settings says.
            if (!settings.challengeBypassEnabled) {
                appContext.touchExploration().first { it }
                if (_uiState.value.canDismiss) return@launch
            }
            val delaySec = settings.challengeBypassDelaySeconds
            for (remaining in delaySec downTo 1) {
                _uiState.value = _uiState.value.copy(challengeBypassRemainingSeconds = remaining)
                kotlinx.coroutines.delay(1000)
                if (_uiState.value.canDismiss) return@launch
            }
            _uiState.value = _uiState.value.copy(
                challengeBypassAvailable = true,
                challengeBypassRemainingSeconds = 0
            )
        }
    }

    /**
     * Custom typing/voice phrases from Settings. Cached once per firing so the
     * DataStore read never lands on the alarm hot path. Before this was plumbed
     * through, `Settings → Custom typing phrases` was written to DataStore and
     * round-tripped through backup but never reached the generator, so TYPING /
     * VOICE_PHRASE always drew from the built-in list only (issue #43).
     */
    private var customPhrases: String = ""
    private var customPhrasesOnly: Boolean = false

    private fun buildChallengeForType(type: ChallengeType, alarm: Alarm): Challenge? =
        buildChallenge(type, alarm, customPhrases, customPhrasesOnly, photoReadable)

    /**
     * "Surprise me": the alarm with this ring's saved targets in place of its
     * own. It keeps its own where none was picked or a picked photo won't open.
     */
    private suspend fun withSurpriseTargets(alarm: Alarm, types: List<ChallengeType>, savedJson: String): Alarm {
        if (!alarm.randomSavedTarget) return alarm
        val saved = SavedReferences.decode(savedJson)
        val names = mutableMapOf<ChallengeType, String>()
        var ringing = alarm
        types.toSet().forEach { type ->
            val kind = SavedReferenceType.forChallenge(type.name) ?: return@forEach
            val target = SurpriseTargets.pick(appContext, alarm.id, kind, saved, occurrenceAt, remember = !isTestRun)
                ?: return@forEach
            if (kind == SavedReferenceType.PHOTO && !canReadPhoto(target.value)) return@forEach
            val title = savedReferenceTitle(appContext, target, SavedReferences.ofType(saved, kind).indexOf(target))
            ringing = SurpriseTargets.applyTo(ringing, target, title)
            // The tag step names its tag itself.
            if (kind != SavedReferenceType.NFC) names[type] = title
        }
        surpriseNames = names
        return ringing
    }

    /** False when the alarm's saved photo is gone or damaged, so no photo could match it. */
    private var photoReadable = true

    // Dismiss stays locked until this answers, so a photo behind a storage app
    // that never does counts as unreadable.
    private suspend fun canReadPhoto(uri: String): Boolean {
        val reading = viewModelScope.async(Dispatchers.IO) { PhotoMatcher.canRead(appContext, uri) }
        return withTimeoutOrNull(PHOTO_READ_TIMEOUT_MILLIS) { reading.await() } ?: false
    }

    /** Why [buildChallenge] gives a math problem in place of [type]; empty when it doesn't. */
    private fun substituteNotice(type: ChallengeType, alarm: Alarm): String = when {
        challengeReferenceMissing(type, alarm) ->
            appContext.getString(R.string.firing_challenge_reference_missing)
        type == ChallengeType.PHOTO_MATCH && !photoReadable ->
            appContext.getString(R.string.firing_challenge_photo_unreadable)
        else -> ""
    }

    fun proceedToNextChallenge() {
        val nextIndex = _uiState.value.currentChallengeIndex + 1
        val alarm = currentAlarm ?: return
        if (nextIndex >= challengeChainTypes.size) {
            // All challenges complete
            _uiState.value = _uiState.value.copy(challengeSolved = true)
            return
        }
        val nextType = challengeChainTypes[nextIndex]
        val nextChallenge = buildChallengeForType(nextType, alarm)
        _uiState.value = _uiState.value.copy(
            currentChallengeIndex = nextIndex,
            challenge = nextChallenge,
            challengeNotice = substituteNotice(nextType, alarm),
            placeExitSentence = 0,
            placeExitSentences = 0,
            challengeSolved = false,
            shakeCount = 0,
            squatCount = 0,
            pushUpCount = 0,
            plankHoldSeconds = 0,
            plankHoldActive = false,
            exerciseStatus = "",
            exerciseFallbackAllowed = false,
            currentSteps = 0,
            walkStatus = "",
            walkFallbackAllowed = false,
            sequenceTappedIndices = emptySet(),
            memoryPhase = MemoryPhase.SHOWING,
            memoryShowingStep = -1,
            memoryTappedIndices = emptySet(),
            typingInput = "",
            voiceTranscript = "",
            voiceStatus = "",
            handwritingStatus = "",
            handwritingBusy = false,
            wrongAttempts = 0,
            nfcScanStatus = "",
            nfcTagsScanned = 0,
            barcodeScanStatus = "",
            photoMatchStatus = "",
            mazeCurrentPos = (nextChallenge as? Challenge.MazeChallenge)?.startPos ?: 0,
            wifiCurrentSsid = "",
            wifiStatus = "",
            sheepTapped = 0,
            sheepWrongTaps = 0,
            simonPlayingIndex = -1,
            simonInputIndices = emptyList(),
            simonErrorFlash = false,
            dateBackwardsInput = "",
            rpsPlayerWins = 0,
            rpsComputerWins = 0,
            rpsRounds = emptyList(),
            emojiMemoryPhase = EmojiMemoryPhase.REVEALING,
            emojiFlippedIndices = emptySet(),
            emojiMatchedIndices = emptySet(),
            typingSpeedInput = "",
            typingSpeedStartTime = 0L,
            wordleGuesses = emptyList(),
            wordleCurrentInput = "",
            wordleGameOver = false,
            pvtTrialIndex = 0,
            pvtReactionTimes = emptyList(),
            pvtStimulusShown = false,
            pvtStimulusShownAt = 0L,
            pvtWaiting = false,
            pvtLastReaction = null,
            pvtFailed = false
        )
        // Kick off Simon playback whenever the new challenge is Simon-says.
        if (nextChallenge is Challenge.SimonSaysChallenge) {
            playSimonSequence(nextChallenge)
        }
        // Kick off emoji reveal when the new challenge is emoji memory.
        if (nextChallenge is Challenge.EmojiMemoryChallenge) {
            startEmojiReveal(nextChallenge)
        }
        if (nextChallenge is Challenge.MemoryPatternChallenge) {
            playMemoryPattern(nextChallenge)
        } else {
            memoryJob?.cancel()
        }
    }

    // Math challenge - check answer. A wrong pick swaps in a new problem, so
    // tapping through the four choices can't stand in for working it out.
    fun submitMathAnswer(correct: Boolean) {
        if (correct) {
            proceedToNextChallenge()
        } else {
            val current = _uiState.value.challenge
            _uiState.value = _uiState.value.copy(
                challenge = (current as? Challenge.MathChallenge)?.let(::freshMathProblem) ?: current,
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    private fun freshMathProblem(current: Challenge.MathChallenge): Challenge.MathChallenge =
        generateSequence { ChallengeGenerator.generate(current.type) as? Challenge.MathChallenge }
            .take(5)
            .firstOrNull { it.expression != current.expression }
            ?: current

    // Shake challenge - update count from sensor
    fun updateShakeCount(count: Int) {
        noteChallengeInteraction()
        val challenge = _uiState.value.challenge as? Challenge.ShakeChallenge ?: return
        _uiState.value = _uiState.value.copy(shakeCount = count)
        if (count >= challenge.requiredShakes) {
            proceedToNextChallenge()
        }
    }

    // Sequence challenge - tap a number
    fun tapSequenceNumber(index: Int) {
        val challenge = _uiState.value.challenge as? Challenge.SequenceChallenge ?: return
        val tapped = _uiState.value.sequenceTappedIndices
        val nextExpectedIndex = tapped.size
        val tappedNumber = challenge.numbers[index]
        val expectedNumber = challenge.correctOrder[nextExpectedIndex]

        if (tappedNumber == expectedNumber) {
            val newTapped = tapped + index
            _uiState.value = _uiState.value.copy(sequenceTappedIndices = newTapped)
            if (newTapped.size == challenge.numbers.size) {
                proceedToNextChallenge()
            }
        } else {
            // Wrong - reset
            _uiState.value = _uiState.value.copy(
                sequenceTappedIndices = emptySet(),
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    // F3: Typing challenge
    fun updateTypingInput(text: String) {
        noteChallengeInteraction()
        _uiState.value = _uiState.value.copy(typingInput = text)
    }

    fun submitTyping() {
        val challenge = _uiState.value.challenge as? Challenge.TypingChallenge ?: return
        if (_uiState.value.typingInput.trim().equals(challenge.phrase, ignoreCase = true)) {
            if (_uiState.value.placeExitSentence < _uiState.value.placeExitSentences) {
                showExitSentence(_uiState.value.placeExitSentence + 1, after = challenge.phrase)
            } else {
                proceedToNextChallenge()
            }
        } else {
            _uiState.value = _uiState.value.copy(
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    /**
     * "I can't get to it": sentences to type take the place of a step that
     * only works in one place. The step keeps its spot in the chain, and a
     * test ring shows the price without counting it.
     */
    fun exitPlaceChallenge() {
        if (!_uiState.value.placeExitOffered) return
        noteChallengeInteraction()
        _uiState.value = _uiState.value.copy(
            placeExitSentences = if (isTestRun) {
                _uiState.value.placeExitCost
            } else {
                PlaceChallengeExit.use(appContext, placeExitRing)
            },
            challengeNotice = "",
            nfcScanStatus = "",
            nfcTagsScanned = 0,
            barcodeScanStatus = "",
            photoMatchStatus = "",
            wifiCurrentSsid = "",
            wifiStatus = ""
        )
        showExitSentence(1, after = null)
    }

    private fun showExitSentence(number: Int, after: String?) {
        val phrases = ChallengeGenerator.phrasePool(customPhrases, customPhrasesOnly)
        val phrase = phrases.filter { it != after }.randomOrNull() ?: phrases.first()
        _uiState.value = _uiState.value.copy(
            challenge = Challenge.TypingChallenge(phrase = phrase),
            placeExitSentence = number,
            typingInput = "",
            wrongAttempts = 0
        )
    }

    fun submitVoicePhrase(recognizedText: String) {
        val challenge = _uiState.value.challenge as? Challenge.VoicePhraseChallenge ?: return
        val cleanTranscript = recognizedText.trim()
        if (VoicePhraseMatcher.matches(challenge.phrase, cleanTranscript)) {
            _uiState.value = _uiState.value.copy(
                voiceTranscript = cleanTranscript,
                voiceStatus = appContext.getString(R.string.alarmfiring_voice_matched),
                voiceStatusTone = ChallengeNoticeTone.SUCCESS
            )
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                voiceTranscript = cleanTranscript,
                voiceStatus = if (cleanTranscript.isBlank()) {
                    appContext.getString(R.string.alarmfiring_voice_no_phrase)
                } else {
                    appContext.getString(R.string.alarmfiring_voice_heard, cleanTranscript)
                },
                voiceStatusTone = ChallengeNoticeTone.PROBLEM,
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    fun submitHandwriting(strokes: List<InkStroke>, width: Float, height: Float) {
        val challenge = _uiState.value.challenge as? Challenge.HandwritingChallenge ?: return
        if (strokes.none { it.points.size >= 2 }) {
            markHandwritingWrong(appContext.getString(R.string.alarmfiring_handwriting_draw_first))
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                handwritingBusy = true,
                handwritingStatus = appContext.getString(R.string.alarmfiring_handwriting_checking),
                handwritingStatusTone = ChallengeNoticeTone.PROGRESS
            )
            val result = digitalInkChallengeRecognizer.recognize(
                DigitalInkRecognitionRequest(
                    strokes = strokes,
                    canvasWidth = width,
                    canvasHeight = height,
                    expectedText = challenge.targetText
                )
            )
            when {
                !result.isAvailable -> _uiState.value = _uiState.value.copy(
                    handwritingBusy = false,
                    handwritingStatus = result.unavailableReason
                        ?: appContext.getString(R.string.alarmfiring_handwriting_recognition_is_unavailable_type_the),
                    handwritingStatusTone = ChallengeNoticeTone.PROBLEM
                )
                HandwritingChallengeMatcher.matches(challenge.targetText, result.candidates) -> {
                    _uiState.value = _uiState.value.copy(
                        handwritingBusy = false,
                        handwritingStatus = appContext.getString(R.string.alarmfiring_handwriting_matched),
                        handwritingStatusTone = ChallengeNoticeTone.SUCCESS
                    )
                    proceedToNextChallenge()
                }
                else -> markHandwritingWrong(
                    message = result.candidates.firstOrNull()?.let { candidate ->
                        appContext.getString(R.string.alarmfiring_recognized_draw_again, candidate, challenge.targetText)
                    } ?: appContext.getString(R.string.alarmfiring_no_handwriting_match_draw_again, challenge.targetText)
                )
            }
        }
    }

    fun submitHandwritingFallback(text: String) {
        val challenge = _uiState.value.challenge as? Challenge.HandwritingChallenge ?: return
        val cleanText = text.trim()
        if (HandwritingChallengeMatcher.matches(challenge.targetText, listOf(cleanText))) {
            _uiState.value = _uiState.value.copy(
                handwritingStatus = appContext.getString(R.string.alarmfiring_handwriting_typed_matched),
                handwritingStatusTone = ChallengeNoticeTone.SUCCESS
            )
            proceedToNextChallenge()
        } else {
            markHandwritingWrong(
                if (cleanText.isBlank()) {
                    appContext.getString(R.string.alarmfiring_handwriting_type_or_draw)
                } else {
                    appContext.getString(
                        R.string.alarmfiring_handwriting_typed_mismatch,
                        cleanText,
                        challenge.targetText
                    )
                }
            )
        }
    }

    private fun markHandwritingWrong(message: String) {
        if (_uiState.value.challenge !is Challenge.HandwritingChallenge) return
        _uiState.value = _uiState.value.copy(
            handwritingBusy = false,
            handwritingStatus = message,
            handwritingStatusTone = ChallengeNoticeTone.PROBLEM,
            wrongAttempts = _uiState.value.wrongAttempts + 1,
            totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
        )
    }

    // F4: Walk-steps challenge
    fun updateStepCount(steps: Int) {
        noteChallengeInteraction()
        val challenge = _uiState.value.challenge as? Challenge.WalkChallenge ?: return
        _uiState.value = _uiState.value.copy(currentSteps = steps)
        if (steps >= challenge.requiredSteps) {
            proceedToNextChallenge()
        }
    }

    fun onWalkChallengeUnavailable(message: String) {
        if (_uiState.value.challenge !is Challenge.WalkChallenge) return
        _uiState.value = _uiState.value.copy(
            walkStatus = message,
            walkFallbackAllowed = true
        )
    }

    fun continueWalkChallengeWithoutSensor() {
        if (_uiState.value.challenge !is Challenge.WalkChallenge) return
        if (!_uiState.value.walkFallbackAllowed) return
        proceedToNextChallenge()
    }

    // F2: NFC scan challenge
    // Several tags are read in their saved order. A wrong tag keeps the ones
    // already read, and the tag just accepted read again while the phone is
    // still on it is ignored rather than counted as a mistake.
    fun onNfcTagDetected(tagId: String) {
        val state = _uiState.value
        val challenge = state.challenge as? Challenge.NfcChallenge ?: return
        if (state.challengeSolved) return
        when (val step = NfcTagList.scan(challenge.tags, state.nfcTagsScanned, tagId)) {
            is NfcScanStep.Next -> _uiState.value = state.copy(
                nfcTagsScanned = step.scanned,
                nfcScanStatus = ""
            )
            NfcScanStep.Done -> proceedToNextChallenge()
            NfcScanStep.Repeat -> Unit
            NfcScanStep.Wrong -> _uiState.value = state.copy(
                nfcScanStatus = appContext.getString(R.string.alarmfiring_nfc_wrong_tag),
                wrongAttempts = state.wrongAttempts + 1,
                totalWrongAttempts = state.totalWrongAttempts + 1
            )
        }
    }

    // F1: Barcode/QR scan challenge. The scanner's callbacks carry the step
    // they were made for. Codes and camera errors already queued when a step
    // ends still arrive, and they must not count against the next step or
    // reopen a solved one. Each step builds a new challenge, so a repeat
    // round with the same code is still a different step here.
    private fun isCurrentBarcodeStep(from: Challenge.BarcodeChallenge): Boolean =
        _uiState.value.challenge === from && !_uiState.value.challengeSolved

    fun onBarcodeDetected(value: String, from: Challenge.BarcodeChallenge) {
        if (!isCurrentBarcodeStep(from)) return
        if (BarcodeChallengeMatcher.matches(value, from.registeredValue)) {
            _uiState.value = _uiState.value.copy(barcodeScanned = true)
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                barcodeScanStatus = appContext.getString(R.string.alarmfiring_barcode_wrong_code),
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    fun onBarcodeCameraFailed(from: Challenge.BarcodeChallenge) {
        if (!isCurrentBarcodeStep(from)) return
        handleTechnicalFailure("BARCODE_CAMERA_FAILED")
    }

    // v1.2.0: Maze challenge - move to adjacent cell
    fun tapMazeCell(cellIndex: Int) {
        val challenge = _uiState.value.challenge as? Challenge.MazeChallenge ?: return
        val currentPos = _uiState.value.mazeCurrentPos
        val size = challenge.gridSize

        // Check adjacency (up/down/left/right only)
        val currentRow = currentPos / size
        val currentCol = currentPos % size
        val targetRow = cellIndex / size
        val targetCol = cellIndex % size
        val isAdjacent = (kotlin.math.abs(currentRow - targetRow) + kotlin.math.abs(currentCol - targetCol)) == 1

        if (!isAdjacent || cellIndex in challenge.walls) return

        _uiState.value = _uiState.value.copy(mazeCurrentPos = cellIndex)
        if (cellIndex == challenge.endPos) {
            proceedToNextChallenge()
        }
    }

    // v1.2.0: Wi-Fi challenge - update current SSID
    fun updateWifiSsid(ssid: String) {
        val challenge = _uiState.value.challenge as? Challenge.WifiChallenge ?: return
        _uiState.value = _uiState.value.copy(
            wifiCurrentSsid = ssid,
            wifiStatus = "",
        )
        if (challenge.requiredSsid.isBlank() && ssid.isNotBlank()) {
            proceedToNextChallenge()
        } else if (ssid == challenge.requiredSsid) {
            proceedToNextChallenge()
        }
    }

    /**
     * Android only reveals the connected SSID to an app holding a location
     * permission, so the check can be impossible through no fault of the user.
     * Offering "continue anyway" turned the challenge into a one-tap bypass
     * from anywhere, so swap in a solvable challenge instead and say why.
     */
    fun onWifiChallengeUnavailable(message: String) {
        val alarm = currentAlarm ?: _uiState.value.alarm ?: return
        if (_uiState.value.challenge !is Challenge.WifiChallenge) return
        val substitute = buildChallengeForType(WIFI_SUBSTITUTE_CHALLENGE, alarm) ?: return
        _uiState.value = _uiState.value.copy(
            challenge = substitute,
            challengeSolved = false,
            challengeStartedAtMillis = System.currentTimeMillis(),
            wifiCurrentSsid = "",
            wifiStatus = message,
        )
    }

    fun onLocationDismissLocation(latitude: Double, longitude: Double) {
        val alarm = currentAlarm ?: _uiState.value.alarm ?: return
        if (!alarm.locationDismissEnabled) return
        val result = LocationDismissPolicy.check(
            targetLatitude = alarm.locationDismissLat,
            targetLongitude = alarm.locationDismissLng,
            radiusMeters = alarm.locationDismissRadius,
            currentLatitude = latitude,
            currentLongitude = longitude
        )
        if (result == null) {
            _uiState.value = _uiState.value.copy(
                locationDismissReady = true,
                locationDismissDistanceMeters = null,
                locationDismissStatus = appContext.getString(R.string.alarmfiring_location_not_locked)
            )
            return
        }

        val distance = result.distanceMeters.toInt()
        val remaining = (result.radiusMeters - distance).coerceAtLeast(0)
        _uiState.value = _uiState.value.copy(
            locationDismissReady = result.outsideFence,
            locationDismissDistanceMeters = result.distanceMeters,
            locationDismissStatus = locationDismissStatusText(
                appContext,
                outsideFence = result.outsideFence,
                distanceMeters = distance,
                remainingMeters = remaining
            )
        )
    }

    fun onLocationDismissUnavailable(message: String) {
        val alarm = currentAlarm ?: _uiState.value.alarm ?: return
        if (!alarm.locationDismissEnabled) return
        _uiState.value = _uiState.value.copy(
            locationDismissReady = false,
            locationDismissStatus = message
        )
    }

    /**
     * Entry point for hardware or service failures (the shake watchdog,
     * no NFC adapter). Swaps the active challenge for MATH_MEDIUM for the
     * rest of this ring.
     */
    fun handleTechnicalFailure(errorCode: String) {
        val alarm = currentAlarm ?: _uiState.value.alarm ?: return
        // Defensive: don't loop if math itself fails (unlikely as it has no dependencies).
        if (_uiState.value.challenge?.type == ChallengeType.MATH_MEDIUM) return

        val substitute = buildChallengeForType(ChallengeType.MATH_MEDIUM, alarm) ?: return
        _uiState.value = _uiState.value.copy(
            challenge = substitute,
            challengeSolved = false,
            challengeNotice = appContext.getString(R.string.firing_challenge_technical_failure),
            // Reset state related to sensor-backed progress
            shakeCount = 0,
            nfcScanStatus = "",
            nfcTagsScanned = 0
        )
        Log.w("AlarmFiringViewModel", "Technical failure ($errorCode); swapped to Math fallback")
    }

    // v1.2.0: Squat challenge
    fun updateSquatCount(count: Int) {
        noteChallengeInteraction()
        val challenge = _uiState.value.challenge as? Challenge.SquatChallenge ?: return
        _uiState.value = _uiState.value.copy(squatCount = count)
        if (count >= challenge.requiredSquats) {
            proceedToNextChallenge()
        }
    }

    // v1.15.0: Push-up challenge
    fun updatePushUpCount(count: Int) {
        noteChallengeInteraction()
        val challenge = _uiState.value.challenge as? Challenge.PushUpChallenge ?: return
        _uiState.value = _uiState.value.copy(pushUpCount = count)
        if (count >= challenge.requiredPushUps) {
            proceedToNextChallenge()
        }
    }

    /**
     * Sensor-backed exercise challenges (squat/push-up) have no accelerometer on
     * some devices. Without a fallback the alarm would be undismissable, so
     * surface a "Continue without sensor" affordance exactly like the walk/wifi
     * challenges do.
     */
    fun onExerciseChallengeUnavailable(message: String) {
        val challenge = _uiState.value.challenge
        if (challenge !is Challenge.SquatChallenge && challenge !is Challenge.PushUpChallenge) return
        _uiState.value = _uiState.value.copy(
            exerciseStatus = message,
            exerciseFallbackAllowed = true
        )
    }

    fun continueExerciseChallengeWithoutSensor() {
        val challenge = _uiState.value.challenge
        if (challenge !is Challenge.SquatChallenge && challenge !is Challenge.PushUpChallenge) return
        if (!_uiState.value.exerciseFallbackAllowed) return
        proceedToNextChallenge()
    }

    // v1.15.0: Plank hold challenge — accumulate seconds while the phone is held level
    private var plankJob: kotlinx.coroutines.Job? = null

    fun onPlankHoldStart() {
        if (_uiState.value.challenge !is Challenge.PlankHoldChallenge) return
        if (_uiState.value.plankHoldActive) return
        _uiState.value = _uiState.value.copy(plankHoldActive = true)
        plankJob?.cancel()
        plankJob = viewModelScope.launch {
            val challenge = _uiState.value.challenge as? Challenge.PlankHoldChallenge ?: return@launch
            var elapsed = _uiState.value.plankHoldSeconds
            while (elapsed < challenge.requiredSeconds) {
                kotlinx.coroutines.delay(1000)
                if (!_uiState.value.plankHoldActive) return@launch
                elapsed++
                _uiState.value = _uiState.value.copy(plankHoldSeconds = elapsed)
                if (elapsed >= challenge.requiredSeconds) {
                    proceedToNextChallenge()
                    return@launch
                }
            }
        }
    }

    fun onPlankHoldBreak() {
        plankJob?.cancel()
        _uiState.value = _uiState.value.copy(plankHoldActive = false)
    }

    // v1.5.0: Simon-says — play the sequence then accept taps
    private var simonJob: kotlinx.coroutines.Job? = null
    private fun playSimonSequence(challenge: Challenge.SimonSaysChallenge) {
        simonJob?.cancel()
        noteWatchShowStarted()
        simonJob = viewModelScope.launch {
            kotlinx.coroutines.delay(500)
            for (idx in challenge.sequence) {
                _uiState.value = _uiState.value.copy(simonPlayingIndex = idx)
                kotlinx.coroutines.delay(challenge.showDurationMs)
                _uiState.value = _uiState.value.copy(simonPlayingIndex = -1)
                kotlinx.coroutines.delay(200)
            }
            // Playback done — state already idle (playingIndex = -1).
        }
    }

    // v1.6.0: Emoji memory — reveal all cards briefly then flip face-down
    private var emojiMemoryJob: kotlinx.coroutines.Job? = null
    private fun startEmojiReveal(challenge: Challenge.EmojiMemoryChallenge) {
        emojiMemoryJob?.cancel()
        noteWatchShowStarted()
        emojiMemoryJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(emojiMemoryPhase = EmojiMemoryPhase.REVEALING)
            kotlinx.coroutines.delay(challenge.revealDurationMs)
            _uiState.value = _uiState.value.copy(
                emojiMemoryPhase = EmojiMemoryPhase.INPUT,
                emojiFlippedIndices = emptySet()
            )
        }
    }

    fun onSimonPadTap(index: Int) {
        val challenge = _uiState.value.challenge as? Challenge.SimonSaysChallenge ?: return
        if (_uiState.value.simonPlayingIndex >= 0) return // ignore taps during playback
        watchShowMissed = false
        val nextExpected = challenge.sequence.getOrNull(_uiState.value.simonInputIndices.size) ?: return
        if (index == nextExpected) {
            val updated = _uiState.value.simonInputIndices + index
            _uiState.value = _uiState.value.copy(simonInputIndices = updated)
            if (updated.size == challenge.sequence.size) {
                proceedToNextChallenge()
            }
        } else {
            _uiState.value = _uiState.value.copy(
                simonInputIndices = emptyList(),
                simonErrorFlash = true,
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
            // Flash briefly then replay the sequence from the start.
            viewModelScope.launch {
                kotlinx.coroutines.delay(700)
                _uiState.value = _uiState.value.copy(simonErrorFlash = false)
                playSimonSequence(challenge)
            }
        }
    }

    // v1.5.0: Date-backwards typing
    fun updateDateBackwardsInput(input: String) {
        noteChallengeInteraction()
        _uiState.value = _uiState.value.copy(dateBackwardsInput = input)
    }
    fun submitDateBackwards() {
        val challenge = _uiState.value.challenge as? Challenge.DateBackwardsChallenge ?: return
        if (_uiState.value.dateBackwardsInput.trim() == challenge.expectedInput) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    // v1.5.0: Stroop color-word pick
    fun onStroopPick(index: Int) {
        val challenge = _uiState.value.challenge as? Challenge.StroopChallenge ?: return
        if (index == challenge.inkColorIndex) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    // v1.6.0: Rock-paper-scissors
    fun onRpsPick(choice: RpsChoice) {
        val challenge = _uiState.value.challenge as? Challenge.RockPaperScissorsChallenge ?: return
        val computerChoice = RpsChoice.entries.random()
        val outcome = when {
            choice == computerChoice -> RpsOutcome.DRAW
            (choice == RpsChoice.ROCK    && computerChoice == RpsChoice.SCISSORS) ||
            (choice == RpsChoice.SCISSORS && computerChoice == RpsChoice.PAPER)   ||
            (choice == RpsChoice.PAPER   && computerChoice == RpsChoice.ROCK)     -> RpsOutcome.WIN
            else -> RpsOutcome.LOSE
        }
        val newRound = RpsRoundResult(choice, computerChoice, outcome)
        val newPlayerWins   = _uiState.value.rpsPlayerWins   + if (outcome == RpsOutcome.WIN)  1 else 0
        val newComputerWins = _uiState.value.rpsComputerWins + if (outcome == RpsOutcome.LOSE) 1 else 0
        _uiState.value = _uiState.value.copy(
            rpsRounds       = _uiState.value.rpsRounds + newRound,
            rpsPlayerWins   = newPlayerWins,
            rpsComputerWins = newComputerWins
        )
        when {
            newPlayerWins >= challenge.requiredWins -> proceedToNextChallenge()
            newComputerWins >= challenge.requiredWins -> _uiState.value = _uiState.value.copy(
                rpsPlayerWins   = 0,
                rpsComputerWins = 0,
                rpsRounds       = emptyList(),
                wrongAttempts   = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    // v1.6.0: Emoji memory card flip
    fun onEmojiCardFlip(index: Int) {
        val challenge = _uiState.value.challenge as? Challenge.EmojiMemoryChallenge ?: return
        val state = _uiState.value
        if (state.emojiMemoryPhase != EmojiMemoryPhase.INPUT) return
        watchShowMissed = false
        if (index in state.emojiMatchedIndices || index in state.emojiFlippedIndices) return
        // Only allow flipping if fewer than 2 cards are currently face-up
        if (state.emojiFlippedIndices.size >= 2) return
        val newFlipped = state.emojiFlippedIndices + index
        _uiState.value = state.copy(emojiFlippedIndices = newFlipped)
        if (newFlipped.size == 2) {
            val (a, b) = newFlipped.toList()
            if (challenge.cards[a] == challenge.cards[b]) {
                val newMatched = state.emojiMatchedIndices + a + b
                _uiState.value = _uiState.value.copy(
                    emojiFlippedIndices = emptySet(),
                    emojiMatchedIndices = newMatched
                )
                if (newMatched.size == challenge.cards.size) proceedToNextChallenge()
            } else {
                viewModelScope.launch {
                    kotlinx.coroutines.delay(1000)
                    _uiState.value = _uiState.value.copy(
                        emojiFlippedIndices = emptySet(),
                        wrongAttempts = _uiState.value.wrongAttempts + 1,
                        totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
                    )
                }
            }
        }
    }

    // v1.6.0: Typing speed challenge
    fun onTypingSpeedInputChange(text: String) {
        noteChallengeInteraction()
        val state = _uiState.value
        val newStart = if (state.typingSpeedStartTime == 0L && text.isNotEmpty()) {
            System.currentTimeMillis()
        } else {
            state.typingSpeedStartTime
        }
        _uiState.value = state.copy(typingSpeedInput = text, typingSpeedStartTime = newStart)
    }

    fun submitTypingSpeed() {
        val challenge = _uiState.value.challenge as? Challenge.TypingSpeedChallenge ?: return
        val state = _uiState.value
        val input = state.typingSpeedInput.trim()
        val targetWords = challenge.phrase.split(" ").map { it.lowercase().filter { c -> c.isLetter() } }
        val inputWords  = input.split(" ").map { it.lowercase().filter { c -> c.isLetter() } }
        // Count missing AND extra words as errors, and only credit words up to
        // the target length toward WPM — otherwise padding the input with junk
        // words inflates the numerator and defeats the speed gate.
        val errors = targetWords.zip(inputWords).count { (t, i) -> t != i } +
                kotlin.math.abs(targetWords.size - inputWords.size)
        val elapsedMs = maxOf(if (state.typingSpeedStartTime > 0L) System.currentTimeMillis() - state.typingSpeedStartTime else 1L, 1L)
        val countedWords = inputWords.size.coerceAtMost(targetWords.size)
        val wpm = (countedWords.toLong() * 60000L / elapsedMs).toInt()
        if (wpm >= challenge.minWpm && errors <= challenge.maxErrors) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                typingSpeedInput = "",
                typingSpeedStartTime = 0L,
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    // v1.6.0: Wordle challenge
    fun updateWordleInput(text: String) {
        noteChallengeInteraction()
        if (_uiState.value.wordleGameOver) return
        _uiState.value = _uiState.value.copy(
            wordleCurrentInput = text.uppercase().filter { it.isLetter() }.take(5)
        )
    }

    fun submitWordleGuess() {
        val challenge = _uiState.value.challenge as? Challenge.WordleChallenge ?: return
        val state = _uiState.value
        if (state.wordleGameOver) return
        val guess = state.wordleCurrentInput
        if (guess.length != 5) return
        val newGuesses = state.wordleGuesses + guess
        val won = guess == challenge.target
        val outOfGuesses = newGuesses.size >= challenge.maxGuesses && !won
        _uiState.value = state.copy(
            wordleGuesses = newGuesses,
            wordleCurrentInput = "",
            wordleGameOver = outOfGuesses
        )
        if (won) {
            proceedToNextChallenge()
        } else if (outOfGuesses) {
            // Reset with a fresh word after showing the answer briefly
            viewModelScope.launch {
                kotlinx.coroutines.delay(2500)
                val newChallenge = ChallengeGenerator.generate(ChallengeType.WORDLE)
                        as? Challenge.WordleChallenge ?: return@launch
                _uiState.value = _uiState.value.copy(
                    challenge = newChallenge,
                    wordleGuesses = emptyList(),
                    wordleCurrentInput = "",
                    wordleGameOver = false,
                    wrongAttempts = _uiState.value.wrongAttempts + 1,
                    totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
                )
            }
        }
    }

    // v1.4.0: Count-the-Sheep challenge
    fun onSheepTapped() {
        val challenge = _uiState.value.challenge as? Challenge.CountSheepChallenge ?: return
        val next = _uiState.value.sheepTapped + 1
        _uiState.value = _uiState.value.copy(sheepTapped = next)
        if (next >= challenge.targetCount) {
            proceedToNextChallenge()
        }
    }

    fun onGoatTapped() {
        if (_uiState.value.challenge !is Challenge.CountSheepChallenge) return
        _uiState.value = _uiState.value.copy(
            sheepTapped = maxOf(0, _uiState.value.sheepTapped - 1),
            sheepWrongTaps = _uiState.value.sheepWrongTaps + 1,
            wrongAttempts = _uiState.value.wrongAttempts + 1,
            totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
        )
    }

    // F16: Photo match challenge
    fun onPhotoTaken(similarityScore: Float) {
        // A photo still being compared can answer after the step was swapped.
        if (_uiState.value.challenge !is Challenge.PhotoMatchChallenge) return
        // Score 0.0–1.0; solved at PhotoMatcher.MATCH_THRESHOLD or above.
        if (similarityScore >= PhotoMatcher.MATCH_THRESHOLD) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                photoMatchStatus = appContext.getString(
                    R.string.alarmfiring_photo_no_match,
                    (similarityScore * 100).toInt()
                ),
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    /** The saved photo went missing after the alarm started ringing. */
    fun onReferencePhotoUnreadable() {
        val alarm = currentAlarm ?: return
        if (_uiState.value.challenge !is Challenge.PhotoMatchChallenge) return
        photoReadable = false
        _uiState.value = _uiState.value.copy(
            challenge = buildChallengeForType(ChallengeType.PHOTO_MATCH, alarm),
            challengeNotice = substituteNotice(ChallengeType.PHOTO_MATCH, alarm),
            photoMatchStatus = ""
        )
    }

    fun onPhotoCaptureUnavailable(message: String) {
        if (_uiState.value.challenge !is Challenge.PhotoMatchChallenge) return
        _uiState.value = _uiState.value.copy(photoMatchStatus = message)
    }

    // Memory, Simon Says and emoji memory play something to watch as soon as
    // they start. Dismiss and Snooze sit above the challenge since #81, so on a
    // phone the board is often below the fold then, and on the emulator the
    // whole memory order ran before the board was scrolled to. The screen
    // reports whether the board is in view, and a show that played while it
    // wasn't plays again from the start once it is. A tap means it was seen.
    private var watchBoardInView = true
    private var watchShowMissed = false

    fun onWatchBoardInView(inView: Boolean) {
        if (inView == watchBoardInView) return
        watchBoardInView = inView
        if (!inView) {
            if (watchShowRunning()) watchShowMissed = true
            return
        }
        if (!watchShowMissed) return
        watchShowMissed = false
        when (val challenge = _uiState.value.challenge) {
            is Challenge.MemoryPatternChallenge -> playMemoryPattern(challenge)
            is Challenge.SimonSaysChallenge -> {
                _uiState.value = _uiState.value.copy(simonInputIndices = emptyList())
                playSimonSequence(challenge)
            }
            is Challenge.EmojiMemoryChallenge -> startEmojiReveal(challenge)
            else -> Unit
        }
    }

    private fun watchShowRunning(): Boolean =
        memoryJob?.isActive == true || simonJob?.isActive == true || emojiMemoryJob?.isActive == true

    private fun noteWatchShowStarted() {
        watchShowMissed = !watchBoardInView
    }

    // Memory pattern challenge. #79: all the tiles used to light at once while
    // taps only counted in order, so the order was trial and error. The tiles
    // now light one at a time, in the order they have to be tapped.
    private var memoryJob: kotlinx.coroutines.Job? = null
    private fun playMemoryPattern(challenge: Challenge.MemoryPatternChallenge, afterWrongTile: Boolean = false) {
        memoryJob?.cancel()
        noteWatchShowStarted()
        memoryJob = viewModelScope.launch {
            // A wrong tile's red flash stays up for a moment first.
            if (afterWrongTile) kotlinx.coroutines.delay(MEMORY_WRONG_FLASH_MS)
            _uiState.value = _uiState.value.copy(
                memoryPhase = MemoryPhase.SHOWING,
                memoryShowingStep = -1,
                memoryTappedIndices = emptySet()
            )
            kotlinx.coroutines.delay(MEMORY_LEAD_IN_MS)
            for (step in challenge.pattern.indices) {
                _uiState.value = _uiState.value.copy(memoryShowingStep = step)
                kotlinx.coroutines.delay(challenge.stepDurationMs)
                _uiState.value = _uiState.value.copy(memoryShowingStep = -1)
                kotlinx.coroutines.delay(MEMORY_STEP_GAP_MS)
            }
            _uiState.value = _uiState.value.copy(memoryPhase = MemoryPhase.INPUT)
        }
    }

    fun tapMemoryTile(index: Int) {
        val challenge = _uiState.value.challenge as? Challenge.MemoryPatternChallenge ?: return
        if (_uiState.value.memoryPhase != MemoryPhase.INPUT) return
        watchShowMissed = false

        val tapped = _uiState.value.memoryTappedIndices
        val nextExpectedIndex = tapped.size

        // Validate the tile matches the next expected position in the pattern sequence
        if (nextExpectedIndex < challenge.pattern.size && index == challenge.pattern[nextExpectedIndex]) {
            val newTapped = tapped + index
            _uiState.value = _uiState.value.copy(memoryTappedIndices = newTapped)
            if (newTapped.size == challenge.pattern.size) {
                proceedToNextChallenge()
            }
        } else {
            // Wrong tile - show pattern again and reset
            _uiState.value = _uiState.value.copy(
                memoryPhase = MemoryPhase.WRONG,
                memoryTappedIndices = emptySet(),
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
            playMemoryPattern(challenge, afterWrongTile = true)
        }
    }

    fun startPvtTrial() {
        _uiState.value = _uiState.value.copy(pvtWaiting = true, pvtStimulusShown = false, pvtLastReaction = null)
        viewModelScope.launch {
            val delayMs = (2000L..8000L).random()
            kotlinx.coroutines.delay(delayMs)
            if (_uiState.value.pvtWaiting) {
                _uiState.value = _uiState.value.copy(
                    pvtStimulusShown = true,
                    pvtStimulusShownAt = android.os.SystemClock.elapsedRealtime()
                )
            }
        }
    }

    fun onPvtReaction() {
        val state = _uiState.value
        val challenge = state.challenge as? Challenge.PvtChallenge ?: return
        if (!state.pvtStimulusShown) return
        val reactionMs = android.os.SystemClock.elapsedRealtime() - state.pvtStimulusShownAt
        val reactions = state.pvtReactionTimes + reactionMs
        val trialIndex = state.pvtTrialIndex + 1
        _uiState.value = state.copy(
            pvtReactionTimes = reactions,
            pvtTrialIndex = trialIndex,
            pvtStimulusShown = false,
            pvtWaiting = false,
            pvtLastReaction = reactionMs
        )
        if (trialIndex >= challenge.totalTrials) {
            val avg = reactions.average().toLong()
            if (avg <= challenge.maxAverageMs) {
                proceedToNextChallenge()
            } else {
                _uiState.value = _uiState.value.copy(
                    pvtFailed = true,
                    wrongAttempts = _uiState.value.wrongAttempts + 1,
                    totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
                )
                viewModelScope.launch {
                    kotlinx.coroutines.delay(2500)
                    _uiState.value = _uiState.value.copy(
                        pvtTrialIndex = 0,
                        pvtReactionTimes = emptyList(),
                        pvtStimulusShown = false,
                        pvtWaiting = false,
                        pvtLastReaction = null,
                        pvtFailed = false
                    )
                }
            }
        }
    }

    fun onPvtFalseStart() {
        _uiState.value = _uiState.value.copy(
            pvtWaiting = false,
            pvtStimulusShown = false,
            pvtLastReaction = -1L,
            wrongAttempts = _uiState.value.wrongAttempts + 1,
            totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
        )
    }

    fun onSpotDifferencePick(index: Int) {
        val challenge = _uiState.value.challenge as? Challenge.SpotDifferenceChallenge ?: return
        if (index == challenge.changedIndex) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    fun onChessMateMovePick(move: String) {
        val challenge = _uiState.value.challenge as? Challenge.ChessMateChallenge ?: return
        if (move == challenge.puzzle.answer) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    fun onRsvpReadingChoice(choice: String) {
        val challenge = _uiState.value.challenge as? Challenge.RsvpReadingChallenge ?: return
        if (choice.equals(challenge.answer, ignoreCase = true)) {
            proceedToNextChallenge()
        } else {
            _uiState.value = _uiState.value.copy(
                wrongAttempts = _uiState.value.wrongAttempts + 1,
                totalWrongAttempts = _uiState.value.totalWrongAttempts + 1
            )
        }
    }

    /**
     * Fills the weather chip once a forecast comes in. The ring itself never
     * waits on this. A phone that wakes without a network (Wi-Fi still
     * reconnecting) gets a few more tries a few seconds apart.
     */
    private fun refreshFiringWeather(
        alarm: Alarm,
        query: com.sysadmindoc.alarmclock.data.repository.WeatherRepository.WeatherQuery
    ) {
        viewModelScope.launch {
            repeat(FIRING_WEATHER_ATTEMPTS) { attempt ->
                if (attempt > 0) kotlinx.coroutines.delay(FIRING_WEATHER_RETRY_MILLIS)
                val response = weatherRepository.freshForAlarm(query, FIRING_WEATHER_WAIT_MILLIS)
                    ?: return@repeat
                val current = response.current ?: return@repeat
                val temp = current.temperature ?: return@repeat
                val code = current.weatherCode
                val description = code?.let {
                    appContext.getString(com.sysadmindoc.alarmclock.data.remote.WeatherCodes.describeRes(it))
                }
                _uiState.update {
                    it.copy(
                        weatherTemp = "${temp.toInt()}${response.currentUnits?.temperature ?: ""}",
                        weatherDescription = description,
                        firedEarlyForWeather = alarm.weatherEarlyMinutes > 0 && code != null &&
                            AlarmScheduler.isSnowOrIceCode(code)
                    )
                }
                return@launch
            }
        }
    }

    companion object {
        /** Stand-in when the Wi-Fi check cannot run at all. */
        private val WIFI_SUBSTITUTE_CHALLENGE = ChallengeType.MATH_MEDIUM
        private const val PHOTO_READ_TIMEOUT_MILLIS = 3_000L

        // A second before the service refuses, so a snooze sent from the
        // screen isn't turned down after the screen has closed.
        private const val SNOOZE_CUTOFF_LEAD_MS = SnoozeCutoff.MIN_SNOOZE_MS + 1_000L

        private const val FIRING_WEATHER_ATTEMPTS = 3
        private const val FIRING_WEATHER_WAIT_MILLIS = 10_000L
        private const val FIRING_WEATHER_RETRY_MILLIS = 5_000L

        private const val MEMORY_LEAD_IN_MS = 400L
        private const val MEMORY_STEP_GAP_MS = 200L
        private const val MEMORY_WRONG_FLASH_MS = 1_500L
    }
}
