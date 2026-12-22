package com.sysadmindoc.alarmclock.integration.homeassistant

import android.content.Context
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit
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
        val baseUrl = normalizeBaseUrl(settings.homeAssistantBaseUrl) ?: return HomeAssistantDeliveryOutcome.Skipped
        val token = settings.homeAssistantAccessToken.trim()
        if (token.isBlank()) return HomeAssistantDeliveryOutcome.Skipped
        if (!AdvancedProtectionPolicy.allowsWebhookEgress(context)) return HomeAssistantDeliveryOutcome.Skipped
        if (LocalNetworkPermission.requiresPermissionForUrl(baseUrl) &&
            !LocalNetworkPermission.isGranted(context)
        ) {
            return HomeAssistantDeliveryOutcome.Skipped
        }
        val rawService = when (event) {
            WebhookEvent.AlarmFired -> settings.homeAssistantRingService
            WebhookEvent.AlarmSnoozed -> settings.homeAssistantSnoozeService
            WebhookEvent.AlarmDismissed -> settings.homeAssistantDismissService
            else -> ""
        }
        val target = parseServiceCall(rawService) ?: return HomeAssistantDeliveryOutcome.Skipped
        val endpoint = "$baseUrl/api/services/${target.domain}/${target.service}"
        val bodyJson = buildServicePayloadJson(
            target = target,
            event = event,
            alarmId = alarmId,
            label = label,
            displayTime = displayTime,
            includeLabel = includeLabel
        )
        return try {
            val request = Request.Builder()
                .url(endpoint)
                .post(bodyJson.toRequestBody(JSON))
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .build()
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> HomeAssistantDeliveryOutcome.Delivered
                        response.isRedirect -> HomeAssistantDeliveryOutcome.Skipped
                        else -> HomeAssistantDeliveryOutcome.Failed
                    }
                }
            }
        } catch (_: Exception) {
            HomeAssistantDeliveryOutcome.Failed
        }
    }

    /** Verifies connectivity and bearer token validity via `GET /api/`. */
    suspend fun testConnection(
        rawBaseUrl: String,
        rawToken: String
    ): HomeAssistantTestResult {
        val trimmedUrl = rawBaseUrl.trim()
        if (trimmedUrl.isBlank()) return HomeAssistantTestResult.MissingUrl
        if (trimmedUrl.startsWith("http://", ignoreCase = true)) {
            return HomeAssistantTestResult.PlainHttpBlocked
        }
        val baseUrl = normalizeBaseUrl(trimmedUrl) ?: return HomeAssistantTestResult.InvalidUrl
        val token = rawToken.trim()
        if (token.isBlank()) return HomeAssistantTestResult.MissingToken
        if (!AdvancedProtectionPolicy.allowsWebhookEgress(context)) {
            return HomeAssistantTestResult.AdvancedProtectionBlocked
        }
        if (LocalNetworkPermission.requiresPermissionForUrl(baseUrl) &&
            !LocalNetworkPermission.isGranted(context)
        ) {
            return HomeAssistantTestResult.LocalNetworkPermissionRequired
        }
        return try {
            val request = Request.Builder()
                .url("$baseUrl/api/")
                .get()
                .header("Authorization", "Bearer $token")
                .build()
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> HomeAssistantTestResult.Success
                        response.code == 401 || response.code == 403 -> HomeAssistantTestResult.Unauthorized
                        else -> HomeAssistantTestResult.HttpError(response.code)
                    }
                }
            }
        } catch (_: Exception) {
            HomeAssistantTestResult.NetworkError
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val IDENTIFIER_RE = Regex("^[a-z0-9_]{1,64}$")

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
         * Parses `domain.service` (e.g. `script.morning_wake`, `automation.trigger`)
         * or `scene.<name>` (normalized to `scene/turn_on` with `entity_id`).
         * Rejects any path characters or malformed input.
         */
        fun parseServiceCall(raw: String): HomeAssistantServiceTarget? {
            val trimmed = raw.trim().lowercase(Locale.US)
            if (trimmed.isBlank()) return null
            val parts = trimmed.split('.')
            if (parts.size != 2) return null
            val domain = parts[0]
            val target = parts[1]
            if (!IDENTIFIER_RE.matches(domain) || !IDENTIFIER_RE.matches(target)) return null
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
