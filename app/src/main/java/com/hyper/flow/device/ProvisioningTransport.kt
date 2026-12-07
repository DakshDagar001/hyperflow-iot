package com.hyper.flow.device

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ProvisioningInput(
    val ssid: String,
    val password: String,
    val deviceId: String,
    val deviceToken: String,
    val setupSecret: String,
    val nextSetupSecret: String,
    val emptyCm: Double,
    val fullCm: Double,
    val heightCm: Double,
    val capacityLitres: Double? = null,
    val pumpOnPct: Int = 25,
    val pumpOffPct: Int = 90,
    val maxRuntimeSeconds: Int = 2700,
) {
    /**
     * Compact newline-delimited JSON payload matching firmware/esp8266/src/main.cpp validProvision().
     * Never log the returned string because it contains Wi-Fi password and device token.
     */
    fun serialLine(): String = JSONObject().apply {
        put("action", "provision")
        put("ssid", ssid)
        put("password", password)
        put("deviceId", deviceId)
        put("deviceToken", deviceToken)
        put("setupSecret", nextSetupSecret)
        put("emptyDistanceCm", emptyCm)
        put("fullDistanceCm", fullCm)
        put("tankHeightCm", heightCm)
        if (capacityLitres != null && capacityLitres.isFinite() && capacityLitres > 0.0) {
            put("capacityLitres", capacityLitres)
        }
        put("pumpOnPct", pumpOnPct)
        put("pumpOffPct", pumpOffPct)
        put("maxRuntimeSeconds", maxRuntimeSeconds)
    }.toString()

    fun wirelessBody(): String = JSONObject()
        .put("setupSecret", setupSecret)
        .put("nextSetupSecret", nextSetupSecret)
        .put("ssid", ssid)
        .put("password", password)
        .put("deviceId", deviceId)
        .put("deviceToken", deviceToken)
        .put("emptyDistanceCm", emptyCm)
        .put("fullDistanceCm", fullCm)
        .put("tankHeightCm", heightCm)
        .toString()

    // Redact sensitive secrets so credentials are never printed in logs or stack traces.
    override fun toString(): String =
        "ProvisioningInput(ssid=$ssid, deviceId=$deviceId, emptyCm=$emptyCm, fullCm=$fullCm, heightCm=$heightCm)"
}

/**
 * Payload for updating 2.4 GHz Wi-Fi credentials on an already-provisioned ESP8266 without
 * re-registering or rotating its existing deviceId and deviceToken.
 */
data class WifiUpdateInput(
    val ssid: String,
    val password: String,
    val expectedDeviceId: String? = null,
) {
    /** Matches firmware/esp8266/src/main.cpp action="updateWifi". Never log returned string. */
    fun serialLine(): String = JSONObject().apply {
        put("action", "updateWifi")
        put("ssid", ssid)
        put("password", password)
        if (!expectedDeviceId.isNullOrBlank()) {
            put("expectedDeviceId", expectedDeviceId)
        }
    }.toString()

    override fun toString(): String =
        "WifiUpdateInput(ssid=$ssid, expectedDeviceId=${expectedDeviceId ?: "any"})"
}

/** Non-sensitive diagnostic status reported directly by ESP8266 over USB serial. */
data class EspUsbWifiStatus(
    val wifiState: WifiConnectionState,
    val ssid: String,
    val rssi: Int?,
    val provisioned: Boolean,
    val deviceId: String,
    val backendAuthenticated: Boolean,
    val timeSynced: Boolean,
    val firmwareVersion: String,
    val telemetryState: String,
    val lastTelemetryHttpStatus: Int,
    val telemetryChecks: Int,
    val telemetryAttempts: Int,
    val wifiRawStatus: Int,
    val wifiDisconnectReason: Int = 0,
    val lastSslErrorCode: Int = 0,
    val lastSslError: String = "",
)

fun wifiRawStatusLabel(code: Int): String = when (code) {
    0 -> "idle"
    1 -> "network not found"
    2 -> "scan complete"
    3 -> "connected"
    4 -> "connection failed"
    5 -> "connection lost"
    6 -> "wrong password"
    7 -> "disconnected / not associated"
    255 -> "Wi-Fi radio unavailable"
    else -> "unknown"
}

fun wifiDisconnectReasonLabel(code: Int): String? = when (code) {
    0 -> null
    15, 23, 24, 202, 204 -> "authentication/handshake rejected"
    201 -> "access point not found"
    200 -> "beacon timeout"
    203 -> "access point association failed"
    else -> "disconnect reason $code"
}

internal fun formatPostTimeoutUsbDiagnosis(status: EspUsbWifiStatus): String {
    val wifiDetail = wifiDisconnectReasonLabel(status.wifiDisconnectReason) ?: wifiRawStatusLabel(status.wifiRawStatus)
    val sslDetail = if (status.lastSslErrorCode != 0 || status.lastSslError.isNotBlank()) {
        " TLS error ${status.lastSslErrorCode}: ${status.lastSslError.ifBlank { "handshake failed" }}."
    } else {
        ""
    }
    val heartbeatDetail = when {
        status.telemetryAttempts > 0 ->
            "The board attempted telemetry ${status.telemetryAttempts} time(s); last HTTP result ${status.lastTelemetryHttpStatus}.$sslDetail"
        status.wifiRawStatus == 3 && !status.timeSynced ->
            "The board joined Wi-Fi, but NTP time sync has not completed yet (${status.telemetryState})."
        status.wifiRawStatus == 3 ->
            "The board joined Wi-Fi and is waiting to send its first heartbeat (${status.telemetryState})."
        else ->
            "The board has not joined Wi-Fi, so it has not attempted a cloud heartbeat."
    }
    return "USB diagnosis: ${status.wifiState.label}; $wifiDetail. $heartbeatDetail"
}

/** Non-sensitive firmware handshake response from action="ping". */
data class EspPongInfo(
    val firmwareVersion: String,
    val protocolVersion: Int,
    val chipId: String,
    val provisioned: Boolean,
    val wifiState: WifiConnectionState?,
)

/**
 * Pure incremental line framer for arbitrary partial USB bulk serial reads.
 * Handles split packets, CRLF/LF endings, and caps pathological lines cleanly.
 */
class SerialLineBuffer(private val maxLineLength: Int = 512) {
    private val current = StringBuilder()

    fun append(bytes: ByteArray, count: Int): List<String> {
        if (count <= 0) return emptyList()
        val completed = mutableListOf<String>()
        val limit = count.coerceAtMost(bytes.size)
        for (i in 0 until limit) {
            val ch = (bytes[i].toInt() and 0xFF).toChar()
            if (ch == '\n') {
                val line = current.toString().trim()
                current.setLength(0)
                if (line.isNotEmpty()) completed += line
            } else if (ch != '\r' && ch != '\u0000' && current.length < maxLineLength) {
                current.append(ch)
            }
        }
        return completed
    }

    fun clear() {
        current.setLength(0)
    }
}

