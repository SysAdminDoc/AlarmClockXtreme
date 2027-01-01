package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.NfcTagIds
import com.sysadmindoc.alarmclock.domain.SnoozedEarlyDismiss
import com.sysadmindoc.alarmclock.domain.BarcodeLinkPolicy
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmFullScreenFallback
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.service.FiringScreenPresence
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockAppTheme
import com.sysadmindoc.alarmclock.util.FlipDetector
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import com.sysadmindoc.alarmclock.util.CoveredTouchFilter
import com.sysadmindoc.alarmclock.util.ProximityCoverDetector
import com.sysadmindoc.alarmclock.util.ShakeDetector
import com.sysadmindoc.alarmclock.util.SquatDetector
import com.sysadmindoc.alarmclock.util.PushUpDetector
import com.sysadmindoc.alarmclock.util.StepCounterListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Full-screen Activity shown when an alarm fires.
 * Shows on lock screen, turns screen on, handles dismiss challenges.
 */
@AndroidEntryPoint
class AlarmFiringActivity : ComponentActivity() {

    @Inject lateinit var alarmIncidentRepository: AlarmIncidentRepository

    private val viewModel: AlarmFiringViewModel by viewModels()
    private var shakeDetector: ShakeDetector? = null
    private var squatDetector: SquatDetector? = null
    private var pushUpDetector: PushUpDetector? = null
    private var stepCounterListener: StepCounterListener? = null
    private var flipDetector: FlipDetector? = null
    private var coverDetector: ProximityCoverDetector? = null
    private var pocketGuard: ProximityCoverDetector? = null
    private val coveredTouchFilter = CoveredTouchFilter()

    // Read on the main thread by dispatchTouchEvent; sensor callbacks arrive there too.
    private var screenCovered = false
    private var nfcAdapter: NfcAdapter? = null
    private var nfcDispatchEnabled = false
    private var alarmId: Long = -1
    private var scheduledAt: Long = 0L
    private var fireId: String = ""
    private var isTestRun: Boolean = false
    // #84: opened by hand on a snoozed alarm to end it early. Nothing rings,
    // nothing snoozes, and leaving keeps the snooze.
    private var earlyDismiss: Boolean = false
    // A dismiss is waiting on the PIN to open the barcode link (#69).
    private var awaitingLinkUnlock = false
    private var wifiPollingJob: kotlinx.coroutines.Job? = null
    private var swipeLockJob: kotlinx.coroutines.Job? = null
    private var walkPermissionRequestInFlight = false
    private var wifiPermissionRequestInFlight = false
    private var locationDismissPermissionRequestInFlight = false
    private var locationDismissListener: LocationListener? = null
    private val photoCapture = PhotoCaptureGate()

