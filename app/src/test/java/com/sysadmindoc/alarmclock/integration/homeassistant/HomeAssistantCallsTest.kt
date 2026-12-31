package com.sysadmindoc.alarmclock.integration.homeassistant

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.service.WebhookEvent
import com.sysadmindoc.alarmclock.ui.settings.homeAssistantLastCallText
import com.sysadmindoc.alarmclock.util.AdvancedProtectionPolicy
import com.sysadmindoc.alarmclock.worker.FakeDirigeraHub
import io.mockk.coEvery
import io.mockk.mockk
import java.net.ConnectException
import java.net.InetAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A call that failed left no trace, and one that needed an entity had nowhere to put it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HomeAssistantCallsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val requests = mutableListOf<Pair<Request, String>>()
    private var answer: (Request) -> Pair<Int, String> = { 200 to "[]" }
    private var saved = AppSettings(
        homeAssistantEnabled = true,
        homeAssistantBaseUrl = "https://ha.example.net:8123/",
        homeAssistantAccessToken = "llat-123",
        homeAssistantRingService = "light.turn_on light.bedroom",
        homeAssistantDismissService = "script.wake_up"
    )
    private val preferences = mockk<PreferencesManager>(relaxed = true).apply {
        coEvery { getCurrentSettings() } answers { saved }
        coEvery { update(any()) } coAnswers {
            saved = firstArg<(AppSettings) -> AppSettings>()(saved)
        }
    }
    private val homeAssistant = HomeAssistantClient(context, preferences, server())

    @Before
    fun setUp() {
        AdvancedProtectionPolicy.testOverride = false
    }

    @After
    fun tearDown() {
        AdvancedProtectionPolicy.testOverride = null
    }

    @Test
    fun `a service named with an entity is called on it`() = runTest {
        assertEquals(HomeAssistantDeliveryOutcome.Delivered, call(WebhookEvent.AlarmFired))

        val (request, body) = requests.single()
        assertEquals("https://ha.example.net:8123/api/services/light/turn_on", request.url.toString())
        assertEquals("""{"entity_id":"light.bedroom"}""", body)
        assertEquals(HomeAssistantTestResult.Success, lastCall()?.result)
        assertEquals(WebhookEvent.AlarmFired, lastCall()?.event)
    }

    @Test
    fun `entities are read after the service`() {
        assertEquals(
            HomeAssistantServiceTarget("light", "turn_on", "light.bedroom,light.hall"),
            HomeAssistantClient.parseServiceCall(" Light.turn_on   light.bedroom, light.hall ")
        )
        assertEquals(
            HomeAssistantServiceTarget("scene", "turn_on", "scene.sunrise"),
            HomeAssistantClient.parseServiceCall("scene.turn_on scene.sunrise")
        )
        listOf("light.turn_on bedroom", "light.turn_on light.a light.b", "light.turn_on ../x", "light.turn_on light.a,")
            .forEach { assertNull(it, HomeAssistantClient.parseServiceCall(it)) }
    }

    @Test
    fun `a call that can't connect is tried twice more within ten seconds`() = runTest {
        answer = { throw ConnectException("no route") }

        assertEquals(HomeAssistantDeliveryOutcome.Failed, call(WebhookEvent.AlarmFired))

        assertEquals(3, requests.size)
        assertTrue("the last try started after $currentTime ms", currentTime in 1..10_000)
        assertEquals(HomeAssistantTestResult.NetworkError, lastCall()?.result)
    }

    @Test
    fun `it stops trying once one gets through`() = runTest {
        answer = { if (requests.size == 1) throw ConnectException("Wi-Fi is waking up") else 200 to "[]" }

        assertEquals(HomeAssistantDeliveryOutcome.Delivered, call(WebhookEvent.AlarmFired))

        assertEquals(2, requests.size)
        assertEquals(HomeAssistantTestResult.Success, lastCall()?.result)
    }

    @Test
    fun `a refusal is kept and not repeated`() = runTest {
        answer = { 400 to """{"message":"400: Bad Request"}""" }

        assertEquals(HomeAssistantDeliveryOutcome.Failed, call(WebhookEvent.AlarmDismissed))

        assertEquals(1, requests.size)
        assertEquals(HomeAssistantTestResult.HttpError(400), lastCall()?.result)
        val shown = homeAssistantLastCallText(context, lastCall()!!)
        assertTrue(shown, shown.startsWith("On alarm dismiss, "))
        assertTrue(shown, "HTTP 400" in shown)
    }

    /** Home Assistant answers when the script ends, so a script with a pause in it outlasts our wait. */
    @Test
    fun `a script that takes its time isn't started again`() = runTest {
        FakeDirigeraHub(token = "llat-123", lamps = emptyList()).use { slow ->
            slow.answers = false
            val overTls = HomeAssistantClient(context, preferences, trusting(slow))

            val outcome = overTls.deliverOnce(WebhookEvent.AlarmDismissed, 7L, "Gym", "6:30", includeLabel = false)

            assertEquals(HomeAssistantDeliveryOutcome.Delivered, outcome)
            assertEquals(listOf("POST /api/services/script/wake_up"), slow.unanswered.toList())
            assertEquals(HomeAssistantTestResult.NoAnswer, lastCall()?.result)
        }
    }

    @Test
    fun `a late ring call doesn't undo the dismissal`() = runTest {
        answer = { if ("light" in it.url.toString()) throw ConnectException("no route") else 200 to "[]" }

        val ring = async { call(WebhookEvent.AlarmFired) }
        // It goes out on another thread, which the test's clock doesn't wait for.
        while (requests.isEmpty()) {
            runCurrent()
            Thread.sleep(5)
        }
        call(WebhookEvent.AlarmDismissed)
        ring.await()

        assertEquals(
            listOf("turn_on", "wake_up"),
            requests.map { it.first.url.pathSegments.last() }
        )
        assertEquals(WebhookEvent.AlarmDismissed, lastCall()?.event)
        assertEquals(HomeAssistantTestResult.Success, lastCall()?.result)
    }

    @Test
    fun `a call that can't be made says why`() = runTest {
        saved = saved.copy(homeAssistantRingService = "turn on the lights")
        call(WebhookEvent.AlarmFired)
        assertEquals(HomeAssistantTestResult.NotAService("turn on the lights"), lastCall()?.result)

        saved = saved.copy(homeAssistantAccessToken = "token with a “quote”")
        call(WebhookEvent.AlarmFired)
        assertEquals(HomeAssistantTestResult.MissingToken, lastCall()?.result)

        saved = saved.copy(homeAssistantAccessToken = "llat-123", homeAssistantRingService = "", homeAssistantLastCall = "")
        call(WebhookEvent.AlarmFired)
        assertNull("nothing was named for this one", lastCall())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `Test checks that every service and entity named is there`() = runTest {
        answer = {
            when (it.url.encodedPath) {
                "/api/" -> 200 to """{"message":"API running."}"""
                "/api/services" -> 200 to """[
                    {"domain":"light","services":{"turn_on":{"fields":{"brightness":{}}},"turn_off":{}}},
                    {"domain":"scene","services":{"turn_on":{}}},
                    {"domain":"script","services":{"wake_up":{"name":"Wake up"}}}
                ]"""
                "/api/states/light.bedroom" -> 200 to """{"state":"off"}"""
                else -> 404 to """{"message":"Entity not found."}"""
            }
        }

        assertEquals(
            HomeAssistantTestResult.Success,
            test("light.turn_on light.bedroom", "", "script.wake_up")
        )
        assertEquals(
            HomeAssistantTestResult.Missing(listOf("script.wake_upp", "light.bedrom", "scene.dawn")),
            test("light.turn_on light.bedrom", "scene.dawn", "script.wake_upp")
        )
        assertEquals(HomeAssistantTestResult.NotAService("lights on"), test("lights on"))
    }

    @Test
    fun `something that isn't Home Assistant doesn't pass`() = runTest {
        answer = { 200 to """{"router":"admin"}""" }
        assertEquals(HomeAssistantTestResult.NetworkError, test("script.wake_up"))
    }

    @Test
    fun `the last call survives being saved`() {
        listOf(
            HomeAssistantTestResult.Success,
            HomeAssistantTestResult.NoAnswer,
            HomeAssistantTestResult.LocalNetworkPermissionRequired,
            HomeAssistantTestResult.HttpError(500),
            HomeAssistantTestResult.NotAService("turn on the lights")
        ).forEach {
            val call = HomeAssistantLastCall(1_788_591_600_000L, WebhookEvent.AlarmSnoozed, it)
            assertEquals(call, HomeAssistantLastCall.decode(call.encode()))
        }
        listOf("", "x", "12", "12 alarm_fired", "12 alarm_fired nonsense", "12 alarm_fired http x")
            .forEach { assertNull(it, HomeAssistantLastCall.decode(it)) }
    }

    private suspend fun call(event: WebhookEvent) =
        homeAssistant.deliverOnce(event, 7L, "Gym", "6:30", includeLabel = false)

    private suspend fun test(vararg services: String) =
        homeAssistant.testConnection("https://ha.example.net:8123", "llat-123", services.toList())

    private fun lastCall() = HomeAssistantLastCall.decode(saved.homeAssistantLastCall)

    private fun server() = OkHttpClient.Builder().addInterceptor { chain ->
        val sent = chain.request()
        val body = Buffer().also { sent.body?.writeTo(it) }.readUtf8()
        synchronized(requests) { requests += sent to body }
        val (code, text) = answer(sent)
        Response.Builder()
            .request(sent)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("status")
            .body(text.toResponseBody())
            .build()
    }.build()

    /** Reaches [hub] over real TLS, whatever name it's asked for. */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun trusting(hub: FakeDirigeraHub): OkHttpClient {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
        return OkHttpClient.Builder()
            .socketFactory(hub.socketFactory)
            .sslSocketFactory(tls.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .dns { listOf(InetAddress.getLoopbackAddress()) }
            .readTimeout(400, TimeUnit.MILLISECONDS)
            .build()
    }
}
