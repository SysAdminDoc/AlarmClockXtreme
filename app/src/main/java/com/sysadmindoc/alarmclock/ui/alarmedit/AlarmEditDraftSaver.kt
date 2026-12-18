package com.sysadmindoc.alarmclock.ui.alarmedit

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi

/**
 * Keeps the editor's draft, and the alarm as it loaded, in the screen's saved
 * state. Android closes the app behind the camera or a picker when the phone
 * is short of memory; without this the editor came back with the alarm as
 * saved and every unsaved change gone.
 */
internal class AlarmEditDraftSaver(private val handle: SavedStateHandle) {

    data class Restored(val draft: AlarmEditUiState, val loaded: AlarmEditUiState)

    /** The draft saved before the process ended, or null when there is none. */
    fun restore(): Restored? {
        val draft = decode(handle.get<String>(KEY_DRAFT)) ?: return null
        return Restored(draft = draft, loaded = decode(handle.get<String>(KEY_LOADED)) ?: draft)
    }

    /** [loaded] is written once: it is what "unsaved changes" compares against. */
    fun save(draft: AlarmEditUiState, loaded: AlarmEditUiState) {
        if (!handle.contains(KEY_LOADED)) handle[KEY_LOADED] = adapter.toJson(loaded)
        handle[KEY_DRAFT] = adapter.toJson(draft)
    }

    private fun decode(json: String?): AlarmEditUiState? = json?.let {
        runCatching { adapter.fromJson(it) }
            .onFailure { e -> Log.w(TAG, "Saved editor draft did not read back", e) }
            .getOrNull()
    }

    private companion object {
        const val TAG = "AlarmEditDraftSaver"
        const val KEY_DRAFT = "alarm_edit_draft"
        const val KEY_LOADED = "alarm_edit_loaded"

        val adapter: JsonAdapter<AlarmEditUiState> =
            Moshi.Builder().build().adapter(AlarmEditUiState::class.java)
    }
}
