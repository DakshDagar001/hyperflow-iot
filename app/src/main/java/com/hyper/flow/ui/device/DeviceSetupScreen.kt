package com.hyper.flow.ui.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
    var setupTarget by rememberSaveable { mutableStateOf("NEW") }
    var targetDeviceId by rememberSaveable { mutableStateOf<String?>(null) }
    var homeSsid by rememberSaveable { mutableStateOf("") }
    var homePassword by remember { mutableStateOf("") }
    var setupSsid by rememberSaveable { mutableStateOf("") }
    var setupPassword by remember { mutableStateOf("") }
    var emptyCm by rememberSaveable { mutableStateOf("") }
    var fullCm by rememberSaveable { mutableStateOf("") }
    var tankHeightCm by rememberSaveable { mutableStateOf("") }
    var setupKey by rememberSaveable {
        mutableStateOf(context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).getString("pending_key", null)
            ?: UUID.randomUUID().toString().also { context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", it).apply() })
    }
    var provisioning by remember { mutableStateOf<DeviceProvisioning?>(null) }
    var mode by rememberSaveable { mutableStateOf("WIRELESS") }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("Ready") }
    var error by remember { mutableStateOf<String?>(null) }
    var manualWifi by remember { mutableStateOf(false) }
    var availableUsb by remember { mutableStateOf(emptyList<UsbSerialInfo>()) }
    var selectedUsbId by remember { mutableStateOf<Int?>(null) }
    var pendingWireless by remember { mutableStateOf(false) }
    val active = devices.filterNot { it.revoked }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1_000) } }
    LaunchedEffect(selectedId, active.firstOrNull()?.id) {
        if (targetDeviceId == null) targetDeviceId = selectedId ?: active.firstOrNull()?.id
    }

    fun makeInput(device: DeviceProvisioning, setupCredential: String = setupPassword): ProvisioningInput {
        val height = tankHeightCm.toDoubleOrNull() ?: error("Enter the usable tank height measured in centimetres.")
        val empty = emptyCm.toDoubleOrNull() ?: error("Enter the measured sensor distance at an empty tank.")
        val full = fullCm.toDoubleOrNull() ?: error("Enter the measured sensor distance at a full tank.")
        require(homeSsid.isNotBlank() && homeSsid.length <= 32) { "Enter a valid home Wi-Fi SSID (up to 32 characters)." }
        require(empty > full && empty <= 450 && full >= 2 && empty - full >= 3 && height in 1.0..400.0) { "Check the tank calibration measurements; empty distance must exceed full distance by at least 3 cm." }
        val previousSecret = if (mode == "WIRELESS") setupCredential else setupPassword.ifBlank { SetupSecretVault.read(context, setupSsid).orEmpty() }
        return ProvisioningInput(homeSsid.trim(), homePassword, device.id, device.token, previousSecret, newSetupSecret(), empty, full, height)
    }

    suspend fun register(): DeviceProvisioning {
        provisioning?.let { return it }
        if (setupTarget == "EXISTING") {
            val device = active.firstOrNull { it.id == targetDeviceId } ?: error("Select one of your active devices to reconfigure.")
            val newToken = kotlinx.coroutines.suspendCancellableCoroutine<String> { continuation ->
                cloudVm.rotateCredential(device.id) { token, problem ->
                    if (!continuation.isActive) return@rotateCredential
                    if (token != null) continuation.resumeWith(Result.success(token))
                    else continuation.resumeWith(Result.failure(IllegalStateException(problem ?: "Credential rotation failed.")))
                }
            }
            return DeviceProvisioning(device.id, device.name, newToken).also { provisioning = it }
        }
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
        var lease: WifiLease? = null
        try {
            require(setupSsid.isNotBlank() && setupPassword.length >= 8) { "Enter the unique HyperFlow setup network name and password from the device label or USB setup utility." }
            stage = "Registering device"
            val device = register()
            stage = "Finding device"
            var connectedSecret = setupPassword
            if (Build.VERSION.SDK_INT >= 29) {
                val candidates = listOf(setupPassword, SetupSecretVault.readPending(context, setupSsid.trim()).orEmpty()).filter { it.length >= 8 }.distinct()
                require(candidates.isNotEmpty()) { "Enter the unique WPA2 password for this device." }
                var lastError: Throwable? = null
                for (candidate in candidates) {
                    try { lease = connectToSetupWifi(context, setupSsid.trim(), candidate); connectedSecret = candidate; break }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (t: Throwable) { lastError = t }
                }
                if (lease == null) throw (lastError ?: IllegalStateException("Could not join the device setup network."))
            } else {
                val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val activeNetwork = manager.allNetworks.firstOrNull { manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
                    ?: error("Join the HyperFlow setup Wi-Fi in Android Wi-Fi Settings, then return here.")
                val caps = manager.getNetworkCapabilities(activeNetwork)
                require(caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) { "Android is not connected to Wi-Fi. Join the HyperFlow setup network first." }
                lease = WifiLease(activeNetwork, manager, object : ConnectivityManager.NetworkCallback() {})
            }
            // The candidate that actually joined is used to authenticate the local configuration request.
            val input = makeInput(device, connectedSecret)
            stage = "Setup network available"
            val status = JSONObject(localDeviceRequest(lease.network, "/status"))
            require(status.has("stage")) { "The joined Wi-Fi network is not a HyperFlow setup device." }
            stage = "Configuring Wi-Fi"
            val accepted = JSONObject(localDeviceRequest(lease.network, "/provision", "POST", input.wirelessBody()))
            require(accepted.optBoolean("accepted")) { "The ESP8266 rejected the provisioning configuration." }
            SetupSecretVault.savePending(context, setupSsid.trim(), input.nextSetupSecret)
            stage = "Connecting to home Wi-Fi"
            val deadline = System.currentTimeMillis() + 120_000L
            var authenticated = false
            while (System.currentTimeMillis() < deadline) {
                val current = JSONObject(localDeviceRequest(lease.network, "/status"))
                stage = DeviceProvisioningStage.fromFirmware(current.optString("stage")).label
                if (current.optBoolean("backendAuthenticated")) { authenticated = true; break }
                delay(2_000)
            }
            require(authenticated) { "The device did not authenticate with the backend. Check home Wi-Fi and internet access; USB remains available for recovery." }
            val finished = JSONObject(localDeviceRequest(lease.network, "/finish", "POST", "{}"))
            require(finished.optBoolean("accepted")) { "The device could not commit the replacement setup key." }
            SetupSecretVault.promotePending(context, setupSsid.trim())
            setupPassword = input.nextSetupSecret
            lease.close(); lease = null
            val heartbeatAfter = System.currentTimeMillis()
            awaitHeartbeat(device.id, heartbeatAfter)
            stage = "Device connected"
            provisioning = null
            setupKey = UUID.randomUUID().toString()
            context.getSharedPreferences("hyperflow_pairing", Context.MODE_PRIVATE).edit().putString("pending_key", setupKey).apply()
        } catch (t: Throwable) {
            stage = "Provisioning failed"
            error = t.message ?: "Wireless provisioning failed."
        } finally { lease?.close(); busy = false }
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
            val networkName = Regex("Setup network: (HyperFlow-[A-F0-9]+)").find(ack)?.groupValues?.get(1)
            if (networkName != null) setupSsid = networkName
            setupPassword = input.nextSetupSecret
            SetupSecretVault.save(context, setupSsid.ifBlank { "usb-${device.id}" }, input.nextSetupSecret)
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

    val wifiPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val granted = grants.values.all { it }
        if (granted && pendingWireless) { pendingWireless = false; scope.launch { runWireless() } }
        else if (pendingWireless) { pendingWireless = false; error = "Wi-Fi permission was denied. Allow nearby Wi-Fi access to continue." }
    }
    fun startWireless() {
        if (Build.VERSION.SDK_INT < 29) {
            if (!manualWifi) { manualWifi = true; context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)); stage = "Join the HyperFlow setup network in Wi-Fi Settings, then tap Continue setup" }
            else scope.launch { runWireless() }
            return
        }
        val permissions = when {
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            Build.VERSION.SDK_INT >= 31 -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (permissions.all { ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) scope.launch { runWireless() }
        else { pendingWireless = true; wifiPermissionLauncher.launch(permissions) }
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
                                Text("${device.id} · ${if (online) "Online · heartbeat ${((nowMs - device.lastSeenMs!!).coerceAtLeast(0) / 1000)}s ago" else if (device.lastSeenMs == null) "Waiting for first heartbeat" else "Offline · last heartbeat ${((nowMs - device.lastSeenMs).coerceAtLeast(0) / 1000)}s ago"}", color = if (online) HfColors.Success else HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            RadioButton(selected = selectedId == device.id, onClick = { cloudVm.selectDevice(device.id) })
                        }
                    }
                }
            }
        }
        HfCard(Modifier.fillMaxWidth()) {
            Text("Add / Pair Real Device", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(name, { name = it }, label = { Text("Device name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Choose a setup method", color = HfColors.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row { RadioButton(setupTarget == "NEW", { setupTarget = "NEW"; provisioning = null }); Text("Add new device", Modifier.padding(top = 12.dp)) }
                Row { RadioButton(setupTarget == "EXISTING", { setupTarget = "EXISTING"; provisioning = null }); Text("Reconfigure existing", Modifier.padding(top = 12.dp)) }
            }
            if (setupTarget == "EXISTING") {
                if (active.isEmpty()) Text("There are no active devices to reconfigure.", color = HfColors.Warning)
                active.forEach { device -> Row(Modifier.fillMaxWidth()) {
                    RadioButton(targetDeviceId == device.id, { targetDeviceId = device.id })
                    Text(device.name, Modifier.padding(top = 12.dp), color = HfColors.TextPrimary)
                } }
                Text("Reconfiguration rotates the device credential before provisioning. Keep the device powered and use USB recovery if transfer fails.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Row { RadioButton(mode == "WIRELESS", { mode = "WIRELESS" }); Text("Wireless setup", Modifier.padding(top = 12.dp)) }
                Row { RadioButton(mode == "USB", { mode = "USB" }); Text("USB Serial Setup", Modifier.padding(top = 12.dp)) }
            }
            OutlinedTextField(homeSsid, { homeSsid = it }, label = { Text("Home Wi-Fi network name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(homePassword, { homePassword = it }, label = { Text("Home Wi-Fi password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(emptyCm, { emptyCm = it }, label = { Text("Measured sensor distance at EMPTY (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(fullCm, { fullCm = it }, label = { Text("Measured sensor distance at FULL (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tankHeightCm, { tankHeightCm = it }, label = { Text("Usable tank height (cm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Pump operation remains locked until switch and relay wiring are physically verified. Keep pump power disconnected during setup.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
            if (mode == "WIRELESS") {
                OutlinedTextField(setupSsid, { value -> setupSsid = value; if (setupPassword.isBlank()) setupPassword = SetupSecretVault.read(context, value).orEmpty() }, label = { Text("HyperFlow setup network name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(setupPassword, { setupPassword = it }, label = { Text("Unique setup network password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Text("For first setup, the unique WPA2 password is printed by the Windows USB utility. Android asks before joining; it does not silently change your Wi-Fi.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                Button(enabled = !busy && state == CloudState.CONNECTED && name.isNotBlank() && (setupTarget == "NEW" || targetDeviceId in active.map { it.id }), onClick = ::startWireless, modifier = Modifier.fillMaxWidth()) { Text(if (busy) stage else if (manualWifi) "Continue setup" else "Wireless Setup") }
            } else {
                OutlinedButton(onClick = {
                    availableUsb = supportedUsbSerialDevices(context)
                    selectedUsbId = availableUsb.firstOrNull()?.device?.deviceId
                }) { Text("Detect USB serial devices") }
                if (availableUsb.isEmpty()) Text("No supported adapter detected. Connect an ESP8266 USB-UART adapter using a USB OTG cable. Android phone USB Host support and chipset compatibility vary; CH340/CP210x support depends on the detected driver.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
                availableUsb.forEach { item ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RadioButton(selectedUsbId == item.device.deviceId, { selectedUsbId = item.device.deviceId })
                        Text(item.label, Modifier.padding(top = 12.dp), color = HfColors.TextPrimary)
                    }
                }
                Button(enabled = !busy && state == CloudState.CONNECTED && selectedUsbId != null && name.isNotBlank() && (setupTarget == "NEW" || targetDeviceId in active.map { it.id }), onClick = { scope.launch { runUsb() } }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) stage else "USB Serial Setup") }
            }
            Text("Stage: $stage", color = if (stage == "Provisioning failed") HfColors.Danger else HfColors.TextPrimary)
            error?.let { Text(it, color = HfColors.Danger) }
        }
        if (active.isNotEmpty()) Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue to HyperFlow") }
        TextButton(onClick = onLogout) { Text("Sign out") }
    }
}
