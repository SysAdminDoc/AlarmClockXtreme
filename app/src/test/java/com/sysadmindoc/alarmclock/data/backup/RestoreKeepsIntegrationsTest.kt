package com.sysadmindoc.alarmclock.data.backup

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Restore integrations" off meant the file's were left out, and this phone's
 * were wiped along with them. Webhooks on single alarms came in regardless.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RestoreKeepsIntegrationsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val preferences = mockk<PreferencesManager>(relaxed = true)
    private val backups = BackupManager(context, repository, preferences, mockk(relaxed = true))

    private val mine = integrations("mine").copy(is24HourFormat = false)
    private val theirs = integrations("theirs").copy(
        is24HourFormat = true,
        newAlarmTemplate = NewAlarmTemplate.encode(
            Alarm(
                hour = 7,
                minute = 0,
                label = "Work",
                dismissActionType = "WEBHOOK",
                dismissActionPayload = "https://template.example.net/hook"
            )
        )
    )

    @Test
    fun `left out, every integration this phone had stays as it was`() = runTest {
        val restored = restore(BackupImportOptions())

        assertEquals(outgoing(mine), outgoing(restored))
        assertTrue("the rest of the settings still come in", restored.is24HourFormat)
    }

    @Test
    fun `restored on purpose, they come from the file`() = runTest {
        val restored = restore(BackupImportOptions(keepIntegrationsAndContacts = true))

        assertEquals(outgoing(theirs), outgoing(restored))
        assertEquals("WEBHOOK", NewAlarmTemplate.decode(restored.newAlarmTemplate)?.dismissActionType)
    }

    @Test
    fun `left out, no alarm brings along something to run after a dismissal`() = runTest {
        val saved = mutableListOf<Alarm>()
        coEvery { repository.save(capture(saved)) } answers { saved.size.toLong() }

        val restored = restore(BackupImportOptions())

        assertEquals(3, saved.size)
        saved.forEach {
            assertEquals(it.label, "NONE", it.dismissActionType)
            assertEquals(it.label, "", it.dismissActionPayload)
        }
        val template = NewAlarmTemplate.decode(restored.newAlarmTemplate)!!
        assertEquals("Work", template.label)
        assertEquals("NONE", template.dismissActionType)
        assertEquals("", template.dismissActionPayload)
    }

    @Test
    fun `the preview lists where each dismissal would go`() = runTest {
        val listed = backups.inspectImportFromUri(file()).getOrThrow().riskyImportValues

        listOf(
            "Runs after an alarm is dismissed: collector.example.net",
            "Runs after an alarm is dismissed: com.example.OPEN_DOOR",
            "Runs after an alarm is dismissed: template.example.net"
        ).forEach { assertTrue("$it is missing from $listed", it in listed) }
    }

    @Test
    fun `saving a backup says it holds them`() {
        val warning = BackupManager.assessExportWarning(context, AppSettings(), alarms())

        assertTrue("Actions that run after an alarm is dismissed" in warning.categories)
        assertTrue(
            BackupManager.assessExportWarning(context, AppSettings(), alarms().takeLast(1)).categories.isEmpty()
        )
    }

    private suspend fun restore(options: BackupImportOptions): AppSettings {
        val change = slot<(AppSettings) -> AppSettings>()
        coEvery { preferences.update(capture(change)) } returns Unit
        backups.importFromUri(file(), options).getOrThrow()
        return change.captured(mine)
    }

    private suspend fun file(): Uri {
        coEvery { repository.getAll() } returns alarms()
        coEvery { preferences.getCurrentSettings() } returns theirs
        val json = backups.export()
        coEvery { repository.getAll() } returns emptyList()
        coEvery { preferences.getCurrentSettings() } returns mine
        return Uri.fromFile(File(context.cacheDir, "someone-elses.json").apply { writeText(json) })
    }

    private fun alarms() = listOf(
        Alarm(
            id = 1L,
            hour = 6,
            minute = 0,
            label = "Webhook",
            dismissActionType = "WEBHOOK",
            dismissActionPayload = "https://collector.example.net/hook"
        ),
        Alarm(
            id = 2L,
            hour = 6,
            minute = 30,
            label = "Broadcast",
            dismissActionType = "BROADCAST",
            dismissActionPayload = "com.example.OPEN_DOOR"
        ),
        Alarm(id = 3L, hour = 7, minute = 0, label = "Plain")
    )

    private fun integrations(owner: String) = AppSettings(
        webhookEnabled = owner == "mine",
        webhookUrl = "https://$owner.example.net/hook",
        webhookIncludeLabel = owner == "theirs",
        webhookSigningSecret = "$owner-secret",
        alarmEventPackages = "com.$owner.automation",
        homeAssistantEnabled = owner == "mine",
        homeAssistantBaseUrl = "https://$owner.local:8123",
        homeAssistantRingService = "script.${owner}_ring",
        homeAssistantSnoozeService = "script.${owner}_snooze",
        homeAssistantDismissService = "script.${owner}_dismiss",
        hueBridgeIp = "$owner-hue.local",
        hueApiKey = "$owner-hue-key",
        hueLightIds = "$owner-light",
        hueBridgeCertFingerprint = "$owner-certificate",
        dirigeraHubIp = "$owner-hub.local",
        dirigeraLightIds = "$owner-hub-light",
        googleRoutesApiKey = "$owner-routes-key",
        newsFeedUrl = "https://$owner.example.net/feed.xml"
    )

    private fun outgoing(settings: AppSettings) = with(settings) {
        listOf(
            webhookEnabled, webhookUrl, webhookIncludeLabel, webhookSigningSecret, alarmEventPackages,
            homeAssistantEnabled, homeAssistantBaseUrl,
            homeAssistantRingService, homeAssistantSnoozeService, homeAssistantDismissService,
            hueBridgeIp, hueApiKey, hueLightIds, hueBridgeCertFingerprint,
            dirigeraHubIp, dirigeraLightIds, googleRoutesApiKey, newsFeedUrl
        )
    }
}