    // F16: Camera launcher for photo-match challenge
    private val photoLauncher = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        photoCapture.finished()
        if (bitmap != null) {
            val challenge = viewModel.uiState.value.challenge as? Challenge.PhotoMatchChallenge ?: return@registerForActivityResult
            lifecycleScope.launch(Dispatchers.Default) {
                // The saved photo can go missing while the alarm rings, too.
                if (!PhotoMatcher.canRead(this@AlarmFiringActivity, challenge.referencePhotoUri)) {
                    withContext(Dispatchers.Main) { viewModel.onReferencePhotoUnreadable() }
                    return@launch
                }
                val score = PhotoMatcher.compare(this@AlarmFiringActivity, bitmap, challenge.referencePhotoUri)
                withContext(Dispatchers.Main) {
                    viewModel.onPhotoTaken(score)
                }
            }
        } else {
            viewModel.onPhotoCaptureUnavailable(getString(R.string.challenge_no_photo_captured))
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            openCamera()
        } else {
            photoCapture.finished()
            viewModel.onPhotoCaptureUnavailable(getString(R.string.challenge_camera_permission_photo_match))
        }
    }

    private val activityRecognitionPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        walkPermissionRequestInFlight = false
        if (granted) {
            startWalkSteps()
        } else {
            viewModel.onWalkChallengeUnavailable(getString(R.string.challenge_activity_permission_steps))
        }
    }

    // Android 12 and later can ignore a request for the precise location alone,
    // so both of these ask for the approximate one with it.
    private val wifiLocationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { answers ->
        wifiPermissionRequestInFlight = false
        if (answers[wifiNamePermission] == true) {
            startWifiPolling()
        } else {
            viewModel.onWifiChallengeUnavailable(getString(R.string.challenge_location_permission_wifi_name))
        }
    }

    private val locationDismissPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { answers ->
        locationDismissPermissionRequestInFlight = false
        if (answers.containsValue(true)) {
            startLocationDismissMonitoring()
        } else {
            viewModel.onLocationDismissUnavailable(getString(R.string.challenge_location_permission_dismiss))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        alarmId = intent?.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1) ?: -1
        scheduledAt = intent?.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L) ?: 0L
        fireId = intent?.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID).orEmpty()
        isTestRun = AlarmTestRun.isTestRun(intent)
        earlyDismiss = !isTestRun && AlarmFireDismissContract.isEarlyDismiss(intent)
        // Defensive: if launched without a valid alarm id (rare — only really
        // possible from a stale full-screen-intent or a third party), get out
        // immediately rather than rendering broken state. The user will see
        // the firing notification's actions if the AlarmService is still up.
        if (alarmId == -1L) {
            finish()
            return
        }
        if (fireId.isBlank()) {
            fireId = AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt)
        }
        if (earlyDismiss) {
            // A Dismiss now tapped after the snooze ran out, or while another
            // alarm rings, has nothing left to end early.
            val snoozedUntil = SnoozedEarlyDismiss.snoozedUntil(this, alarmId)
            if (AlarmService.activeAlarmId != -1L || snoozedUntil == 0L) {
                Toast.makeText(this, R.string.early_dismiss_not_snoozed, Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            // The snoozed ring is the occurrence this ends, as saved when it
            // was snoozed rather than as a notification last showed it.
            scheduledAt = snoozedUntil
            fireId = AlarmIncidentEvent.fireIdFor(alarmId, snoozedUntil)
        }
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
            status = AlarmIncidentEvent.STATUS_RECEIVED,
            reasonCode = if (earlyDismiss) "EARLY_DISMISS_SCREEN_CREATED" else "FIRING_ACTIVITY_CREATED"
        )
        if (savedInstanceState == null) startRingLeftSilent(intent)
        val nfc = NfcAdapter.getDefaultAdapter(this)
        nfcAdapter = nfc

        // A phone without NFC can never finish an NFC challenge.
        if (nfc == null) {
            val state = viewModel.uiState.value
            if (state.challenge is Challenge.NfcChallenge) {
                viewModel.handleTechnicalFailure("NFC_HARDWARE_MISSING")
            }
        }

        applyLockScreenAndDisplayFlags()

        // Prevent accidental dismiss via back button
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Blocked while ringing. Opened early, Back leaves and the snooze stays.
                if (earlyDismiss) finish()
            }
        })

        // Observe challenge type and start/stop appropriate sensors
        lifecycleScope.launch {
            viewModel.uiState.collectLatest { state ->
                val challenge = state.challenge
                when {
                    challenge is Challenge.ShakeChallenge && !state.challengeSolved -> startShakeDetection()
                    else -> stopShakeDetection()
                }
                when {
                    challenge is Challenge.WalkChallenge && !state.challengeSolved -> startWalkSteps()
                    else -> stopWalkSteps()
                }
                when {
                    challenge is Challenge.SquatChallenge && !state.challengeSolved -> startSquatDetection()
                    else -> stopSquatDetection()
                }
                when {
                    challenge is Challenge.PushUpChallenge && !state.challengeSolved -> startPushUpDetection()
                    else -> stopPushUpDetection()
                }
                when {
                    challenge is Challenge.WifiChallenge && !state.challengeSolved -> startWifiPolling()
                    else -> stopWifiPolling()
                }
                when {
                    state.alarm?.locationDismissEnabled == true && !state.locationDismissReady -> startLocationDismissMonitoring()
                    else -> stopLocationDismissMonitoring()
                }
                when {
                    challenge is Challenge.NfcChallenge && !state.challengeSolved -> {
                        if (nfcAdapter == null) {
                            viewModel.handleTechnicalFailure("NFC_HARDWARE_MISSING")
                        } else {
                            enableNfcForegroundDispatch()
                        }
                    }
                    else -> disableNfcForegroundDispatch()
                }
            }
        }

        if (!earlyDismiss) lifecycleScope.launch {
            combine(
                viewModel.uiState,
                viewModel.challengeAudioDucking,
                viewModel.challengeRecentlyTouched
            ) { state, preference, recentlyTouched ->
                ChallengeAudioDuckingCommand(
                    active = shouldDuckAlarmForChallenge(
                        enabled = preference.enabled,
                        challengePresent = state.challenge != null,
                        challengeSolved = state.challengeSolved,
                        idleResumeSeconds = preference.idleResumeSeconds,
                        // A plank is held still on purpose, so the hold counts as activity.
                        recentlyInteracted = recentlyTouched || state.plankHoldActive
                    ),
                    volumePercent = preference.volumePercent
                )
            }
                .distinctUntilChanged()
                .collect { command ->
                    updateChallengeAudioDucking(command)
                }
        }

        // F6: Flip-to-snooze — only register the sensor listener when:
        //   1) the alarm has loaded, AND
        //   2) the user has explicitly enabled the global flip-to-snooze setting.
        // (Previously the detector was registered unconditionally, which both wasted
        //  battery and could snooze alarms for users who never opted in.)
        lifecycleScope.launch {
            viewModel.flipToSnoozeEnabled.collectLatest { enabled ->
                if (enabled && !earlyDismiss && viewModel.uiState.value.alarm != null) {
                    startFlipDetector()
                } else {
                    stopFlipDetector()
                }
            }
        }

        // v1.4.0: Cover-to-snooze — hold a hand over the proximity sensor to snooze.
        // Registered only when the user has opted in (shares the proximity sensor
        // with FlipDetector, so we don't double-register when both are active).
        lifecycleScope.launch {
            viewModel.coverToSnoozeEnabled.collectLatest { enabled ->
                if (enabled && !earlyDismiss && viewModel.uiState.value.alarm != null) {
                    startCoverDetector()
                } else {
                    stopCoverDetector()
                }
            }
        }

        // "Ignore taps while covered": its own listener, so it works with or
        // without cover-to-snooze, whose hold still snoozes while taps are off.
        lifecycleScope.launch {
            viewModel.pocketGuardEnabled.collectLatest { enabled ->
                if (enabled) startPocketGuard() else stopPocketGuard()
            }
        }

        // v1.5.1: Kick off flash-wake + sunrise simulation exactly once, the
        // first time the alarm becomes non-null. The jobs themselves have
        // start-guards, but previously `collectLatest` re-evaluated on every
        // state emission and cancelled the coroutine body mid-check, which
        // thrashed the dispatcher without effect.
        // Opened early nothing rings, so no screen flash or sunrise either.
        if (!earlyDismiss) lifecycleScope.launch {
            viewModel.uiState
                .map { it.alarm }
                .filterNotNull()
                .distinctUntilChanged { a, b -> a.id == b.id }
                .collect { alarm ->
                    if (alarm.flashWake && alarm.gradualVolumeSeconds > 0) {
                        startFlashWake(alarm.gradualVolumeSeconds)
                    }
                    if (alarm.sunriseSimulation && alarm.sunriseMinutes > 0) {
                        startSunriseSimulation(alarm.sunriseMinutes)
                    }
                }
        }

        // v1.5.1: If the alarm row disappeared between schedule and fire,
        // the view model signals finish so we don't render a blank screen.
        lifecycleScope.launch {
            viewModel.finishEvents.collect {
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
                    status = AlarmIncidentEvent.STATUS_SKIPPED,
                    reasonCode = "FIRING_ACTIVITY_FINISHED_BY_VIEWMODEL"
                )
                // The ring ends with its deleted alarm. Left ringing, the main
                // screen would open this one again as fast as it closed.
                if (earlyDismiss) finish() else dismiss()
            }
        }

        // Ending a test from its notification closes this screen with it.
        if (isTestRun) {
            lifecycleScope.launch {
                // Not while a dismiss waits on the PIN to open its link: the
                // test ends with that dismiss, and closing here would cancel it.
                AlarmTestRun.ended.collect { if (!awaitingLinkUnlock) finish() }
            }
        }

        // Snoozed or dismissed from the notification, a watch or another app,
        // or never answered. Not while a dismiss waits on the PIN, as above.
        lifecycleScope.launch {
            FiringScreenPresence.ringsEnded.collect { ended ->
                if (ended == fireId && !awaitingLinkUnlock) finish()
            }
        }

        setContent {
            AlarmClockAppTheme {
                AlarmFiringScreen(
                    onDismiss = { dismiss() },
                    onSnooze = { snooze() },
                    onSnoozeCustom = { minutes -> snooze(minutes) },
                    onSnoozeUntil = { snoozeAtMillis -> snooze(snoozeAtMillis = snoozeAtMillis) },
                    onTakePhoto = { launchPhotoCapture() },
                    onEndTest = { endTest() },
                    onLeave = { finish() },
                    viewModel = viewModel
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Every time, not only on the first ring: a press of the power key
        // brings a swipe lock back over the ringing screen.
        swipeLockJob?.cancel()
        swipeLockJob = lifecycleScope.launch {
            dismissLockScreenAfterTwoReads(this@AlarmFiringActivity, getSystemService(KeyguardManager::class.java)) {
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            }
        }
        // Back on the ringing screen with the camera left open somewhere else
        // (Home, then the notification): Take photo has to work again.
        photoCapture.onResume()
        if (!earlyDismiss) FiringScreenPresence.shown(fireId)
        // Enable NFC foreground dispatch for NFC_SCAN challenge
        val challenge = viewModel.uiState.value.challenge
        if (challenge is Challenge.NfcChallenge) {
            enableNfcForegroundDispatch()
        }
    }

    override fun onPause() {
        super.onPause()
        swipeLockJob?.cancel()
        disableNfcForegroundDispatch()
    }

    override fun onStop() {
        super.onStop()
        photoCapture.onStop()
        if (!earlyDismiss) FiringScreenPresence.hidden(fireId)
    }

    private fun launchPhotoCapture() {
        // The camera app can't open over a locked phone, so unlock first.
        unlockThenWhenShown(this, this, getSystemService(KeyguardManager::class.java)) {
            startPhotoCapture()
        }
    }

    private fun startPhotoCapture() {
        // Two quick taps queue two unlock requests, and both run once the
        // PIN is in.
        if (!photoCapture.start()) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            openCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun openCamera() {
        photoCapture.cameraOpening()
        try {
            photoLauncher.launch(null)
        } catch (_: ActivityNotFoundException) {
            // No camera app, for example one switched off by a work policy.
            // Say so instead of closing the ringing screen.
            photoCapture.finished()
            viewModel.onPhotoCaptureUnavailable(getString(R.string.challenge_no_camera_app))
        }
    }

    /**
     * Ensures the firing screen wakes and overlays lock screens on both primary
     * and secondary/clamshell cover displays, using full cover-screen cutout
     * bounds so Dismiss and Snooze are never letterboxed away.
     */
    private fun applyLockScreenAndDisplayFlags() {
        // Always shown over the lock screen. This is deliberately not
        // configurable: an alarm the user cannot reach without entering a PIN
        // at 6am is a broken alarm. Label privacy is handled separately by
        // "Hide alarm labels on public surfaces".
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Handle NFC tag tap
        if (intent.action in listOf(
                NfcAdapter.ACTION_TAG_DISCOVERED,
                NfcAdapter.ACTION_NDEF_DISCOVERED,
                NfcAdapter.ACTION_TECH_DISCOVERED
            )
        ) {
            val tag: Tag? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
            }
            tag?.let {
                val tagId = NfcTagIds.fromBytes(it.id)
                viewModel.onNfcTagDetected(tagId)
            }
            return
        }

        // An overlapping alarm preempted the one on screen: this activity is
        // singleInstance, so the second alarm's launch lands here instead of
        // creating a new instance. The ViewModel binds its alarm id from
        // SavedStateHandle at construction, so relaunch cleanly for the new
        // alarm — leaving the old screen up would show (and dismiss) an alarm
        // the service has already finalized as missed.
        // A real alarm taking over from a test of the same alarm relaunches
        // too, so the screen stops showing the test marker and test buttons.
        if (needsFreshFiringScreen(
                currentAlarmId = alarmId,
                currentIsTest = isTestRun,
                currentFireId = fireId,
                incomingAlarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L),
                incomingIsTest = AlarmTestRun.isTestRun(intent),
                incomingFireId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID).orEmpty(),
                currentIsEarlyDismiss = earlyDismiss,
                incomingIsEarlyDismiss = AlarmFireDismissContract.isEarlyDismiss(intent)
            )
        ) {
            finish()
            startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            startRingLeftSilent(intent)
        }
    }

    /** Android refused the ring from the background and only this screen came up. */
    private fun startRingLeftSilent(intent: Intent?) {
        if (isTestRun || earlyDismiss) return
        if (AlarmFullScreenFallback.startMissingRing(this, intent)) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "FALLBACK_SCREEN_STARTED_RING"
            )
        }
    }

    private fun enableNfcForegroundDispatch() {
        if (nfcDispatchEnabled) return
        try {
            val intent = Intent(this, AlarmFiringActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pi = android.app.PendingIntent.getActivity(
                this, 0, intent,
                android.app.PendingIntent.FLAG_MUTABLE
            )
            nfcAdapter?.enableForegroundDispatch(this, pi, null, null)
            nfcDispatchEnabled = true
        } catch (_: Exception) {}
    }

    private fun disableNfcForegroundDispatch() {
        if (!nfcDispatchEnabled) return
        try {
            nfcAdapter?.disableForegroundDispatch(this)
        } catch (_: Exception) {
        } finally {
            nfcDispatchEnabled = false
        }
    }

    private fun startShakeDetection() {
        if (shakeDetector != null) return
        val detector = ShakeDetector(
            context = this,
            onSensorFailure = {
                viewModel.handleTechnicalFailure("SHAKE_SENSOR_WATCHDOG_TIMEOUT")
            },
            onShake = { count ->
                viewModel.updateShakeCount(count)
            }
        )
        if (!detector.start()) {
            viewModel.handleTechnicalFailure("SHAKE_SENSOR_REGISTRATION_FAILED")
            return
        }
        shakeDetector = detector
    }

    private fun stopShakeDetection() {
        shakeDetector?.stop()
        shakeDetector = null
    }

    private fun startWalkSteps() {
        if (stepCounterListener != null) return
        if (viewModel.uiState.value.walkFallbackAllowed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            if (!walkPermissionRequestInFlight) {
                walkPermissionRequestInFlight = true
                activityRecognitionPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            }
            return
        }

        val listener = StepCounterListener(this) { steps ->
            viewModel.updateStepCount(steps)
        }
        if (!listener.isAvailable()) {
            viewModel.onWalkChallengeUnavailable(getString(R.string.challenge_no_step_sensor))
            return
        }
        stepCounterListener = listener.also { it.start() }
    }

    private fun stopWalkSteps() {
        stepCounterListener?.stop()
        stepCounterListener = null
    }

    private fun startSquatDetection() {
        if (squatDetector != null) return
        val detector = SquatDetector(this) { count ->
            viewModel.updateSquatCount(count)
        }
        if (!detector.isAvailable()) {
            viewModel.onExerciseChallengeUnavailable(getString(R.string.readiness_no_motion_sensor_squat))
            return
        }
        squatDetector = detector.also { it.start() }
    }

    private fun stopSquatDetection() {
        squatDetector?.stop()
        squatDetector = null
    }

    private fun startPushUpDetection() {
        if (pushUpDetector != null) return
        val detector = PushUpDetector(this) { count ->
            viewModel.updatePushUpCount(count)
        }
        if (!detector.isAvailable()) {
            viewModel.onExerciseChallengeUnavailable(getString(R.string.readiness_no_motion_sensor_pushup))
            return
        }
        pushUpDetector = detector.also { it.start() }
    }

    private fun stopPushUpDetection() {
        pushUpDetector?.stop()
        pushUpDetector = null
    }

    private fun startWifiPolling() {
        if (wifiPollingJob != null) return
        // The Wi-Fi challenge is swapped out entirely when the SSID cannot
        // be read, so there is nothing left to poll for once that happens.
        if (viewModel.uiState.value.challenge !is Challenge.WifiChallenge) return
        if (ContextCompat.checkSelfPermission(this, wifiNamePermission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            if (!wifiPermissionRequestInFlight) {
                wifiPermissionRequestInFlight = true
                wifiLocationPermissionLauncher.launch(LOCATION_PERMISSIONS)
            }
            return
        }
        val wifiManager = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        if (wifiManager == null) {
            viewModel.onWifiChallengeUnavailable(getString(R.string.challenge_no_wifi_details))
            return
        }
        wifiPollingJob = lifecycleScope.launch {
            var unknownSsidCount = 0
            while (isActive) {
                @Suppress("DEPRECATION")
                val info = try {
                    wifiManager.connectionInfo
                } catch (_: SecurityException) {
                    viewModel.onWifiChallengeUnavailable(getString(R.string.challenge_wifi_name_blocked))
                    return@launch
                }
                @Suppress("DEPRECATION")
                val rawSsid = info?.ssid?.removeSurrounding("\"") ?: ""
                if (rawSsid.isNotBlank() && rawSsid != "<unknown ssid>") {
                    unknownSsidCount = 0
                    viewModel.updateWifiSsid(rawSsid)
                } else {
                    // After 5 consecutive unknown-SSID results (~10 s), trigger the
                    // fallback so the challenge doesn't hang silently. This covers the
                    // case where the user granted coarse-only location before API 31
                    // and then upgraded, or the device simply isn't on Wi-Fi.
                    unknownSsidCount++
                    if (unknownSsidCount >= 5) {
                        viewModel.onWifiChallengeUnavailable(getString(R.string.challenge_wifi_unreadable))
                        return@launch
                    }
                }
                kotlinx.coroutines.delay(2000)
            }
        }
    }

    private fun stopWifiPolling() {
        wifiPollingJob?.cancel()
        wifiPollingJob = null
    }

    private fun startLocationDismissMonitoring() {
        if (locationDismissListener != null) return
        val alarm = viewModel.uiState.value.alarm ?: return
        if (!alarm.locationDismissEnabled || viewModel.uiState.value.locationDismissReady) return
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            if (!locationDismissPermissionRequestInFlight) {
                locationDismissPermissionRequestInFlight = true
                locationDismissPermissionLauncher.launch(LOCATION_PERMISSIONS)
            }
            return
        }

        val locationManager = getSystemService(LocationManager::class.java)
        if (locationManager == null) {
            viewModel.onLocationDismissUnavailable(getString(R.string.challenge_no_location_service))
            return
        }

        val listener = LocationListener { location: Location ->
            viewModel.onLocationDismissLocation(location.latitude, location.longitude)
        }
        locationDismissListener = listener

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var requestedProvider = false
        try {
            providers.forEach { provider ->
                if (!locationManager.isProviderEnabled(provider)) return@forEach
                requestedProvider = true
                @Suppress("MissingPermission")
                locationManager.requestLocationUpdates(provider, 5_000L, 10f, listener)
                @Suppress("MissingPermission")
                locationManager.getLastKnownLocation(provider)?.let { lastKnown ->
                    viewModel.onLocationDismissLocation(lastKnown.latitude, lastKnown.longitude)
                }
            }
        } catch (_: SecurityException) {
            stopLocationDismissMonitoring()
            viewModel.onLocationDismissUnavailable(getString(R.string.challenge_location_blocked))
            return
        } catch (_: IllegalArgumentException) {
            stopLocationDismissMonitoring()
            viewModel.onLocationDismissUnavailable(getString(R.string.challenge_no_location_provider))
            return
        }

        if (!requestedProvider) {
            stopLocationDismissMonitoring()
            viewModel.onLocationDismissUnavailable(getString(R.string.challenge_turn_on_location))
        }
    }

    private fun stopLocationDismissMonitoring() {
        val listener = locationDismissListener ?: return
        runCatching {
            getSystemService(LocationManager::class.java)?.removeUpdates(listener)
        }
        locationDismissListener = null
    }

    /**
     * Closed, a flip phone covers the proximity sensor beside its main display
     * and can count as face down. On the cover display that must not snooze the
     * alarm or block the taps that end it.
     */
    private val onCoverDisplay: Boolean
        get() = ContextCompat.getDisplayOrDefault(this).displayId != Display.DEFAULT_DISPLAY

    private fun startFlipDetector() {
        if (flipDetector != null) return
        flipDetector = FlipDetector(
            context = this,
            onFaceDown = { if (!onCoverDisplay) snooze() },
            onFaceUp = { /* face-up alone does not dismiss; user must use button or swipe */ }
        ).also { it.start() }
    }

    private fun stopFlipDetector() {
        flipDetector?.stop()
        flipDetector = null
    }

    private fun startCoverDetector() {
        if (coverDetector != null) return
        coverDetector = ProximityCoverDetector(
            context = this,
            onCovered = { if (!onCoverDisplay) snooze() }
        ).also { it.start() }
    }

    private fun stopCoverDetector() {
        coverDetector?.stop()
        coverDetector = null
    }

    private fun startPocketGuard() {
        if (pocketGuard != null) return
        pocketGuard = ProximityCoverDetector(
            context = this,
            onCovered = {},
            onCoverChanged = { covered ->
                screenCovered = covered && !onCoverDisplay
                viewModel.setScreenCovered(screenCovered)
            }
        ).also { it.start() }
    }

    private fun stopPocketGuard() {
        pocketGuard?.stop()
        pocketGuard = null
        screenCovered = false
        viewModel.setScreenCovered(false)
    }

    // #78: any touch on the ringing screen keeps a quieted alarm quiet. Moves
    // count too (drawing, mazes), at most twice a second.
    private var lastTouchNotedAt = 0L

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (coveredTouchFilter.decide(ev.actionMasked, screenCovered)) {
            CoveredTouchFilter.Decision.PASS -> Unit
            CoveredTouchFilter.Decision.DROP -> return true
            CoveredTouchFilter.Decision.CANCEL_THEN_DROP -> {
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                return true
            }
        }
        val isDown = ev.actionMasked == MotionEvent.ACTION_DOWN
        if (isDown || ev.eventTime - lastTouchNotedAt >= TOUCH_NOTE_INTERVAL_MS) {
            lastTouchNotedAt = ev.eventTime
            viewModel.noteChallengeInteraction()
        }
        return super.dispatchTouchEvent(ev)
    }

    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) viewModel.noteChallengeInteraction()
        return super.dispatchKeyEvent(event)
    }

    // v1.4.0: Per-alarm hardware-button action. Volume keys intercepted so the
    // user can snooze or dismiss without looking at the screen. NONE falls
    // through to the system's volume control.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val action = viewModel.uiState.value.alarm?.hardwareButtonAction ?: "NONE"
        if (action == "NONE" || (event?.repeatCount ?: 0) > 0) {
            return super.onKeyDown(keyCode, event)
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_CAMERA -> {
                when (action) {
                    "SNOOZE" -> snooze()
                    "DISMISS" -> {
                        val state = viewModel.uiState.value
                        if (state.canDismiss && state.alarm?.holdToDismissEnabled != true) {
                            dismiss()
                        } else {
                            snooze()
                        }
                    }
                }
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun snooze(customMinutes: Int? = null, snoozeAtMillis: Long? = null) {
        // Already snoozed: the screen opened early has nothing to snooze.
        if (earlyDismiss) return
        // The service refuses a snooze once a challenge alarm has spent its cap.
        // Closing the screen anyway would leave the alarm ringing with no
        // challenge on display and no way back to it.
        // An alarm with snooze switched off is refused the same way, and with
        // none left a flip or a covered sensor mustn't end the alarm.
        val state = viewModel.uiState.value
        if (!state.snoozeAllowed || state.snoozesSpent) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = when {
                    state.alarm?.snoozeEnabled == false -> "UI_SNOOZE_REFUSED_DISABLED"
                    state.pastSnoozeCutoff -> "UI_SNOOZE_REFUSED_CUTOFF"
                    else -> "UI_SNOOZE_REFUSED_CAP"
                }
            )
            return
        }
        val intent = AlarmFireDismissContract.snoozeServiceIntent(
            context = this,
            alarmId = alarmId,
            scheduledAt = scheduledAt,
            fireId = fireId,
            customMinutes = customMinutes,
            snoozeAtMillis = snoozeAtMillis,
            testRun = isTestRun
        )
        AlarmFullScreenFallback.stopTone(this)
        try {
            AlarmFireDismissContract.deliver(this, intent)
            AlarmService.releaseActiveAlarm(fireId)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = when {
                    snoozeAtMillis != null -> "UI_SNOOZE_UNTIL_REQUESTED"
                    customMinutes != null -> "UI_CUSTOM_SNOOZE_REQUESTED"
                    else -> "UI_SNOOZE_REQUESTED"
                }
            )
        } catch (e: Exception) {
            android.util.Log.e("AlarmFiringActivity", "starting the snooze failed", e)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "UI_SNOOZE_START_FAILED_${e.javaClass.simpleName}"
            )
        }
        finish()
    }

    private fun dismiss() {
        val state = viewModel.uiState.value
        // Read before the service is told: the barcode step's "open the link"
        // option (#69) needs the saved code scanned and every step cleared.
        val link = BarcodeLinkPolicy.linkToOpen(state.alarm, state.barcodeScanned, state.challengeSolved)
        val challengeSolveTimeMs = state.challengeStartedAtMillis
            .takeIf { it > 0L && state.requiresChallenge }
            ?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
            ?: 0L
        val intent = AlarmFireDismissContract.dismissServiceIntent(
            context = this,
            alarmId = alarmId,
            scheduledAt = scheduledAt,
            fireId = fireId,
            challengeRetryCount = state.totalWrongAttempts,
            challengeSolveTimeMs = challengeSolveTimeMs,
            testRun = isTestRun
        )
        if (earlyDismiss) intent.putExtra(AlarmFireDismissContract.EXTRA_EARLY_DISMISS, true)
        AlarmFullScreenFallback.stopTone(this)
        try {
            AlarmFireDismissContract.deliver(this, intent)
            AlarmService.releaseActiveAlarm(fireId)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = if (earlyDismiss) "UI_EARLY_DISMISS_REQUESTED" else "UI_DISMISS_REQUESTED"
            )
        } catch (e: Exception) {
            android.util.Log.e("AlarmFiringActivity", "starting the dismiss failed", e)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "UI_DISMISS_START_FAILED_${e.javaClass.simpleName}"
            )
        }
        if (link == null) {
            finish()
        } else {
            openLinkThenFinish(link)
        }
    }

    /**
     * Opens the alarm's saved web address once the phone is unlocked. The
     * ringing already stopped above; a locked phone asks for the PIN first,
     * since a browser can't open over the lock screen. Backing out of the PIN
     * just closes the screen without opening anything.
     */
    private fun openLinkThenFinish(link: String) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked != true) {
            openBarcodeLink(link)
            finish()
            return
        }
        // Closing the screen now would cancel the unlock request.
        awaitingLinkUnlock = true
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                openBarcodeLink(link)
                finishAfterLinkUnlock()
            }

            override fun onDismissCancelled() {
                finishAfterLinkUnlock()
            }

            // A swipe lock already on its way out can report an error even
            // though the phone ends up unlocked.
            override fun onDismissError() {
                if (!keyguard.isKeyguardLocked) openBarcodeLink(link)
                finishAfterLinkUnlock()
            }
        })
    }

    private fun finishAfterLinkUnlock() {
        awaitingLinkUnlock = false
        if (!isFinishing && !isDestroyed) finish()
    }

    private fun openBarcodeLink(link: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { applicationContext.startActivity(view) }
            .onFailure { e ->
                android.util.Log.w("AlarmFiringActivity", "Couldn't open the barcode link", e)
                Toast.makeText(applicationContext, R.string.alarmfiring_barcode_link_failed, Toast.LENGTH_LONG).show()
            }
    }

    private fun endTest() {
        AlarmTestRun.end(this)
        AlarmService.releaseActiveAlarm(fireId)
        finish()
    }

    private var sunriseJob: kotlinx.coroutines.Job? = null
    private var flashWakeJob: kotlinx.coroutines.Job? = null

    private fun startFlashWake(durationSeconds: Int) {
        if (flashWakeJob != null) return
        flashWakeJob = lifecycleScope.launch {
            val steps = 50
            val stepDelay = (durationSeconds * 1000L) / steps
            window.attributes = window.attributes.also {
                it.screenBrightness = 0.01f
            }
            for (i in 1..steps) {
                delay(stepDelay)
                val brightness = i.toFloat() / steps
                window.attributes = window.attributes.also {
                    it.screenBrightness = brightness
                }
            }
        }
    }

    /**
     * v1.2.0: Sunrise simulation — gradually tint the window background
     * from dark red (0xFF330000) to warm yellow (0xFFFFCC00) over [minutes].
     */
    private fun startSunriseSimulation(minutes: Int) {
        if (sunriseJob != null) return
        sunriseJob = lifecycleScope.launch {
            val steps = 100
            val stepDelay = (minutes * 60 * 1000L) / steps
            for (i in 0..steps) {
                val fraction = i.toFloat() / steps
                // Interpolate RGB: dark red (51,0,0) -> warm yellow (255,204,0)
                val r = (51 + (204 * fraction)).toInt().coerceIn(0, 255)
                val g = (0 + (204 * fraction)).toInt().coerceIn(0, 255)
                val b = 0
                val color = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                window.decorView.setBackgroundColor(color)
                delay(stepDelay)
            }
        }
    }

    override fun onDestroy() {
        updateChallengeAudioDucking(ChallengeAudioDuckingCommand(active = false, volumePercent = 100))
        flashWakeJob?.cancel()
        sunriseJob?.cancel()
        stopShakeDetection()
        stopSquatDetection()
        stopPushUpDetection()
        stopWalkSteps()
        stopWifiPolling()
        stopLocationDismissMonitoring()
        stopFlipDetector()
        stopCoverDetector()
        pocketGuard?.stop()
        pocketGuard = null
        super.onDestroy()
    }

    private fun updateChallengeAudioDucking(command: ChallengeAudioDuckingCommand) {
        if (alarmId <= 0L || earlyDismiss) return
        runCatching {
            startService(
                Intent(this, com.sysadmindoc.alarmclock.service.AlarmService::class.java)
                    .setAction(com.sysadmindoc.alarmclock.service.AlarmService.ACTION_SET_CHALLENGE_DUCKING)
                    .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                    .putExtra(
                        com.sysadmindoc.alarmclock.service.AlarmService.EXTRA_CHALLENGE_DUCKING_ACTIVE,
                        command.active
                    )
                    .putExtra(
                        com.sysadmindoc.alarmclock.service.AlarmService.EXTRA_CHALLENGE_DUCK_PERCENT,
                        command.volumePercent
                    )
            )
        }
    }

    private fun recordIncidentAsync(
        type: String,
        status: String,
        reasonCode: String
    ) {
        if (alarmId <= 0L || isTestRun) return
        // Repository-owned scope: most records here are immediately followed
        // by finish(), which would cancel lifecycleScope mid-write.
        alarmIncidentRepository.recordAsync(
            alarmId = alarmId,
            fireId = fireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt) },
            scheduledAt = scheduledAt,
            type = type,
            status = status,
            reasonCode = reasonCode,
            source = "AlarmFiringActivity"
        )
    }
}

