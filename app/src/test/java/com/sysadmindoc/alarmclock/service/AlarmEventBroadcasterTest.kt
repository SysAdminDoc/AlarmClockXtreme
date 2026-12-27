package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Alarm events went out addressed to this app alone, so Tasker and MacroDroid never got one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmEventBroadcasterTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val preferences = mockk<PreferencesManager>(relaxed = true)
    private val broadcaster = AlarmEventBroadcaster(app, preferences)
    private val alarm = Alarm(id = 7L, hour = 6, minute = 30, label = "Gym")

    @Test
    fun `each app named in Settings hears about each event`() = runTest {
        name("$TASKER, $MACRODROID")

        listOf(WebhookEvent.AlarmFired, WebhookEvent.AlarmSnoozed, WebhookEvent.AlarmDismissed).forEach {
            broadcaster.fire(it, 7L, "Gym", "6:30 AM", "fire-7")
        }

        val expected = listOf("ALARM_FIRED", "ALARM_SNOOZED", "ALARM_DISMISSED").flatMap { event ->
            listOf(TASKER, MACRODROID).map { it to "com.sysadmindoc.alarmclock.action.$event" }
        }
        assertEquals(expected, sent().map { it.`package` to it.action })
        sent().forEach {
            assertEquals(7L, it.getLongExtra("alarmId", -1L))
            assertEquals("Gym", it.getStringExtra("label"))
            assertEquals("6:30 AM", it.getStringExtra("displayTime"))
            assertEquals("fire-7", it.getStringExtra("fireId"))
            assertTrue(it.getLongExtra("occurredAt", 0L) > 0L)
        }
    }

    @Test
    fun `missed and skipped alarms are announced too`() = runTest {
        name(TASKER)

        broadcaster.fire(WebhookEvent.AlarmMissed, 7L, "Gym", "6:30 AM", "fire-7")
        broadcaster.fire(WebhookEvent.AlarmSkipped, 7L, "Gym", "6:30 AM", null)

        assertEquals(
            listOf(
                "com.sysadmindoc.alarmclock.action.ALARM_MISSED",
                "com.sysadmindoc.alarmclock.action.ALARM_SKIPPED"
            ),
            sent().map { it.action }
        )
        assertFalse("a skip isn't part of any ring", sent().last().hasExtra("fireId"))
    }

    @Test
    fun `nothing leaves without an app to send it to`() = runTest {
        listOf("", "  ", "Tasker", "net.dinglisch.", "com.sysadmindoc.alarmclock.debug").forEach {
            name(it)
            broadcaster.fire(WebhookEvent.AlarmFired, 7L, "Gym", "6:30 AM", "fire-7")
        }

        assertEquals(emptyList<Intent>(), sent())
    }

    @Test
    fun `the first entry that can't be an app is pointed out`() {
        assertNull(AutomationApps.firstInvalid("$TASKER;\n$MACRODROID,"))
        assertEquals("Tasker", AutomationApps.firstInvalid("$MACRODROID, Tasker"))
        assertEquals(listOf(TASKER), AutomationApps.parse("$TASKER $TASKER"))
    }

    @Test
    fun `a dismiss broadcast goes to the app it names`() = runTest {
        name(MACRODROID)

        assertEquals(DismissActionResult.Success, dismissWith("$TASKER/com.example.WAKE"))

        val intent = sent().single()
        assertEquals(TASKER, intent.`package`)
        assertEquals("com.example.WAKE", intent.action)
        assertEquals("Gym", intent.getStringExtra("label"))
    }

    @Test
    fun `one with only an action goes to the apps in Settings`() = runTest {
        name("$TASKER, $MACRODROID")

        assertEquals(DismissActionResult.Success, dismissWith("com.example.WAKE"))

        assertEquals(listOf(TASKER, MACRODROID), sent().map { it.`package` })
        assertEquals(setOf("com.example.WAKE"), sent().map { it.action }.toSet())
    }

    @Test
    fun `one that reaches nobody is reported as failed`() = runTest {
        name("")

        assertEquals(DismissActionResult.Failure("BROADCAST_APP_MISSING"), dismissWith("com.example.WAKE"))
        assertEquals(emptyList<Intent>(), sent())
    }

    @Test
    fun `a target has to be another app and a real action`() {
        assertEquals(BroadcastTarget(TASKER, "com.example.WAKE"), BroadcastTarget.parse(" $TASKER / com.example.WAKE "))
        assertEquals(BroadcastTarget(null, "com.example.WAKE"), BroadcastTarget.parse("com.example.WAKE"))
        listOf(
            "com.sysadmindoc.alarmclock/com.example.WAKE",
            "Tasker/com.example.WAKE",
            "/com.example.WAKE",
            "$TASKER/",
            "$TASKER/com.sysadmindoc.alarmclock.START_ALARM",
            "$TASKER/a/b"
        ).forEach {
            assertNull(it, BroadcastTarget.parse(it))
            assertFalse(it, DismissActionExecutor.isAcceptablePayload("BROADCAST", it))
        }
    }

    private fun name(packages: String) {
        coEvery { preferences.getCurrentSettings() } returns AppSettings(alarmEventPackages = packages)
    }

    private suspend fun dismissWith(payload: String) = DismissActionExecutor(
        context = app,
        preferencesManager = preferences,
        client = mockk(relaxed = true),
        hueBridgeClient = mockk(relaxed = true),
        hueTrustStore = mockk(relaxed = true),
        moshi = Moshi.Builder().build()
    ).execute(alarm.copy(dismissActionType = "BROADCAST", dismissActionPayload = payload))

    private fun sent(): List<Intent> = shadowOf(app).broadcastIntents

    private companion object {
        const val TASKER = "net.dinglisch.android.taskerm"
        const val MACRODROID = "com.arlosoft.macrodroid"
    }
}
