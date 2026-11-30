package com.sysadmindoc.alarmclock.ui.alarmedit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import io.mockk.coEvery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlarmEditTemplateTest {

    private val dispatcher = StandardTestDispatcher()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val workday = Alarm(
        id = 9L,
        hour = 5,
        minute = 5,
        label = "Work",
        isEnabled = false,
        repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
        ringtoneUri = "content://media/external/audio/media/7",
        vibrationEnabled = false,
        volume = 55,
        gradualVolumeSeconds = 90,
        snoozeDurationMinutes = 7,
        maxSnoozeCount = 1,
        challengeType = "MATH_HARD",
        challengeChain = "MATH_EASY,STROOP",
        challengeRepeatCount = 2,
        nfcTagId = "04a1\tKitchen",
        createdAt = 1_700_000_000_000L,
        nextTriggerTime = 1_700_000_500_000L,
        sortOrder = 4_000
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a new alarm starts from the saved template but keeps the usual time`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(
            context,
            AppSettings(defaultSnoozeDuration = 25, newAlarmTemplate = NewAlarmTemplate.encode(workday))
        )
        val before = LocalTime.now()
        val editor = fixture.editor()
        advanceUntilIdle()
        val after = LocalTime.now()

        val state = editor.uiState.value
        assertFalse(state.isEditing)
        assertEquals("Work", state.label)
        assertEquals(workday.repeatDays, state.repeatDays)
        assertEquals(workday.ringtoneUri, state.ringtoneUri)
        assertFalse(state.vibrationEnabled)
        assertEquals(55, state.volume)
        assertEquals(90, state.gradualVolumeSeconds)
        // The template's own snooze wins over the plain default.
        assertEquals(7, state.snoozeDurationMinutes)
        assertEquals(1, state.maxSnoozeCount)
        assertEquals("MATH_HARD", state.challengeType)
        assertEquals("MATH_EASY,STROOP", state.challengeChain)
        assertEquals(2, state.challengeRepeatCount)
        assertEquals("04a1\tKitchen", state.nfcTagId)
        assertTrue(
            (state.hour to state.minute) in setOf(
                AlarmEditViewModelFixture.defaultNewAlarmTime(before),
                AlarmEditViewModelFixture.defaultNewAlarmTime(after)
            )
        )
        assertFalse("an untouched template draft has nothing to discard", state.hasUnsavedChanges)
    }

    @Test
    fun `saving a new alarm from the template never reuses the source alarm identity`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(
            context,
            AppSettings(newAlarmTemplate = NewAlarmTemplate.encode(workday))
        )
        val editor = fixture.editor()
        advanceUntilIdle()

        editor.save {}
        advanceUntilIdle()

        val saved = fixture.savedAlarms.single()
        assertEquals(0L, saved.id)
        assertTrue(saved.isEnabled)
        assertEquals(0L, saved.nextTriggerTime)
        assertNotEquals(workday.createdAt, saved.createdAt)
        assertEquals(workday.repeatDays, saved.repeatDays)
    }

    @Test
    fun `without a template a new alarm still uses the settings defaults`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(
            context,
            AppSettings(defaultSnoozeDuration = 25, defaultGradualVolume = 120)
        )
        val editor = fixture.editor()
        advanceUntilIdle()

        val state = editor.uiState.value
        assertEquals(25, state.snoozeDurationMinutes)
        assertEquals(120, state.gradualVolumeSeconds)
        assertEquals("NONE", state.challengeType)
    }

    @Test
    fun `editing an existing alarm ignores the template`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(
            context,
            AppSettings(newAlarmTemplate = NewAlarmTemplate.encode(workday))
        )
        coEvery { fixture.repository.getById(3L) } returns Alarm(id = 3L, hour = 8, minute = 30, label = "Gym")
        val editor = fixture.editor(alarmId = 3L)
        advanceUntilIdle()

        val state = editor.uiState.value
        assertTrue(state.isEditing)
        assertEquals("Gym", state.label)
        assertEquals(8, state.hour)
        assertTrue(state.repeatDays.isEmpty())
    }

    @Test
    fun `save as default stores the editor setup without the alarm identity`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(context)
        coEvery { fixture.repository.getById(9L) } returns workday
        val editor = fixture.editor(alarmId = 9L)
        advanceUntilIdle()
        editor.updateVolume(40)

        var saved = false
        editor.saveAsNewAlarmTemplate { saved = true }
        advanceUntilIdle()

        assertTrue(saved)
        val template = requireNotNull(NewAlarmTemplate.decode(fixture.settingsFlow.value.newAlarmTemplate))
        assertEquals(40, template.volume)
        assertEquals("Work", template.label)
        assertEquals(workday.repeatDays, template.repeatDays)
        assertEquals("MATH_EASY,STROOP", template.challengeChain)
        assertEquals(0L, template.id)
        assertTrue(template.isEnabled)
        assertEquals(0L, template.nextTriggerTime)
        assertEquals(0, template.sortOrder)
        assertNotEquals(workday.createdAt, template.createdAt)
        // Saving a template is not saving the alarm.
        assertTrue(fixture.savedAlarms.isEmpty())
    }

    @Test
    fun `the template keeps its own copy of the reference photo`() = runTest(dispatcher) {
        val alarmPhoto = File(context.filesDir, "photo_match_1700000000000.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val fixture = AlarmEditViewModelFixture(context)
        coEvery { fixture.repository.getById(9L) } returns workday.copy(
            challengeType = "PHOTO_MATCH",
            photoMatchUri = alarmPhoto.absolutePath
        )
        val editor = fixture.editor(alarmId = 9L)
        advanceUntilIdle()

        editor.saveAsNewAlarmTemplate {}
        advanceUntilIdle()
        // Retaking the alarm's photo writes over its file; the template must not follow.
        alarmPhoto.writeBytes(byteArrayOf(9, 9))

        val template = requireNotNull(NewAlarmTemplate.decode(fixture.settingsFlow.value.newAlarmTemplate))
        assertNotEquals(alarmPhoto.absolutePath, template.photoMatchUri)
        assertTrue(File(template.photoMatchUri).readBytes().contentEquals(byteArrayOf(1, 2, 3)))

        // A new alarm made from it gets a copy of its own as well.
        val newEditor = fixture.editor()
        advanceUntilIdle()
        newEditor.save {}
        advanceUntilIdle()

        val savedPhoto = fixture.savedAlarms.single().photoMatchUri
        assertNotEquals(template.photoMatchUri, savedPhoto)
        assertTrue(File(savedPhoto).readBytes().contentEquals(byteArrayOf(1, 2, 3)))
    }
}
