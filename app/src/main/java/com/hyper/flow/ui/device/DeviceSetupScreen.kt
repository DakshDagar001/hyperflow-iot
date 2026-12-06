package com.hyper.flow.ui.device

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hyper.flow.BuildConfig
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.DeviceProvisioning
import com.hyper.flow.device.DiscoveredEspDevice
import com.hyper.flow.device.ProvisioningInput
import com.hyper.flow.device.UsbSerialInfo
import com.hyper.flow.device.discoverEspDevices
import com.hyper.flow.device.isRecentHeartbeat
import com.hyper.flow.device.localDeviceRequest
import com.hyper.flow.device.newSetupSecret
import com.hyper.flow.device.provisionUsb
import com.hyper.flow.device.supportedUsbSerialDevices
import com.hyper.flow.ui.theme.HfResponsiveContainer
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private const val HEARTBEAT_TIMEOUT_MS = 20_000L

@Composable
fun DeviceSetupScreen(cloudVm: CloudViewModel, onContinue: () -> Unit, onLogout: () -> Unit) {
    val colors = HyperFlowTheme.colors
    val context = LocalContext.current
    val state by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedId by cloudVm.selectedDeviceId.collectAsState()
    val scope = rememberCoroutineScope()

    var name by rememberSaveable { mutableStateOf("HyperFlow Controller") }
    var homeSsid by rememberSaveable { mutableStateOf("") }
    var homePassword by remember { mutableStateOf("") }
    var emptyCm by rememberSaveable { mutableStateOf("") }
    var fullCm by rememberSaveable { mutableStateOf("") }
    var tankHeightCm by rememberSaveable { mutableStateOf("") }
    var setupKey by rememberSaveable {
        mutableStateOf(
            context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).getString("pending_key", null)
                ?: UUID.randomUUID().toString().also {
                    context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", it).apply()
                },
        )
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

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000)
        }
    }

    fun makeInput(device: DeviceProvisioning): ProvisioningInput {
        val height = tankHeightCm.toDoubleOrNull() ?: error("Enter the usable tank height in cm.")
        val empty = emptyCm.toDoubleOrNull() ?: error("Enter the sensor distance for an empty tank.")
        val full = fullCm.toDoubleOrNull() ?: error("Enter the sensor distance for a full tank.")
        require(homeSsid.isNotBlank() && homeSsid.length <= 32) { "Enter a valid Wi-Fi network name (up to 32 characters)." }
        require(empty > full && empty <= 450 && full >= 2 && empty - full >= 3 && height in 1.0..400.0) {
            "Empty distance must exceed full distance by at least 3 cm."
        }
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
        stage = "Waiting for device heartbeat"
        val deadline = System.currentTimeMillis() + 120_000L
        while (System.currentTimeMillis() < deadline) {
            val lastSeen = devices.firstOrNull { it.id == deviceId }?.lastSeenMs
            if (lastSeen != null && lastSeen >= afterMs - 3_000L && isRecentHeartbeat(lastSeen, System.currentTimeMillis(), HEARTBEAT_TIMEOUT_MS)) return
            delay(1_000)
        }
        error("The device has not reported online yet. Check Wi-Fi credentials and try again, or use USB setup.")
    }

    suspend fun runWireless() {
        busy = true
        error = null
        try {
            val esp = discoveredDevices.firstOrNull { it.chipId == selectedEspChipId }
                ?: error("Select an ESP8266 controller or search your Wi-Fi again.")
            require(esp.pairingReady) { "Controller ${esp.chipId} found. Hold its pairing button for 3 seconds, then search again." }
            stage = "Registering controller"
            val device = register()
            stage = "Pairing over Wi-Fi"
            val claimStartedAt = System.currentTimeMillis()
            val accepted = JSONObject(
                localDeviceRequest(
                    esp.ipAddress,
                    "/claim",
                    "POST",
                    JSONObject().put("deviceId", device.id).put("deviceToken", device.token).toString(),
                ),
            )
            require(accepted.optBoolean("accepted")) { "Controller rejected pairing. Hold its pairing button for 3 seconds and retry." }
            stage = "Verifying cloud connection"
            awaitHeartbeat(device.id, claimStartedAt)
            val finished = JSONObject(localDeviceRequest(esp.ipAddress, "/finish", "POST", "{}"))
            require(finished.optBoolean("accepted")) { "Controller could not finalize setup." }
            stage = "Device connected"
            provisioning = null
            setupKey = UUID.randomUUID().toString()
            context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", setupKey).apply()
        } catch (t: Throwable) {
            stage = "Setup failed"
            error = t.message ?: "Wireless pairing failed."
        } finally {
            busy = false
        }
    }

    suspend fun runUsb() {
        busy = true
        error = null
        try {
            val deviceInfo = availableUsb.firstOrNull { it.device.deviceId == selectedUsbId }
                ?: error("Connect a supported USB-UART adapter with a USB OTG cable, then refresh.")
            stage = "Registering controller"
            val device = register()
            val input = makeInput(device)
            stage = "Requesting USB permission"
            val ack = provisionUsb(context, deviceInfo.device, input) { stage = it }
            stage = "Connecting to Wi-Fi"
            val heartbeatAfter = System.currentTimeMillis()
            awaitHeartbeat(device.id, heartbeatAfter)
            stage = "Device connected"
            error = null
            provisioning = null
            setupKey = UUID.randomUUID().toString()
            context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", setupKey).apply()
            if (ack.isBlank()) error = "Controller did not confirm setup."
        } catch (t: Throwable) {
            stage = "Setup failed"
            error = t.message ?: "USB setup failed."
        } finally {
            busy = false
        }
    }

    suspend fun scanForEsp() {
        busy = true
        stage = "Scanning local Wi-Fi"
        error = null
        try {
            discoveredDevices = discoverEspDevices()
            if (discoveredDevices.none { it.chipId == selectedEspChipId }) {
                selectedEspChipId = discoveredDevices.firstOrNull()?.chipId
            }
            stage = if (discoveredDevices.isEmpty()) "No controller found" else "${discoveredDevices.size} controller(s) found"
        } catch (t: Throwable) {
            error = t.message ?: "Could not scan the current Wi-Fi network."
        } finally {
            busy = false
        }
    }

    LaunchedEffect(mode) {
        if (mode == "SAME_WIFI" || mode == "PHONE_HOTSPOT") {
            scanForEsp()
        } else {
            availableUsb = supportedUsbSerialDevices(context)
            selectedUsbId = availableUsb.firstOrNull()?.device?.deviceId
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .systemBarsPadding(),
    ) {
        HfResponsiveContainer {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = HyperFlowSpacing.lg, vertical = HyperFlowSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(HyperFlowSpacing.md),
            ) {
                Text(
                    text = "Connect Controller",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Pair your HyperFlow ESP8266 device to monitor your tank live, or continue directly to explore the app.",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )

                // Registered Devices Card
                HfSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Paired Devices", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    when (state) {
                        CloudState.NOT_CONFIGURED -> Text("Cloud services are not configured in this build.", color = colors.danger, style = MaterialTheme.typography.bodySmall)
                        CloudState.OFFLINE -> Text("You are offline. Reconnect to the internet to pair a controller.", color = colors.warning, style = MaterialTheme.typography.bodySmall)
                        CloudState.SYNC_FAILED -> Text("Could not load paired devices. Check your connection and retry.", color = colors.warning, style = MaterialTheme.typography.bodySmall)
                        CloudState.SIGNED_OUT -> Text("Your session ended. Please sign in again.", color = colors.warning, style = MaterialTheme.typography.bodySmall)
                        CloudState.CONNECTING, CloudState.SYNCING -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                            Text("Checking paired controllers…", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        CloudState.CONNECTED -> if (active.isEmpty()) {
                            Text("No controller is paired to your account yet.", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                        } else {
                            active.forEach { device ->
                                val online = isRecentHeartbeat(device.lastSeenMs, nowMs, HEARTBEAT_TIMEOUT_MS)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(device.name, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                        if (device.deviceKind == "VIRTUAL") {
                                            Text("Virtual Test Device", color = colors.warning, style = MaterialTheme.typography.labelSmall)
                                        }
                                        Text(
                                            text = if (online) {
                                                "Online · updated ${((nowMs - device.lastSeenMs!!).coerceAtLeast(0) / 1000)}s ago"
                                            } else if (device.lastSeenMs == null) {
                                                "Waiting for first connection"
                                            } else {
                                                "Offline · last seen ${((nowMs - device.lastSeenMs).coerceAtLeast(0) / 1000)}s ago"
                                            },
                                            color = if (online) colors.success else colors.textMuted,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    RadioButton(selected = selectedId == device.id, onClick = { cloudVm.selectDevice(device.id) })
                                }
                            }
                        }
                    }
                }

                if (virtualSelected) {
                    HfSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        HfStatusBadge(text = "Virtual Test Device", color = colors.warning)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Connected to a virtual test device over your current network.",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onContinue,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("Continue to Dashboard") }
                        TextButton(
                            onClick = { showHardwareProvisioning = !showHardwareProvisioning },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (showHardwareProvisioning) "Hide ESP8266 setup" else "Pair a physical controller")
                        }
                    }
                }

                if (!virtualSelected || showHardwareProvisioning) {
                    HfSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Pair New Controller", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Controller Name") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = colors.border,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            listOf(
                                "SAME_WIFI" to "Same Wi-Fi network",
                                "PHONE_HOTSPOT" to "Phone hotspot",
                                "USB" to "USB OTG cable",
                            ).forEach { (key, label) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = mode == key, onClick = { mode = key })
                                    Text(label, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }

                        if (mode == "SAME_WIFI" || mode == "PHONE_HOTSPOT") {
                            Text(
                                text = if (mode == "SAME_WIFI") {
                                    "Keep your phone and controller on the same Wi-Fi network. HyperFlow scans automatically."
                                } else {
                                    "Enable your phone hotspot, connect the controller to it, then search below."
                                },
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                enabled = !busy,
                                onClick = { scope.launch { scanForEsp() } },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (busy) stage else "Scan Network")
                            }
                            if (discoveredDevices.isEmpty() && !busy) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No controller found yet. Ensure both devices share the same network and try again.",
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            discoveredDevices.forEach { esp ->
                                val linkedDevice = active.firstOrNull { it.id == esp.deviceId }
                                Spacer(Modifier.height(8.dp))
                                Card(
                                    onClick = { selectedEspChipId = esp.chipId },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (selectedEspChipId == esp.chipId) colors.surfaceElevated else colors.surface,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(selectedEspChipId == esp.chipId, { selectedEspChipId = esp.chipId })
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Controller ${esp.chipId}", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = when {
                                                    linkedDevice != null -> "Already paired · ${esp.ipAddress}"
                                                    esp.pairingReady -> "Ready to pair · ${esp.ipAddress}"
                                                    else -> "Hold device button for 3s · ${esp.ipAddress}"
                                                },
                                                color = if (linkedDevice != null || esp.pairingReady) colors.success else colors.textMuted,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                enabled = !busy && state == CloudState.CONNECTED && discoveredDevices.any {
                                    it.chipId == selectedEspChipId && (it.pairingReady || active.any { reg -> reg.id == it.deviceId })
                                },
                                onClick = {
                                    val selectedEsp = discoveredDevices.firstOrNull { it.chipId == selectedEspChipId }
                                    val linked = selectedEsp?.let { esp -> active.firstOrNull { it.id == esp.deviceId } }
                                    if (linked != null) {
                                        cloudVm.selectDevice(linked.id)
                                        onContinue()
                                    } else {
                                        scope.launch { runWireless() }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) {
                                val alreadyPaired = discoveredDevices.firstOrNull { it.chipId == selectedEspChipId }?.let { esp ->
                                    active.any { it.id == esp.deviceId }
                                } == true
                                Text(if (busy) stage else if (alreadyPaired) "Open Paired Controller" else "Pair Selected Controller")
                            }
                        } else {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Use USB OTG for first-time setup or Wi-Fi recovery.",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(homeSsid, { homeSsid = it }, label = { Text("Wi-Fi Network Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(homePassword, { homePassword = it }, label = { Text("Wi-Fi Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(emptyCm, { emptyCm = it }, label = { Text("Empty Tank Distance (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(fullCm, { fullCm = it }, label = { Text("Full Tank Distance (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(tankHeightCm, { tankHeightCm = it }, label = { Text("Usable Tank Height (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = {
                                    availableUsb = supportedUsbSerialDevices(context)
                                    selectedUsbId = availableUsb.firstOrNull()?.device?.deviceId
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Refresh USB Adapters") }
                            if (availableUsb.isEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No supported USB-UART adapter detected. Connect via USB OTG and refresh.",
                                    color = colors.warning,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            availableUsb.forEach { item ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selectedUsbId == item.device.deviceId, { selectedUsbId = item.device.deviceId })
                                    Text(item.label, color = colors.textPrimary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                enabled = !busy && state == CloudState.CONNECTED && selectedUsbId != null && name.isNotBlank(),
                                onClick = { scope.launch { runUsb() } },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text(if (busy) stage else "Configure Over USB") }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Status: $stage",
                            color = if (stage == "Setup failed") colors.danger else colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        error?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, color = colors.danger, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // Primary navigation to Dashboard (always available so users aren't blocked before hardware arrives)
                Button(
                    onClick = onContinue,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("device_setup_continue_button"),
                ) {
                    Text(if (active.isNotEmpty()) "Continue to Dashboard" else "Continue to Dashboard (Pair Later)")
                }

                TextButton(
                    onClick = onLogout,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("Sign out", color = colors.textMuted)
                }
            }
        }
    }
}
