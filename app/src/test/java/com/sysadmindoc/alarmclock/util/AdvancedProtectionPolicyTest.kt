package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.service.WebhookDeliveryOutcome
import com.sysadmindoc.alarmclock.service.WebhookEvent
import com.sysadmindoc.alarmclock.service.WebhookService
import com.sysadmindoc.alarmclock.ui.ringtone.RingtoneFolderStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AdvancedProtectionPolicyTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AdvancedProtectionPolicy.testOverride = null
    }

    @After
    fun tearDown() {
        AdvancedProtectionPolicy.testOverride = null
    }

    @Test
    fun `disabled by default on pre-Android 17 devices`() {
        assertFalse(AdvancedProtectionPolicy.isEnabled(context))
        assertTrue(AdvancedProtectionPolicy.allowsWebhookEgress(context))
        assertTrue(AdvancedProtectionPolicy.allowsExternalRingtoneImport(context))
    }

    @Test
    fun `blocks webhook delivery and test calls when Advanced Protection is active`() = runTest {
        AdvancedProtectionPolicy.testOverride = true
        val recordedStatuses = mutableListOf<String>()
        val prefs = mockk<PreferencesManager>(relaxed = true).apply {
            coEvery { getCurrentSettings() } returns AppSettings(
                webhookEnabled = true,
                webhookUrl = "https://example.com/hook"
            )
            coEvery { update(any()) } coAnswers {
                val transform = firstArg<(AppSettings) -> AppSettings>()
                val updated = transform(AppSettings())
                recordedStatuses += updated.webhookLastDeliveryStatus
            }
        }
        val service = WebhookService(context, prefs)

        val outcome = service.deliverOnce(
            event = WebhookEvent.AlarmFired,
            alarmId = 1L,
            label = "Wake",
            displayTime = "07:00",
            includeLabel = true,
            scheduledForMillis = 1_700_000_000_000L,
            fireId = "fire-1",
            eventId = "evt-1",
            occurredAtMillis = 1_700_000_000_000L
        )
        assertEquals(WebhookDeliveryOutcome.Skipped, outcome)
        assertFalse(service.test("https://example.com/hook"))
        assertTrue(recordedStatuses.any { it.contains("Advanced Protection") })
    }

    @Test
    fun `blocks external ringtone folder import when Advanced Protection is active`() {
        val folderUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AAlarms")
        AdvancedProtectionPolicy.testOverride = true
        assertFalse(RingtoneFolderStore.addFolder(context, folderUri))
        assertFalse(folderUri.toString() in RingtoneFolderStore.folderUris(context))

        AdvancedProtectionPolicy.testOverride = false
        assertTrue(RingtoneFolderStore.addFolder(context, folderUri))
        assertTrue(folderUri.toString() in RingtoneFolderStore.folderUris(context))
    }

    @Test
    fun `blocks per-alarm dismiss webhook action when Advanced Protection is active`() = runTest {
        AdvancedProtectionPolicy.testOverride = true
        val prefs = mockk<PreferencesManager>(relaxed = true)
        val executor = com.sysadmindoc.alarmclock.service.DismissActionExecutor(
            context = context,
            preferencesManager = prefs,
            client = okhttp3.OkHttpClient(),
            hueBridgeClient = mockk(relaxed = true),
            hueTrustStore = mockk(relaxed = true),
            moshi = com.squareup.moshi.Moshi.Builder().build()
        )
        val alarm = com.sysadmindoc.alarmclock.data.model.Alarm(
            id = 5L,
            label = "Private",
            dismissActionType = "WEBHOOK",
            dismissActionPayload = "https://example.com/dismiss"
        )
        val result = executor.execute(alarm)
        assertEquals(com.sysadmindoc.alarmclock.service.DismissActionResult.Skipped, result)
    }
}
