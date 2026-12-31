package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.PlaceChallengeExit
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "I can't get to it" on the challenges that only work in one place. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class PlaceChallengeExitTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val placeBound = listOf("NFC_SCAN", "BARCODE_SCAN", "WIFI_CONNECT", "PHOTO_MATCH")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun alarm(type: String = "NONE", chain: String = "", rounds: Int = 1, exit: Boolean = true) = Alarm(
        id = 5L,
        hour = 7,
        minute = 0,
        isEnabled = true,
        challengeType = type,
        challengeChain = chain,
        challengeRepeatCount = rounds,
        nfcTagId = "04A1B2C3",
        barcodeValue = "KITCHEN-1",
        wifiDismissSsid = "Home",
        photoMatchUri = if (type == "PHOTO_MATCH") savedPhoto() else "",
        placeChallengeExitEnabled = exit
    )

    private fun savedPhoto(): String = PhotoMatcher.saveReference(
        context,
        5L,
        Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.LTGRAY) }
    )

    private fun ring(
        alarm: Alarm,
        scheduledAt: Long = 1_000L,
        extras: Map<String, Any> = emptyMap()
    ): AlarmFiringViewModel {
        val repository = mockk<AlarmRepository>(relaxed = true)
        coEvery { repository.getById(any()) } returns alarm
        val preferences = mockk<PreferencesManager>(relaxed = true)
        every { preferences.settings } returns flowOf(AppSettings())
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val viewModel = AlarmFiringViewModel(
            appContext = context,
            savedStateHandle = SavedStateHandle(
                mapOf<String, Any>(
                    AlarmScheduler.EXTRA_ALARM_ID to alarm.id,
                    AlarmScheduler.EXTRA_SCHEDULED_AT to scheduledAt
                ) + extras
            ),
            repository = repository,
            eventRepository = mockk(relaxed = true),
            preferencesManager = preferences,
            weatherRepository = mockk(relaxed = true),
            digitalInkChallengeRecognizer = mockk(relaxed = true)
        )
        // A saved photo is read on a real thread first.
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!viewModel.state.alarmLoaded && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("the alarm never loaded", viewModel.state.alarmLoaded)
        return viewModel
    }

    private val AlarmFiringViewModel.state get() = uiState.value

    /** Types the sentence on screen, whatever it is. */
    private fun AlarmFiringViewModel.typeSentence(): String {
        val phrase = (state.challenge as Challenge.TypingChallenge).phrase
        updateTypingInput(phrase)
        submitTyping()
        return phrase
    }

    @Test
    fun `each place-bound challenge can be swapped for a sentence, and only typing it ends the alarm`() {
        placeBound.forEachIndexed { index, type ->
            val viewModel = ring(alarm(type), scheduledAt = 1_000L + index)
            assertTrue(type, viewModel.state.placeExitOffered)

            viewModel.exitPlaceChallenge()

            assertTrue(type, viewModel.state.challenge is Challenge.TypingChallenge)
            assertFalse("$type was let go for one tap", viewModel.state.canDismiss)
            assertFalse(type, viewModel.state.placeExitOffered)
            viewModel.updateTypingInput("not the sentence")
            viewModel.submitTyping()
            assertFalse(type, viewModel.state.canDismiss)

            repeat(viewModel.state.placeExitSentences) {
                assertFalse(type, viewModel.state.canDismiss)
                viewModel.typeSentence()
            }
            assertTrue(type, viewModel.state.canDismiss)
        }
    }

    @Test
    fun `a photo still being compared can't touch the typing that took its place`() {
        val viewModel = ring(alarm("PHOTO_MATCH"))
        viewModel.exitPlaceChallenge()

        viewModel.onPhotoTaken(0f)
        viewModel.onPhotoTaken(1f)

        assertEquals(0, viewModel.state.wrongAttempts)
        assertFalse(viewModel.state.canDismiss)
    }

    @Test
    fun `every use in a month asks for one more sentence, and a new month starts over`() {
        val december = LocalDate.of(2026, 12, 3)
        assertEquals(1, PlaceChallengeExit.use(context, "5:1", december))
        assertEquals(2, PlaceChallengeExit.use(context, "5:2", december.plusDays(1)))
        assertEquals(3, PlaceChallengeExit.use(context, "9:3", december.plusDays(28)))
        assertEquals(3, PlaceChallengeExit.usesThisMonth(context, december.plusDays(28)))
        assertEquals(4, PlaceChallengeExit.sentencesFor(context, "5:4", december.plusDays(28)))

        val january = LocalDate.of(2027, 1, 1)
        assertEquals(0, PlaceChallengeExit.usesThisMonth(context, january))
        assertEquals(1, PlaceChallengeExit.use(context, "5:5", january))
        // The same month a year on is a new month too.
        assertEquals(0, PlaceChallengeExit.usesThisMonth(context, january.plusYears(1)))
    }

    @Test
    fun `the second ring that uses it has two different sentences to type`() {
        ring(alarm("NFC_SCAN"), scheduledAt = 1_000L).exitPlaceChallenge()

        val viewModel = ring(alarm("NFC_SCAN"), scheduledAt = 2_000L)
        assertEquals(2, viewModel.state.placeExitCost)
        viewModel.exitPlaceChallenge()
        assertEquals(1 to 2, viewModel.state.placeExitSentence to viewModel.state.placeExitSentences)
        val first = viewModel.typeSentence()

        assertFalse(viewModel.state.canDismiss)
        assertEquals("", viewModel.state.typingInput)
        assertEquals(2, viewModel.state.placeExitSentence)
        val second = viewModel.typeSentence()

        assertNotEquals(first, second)
        assertTrue(viewModel.state.canDismiss)
    }

    @Test
    fun `the same alarm after a snooze costs what it did before`() {
        ring(alarm("NFC_SCAN"), scheduledAt = 1_000L).exitPlaceChallenge()
        AlarmRuntimeState.rememberOccurrence(context, 5L, 1_000L)
        AlarmRuntimeState.setSnoozeCount(context, 5L, 1)

        val viewModel = ring(alarm("NFC_SCAN"), scheduledAt = 601_000L)
        assertEquals(1, viewModel.state.placeExitCost)
        viewModel.exitPlaceChallenge()

        assertFalse(viewModel.state.canDismiss)
        assertEquals(1, PlaceChallengeExit.usesThisMonth(context))
    }

    @Test
    fun `inside a repeated chain only the step on screen is swapped, at the same price each round`() {
        val viewModel = ring(alarm(chain = "NFC_SCAN,MATH_EASY", rounds = 2))

        viewModel.exitPlaceChallenge()
        assertEquals(0, viewModel.state.currentChallengeIndex)
        viewModel.typeSentence()

        assertEquals(1, viewModel.state.currentChallengeIndex)
        assertTrue(viewModel.state.challenge is Challenge.MathChallenge)
        assertFalse("math works anywhere", viewModel.state.placeExitOffered)
        viewModel.exitPlaceChallenge()
        assertTrue(viewModel.state.challenge is Challenge.MathChallenge)
        viewModel.submitMathAnswer(correct = true)

        assertEquals(2, viewModel.state.currentRound)
        assertTrue(viewModel.state.challenge is Challenge.NfcChallenge)
        viewModel.exitPlaceChallenge()
        assertEquals(1, viewModel.state.placeExitSentences)
        assertEquals(2, viewModel.state.currentChallengeIndex)
        viewModel.typeSentence()
        assertFalse(viewModel.state.canDismiss)
        viewModel.submitMathAnswer(correct = true)

        assertTrue(viewModel.state.canDismiss)
        assertEquals("one ring is one use", 1, PlaceChallengeExit.usesThisMonth(context))
    }

    @Test
    fun `an alarm with it switched off doesn't offer it`() {
        val viewModel = ring(alarm("NFC_SCAN", exit = false))

        assertFalse(viewModel.state.placeExitOffered)
        viewModel.exitPlaceChallenge()

        assertTrue(viewModel.state.challenge is Challenge.NfcChallenge)
        assertEquals(0, PlaceChallengeExit.usesThisMonth(context))
    }

    @Test
    fun `ending a snoozed alarm early still takes the typing`() {
        val viewModel = ring(
            alarm("NFC_SCAN"),
            scheduledAt = System.currentTimeMillis() + 600_000L,
            extras = mapOf(AlarmFireDismissContract.EXTRA_EARLY_DISMISS to true)
        )

        viewModel.exitPlaceChallenge()
        assertFalse(viewModel.state.canDismiss)
        viewModel.typeSentence()
        assertTrue(viewModel.state.canDismiss)
    }

    @Test
    fun `a test ring tries it without using it up`() {
        val viewModel = ring(alarm("NFC_SCAN"), extras = mapOf(AlarmTestRun.EXTRA_TEST_RUN to true))

        viewModel.exitPlaceChallenge()
        viewModel.typeSentence()

        assertTrue(viewModel.state.canDismiss)
        assertEquals(0, PlaceChallengeExit.usesThisMonth(context))
    }

    @Test
    fun `the ringing screen has the button and says what it costs`() {
        PlaceChallengeExit.use(context, "9:1")
        val viewModel = ring(alarm("WIFI_CONNECT"))
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(onDismiss = {}, onSnooze = {}, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(context.resources.getQuantityString(R.plurals.firing_place_exit_cost, 2, 2))
            .assertExists()
        composeRule.onNodeWithText(context.getString(R.string.firing_place_exit))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.onNodeWithText(context.getString(R.string.firing_place_exit_progress, 1, 2)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.firing_place_exit)).assertDoesNotExist()
    }
}
