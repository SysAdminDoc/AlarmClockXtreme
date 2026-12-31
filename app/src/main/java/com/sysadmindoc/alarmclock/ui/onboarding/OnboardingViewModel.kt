package com.sysadmindoc.alarmclock.ui.onboarding

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.FirstAlarm
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.worker.UpdateCheckWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FirstAlarmOffer(val alarm: Alarm, val is24Hour: Boolean)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val calculator: NextAlarmCalculator,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    /** The alarm this install came with, while it's still there. */
    val firstAlarm: StateFlow<FirstAlarmOffer?> = combine(
        FirstAlarm.id(context),
        repository.observeAll(),
        preferencesManager.settings
    ) { id, alarms, settings ->
        alarms.firstOrNull { it.id == id && id > 0L }?.let { FirstAlarmOffer(it, settings.is24HourFormat) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    /** The daily look for a newer release. Off until someone turns it on. */
    val updateCheck: StateFlow<Boolean> = preferencesManager.settings
        .map { it.updateCheckEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    fun setUpdateCheck(on: Boolean) {
        viewModelScope.launch {
            preferencesManager.update { it.copy(updateCheckEnabled = on) }
            if (on) UpdateCheckWorker.schedule(context) else UpdateCheckWorker.cancel(context)
        }
    }

    fun setFirstAlarm(alarm: Alarm, on: Boolean) {
        viewModelScope.launch {
            if (on) {
                val next = calculator.calculate(alarm)
                repository.setEnabled(alarm.id, enabled = true, nextTrigger = next)
                scheduler.schedule(alarm.copy(isEnabled = true, nextTriggerTime = next))
            } else {
                repository.setEnabled(alarm.id, enabled = false, nextTrigger = 0L)
                scheduler.cancel(alarm.id)
                scheduler.syncBedtimeDndRule()
            }
        }
    }
}
