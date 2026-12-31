package com.sysadmindoc.alarmclock.ui.alarmedit

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An editor closed with unsaved changes: the edits, and the alarm as it had loaded. */
data class DiscardedAlarmDraft(
    val alarmId: Long,
    val draft: AlarmEditUiState,
    val loaded: AlarmEditUiState
)

/**
 * Carries a discarded draft from the editor that closed to the Undo message on
 * the screen behind it, and into the editor that Undo opens. It stays in this
 * process: a route or an intent could be filled in by another app.
 */
@Singleton
class DiscardedAlarmDrafts @Inject constructor() {
    private val _offered = MutableStateFlow<DiscardedAlarmDraft?>(null)

    /** The draft Undo would bring back, or null once its message went away. */
    val offered: StateFlow<DiscardedAlarmDraft?> = _offered.asStateFlow()

    private var reopening: DiscardedAlarmDraft? = null

    fun offer(draft: DiscardedAlarmDraft) {
        _offered.value = draft
    }

    /** Undo was tapped; the next editor for this alarm starts from [draft]. */
    fun reopen(draft: DiscardedAlarmDraft) {
        reopening = draft
        _offered.value = null
    }

    fun drop(draft: DiscardedAlarmDraft) {
        _offered.compareAndSet(draft, null)
    }

    /** Called as an editor opens, which also ends an offer the user passed by. */
    fun take(alarmId: Long): DiscardedAlarmDraft? {
        _offered.value = null
        return reopening.also { reopening = null }?.takeIf { it.alarmId == alarmId }
    }
}