/** Splits a serial payload into bounded chunks so CH340/ESP8266 UART FIFOs never overflow. */
internal fun splitSerialChunks(payload: ByteArray, chunkSize: Int = 64): List<ByteArray> {
    if (payload.isEmpty()) return emptyList()
    val size = chunkSize.coerceAtLeast(1)
    val chunks = ArrayList<ByteArray>((payload.size + size - 1) / size)
    var offset = 0
    while (offset < payload.size) {
        val end = (offset + size).coerceAtMost(payload.size)
        chunks += payload.copyOfRange(offset, end)
        offset = end
    }
    return chunks
}

/** Classifies non-sensitive serial lines during ESP8266 pre-flight handshake. */
internal enum class EspHandshakeSignal {
    NONE,
    PONG_CONFIRMED,
    LEGACY_FIRMWARE_CONFIRMED,
    BOOTLOADER_MODE,
}

internal fun classifyHandshakeLine(line: String): EspHandshakeSignal {
    if (parseEspPongLine(line) != null) return EspHandshakeSignal.PONG_CONFIRMED
    if (line.contains("boot mode:(1", ignoreCase = true) || line.contains("waiting for host", ignoreCase = true)) {
        return EspHandshakeSignal.BOOTLOADER_MODE
    }
    if (line.contains("HyperFlow", ignoreCase = false) ||
        line.contains("Provisioning rejected:", ignoreCase = false) ||
        line.contains("Wi-Fi update rejected:", ignoreCase = false)
    ) {
        return EspHandshakeSignal.LEGACY_FIRMWARE_CONFIRMED
    }
    return EspHandshakeSignal.NONE
}

const val DEFAULT_HEARTBEAT_TIMEOUT_MS = 45_000L

fun isRecentHeartbeat(lastSeenMs: Long?, nowMs: Long, timeoutMs: Long = DEFAULT_HEARTBEAT_TIMEOUT_MS): Boolean =
    lastSeenMs != null && nowMs >= lastSeenMs && nowMs - lastSeenMs <= timeoutMs

internal fun isCompositionScopeCancellation(error: Throwable): Boolean =
    generateSequence(error) { it.cause }
        .any { it.message?.contains("coroutine scope left the composition", ignoreCase = true) == true }

enum class DeviceProvisioningStage(val label: String) {
    SETUP_NETWORK_AVAILABLE("Setup network available"),
    CONNECTING_HOME_WIFI("Connecting to home Wi-Fi"),
    AUTHENTICATING_WITH_BACKEND("Authenticating with backend"),
    AUTHENTICATED("Backend heartbeat accepted"),
    UNKNOWN("Connecting to home Wi-Fi");

    companion object {
        fun fromFirmware(value: String): DeviceProvisioningStage = entries.firstOrNull { it.name == value } ?: UNKNOWN
    }
}

/** Parses only explicit firmware acknowledgements; an open serial port is not proof of provisioning. */
fun serialProvisioningAck(line: String): String? = when {
    line.contains("Provisioning saved") -> line
    line.contains("Provisioning rejected") || line.contains("Provisioning failed") -> error(line)
    else -> null
}

/** Parses explicit firmware acknowledgements for action="updateWifi". */
fun serialWifiUpdateAck(line: String): String? = when {
    line.contains("Wi-Fi updated") -> line
    line.contains("Wi-Fi update rejected") ||
        line.contains("Wi-Fi update failed") ||
        line.contains("Provisioning rejected") ||
        line.contains("Provisioning failed") -> error(line)
    else -> null
}

/** Parses non-sensitive JSON handshake responses emitted by firmware action="ping". */
fun parseEspPongLine(line: String): EspPongInfo? {
    val trimmed = line.trim()
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
    return runCatching {
        val json = JSONObject(trimmed)
        if (json.optString("action") != "pong" || !json.has("protocolVersion")) return null
        val protocolVersion = json.optInt("protocolVersion", -1)
        if (!supportsUsbProvisioningProtocol(protocolVersion)) return null
        EspPongInfo(
            firmwareVersion = json.optString("firmwareVersion").ifBlank { "Unknown" },
            protocolVersion = protocolVersion,
            chipId = json.optString("chipId"),
            provisioned = json.optBoolean("provisioned", false),
            wifiState = WifiConnectionState.fromWire(json.optString("wifiState")),
        )
    }.getOrNull()
}

/** Parses non-sensitive JSON status lines emitted by firmware action="wifiStatus". */
fun parseEspWifiStatusLine(line: String): EspUsbWifiStatus? {
    val trimmed = line.trim()
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
    return runCatching {
        val json = JSONObject(trimmed)
        if (json.optString("action") != "wifiStatus") return null
        val state = WifiConnectionState.fromWire(json.optString("wifiState"))
            ?: return null
        val rawRssi = json.optInt("rssi", 0)
        EspUsbWifiStatus(
            wifiState = state,
            ssid = json.optString("ssid"),
            rssi = rawRssi.takeIf { it < 0 },
            provisioned = json.optBoolean("provisioned", false),
            deviceId = json.optString("deviceId"),
            backendAuthenticated = json.optBoolean("backendAuthenticated", false),
            timeSynced = json.optBoolean("timeSynced", false),
            firmwareVersion = json.optString("firmwareVersion").ifBlank { "Unknown" },
            telemetryState = json.optString("telemetryState", "UNKNOWN"),
            lastTelemetryHttpStatus = json.optInt("lastTelemetryHttpStatus", 0),
            telemetryChecks = json.optInt("telemetryChecks", 0),
            telemetryAttempts = json.optInt("telemetryAttempts", 0),
            wifiRawStatus = json.optInt("wifiRawStatus", -1),
            wifiDisconnectReason = json.optInt("wifiDisconnectReason", 0),
            lastSslErrorCode = json.optInt("lastSslErrorCode", 0),
            lastSslError = json.optString("lastSslError", ""),
        )
    }.getOrNull()
}

fun newSetupSecret(): String = ByteArray(24).also { SecureRandom().nextBytes(it) }
    .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

data class WifiLease(
    val network: Network,
    val manager: ConnectivityManager,
    val callback: ConnectivityManager.NetworkCallback,
) : AutoCloseable {
    override fun close() {
        runCatching { manager.unregisterNetworkCallback(callback) }
    }
}

/** Requests the exact user-supplied WPA2 setup network without changing the process default route. */
@RequiresApi(29)
@SuppressLint("MissingPermission")
suspend fun connectToSetupWifi(context: Context, ssid: String, password: String): WifiLease {
    require(Build.VERSION.SDK_INT >= 29) { "Automatic Wi-Fi setup requires Android 10 or newer." }
    val appContext = context.applicationContext
    val specifier = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(password).build()
    val request = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .setNetworkSpecifier(specifier)
        .build()
    val manager = appContext.getSystemService(ConnectivityManager::class.java)
    return withTimeout(45_000) {
        suspendCancellableCoroutine { continuation ->
            lateinit var callback: ConnectivityManager.NetworkCallback
            callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (continuation.isActive) continuation.resume(WifiLease(network, manager, callback))
                }

                override fun onUnavailable() {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            IllegalStateException("Android did not approve or could not join the setup network."),
                        )
                    }
                }
            }
            continuation.invokeOnCancellation { runCatching { manager.unregisterNetworkCallback(callback) } }
            manager.requestNetwork(request, callback)
        }
    }
}

