package com.sysadmindoc.alarmclock.worker

import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.integration.hue.HueBridgeClient
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.SocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket

/**
 * A stand-in for an IKEA DIRIGERA hub on the loopback interface: TLS with a
 * self-signed certificate (as the real hub has), bearer-token auth, the
 * /v1/devices listing in the hub's own shape, and one-attribute PATCHes that
 * are checked against what each lamp accepts and recorded in order.
 *
 * The hub always listens on 8443 and the client refuses an address with a
 * port, so the client reaches this through [socketFactory], which sends every
 * connection to the ephemeral port the hub really listens on.
 */
class FakeDirigeraHub(
    private val token: String,
    val lamps: List<Lamp>,
    private val otherDevices: List<Map<String, Any?>> = emptyList(),
    private val clock: () -> Long = System::currentTimeMillis
) : Closeable {

    /**
     * One light. [reportedMin]/[reportedMax] are what the hub lists as
     * colorTemperatureMin/Max (kelvin on classic TRADFRI bulbs, mireds on
     * newer ones); [acceptedKelvin] is what a colorTemperature PATCH must fall
     * in, or null for a light without white tuning.
     */
    class Lamp(
        val id: String,
        val name: String,
        val model: String,
        val reportedMin: Int?,
        val reportedMax: Int?,
        val acceptedKelvin: IntRange?,
        val reachable: Boolean = true
    ) {
        @Volatile var isOn: Boolean = false
        @Volatile var lightLevel: Int = 100
        @Volatile var colorTemperature: Int? = acceptedKelvin?.let { 2700.coerceIn(it) }

        /** Listed as reachable, but the hub can't get a command through to it. */
        @Volatile var refusesCommands: Boolean = false
    }

    data class Patch(
        val atMillis: Long,
        val deviceId: String,
        val attribute: String,
        val value: Any?,
        val transitionMillis: Long?,
        val status: Int
    ) {
        val accepted: Boolean get() = status in 200..299
    }

    val patches = CopyOnWriteArrayList<Patch>()
    val listings = CopyOnWriteArrayList<Long>()

    /** False takes every request and never answers one, like a server still busy with it. */
    @Volatile var answers = true
    val unanswered = CopyOnWriteArrayList<String>()

    private val keyStore: KeyStore = KeyStore.getInstance("PKCS12").apply {
        hubKeyStoreFile.inputStream().use { load(it, PASSWORD) }
    }
    private val server: SSLServerSocket
    private val acceptThread: Thread

    /** OkHttp keeps connections alive, so each one's thread waits until [close] ends it. */
    private val connections = CopyOnWriteArrayList<Socket>()

    /** SHA-256 of the hub certificate, the way the app pins it. */
    val fingerprint: String =
        HueBridgeClient.certFingerprint(keyStore.getCertificate("hub") as X509Certificate)

    val port: Int get() = server.localPort

    init {
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keyStore, PASSWORD) }
            .keyManagers
        val context = SSLContext.getInstance("TLS").apply { init(keyManagers, null, null) }
        server = context.serverSocketFactory
            .createServerSocket(0, 16, InetAddress.getLoopbackAddress()) as SSLServerSocket
        acceptThread = Thread({
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                connections += socket
                Thread({ serve(socket) }, "fake-dirigera-conn").apply {
                    isDaemon = true
                    start()
                }
            }
        }, "fake-dirigera-accept").apply {
            isDaemon = true
            start()
        }
    }

    /** Sends every connection to this hub, whatever address and port it asked for. */
    val socketFactory: SocketFactory = object : SocketFactory() {
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                // Inside a Socket, a bare `port` is the socket's own (0 until
                // it connects), so name the hub's listening port explicitly.
                val hubPort = this@FakeDirigeraHub.port
                super.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), hubPort), timeout)
            }
        }

        override fun createSocket(host: String?, port: Int): Socket = unsupported()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            unsupported()
        override fun createSocket(host: InetAddress?, port: Int): Socket = unsupported()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            unsupported()

        private fun unsupported(): Socket =
            throw UnsupportedOperationException("OkHttp connects unconnected sockets")
    }

    fun lamp(id: String): Lamp = lamps.single { it.id == id }

    /** Accepted PATCHes for one lamp, oldest first. */
    fun acceptedFor(id: String): List<Patch> = patches.filter { it.deviceId == id && it.accepted }

    override fun close() {
        runCatching { server.close() }
        acceptThread.join(2_000)
        connections.forEach { runCatching { it.close() } }
        connections.clear()
    }

    private fun serve(socket: Socket) {
        socket.use { s ->
            val input = BufferedInputStream(s.getInputStream())
            val output = s.getOutputStream()
            while (true) {
                val requestLine = readLine(input) ?: return
                if (requestLine.isBlank()) continue
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val n = input.read(body, read, length - read)
                    if (n < 0) return
                    read += n
                }
                val (method, path) = requestLine.split(' ').let { it[0] to it[1] }
                if (!answers) {
                    unanswered += "$method $path"
                    continue
                }
                val (status, response) = handle(method, path, headers["authorization"], String(body, Charsets.UTF_8))
                respond(output, status, response)
            }
        }
    }

    private fun handle(method: String, path: String, authorization: String?, body: String): Pair<Int, String> {
        if (authorization != "Bearer $token") return 401 to """{"error":"Unauthorized"}"""
        return when {
            method == "GET" && path == "/v1/devices" -> {
                listings += clock()
                200 to devicesJson()
            }
            method == "PATCH" && path.startsWith("/v1/devices/") -> patch(path.removePrefix("/v1/devices/"), body)
            else -> 404 to """{"error":"Not Found"}"""
        }
    }

    private fun patch(deviceId: String, body: String): Pair<Int, String> {
        val lamp = lamps.firstOrNull { it.id == deviceId }
        val entries = runCatching { anyAdapter.fromJson(body) }.getOrNull() as? List<*>
        val entry = entries?.singleOrNull() as? Map<*, *>
        val attributes = entry?.get("attributes") as? Map<*, *>
        val transition = (entry?.get("transitionTime") as? Number)?.toLong()
        if (attributes == null || attributes.size != 1) {
            patches += Patch(clock(), deviceId, attributes?.keys?.joinToString(",") ?: "?", null, transition, 400)
            return 400 to """{"error":"Bad Request","message":"one attribute per request"}"""
        }
        val (name, value) = attributes.entries.single().let { it.key as String to it.value }
        val status = when {
            lamp == null -> 404
            !lamp.reachable || lamp.refusesCommands -> 503
            else -> apply(lamp, name, value)
        }
        patches += Patch(clock(), deviceId, name, value, transition, status)
        return if (status in 200..299) status to "" else status to """{"error":"Bad Request","attribute":"$name"}"""
    }

    private fun apply(lamp: Lamp, name: String, value: Any?): Int = when (name) {
        "isOn" -> (value as? Boolean)?.let { lamp.isOn = it; 202 } ?: 400
        "lightLevel" -> (value as? Number)?.toDouble()
            ?.takeIf { it == Math.floor(it) && it.toInt() in 1..100 }
            ?.let { lamp.lightLevel = it.toInt(); 202 }
            ?: 400
        "colorTemperature" -> {
            val kelvin = (value as? Number)?.toDouble()?.takeIf { it == Math.floor(it) }?.toInt()
            val range = lamp.acceptedKelvin
            if (kelvin != null && range != null && kelvin in range) {
                lamp.colorTemperature = kelvin
                202
            } else {
                400
            }
        }
        else -> 400
    }

    private fun devicesJson(): String {
        val devices = lamps.map { lamp ->
            val canReceive = buildList {
                add("customName")
                add("isOn")
                add("lightLevel")
                if (lamp.acceptedKelvin != null) add("colorTemperature")
            }
            val attributes = linkedMapOf<String, Any?>(
                "customName" to lamp.name,
                "model" to lamp.model,
                "manufacturer" to "IKEA of Sweden",
                "firmwareVersion" to "1.0.38",
                "hardwareVersion" to "1",
                "productCode" to "LED2101G4",
                "isOn" to lamp.isOn,
                "startupOnOff" to "startPrevious",
                "lightLevel" to lamp.lightLevel,
                "startUpCurrentLevel" to -1,
                "identifyStarted" to "2000-01-01T00:00:00.000Z",
                "identifyPeriod" to 0,
                "permittingJoin" to false,
                "otaStatus" to "upToDate",
                "otaState" to "readyToCheck",
                "otaProgress" to 0,
                "otaPolicy" to "autoUpdate",
                "otaScheduleStart" to "00:00",
                "otaScheduleEnd" to "00:00"
            )
            if (lamp.acceptedKelvin != null) {
                attributes["colorMode"] = "temperature"
                attributes["colorTemperature"] = lamp.colorTemperature
                attributes["colorTemperatureMin"] = lamp.reportedMin
                attributes["colorTemperatureMax"] = lamp.reportedMax
                attributes["startUpTemperature"] = -1
            }
            linkedMapOf(
                "id" to lamp.id,
                "type" to "light",
                "deviceType" to "light",
                "createdAt" to "2025-01-04T18:20:11.000Z",
                "isReachable" to lamp.reachable,
                "lastSeen" to "2026-11-30T05:59:58.000Z",
                "attributes" to attributes,
                "capabilities" to mapOf("canSend" to emptyList<String>(), "canReceive" to canReceive),
                "room" to mapOf("id" to "room-1", "name" to "Bedroom", "color" to "ikea_green_no_65", "icon" to "rooms_bed"),
                "deviceSet" to emptyList<Any>(),
                "remoteLinks" to emptyList<Any>(),
                "isHidden" to false
            )
        } + otherDevices
        return anyAdapter.toJson(devices)
    }

    private fun respond(output: OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
            append("Content-Type: application/json\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        else -> "Service Unavailable"
    }

    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val b = try {
                input.read()
            } catch (_: Exception) {
                return null
            }
            if (b < 0) return if (buffer.size() == 0) null else buffer.toString(Charsets.US_ASCII.name())
            if (b == '\n'.code) {
                return buffer.toString(Charsets.US_ASCII.name()).removeSuffix("\r")
            }
            buffer.write(b)
        }
    }

    companion object {
        private val PASSWORD = "fakehub".toCharArray()
        private val anyAdapter = Moshi.Builder().build().adapter(Any::class.java)

        /**
         * The hub's self-signed key pair, made once per test JVM with the JDK's
         * own keytool. Nothing key-shaped lives in the repo: the signing-hygiene
         * check refuses any committed .p12, test fixtures included.
         */
        private val hubKeyStoreFile: File by lazy {
            val dir = Files.createTempDirectory("fakehub").toFile()
            val file = File(dir, "hub.p12")
            val bin = File(System.getProperty("java.home"), "bin")
            val keytool = File(bin, "keytool.exe").takeIf { it.isFile } ?: File(bin, "keytool")
            val process = ProcessBuilder(
                keytool.path, "-genkeypair",
                "-alias", "hub",
                "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=gw2-fakehub",
                "-validity", "36500",
                "-storetype", "PKCS12",
                "-storepass", String(PASSWORD), "-keypass", String(PASSWORD),
                "-keystore", file.path
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0 && file.length() > 0) { "keytool failed: $output" }
            dir.deleteOnExit()
            file.deleteOnExit()
            file
        }

        /** A TRADFRI white-spectrum bulb: range in kelvin, listed cool end first. */
        fun classicWhiteSpectrum(id: String, name: String) = Lamp(
            id = id,
            name = name,
            model = "TRADFRI bulb E27 WS globe 1055lm",
            reportedMin = 4000,
            reportedMax = 2202,
            acceptedKelvin = 2202..4000
        )

        /** A KAJPLATS white-spectrum bulb: the hub lists its range in mireds. */
        fun kajplatsWhiteSpectrum(id: String, name: String) = Lamp(
            id = id,
            name = name,
            model = "KAJPLATS E27 WS globe 1055lm",
            reportedMin = 153,
            reportedMax = 454,
            acceptedKelvin = 2202..6535
        )

        /** A dimmable warm-white bulb with no color temperature at all. */
        fun dimmableOnly(id: String, name: String) = Lamp(
            id = id,
            name = name,
            model = "TRADFRI bulb E27 W opal 1000lm",
            reportedMin = null,
            reportedMax = null,
            acceptedKelvin = null
        )
    }
}
