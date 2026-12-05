package com.sysadmindoc.alarmclock.worker

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraClient
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraCommand
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraCommandResult
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraLight
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraLightsResult
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraSession
import com.sysadmindoc.alarmclock.integration.dirigera.DirigeraTrustStore
import com.sysadmindoc.alarmclock.integration.hue.HueBridgeClient
import com.sysadmindoc.alarmclock.integration.hue.HuePinResult
import com.sysadmindoc.alarmclock.integration.hue.HueTrustStore
import com.sysadmindoc.alarmclock.integration.hue.HueV2ProbeResult
import com.sysadmindoc.alarmclock.util.LocalNetworkPermission
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Why a hub's lamps can't take part in a sunrise right now, with the line the app shows for it. */
enum class SunriseProblem(@StringRes val message: Int) {
    NO_LAMPS_SELECTED(R.string.sunrise_problem_no_lamps),
    LOCAL_NETWORK_DENIED(R.string.sunrise_problem_local_network),
    HUE_ADDRESS_INVALID(R.string.sunrise_problem_hue_address),
    HUE_UNREACHABLE(R.string.sunrise_problem_hue_unreachable),
    HUE_KEY_REJECTED(R.string.sunrise_problem_hue_key),
    HUE_CERTIFICATE_CHANGED(R.string.sunrise_problem_hue_certificate),
    DIRIGERA_ADDRESS_INVALID(R.string.sunrise_problem_dirigera_address),
    DIRIGERA_UNREACHABLE(R.string.sunrise_problem_dirigera_unreachable),
    DIRIGERA_TOKEN_REJECTED(R.string.sunrise_problem_dirigera_token),
    DIRIGERA_CERTIFICATE_CHANGED(R.string.sunrise_problem_dirigera_certificate),
    DIRIGERA_LAMPS_MISSING(R.string.sunrise_problem_dirigera_lamps_missing),

    /** The hub answered, then none of its lamps took the fade. */
    LAMPS_NOT_RESPONDING(R.string.sunrise_problem_lamps_not_responding)
}

/** The picked lamps of one hub, ready to follow the sunrise curve. */
interface SunriseTarget {
    val hub: SunriseLightHub

    /**
     * Shows [brightness] (the Hue 1-254 curve) on every lamp. A lamp that is
     * not on yet is set and switched on without a fade; lamps already on fade
     * over [transitionMillis]. True when at least one lamp took it.
     */
    fun show(brightness: Int, transitionMillis: Long): Boolean

    /**
     * Puts every lamp back the way the hub said it was before the first
     * [show]: off again, or on at its old brightness and white.
     */
    fun restore()
}

/** The hubs that answered, and what kept the others out. */
class SunriseConnection(
    val targets: List<SunriseTarget>,
    val problems: List<SunriseProblem>
)

/**
 * Where a hub's sunrise ends: its top brightness as a 1-100 level and the
 * white it cools to, set in Settings next to that hub's lamps.
 */
data class SunriseLook(
    val maxLevel: Int = DirigeraSunrisePlan.MAX_LEVEL,
    val endKelvin: Int = DirigeraSunrisePlan.NEUTRAL_KELVIN
) {
    companion object {
        fun hue(settings: AppSettings) =
            SunriseLook(settings.hueSunriseMaxLevel, settings.hueSunriseEndKelvin)

        fun dirigera(settings: AppSettings) =
            SunriseLook(settings.dirigeraSunriseMaxLevel, settings.dirigeraSunriseEndKelvin)
    }
}

/** How a "Test sunrise" run went. */
sealed interface SunriseTestResult {
    /** At least one lamp faded up and was put back. */
    data object Finished : SunriseTestResult

    /** No lamp took part, for the reasons in [problems]. */
    data class Failed(val problems: List<SunriseProblem>) : SunriseTestResult
}

enum class SunriseRampOutcome {
    FINISHED,

    /** Stopped at the hand-over point; the next segment carries on. */
    HANDED_OVER,