fun localDeviceRequest(network: Network, path: String, method: String = "GET", body: String? = null): String {
    val connection = network.openConnection(URL("http://192.168.4.1$path")) as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.setRequestProperty("Accept", "application/json")
        if (body != null) {
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        check(status in 200..299) { "Device setup request failed (HTTP $status)." }
        return response
    } finally {
        connection.disconnect()
    }
}

data class DiscoveredEspDevice(
    val chipId: String,
    val ipAddress: String,
    val deviceId: String,
    val paired: Boolean,
    val pairingReady: Boolean,
    val wifiNetwork: Network? = null,
    val localInterfaceAddress: InetAddress? = null,
)

internal fun ipv4DirectedBroadcast(address: ByteArray, prefixLength: Int): InetAddress? {
    if (address.size != 4 || prefixLength !in 0..30) return null
    val broadcast = ByteArray(4)
    for (index in address.indices) {
        val prefixBits = (prefixLength - index * 8).coerceIn(0, 8)
        val mask = if (prefixBits == 0) 0 else (0xFF shl (8 - prefixBits)) and 0xFF
        broadcast[index] = ((address[index].toInt() and 0xFF) or (mask xor 0xFF)).toByte()
    }
    return InetAddress.getByAddress(broadcast)
}

/**
 * Enumerates host IPv4 addresses on the local subnet (capped to the local /24 around [address])
 * so discovery still reaches the ESP8266 when Android hotspots or routers drop UDP broadcasts.
 */
internal fun ipv4SubnetProbeTargets(address: ByteArray, prefixLength: Int): List<InetAddress> {
    if (address.size != 4 || prefixLength !in 1..30) return emptyList()
    val effectivePrefix = prefixLength.coerceAtLeast(24)
    val addrInt = ((address[0].toInt() and 0xFF) shl 24) or
        ((address[1].toInt() and 0xFF) shl 16) or
        ((address[2].toInt() and 0xFF) shl 8) or
        (address[3].toInt() and 0xFF)
    val hostBits = 32 - effectivePrefix
    val maskInt = (-1 shl hostBits)
    val netInt = addrInt and maskInt
    val broadcastInt = netInt or maskInt.inv()
    val targets = ArrayList<InetAddress>((broadcastInt - netInt - 1).coerceAtLeast(0))
    var candidate = netInt + 1
    while (candidate < broadcastInt) {
        if (candidate != addrInt) {
            targets += InetAddress.getByAddress(
                byteArrayOf(
                    ((candidate ushr 24) and 0xFF).toByte(),
                    ((candidate ushr 16) and 0xFF).toByte(),
                    ((candidate ushr 8) and 0xFF).toByte(),
                    (candidate and 0xFF).toByte(),
                ),
            )
        }
        candidate++
    }
    return targets
}

private data class WifiDiscoveryRoute(
    val localAddress: Inet4Address,
    val prefixLength: Int,
    val broadcastAddress: InetAddress,
    val interfaceName: String,
    val network: Network?,
)

internal fun isHotspotInterfaceName(name: String): Boolean {
    val normalized = name.lowercase()
    return normalized.startsWith("ap") || normalized.contains("softap") ||
        normalized.startsWith("swlan") || normalized.contains("hostap") ||
        normalized.startsWith("tether")
}

internal fun isWifiInterfaceName(name: String): Boolean {
    val normalized = name.lowercase()
    if (normalized.contains("p2p")) return false
    return normalized.startsWith("wlan") || normalized.startsWith("wifi") || isHotspotInterfaceName(normalized)
}

internal fun routePriority(interfaceName: String, hasWifiNetwork: Boolean, preferHotspot: Boolean): Int =
    if (preferHotspot) {
        when {
            isHotspotInterfaceName(interfaceName) -> 0
            !hasWifiNetwork -> 1
            else -> 2
        }
    } else {
        when {
            hasWifiNetwork -> 0
            !isHotspotInterfaceName(interfaceName) -> 1
            else -> 2
        }
    }

