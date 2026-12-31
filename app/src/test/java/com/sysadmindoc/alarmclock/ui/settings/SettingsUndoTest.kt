package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.AlarmDatabase
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings cleared these behind a question; now they go at once and Undo brings the same data back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class SettingsUndoTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val database = Room.inMemoryDatabaseBuilder(context, AlarmDatabase::class.java)
        .allowMainThreadQueries().build()
    private val incidents = database.alarmIncidentEventDao()

    @After
    fun tearDown() = database.close()

    @Test
    fun `clearing diagnostics can be undone`() {
        val rows = runBlocking {
            repeat(4) { incidents.insert(incident(eventAt = 1_000L + it)) }
            incidents.getAll()
        }
        show(SettingsScreenFixture(context, incidents))
        open(R.string.settings_wake_readiness)

        tap(R.string.settings_clear_diagnostics)
        composeRule.waitUntil(5_000L) { runBlocking { incidents.getAll() }.isEmpty() }
        undo(R.string.settings_diagnostics_cleared)

        composeRule.waitUntil(5_000L) { runBlocking { incidents.getAll() }.size == rows.size }
        assertEquals(rows, runBlocking { incidents.getAll() })
    }

    @Test
    fun `clearing the learned commute can be undone`() {
        val fixture = SettingsScreenFixture(context, incidents, AppSettings(calendarCommuteAwareEnabled = true))
        val now = System.currentTimeMillis()
        listOf("Office", "Gym").forEach { place ->
            repeat(4) { fixture.commuteHistory.record(40.7, -74.0, place, 30 + it, now - it * 60_000L) }
        }
        val stored = storedCommutes()
        assertEquals(2, stored.size)
        show(fixture)
        open(R.string.settings_pane_defaults)

        tap(R.string.settings_commute_history)
        composeRule.waitUntil(5_000L) { storedCommutes().isEmpty() }
        undo(R.string.settings_commute_history_cleared)

        composeRule.waitUntil(5_000L) { storedCommutes().isNotEmpty() }
        assertEquals(stored, storedCommutes())
    }

    @Test
    fun `forgetting the Hue certificate can be undone`() {
        val pin = "ab12cd34".repeat(8)
        val fixture = SettingsScreenFixture(context, incidents, AppSettings(hueBridgeCertFingerprint = pin))
        show(fixture)
        open(R.string.settings_pane_integrations)

        tap(R.string.settings_forget)
        composeRule.waitUntil(5_000L) { fixture.settings.value.hueBridgeCertFingerprint.isEmpty() }
        undo(R.string.settings_hue_forgotten)

        composeRule.waitUntil(5_000L) { fixture.settings.value.hueBridgeCertFingerprint.isNotEmpty() }
        assertEquals(pin, fixture.settings.value.hueBridgeCertFingerprint)
    }

    @Test
    fun `a trip learned before Undo stays with its route`() {
        val store = SettingsScreenFixture(context, incidents).commuteHistory
        val now = System.currentTimeMillis()
        repeat(2) { store.record(40.7, -74.0, "Office", 30, now - (2 - it) * 60_000L) }
        val cleared = store.clear()
        store.record(40.7, -74.0, "Office", 36, now)

        store.restore(cleared)

        assertEquals(3, store.summary(now).sampleCount)
        assertTrue(store.estimate(40.7, -74.0, "Office", now)!!.newestSampleAtMillis == now)
    }

    private fun show(fixture: SettingsScreenFixture) {
        val viewModel = fixture.viewModel()
        composeRule.setContent { AlarmClockXtremeTheme { SettingsScreen(viewModel = viewModel) } }
        composeRule.waitForIdle()
    }

    private fun open(pane: Int) = tap(pane)

    private fun tap(label: Int) {
        val text = hasText(context.getString(label))
        composeRule.waitUntil(10_000L) {
            runCatching { composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(text) }.isSuccess
        }
        composeRule.onNode(text).performClick()
        composeRule.waitForIdle()
    }

    private fun undo(message: Int) {
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(hasText(context.getString(message))).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.common_undo)).performClick()
    }

    private fun storedCommutes(): Map<String, *> =
        context.getSharedPreferences("commute_history", Context.MODE_PRIVATE).all.toMap()

    private fun incident(eventAt: Long) = AlarmIncidentEvent(
        fireId = "alarm-7-test",
        alarmId = 7L,
        scheduledAt = 900L,
        eventAt = eventAt,
        elapsedMs = 100L,
        type = AlarmIncidentEvent.TYPE_BROADCAST,
        status = AlarmIncidentEvent.STATUS_RECEIVED,
        reasonCode = AlarmIncidentEvent.REASON_ALARM_MANAGER_DELIVERED,
        source = "test",
        sdkInt = 35,
        standbyBucket = "ACTIVE_10",
        exactAlarmAllowed = "TRUE",
        notificationPermissionGranted = "TRUE",
        fullScreenIntentAllowed = "TRUE",
        batteryOptimizationsIgnored = "TRUE",
        algorithmVersion = AlarmIncidentEvent.VALUE_NONE
    )
}
