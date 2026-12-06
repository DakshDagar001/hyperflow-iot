package com.hyper.flow.device

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.annotation.SuppressLint
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.annotation.RequiresApi
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.security.SecureRandom
import java.util.Base64
import kotlin.coroutines.resume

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
) {
    fun serialLine(): String = JSONObject()
        .put("action", "provision").put("ssid", ssid).put("password", password)
        .put("deviceId", deviceId).put("deviceToken", deviceToken).put("setupSecret", nextSetupSecret)
        .put("emptyDistanceCm", emptyCm).put("fullDistanceCm", fullCm).put("tankHeightCm", heightCm).toString()

    fun wirelessBody(): String = JSONObject()
        .put("setupSecret", setupSecret).put("nextSetupSecret", nextSetupSecret)
        .put("ssid", ssid).put("password", password).put("deviceId", deviceId).put("deviceToken", deviceToken)
        .put("emptyDistanceCm", emptyCm).put("fullDistanceCm", fullCm).put("tankHeightCm", heightCm).toString()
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

fun newSetupSecret(): String = ByteArray(24).also { SecureRandom().nextBytes(it) }
    .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

data class WifiLease(val network: Network, val manager: ConnectivityManager, val callback: ConnectivityManager.NetworkCallback) : AutoCloseable {
    override fun close() { runCatching { manager.unregisterNetworkCallback(callback) } }
}

/** Requests the exact user-supplied WPA2 setup network without changing the process default route. */
@RequiresApi(29)
@SuppressLint("MissingPermission")
suspend fun connectToSetupWifi(context: Context, ssid: String, password: String): WifiLease {
    require(Build.VERSION.SDK_INT >= 29) { "Automatic Wi-Fi setup requires Android 10 or newer." }
    val specifier = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(password).build()
    val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build()
    val manager = context.getSystemService(ConnectivityManager::class.java)
    return withTimeout(45_000) {
        suspendCancellableCoroutine { continuation ->
            lateinit var callback: ConnectivityManager.NetworkCallback
            callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (continuation.isActive) continuation.resume(WifiLease(network, manager, callback))
                }
                override fun onUnavailable() { if (continuation.isActive) continuation.resumeWith(Result.failure(IllegalStateException("Android did not approve or could not join the setup network."))) }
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
    } finally { connection.disconnect() }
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
        targets.forEach { address -> runCatching {
            socket.send(DatagramPacket(request, request.size, address, DISCOVERY_PORT))
        } }
        val deadline = System.currentTimeMillis() + timeoutMs
        val buffer = ByteArray(512)
        while (System.currentTimeMillis() < deadline) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                val json = JSONObject(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))
                if (json.optString("protocol") != "HYPERFLOW_DEVICE_V1") continue
                val chipId = json.optString("chipId")
                if (chipId.isNotBlank()) devices[chipId] = DiscoveredEspDevice(
                    chipId = chipId,
                    ipAddress = packet.address.hostAddress.orEmpty(),
                    deviceId = json.optString("deviceId"),
                    paired = json.optBoolean("paired"),
                    pairingReady = json.optBoolean("pairingReady"),
                )
            } catch (_: java.net.SocketTimeoutException) {
                // Keep listening until the scan window ends.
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
    } finally { connection.disconnect() }
}

data class UsbSerialInfo(val device: UsbDevice, val label: String)

fun supportedUsbSerialDevices(context: Context): List<UsbSerialInfo> {
    val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager)
    return drivers.map { driver -> UsbSerialInfo(driver.device, "USB ${driver.device.vendorId.toString(16).uppercase()}:${driver.device.productId.toString(16).uppercase()} · ${driver.ports.size} serial port(s)") }
}

private const val USB_PERMISSION_ACTION = "com.hyper.flow.USB_SERIAL_PERMISSION"

private suspend fun requestUsbPermission(context: Context, manager: UsbManager, device: UsbDevice): Boolean = withTimeout(30_000) {
    suspendCancellableCoroutine { continuation ->
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != USB_PERMISSION_ACTION) return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                runCatching { context.unregisterReceiver(this) }
                if (continuation.isActive) continuation.resume(granted)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(USB_PERMISSION_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        continuation.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
        val pending = PendingIntent.getBroadcast(context, device.deviceId, Intent(USB_PERMISSION_ACTION).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.requestPermission(device, pending)
    }
}

/** Uses the same newline-delimited JSON provision command and ACK as tools/provision_esp8266.py. */
suspend fun provisionUsb(context: Context, device: UsbDevice, input: ProvisioningInput, onStage: (String) -> Unit) = withContext(Dispatchers.IO) {
    val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    val driver = UsbSerialProber.getDefaultProber().findAllDrivers(manager).firstOrNull { it.device.deviceId == device.deviceId }
        ?: error("No supported USB serial driver was found. Check OTG support and the USB-UART chipset.")
    if (!manager.hasPermission(device) && !requestUsbPermission(context, manager, device)) error("USB permission was denied.")
    onStage("Connecting to USB serial device")
    val connection = manager.openDevice(device) ?: error("Android could not open the USB device. Check the OTG adapter and cable.")
    val port = driver.ports.firstOrNull() ?: error("The detected adapter has no serial port.")
    try {
        port.open(connection)
        port.setParameters(115200, 8, 1, com.hoho.android.usbserial.driver.UsbSerialPort.PARITY_NONE)
        Thread.sleep(2_000) // Many ESP8266 development boards reboot when USB serial opens.
        val buffer = ByteArray(256)
        while (port.read(buffer, 50) > 0) { /* discard boot banner only */ }
        onStage("Sending secure provisioning configuration")
        port.write((input.serialLine() + "\n").toByteArray(Charsets.UTF_8), 2_000)
        val deadline = System.nanoTime() + 20_000_000_000L
        val line = StringBuilder()
        while (System.nanoTime() < deadline) {
            val count = port.read(buffer, 250)
            if (count <= 0) continue
            repeat(count) { index ->
                val char = buffer[index].toInt().toChar()
                if (char == '\n') {
                    val message = line.toString().trim(); line.setLength(0)
                    serialProvisioningAck(message)?.let { return@withContext it }
                } else if (char != '\r' && line.length < 512) line.append(char)
            }
        }
        error("No firmware confirmation arrived. Check the selected port and retry over USB.")
    } finally { runCatching { port.close() }; runCatching { connection.close() } }
}