private fun findWifiDiscoveryRoutes(
    connectivityManager: ConnectivityManager,
    preferHotspot: Boolean,
): List<WifiDiscoveryRoute> {
    val routes = linkedMapOf<String, WifiDiscoveryRoute>()

    val networks = (listOfNotNull(connectivityManager.activeNetwork) + connectivityManager.allNetworks).distinct()
    val wifiNetwork = networks.firstOrNull { network ->
        connectivityManager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
    val linkProperties = wifiNetwork?.let(connectivityManager::getLinkProperties)
    val staInterfaceName = linkProperties?.interfaceName
    for (linkAddress in linkProperties?.linkAddresses.orEmpty()) {
        val local = linkAddress.address as? Inet4Address ?: continue
        val broadcast = ipv4DirectedBroadcast(local.address, linkAddress.prefixLength) ?: continue
        val iface = staInterfaceName ?: "wifi-network"
        routes["$iface/${local.hostAddress}"] = WifiDiscoveryRoute(
            localAddress = local,
            prefixLength = linkAddress.prefixLength,
            broadcastAddress = broadcast,
            interfaceName = iface,
            network = wifiNetwork,
        )
    }

    val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
    if (interfaces != null) {
        while (interfaces.hasMoreElements()) {
            val networkInterface = interfaces.nextElement()
            val name = networkInterface.name.orEmpty()
            if (!networkInterface.isUp || networkInterface.isLoopback || !isWifiInterfaceName(name)) continue
            networkInterface.interfaceAddresses.forEach { interfaceAddress ->
                val local = interfaceAddress.address as? Inet4Address ?: return@forEach
                val prefixLength = interfaceAddress.networkPrefixLength.toInt()
                val broadcast = ipv4DirectedBroadcast(local.address, prefixLength) ?: return@forEach
                val key = "$name/${local.hostAddress}"
                if (!routes.containsKey(key)) {
                    routes[key] = WifiDiscoveryRoute(
                        localAddress = local,
                        prefixLength = prefixLength,
                        broadcastAddress = broadcast,
                        interfaceName = name,
                        network = null,
                    )
                }
            }
        }
    }

    return routes.values.sortedWith(
        compareBy<WifiDiscoveryRoute> { route ->
            routePriority(route.interfaceName, route.network != null, preferHotspot)
        }.thenBy { route ->
            // Prefer non-STA interfaces (e.g. wlan1 SoftAP when wlan0 is STA) in hotspot mode.
            if (preferHotspot && staInterfaceName != null && route.interfaceName == staInterfaceName) 1 else 0
        },
    )
}

/** Finds ESP8266 boards on the phone's current LAN or hotspot without changing Wi-Fi networks. */
suspend fun discoverEspDevices(
    context: Context,
    timeoutMs: Int = 3_500,
    preferHotspot: Boolean = false,
): List<DiscoveredEspDevice> = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val routes = connectivityManager?.let { findWifiDiscoveryRoutes(it, preferHotspot) }.orEmpty()
    if (routes.isEmpty()) {
        error("Could not find the phone's Wi-Fi network interface. Connect to the controller's Wi-Fi or enable the phone hotspot, then scan again.")
    }
    val multicastLock = runCatching {
        wifiManager?.createMulticastLock("hyperflow:esp-discovery")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }.onFailure { HyperFlowDebugLog.add("Discovery", "Multicast lock unavailable (${it.javaClass.simpleName})") }
        .getOrNull()
    val startedAt = System.currentTimeMillis()
    val request = "HYPERFLOW_DISCOVER_V1".toByteArray(Charsets.US_ASCII)
    val devices = linkedMapOf<String, DiscoveredEspDevice>()
    var totalSent = 0
    var totalPackets = 0

    suspend fun scanRoute(route: WifiDiscoveryRoute, routeTimeoutMs: Int) {
        DatagramSocket(null).use { socket ->
            socket.broadcast = true
            socket.soTimeout = 200
            socket.bind(InetSocketAddress(route.localAddress, 0))
            runCatching { route.network?.bindSocket(socket) }
                .onFailure { HyperFlowDebugLog.add("Discovery", "Wi-Fi socket binding failed (${it.javaClass.simpleName}); using the bound Wi-Fi interface") }

            val broadcastTargets = buildList {
                add(route.broadcastAddress)
                if (route.network != null) {
                    add(InetAddress.getByName("255.255.255.255"))
                }
            }.distinct()

            HyperFlowDebugLog.add(
                "Discovery",
                "UDP scan started (interface=${route.interfaceName}, local=${route.localAddress.hostAddress}/${route.prefixLength}, " +
                    "broadcasts=${broadcastTargets.size}, timeoutMs=$routeTimeoutMs, multicastLock=${multicastLock?.isHeld == true})",
            )

            fun sendTo(address: InetAddress): Boolean = runCatching {
                socket.send(DatagramPacket(request, request.size, address, DISCOVERY_PORT))
                totalSent++
            }.isSuccess

            broadcastTargets.forEach { address ->
                currentCoroutineContext().ensureActive()
                if (!sendTo(address)) {
                    HyperFlowDebugLog.add("Discovery", "Broadcast send failed on ${route.interfaceName}")
                }
            }

            val routeDeadline = System.currentTimeMillis() + routeTimeoutMs
            val unicastTriggerAt = System.currentTimeMillis() + minOf(450L, routeTimeoutMs / 3L)
            var unicastSwept = false
            val buffer = ByteArray(512)

            suspend fun drainReceiveOnce() {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    totalPackets++
                    val json = JSONObject(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))
                    if (json.optString("protocol") != "HYPERFLOW_DEVICE_V1") return
                    val chipId = json.optString("chipId")
                    if (chipId.isNotBlank()) {
                        devices[chipId] = DiscoveredEspDevice(
                            chipId = chipId,
                            ipAddress = packet.address.hostAddress.orEmpty(),
                            deviceId = json.optString("deviceId"),
                            paired = json.optBoolean("paired"),
                            pairingReady = json.optBoolean("pairingReady"),
                            wifiNetwork = route.network,
                            localInterfaceAddress = route.localAddress,
                        )
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    // Keep listening until the scan window ends.
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Ignore unrelated LAN responses; never retain packet contents.
                }
            }

            while (System.currentTimeMillis() < routeDeadline) {
                currentCoroutineContext().ensureActive()
                if (!unicastSwept && devices.isEmpty() && System.currentTimeMillis() >= unicastTriggerAt) {
                    unicastSwept = true
                    val unicastTargets = ipv4SubnetProbeTargets(route.localAddress.address, route.prefixLength)
                    HyperFlowDebugLog.add(
                        "Discovery",
                        "No broadcast reply yet on ${route.interfaceName}; probing ${unicastTargets.size} subnet host(s)",
                    )
                    unicastTargets.forEachIndexed { idx, address ->
                        currentCoroutineContext().ensureActive()
                        sendTo(address)
                        if (idx % 32 == 31) delay(1L)
                    }
                    broadcastTargets.forEach { address ->
                        currentCoroutineContext().ensureActive()
                        sendTo(address)
                    }
                }
                drainReceiveOnce()
            }
        }
    }

    try {
        // In hotspot mode, scan non-STA/AP interfaces first (and avoid scanning a separate home STA
        // network when a dedicated hotspot/non-STA interface is active).
        val routesToScan = if (preferHotspot) {
            val hotspotCandidates = routes.filter { it.network == null }
            (if (hotspotCandidates.isNotEmpty()) hotspotCandidates else routes).take(3)
        } else {
            routes.take(1)
        }
        routesToScan.forEachIndexed { idx, route ->
            if (devices.isNotEmpty()) return@forEachIndexed
            val sliceTimeout = if (idx == 0) timeoutMs else minOf(2_000, timeoutMs)
            scanRoute(route, sliceTimeout)
        }
    } finally {
        if (multicastLock?.isHeld == true) runCatching { multicastLock.release() }
        HyperFlowDebugLog.add("Discovery", "UDP scan finished (sent=$totalSent, packets=$totalPackets, controllers=${devices.size}, elapsedMs=${System.currentTimeMillis() - startedAt})")
    }
    devices.values.toList()
}

private const val DISCOVERY_PORT = 45834

