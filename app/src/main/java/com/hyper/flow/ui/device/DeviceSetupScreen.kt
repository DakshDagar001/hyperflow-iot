package com.hyper.flow.ui.device

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.DeviceProvisioning
import com.hyper.flow.BuildConfig
import com.hyper.flow.device.*
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.theme.HfColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private const val HEARTBEAT_TIMEOUT_MS = 20_000L

@Composable
fun DeviceSetupScreen(cloudVm: CloudViewModel, onContinue: () -> Unit, onLogout: () -> Unit) {
    val context = LocalContext.current
    val state by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedId by cloudVm.selectedDeviceId.collectAsState()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("HyperFlow ESP8266") }
    var homeSsid by rememberSaveable { mutableStateOf("") }
    var homePassword by remember { mutableStateOf("") }
    var emptyCm by rememberSaveable { mutableStateOf("") }
    var fullCm by rememberSaveable { mutableStateOf("") }
    var tankHeightCm by rememberSaveable { mutableStateOf("") }
    var setupKey by rememberSaveable {
        mutableStateOf(context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).getString("pending_key", null)
            ?: UUID.randomUUID().toString().also { context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", it).apply() })
    }
    var provisioning by remember { mutableStateOf<DeviceProvisioning?>(null) }
    var mode by rememberSaveable { mutableStateOf("SAME_WIFI") }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("Ready") }
    var error by remember { mutableStateOf<String?>(null) }
    var availableUsb by remember { mutableStateOf(emptyList<UsbSerialInfo>()) }
    var selectedUsbId by remember { mutableStateOf<Int?>(null) }
    var discoveredDevices by remember { mutableStateOf(emptyList<DiscoveredEspDevice>()) }
    var selectedEspChipId by rememberSaveable { mutableStateOf<String?>(null) }
    val active = devices.filterNot { it.revoked }
    val selectedDevice = active.firstOrNull { it.id == selectedId }
    val virtualSelected = BuildConfig.DEBUG && selectedDevice?.deviceKind == "VIRTUAL"
    var showHardwareProvisioning by rememberSaveable { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1_000) } }
    fun makeInput(device: DeviceProvisioning): ProvisioningInput {
        val height = tankHeightCm.toDoubleOrNull() ?: error("Enter the usable tank height measured in centimetres.")
        val empty = emptyCm.toDoubleOrNull() ?: error("Enter the measured sensor distance at an empty tank.")
        val full = fullCm.toDoubleOrNull() ?: error("Enter the measured sensor distance at a full tank.")
        require(homeSsid.isNotBlank() && homeSsid.length <= 32) { "Enter a valid home Wi-Fi SSID (up to 32 characters)." }
        require(empty > full && empty <= 450 && full >= 2 && empty - full >= 3 && height in 1.0..400.0) { "Check the tank calibration measurements; empty distance must exceed full distance by at least 3 cm." }
        return ProvisioningInput(homeSsid.trim(), homePassword, device.id, device.token, newSetupSecret(), newSetupSecret(), empty, full, height)
    }

    suspend fun register(): DeviceProvisioning {
        provisioning?.let { return it }
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            cloudVm.registerDevice(name.trim(), setupKey) { value, problem ->
                if (!continuation.isActive) return@registerDevice
                if (value != null) continuation.resumeWith(Result.success(value))
                else continuation.resumeWith(Result.failure(IllegalStateException(problem ?: "Device registration failed.")))
            }
        }.also { provisioning = it }
    }

    suspend fun awaitHeartbeat(deviceId: String, afterMs: Long) {
        stage = "Waiting for first heartbeat"
        val deadline = System.currentTimeMillis() + 120_000L
        while (System.currentTimeMillis() < deadline) {
            val lastSeen = devices.firstOrNull { it.id == deviceId }?.lastSeenMs
            if (lastSeen != null && lastSeen >= afterMs - 3_000L && isRecentHeartbeat(lastSeen, System.currentTimeMillis(), HEARTBEAT_TIMEOUT_MS)) return
            delay(1_000)
        }
        error("The device has not reported a fresh backend heartbeat. Check home Wi-Fi and Render availability, then retry or use USB recovery.")
    }

    suspend fun runWireless() {
        busy = true; error = null
        try {
            val esp = discoveredDevices.firstOrNull { it.chipId == selectedEspChipId }
                ?: error("No ESP8266 is selected. Search this Wi-Fi again.")
            require(esp.pairingReady) { "ESP8266 ${esp.chipId} is visible. Hold its pairing button for 3 seconds, then search again." }
            stage = "Registering device"
            val device = register()
            stage = "Pairing on current Wi-Fi"
            val claimStartedAt = System.currentTimeMillis()
            val accepted = JSONObject(localDeviceRequest(esp.ipAddress, "/claim", "POST", JSONObject()
                .put("deviceId", device.id).put("deviceToken", device.token).toString()))
            require(accepted.optBoolean("accepted")) { "The ESP8266 rejected pairing. Hold its pairing button for 3 seconds and try again." }
            stage = "Waiting for cloud connection"
            awaitHeartbeat(device.id, claimStartedAt)
            val finished = JSONObject(localDeviceRequest(esp.ipAddress, "/finish", "POST", "{}"))
            require(finished.optBoolean("accepted")) { "The device could not commit the replacement setup key." }
            stage = "Device connected"
            provisioning = null
            setupKey = UUID.randomUUID().toString()
            context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", setupKey).apply()
        } catch (t: Throwable) {
            stage = "Provisioning failed"
            error = t.message ?: "ESP8266 pairing failed."
        } finally { busy = false }
    }

    suspend fun runUsb() {
        busy = true; error = null
        try {
            val deviceInfo = availableUsb.firstOrNull { it.device.deviceId == selectedUsbId }
                ?: error("Connect a supported USB-UART adapter with a USB OTG cable, then refresh the list.")
            stage = "Registering device"
            val device = register()
            val input = makeInput(device)
            stage = "Requesting USB permission"
            val ack = provisionUsb(context, deviceInfo.device, input) { stage = it }
            stage = "Connecting to home Wi-Fi"
            val heartbeatAfter = System.currentTimeMillis()
            awaitHeartbeat(device.id, heartbeatAfter)
            stage = "Device connected"
            error = null
            provisioning = null; setupKey = UUID.randomUUID().toString()
            context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", setupKey).apply()
            if (ack.isBlank()) error = "The device did not confirm provisioning."
        } catch (t: Throwable) {
            stage = "Provisioning failed"
            error = t.message ?: "USB serial provisioning failed."
        } finally { busy = false }
    }

    suspend fun scanForEsp() {
        busy = true
        stage = "Searching current Wi-Fi"
        error = null
        try {
            discoveredDevices = discoverEspDevices()
            if (discoveredDevices.none { it.chipId == selectedEspChipId }) selectedEspChipId = discoveredDevices.firstOrNull()?.chipId
            stage = if (discoveredDevices.isEmpty()) "No ESP8266 found" else "${discoveredDevices.size} ESP8266 device(s) found"
        } catch (t: Throwable) {
            error = t.message ?: "Could not scan the current Wi-Fi."
        } finally { busy = false }
    }

    LaunchedEffect(mode) {
        if (mode == "SAME_WIFI" || mode == "PHONE_HOTSPOT") scanForEsp()
        else {
            availableUsb = supportedUsbSerialDevices(context)
            selectedUsbId = availableUsb.firstOrNull()?.device?.deviceId
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Connect your HyperFlow device to get started.", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        Text("A device is online only after Render accepts its heartbeat and Firestore reports a fresh update. Heartbeat timeout: 20 seconds.", color = HfColors.TextMuted)
        HfCard(Modifier.fillMaxWidth()) {
            Text("Device setup", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            when (state) {
                CloudState.NOT_CONFIGURED -> Text("Firebase is not configured in this build.", color = HfColors.Danger)
                CloudState.OFFLINE -> Text("Cloud is offline. Reconnect to the internet before pairing.", color = HfColors.Warning)
                CloudState.SYNC_FAILED -> Text("Could not read cloud devices. Check your connection and retry.", color = HfColors.Warning)
                CloudState.SIGNED_OUT -> Text("Your Firebase session ended. Please sign in again.", color = HfColors.Warning)
                CloudState.CONNECTING, CloudState.SYNCING -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { CircularProgressIndicator(Modifier.size(20.dp)); Text("Checking registered devices…", color = HfColors.TextMuted) }
                CloudState.CONNECTED -> if (active.isEmpty()) Text("No real device is registered to this account yet.", color = HfColors.TextMuted) else {
                    Text("Registered devices", color = HfColors.TextPrimary)
                    active.forEach { device ->
                        val online = isRecentHeartbeat(device.lastSeenMs, nowMs, HEARTBEAT_TIMEOUT_MS)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(device.name, color = HfColors.TextPrimary)
                                if (device.deviceKind == "VIRTUAL") Text("Virtual Device — Simulated Hardware", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
                                Text("${device.id} · ${if (online) "Online · heartbeat ${((nowMs - device.lastSeenMs!!).coerceAtLeast(0) / 1000)}s ago" else if (device.lastSeenMs == null) "Waiting for first heartbeat" else "Offline · last heartbeat ${((nowMs - device.lastSeenMs).coerceAtLeast(0) / 1000)}s ago"}", color = if (online) HfColors.Success else HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            RadioButton(selected = selectedId == device.id, onClick = { cloudVm.selectDevice(device.id) })
                        }
                    }
                }
            }
        }
        if (virtualSelected) {
            HfCard(Modifier.fillMaxWidth()) {
                Text("Virtual Device — Simulated Hardware", color = HfColors.Warning, style = MaterialTheme.typography.titleMedium)
                Text("Cloud testing uses your existing home Wi-Fi. The phone connects to Firebase and this PC sends HTTPS to Render; the app will not create or join another Wi-Fi network.", color = HfColors.TextPrimary)
                Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue to live test") }
                TextButton(onClick = { showHardwareProvisioning = !showHardwareProvisioning }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showHardwareProvisioning) "Hide ESP8266 setup" else "Set up a real ESP8266")
                }
            }
        }
        if (!virtualSelected || showHardwareProvisioning) HfCard(Modifier.fillMaxWidth()) {
            Text("Pair an ESP8266", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(name, { name = it }, label = { Text("Device name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(mode == "SAME_WIFI", { mode = "SAME_WIFI" })
                    Text("Same Wi-Fi", Modifier.weight(1f), color = HfColors.TextPrimary)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(mode == "PHONE_HOTSPOT", { mode = "PHONE_HOTSPOT" })
                    Text("Phone hotspot", Modifier.weight(1f), color = HfColors.TextPrimary)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(mode == "USB", { mode = "USB" })
                    Text("USB cable", Modifier.weight(1f), color = HfColors.TextPrimary)
                }
            }
            if (mode == "SAME_WIFI" || mode == "PHONE_HOTSPOT") {
                Text(
                    if (mode == "SAME_WIFI") "Your phone and ESP8266 stay on the same Wi-Fi. HyperFlow scans automatically; it never switches networks."
                    else "Turn on your phone hotspot and connect the ESP8266 to it. HyperFlow scans that local hotspot network without changing Wi-Fi settings.",
                    color = HfColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(enabled = !busy, onClick = { scope.launch { scanForEsp() } }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) stage else "Search this network")
                }
                if (discoveredDevices.isEmpty() && !busy) Text("No ESP8266 found yet. Check that both are on the same network, then search again.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                discoveredDevices.forEach { esp ->
                    val linkedDevice = active.firstOrNull { it.id == esp.deviceId }
                    Card(
                        onClick = { selectedEspChipId = esp.chipId },
                        colors = CardDefaults.cardColors(containerColor = if (selectedEspChipId == esp.chipId) HfColors.Track else HfColors.Surface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selectedEspChipId == esp.chipId, { selectedEspChipId = esp.chipId })
                            Column(Modifier.weight(1f)) {
                                Text("ESP8266 ${esp.chipId}", color = HfColors.TextPrimary)
                                Text(
                                    when {
                                        linkedDevice != null -> "Already paired · ${esp.ipAddress}"
                                        esp.pairingReady -> "Ready to pair · ${esp.ipAddress}"
                                        else -> "Hold device button for 3 seconds · ${esp.ipAddress}"
                                    },
                                    color = if (linkedDevice != null || esp.pairingReady) HfColors.Success else HfColors.TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                Button(
                    enabled = !busy && state == CloudState.CONNECTED && discoveredDevices.any { it.chipId == selectedEspChipId && (it.pairingReady || active.any { registered -> registered.id == it.deviceId }) },
                    onClick = {
                        val selectedEsp = discoveredDevices.firstOrNull { it.chipId == selectedEspChipId }
                        val linked = selectedEsp?.let { esp -> active.firstOrNull { it.id == esp.deviceId } }
                        if (linked != null) {
                            cloudVm.selectDevice(linked.id)
                            onContinue()
                        } else scope.launch { runWireless() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val alreadyPaired = discoveredDevices.firstOrNull { it.chipId == selectedEspChipId }?.let { esp -> active.any { it.id == esp.deviceId } } == true
                    Text(if (busy) stage else if (alreadyPaired) "Open paired device" else "Pair selected ESP8266")
                }
            } else {
                Text("USB is for first setup or recovery. The ESP receives your current Wi-Fi credentials over the cable; no temporary Wi-Fi is created.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(homeSsid, { homeSsid = it }, label = { Text("Wi-Fi name the ESP should use") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(homePassword, { homePassword = it }, label = { Text("Wi-Fi password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(emptyCm, { emptyCm = it }, label = { Text("Empty tank sensor distance (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(fullCm, { fullCm = it }, label = { Text("Full tank sensor distance (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(tankHeightCm, { tankHeightCm = it }, label = { Text("Usable tank height (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Pump operation stays locked until switch and relay wiring are physically verified. Keep pump power disconnected during setup.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    availableUsb = supportedUsbSerialDevices(context)
                    selectedUsbId = availableUsb.firstOrNull()?.device?.deviceId
                }, modifier = Modifier.fillMaxWidth()) { Text("Refresh USB devices") }
                if (availableUsb.isEmpty()) Text("No supported adapter detected. Connect an ESP8266 USB-UART adapter using a USB OTG cable. Android phone USB Host support and chipset compatibility vary; CH340/CP210x support depends on the detected driver.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
                availableUsb.forEach { item ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RadioButton(selectedUsbId == item.device.deviceId, { selectedUsbId = item.device.deviceId })
                        Text(item.label, Modifier.padding(top = 12.dp), color = HfColors.TextPrimary)
                    }
                }
                Button(enabled = !busy && state == CloudState.CONNECTED && selectedUsbId != null && name.isNotBlank(), onClick = { scope.launch { runUsb() } }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) stage else "Set up over USB cable") }
            }
            Text("Stage: $stage", color = if (stage == "Provisioning failed") HfColors.Danger else HfColors.TextPrimary)
            error?.let { Text(it, color = HfColors.Danger) }
        }
        if (active.isNotEmpty()) Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue to HyperFlow") }
        TextButton(onClick = onLogout) { Text("Sign out") }
    }
}
