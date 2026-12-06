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
import android.os.Build
import android.util.Log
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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val USB_LOG_TAG = "HyperFlowUSB"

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
)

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
            } else if (ch != '\r' && current.length < maxLineLength) {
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

fun isRecentHeartbeat(lastSeenMs: Long?, nowMs: Long, timeoutMs: Long = 20_000L): Boolean =
    lastSeenMs != null && nowMs >= lastSeenMs && nowMs - lastSeenMs <= timeoutMs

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
)

/** Finds ESP8266 boards on the phone's current LAN without changing Wi-Fi networks. */
suspend fun discoverEspDevices(timeoutMs: Int = 2_500): List<DiscoveredEspDevice> = withContext(Dispatchers.IO) {
    val request = "HYPERFLOW_DISCOVER_V1".toByteArray(Charsets.US_ASCII)
    val devices = linkedMapOf<String, DiscoveredEspDevice>()
    DatagramSocket().use { socket ->
        socket.broadcast = true
        socket.soTimeout = 150
        val targets = linkedSetOf(InetAddress.getByName("255.255.255.255"))
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val network = interfaces.nextElement()
                if (!network.isUp || network.isLoopback) continue
                network.interfaceAddresses.mapNotNullTo(targets) { it.broadcast }
            }
        }
        targets.forEach { address ->
            currentCoroutineContext().ensureActive()
            runCatching {
                socket.send(DatagramPacket(request, request.size, address, DISCOVERY_PORT))
            }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        val buffer = ByteArray(512)
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                val json = JSONObject(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))
                if (json.optString("protocol") != "HYPERFLOW_DEVICE_V1") continue
                val chipId = json.optString("chipId")
                if (chipId.isNotBlank()) {
                    devices[chipId] = DiscoveredEspDevice(
                        chipId = chipId,
                        ipAddress = packet.address.hostAddress.orEmpty(),
                        deviceId = json.optString("deviceId"),
                        paired = json.optBoolean("paired"),
                        pairingReady = json.optBoolean("pairingReady"),
                    )
                }
            } catch (_: java.net.SocketTimeoutException) {
                // Keep listening until the scan window ends.
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Ignore unrelated LAN broadcast responses.
            }
        }
    }
    devices.values.toList()
}

private const val DISCOVERY_PORT = 45834

