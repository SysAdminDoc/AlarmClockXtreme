package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.PlaceFix
import com.sysadmindoc.alarmclock.util.PlaceFixes
import io.mockk.coEvery
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlarmEditSkipPlaceTest {
    private val dispatcher = StandardTestDispatcher()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val fixture = AlarmEditViewModelFixture(app)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkConstructor(PlaceFixes::class)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `an alarm that should be quiet somewhere has to know where`() = runTest(dispatcher) {
        val editor = fixture.editor()
        advanceUntilIdle()
        editor.updateSkipPlace(true)

        editor.save {}
        advanceUntilIdle()

        assertEquals(app.getString(R.string.alarm_edit_save_error_skip_place), editor.uiState.value.saveError)
        assertTrue(fixture.savedAlarms.isEmpty())
    }

    @Test
    fun `the spot the phone is at is saved with the alarm`() = runTest(dispatcher) {
        val found = CompletableDeferred<PlaceFix?>()
        coEvery { anyConstructed<PlaceFixes>().here() } coAnswers { found.await() }
        val editor = fixture.editor()
        advanceUntilIdle()
        editor.updateSkipPlace(true)
        editor.updateSkipPlaceRadius(500)

        editor.saveSkipPlaceHere()
        advanceUntilIdle()
        assertEquals(SkipPlaceSaving.LOOKING, editor.skipPlaceSaving.value)
        found.complete(PlaceFix(51.5, -0.125, 20f, 0L))
        advanceUntilIdle()
        assertEquals(SkipPlaceSaving.SAVED, editor.skipPlaceSaving.value)
        editor.save {}
        advanceUntilIdle()

        val saved = fixture.savedAlarms.single()
        assertTrue(saved.skipPlaceEnabled)
        assertEquals(51.5, saved.skipPlaceLat, 0.0)
        assertEquals(-0.125, saved.skipPlaceLng, 0.0)
        assertEquals(500, saved.skipPlaceRadius)
    }

    @Test
    fun `a place that couldn't be found keeps the one saved before`() = runTest(dispatcher) {
        coEvery { anyConstructed<PlaceFixes>().here() } returns null
        val editor = fixture.editor()
        advanceUntilIdle()
        editor.updateSkipPlaceTarget(10.0, 20.0)

        editor.saveSkipPlaceHere()
        advanceUntilIdle()

        assertEquals(SkipPlaceSaving.FAILED, editor.skipPlaceSaving.value)
        assertEquals(10.0, editor.uiState.value.skipPlaceLat, 0.0)
    }
}
