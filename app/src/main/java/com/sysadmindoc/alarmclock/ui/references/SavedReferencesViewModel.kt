package com.sysadmindoc.alarmclock.ui.references

import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

/** The tags, codes, networks and photos saved in Settings for any alarm to pick. */
@HiltViewModel
class SavedReferencesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val repository: AlarmRepository
) : ViewModel() {

    val references: StateFlow<List<SavedReference>> = preferencesManager.settings
        .map { SavedReferences.decode(it.savedChallengeReferences) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // A deleted photo's file outlives its Undo, so it's cleared here, the
        // next time the list opens, once nothing names it.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val settings = preferencesManager.getCurrentSettings()
                val inUse = buildSet {
                    SavedReferences.decode(settings.savedChallengeReferences)
                        .filter { it.type == SavedReferenceType.PHOTO.name }
                        .forEach { add(it.value) }
                    repository.getAll().forEach { add(it.photoMatchUri) }
                    NewAlarmTemplate.decode(settings.newAlarmTemplate)?.let { add(it.photoMatchUri) }
                }
                PhotoMatcher.pruneSavedPhotos(context, inUse)
            } catch (e: IOException) {
                // Left for the next visit; a stray file costs only space.
                Log.w(TAG, "Couldn't clear unused saved photos", e)
            } catch (e: SQLiteException) {
                Log.w(TAG, "Couldn't read alarms to clear unused saved photos", e)
            }
        }
    }

    /** Adds an entry; [onDone] hears false when the value is blank or already saved. */
    fun add(type: SavedReferenceType, name: String, value: String, onDone: (added: Boolean) -> Unit = {}) {
        viewModelScope.launch {
            var added = false
            update { list ->
                SavedReferences.add(list, type, name = name, value = value).also { added = it !== list }
            }
            onDone(added)
        }
    }

    fun rename(id: String, name: String) {
        viewModelScope.launch { update { SavedReferences.rename(it, id, name) } }
    }

    /** Deletes at once and hands back what Undo needs. */
    fun remove(id: String, onRemoved: (SavedReferences.Removal) -> Unit) {
        viewModelScope.launch {
            var removal: SavedReferences.Removal? = null
            update { list ->
                SavedReferences.remove(list, id)?.also { removal = it }?.remaining ?: list
            }
            removal?.let(onRemoved)
        }
    }

    fun restore(removal: SavedReferences.Removal) {
        viewModelScope.launch { update { SavedReferences.restore(it, removal.entry, removal.index) } }
    }

    /** Saves a camera shot as a new photo entry. */
    fun addPhoto(bitmap: Bitmap, name: String, onDone: (added: Boolean) -> Unit) {
        val id = UUID.randomUUID().toString()
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        PhotoMatcher.saveNamedReference(context, PhotoMatcher.savedPhotoName(id), bitmap)
                    }.getOrNull()
                } finally {
                    bitmap.recycle()
                }
            }
            addPhotoPath(id, name, path, onDone)
        }
    }

    /** Copies a gallery photo into app storage as a new photo entry, so it outlives the picker's access. */
    fun addPickedPhoto(uri: Uri, name: String, onDone: (added: Boolean) -> Unit) {
        val id = UUID.randomUUID().toString()
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                PhotoMatcher.decodePicked(context, uri)?.let { bitmap ->
                    try {
                        runCatching {
                            PhotoMatcher.saveNamedReference(context, PhotoMatcher.savedPhotoName(id), bitmap)
                        }.getOrNull()
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            addPhotoPath(id, name, path, onDone)
        }
    }

    private suspend fun addPhotoPath(id: String, name: String, path: String?, onDone: (Boolean) -> Unit) {
        if (path == null) {
            onDone(false)
            return
        }
        update { SavedReferences.add(it, SavedReferenceType.PHOTO, name = name, value = path, id = id) }
        onDone(true)
    }

    private suspend fun update(transform: (List<SavedReference>) -> List<SavedReference>) {
        preferencesManager.update { settings ->
            val list = SavedReferences.decode(settings.savedChallengeReferences)
            settings.copy(savedChallengeReferences = SavedReferences.encode(transform(list)))
        }
    }

    private companion object {
        const val TAG = "SavedReferences"
    }
}
