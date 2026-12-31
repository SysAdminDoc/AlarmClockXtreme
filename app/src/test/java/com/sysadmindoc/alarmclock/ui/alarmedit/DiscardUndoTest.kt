package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.navigation.DiscardedDraftUndo
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.coEvery
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Leaving the editor used to ask first. Now it closes at once and Undo brings the edits back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiscardUndoTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val fixture = AlarmEditViewModelFixture(context).apply {
        coEvery { repository.getById(5L) } returns
            Alarm(id = 5L, hour = 7, minute = 30, label = "Work", repeatDays = setOf(DayOfWeek.MONDAY))
    }

    @Test
    fun `Undo opens the editor with the same edits against the same saved alarm`() {
        var editorOpen by mutableStateOf(true)
        var reopened: Long? = null
        composeRule.setContent {
            AlarmClockXtremeTheme {
                val snackbar = remember { SnackbarHostState() }
                SnackbarHost(snackbar)
                DiscardedDraftUndo(fixture.discardedDrafts, editorOpen, snackbar) { reopened = it }
            }
        }
        val edited = editedAlarm()
        val before = edited.uiState.value

        edited.discardChanges()
        composeRule.waitForIdle()
        // The editor is still closing, so nothing is said on top of it.
        composeRule.onNodeWithText(context.getString(R.string.alarm_edit_changes_discarded)).assertDoesNotExist()
        editorOpen = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.alarm_edit_changes_discarded)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.common_undo)).performClick()
        composeRule.waitUntil(5_000L) { reopened != null }

        assertEquals(5L, reopened)
        val back = fixture.editor(alarmId = 5L)
        composeRule.waitUntil(5_000L) { back.uiState.value.hasUnsavedChanges }
        assertEquals(before, back.uiState.value)
        // Its baseline is the saved alarm, so taking the edits out by hand leaves nothing to save.
        back.updateLabel("Work")
        back.updateTime(7, 30)
        composeRule.waitUntil(5_000L) { !back.uiState.value.hasUnsavedChanges }
        assertTrue(fixture.savedAlarms.isEmpty())
    }

    @Test
    fun `an editor opened without Undo starts from the saved alarm`() {
        editedAlarm().discardChanges()

        val fresh = fixture.editor(alarmId = 5L)
        composeRule.waitUntil(5_000L) { fresh.uiState.value.label == "Work" }

        assertEquals(30, fresh.uiState.value.minute)
        assertFalse(fresh.uiState.value.hasUnsavedChanges)
        assertNull("the offer ends once an editor opens", fixture.discardedDrafts.offered.value)
    }

    private fun editedAlarm(): AlarmEditViewModel {
        val editor = fixture.editor(alarmId = 5L)
        composeRule.waitUntil(5_000L) { editor.uiState.value.label == "Work" }
        editor.updateLabel("Gym")
        editor.updateTime(7, 45)
        composeRule.waitUntil(5_000L) { editor.uiState.value.hasUnsavedChanges }
        return editor
    }
}