private const val TOUCH_NOTE_INTERVAL_MS = 500L

private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION
)

/** From Android 12 the name of the Wi-Fi network needs the precise location. */
private val wifiNamePermission: String
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Manifest.permission.ACCESS_FINE_LOCATION
    } else {
        Manifest.permission.ACCESS_COARSE_LOCATION
    }

internal data class ChallengeAudioDuckingCommand(
    val active: Boolean,
    val volumePercent: Int
)

/**
 * Clears a lock screen that needs no PIN (swipe-only, or a secure lock that
 * Smart Lock is holding open) so the ringing screen opens straight in. A
 * locked PIN, pattern or password lock is left alone: asking to dismiss it
 * puts the PIN pad on top of the ringing screen, hiding Snooze and Dismiss
 * while the alarm rings. The screen already shows over that lock
 * (showWhenLocked). A step that needs the phone unlocked asks through
 * [unlockThen] when the user starts it.
 */
internal fun dismissLockScreenIfUnlocked(activity: Activity, keyguard: KeyguardManager?) {
    if (keyguard != null && keyguard.isKeyguardLocked && !keyguard.isDeviceLocked) {
        keyguard.requestDismissKeyguard(activity, null)
    }
}

/**
 * [dismissLockScreenIfUnlocked] for a resume, trusting only a second read
 * [SWIPE_LOCK_RECHECK_MS] later. SystemUI marks the lock screen as up a
 * moment before it says whether that lock needs a PIN, so a quick double
 * press of the power key can read a PIN lock as one that needs none, and
 * clearing it then puts the PIN pad over the ringing screen.
 */