    /** Every hub missed [SunriseLightController.MAX_MISSED_STEPS] steps in a row. */
    LOST_EVERY_LAMP
}

/**
 * Drives the lamps picked on the Hue bridge and the DIRIGERA hub along the
 * sunrise curve. Every lamp is handled on its own: one that is unplugged or
 * turns a command down never stops the others, and a refused color only
 * drops the color for that lamp, never the brightening (#63).
 */
@Singleton
class SunriseLightController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val hueBridgeClient: HueBridgeClient,
    private val hueTrustStore: HueTrustStore,
    private val dirigeraClient: DirigeraClient,
    private val dirigeraTrustStore: DirigeraTrustStore,
    private val clock: SunriseClock
) {
    /**
     * Opens every configured hub, or only [only]. Each is checked on its own,
     * so one that is offline doesn't stop the other.
     */
    suspend fun connect(settings: AppSettings, only: SunriseLightHub? = null): SunriseConnection {
        val hubs = SunriseLightHub.configured(settings).filter { only == null || it == only }
        if (hubs.isEmpty()) return SunriseConnection(emptyList(), listOf(SunriseProblem.NO_LAMPS_SELECTED))
        val problems = mutableListOf<SunriseProblem>()
        val targets = buildList {
            if (SunriseLightHub.HUE in hubs) {
                hueTarget(settings, SunriseLook.hue(settings), problems)?.let { add(it) }
            }
            if (SunriseLightHub.DIRIGERA in hubs) {
                dirigeraTarget(settings, SunriseLook.dirigera(settings), problems)?.let { add(it) }
            }
        }
        problems.forEach { Log.w(TAG, "Sunrise lights: $it") }
        return SunriseConnection(targets, problems)
    }

    /**
     * Moves [targets] along the curve from [rampStart] to [rampEnd] on the
     * wall clock, so a run that starts late picks up where the ramp actually
     * is. Stops at [handOverAt] when one is given, and drops a hub whose
     * lamps all miss [MAX_MISSED_STEPS] steps in a row. [onStep] runs after
     * every step that reached at least one lamp.
     */
    suspend fun runRamp(
        targets: List<SunriseTarget>,
        rampStart: Long,
        rampEnd: Long,
        handOverAt: Long?,
        onStep: () -> Unit = {}
    ): SunriseRampOutcome {
        val transitionMillis = DirigeraSunrisePlan.transitionMillis(rampStart, rampEnd)
        val missed = targets.associateWith { 0 }.toMutableMap()

        fun step() {
            val brightness = HueSunriseRampPlan.brightnessAt(rampStart, rampEnd, clock.now())
            var reached = false
            val iterator = missed.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                when {
                    entry.key.show(brightness, transitionMillis) -> {
                        entry.setValue(0)
                        reached = true
                    }
                    entry.value + 1 >= MAX_MISSED_STEPS -> {
                        Log.w(TAG, "${entry.key.hub} lamps stopped answering, leaving them out")
                        iterator.remove()
                    }
                    else -> entry.setValue(entry.value + 1)
                }
            }
            if (reached) onStep()
        }

        step()
        while (missed.isNotEmpty()) {
            val now = clock.now()
            if (HueSunriseRampPlan.isComplete(rampEnd, now)) return SunriseRampOutcome.FINISHED
            if (handOverAt != null && now >= handOverAt) return SunriseRampOutcome.HANDED_OVER
            val nextAt = HueSunriseRampPlan.nextStepAt(rampStart, rampEnd, now)
                ?: return SunriseRampOutcome.FINISHED
            // Never sleep past the hand-over point: with a long pre-wake a
            // single step is minutes long, and waking only at step boundaries
            // would push the run past WorkManager's limit.
            val wakeAt = if (handOverAt != null) minOf(nextAt, handOverAt) else nextAt
            clock.sleep((wakeAt - now).coerceAtLeast(0L))
            if (handOverAt != null && clock.now() >= handOverAt) return SunriseRampOutcome.HANDED_OVER
            step()
        }
        return SunriseRampOutcome.LOST_EVERY_LAMP
    }

    /**
     * Runs a short sunrise on [hub]'s picked lamps: a fade up to the top
     * brightness and color set for that hub over [TEST_RAMP_MS], a moment at
     * the top, then every lamp put back the way it was.
     */
    suspend fun testSunrise(settings: AppSettings, hub: SunriseLightHub): SunriseTestResult {
        val connection = connect(settings, only = hub)
        if (connection.targets.isEmpty()) return SunriseTestResult.Failed(connection.problems)
        val start = clock.now()
        val outcome = try {
            runRamp(connection.targets, start, start + TEST_RAMP_MS, handOverAt = null).also {
                if (it != SunriseRampOutcome.LOST_EVERY_LAMP) clock.sleep(TEST_HOLD_MS)
            }
        } finally {
            // Leaving the screen mid-test still puts the lamps back.
            withContext(NonCancellable) {
                connection.targets.forEach { it.restore() }
            }
        }
        return if (outcome == SunriseRampOutcome.LOST_EVERY_LAMP) {
            SunriseTestResult.Failed(connection.problems + SunriseProblem.LAMPS_NOT_RESPONDING)
        } else {
            SunriseTestResult.Finished
        }
    }

    private suspend fun hueTarget(
        settings: AppSettings,
        look: SunriseLook,
        problems: MutableList<SunriseProblem>
    ): SunriseTarget? {
        val bridgeIp = HueBridgeClient.sanitiseHost(settings.hueBridgeIp) ?: run {
            // A public hostname is refused because the TLS trust here is
            // trust-on-first-use.
            problems += SunriseProblem.HUE_ADDRESS_INVALID
            return null
        }
        val apiKey = HueBridgeClient.sanitiseToken(settings.hueApiKey) ?: run {
            problems += SunriseProblem.HUE_KEY_REJECTED
            return null
        }
        val lightIds = settings.hueLightIds.split(",").mapNotNull { HueBridgeClient.sanitiseToken(it.trim()) }
        if (lightIds.isEmpty()) {
            problems += SunriseProblem.NO_LAMPS_SELECTED
            return null
        }
        val probe = hueBridgeClient.probeV2(
            bridgeHost = bridgeIp,
            apiKey = apiKey,
            resourcePath = "light/${lightIds.first()}",
            pinnedFingerprint = settings.hueBridgeCertFingerprint
        )
        val pin = when (probe) {
            is HueV2ProbeResult.Reachable -> hueTrustStore.rememberFirstUse(probe.observedFingerprint)
            is HueV2ProbeResult.CertificateChanged -> {
                problems += SunriseProblem.HUE_CERTIFICATE_CHANGED
                return null
            }
            is HueV2ProbeResult.Failed -> {
                problems += when {
                    probe.reason == "HTTP_401" || probe.reason == "HTTP_403" -> SunriseProblem.HUE_KEY_REJECTED
                    probe.reason.startsWith("HTTP_") -> SunriseProblem.HUE_UNREACHABLE
                    else -> localNetworkOr(SunriseProblem.HUE_UNREACHABLE)
                }
                return null
            }
        }
        if (pin !is HuePinResult.Accepted) {
            problems += if (pin is HuePinResult.Changed) {
                SunriseProblem.HUE_CERTIFICATE_CHANGED
            } else {
                SunriseProblem.HUE_UNREACHABLE
            }
            return null
        }
        val client = hueBridgeClient.buildTofuClient(pin.fingerprint).client
        val lamps = lightIds.map { id -> HueLamp(id, readHueLamp(client, bridgeIp, apiKey, id)) }
        return HueTarget(client, bridgeIp, apiKey, lamps, look)
    }

    private suspend fun dirigeraTarget(
        settings: AppSettings,
        look: SunriseLook,
        problems: MutableList<SunriseProblem>
    ): SunriseTarget? {
        val host = DirigeraClient.sanitiseHost(settings.dirigeraHubIp) ?: run {
            problems += SunriseProblem.DIRIGERA_ADDRESS_INVALID
            return null
        }
        val token = settings.dirigeraAccessToken
        // Tried like the Hue bridge, and only put down to the local network
        // permission when the hub can't be reached.
        val listing = dirigeraClient.listLights(host, token, dirigeraClient.openSession(settings.dirigeraCertFingerprint))
        val loaded = when (listing) {
            is DirigeraLightsResult.Loaded -> listing
            DirigeraLightsResult.Unauthorized -> {
                problems += SunriseProblem.DIRIGERA_TOKEN_REJECTED
                return null
            }
            is DirigeraLightsResult.CertificateChanged -> {
                problems += SunriseProblem.DIRIGERA_CERTIFICATE_CHANGED
                return null
            }
            is DirigeraLightsResult.Failed -> {
                problems += localNetworkOr(SunriseProblem.DIRIGERA_UNREACHABLE)
                return null
            }
        }
        val pin = loaded.observedFingerprint?.let { dirigeraTrustStore.rememberFirstUse(it) }
        if (pin !is HuePinResult.Accepted) {
            problems += if (pin is HuePinResult.Changed) {
                SunriseProblem.DIRIGERA_CERTIFICATE_CHANGED
            } else {
                SunriseProblem.DIRIGERA_UNREACHABLE
            }
            return null
        }
        val wanted = DirigeraClient.parseLightIds(settings.dirigeraLightIds).toSet()
        val lights = loaded.lights.filter { it.id in wanted && it.isReachable }
        if (lights.isEmpty()) {
            problems += SunriseProblem.DIRIGERA_LAMPS_MISSING
            return null
        }
        if (lights.size < wanted.size) {
            Log.w(TAG, "DIRIGERA: ${wanted.size - lights.size} picked lamps are missing or unreachable")
        }
        return DirigeraTarget(dirigeraClient.openSession(pin.fingerprint), host, token, lights, look)
    }

    private fun localNetworkOr(problem: SunriseProblem): SunriseProblem =
        if (LocalNetworkPermission.isGranted(context)) problem else SunriseProblem.LOCAL_NETWORK_DENIED

    /** What the bridge says about one lamp, or null when it can't describe it. */
    private fun readHueLamp(client: OkHttpClient, bridgeIp: String, apiKey: String, lightId: String): HueLampInfo? =
        try {
            val request = Request.Builder()
                .url("https://$bridgeIp/clip/v2/resource/light/$lightId")
                .header("hue-application-key", apiKey)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                parseHueLamp(response.body.string())
            }
        } catch (_: Exception) {
            null
        }

    private class HueLamp(val id: String, val info: HueLampInfo?)

    private inner class HueTarget(
        private val client: OkHttpClient,
        private val bridgeIp: String,
        private val apiKey: String,
        private val lamps: List<HueLamp>,
        private val look: SunriseLook
    ) : SunriseTarget {
        override val hub = SunriseLightHub.HUE

        // map, not all: every lamp gets its command even when one fails.
        override fun show(brightness: Int, transitionMillis: Long): Boolean =
            lamps.map { lamp -> put(lamp, hueStateBody(lamp, brightness)) }.any { it }

        override fun restore() {
            lamps.forEach { lamp ->
                val before = lamp.info ?: return@forEach
                hueRestoreBodies(before).forEach { put(lamp, it) }
            }
        }

        private fun hueStateBody(lamp: HueLamp, brightness: Int): String = buildString {
            append("{\"on\":{\"on\":true},\"dimming\":{\"brightness\":")
            append(String.format(Locale.US, "%.2f", huePercent(brightness, look.maxLevel)))
            append('}')
            lamp.info?.mirekRange?.let { range ->
                append(",\"color_temperature\":{\"mirek\":")
                append(hueMirek(brightness, range, look.endKelvin))
                append('}')
            }
            append('}')
        }

        private fun put(lamp: HueLamp, body: String): Boolean = try {
            val request = Request.Builder()
                .url("https://$bridgeIp/clip/v2/resource/light/${lamp.id}")
                .header("hue-application-key", apiKey)
                .put(body.toRequestBody(JSON))
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) Log.w(TAG, "Hue light ${lamp.id}: HTTP ${response.code}")
                response.isSuccessful
            }
        } catch (error: Exception) {
            Log.w(TAG, "Hue light ${lamp.id}: ${error::class.java.simpleName}")
            false
        }
    }

    private inner class DirigeraTarget(
        private val session: DirigeraSession,
        private val host: String,
        private val token: String,
        private val lights: List<DirigeraLight>,
        private val look: SunriseLook
    ) : SunriseTarget {
        override val hub = SunriseLightHub.DIRIGERA
        private val switchedOn = mutableSetOf<String>()
        private val colorRefused = mutableSetOf<String>()

        // map, not all: every lamp gets its turn even when one fails.
        override fun show(brightness: Int, transitionMillis: Long): Boolean =
            lights.map { show(it, brightness, transitionMillis) }.any { it }

        override fun restore() {
            lights.forEach { light ->
                val wasOn = light.isOn ?: return@forEach
                // The old white and brightness go back first, even on a lamp
                // that then goes off, so a remote brings it back the way it was
                // instead of at the top of the sunrise.
                light.colorTemperature
                    ?.takeIf { light.warmestKelvin != null && light.id !in colorRefused }
                    ?.let { send(light, DirigeraCommand.ColorTemperature(it)) }
                light.lightLevel
                    ?.takeIf { light.canDim }
                    ?.let { send(light, DirigeraCommand.Level(it.coerceIn(1, 100))) }
                if (!wasOn) send(light, DirigeraCommand.Power(false))
            }
        }

        private fun show(light: DirigeraLight, brightness: Int, transitionMillis: Long): Boolean {
            val level = DirigeraSunrisePlan.lightLevel(brightness, look.maxLevel).takeIf { light.canDim }
            val kelvin = colorFor(light, brightness)
            if (light.id !in switchedOn) {
                // Color and level first so the lamp comes up looking like the
                // sunrise instead of flashing its last setting, then power,
                // then the level again for lamps that ignore it while off.
                // None of these waits on another: a refused color or level
                // still lets the lamp switch on.
                kelvin?.let { setColor(light, it) }
                level?.let { send(light, DirigeraCommand.Level(it)) }
                if (send(light, DirigeraCommand.Power(true)) != DirigeraCommandResult.ACCEPTED) return false
                switchedOn += light.id
                level?.let { send(light, DirigeraCommand.Level(it)) }
                return true
            }
            // The color steps without a fade and the level fade goes out
            // last. IKEA lamps run one transition at a time, so a color fade
            // sent after the level fade would stop the brightening.
            kelvin?.let { setColor(light, it) }
            return level?.let {
                send(light, DirigeraCommand.Level(it, transitionMillis)) == DirigeraCommandResult.ACCEPTED
            } ?: true
        }

        private fun colorFor(light: DirigeraLight, brightness: Int): Int? {
            if (light.id in colorRefused) return null
            val warmest = light.warmestKelvin ?: return null
            val coolest = light.coolestKelvin ?: return null
            return DirigeraSunrisePlan.kelvin(brightness, warmest, coolest, look.endKelvin)
        }

        private fun setColor(light: DirigeraLight, kelvin: Int) {
            if (send(light, DirigeraCommand.ColorTemperature(kelvin)) == DirigeraCommandResult.REFUSED) {
                // Brightness only from here on for this lamp.
                colorRefused += light.id
            }
        }

        private fun send(light: DirigeraLight, command: DirigeraCommand): DirigeraCommandResult {
            val result = dirigeraClient.send(session, host, token, light.id, command)
            if (result != DirigeraCommandResult.ACCEPTED) {
                Log.w(TAG, "DIRIGERA light ${light.id}: ${command::class.java.simpleName} $result")
            }
            return result
        }
    }

    companion object {
        private const val TAG = "SunriseLights"
        private val JSON = "application/json".toMediaType()
        private val anyAdapter = Moshi.Builder().build().adapter(Any::class.java)

        /** Length of the fade a "Test sunrise" runs. */
        const val TEST_RAMP_MS = 30_000L

        /** How long a test sunrise stays at the top before the lamps go back. */
        const val TEST_HOLD_MS = 3_000L

        private const val MIREDS_PER_KELVIN = 1_000_000.0

        /** Steps in a row a hub may miss before the ramp leaves it out. */
        const val MAX_MISSED_STEPS = 3

        /** Hue dimming percentage for [brightness], topping out at [maxLevel]. */
        internal fun huePercent(brightness: Int, maxLevel: Int): Double {
            val top = maxLevel.coerceIn(DirigeraSunrisePlan.MIN_LEVEL, DirigeraSunrisePlan.MAX_LEVEL).toDouble()
            return (brightness * top / HueSunriseRampPlan.MAX_BRIGHTNESS).coerceIn(1.0, top)
        }

        /**
         * The mirek for [brightness] on a lamp whose white spans [range]
         * mireds: the same warm-to-[endKelvin] curve DIRIGERA lamps follow.
         */
        internal fun hueMirek(brightness: Int, range: IntRange, endKelvin: Int): Int {
            val warmest = ceil(MIREDS_PER_KELVIN / range.last).toInt()
            val coolest = floor(MIREDS_PER_KELVIN / range.first).toInt()
            val kelvin = DirigeraSunrisePlan.kelvin(brightness, warmest, coolest, endKelvin)
            return (MIREDS_PER_KELVIN / kelvin).roundToInt().coerceIn(range)
        }

        /**
         * The bodies that put a Hue lamp back to [before], in order, or none
         * when there's nothing to go on. A lamp that was off gets its old
         * brightness and white back while it's still on, then goes off, so it
         * comes on the way it used to the next time someone switches it on.
         */
        internal fun hueRestoreBodies(before: HueLampInfo): List<String> {
            val on = before.on ?: return emptyList()
            val look = buildList {
                before.brightness?.let {
                    add("\"dimming\":{\"brightness\":" + String.format(Locale.US, "%.2f", it.coerceIn(1.0, 100.0)) + "}")
                }
                before.mirek?.takeIf { before.mirekRange != null }?.let {
                    add("\"color_temperature\":{\"mirek\":$it}")
                }
            }
            return if (on) {
                listOf((listOf("\"on\":{\"on\":true}") + look).joinToString(",", "{", "}"))
            } else {
                listOfNotNull(look.takeIf { it.isNotEmpty() }?.joinToString(",", "{", "}"), """{"on":{"on":false}}""")
            }
        }

        /** The parts of a CLIP v2 light answer the sunrise uses, or null when it isn't one. */
        internal fun parseHueLamp(json: String): HueLampInfo? {
            val root = runCatching { anyAdapter.fromJson(json) }.getOrNull() as? Map<*, *> ?: return null
            val light = (root["data"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
            val colorTemperature = light["color_temperature"] as? Map<*, *>
            val schema = colorTemperature?.get("mirek_schema") as? Map<*, *>
            val min = (schema?.get("mirek_minimum") as? Number)?.toDouble()?.roundToInt()
            val max = (schema?.get("mirek_maximum") as? Number)?.toDouble()?.roundToInt()
            return HueLampInfo(
                mirekRange = if (min != null && max != null && min in 1..max) min..max else null,
                on = (light["on"] as? Map<*, *>)?.get("on") as? Boolean,
                brightness = ((light["dimming"] as? Map<*, *>)?.get("brightness") as? Number)?.toDouble(),
                mirek = (colorTemperature?.get("mirek") as? Number)?.toInt()
            )
        }
    }
}

/** A Hue lamp's white range in mireds (null without white tuning) and what it was showing. */
internal data class HueLampInfo(
    val mirekRange: IntRange?,
    val on: Boolean?,
    val brightness: Double?,
    val mirek: Int?
)