fun localDeviceRequest(
    ipAddress: String,
    path: String,
    method: String = "GET",
    body: String? = null,
    wifiNetwork: Network? = null,
    localInterfaceAddress: InetAddress? = null,
): String {
    val address = InetAddress.getByName(ipAddress)
    require(address.isSiteLocalAddress) { "Pairing is limited to an ESP8266 on the current local network." }
    val url = URL("http://$ipAddress$path")
    if (wifiNetwork == null && localInterfaceAddress != null) {
        return localSocketDeviceRequest(address, path, method, body, localInterfaceAddress)
    }
    val connection = (wifiNetwork?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Connection", "close")
        if (body != null) {
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        check(status in 200..299) { "ESP8266 setup request failed (HTTP $status)." }
        return response
    } finally {
        connection.disconnect()
    }
}

private fun localSocketDeviceRequest(
    address: InetAddress,
    path: String,
    method: String,
    body: String?,
    localInterfaceAddress: InetAddress,
): String = Socket().use { socket ->
    socket.bind(InetSocketAddress(localInterfaceAddress, 0))
    socket.connect(InetSocketAddress(address, 80), 10_000)
    socket.soTimeout = 15_000
    val bodyBytes = body.orEmpty().toByteArray(Charsets.UTF_8)
    val requestHeaders = buildString {
        append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
        append("Host: ").append(address.hostAddress).append("\r\n")
        append("Accept: application/json\r\n")
        append("Connection: close\r\n")
        if (body != null) {
            append("Content-Type: application/json\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
        }
        append("\r\n")
    }.toByteArray(Charsets.US_ASCII)
    socket.getOutputStream().apply {
        write(requestHeaders)
        if (bodyBytes.isNotEmpty()) write(bodyBytes)
        flush()
    }

    val input = socket.getInputStream().buffered()
    val statusLine = readHttpLine(input) ?: error("ESP8266 closed the local connection without an HTTP response.")
    val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
        ?: error("ESP8266 returned an invalid local HTTP response.")
    var contentLength: Int? = null
    var chunked = false
    while (true) {
        val header = readHttpLine(input) ?: error("ESP8266 returned incomplete HTTP headers.")
        if (header.isEmpty()) break
        val separator = header.indexOf(':')
        if (separator <= 0) continue
        when (header.substring(0, separator).trim().lowercase()) {
            "content-length" -> contentLength = header.substring(separator + 1).trim().toIntOrNull()
            "transfer-encoding" -> chunked = header.substring(separator + 1).contains("chunked", ignoreCase = true)
        }
    }
    require(!chunked) { "ESP8266 returned an unsupported chunked local response." }
    val responseBytes = ByteArrayOutputStream()
    if (contentLength != null) {
        require(contentLength in 0..65_536) { "ESP8266 returned an invalid local response length." }
        val buffer = ByteArray(1024)
        while (responseBytes.size() < contentLength) {
            val count = input.read(buffer, 0, minOf(buffer.size, contentLength - responseBytes.size()))
            if (count < 0) error("ESP8266 closed the local connection before sending its full response.")
            responseBytes.write(buffer, 0, count)
        }
    } else {
        responseBytes.write(input.readBytes())
    }
    check(statusCode in 200..299) { "ESP8266 setup request failed (HTTP $statusCode)." }
    responseBytes.toString(Charsets.UTF_8.name())
}

private fun readHttpLine(input: java.io.InputStream): String? {
    val bytes = ByteArrayOutputStream()
    while (true) {
        val next = input.read()
        if (next < 0) return if (bytes.size() == 0) null else bytes.toString(Charsets.US_ASCII.name())
        if (next == '\n'.code) return bytes.toString(Charsets.US_ASCII.name()).trimEnd('\r')
        bytes.write(next)
        if (bytes.size() > 8_192) error("ESP8266 returned an oversized local HTTP header.")
    }
}

data class UsbSerialInfo(
    val device: UsbDevice,
    val label: String,
    val vendorIdHex: String = formatUsbHex(device.vendorId),
    val productIdHex: String = formatUsbHex(device.productId),
    val portCount: Int = 1,
    val hasPermission: Boolean = false,
)

internal fun formatUsbHex(value: Int): String = "0x%04X".format(value)

internal fun usbChipsetDisplayName(vendorId: Int, productId: Int, productName: String? = null): String = when {
    vendorId == 0x1A86 && (productId == 0x7523 || productId == 0x5523) -> "CH340 USB-Serial"
    vendorId == 0x1A86 -> "WCH USB-Serial"
    vendorId == 0x10C4 -> "CP210x USB-UART"
    vendorId == 0x0403 -> "FTDI USB-Serial"
    vendorId == 0x067B -> "PL2303 USB-Serial"
    !productName.isNullOrBlank() -> productName.trim()
    else -> "USB Serial Adapter"
}

fun supportedUsbSerialDevices(context: Context): List<UsbSerialInfo> {
    val appContext = context.applicationContext
    val manager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
    val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager)
    return drivers.map { driver ->
        val dev = driver.device
        val vid = formatUsbHex(dev.vendorId)
        val pid = formatUsbHex(dev.productId)
        val chipName = usbChipsetDisplayName(dev.vendorId, dev.productId, dev.productName)
        val ports = driver.ports.size
        val portWord = if (ports == 1) "serial port" else "serial ports"
        UsbSerialInfo(
            device = dev,
            label = "$chipName ($vid:$pid) · $ports $portWord",
            vendorIdHex = vid,
            productIdHex = pid,
            portCount = ports,
            hasPermission = manager.hasPermission(dev),
        )
    }
}

fun hasUsbPermission(context: Context, device: UsbDevice): Boolean {
    val manager = context.applicationContext.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
    return manager.hasPermission(device)
}

private const val USB_PERMISSION_ACTION = "com.hyper.flow.USB_SERIAL_PERMISSION"

/**
 * Requests Android USB host permission using an application-scoped BroadcastReceiver and a
 * mutable PendingIntent on Android 12+ (API 31+) so the system can attach EXTRA_PERMISSION_GRANTED
 * and EXTRA_DEVICE.
 */
suspend fun requestUsbPermission(context: Context, device: UsbDevice): Boolean {
    val appContext = context.applicationContext
    val manager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
        ?: error("USB Host service is unavailable on this device.")
    if (manager.hasPermission(device)) return true

    return try {
        withTimeout(45_000L) {
            suspendCancellableCoroutine { continuation ->
                val completed = AtomicBoolean(false)
                lateinit var receiver: BroadcastReceiver
                fun finish(action: () -> Unit) {
                    if (completed.compareAndSet(false, true)) {
                        runCatching { appContext.unregisterReceiver(receiver) }
                        if (continuation.isActive) action()
                    }
                }

                receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        when (intent?.action) {
                            USB_PERMISSION_ACTION -> {
                                val target = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                                if (target != null && target.deviceId != device.deviceId) return
                                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                                    manager.hasPermission(device)
                                finish { continuation.resume(granted) }
                            }
                            UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                                val detached = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                                if (detached != null && detached.deviceId == device.deviceId) {
                                    finish {
                                        continuation.resumeWithException(
                                            IllegalStateException("USB adapter was disconnected before permission was granted."),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val filter = IntentFilter().apply {
                    addAction(USB_PERMISSION_ACTION)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                }
                ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                continuation.invokeOnCancellation {
                    if (completed.compareAndSet(false, true)) {
                        runCatching { appContext.unregisterReceiver(receiver) }
                    }
                }

                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val permissionIntent = Intent(USB_PERMISSION_ACTION).setPackage(appContext.packageName)
                val pending = PendingIntent.getBroadcast(appContext, device.deviceId, permissionIntent, flags)
                manager.requestPermission(device, pending)
            }
        }
    } catch (_: TimeoutCancellationException) {
        error("Timed out waiting for Android USB permission. Tap Allow on the USB prompt and try again.")
    }
}

private const val USB_BAUD_RATE = 115_200
private const val USB_INITIAL_SETTLE_MS = 200L
private const val USB_BOOT_SETTLE_MS = 650L
private const val USB_REOPEN_SETTLE_MS = 250L
private const val USB_RTS_RESET_PULSE_MS = 100L
private const val USB_WRITE_TIMEOUT_MS = 2_000
private const val USB_WRITE_CHUNK_BYTES = 64
private const val USB_WRITE_CHUNK_PACING_MS = 12L
// Firmware prioritizes incoming serial bytes immediately; probe concisely (~3.7 s per pass),
// then reopen USB or pulse non-bootloader RTS reset cleanly on 0 rxBytes.
private const val USB_PING_ATTEMPTS = 4
private const val USB_PING_WAIT_NS = 900_000_000L
private const val USB_ACK_TIMEOUT_NS = 12_000_000_000L
// USB commands may arrive while the firmware finishes a bounded HTTPS request.
private const val USB_WIFI_UPDATE_ACK_TIMEOUT_NS = 30_000_000_000L
private const val USB_STATUS_TIMEOUT_NS = 12_000_000_000L

internal enum class UsbHandshakeRecoveryAction {
    REOPEN_SESSION,
    PULSE_RTS_RESET,
    FAIL,
}

internal fun decideUsbHandshakeRecovery(
    passIndex: Int,
    sawBootloader: Boolean,
    sawOlderHyperFlowFirmware: Boolean,
    totalRxBytes: Int,
    allowResetRecovery: Boolean,
): UsbHandshakeRecoveryAction = when {
    sawBootloader || sawOlderHyperFlowFirmware || totalRxBytes > 0 -> UsbHandshakeRecoveryAction.FAIL
    passIndex == 0 -> UsbHandshakeRecoveryAction.REOPEN_SESSION
    passIndex == 1 && allowResetRecovery -> UsbHandshakeRecoveryAction.PULSE_RTS_RESET
    else -> UsbHandshakeRecoveryAction.FAIL
}

internal fun usbHandshakeFailureReason(
    sawBootloader: Boolean,
    sawOlderHyperFlowFirmware: Boolean,
    totalRxBytes: Int,
): String = when {
    sawBootloader -> "ESP8266 booted into flash bootloader mode (GPIO0 LOW). Disconnect/reconnect the USB OTG cable (ensure the FLASH button is not held) and retry."
    sawOlderHyperFlowFirmware -> "This ESP8266 is running an older HyperFlow firmware without the required USB provisioning protocol. Flash the latest HyperFlow ESP8266 firmware, then retry. No Wi-Fi or device credentials were sent."
    totalRxBytes == 0 -> "No serial response arrived from the ESP8266. Check that HyperFlow firmware is installed, the board is powered, and the OTG cable supports data."
    else -> "Serial data arrived, but the ESP8266 did not identify itself as HyperFlow protocol v1. Flash the latest HyperFlow ESP8266 firmware and retry. No credentials were sent."
}

internal fun supportsUsbProvisioningProtocol(version: Int?): Boolean = version == 1

private fun safeUsbLog(message: String) {
    HyperFlowDebugLog.add("USB", message)
}

private suspend fun writeChunked(port: UsbSerialPort, payloadBytes: ByteArray) {
    val chunks = splitSerialChunks(payloadBytes, USB_WRITE_CHUNK_BYTES)
    chunks.forEachIndexed { idx, chunk ->
        currentCoroutineContext().ensureActive()
        port.write(chunk, USB_WRITE_TIMEOUT_MS)
        if (idx < chunks.lastIndex) {
            delay(USB_WRITE_CHUNK_PACING_MS)
        }
    }
}

private data class HandshakeAttemptResult(
    val confirmed: Boolean,
    val sawBootloader: Boolean,
    val sawOlderHyperFlowFirmware: Boolean,
    val totalRxBytes: Int,
)

/**
 * Requires the current HyperFlow USB protocol handshake before transmitting sensitive
 * credentials. A legacy boot banner only proves that some HyperFlow firmware is running; it
 * does not prove that it understands the current provisioning command.
 */
private suspend fun attemptEsp8266Handshake(port: UsbSerialPort, onStage: (String) -> Unit): HandshakeAttemptResult {
    onStage("Verifying ESP8266 serial handshake")
    val framer = SerialLineBuffer()
    val readBuf = ByteArray(256)
    var totalRxBytes = 0
    var sawBootloader = false
    var sawOlderHyperFlowFirmware = false

    fun processBytes(count: Int): Boolean {
        totalRxBytes += count
        for (line in framer.append(readBuf, count)) {
            when (classifyHandshakeLine(line)) {
                EspHandshakeSignal.PONG_CONFIRMED -> {
                    val pong = parseEspPongLine(line)
                    safeUsbLog("ESP8266 pong received: fw=${pong?.firmwareVersion} chip=${pong?.chipId}")
                    return true
                }
                EspHandshakeSignal.LEGACY_FIRMWARE_CONFIRMED -> sawOlderHyperFlowFirmware = true
                EspHandshakeSignal.BOOTLOADER_MODE -> sawBootloader = true
                EspHandshakeSignal.NONE -> Unit
            }
        }
        return false
    }

    // Drain any immediately queued boot/noise bytes before sending the first ping.
    val drainUntil = System.nanoTime() + 120_000_000L
    while (System.nanoTime() < drainUntil) {
        currentCoroutineContext().ensureActive()
        val count = port.read(readBuf, 50)
        if (count > 0 && processBytes(count)) {
            return HandshakeAttemptResult(true, sawBootloader, sawOlderHyperFlowFirmware, totalRxBytes)
        }
    }

    // Prefix the first ping with '\n' to flush any partial noise accumulated during CH340 baud init.
    val firstPingBytes = "\n{\"action\":\"ping\"}\n".toByteArray(Charsets.UTF_8)
    val pingBytes = "{\"action\":\"ping\"}\n".toByteArray(Charsets.UTF_8)
    repeat(USB_PING_ATTEMPTS) { attempt ->
        currentCoroutineContext().ensureActive()
        writeChunked(port, if (attempt == 0) firstPingBytes else pingBytes)
        safeUsbLog("Sent ESP8266 ping attempt ${attempt + 1}/$USB_PING_ATTEMPTS")

        val deadline = System.nanoTime() + USB_PING_WAIT_NS
        while (System.nanoTime() < deadline) {
            currentCoroutineContext().ensureActive()
            val count = port.read(readBuf, 120)
            if (count > 0 && processBytes(count)) {
                return HandshakeAttemptResult(true, sawBootloader, sawOlderHyperFlowFirmware, totalRxBytes)
            }
        }
    }

    return HandshakeAttemptResult(false, sawBootloader, sawOlderHyperFlowFirmware, totalRxBytes)
}

private suspend fun pulseNonBootloaderReset(port: UsbSerialPort) {
    // Keep DTR=false (GPIO0 HIGH) while briefly asserting RTS (RST LOW) so standard NodeMCU/CH340
    // auto-reset circuits perform a normal firmware reboot without entering flash bootloader mode.
    runCatching { port.dtr = false }
    runCatching { port.rts = true }
    delay(USB_RTS_RESET_PULSE_MS)
    runCatching { port.rts = false }
    delay(USB_BOOT_SETTLE_MS)
}

private suspend fun <T> withUsbSerialSession(
    context: Context,
    device: UsbDevice,
    portIndex: Int,
    settleMs: Long,
    requireHandshake: Boolean,
    allowResetRecovery: Boolean = false,
    onStage: (String) -> Unit,
    block: suspend (UsbSerialPort) -> T,
): T = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val manager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
        ?: error("USB Host service is unavailable on this device.")
    val driver = UsbSerialProber.getDefaultProber().findAllDrivers(manager)
        .firstOrNull { it.device.deviceId == device.deviceId }
        ?: error("No supported USB serial driver was found. Check OTG support and the USB-UART adapter.")

    currentCoroutineContext().ensureActive()
    if (!manager.hasPermission(device)) {
        onStage("Requesting USB permission")
        if (!requestUsbPermission(appContext, device)) {
            error("USB permission was denied. Grant USB permission and retry.")
        }
    }

    currentCoroutineContext().ensureActive()
    val port = driver.ports.getOrNull(portIndex)
        ?: error("Selected USB serial port ($portIndex) is not available on this adapter.")

    val vid = formatUsbHex(device.vendorId)
    val pid = formatUsbHex(device.productId)

    fun openPort(): android.hardware.usb.UsbDeviceConnection {
        onStage("Opening USB serial port (115200 baud)")
        val conn = manager.openDevice(device)
            ?: error("Android could not open the USB adapter ($vid:$pid). Reconnect the OTG cable and retry.")
        try {
            port.open(conn)
            port.setParameters(USB_BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            // Explicitly release DTR and RTS so CH340 auto-reset circuits do not hold ESP8266 in
            // RESET or GPIO0 flash bootloader mode.
            runCatching { port.dtr = false }
                .onFailure { safeUsbLog("Could not clear DTR on $vid:$pid: ${it.javaClass.simpleName}") }
            runCatching { port.rts = false }
                .onFailure { safeUsbLog("Could not clear RTS on $vid:$pid: ${it.javaClass.simpleName}") }
            runCatching { port.purgeHwBuffers(true, true) }
            safeUsbLog("Opened $vid:$pid port=$portIndex at $USB_BAUD_RATE 8N1 (DTR=false, RTS=false)")
            return conn
        } catch (t: Throwable) {
            runCatching { port.close() }
            runCatching { conn.close() }
            throw t
        }
    }

    var connection = openPort()
    try {
        if (settleMs > 0L) {
            delay(settleMs)
            currentCoroutineContext().ensureActive()
        }

        if (requireHandshake) {
            var passIndex = 0
            while (true) {
                val result = attemptEsp8266Handshake(port, onStage)
                if (result.confirmed) break

                when (
                    decideUsbHandshakeRecovery(
                        passIndex = passIndex,
                        sawBootloader = result.sawBootloader,
                        sawOlderHyperFlowFirmware = result.sawOlderHyperFlowFirmware,
                        totalRxBytes = result.totalRxBytes,
                        allowResetRecovery = allowResetRecovery,
                    )
                ) {
                    UsbHandshakeRecoveryAction.REOPEN_SESSION -> {
                        safeUsbLog("ESP8266 handshake returned 0 bytes; reopening USB serial session")
                        onStage("Reopening USB serial port")
                        runCatching { port.close() }
                        runCatching { connection.close() }
                        delay(250L)
                        currentCoroutineContext().ensureActive()
                        connection = openPort()
                        delay(USB_REOPEN_SETTLE_MS)
                        currentCoroutineContext().ensureActive()
                    }
                    UsbHandshakeRecoveryAction.PULSE_RTS_RESET -> {
                        safeUsbLog("ESP8266 still silent after USB reopen; pulsing non-bootloader RTS reset")
                        onStage("Resetting ESP8266 serial interface")
                        pulseNonBootloaderReset(port)
                        currentCoroutineContext().ensureActive()
                    }
                    UsbHandshakeRecoveryAction.FAIL -> {
                        safeUsbLog("ESP8266 handshake failed: rxBytes=${result.totalRxBytes} bootloader=${result.sawBootloader}")
                        error(
                            usbHandshakeFailureReason(
                                result.sawBootloader,
                                result.sawOlderHyperFlowFirmware,
                                result.totalRxBytes,
                            ),
                        )
                    }
                }
                passIndex++
            }
        }

        block(port)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (io: IOException) {
        safeUsbLog("USB serial I/O failure on $vid:$pid port=$portIndex: ${io.javaClass.simpleName}")
        error("USB serial connection was interrupted (${io.message ?: "I/O error"}). Check the OTG cable and retry.")
    } finally {
        runCatching { port.close() }
        runCatching { connection.close() }
        safeUsbLog("Closed USB serial session for $vid:$pid port=$portIndex")
    }
}

private suspend fun <T> readSerialLinesUntil(
    port: UsbSerialPort,
    timeoutNs: Long,
    timeoutMessage: (rxBytes: Int, linesSeen: Int) -> String,
    parser: (String) -> T?,
    lineObserver: (String) -> Unit = {},
): T {
    val buffer = ByteArray(256)
    val framer = SerialLineBuffer()
    val deadline = System.nanoTime() + timeoutNs
    var totalRxBytes = 0
    var linesSeen = 0
    while (System.nanoTime() < deadline) {
        currentCoroutineContext().ensureActive()
        val count = port.read(buffer, 200)
        if (count <= 0) continue
        totalRxBytes += count
        for (message in framer.append(buffer, count)) {
            linesSeen++
            lineObserver(message)
            val parsed = parser(message)
            if (parsed != null) {
                safeUsbLog("Expected serial response matched (${message.length} characters)")
                return parsed
            }
            safeUsbLog("Ignored serial line (${message.length} characters; json=${message.startsWith("{")})")
        }
    }
    safeUsbLog("Serial read timed out: rxBytes=$totalRxBytes linesSeen=$linesSeen")
    error(timeoutMessage(totalRxBytes, linesSeen))
}

/**
 * Uses the exact newline-delimited JSON provision command and ACK protocol defined in
 * firmware/esp8266/src/main.cpp and tools/provision_esp8266.py.
 */
suspend fun provisionUsb(
    context: Context,
    device: UsbDevice,
    input: ProvisioningInput,
    portIndex: Int = 0,
    onStage: (String) -> Unit,
): String = withUsbSerialSession(
    context = context,
    device = device,
    portIndex = portIndex,
    settleMs = USB_INITIAL_SETTLE_MS,
    requireHandshake = true,
    allowResetRecovery = true,
    onStage = onStage,
) { port ->
    onStage("Sending configuration over USB")
    val payloadBytes = (input.serialLine() + "\n").toByteArray(Charsets.UTF_8)
    check(payloadBytes.size <= 1800) { "Provisioning configuration exceeds controller serial buffer limit." }
    safeUsbLog("Writing provision payload (${payloadBytes.size} bytes in $USB_WRITE_CHUNK_BYTES-byte chunks)")
    writeChunked(port, payloadBytes)

    onStage("Waiting for ESP8266 confirmation")
    readSerialLinesUntil(
        port = port,
        timeoutNs = USB_ACK_TIMEOUT_NS,
        timeoutMessage = { rxBytes, linesSeen ->
            if (rxBytes == 0) {
                "Configuration sent (${payloadBytes.size} bytes), but 0 response bytes arrived from ESP8266. Reflash the latest HyperFlow firmware and retry."
            } else {
                "Configuration sent (${payloadBytes.size} bytes); ESP8266 returned $rxBytes byte(s) ($linesSeen line(s)) without a 'Provisioning saved' confirmation. Flash the latest HyperFlow firmware and retry."
            }
        },
        parser = ::serialProvisioningAck,
    ).also {
        safeUsbLog("Received ESP8266 provision ACK")
    }
}

/**
 * Updates only the 2.4 GHz Wi-Fi SSID and password on an already-provisioned ESP8266 via
 * action="updateWifi", preserving its existing deviceId, deviceToken, and tank calibration.
 */
suspend fun updateWifiOverUsb(
    context: Context,
    device: UsbDevice,
    input: WifiUpdateInput,
    portIndex: Int = 0,
    onStage: (String) -> Unit,
): String {
    val ack = try {
        withUsbSerialSession(
            context = context,
            device = device,
            portIndex = portIndex,
            settleMs = USB_INITIAL_SETTLE_MS,
            requireHandshake = true,
            allowResetRecovery = true,
            onStage = onStage,
        ) { port ->
            onStage("Updating Wi-Fi credentials over USB")
            val payloadBytes = (input.serialLine() + "\n").toByteArray(Charsets.UTF_8)
            check(payloadBytes.size <= 1800) { "Wi-Fi update payload exceeds controller serial buffer limit." }
            safeUsbLog("Writing updateWifi payload (${payloadBytes.size} bytes in $USB_WRITE_CHUNK_BYTES-byte chunks)")
            writeChunked(port, payloadBytes)

            onStage("Waiting for ESP8266 confirmation")
            readSerialLinesUntil(
                port = port,
                timeoutNs = USB_WIFI_UPDATE_ACK_TIMEOUT_NS,
                timeoutMessage = { rxBytes, linesSeen ->
                    if (rxBytes == 0) {
                        "Wi-Fi update sent (${payloadBytes.size} bytes), but 0 response bytes arrived from ESP8266."
                    } else {
                        "Wi-Fi update sent (${payloadBytes.size} bytes); received $rxBytes byte(s) ($linesSeen line(s)) without 'Wi-Fi updated' confirmation."
                    }
                },
                parser = ::serialWifiUpdateAck,
                lineObserver = { line -> safeUsbLog("Wi-Fi update serial line: ${classifyWifiUpdateSerialLine(line)}") },
            ).also {
                safeUsbLog("Received ESP8266 Wi-Fi update ACK")
            }
        }
    } catch (writeFailure: IllegalStateException) {
        val failureMessage = writeFailure.message.orEmpty()
        if (!failureMessage.startsWith("Wi-Fi update sent (")) throw writeFailure

        // A successful update reboots immediately after writing its ACK. If Android misses that
        // final serial line, verify the persisted settings after the controller restarts.
        onStage("Verifying Wi-Fi settings saved on controller")
        safeUsbLog("Wi-Fi update ACK missing; reconnecting to verify persisted configuration")
        val status = try {
            queryEspWifiStatusOverUsb(context, device, portIndex) { stage -> onStage(stage) }
        } catch (verificationFailure: Throwable) {
            if (verificationFailure is CancellationException) throw verificationFailure
            throw IllegalStateException(
                "$failureMessage Post-update USB readback failed: ${verificationFailure.message ?: "no status response"}",
                writeFailure,
            )
        }

        val deviceMatches = input.expectedDeviceId.isNullOrBlank() || input.expectedDeviceId == status.deviceId
        if (status.provisioned && status.ssid == input.ssid && deviceMatches) {
            safeUsbLog("Wi-Fi update confirmed by post-restart readback (deviceIdMatched=$deviceMatches)")
            "Wi-Fi settings saved and verified after controller restart. Device: ${status.deviceId}."
        } else {
            val reason = when {
                !status.provisioned -> "the controller reports that it is not provisioned"
                !deviceMatches -> "the connected controller identity changed or did not match"
                else -> "the controller still reports its previous Wi-Fi network"
            }
            throw IllegalStateException("$failureMessage USB readback shows $reason; Wi-Fi update was not verified.", writeFailure)
        }
    }
    return ack
}

/** Classifies firmware output without copying Wi-Fi names, credentials, or tokens into debug logs. */
internal fun classifyWifiUpdateSerialLine(line: String): String = when {
    line.contains("Wi-Fi updated") -> "wifi_update_ack"
    line.contains("Wi-Fi update rejected") -> "wifi_update_rejected"
    line.contains("Wi-Fi update failed") -> "wifi_update_failed"
    line.contains("Provisioning rejected") -> "provisioning_rejected"
    line.contains("Provisioning failed") -> "provisioning_failed"
    line.startsWith("HyperFlow Wi-Fi: state=") -> "wifi_state_change"
    line.startsWith("HyperFlow Cloud:") -> "cloud_state_change"
    line.contains("Restarting controller") -> "controller_restart"
    line.startsWith("{") -> "json_response"
    else -> "firmware_output"
}

/**
 * Queries real non-sensitive Wi-Fi & backend authentication status directly from the ESP8266
 * over USB serial (action="wifiStatus"). Never exposes passwords or device tokens.
 */
suspend fun queryEspWifiStatusOverUsb(
    context: Context,
    device: UsbDevice,
    portIndex: Int = 0,
    onStage: (String) -> Unit = {},
): EspUsbWifiStatus = withUsbSerialSession(
    context = context,
    device = device,
    portIndex = portIndex,
    settleMs = USB_INITIAL_SETTLE_MS,
    requireHandshake = true,
    allowResetRecovery = true,
    onStage = onStage,
) { port ->
    onStage("Reading ESP8266 Wi-Fi status")
    val queryBytes = "{\"action\":\"wifiStatus\"}\n".toByteArray(Charsets.UTF_8)
    writeChunked(port, queryBytes)
    safeUsbLog("Sent wifiStatus query")
    readSerialLinesUntil(
        port = port,
        timeoutNs = USB_STATUS_TIMEOUT_NS,
        timeoutMessage = { rxBytes, _ ->
            if (rxBytes == 0) {
                "ESP8266 did not answer wifiStatus (0 bytes). Flash the latest HyperFlow firmware and retry."
            } else {
                "ESP8266 replied ($rxBytes bytes) without wifiStatus JSON. Flash the latest HyperFlow firmware to enable USB Wi-Fi status checks."
            }
        },
        parser = ::parseEspWifiStatusLine,
    ).also { status ->
        safeUsbLog(
            "Wi-Fi status: state=${status.wifiState.wireCode} provisioned=${status.provisioned} " +
                "backendAuthenticated=${status.backendAuthenticated} timeSynced=${status.timeSynced} " +
                "telemetry=${status.telemetryState} telemetryHttp=${status.lastTelemetryHttpStatus} " +
                "sslErr=${status.lastSslErrorCode} checks=${status.telemetryChecks} attempts=${status.telemetryAttempts} " +
                "wifiRaw=${status.wifiRawStatus} disconnectReason=${status.wifiDisconnectReason} " +
                "rssi=${status.rssi ?: "unknown"} firmware=${status.firmwareVersion}",
        )
    }
}