internal suspend fun dismissLockScreenAfterTwoReads(
    activity: Activity,
    keyguard: KeyguardManager?,
    stillResumed: () -> Boolean
) {
    if (keyguard == null || !keyguard.isKeyguardLocked || keyguard.isDeviceLocked) return
    delay(SWIPE_LOCK_RECHECK_MS)
    if (stillResumed()) dismissLockScreenIfUnlocked(activity, keyguard)
}

internal const val SWIPE_LOCK_RECHECK_MS = 250L

/**
 * Runs [action] once the lock screen is out of the way, asking for the PIN
 * first when it needs one (a lock that needs none goes away without asking).
 * For steps that can't happen over the lock screen: another app's camera, or
 * an NFC tag (Android only reads tags on an unlocked phone).
 */
internal fun unlockThen(activity: Activity, keyguard: KeyguardManager?, action: () -> Unit) {
    if (keyguard?.isKeyguardLocked == true) {
        // The answer can arrive after the alarm closed the ringing screen.
        val screenOpen = { !activity.isFinishing && !activity.isDestroyed }
        keyguard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                if (screenOpen()) action()
            }

            // A tap while a swipe lock is already on its way out (cleared on
            // resume) can get an error even though the lock is gone.
            override fun onDismissError() {
                if (screenOpen() && !keyguard.isKeyguardLocked) action()
            }
        })
    } else {
        action()
    }
}

