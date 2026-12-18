package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import io.mockk.coEvery
import io.mockk.coVerify
import java.time.DayOfWeek
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Android closes the app behind the camera or a picker when the phone is short
 * of memory. The editor used to come back with the alarm as saved, every
 * unsaved change gone, and a photo that arrived before the load written over.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmEditDraftRestoreTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var fixture: AlarmEditViewModelFixture

    private val stored = Alarm(
        id = ALARM_ID,
        hour = 7,
        minute = 0,
        label = "Work",
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY),
        photoMatchUri = "photo_old.jpg",
        createdAt = 1_000L
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        fixture = AlarmEditViewModelFixture(context)
        coEvery { fixture.repository.getById(ALARM_ID) } returns stored
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `edits and a new photo outlive the process and save`() = runTest(dispatcher) {
        val before = SavedStateHandle(mapOf("alarmId" to ALARM_ID))
        val first = fixture.editor(ALARM_ID, before)
        advanceUntilIdle()
        first.updateTime(8, 15)
        first.updatePhotoMatchUri("photo_new.jpg")
        advanceUntilIdle()

        // What Android hands the new process: the saved state, nothing else.
        val after = SavedStateHandle(before.keys().associateWith { before.get<Any>(it) })
        val second = fixture.editor(ALARM_ID, after)
        advanceUntilIdle()

        val state = second.uiState.value
        assertEquals(8, state.hour)
        assertEquals(15, state.minute)
        assertEquals("photo_new.jpg", state.photoMatchUri)
        assertEquals("Work", state.label)
        assertTrue(state.isEditing)
        assertTrue("still unsaved against the alarm as it loaded", state.hasUnsavedChanges)
        coVerify(exactly = 1) { fixture.repository.getById(ALARM_ID) }

        second.save {}
        advanceUntilIdle()

        val saved = fixture.savedAlarms.last()
        assertEquals(ALARM_ID, saved.id)
        assertEquals(8, saved.hour)
        assertEquals(15, saved.minute)
        assertEquals("photo_new.jpg", saved.photoMatchUri)
    }

    @Test
    fun `a photo that comes back before the load lands on the loaded alarm`() = runTest(dispatcher) {
        val load = CompletableDeferred<Alarm?>()
        coEvery { fixture.repository.getById(ALARM_ID) } coAnswers { load.await() }
        val editor = fixture.editor(ALARM_ID)
        advanceUntilIdle()

        editor.updatePhotoMatchUri("photo_new.jpg")
        load.complete(stored)
        advanceUntilIdle()

        val state = editor.uiState.value
        assertEquals("photo_new.jpg", state.photoMatchUri)
        assertEquals("Work", state.label)
        assertEquals(7, state.hour)
        assertTrue(state.isEditing)
        assertTrue(state.hasUnsavedChanges)
    }

    @Test
    fun `a location fix and a background picked before the load both survive it`() = runTest(dispatcher) {
        val load = CompletableDeferred<Alarm?>()
        coEvery { fixture.repository.getById(ALARM_ID) } coAnswers { load.await() }
        val editor = fixture.editor(ALARM_ID)
        advanceUntilIdle()

        editor.updateLocationDismissTarget(40.5, -74.25)
        editor.updateFiringBackgroundImage("content://pics/7")
        load.complete(stored)
        advanceUntilIdle()

        val state = editor.uiState.value
        assertTrue(state.locationDismissEnabled)
        assertEquals(40.5, state.locationDismissLat, 0.0)
        assertEquals(-74.25, state.locationDismissLng, 0.0)
        assertEquals("content://pics/7", state.firingBackgroundImageUri)
        assertTrue(state.firingBackgroundImageEnabled)
        assertEquals("Work", state.label)
    }

    @Test
    fun `an unchanged reopen reads as clean`() = runTest(dispatcher) {
        val before = SavedStateHandle(mapOf("alarmId" to ALARM_ID))
        fixture.editor(ALARM_ID, before)
        advanceUntilIdle()

        val after = SavedStateHandle(before.keys().associateWith { before.get<Any>(it) })
        val reopened = fixture.editor(ALARM_ID, after)
        advanceUntilIdle()
        val state = reopened.uiState.value

        assertEquals("Work", state.label)
        assertFalse(state.hasUnsavedChanges)
        reopened.updateLabel("Gym")
        advanceUntilIdle()
        assertTrue(reopened.uiState.value.hasUnsavedChanges)
    }

    @Test
    fun `a saved draft that doesn't read back falls back to the stored alarm`() = runTest(dispatcher) {
        val handle = SavedStateHandle(mapOf("alarmId" to ALARM_ID, "alarm_edit_draft" to "{not json"))
        val editor = fixture.editor(ALARM_ID, handle)
        advanceUntilIdle()

        assertEquals("Work", editor.uiState.value.label)
        assertEquals(7, editor.uiState.value.hour)
    }

    @Test
    fun `every draft field round-trips and screen state starts fresh`() {
        val draft = AlarmEditUiState(
            hour = 6,
            minute = 45,
            label = "Gym",
            repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
            monthlyDay = Alarm.MONTHLY_LAST_DAY,
            ringtoneUri = "content://media/12",
            volume = 70,
            challengeType = "PHOTO",
            isEditing = true,
            createdAt = 123_456L,
            photoMatchUri = "/data/photos/photo_match_123456.jpg",
            locationDismissEnabled = true,
            locationDismissLat = 51.5,
            locationDismissLng = -0.125,
            guardianPhone = "+15550100",
            timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED,
            fixedTimezoneId = "Asia/Tokyo",
            isSaving = true,
            saveError = "Retry",
            notFound = true,
            forecastDates = listOf(ForecastEntry(5L)),
            hasUnsavedChanges = true
        )
        val handle = SavedStateHandle()
        val saver = AlarmEditDraftSaver(handle)

        saver.save(draft, loaded = draft.copy(label = "Work"))
        saver.save(draft, loaded = draft.copy(label = "ignored, the first baseline stays"))
        val restored = AlarmEditDraftSaver(handle).restore()!!

        assertEquals(
            draft.copy(
                isSaving = false,
                saveError = null,
                notFound = false,
                forecastDates = emptyList(),
                hasUnsavedChanges = false
            ),
            restored.draft
        )
        assertEquals("Work", restored.loaded.label)
        assertNull(AlarmEditDraftSaver(SavedStateHandle()).restore())
    }

    private companion object {
        const val ALARM_ID = 42L
    }
}
