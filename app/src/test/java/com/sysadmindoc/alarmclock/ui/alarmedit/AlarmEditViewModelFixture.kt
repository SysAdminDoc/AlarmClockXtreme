package com.sysadmindoc.alarmclock.ui.alarmedit

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalTime

/**
 * An alarm editor wired to in-memory settings, so a test can read back what
 * the editor wrote to DataStore and which alarm rows it saved.
 */
internal class AlarmEditViewModelFixture(
    private val context: Context,
    settings: AppSettings = AppSettings()
) {
    val settingsFlow = MutableStateFlow(settings)
    val savedAlarms = mutableListOf<Alarm>()
    val discardedDrafts = DiscardedAlarmDrafts()
    val repository: AlarmRepository = mockk(relaxed = true)
    private val scheduler: AlarmScheduler = mockk(relaxed = true)
    private val preferencesManager: PreferencesManager = mockk(relaxed = true)

    init {
        every { preferencesManager.settings } returns settingsFlow
        coEvery { preferencesManager.getCurrentSettings() } answers { settingsFlow.value }
        every { preferencesManager.getCachedSettings() } answers { settingsFlow.value }
        coEvery { preferencesManager.update(any()) } coAnswers {
            val transform = firstArg<(AppSettings) -> AppSettings>()
            settingsFlow.value = transform(settingsFlow.value)
        }
        coEvery { repository.save(any()) } coAnswers {
            savedAlarms += firstArg<Alarm>()
            77L
        }
    }

    fun editor(
        alarmId: Long = -1L,
        savedState: SavedStateHandle = SavedStateHandle(mapOf("alarmId" to alarmId))
    ): AlarmEditViewModel = AlarmEditViewModel(
        savedStateHandle = savedState,
        context = context,
        repository = repository,
        scheduler = scheduler,
        calculator = mockk<NextAlarmCalculator>(relaxed = true),
        preferencesManager = preferencesManager,
        discardedDrafts = discardedDrafts
    ).also {
        // Photo copies run in place, so advanceUntilIdle sees the whole save.
        it.ioDispatcher = Dispatchers.Unconfined
    }

    companion object {
        /** The time a new alarm opens with: now, rounded up to the next five minutes. */
        fun defaultNewAlarmTime(now: LocalTime): Pair<Int, Int> {
            val rounded = ((now.minute / 5) + 1) * 5
            val hour = if (rounded >= 60) (now.hour + 1) % 24 else now.hour
            return hour to rounded % 60
        }
    }
}
