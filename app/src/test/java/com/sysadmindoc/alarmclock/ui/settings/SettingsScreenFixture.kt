package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.local.AlarmIncidentEventDao
import com.sysadmindoc.alarmclock.data.local.CommuteHistoryStore
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/** The settings screen's own view model over in-memory settings, so a tap can be followed to what it stored. */
internal class SettingsScreenFixture(
    private val context: Application,
    private val incidents: AlarmIncidentEventDao,
    settings: AppSettings = AppSettings()
) {
    val settings = MutableStateFlow(settings)
    val commuteHistory = CommuteHistoryStore(context)

    private val preferencesManager: PreferencesManager = mockk(relaxed = true) {
        every { this@mockk.settings } returns this@SettingsScreenFixture.settings
        every { undecryptableSecrets } returns flowOf(emptySet())
        every { getCachedSettings() } answers { this@SettingsScreenFixture.settings.value }
        coEvery { getCurrentSettings() } answers { this@SettingsScreenFixture.settings.value }
        coEvery { update(any()) } answers {
            val change = firstArg<(AppSettings) -> AppSettings>()
            this@SettingsScreenFixture.settings.value = change(this@SettingsScreenFixture.settings.value)
        }
    }

    fun viewModel() = SettingsViewModel(
        application = context,
        preferencesManager = preferencesManager,
        alarmScheduler = mockk(relaxed = true),
        backupManager = mockk(relaxed = true),
        webhookService = mockk(relaxed = true),
        homeAssistantClient = mockk(relaxed = true),
        healthConnectSleepRepository = mockk(relaxed = true) {
            coEvery { readRecentSleepSummary(any(), any()) } returns HealthConnectSleepSummary()
            every { createPermissionRequestContract() } returns null
        },
        supportExportManager = mockk(relaxed = true),
        alarmRepository = mockk(relaxed = true) { every { observeAll() } returns flowOf(emptyList()) },
        alarmIncidentRepository = AlarmIncidentRepository(incidents, context),
        processExitRepository = mockk(relaxed = true) { coEvery { recentExits() } returns emptyList() },
        hueBridgeClient = mockk(relaxed = true),
        hueTrustStore = mockk(relaxed = true),
        dirigeraClient = mockk(relaxed = true),
        dirigeraTrustStore = mockk(relaxed = true),
        commuteHistoryStore = commuteHistory,
        fossifyImportManager = mockk(relaxed = true),
        sunriseLightController = mockk(relaxed = true),
        updateChecker = mockk(relaxed = true)
    )
}
