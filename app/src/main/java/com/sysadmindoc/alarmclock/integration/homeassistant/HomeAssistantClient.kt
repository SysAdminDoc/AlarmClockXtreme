package com.sysadmindoc.alarmclock.integration.homeassistant

import android.content.Context
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonReader
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.service.WebhookEvent
import com.sysadmindoc.alarmclock.util.AdvancedProtectionPolicy
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** Parsed Home Assistant REST service target (`POST /api/services/<domain>/<service>`). */
data class HomeAssistantServiceTarget(
    val domain: String,
    val service: String,
    val entityId: String? = null
)

enum class HomeAssistantDeliveryOutcome {
    Delivered,
    Failed,
    Skipped
}

sealed interface HomeAssistantTestResult {
    data object Success : HomeAssistantTestResult
    data object MissingUrl : HomeAssistantTestResult
    data object PlainHttpBlocked : HomeAssistantTestResult
    data object InvalidUrl : HomeAssistantTestResult
    data object MissingToken : HomeAssistantTestResult
    data object LocalNetworkPermissionRequired : HomeAssistantTestResult
    data object AdvancedProtectionBlocked : HomeAssistantTestResult
    data object Unauthorized : HomeAssistantTestResult
    data class HttpError(val code: Int) : HomeAssistantTestResult
    data object NetworkError : HomeAssistantTestResult

    /** The request went out, then nothing came back. Home Assistant answers only once the action is done. */
    data object NoAnswer : HomeAssistantTestResult

    /** [typed] isn't a service call at all. */
    data class NotAService(val typed: String) : HomeAssistantTestResult

    /** Connected, but Home Assistant has no such service or entity. */
    data class Missing(val names: List<String>) : HomeAssistantTestResult
}

/** What came of the last call an alarm made, kept as one line in settings. */
data class HomeAssistantLastCall(
    val atMillis: Long,
    val event: WebhookEvent,
    val result: HomeAssistantTestResult
) {
    fun encode(): String {
        val (key, detail) = when (result) {
            is HomeAssistantTestResult.HttpError -> "http" to result.code.toString()
            is HomeAssistantTestResult.NotAService -> "not_a_service" to result.typed
            else -> (PLAIN.entries.firstOrNull { it.value == result }?.key ?: "network") to ""
        }
        return "$atMillis ${event.wireName} $key $detail".trim()
    }

    companion object {
        private val PLAIN = mapOf(
            "ok" to HomeAssistantTestResult.Success,
            "missing_url" to HomeAssistantTestResult.MissingUrl,
            "plain_http" to HomeAssistantTestResult.PlainHttpBlocked,
            "invalid_url" to HomeAssistantTestResult.InvalidUrl,
            "missing_token" to HomeAssistantTestResult.MissingToken,
            "local_network" to HomeAssistantTestResult.LocalNetworkPermissionRequired,
            "advanced_protection" to HomeAssistantTestResult.AdvancedProtectionBlocked,
            "unauthorized" to HomeAssistantTestResult.Unauthorized,
            "network" to HomeAssistantTestResult.NetworkError,
            "no_answer" to HomeAssistantTestResult.NoAnswer
        )

        fun decode(saved: String): HomeAssistantLastCall? {
            val parts = saved.split(' ', limit = 4)
            val at = parts[0].toLongOrNull() ?: return null
            val event = WebhookEvent.fromWireName(parts.getOrNull(1)) ?: return null
            val detail = parts.getOrElse(3) { "" }
            val result = when (val key = parts.getOrNull(2)) {
                "http" -> HomeAssistantTestResult.HttpError(detail.toIntOrNull() ?: return null)
                "not_a_service" -> HomeAssistantTestResult.NotAService(detail)
                else -> PLAIN[key] ?: return null
            }
            return HomeAssistantLastCall(at, event, result)
        }
    }
}

