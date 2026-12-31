package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.references.SurpriseTargets
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Surprise me": which saved code, tag or photo a ring asks for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class SurpriseTargetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val kettle = SavedReference("k", "BARCODE", "Kettle", "KETTLE-1")
    private val sink = SavedReference("s", "BARCODE", "Sink", "SINK-2")
    private val hall = SavedReference("h", "BARCODE", "Hall", "HALL-3")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun ring(
        saved: List<SavedReference>,
        at: Long,
        type: String = "BARCODE_SCAN",
        rounds: Int = 1,
        surprise: Boolean = true,
        photo: String = "",
        test: Boolean = false
    ): AlarmFiringViewModel {
        val repository = mockk<AlarmRepository>(relaxed = true)
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            isEnabled = true,
            challengeType = type,
            challengeRepeatCount = rounds,
            barcodeValue = "OWN-0",
            nfcTagId = "04A1B2C3",
            photoMatchUri = photo,
            randomSavedTarget = surprise
        )
        val settings = AppSettings(savedChallengeReferences = SavedReferences.encode(saved))
        val preferences = mockk<PreferencesManager>(relaxed = true)
        every { preferences.settings } returns flowOf(settings)
        coEvery { preferences.getCurrentSettings() } returns settings
        every { preferences.getCachedSettings() } returns settings
        val viewModel = AlarmFiringViewModel(
            appContext = context,
            savedStateHandle = SavedStateHandle(
                mapOf(
                    AlarmScheduler.EXTRA_ALARM_ID to 5L,
                    AlarmScheduler.EXTRA_SCHEDULED_AT to at,
                    AlarmTestRun.EXTRA_TEST_RUN to test
                )
            ),
            repository = repository,
            eventRepository = mockk(relaxed = true),
            preferencesManager = preferences,
            weatherRepository = mockk(relaxed = true),
            digitalInkChallengeRecognizer = mockk(relaxed = true)
        )
        // A saved photo is read on a real thread first.
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!viewModel.uiState.value.alarmLoaded && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("the alarm never loaded", viewModel.uiState.value.alarmLoaded)
        return viewModel
    }

    private val AlarmFiringViewModel.code: String
        get() = (uiState.value.challenge as Challenge.BarcodeChallenge).registeredValue

    @Test
    fun `each morning asks for a saved code, never yesterday's, and names it`() {
        val names = listOf(kettle, sink, hall).associate { it.value to it.name }
        var yesterday = ""
        val seen = mutableSetOf<String>()
        repeat(40) { day ->
            val viewModel = ring(listOf(kettle, sink, hall), at = DAY * (day + 1))
            assertTrue(viewModel.code, viewModel.code in names)
            assertNotEquals("day $day", yesterday, viewModel.code)
            assertEquals(names[viewModel.code], viewModel.uiState.value.surpriseName)
            yesterday = viewModel.code
            seen += viewModel.code
        }
        assertEquals(names.keys, seen)
    }

    @Test
    fun `one ring keeps its code through repeat rounds, a new screen and a snooze`() {
        val saved = listOf(kettle, sink, hall)
        val first = ring(saved, at = DAY, rounds = 2)
        val code = first.code
        first.onBarcodeDetected(code, first.uiState.value.challenge as Challenge.BarcodeChallenge)
        assertEquals(code, first.code)

        repeat(10) { assertEquals(code, ring(saved, at = DAY).code) }

        AlarmRuntimeState.rememberOccurrence(context, 5L, DAY)
        AlarmRuntimeState.setSnoozeCount(context, 5L, 1)
        repeat(10) { assertEquals(code, ring(saved, at = DAY + 600_000L).code) }
    }

    @Test
    fun `a code deleted after it was picked falls back to the alarm's own`() {
        val picked = ring(listOf(kettle, sink, hall), at = DAY).code
        val left = listOf(kettle, sink, hall).filter { it.value != picked }

        val viewModel = ring(left, at = DAY)

        assertEquals("OWN-0", viewModel.code)
        assertEquals("", viewModel.uiState.value.surpriseName)
    }

    @Test
    fun `one saved code is no surprise, and neither is the switch off`() {
        assertEquals("OWN-0", ring(listOf(kettle), at = DAY).code)
        assertEquals("OWN-0", ring(emptyList(), at = DAY).code)
        assertEquals("OWN-0", ring(listOf(kettle, sink), at = DAY, surprise = false).code)
    }

    @Test
    fun `a test ring doesn't use up a code`() {
        val before = ring(listOf(kettle, sink), at = DAY).code
        repeat(5) { ring(listOf(kettle, sink), at = DAY * 2, test = true) }

        assertNotEquals(before, ring(listOf(kettle, sink), at = DAY * 3).code)
    }

    @Test
    fun `a tag is picked and named the same way`() {
        val tags = listOf(
            SavedReference("a", "NFC", "Desk", "04AAAAAA"),
            SavedReference("b", "NFC", "Door", "04BBBBBB")
        )

        val challenge = ring(tags, at = DAY, type = "NFC_SCAN").uiState.value.challenge as Challenge.NfcChallenge

        assertTrue(challenge.tags.single().name, challenge.tags.single().name in setOf("Desk", "Door"))
    }

    @Test
    fun `a saved photo that won't open leaves the alarm its own`() {
        val own = PhotoMatcher.saveReference(
            context,
            5L,
            Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.LTGRAY) }
        )
        val gone = listOf(
            SavedReference("a", "PHOTO", "Bath", "/nowhere/bath.jpg"),
            SavedReference("b", "PHOTO", "Desk", "/nowhere/desk.jpg")
        )

        val state = ring(gone, at = DAY, type = "PHOTO_MATCH", photo = own).uiState.value

        assertEquals(own, (state.challenge as Challenge.PhotoMatchChallenge).referencePhotoUri)
        assertEquals("", state.surpriseName)
    }

    @Test
    fun `a network is never a surprise`() {
        val networks = listOf(
            SavedReference("a", "WIFI", "Home", "Home"),
            SavedReference("b", "WIFI", "Work", "Work")
        )
        assertEquals(emptyList<SavedReference>(), SurpriseTargets.choices(networks, SavedReferenceType.WIFI))
    }

    @Test
    fun `the ringing screen says which one`() {
        val viewModel = ring(listOf(kettle, sink), at = DAY)
        composeRule.setContent {
            AlarmClockXtremeTheme {
                AlarmFiringScreen(onDismiss = {}, onSnooze = {}, viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText(
            context.getString(R.string.firing_surprise_target, viewModel.uiState.value.surpriseName)
        ).assertExists()
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
