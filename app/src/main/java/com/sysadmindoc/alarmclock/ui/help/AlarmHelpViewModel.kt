package com.sysadmindoc.alarmclock.ui.help

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.readiness.AlarmBlockers
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.ProcessExitRepository
import com.sysadmindoc.alarmclock.data.support.SupportExportFile
import com.sysadmindoc.alarmclock.data.support.SupportExportManager
import com.sysadmindoc.alarmclock.domain.LastAlarm
import com.sysadmindoc.alarmclock.worker.AlarmHealthIssue
import com.sysadmindoc.alarmclock.worker.alarmHealthIssues
import com.sysadmindoc.alarmclock.worker.alarmHealthSignals
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal data class AlarmHelpState(
    val loaded: Boolean = false,
    val lastAlarm: LastAlarm? = null,
    val alarmsOn: Int = 0,
    val blockers: AlarmBlockers = AlarmBlockers(),
    val phoneIssues: List<AlarmHealthIssue> = emptyList(),
    val use24Hour: Boolean = false
)

/** What happened to the last alarm, and what would stop the next one. */
@HiltViewModel
class AlarmHelpViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmRepository: AlarmRepository,
    private val eventRepository: AlarmEventRepository,
    private val incidentRepository: AlarmIncidentRepository,
    private val exitRepository: ProcessExitRepository,
    private val preferencesManager: PreferencesManager,
    private val supportExportManager: SupportExportManager
) : ViewModel() {

    private val _state = MutableStateFlow(AlarmHelpState())
    internal val state: StateFlow<AlarmHelpState> = _state.asStateFlow()

    private val _preparingBundle = MutableStateFlow(false)
    val preparingBundle: StateFlow<Boolean> = _preparingBundle.asStateFlow()

    /** Called on every return to the page, since most fixes happen in Android's own settings. */
    fun refresh() {
        viewModelScope.launch { _state.value = withContext(Dispatchers.IO) { read() } }
    }

    private suspend fun read(): AlarmHelpState {
        val settings = preferencesManager.getCurrentSettings()
        val last = LastAlarm.from(
            events = eventRepository.observeRecent(EVENTS).first(),
            incidents = incidentRepository.getRecent(INCIDENTS),
            exits = exitRepository.recentExits()
        )
        return AlarmHelpState(
            loaded = true,
            lastAlarm = last?.copy(
                label = last.label.ifBlank { alarmRepository.getById(last.alarmId)?.label.orEmpty() }
            ),
            alarmsOn = alarmRepository.getEnabled().size,
            blockers = AlarmBlockers.read(context, settings),
            phoneIssues = alarmHealthIssues(alarmHealthSignals(context)),
            use24Hour = settings.is24HourFormat
        )
    }

    /** Null when the bundle couldn't be written. */
    suspend fun createBundle(): SupportExportFile? {
        _preparingBundle.value = true
        return try {
            withContext(Dispatchers.IO) { supportExportManager.createSupportExport() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AlarmHelpViewModel", "The support bundle couldn't be written", e)
            null
        } finally {
            _preparingBundle.value = false
        }
    }

    private companion object {
        const val EVENTS = 20
        const val INCIDENTS = 200
    }
}