fun localDeviceRequest(ipAddress: String, path: String, method: String = "GET", body: String? = null): String {
    val address = InetAddress.getByName(ipAddress)
    require(address.isSiteLocalAddress) { "Pairing is limited to an ESP8266 on the current local network." }
    val connection = URL("http://$ipAddress$path").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 3_000
        connection.readTimeout = 3_000
        connection.setRequestProperty("Accept", "application/json")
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
private const val USB_BOOT_SETTLE_MS = 1_800L
private const val USB_WRITE_TIMEOUT_MS = 2_000
private const val USB_WRITE_CHUNK_BYTES = 64
private const val USB_WRITE_CHUNK_PACING_MS = 12L
private const val USB_PING_ATTEMPTS = 3
private const val USB_PING_WAIT_NS = 1_400_000_000L
private const val USB_ACK_TIMEOUT_NS = 15_000_000_000L
private const val USB_STATUS_TIMEOUT_NS = 8_000_000_000L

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
    runCatching { Log.i(USB_LOG_TAG, message) }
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

/**
 * Requires the current HyperFlow USB protocol handshake before transmitting sensitive
 * credentials. A legacy boot banner only proves that some HyperFlow firmware is running; it
 * does not prove that it understands the current provisioning command.
 */
private suspend fun verifyEsp8266Responsive(port: UsbSerialPort, onStage: (String) -> Unit) {
    onStage("Verifying ESP8266 serial handshake")
    val framer = SerialLineBuffer()
    val readBuf = ByteArray(256)
    var totalRxBytes = 0
    var sawBootloader = false
    var sawOlderHyperFlowFirmware = false

    // Drain boot output. A banner alone is not enough: old firmware may not understand USB setup.
    val drainUntil = System.nanoTime() + 400_000_000L
    while (System.nanoTime() < drainUntil) {
        currentCoroutineContext().ensureActive()
        val count = port.read(readBuf, 80)
        if (count <= 0) continue
        totalRxBytes += count
        for (line in framer.append(readBuf, count)) {
            when (classifyHandshakeLine(line)) {
                EspHandshakeSignal.PONG_CONFIRMED -> {
                    val pong = parseEspPongLine(line)
                    safeUsbLog("ESP8266 pong received during boot drain: fw=${pong?.firmwareVersion} chip=${pong?.chipId}")
                    return
                }
                EspHandshakeSignal.LEGACY_FIRMWARE_CONFIRMED -> sawOlderHyperFlowFirmware = true
                EspHandshakeSignal.BOOTLOADER_MODE -> sawBootloader = true
                EspHandshakeSignal.NONE -> Unit
            }
        }
    }

    val pingBytes = "{\"action\":\"ping\"}\n".toByteArray(Charsets.UTF_8)
    repeat(USB_PING_ATTEMPTS) { attempt ->
        currentCoroutineContext().ensureActive()
        framer.clear()
        writeChunked(port, pingBytes)
        safeUsbLog("Sent ESP8266 ping attempt ${attempt + 1}/$USB_PING_ATTEMPTS")

        val deadline = System.nanoTime() + USB_PING_WAIT_NS
        while (System.nanoTime() < deadline) {
            currentCoroutineContext().ensureActive()
            val count = port.read(readBuf, 120)
            if (count <= 0) continue
            totalRxBytes += count
            for (line in framer.append(readBuf, count)) {
                when (classifyHandshakeLine(line)) {
                    EspHandshakeSignal.PONG_CONFIRMED -> {
                        val pong = parseEspPongLine(line)
                        safeUsbLog("ESP8266 pong received: fw=${pong?.firmwareVersion} chip=${pong?.chipId}")
                        return
                    }
                    EspHandshakeSignal.LEGACY_FIRMWARE_CONFIRMED -> {
                        sawOlderHyperFlowFirmware = true
                    }
                    EspHandshakeSignal.BOOTLOADER_MODE -> sawBootloader = true
                    EspHandshakeSignal.NONE -> Unit
                }
            }
        }
    }

    safeUsbLog("ESP8266 handshake failed: rxBytes=$totalRxBytes bootloader=$sawBootloader")
    error(usbHandshakeFailureReason(sawBootloader, sawOlderHyperFlowFirmware, totalRxBytes))
}

private suspend fun <T> withUsbSerialSession(
    context: Context,
    device: UsbDevice,
    portIndex: Int,
    settleMs: Long,
    requireHandshake: Boolean,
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
    onStage("Opening USB serial port (115200 baud)")
    val connection = manager.openDevice(device)
        ?: error("Android could not open the USB adapter ($vid:$pid). Reconnect the OTG cable and retry.")

    try {
        port.open(connection)
        port.setParameters(USB_BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        // Explicitly release DTR and RTS so CH340 auto-reset circuits do not hold ESP8266 in
        // RESET or GPIO0 flash bootloader mode.
        runCatching { port.dtr = false }
        runCatching { port.rts = false }
        runCatching { port.purgeHwBuffers(true, true) }
        safeUsbLog("Opened $vid:$pid port=$portIndex at $USB_BAUD_RATE 8N1 (DTR=false, RTS=false)")

        if (settleMs > 0L) {
            delay(settleMs)
            currentCoroutineContext().ensureActive()
        }

        if (requireHandshake) {
            verifyEsp8266Responsive(port, onStage)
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
            parser(message)?.let { return it }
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
    settleMs = USB_BOOT_SETTLE_MS,
    requireHandshake = true,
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
): String = withUsbSerialSession(
    context = context,
    device = device,
    portIndex = portIndex,
    settleMs = USB_BOOT_SETTLE_MS,
    requireHandshake = true,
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
        timeoutNs = USB_ACK_TIMEOUT_NS,
        timeoutMessage = { rxBytes, linesSeen ->
            if (rxBytes == 0) {
                "Wi-Fi update sent (${payloadBytes.size} bytes), but 0 response bytes arrived from ESP8266. Ensure the latest HyperFlow firmware is flashed and retry."
            } else {
                "Wi-Fi update sent (${payloadBytes.size} bytes); received $rxBytes byte(s) ($linesSeen line(s)) without 'Wi-Fi updated' confirmation. Flash the latest HyperFlow firmware and retry."
            }
        },
        parser = ::serialWifiUpdateAck,
    ).also {
        safeUsbLog("Received ESP8266 Wi-Fi update ACK")
    }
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
    settleMs = USB_BOOT_SETTLE_MS,
    requireHandshake = true,
    onStage = onStage,
) { port ->
    onStage("Reading ESP8266 Wi-Fi status")
    val queryBytes = "{\"action\":\"wifiStatus\"}\n".toByteArray(Charsets.UTF_8)
    writeChunked(port, queryBytes)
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
    )
}
