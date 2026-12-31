package com.sysadmindoc.alarmclock.ui.navigation

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.alarmedit.DiscardedAlarmDrafts

/**
 * The Undo message after the alarm editor closed with unsaved changes. It waits
 * until [editorOpen] is false, since the editor is still on screen when it asks.
 */
@Composable
internal fun DiscardedDraftUndo(
    drafts: DiscardedAlarmDrafts,
    editorOpen: Boolean,
    snackbarHostState: SnackbarHostState,
    onReopenEditor: (alarmId: Long) -> Unit
) {
    val discarded by drafts.offered.collectAsStateWithLifecycle()
    val message = stringResource(R.string.alarm_edit_changes_discarded)
    val undoLabel = stringResource(R.string.common_undo)
    LaunchedEffect(discarded, editorOpen) {
        val draft = discarded?.takeUnless { editorOpen } ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) {
            drafts.reopen(draft)
            onReopenEditor(draft.alarmId)
        } else {
            drafts.drop(draft)
        }
    }
}
