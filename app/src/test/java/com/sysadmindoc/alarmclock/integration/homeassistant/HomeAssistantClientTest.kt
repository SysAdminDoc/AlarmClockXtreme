package com.sysadmindoc.alarmclock.integration.homeassistant

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.service.WebhookEvent
import com.sysadmindoc.alarmclock.util.AdvancedProtectionPolicy
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HomeAssistantClientTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AdvancedProtectionPolicy.testOverride = false
    }

    @After
    fun tearDown() {
        AdvancedProtectionPolicy.testOverride = null
    }

    @Test
    fun `base URL validation enforces HTTPS and rejects cleartext or malformed URLs`() {
        assertEquals("https://homeassistant.local:8123", HomeAssistantClient.normalizeBaseUrl("https://homeassistant.local:8123/"))
        assertTrue(HomeAssistantClient.isAllowedBaseUrl("https://192.168.1.50:8123"))
        assertFalse(HomeAssistantClient.isAllowedBaseUrl("http://homeassistant.local:8123"))
        assertFalse(HomeAssistantClient.isAllowedBaseUrl("javascript:alert(1)"))
        assertFalse(HomeAssistantClient.isAllowedBaseUrl("not-a-url"))
    }

    @Test
    fun `service call parser handles scripts, scenes, and rejects traversal`() {
        val script = requireNotNull(HomeAssistantClient.parseServiceCall("script.morning_wake"))
        assertEquals("script", script.domain)
        assertEquals("morning_wake", script.service)
        assertNull(script.entityId)

        val scene = requireNotNull(HomeAssistantClient.parseServiceCall("Scene.Sunrise_Room"))
        assertEquals("scene", scene.domain)
        assertEquals("turn_on", scene.service)
        assertEquals("scene.sunrise_room", scene.entityId)

        assertNull(HomeAssistantClient.parseServiceCall("../script.wake"))
        assertNull(HomeAssistantClient.parseServiceCall("script/morning_wake"))
        assertNull(HomeAssistantClient.parseServiceCall("only_one_part"))
        assertNull(HomeAssistantClient.parseServiceCall("a.b.c"))

        // Turkish locale upper-I lowercasing must stay ASCII.
        val prevLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("tr", "TR"))
            val trScript = requireNotNull(HomeAssistantClient.parseServiceCall("SCRIPT.MORNING_WAKE"))
            assertEquals("script", trScript.domain)
            assertEquals("morning_wake", trScript.service)
        } finally {
            java.util.Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun `testConnection sends Bearer auth to GET api and classifies responses`() = runTest {
        val seenRequests = mutableListOf<Request>()
        var nextCode = 200
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenRequests += req
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(nextCode)
                    .message("status")
                    .body("""{"message":"API running."}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val prefs = mockk<PreferencesManager>(relaxed = true)
        val ha = HomeAssistantClient(context, prefs, client)

        assertEquals(HomeAssistantTestResult.PlainHttpBlocked, ha.testConnection("http://ha.local:8123", "tok"))
        assertEquals(HomeAssistantTestResult.MissingToken, ha.testConnection("https://ha.local:8123", ""))

        assertEquals(HomeAssistantTestResult.Success, ha.testConnection("https://ha.local:8123/", "secret-token"))
        val req = seenRequests.single()
        assertEquals("GET", req.method)
        assertEquals("https://ha.local:8123/api/", req.url.toString())
        assertEquals("Bearer secret-token", req.header("Authorization"))

        nextCode = 401
        assertEquals(HomeAssistantTestResult.Unauthorized, ha.testConnection("https://ha.local:8123", "bad-token"))

        AdvancedProtectionPolicy.testOverride = true
        assertEquals(
            HomeAssistantTestResult.AdvancedProtectionBlocked,
            ha.testConnection("https://ha.local:8123", "secret-token")
        )
    }

    @Test
    fun `deliverOnce dispatches script and scene targets with Bearer token and label privacy`() = runTest {
        val captured = mutableListOf<Pair<Request, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                captured += req to buf.readUtf8()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("[]".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val prefs = mockk<PreferencesManager>(relaxed = true).apply {
            coEvery { getCurrentSettings() } returns AppSettings(
                homeAssistantEnabled = true,
                homeAssistantBaseUrl = "https://ha.local:8123",
                homeAssistantAccessToken = "llat-123",
                homeAssistantRingService = "script.morning_wake",
                homeAssistantSnoozeService = "",
                homeAssistantDismissService = "scene.daylight"
            )
        }
        val ha = HomeAssistantClient(context, prefs, client)

        // Ring -> script with variables, respecting includeLabel = false
        val ringResult = ha.deliverOnce(
            event = WebhookEvent.AlarmFired,
            alarmId = 7L,
            label = "Secret Medication",
            displayTime = "06:30",
            includeLabel = false
        )
        assertEquals(HomeAssistantDeliveryOutcome.Delivered, ringResult)
        val (ringReq, ringBody) = captured.removeAt(0)
        assertEquals("https://ha.local:8123/api/services/script/morning_wake", ringReq.url.toString())
        assertEquals("Bearer llat-123", ringReq.header("Authorization"))
        assertTrue(ringBody.contains("alarm_fired"))
        assertFalse(ringBody.contains("Secret Medication"))

        // Snooze -> unconfigured service -> skipped with no network call
        assertEquals(
            HomeAssistantDeliveryOutcome.Skipped,
            ha.deliverOnce(WebhookEvent.AlarmSnoozed, 7L, "Wake", "06:30", includeLabel = true)
        )
        assertTrue(captured.isEmpty())

        // Dismiss -> scene normalized to scene/turn_on with entity_id only
        assertEquals(
            HomeAssistantDeliveryOutcome.Delivered,
            ha.deliverOnce(WebhookEvent.AlarmDismissed, 7L, "Wake", "06:30", includeLabel = true)
        )
        val (dismissReq, dismissBody) = captured.single()
        assertEquals("https://ha.local:8123/api/services/scene/turn_on", dismissReq.url.toString())
        assertNotNull(dismissBody)
        assertTrue(dismissBody.contains("\"entity_id\":\"scene.daylight\""))
    }
}