/**
 * Local-first Home Assistant REST API action target.
 *
 * Calls user-configured Home Assistant scripts/scenes/services directly over
 * HTTPS with a Keystore-encrypted long-lived access token (no cloud relay or
 * Play dependency). Respects ACX's HTTPS-only cleartext policy, Android 17
 * `ACCESS_LOCAL_NETWORK` permission, and Advanced Protection Mode.
 */
@Singleton
class HomeAssistantClient internal constructor(
    private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val client: OkHttpClient
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        preferencesManager: PreferencesManager
    ) : this(
        context = context,
        preferencesManager = preferencesManager,
        client = defaultClient()
    )

    private val haScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Which call is the newest: a retry of "ring" must not land after "dismiss" already went out. */
    private val newestCall = AtomicLong()

    /**
     * Fire-and-forget dispatch on an application-lived scope so AlarmService
     * can stopSelf() immediately without cancelling the LAN HTTP request.
     */
    fun fireAsync(
        event: WebhookEvent,
        alarmId: Long,
        label: String,
        displayTime: String
    ) {
        haScope.launch {
            val settings = preferencesManager.getCurrentSettings()
            deliverOnce(
                event = event,
                alarmId = alarmId,
                label = label,
                displayTime = displayTime,
                includeLabel = settings.webhookIncludeLabel
            )
        }
    }

    suspend fun deliverOnce(
        event: WebhookEvent,
        alarmId: Long,
        label: String,
        displayTime: String,
        includeLabel: Boolean
    ): HomeAssistantDeliveryOutcome {
        val settings = preferencesManager.getCurrentSettings()
        if (!settings.homeAssistantEnabled) return HomeAssistantDeliveryOutcome.Skipped
        val rawService = when (event) {
            WebhookEvent.AlarmFired -> settings.homeAssistantRingService
            WebhookEvent.AlarmSnoozed -> settings.homeAssistantSnoozeService
            WebhookEvent.AlarmDismissed -> settings.homeAssistantDismissService
            else -> ""
        }
        if (rawService.isBlank()) return HomeAssistantDeliveryOutcome.Skipped
        val callNumber = newestCall.incrementAndGet()
        val target = parseServiceCall(rawService)
        val blocked = whyBlocked(settings.homeAssistantBaseUrl, settings.homeAssistantAccessToken)
            ?: HomeAssistantTestResult.NotAService(rawService.trim()).takeIf { target == null }
        if (blocked != null || target == null) {
            record(event, blocked ?: return HomeAssistantDeliveryOutcome.Skipped)
            return HomeAssistantDeliveryOutcome.Skipped
        }
        val baseUrl = settings.homeAssistantBaseUrl.trim().trimEnd('/')
        val bodyJson = buildServicePayloadJson(
            target = target,
            event = event,
            alarmId = alarmId,
            label = label,
            displayTime = displayTime,
            includeLabel = includeLabel
        )
        val request = authorized(
            "$baseUrl/api/services/${target.domain}/${target.service}",
            settings.homeAssistantAccessToken
        ).post(bodyJson.toRequestBody(JSON)).build()

        var result = send(request, FIRST_CONNECT_SECONDS)
        for ((pauseMillis, connectSeconds) in RETRIES) {
            if (result != HomeAssistantTestResult.NetworkError) break
            delay(pauseMillis)
            if (newestCall.get() != callNumber) return HomeAssistantDeliveryOutcome.Failed
            result = send(request, connectSeconds)
        }
        if (newestCall.get() == callNumber) record(event, result)
        return when (result) {
            HomeAssistantTestResult.Success, HomeAssistantTestResult.NoAnswer -> HomeAssistantDeliveryOutcome.Delivered
            else -> HomeAssistantDeliveryOutcome.Failed
        }
    }

    /**
     * Verifies connectivity and the token via `GET /api/`, then that Home
     * Assistant has each service and entity named in [services].
     */
    suspend fun testConnection(
        rawBaseUrl: String,
        rawToken: String,
        services: List<String> = emptyList()
    ): HomeAssistantTestResult {
        whyBlocked(rawBaseUrl, rawToken)?.let { return it }
        val baseUrl = rawBaseUrl.trim().trimEnd('/')
        suspend fun get(path: String, onBody: (BufferedSource) -> Unit = {}): HomeAssistantTestResult =
            when (val answer = send(authorized(baseUrl + path, rawToken).build(), onBody = onBody)) {
                HomeAssistantTestResult.NoAnswer -> HomeAssistantTestResult.NetworkError
                else -> answer
            }

        var result = get("/api/")
        val named = services.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (result != HomeAssistantTestResult.Success || named.isEmpty()) return result

        val targets = named.map { parseServiceCall(it) ?: return HomeAssistantTestResult.NotAService(it) }
        var known = emptySet<String>()
        result = get("/api/services") { known = readServiceNames(it) }
        if (result != HomeAssistantTestResult.Success) return result
        val missing = targets.map { "${it.domain}.${it.service}" }.filterTo(linkedSetOf()) { it !in known }
        targets.flatMap { it.entityId?.split(',').orEmpty() }.distinct().forEach { entity ->
            when (val seen = get("/api/states/$entity")) {
                HomeAssistantTestResult.Success -> Unit
                HomeAssistantTestResult.HttpError(404) -> missing += entity
                else -> return seen
            }
        }
        return if (missing.isEmpty()) result else HomeAssistantTestResult.Missing(missing.toList())
    }

    /** Why nothing may be sent at all, or null when it may. */
    private fun whyBlocked(rawBaseUrl: String, rawToken: String): HomeAssistantTestResult? {
        val url = rawBaseUrl.trim()
        return when {
            url.isBlank() -> HomeAssistantTestResult.MissingUrl
            url.startsWith("http://", ignoreCase = true) -> HomeAssistantTestResult.PlainHttpBlocked
            normalizeBaseUrl(url) == null -> HomeAssistantTestResult.InvalidUrl
            // A header can't carry anything else, and no real token has it.
            rawToken.trim().let { it.isEmpty() || it.any { char -> char !in '!'..'~' } } ->
                HomeAssistantTestResult.MissingToken
            !AdvancedProtectionPolicy.allowsWebhookEgress(context) ->
                HomeAssistantTestResult.AdvancedProtectionBlocked
            LocalNetworkPermission.requiresPermissionForUrl(url) && !LocalNetworkPermission.isGranted(context) ->
                HomeAssistantTestResult.LocalNetworkPermissionRequired
            else -> null
        }
    }

    private fun authorized(url: String, token: String) =
        Request.Builder().url(url).header("Authorization", "Bearer ${token.trim()}")

    /**
     * NetworkError means Home Assistant never got the request, so sending it
     * again is safe. It answers a service call only when the action is done
     * and keeps going after we hang up, so a script with a pause in it runs
     * out our wait. That one is NoAnswer: sending it again would run it twice.
     */
    private suspend fun send(
        request: Request,
        connectSeconds: Long = LAST_CONNECT_SECONDS,
        onBody: (BufferedSource) -> Unit = {}
    ): HomeAssistantTestResult = withContext(Dispatchers.IO) {
        var sent = false
        val caller = client.newBuilder()
            .connectTimeout(connectSeconds, TimeUnit.SECONDS)
            .eventListener(object : EventListener() {
                override fun requestHeadersStart(call: Call) {
                    sent = true
                }
            })
            .build()
        try {
            caller.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        onBody(response.body.source())
                        HomeAssistantTestResult.Success
                    }
                    response.code == 401 || response.code == 403 -> HomeAssistantTestResult.Unauthorized
                    else -> HomeAssistantTestResult.HttpError(response.code)
                }
            }
        } catch (_: IOException) {
            if (sent) HomeAssistantTestResult.NoAnswer else HomeAssistantTestResult.NetworkError
        } catch (_: JsonDataException) {
            // Something answered, but not Home Assistant.
            HomeAssistantTestResult.NetworkError
        }
    }

    private suspend fun record(event: WebhookEvent, result: HomeAssistantTestResult) {
        val line = HomeAssistantLastCall(System.currentTimeMillis(), event, result).encode()
        runCatching { preferencesManager.update { it.copy(homeAssistantLastCall = line) } }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val IDENTIFIER_RE = Regex("^[a-z0-9_]{1,64}$")
        private val SPACES = Regex("\\s+")

        // All three tries start within 10 seconds. The last waits as long to
        // connect as the only one used to.
        private const val FIRST_CONNECT_SECONDS = 2L
        private const val LAST_CONNECT_SECONDS = 5L
        private val RETRIES = listOf(1_000L to FIRST_CONNECT_SECONDS, 4_000L to LAST_CONNECT_SECONDS)

        private val payloadAdapter = Moshi.Builder()
            .build()
            .adapter<Map<String, Any?>>(
                Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            )

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            // Never follow redirects so the Bearer token is never forwarded to another host.
            .followRedirects(false)
            .build()

        fun isAllowedBaseUrl(url: String): Boolean = normalizeBaseUrl(url) != null

        fun normalizeBaseUrl(url: String): String? {
            val trimmed = url.trim().trimEnd('/')
            if (trimmed.isBlank()) return null
            val parsed = trimmed.toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps) return null
            return trimmed
        }

        /**
         * Parses `domain.service` (e.g. `script.morning_wake`), with the entity it
         * acts on after a space (`light.turn_on light.bedroom`, several with commas
         * between them), or `scene.<name>` (normalized to `scene/turn_on` with
         * `entity_id`). Rejects any path characters or malformed input.
         */
        fun parseServiceCall(raw: String): HomeAssistantServiceTarget? {
            val typed = raw.trim().lowercase(Locale.US).split(SPACES, limit = 2)
            val (domain, target) = parseName(typed[0]) ?: return null
            if (typed.size == 2) {
                val entities = typed[1].split(',').map { it.trim() }
                if (entities.any { parseName(it) == null }) return null
                return HomeAssistantServiceTarget(domain, target, entities.joinToString(","))
            }
            return if (domain == "scene" && target != "turn_on") {
                HomeAssistantServiceTarget(
                    domain = "scene",
                    service = "turn_on",
                    entityId = "scene.$target"
                )
            } else {
                HomeAssistantServiceTarget(domain = domain, service = target)
            }
        }

        private fun parseName(name: String): Pair<String, String>? {
            val parts = name.split('.')
            if (parts.size != 2 || !parts.all(IDENTIFIER_RE::matches)) return null
            return parts[0] to parts[1]
        }

        /** The `domain.service` names in `GET /api/services`, read as it streams since the list is long. */
        internal fun readServiceNames(body: BufferedSource): Set<String> {
            val names = mutableSetOf<String>()
            val reader = JsonReader.of(body)
            reader.beginArray()
            while (reader.hasNext()) {
                var domain = ""
                val services = mutableListOf<String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "domain" -> domain = reader.nextString()
                        "services" -> {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                services += reader.nextName()
                                reader.skipValue()
                            }
                            reader.endObject()
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                services.mapTo(names) { "$domain.$it" }
            }
            reader.endArray()
            return names
        }

        internal fun buildServicePayloadJson(
            target: HomeAssistantServiceTarget,
            event: WebhookEvent,
            alarmId: Long,
            label: String,
            displayTime: String,
            includeLabel: Boolean
        ): String {
            val payload = linkedMapOf<String, Any?>()
            if (target.entityId != null) {
                payload["entity_id"] = target.entityId
            } else if (target.domain == "script" && target.service != "turn_on") {
                payload["event"] = event.wireName
                payload["alarm_id"] = alarmId
                payload["display_time"] = displayTime
                if (includeLabel && label.isNotBlank()) {
                    payload["label"] = label
                }
            }
            return payloadAdapter.toJson(payload)
        }
    }
}