/**
 * [unlockThen] for a step that opens another app over the ringing screen.
 * The unlock can answer while the ringing screen is hidden, and a camera
 * opened then would race the screen coming back. Such a step waits until the
 * screen is back, and is dropped if the screen is closing by then or the phone
 * locked again in the meantime, since the other app would open behind the
 * lock. Nothing runs if the screen is destroyed first.
 */
internal fun unlockThenWhenShown(
    activity: Activity,
    owner: LifecycleOwner,
    keyguard: KeyguardManager?,
    step: () -> Unit
) {
    unlockThen(activity, keyguard) {
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            step()
        } else {
            owner.lifecycleScope.launch {
                // Resumed, not started: a ringing screen that a newer alarm
                // brings forward only to close it starts but never resumes.
                owner.withResumed {
                    if (!activity.isFinishing && keyguard?.isKeyguardLocked != true) step()
                }
            }
        }
    }
}

/**
 * With [idleResumeSeconds] set (#78), the alarm is quieted only while someone is
 * working on the challenge, and rings at full volume again once they stop.
 */
internal fun shouldDuckAlarmForChallenge(
    enabled: Boolean,
    challengePresent: Boolean,
    challengeSolved: Boolean,
    idleResumeSeconds: Int = 0,
    recentlyInteracted: Boolean = false
): Boolean = enabled && challengePresent && !challengeSolved &&
    (idleResumeSeconds <= 0 || recentlyInteracted)

/**
 * Whether a launch that reached the live singleInstance ringing screen needs a
 * fresh one. A new fire of the same alarm counts: a snooze from the
 * notification leaves the old screen alive, and keeping it would leave the old
 * fire id behind, so dismiss, incidents and the Spotify screen check would all
 * point at a fire that already ended.
 */
internal fun needsFreshFiringScreen(
    currentAlarmId: Long,
    currentIsTest: Boolean,
    currentFireId: String,
    incomingAlarmId: Long,
    incomingIsTest: Boolean,
    incomingFireId: String,
    currentIsEarlyDismiss: Boolean = false,
    incomingIsEarlyDismiss: Boolean = false
): Boolean {
    if (incomingAlarmId == -1L) return false
    // A silent early-dismiss screen never takes over one that is ringing, and
    // a real ring always takes over a silent one, its own snooze ending included.
    if (incomingIsEarlyDismiss && !currentIsEarlyDismiss) return false
    if (currentIsEarlyDismiss && !incomingIsEarlyDismiss) return true
    return incomingAlarmId != currentAlarmId ||
        incomingIsTest != currentIsTest ||
        (incomingFireId.isNotBlank() && incomingFireId != currentFireId)
}
