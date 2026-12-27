package com.sysadmindoc.alarmclock.ui.alarmfiring

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.ui.alarmfiring.challenges.Challenge
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A Photo Match alarm whose saved photo is gone or damaged took any photo at all. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class PhotoMatchWithoutPhotoTest {
    private val dispatcher = StandardTestDispatcher()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val notice get() = context.getString(R.string.firing_challenge_photo_unreadable)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a missing photo gets a math problem and says why`() = runTest(dispatcher) {
        val ringing = ringing(File(PhotoMatcher.photoDir(context), "gone.jpg").absolutePath)

        assertTrue("${ringing.uiState.value.challenge}", ringing.uiState.value.challenge is Challenge.MathChallenge)
        assertEquals(notice, ringing.uiState.value.challengeNotice)
        assertFalse(ringing.uiState.value.canDismiss)
    }

    @Test
    fun `so does an empty file`() = runTest(dispatcher) {
        val empty = File(PhotoMatcher.photoDir(context), "empty.jpg").apply { writeBytes(ByteArray(0)) }

        val ringing = ringing(empty.absolutePath)

        assertTrue("${ringing.uiState.value.challenge}", ringing.uiState.value.challenge is Challenge.MathChallenge)
        assertEquals(notice, ringing.uiState.value.challengeNotice)
    }

    @Test
    fun `and one that is a later step`() = runTest(dispatcher) {
        val ringing = ringing("/nowhere/gone.jpg", chain = "MATH_EASY,PHOTO_MATCH")
        assertEquals("", ringing.uiState.value.challengeNotice)

        ringing.submitMathAnswer(correct = true)

        assertTrue("${ringing.uiState.value.challenge}", ringing.uiState.value.challenge is Challenge.MathChallenge)
        assertEquals(1, ringing.uiState.value.currentChallengeIndex)
        assertEquals(notice, ringing.uiState.value.challengeNotice)
    }

    @Test
    fun `a photo that opens is still the challenge`() = runTest(dispatcher) {
        val ringing = ringing(PhotoMatcher.saveReference(context, 5L, scene()))

        assertTrue("${ringing.uiState.value.challenge}", ringing.uiState.value.challenge is Challenge.PhotoMatchChallenge)
        assertEquals("", ringing.uiState.value.challengeNotice)
    }

    @Test
    fun `a photo lost while the alarm rings is swapped too`() = runTest(dispatcher) {
        val ringing = ringing(PhotoMatcher.saveReference(context, 5L, scene()))

        ringing.onReferencePhotoUnreadable()

        assertTrue("${ringing.uiState.value.challenge}", ringing.uiState.value.challenge is Challenge.MathChallenge)
        assertEquals(notice, ringing.uiState.value.challengeNotice)
        assertFalse(ringing.uiState.value.canDismiss)
    }

    @Test
    fun `nothing matches a photo that can't be read`() {
        val empty = File(PhotoMatcher.photoDir(context), "empty.jpg").apply { writeBytes(ByteArray(0)) }

        listOf("", "/nowhere/gone.jpg", empty.absolutePath).forEach { saved ->
            assertFalse(saved, PhotoMatcher.canRead(context, saved))
            assertEquals(saved, 0f, PhotoMatcher.compare(context, scene(), saved), 0f)
        }
        assertTrue(PhotoMatcher.canRead(context, PhotoMatcher.saveReference(context, 6L, scene())))
    }

    /** The ringing screen's state once the alarm is loaded. The photo is read on a real thread. */
    private fun TestScope.ringing(photo: String, chain: String = ""): AlarmFiringViewModel {
        val repository = mockk<AlarmRepository>(relaxed = true)
        coEvery { repository.getById(any()) } returns Alarm(
            id = 5L,
            hour = 7,
            minute = 0,
            challengeType = "PHOTO_MATCH",
            challengeChain = chain,
            photoMatchUri = photo
        )
        val preferences = mockk<PreferencesManager>(relaxed = true)
        every { preferences.settings } returns flowOf(AppSettings())
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { preferences.getCachedSettings() } returns AppSettings()
        val viewModel = AlarmFiringViewModel(
            appContext = context,
            savedStateHandle = SavedStateHandle(mapOf(AlarmScheduler.EXTRA_ALARM_ID to 5L)),
            repository = repository,
            eventRepository = mockk(relaxed = true),
            preferencesManager = preferences,
            weatherRepository = mockk(relaxed = true),
            digitalInkChallengeRecognizer = mockk(relaxed = true)
        )
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!viewModel.uiState.value.alarmLoaded && System.nanoTime() < deadline) {
            runCurrent()
            Thread.sleep(5)
        }
        assertTrue("the alarm never loaded", viewModel.uiState.value.alarmLoaded)
        return viewModel
    }

    private fun scene(): Bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.RED)
        canvas.drawRect(200f, 0f, 400f, 300f, Paint().apply { color = Color.BLUE })
    }
}
