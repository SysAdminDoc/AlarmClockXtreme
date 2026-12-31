package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.remote.CurrentUnits
import com.sysadmindoc.alarmclock.data.remote.CurrentWeather
import com.sysadmindoc.alarmclock.data.remote.WeatherResponse
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.ChallengeNoticeTone
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.DigitalInkChallengeRecognizer
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.DigitalInkRecognitionRequest
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.DigitalInkRecognitionResult
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.InkPoint
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.InkStroke
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.EmojiMemoryPhase
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.MemoryPhase
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.memoryLitTiles
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The firing ViewModel had no test at all, which is how the voice and
 * handwriting notice tones shipped unverified: nothing said that a rejected
 * answer reads as a problem and an accepted one reads as success.
 *
 * The other thing pinned here is the fail-open rule. Dismissal stays locked
 * until the alarm row is loaded, so every path out of loading has to unlock it.
 * An alarm that cannot be turned off is worse than a challenge that gets
 * skipped.
 */
@RunWith(RobolectricTestRunner::class)
class AlarmFiringViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: AlarmRepository
    private lateinit var recognizer: FakeInkRecognizer

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = mockk(relaxed = true)
        recognizer = FakeInkRecognizer()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        AlarmTestRun.clearSnoozeCount(context)
        AlarmRuntimeState.clear(context, 5L)
    }

    @Test
    fun `a rejected voice answer reads as a problem`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "VOICE_PHRASE")
        advanceUntilIdle()

        viewModel.submitVoicePhrase("this is not the phrase at all")

        val state = viewModel.uiState.value
        assertEquals(ChallengeNoticeTone.PROBLEM, state.voiceStatusTone)
        assertFalse(state.challengeSolved)
        assertEquals(1, state.wrongAttempts)
        assertEquals(1, state.totalWrongAttempts)
        // The transcript is kept so the user can see what was heard.
        assertEquals("this is not the phrase at all", state.voiceTranscript)
    }

    @Test
    fun `an accepted voice answer reads as success and finishes the chain`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "VOICE_PHRASE")
        advanceUntilIdle()
        // The phrase is picked at random when the challenge is built, so it has
        // to be read back rather than assumed.
        val phrase = (viewModel.uiState.value.challenge as Challenge.VoicePhraseChallenge).phrase

        viewModel.submitVoicePhrase(phrase)

        val state = viewModel.uiState.value
        assertEquals(ChallengeNoticeTone.SUCCESS, state.voiceStatusTone)
        assertTrue(state.challengeSolved)
        assertEquals(0, state.totalWrongAttempts)
    }

    @Test
    fun `saying nothing at all is a problem, not a pass`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "VOICE_PHRASE")
        advanceUntilIdle()

        viewModel.submitVoicePhrase("   ")

        assertEquals(ChallengeNoticeTone.PROBLEM, viewModel.uiState.value.voiceStatusTone)
        assertFalse(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `handwriting shows progress while the recogniser is working`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "HANDWRITING")
        advanceUntilIdle()
        var toneDuringRecognition: ChallengeNoticeTone? = null
        var busyDuringRecognition = false
        recognizer.onRecognize = {
            toneDuringRecognition = viewModel.uiState.value.handwritingStatusTone
            busyDuringRecognition = viewModel.uiState.value.handwritingBusy
        }
        recognizer.result = DigitalInkRecognitionResult(candidates = listOf("something else"))

        viewModel.submitHandwriting(strokes = listOf(stroke()), width = 100f, height = 100f)
        advanceUntilIdle()

        assertEquals(ChallengeNoticeTone.PROGRESS, toneDuringRecognition)
        assertTrue("the canvas should be locked while recognising", busyDuringRecognition)
        assertFalse("the canvas must unlock afterwards", viewModel.uiState.value.handwritingBusy)
    }

    @Test
    fun `handwriting the wrong word reads as a problem`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "HANDWRITING")
        advanceUntilIdle()
        recognizer.result = DigitalInkRecognitionResult(candidates = listOf("something else"))

        viewModel.submitHandwriting(strokes = listOf(stroke()), width = 100f, height = 100f)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(ChallengeNoticeTone.PROBLEM, state.handwritingStatusTone)
        assertFalse(state.challengeSolved)
        assertEquals(1, state.wrongAttempts)
    }

    @Test
    fun `handwriting the right word reads as success`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "HANDWRITING")
        advanceUntilIdle()
        val target = (viewModel.uiState.value.challenge as Challenge.HandwritingChallenge).targetText
        recognizer.result = DigitalInkRecognitionResult(candidates = listOf(target))

        viewModel.submitHandwriting(strokes = listOf(stroke()), width = 100f, height = 100f)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(ChallengeNoticeTone.SUCCESS, state.handwritingStatusTone)
        assertTrue(state.challengeSolved)
        assertFalse(state.handwritingBusy)
    }

    @Test
    fun `an unavailable recogniser is a problem the user can work around`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "HANDWRITING")
        advanceUntilIdle()
        recognizer.result = DigitalInkRecognitionResult(
            candidates = emptyList(),
            unavailableReason = "model not downloaded"
        )

        viewModel.submitHandwriting(strokes = listOf(stroke()), width = 100f, height = 100f)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(ChallengeNoticeTone.PROBLEM, state.handwritingStatusTone)
        assertFalse(state.handwritingBusy)
        // Not counted against the user: the recogniser failed, they did not.
        assertEquals(0, state.wrongAttempts)

        // The typed fallback still has to work, or the alarm is unbeatable.
        val target = (state.challenge as Challenge.HandwritingChallenge).targetText
        viewModel.submitHandwritingFallback(target)
        assertEquals(ChallengeNoticeTone.SUCCESS, viewModel.uiState.value.handwritingStatusTone)
        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `an empty canvas never reaches the recogniser`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "HANDWRITING")
        advanceUntilIdle()

        viewModel.submitHandwriting(
            strokes = listOf(InkStroke(points = listOf(InkPoint(1f, 1f, 0L)))),
            width = 100f,
            height = 100f
        )
        advanceUntilIdle()

        assertEquals(0, recognizer.calls)
        assertEquals(ChallengeNoticeTone.PROBLEM, viewModel.uiState.value.handwritingStatusTone)
    }

    @Test
    fun `a missing alarm row still unlocks dismissal`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns null

        val viewModel = viewModel()
        advanceUntilIdle()

        assertTrue(
            "dismissal stays locked, so the alarm would ring with no way to stop it",
            viewModel.uiState.value.alarmLoaded
        )
    }

    @Test
    fun `a failure while loading still unlocks dismissal`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } throws IllegalStateException("database gone")

        val viewModel = viewModel()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.alarmLoaded)
    }

    @Test
    fun `submitting the wrong kind of answer changes nothing`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "VOICE_PHRASE")
        advanceUntilIdle()
        val before = viewModel.uiState.value

        // The screen for another challenge type cannot reach into this one.
        viewModel.submitHandwriting(strokes = listOf(stroke()), width = 100f, height = 100f)
        viewModel.submitHandwritingFallback("anything")
        advanceUntilIdle()

        assertEquals(before, viewModel.uiState.value)
        assertEquals(0, recognizer.calls)
    }

    @Test
    fun `a technical failure swaps the challenge for math for the current session`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "SHAKE")
        advanceUntilIdle()
        val originalChallenge = viewModel.uiState.value.challenge
        assertTrue(originalChallenge is Challenge.ShakeChallenge)

        viewModel.handleTechnicalFailure("SENSOR_ERROR")

        val state = viewModel.uiState.value
        assertTrue("challenge should be math after failure", state.challenge is Challenge.MathChallenge)
        assertEquals("MATH_MEDIUM", state.challenge?.type?.name)
        assertFalse("challengeNotice should be populated", state.challengeNotice.isBlank())
        assertFalse("challengeSolved should stay false", state.challengeSolved)
        // Verify state reset
        assertEquals(0, state.shakeCount)
    }

    @Test
    fun `NFC hardware missing swaps the challenge for math`() = runTest(dispatcher) {
        // A tag has to be registered, or the firing screen substitutes math up front.
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "04A1B2C3")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.challenge is Challenge.NfcChallenge)

        viewModel.handleTechnicalFailure("NFC_HARDWARE_MISSING")

        val state = viewModel.uiState.value
        assertTrue(state.challenge is Challenge.MathChallenge)
        assertEquals("MATH_MEDIUM", state.challenge?.type?.name)
    }

    @Test
    fun `a tag id pasted from NFC Tools matches the same tag when it is scanned`() = runTest(dispatcher) {
        // Issue #67: NFC Tools shows the serial as uppercase hex pairs with
        // colons, while the phone reports the same bytes as bare lowercase hex.
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "04:A2:3B:1C:5D:80:00")
        advanceUntilIdle()

        viewModel.onNfcTagDetected("04a23b1c5d8000")

        val state = viewModel.uiState.value
        assertTrue(state.challengeSolved)
        assertEquals(0, state.totalWrongAttempts)
        assertEquals("", state.nfcScanStatus)
    }

    @Test
    fun `a tag id written in reversed byte order still matches`() = runTest(dispatcher) {
        // Some readers print the UID least significant byte first.
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "00 80 5d 1c 3b a2 04")
        advanceUntilIdle()

        viewModel.onNfcTagDetected("04a23b1c5d8000")

        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `a different tag is still refused`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "04:A2:3B:1C:5D:80:00")
        advanceUntilIdle()

        viewModel.onNfcTagDetected("04a23b1c5d8001")

        val state = viewModel.uiState.value
        assertFalse(state.challengeSolved)
        assertEquals(1, state.wrongAttempts)
        assertFalse(state.nfcScanStatus.isBlank())
    }

    @Test
    fun `several tags have to be scanned in their saved order`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "04a1\tKitchen\n04b2\tHall")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.challenge is Challenge.NfcChallenge)

        viewModel.onNfcTagDetected("04a1")

        var state = viewModel.uiState.value
        assertFalse("one of two tags must not dismiss", state.challengeSolved)
        assertEquals(0, state.totalWrongAttempts)
        assertEquals("", state.nfcScanStatus)

        viewModel.onNfcTagDetected("04b2")

        state = viewModel.uiState.value
        assertTrue(state.challengeSolved)
        assertEquals(0, state.totalWrongAttempts)
    }

    @Test
    fun `a wrong tag in the middle keeps the tags already scanned`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "04a1\n04b2\n04c3")
        advanceUntilIdle()

        viewModel.onNfcTagDetected("04a1")
        viewModel.onNfcTagDetected("04ff")

        var state = viewModel.uiState.value
        assertFalse(state.challengeSolved)
        assertEquals(1, state.wrongAttempts)
        assertFalse(state.nfcScanStatus.isBlank())

        // Skipping ahead is wrong too, and still loses nothing.
        viewModel.onNfcTagDetected("04c3")
        assertEquals(2, viewModel.uiState.value.wrongAttempts)

        viewModel.onNfcTagDetected("04b2")
        state = viewModel.uiState.value
        assertFalse(state.challengeSolved)
        assertEquals("", state.nfcScanStatus)

        viewModel.onNfcTagDetected("04c3")
        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `reading the tag that was just scanned again is not a mistake`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "04a1\n04b2")
        advanceUntilIdle()

        viewModel.onNfcTagDetected("04a1")
        viewModel.onNfcTagDetected("04a1")

        assertEquals(0, viewModel.uiState.value.totalWrongAttempts)
        assertFalse(viewModel.uiState.value.challengeSolved)

        viewModel.onNfcTagDetected("04b2")
        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `a tag list inside a repeated chain starts over every round`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            challengeChain = "NFC_SCAN,MATH_EASY",
            challengeRepeatCount = 2,
            nfcTagId = "04:A1\tKitchen\n04:B2\tHall"
        )
        val viewModel = viewModel()
        advanceUntilIdle()
        assertEquals(4, viewModel.uiState.value.totalChallenges)

        viewModel.onNfcTagDetected("04a1")
        assertEquals(0, viewModel.uiState.value.currentChallengeIndex)
        viewModel.onNfcTagDetected("04b2")
        assertEquals(1, viewModel.uiState.value.currentChallengeIndex)
        assertEquals("MATH_EASY", viewModel.uiState.value.challenge?.type?.name)

        viewModel.submitMathAnswer(correct = true)
        assertEquals(2, viewModel.uiState.value.currentChallengeIndex)
        assertTrue(viewModel.uiState.value.challenge is Challenge.NfcChallenge)

        // Round two needs the first tag again, so the last one is out of order.
        viewModel.onNfcTagDetected("04b2")
        assertEquals(1, viewModel.uiState.value.wrongAttempts)
        assertEquals(2, viewModel.uiState.value.currentChallengeIndex)

        viewModel.onNfcTagDetected("04a1")
        viewModel.onNfcTagDetected("04b2")
        assertEquals(3, viewModel.uiState.value.currentChallengeIndex)

        viewModel.submitMathAnswer(correct = true)
        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `a tag list with names but no ids falls back to math`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "NFC_SCAN", nfcTagId = "\tKitchen")
        advanceUntilIdle()

        assertEquals("MATH_MEDIUM", viewModel.uiState.value.challenge?.type?.name)
    }

    @Test
    fun `a code still queued from a finished barcode step doesn't count against the next one`() = runTest(dispatcher) {
        val viewModel = barcodeViewModel(rounds = 2)
        advanceUntilIdle()
        val first = viewModel.uiState.value.challenge as Challenge.BarcodeChallenge

        // Two codes in one frame: the saved one ends the step, the other one
        // was already on its way.
        viewModel.onBarcodeDetected("KITCHEN-1", first)
        viewModel.onBarcodeDetected("OTHER", first)

        val second = viewModel.uiState.value.challenge as Challenge.BarcodeChallenge
        assertTrue("each round is its own step", second !== first)
        assertEquals(1, viewModel.uiState.value.currentChallengeIndex)
        assertEquals(0, viewModel.uiState.value.totalWrongAttempts)
        assertEquals("", viewModel.uiState.value.barcodeScanStatus)

        viewModel.onBarcodeDetected("OTHER", second)

        assertEquals(1, viewModel.uiState.value.wrongAttempts)
        assertFalse(viewModel.uiState.value.barcodeScanStatus.isBlank())
    }

    @Test
    fun `reading the saved code marks the barcode as scanned and a swapped in step does not`() = runTest(dispatcher) {
        val scanned = barcodeViewModel(rounds = 1)
        advanceUntilIdle()
        assertFalse(scanned.uiState.value.barcodeScanned)
        scanned.onBarcodeDetected("KITCHEN-1", scanned.uiState.value.challenge as Challenge.BarcodeChallenge)
        assertTrue(scanned.uiState.value.barcodeScanned)
        assertTrue(scanned.uiState.value.challengeSolved)

        val swapped = barcodeViewModel(rounds = 1)
        advanceUntilIdle()
        swapped.onBarcodeDetected("OTHER", swapped.uiState.value.challenge as Challenge.BarcodeChallenge)
        swapped.onBarcodeCameraFailed(swapped.uiState.value.challenge as Challenge.BarcodeChallenge)
        assertTrue(swapped.uiState.value.challenge is Challenge.MathChallenge)
        assertFalse(swapped.uiState.value.barcodeScanned)
    }

    @Test
    fun `a camera error after the last barcode step is solved leaves it solved`() = runTest(dispatcher) {
        val viewModel = barcodeViewModel(rounds = 1)
        advanceUntilIdle()
        val step = viewModel.uiState.value.challenge as Challenge.BarcodeChallenge

        viewModel.onBarcodeDetected("KITCHEN-1", step)
        viewModel.onBarcodeCameraFailed(step)
        viewModel.onBarcodeDetected("OTHER", step)

        val state = viewModel.uiState.value
        assertTrue(state.challengeSolved)
        assertTrue(state.challenge === step)
        assertEquals(0, state.totalWrongAttempts)
    }

    @Test
    fun `a camera error on the barcode step being solved swaps it for math`() = runTest(dispatcher) {
        val viewModel = barcodeViewModel(rounds = 1)
        advanceUntilIdle()
        val step = viewModel.uiState.value.challenge as Challenge.BarcodeChallenge

        viewModel.onBarcodeCameraFailed(step)

        assertEquals("MATH_MEDIUM", viewModel.uiState.value.challenge?.type?.name)
        assertFalse(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `a wrong math answer brings a new problem`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MATH_HARD")
        advanceUntilIdle()
        val first = viewModel.uiState.value.challenge as Challenge.MathChallenge

        viewModel.submitMathAnswer(false)

        val state = viewModel.uiState.value
        val next = state.challenge as Challenge.MathChallenge
        assertEquals("MATH_HARD", next.type.name)
        assertTrue(next.expression != first.expression)
        assertEquals(1, state.wrongAttempts)
        assertFalse(state.challengeSolved)
    }

    @Test
    fun `snooze switched off takes away the button, flip and cover`() = runTest(dispatcher) {
        val gestures = AppSettings(flipToSnoozeEnabled = true, coverToSnoozeEnabled = true)
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            maxSnoozeCount = 0,
            snoozeEnabled = false
        )
        val viewModel = viewModel(gestures)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.snoozeAllowed)
        assertEquals(0, state.snoozesRemaining)
        assertFalse("flip must not snooze an alarm with snooze off", viewModel.flipToSnoozeEnabled.value)
        assertFalse("cover must not snooze an alarm with snooze off", viewModel.coverToSnoozeEnabled.value)
    }

    @Test
    fun `flip and cover follow the setting once a snoozable alarm loads`() = runTest(dispatcher) {
        val gestures = AppSettings(flipToSnoozeEnabled = true, coverToSnoozeEnabled = true)
        coEvery { repository.getById(any()) } returns Alarm(id = 5L, hour = 7, minute = 0, isEnabled = true)
        val viewModel = viewModel(gestures)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.snoozeAllowed)
        assertTrue(viewModel.flipToSnoozeEnabled.value)
        assertTrue(viewModel.coverToSnoozeEnabled.value)
    }

    @Test
    fun `a repeated chain runs every step of every round before dismiss unlocks`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            challengeChain = "MATH_EASY,MATH_HARD",
            challengeRepeatCount = 3
        )
        val viewModel = viewModel()
        advanceUntilIdle()

        val start = viewModel.uiState.value
        assertEquals(6, start.totalChallenges)
        assertEquals(3, start.challengeRounds)
        assertEquals(2, start.stepsPerRound)
        assertEquals(1, start.currentRound)
        assertEquals(1, start.stepInRound)

        val seen = mutableListOf<Challenge?>(start.challenge)
        val expectedPositions = listOf(1 to 2, 2 to 1, 2 to 2, 3 to 1, 3 to 2)
        val expectedTypes = listOf("MATH_HARD", "MATH_EASY", "MATH_HARD", "MATH_EASY", "MATH_HARD")
        expectedPositions.forEachIndexed { i, (round, step) ->
            viewModel.submitMathAnswer(correct = true)
            val state = viewModel.uiState.value
            assertFalse("dismiss unlocked before the last round finished", state.challengeSolved)
            assertEquals(round, state.currentRound)
            assertEquals(step, state.stepInRound)
            assertEquals(expectedTypes[i], state.challenge?.type?.name)
            seen += state.challenge
        }
        // Each round builds its own puzzle rather than replaying the first one.
        val distinct = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Challenge?, Boolean>())
        distinct.addAll(seen)
        assertEquals(6, distinct.size)

        viewModel.submitMathAnswer(correct = true)

        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `a single challenge with a repeat count runs once per round`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            challengeType = "MATH_EASY",
            challengeRepeatCount = 2
        )
        val viewModel = viewModel()
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.totalChallenges)
        assertEquals(2, viewModel.uiState.value.challengeRounds)
        assertEquals(1, viewModel.uiState.value.stepsPerRound)

        viewModel.submitMathAnswer(correct = true)
        assertFalse(viewModel.uiState.value.challengeSolved)
        assertEquals(2, viewModel.uiState.value.currentRound)

        viewModel.submitMathAnswer(correct = true)
        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    @Test
    fun `a repeat count on an alarm with no challenge leaves nothing to solve`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            challengeRepeatCount = 4
        )
        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.challengeSolved)
        assertEquals(1, state.totalChallenges)
        assertEquals(1, state.challengeRounds)
    }

    @Test
    fun `a test ring is marked and counts only its own snoozes`() = runTest(dispatcher) {
        AlarmRuntimeState.setSnoozeCount(context, 5L, 1)
        AlarmTestRun.setSnoozeCount(context, 5L, 2)

        val viewModel = viewModelFor(challengeType = "NONE", testRun = true)
        assertTrue("the marker has to show before the alarm row loads", viewModel.uiState.value.isTestRun)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isTestRun)
        assertEquals(2, state.snoozesUsed)
    }

    @Test
    fun `a snoozed alarm opened early keeps its challenge and says when it rings (#84)`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MATH_MEDIUM", earlyDismissUntil = 1_700_000_000_000L)
        assertEquals("before the row loads", 1_700_000_000_000L, viewModel.uiState.value.earlyDismissUntil)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1_700_000_000_000L, state.earlyDismissUntil)
        assertTrue(state.challenge is Challenge.MathChallenge)
        assertFalse("the challenge still has to be solved", state.canDismiss)
    }

    @Test
    fun `a ring is never treated as opened early (#84)`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "NONE")
        advanceUntilIdle()

        assertEquals(0L, viewModel.uiState.value.earlyDismissUntil)
    }

    @Test
    fun `a real ring is not marked as a test`() = runTest(dispatcher) {
        AlarmRuntimeState.setSnoozeCount(context, 5L, 1)
        AlarmTestRun.setSnoozeCount(context, 5L, 2)

        val viewModel = viewModelFor(challengeType = "NONE")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isTestRun)
        assertEquals(1, state.snoozesUsed)
    }

    // #79: the show phase lit every tile of the pattern at once, while taps only
    // count in the pattern's order, so the order had to be found by trial and error.
    @Test
    fun `the memory pattern lights its tiles one at a time in the order they have to be tapped`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MEMORY_PATTERN")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.MemoryPatternChallenge

        val shown = watchMemoryPlayback(viewModel, challenge)

        assertEquals(challenge.pattern, shown)
        assertEquals(MemoryPhase.INPUT, viewModel.uiState.value.memoryPhase)
    }

    @Test
    fun `a wrong memory tile plays the order again, and the shown order solves it`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MEMORY_PATTERN")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.MemoryPatternChallenge
        watchMemoryPlayback(viewModel, challenge)

        val wrongTile = (0 until challenge.gridSize * challenge.gridSize).first { it != challenge.pattern[0] }
        viewModel.tapMemoryTile(wrongTile)
        assertEquals(MemoryPhase.WRONG, viewModel.uiState.value.memoryPhase)
        // Taps while the order is being shown again don't count.
        viewModel.tapMemoryTile(challenge.pattern[0])
        assertTrue(viewModel.uiState.value.memoryTappedIndices.isEmpty())

        assertEquals(challenge.pattern, watchMemoryPlayback(viewModel, challenge))
        challenge.pattern.forEach(viewModel::tapMemoryTile)
        assertTrue(viewModel.uiState.value.challengeSolved)
    }

    // Dismiss and Snooze sit above the challenge since #81, so on a phone the
    // board can be below the fold while its show plays. On the emulator the
    // whole memory order ran off screen before the board was scrolled to.
    @Test
    fun `a memory order shown while the board is off screen plays again once it's in view`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MEMORY_PATTERN")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.MemoryPatternChallenge
        viewModel.onWatchBoardInView(false)
        watchMemoryPlayback(viewModel, challenge)

        viewModel.onWatchBoardInView(true)
        runCurrent()

        assertEquals(MemoryPhase.SHOWING, viewModel.uiState.value.memoryPhase)
        assertEquals(challenge.pattern, watchMemoryPlayback(viewModel, challenge))
    }

    @Test
    fun `a memory order watched in full doesn't play again when the board scrolls away and back`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MEMORY_PATTERN")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.MemoryPatternChallenge
        watchMemoryPlayback(viewModel, challenge)

        viewModel.onWatchBoardInView(false)
        viewModel.onWatchBoardInView(true)
        runCurrent()

        assertEquals(MemoryPhase.INPUT, viewModel.uiState.value.memoryPhase)
    }

    @Test
    fun `a memory board tapped while partly hidden doesn't start over`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "MEMORY_PATTERN")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.MemoryPatternChallenge
        viewModel.onWatchBoardInView(false)
        watchMemoryPlayback(viewModel, challenge)

        viewModel.tapMemoryTile(challenge.pattern[0])
        viewModel.onWatchBoardInView(true)
        runCurrent()

        assertEquals(MemoryPhase.INPUT, viewModel.uiState.value.memoryPhase)
        assertEquals(setOf(challenge.pattern[0]), viewModel.uiState.value.memoryTappedIndices)
    }

    @Test
    fun `a Simon order played off screen plays again once the pads are in view`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "SIMON_SAYS")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.SimonSaysChallenge
        viewModel.onWatchBoardInView(false)
        watchSimonPlayback(viewModel, challenge)

        viewModel.onWatchBoardInView(true)
        runCurrent()

        assertEquals(challenge.sequence, watchSimonPlayback(viewModel, challenge))
    }

    @Test
    fun `emoji cards revealed off screen are shown again once they're in view`() = runTest(dispatcher) {
        val viewModel = viewModelFor(challengeType = "EMOJI_MEMORY")
        runCurrent()
        val challenge = viewModel.uiState.value.challenge as Challenge.EmojiMemoryChallenge
        viewModel.onWatchBoardInView(false)
        advanceTimeBy(challenge.revealDurationMs + 100)
        runCurrent()
        assertEquals(EmojiMemoryPhase.INPUT, viewModel.uiState.value.emojiMemoryPhase)

        viewModel.onWatchBoardInView(true)
        runCurrent()

        assertEquals(EmojiMemoryPhase.REVEALING, viewModel.uiState.value.emojiMemoryPhase)
    }

    // #78: with a resume time set, taps and typing keep the alarm quiet, and it
    // rings again once that many seconds pass with neither.
    @Test
    fun `challenge activity keeps the alarm quiet until the resume time passes without any`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            label = "Wake",
            isEnabled = true,
            challengeType = "TYPING"
        )
        val viewModel = viewModel(
            settings = AppSettings(
                challengeAudioDuckingEnabled = true,
                challengeAudioIdleResumeSeconds = 10
            )
        )
        runCurrent()
        assertFalse(viewModel.challengeRecentlyTouched.value)

        viewModel.noteChallengeInteraction()
        assertTrue(viewModel.challengeRecentlyTouched.value)
        advanceTimeBy(9_000)
        runCurrent()
        assertTrue(viewModel.challengeRecentlyTouched.value)

        // A typed letter starts the 10 seconds over.
        viewModel.updateTypingInput("W")
        advanceTimeBy(9_000)
        runCurrent()
        assertTrue(viewModel.challengeRecentlyTouched.value)

        advanceTimeBy(1_500)
        runCurrent()
        assertFalse(viewModel.challengeRecentlyTouched.value)
    }

    /** Steps the clock until taps are accepted, returning the tiles in the order they lit. */
    private fun kotlinx.coroutines.test.TestScope.watchMemoryPlayback(
        viewModel: AlarmFiringViewModel,
        challenge: Challenge.MemoryPatternChallenge
    ): List<Int> {
        val shown = mutableListOf<Int>()
        var ticks = 0
        while (viewModel.uiState.value.memoryPhase != MemoryPhase.INPUT) {
            val state = viewModel.uiState.value
            val lit = memoryLitTiles(challenge, state.memoryPhase, state.memoryShowingStep, state.memoryTappedIndices)
            if (state.memoryPhase == MemoryPhase.SHOWING) {
                assertTrue("one tile at a time, but $lit lit together", lit.size <= 1)
                lit.singleOrNull()?.let { if (shown.lastOrNull() != it) shown += it }
            }
            advanceTimeBy(50)
            runCurrent()
            assertTrue("the pattern never finished playing", ++ticks < 2_000)
        }
        return shown
    }

    /** Steps the clock through one full Simon playback, returning the pads in the order they lit. */
    private fun kotlinx.coroutines.test.TestScope.watchSimonPlayback(
        viewModel: AlarmFiringViewModel,
        challenge: Challenge.SimonSaysChallenge
    ): List<Int> {
        val shown = mutableListOf<Int>()
        var last = -1
        val end = 500L + challenge.sequence.size * (challenge.showDurationMs + 200L) + 200L
        var elapsed = 0L
        while (elapsed < end) {
            val lit = viewModel.uiState.value.simonPlayingIndex
            if (lit >= 0 && lit != last) shown += lit
            last = lit
            advanceTimeBy(25)
            runCurrent()
            elapsed += 25
        }
        return shown
    }

    private fun stroke() = InkStroke(
        points = listOf(InkPoint(1f, 1f, 0L), InkPoint(20f, 30f, 12L), InkPoint(40f, 10f, 24L))
    )

    // #75: the chip read only a cache under an hour old, and the forecast was
    // last fetched the evening before, so after a night it showed nothing.
    @Test
    fun `after a night the ringing screen fetches the morning's weather`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            label = "Wake",
            isEnabled = true
        )
        val weather = mockk<WeatherRepository>(relaxed = true)
        every { weather.getCachedWeather(any(), any()) } returns null
        coEvery { weather.freshForAlarm(any(), any()) } returns WeatherResponse(
            current = CurrentWeather(
                temperature = 52.6,
                humidity = 80,
                weatherCode = 0,
                windSpeed = 3.0,
                feelsLike = 51.0,
                uvIndex = 0.0
            ),
            hourly = null,
            daily = null,
            currentUnits = CurrentUnits(temperature = "°F")
        )

        val viewModel = viewModel(
            settings = AppSettings(lastKnownLatitude = 45.51, lastKnownLongitude = -122.68),
            weatherRepository = weather
        )
        advanceUntilIdle()

        assertEquals("52°F", viewModel.uiState.value.weatherTemp)
        assertEquals(context.getString(R.string.weather_clear_sky), viewModel.uiState.value.weatherDescription)
    }

    @Test
    fun `the ringing screen gets the snooze lengths picked in Settings, shortest first`() = runTest(dispatcher) {
        coEvery { repository.getById(any()) } returns Alarm(id = 5L, hour = 7, minute = 0, label = "Wake")

        val viewModel = viewModel(settings = AppSettings(firingSnoozeChoices = "90,20,90"))
        advanceUntilIdle()

        assertEquals(listOf(20, 90), viewModel.snoozeChoices.value)
    }

    @Test
    fun `snooze goes the moment the cutoff comes, not when the screen opens`() = runTest(dispatcher) {
        // The cutoff is a clock time, so it lands on a whole minute one to two
        // minutes from now.
        val cutoff = java.time.LocalTime.now().plusMinutes(2)
        val now = java.time.LocalTime.now()
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = now.hour,
            minute = now.minute,
            challengeType = "MATH_EASY",
            maxSnoozeCount = 0,
            snoozeCutoffMinute = cutoff.hour * 60 + cutoff.minute
        )
        val viewModel = viewModel()
        runCurrent()

        assertTrue(viewModel.uiState.value.snoozeAllowed)
        assertFalse(viewModel.uiState.value.pastSnoozeCutoff)

        advanceTimeBy(121_000L)
        runCurrent()

        assertFalse(viewModel.uiState.value.snoozeAllowed)
        assertTrue(viewModel.uiState.value.pastSnoozeCutoff)
    }

    private fun viewModelFor(
        challengeType: String,
        nfcTagId: String = "",
        testRun: Boolean = false,
        earlyDismissUntil: Long = 0L
    ): AlarmFiringViewModel {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            label = "Wake",
            isEnabled = true,
            challengeType = challengeType,
            nfcTagId = nfcTagId
        )
        return viewModel(testRun = testRun, earlyDismissUntil = earlyDismissUntil)
    }

    private fun barcodeViewModel(rounds: Int): AlarmFiringViewModel {
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            label = "Wake",
            isEnabled = true,
            challengeType = "BARCODE_SCAN",
            barcodeValue = "KITCHEN-1",
            challengeRepeatCount = rounds
        )
        return viewModel()
    }

    private fun viewModel(
        settings: AppSettings = AppSettings(),
        testRun: Boolean = false,
        weatherRepository: WeatherRepository = mockk(relaxed = true),
        earlyDismissUntil: Long = 0L
    ): AlarmFiringViewModel {
        val preferencesManager: PreferencesManager = mockk(relaxed = true)
        every { preferencesManager.settings } returns flowOf(settings)
        coEvery { preferencesManager.getCurrentSettings() } returns settings
        every { preferencesManager.getCachedSettings() } returns settings

        return AlarmFiringViewModel(
            appContext = context,
            savedStateHandle = SavedStateHandle(
                buildMap<String, Any> {
                    put(AlarmScheduler.EXTRA_ALARM_ID, 5L)
                    if (testRun) put(AlarmTestRun.EXTRA_TEST_RUN, true)
                    if (earlyDismissUntil > 0L) {
                        put(AlarmFireDismissContract.EXTRA_EARLY_DISMISS, true)
                        put(AlarmScheduler.EXTRA_SCHEDULED_AT, earlyDismissUntil)
                    }
                }
            ),
            repository = repository,
            eventRepository = mockk<AlarmEventRepository>(relaxed = true),
            preferencesManager = preferencesManager,
            weatherRepository = weatherRepository,
            digitalInkChallengeRecognizer = recognizer
        )
    }

    private class FakeInkRecognizer : DigitalInkChallengeRecognizer {
        var result = DigitalInkRecognitionResult(candidates = emptyList())
        var calls = 0
        var onRecognize: (() -> Unit)? = null

        override suspend fun recognize(
            request: DigitalInkRecognitionRequest
        ): DigitalInkRecognitionResult {
            calls++
            onRecognize?.invoke()
            return result
        }
    }
}
