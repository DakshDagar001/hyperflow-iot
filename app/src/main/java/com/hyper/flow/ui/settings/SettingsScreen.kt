package com.hyper.flow.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.device.*
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.ui.theme.ThemeMode
import com.hyper.flow.ui.theme.ThemeViewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.DeviceProvisioning

@Composable
fun SettingsScreen(onLogout: () -> Unit, themeVm: ThemeViewModel = viewModel(), vm: SettingsViewModel = viewModel(), cloudVm: CloudViewModel = viewModel()) {
    val theme by themeVm.mode.collectAsState(); val config by vm.config.collectAsState()
    val saved by vm.saved.collectAsState(); val errors by vm.errors.collectAsState()
    val state by SimulatedDevice.state.collectAsState(); val savedDeviceName by vm.deviceName.collectAsState()
    val cloudState by cloudVm.state.collectAsState(); val cloudDevices by cloudVm.devices.collectAsState()
    val context = LocalContext.current
    val notificationPermission = remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val notificationPermissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationPermission.value = it }
    var cloudEmail by remember { mutableStateOf("") }; var cloudPassword by remember { mutableStateOf("") }
    var cloudError by remember { mutableStateOf<String?>(null) }; var cloudBusy by remember { mutableStateOf(false) }
    var pairingName by remember { mutableStateOf("Water Tank Controller") }
    var pairing by remember { mutableStateOf<DeviceProvisioning?>(null) }
    var revokeTarget by remember { mutableStateOf<String?>(null) }
    val liveStatus by cloudVm.selectedStatus.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val clipboard = LocalClipboardManager.current
    var units by remember(config) { mutableStateOf(config.measurementUnits) }
    val imperial = units == MeasurementUnits.IMPERIAL
    val distanceUnit = if (imperial) "in" else "cm"
    val capacityUnit = if (imperial) "gal" else "L"
    val distanceFactor = if (imperial) 2.54f else 1f
    val capacityFactor = if (imperial) 3.78541f else 1f
    val initialDistanceFactor = if (config.measurementUnits == MeasurementUnits.IMPERIAL) 2.54f else 1f
    val initialCapacityFactor = if (config.measurementUnits == MeasurementUnits.IMPERIAL) 3.78541f else 1f
    var name by remember(config) { mutableStateOf(config.name) }
    var shape by remember(config) { mutableStateOf(config.shape) }
    var cap by remember(config) { mutableStateOf(config.capacityLitres?.div(initialCapacityFactor)?.toString().orEmpty()) }
    var height by remember(config) { mutableStateOf((config.heightCm / initialDistanceFactor).toString()) }
    var width by remember(config) { mutableStateOf((config.widthCm / initialDistanceFactor).toString()) }
    var length by remember(config) { mutableStateOf((config.lengthCm / initialDistanceFactor).toString()) }
    var diameter by remember(config) { mutableStateOf((config.diameterCm / initialDistanceFactor).toString()) }
    var mount by remember(config) { mutableStateOf((config.sensorMountingDistanceCm / initialDistanceFactor).toString()) }
    var emptyCal by remember(config) { mutableStateOf((config.calibrationEmptyCm / initialDistanceFactor).toString()) }
    var fullCal by remember(config) { mutableStateOf((config.calibrationFullCm / initialDistanceFactor).toString()) }
    var on by remember(config) { mutableStateOf(config.pumpOnPct.toString()) }
    var off by remember(config) { mutableStateOf(config.pumpOffPct.toString()) }
    var low by remember(config) { mutableStateOf(config.lowWarnPct.toString()) }
    var critical by remember(config) { mutableStateOf(config.criticalLowPct.toString()) }
    var high by remember(config) { mutableStateOf(config.highWarnPct.toString()) }
    var maxRuntime by remember(config) { mutableStateOf((config.maxRuntimeSec / 60).toString()) }
    var automatic by remember(config) { mutableStateOf(config.automaticEnabled) }
    var demo by remember(config) { mutableStateOf(config.demoMode) }
    var timeFormat by remember(config) { mutableStateOf(config.timeFormat) }
    var deviceName by remember(savedDeviceName) { mutableStateOf(savedDeviceName) }
    var capacityError by remember { mutableStateOf<String?>(null) }
    fun convert(value: String, oldFactor: Float, newFactor: Float) = value.toFloatOrNull()?.let { (it * oldFactor / newFactor).toString() } ?: value
    fun changeUnits(next: MeasurementUnits) {
        if (next == units) return
        val oldDistanceFactor = if (units == MeasurementUnits.IMPERIAL) 2.54f else 1f
        val newDistanceFactor = if (next == MeasurementUnits.IMPERIAL) 2.54f else 1f
        val oldCapacityFactor = if (units == MeasurementUnits.IMPERIAL) 3.78541f else 1f
        val newCapacityFactor = if (next == MeasurementUnits.IMPERIAL) 3.78541f else 1f
        height = convert(height, oldDistanceFactor, newDistanceFactor); width = convert(width, oldDistanceFactor, newDistanceFactor)
        length = convert(length, oldDistanceFactor, newDistanceFactor); diameter = convert(diameter, oldDistanceFactor, newDistanceFactor)
        mount = convert(mount, oldDistanceFactor, newDistanceFactor); emptyCal = convert(emptyCal, oldDistanceFactor, newDistanceFactor)
        fullCal = convert(fullCal, oldDistanceFactor, newDistanceFactor); cap = convert(cap, oldCapacityFactor, newCapacityFactor)
        units = next; vm.changed()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        HfCard(Modifier.fillMaxWidth().staggerIn(0)) {
            Text("Appearance", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ThemeMode.entries.forEach { m -> FilterChip(selected = theme == m, onClick = { themeVm.set(m) }, label = { Text(m.name.lowercase().replaceFirstChar(Char::uppercase)) }) } }
            Text("Application preferences", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
            Text("Measurement units", color = HfColors.TextMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MeasurementUnits.entries.forEach { u -> FilterChip(units == u, { changeUnits(u) }, label = { Text(u.name.lowercase().replaceFirstChar(Char::uppercase)) }) } }
            Text("Time format", color = HfColors.TextMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TimeFormat.entries.forEach { f -> FilterChip(timeFormat == f, { timeFormat = f; vm.changed() }, label = { Text(if (f == TimeFormat.TWELVE_HOUR) "12 hour" else "24 hour") }) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Demo Mode", color = HfColors.TextPrimary); Switch(demo, { demo = it; vm.changed() }) }
            Text(if (demo) "SIMULATED DATA is active. No hardware connection is used." else "Live hardware adapter is unavailable; sensor readings are paused.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(1)) {
            Text("Tank configuration", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Input("Tank name", name) { name = it; vm.changed() }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TankShape.entries.forEach { v -> FilterChip(shape == v, { shape = v; vm.changed() }, label = { Text(if (v == TankShape.RECTANGULAR) "Rectangular" else "Cylindrical") }) } }
            Input("Tank height ($distanceUnit)", height) { height = it; vm.changed() }
            if (shape == TankShape.RECTANGULAR) {
                Input("Tank width ($distanceUnit)", width) { width = it; vm.changed() }
                Input("Tank length ($distanceUnit)", length) { length = it; vm.changed() }
            } else Input("Tank diameter ($distanceUnit)", diameter) { diameter = it; vm.changed() }
            Input("Tank capacity ($capacityUnit; blank if not set)", cap) { cap = it; vm.changed() }
            capacityError?.let { Text(it, color = HfColors.Danger) }
            Input("Sensor mounting distance ($distanceUnit)", mount) { mount = it; vm.changed() }
            Text("Sensor calibration", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
            Input("Empty reading ($distanceUnit)", emptyCal) { emptyCal = it; vm.changed() }
            Input("Full reading ($distanceUnit)", fullCal) { fullCal = it; vm.changed() }
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(2)) {
            Text("Automatic pump settings", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Input("Pump ON threshold (%)", on) { on = it; vm.changed() }
            Input("Pump OFF threshold (%)", off) { off = it; vm.changed() }
            Input("Low-water warning (%)", low) { low = it; vm.changed() }
            Input("Critical low-water warning (%)", critical) { critical = it; vm.changed() }
            Input("High-water warning (%)", high) { high = it; vm.changed() }
            Input("Maximum pump runtime (minutes)", maxRuntime) { maxRuntime = it; vm.changed() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Automatic mode enabled", color = HfColors.TextPrimary); Switch(automatic, { automatic = it; vm.changed() }) }
            errors.values.forEach { Text(it, color = HfColors.Danger, style = MaterialTheme.typography.bodySmall) }
            Text("The device enforces its own safety limits regardless of these values.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            Text(if (saved) "All changes saved" else "Unsaved changes", color = if (saved) HfColors.Success else HfColors.Warning)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    capacityError = if (cap.isNotBlank() && cap.toFloatOrNull() == null) "Enter a valid capacity in $capacityUnit, or leave it blank." else null
                    if (capacityError == null) vm.save(TankConfig(
                        name = name, shape = shape, capacityLitres = cap.toFloatOrNull()?.times(capacityFactor), heightCm = (height.toFloatOrNull() ?: 0f) * distanceFactor,
                        widthCm = (width.toFloatOrNull() ?: 0f) * distanceFactor, lengthCm = (length.toFloatOrNull() ?: 0f) * distanceFactor, diameterCm = (diameter.toFloatOrNull() ?: 0f) * distanceFactor,
                        sensorMountingDistanceCm = (mount.toFloatOrNull() ?: -1f) * distanceFactor, calibrationEmptyCm = (emptyCal.toFloatOrNull() ?: -1f) * distanceFactor,
                        calibrationFullCm = (fullCal.toFloatOrNull() ?: -1f) * distanceFactor, pumpOnPct = on.toIntOrNull() ?: 0, pumpOffPct = off.toIntOrNull() ?: 0,
                        lowWarnPct = low.toIntOrNull() ?: 0, criticalLowPct = critical.toIntOrNull() ?: 0, highWarnPct = high.toIntOrNull() ?: 0,
                        automaticEnabled = automatic, maxRuntimeSec = (maxRuntime.toIntOrNull() ?: 0) * 60, measurementUnits = units, timeFormat = timeFormat, demoMode = demo
                    ))
                }) { Text("Save") }
                OutlinedButton(onClick = { vm.reset() }) { Text("Reset") }
            }
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(3)) {
            Text("Device management · ${if (state.simulated) "DEMO MODE" else "LIVE MODE"}", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Input("Device name", deviceName) { deviceName = it }
            OutlinedButton(onClick = { vm.renameDevice(deviceName) }) { Text("Save device name") }
            listOf(
                "Device ID" to state.deviceInfo.id,
                "Device type" to state.deviceInfo.type,
                "Connection" to if (state.connected) "Connected" else "Disconnected",
                "Firmware" to state.deviceInfo.firmwareVersion,
                "Last successful communication" to if (state.connected) "${(System.currentTimeMillis() - state.lastUpdateMs).coerceAtLeast(0) / 1000}s ago" else "${state.lastUpdateMs}",
                "Sensor" to if (state.sensorOk) "OK" else "Fault"
            ).forEach { (label, value) -> Text("$label: $value", color = HfColors.TextMuted, modifier = Modifier.padding(vertical = 3.dp)) }
            Text("Connection instructions: ESP8266 networking is not configured in this phase. Demo Mode uses the local simulator.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::refreshDevice) { Text("Refresh status") }
                OutlinedButton(onClick = vm::disconnectDevice, enabled = state.connected) { Text("Disconnect") }
                OutlinedButton(onClick = { SimulatedDevice.reconnect() }, enabled = state.simulated && !state.connected) { Text("Reconnect") }
            }
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(4)) {
            Text("Cloud account", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            val stateLabel = when (cloudState) {
                CloudState.NOT_CONFIGURED -> "Cloud not configured"
                CloudState.SIGNED_OUT -> "Signed out · Local-only operation"
                CloudState.CONNECTING -> "Connecting"
                CloudState.CONNECTED -> "Connected"
                CloudState.OFFLINE -> "Offline · Local data remains available"
                CloudState.SYNCING -> "Syncing"
                CloudState.SYNC_FAILED -> "Sync failed"
            }
            Text(stateLabel, color = if (cloudState == CloudState.CONNECTED) HfColors.Success else HfColors.TextMuted)
            if (cloudState == CloudState.NOT_CONFIGURED) Text("Firebase configuration is missing. Local sign-in and local data continue to work.", color = HfColors.TextMuted)
            if (cloudState == CloudState.SIGNED_OUT) {
                OutlinedTextField(cloudEmail, { cloudEmail = it }, label = { Text("Cloud email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(cloudPassword, { cloudPassword = it }, label = { Text("Cloud password") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !cloudBusy && cloudEmail.isNotBlank() && cloudPassword.length >= 6, onClick = {
                        cloudBusy = true; cloudError = null
                        cloudVm.signIn(cloudEmail, cloudPassword) { cloudError = it; cloudBusy = false }
                    }) { Text("Connect existing cloud account") }
                    OutlinedButton(enabled = !cloudBusy && cloudEmail.isNotBlank() && cloudPassword.length >= 6, onClick = {
                        cloudBusy = true; cloudError = null
                        cloudVm.create(cloudEmail, cloudPassword) { cloudError = it; cloudBusy = false }
                    }) { Text("Create cloud account") }
                }
                Text("This cloud account is separate from your local account. Connecting it does not upload your local password or existing data.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (cloudState == CloudState.CONNECTED) {
                Text("Paired hardware devices", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
                if (cloudDevices.isEmpty()) Text("No real devices are paired yet. Demo Mode data stays local and is never uploaded as hardware.", color = HfColors.TextMuted)
                cloudDevices.forEach { device ->
                    FilterChip(
                        selected = selectedDeviceId == device.id,
                        onClick = { cloudVm.selectDevice(device.id) },
                        enabled = !device.revoked,
                        label = { Text("${device.name} · ${device.id}") }
                    )
                }
                selectedDeviceId?.let { id ->
                    val selected = cloudDevices.firstOrNull { it.id == id }
                    if (selected != null) {
                        val age = selected.lastSeenMs?.let { (System.currentTimeMillis() - it).coerceAtLeast(0) }
                        Text("Device ${if (age != null && age < 20_000) "online" else "offline / stale"} · last seen ${age?.div(1000)?.let { "${it}s ago" } ?: "never"}", color = if (age != null && age < 20_000) HfColors.Success else HfColors.Warning)
                        liveStatus?.let { h ->
                            Text("Source: REAL HARDWARE · level ${h.levelPct?.let { "%.1f%%".format(it) } ?: "unavailable"} · distance ${h.distanceCm?.let { "%.1f cm".format(it) } ?: "unavailable"}", color = HfColors.TextMuted)
                            Text("Mode ${h.pumpMode ?: "unknown"} · relay output ${h.relayOutputState ?: "unknown"} · motor ${h.pumpStatus ?: "unknown"}", color = HfColors.TextMuted)
                            Text("Overflow ${h.overflowFloatState ?: "unknown"} · source ${h.sourceLowFloatState ?: "unknown"} · sensor ${h.ultrasonicStatus ?: "unknown"}", color = HfColors.TextMuted)
                            if (h.faultCodes.isNotEmpty()) Text("Safety faults: ${h.faultCodes.joinToString()}", color = HfColors.Danger)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = !cloudBusy && !selected.revoked, onClick = {
                                cloudBusy = true; cloudError = null
                                cloudVm.rotateCredential(id) { token, error ->
                                    pairing = token?.let { DeviceProvisioning(id, selected.name, it) }
                                    cloudError = error; cloudBusy = false
                                }
                            }) { Text("Rotate device credential") }
                            OutlinedButton(enabled = !cloudBusy && !selected.revoked, onClick = { revokeTarget = id }) { Text("Revoke device") }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    OutlinedTextField(pairingName, { pairingName = it }, label = { Text("New device name") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(enabled = pairingName.isNotBlank() && !cloudBusy, onClick = {
                        cloudBusy = true; cloudError = null; pairing = null
                        cloudVm.registerDevice(pairingName) { created, error -> pairing = created; cloudError = error; cloudBusy = false }
                    }) { Text(if (cloudBusy) "Working…" else "Add device") }
                }
                pairing?.let { oneTime ->
                    Text("One-time USB provisioning value. The token is shown only in this session; copy it before leaving.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
                    Text("Device ID: ${oneTime.id}", color = HfColors.TextPrimary)
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(oneTime.id)) }) { Text("Copy device ID") }
                    Text("Device token: ${oneTime.token}", color = HfColors.TextPrimary)
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(oneTime.token)) }) { Text("Copy one-time token") }
                    Text("Keep the 9 V pump supply disconnected during provisioning. Rotate the credential if it is lost.", color = HfColors.Warning, style = MaterialTheme.typography.bodySmall)
                }
                if (Build.VERSION.SDK_INT >= 33 && !notificationPermission.value) {
                    OutlinedButton(onClick = { notificationPermissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Enable safety notifications") }
                } else Text("Safety notifications ${if (notificationPermission.value) "enabled" else "unavailable"}", color = HfColors.TextMuted)
                OutlinedButton(onClick = cloudVm::signOut) { Text("Disconnect cloud account") }
            }
            cloudError?.let { Text(it, color = HfColors.Danger) }
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(5)) { Text("Local account", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium); Button(onClick = onLogout) { Text("Log out") } }
    }
    revokeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("Revoke device access?") },
            text = { Text("The ESP8266 credential will stop working. It must be paired and provisioned again to reconnect.") },
            confirmButton = { TextButton(onClick = {
                cloudBusy = true
                cloudVm.revokeDevice(target) { error -> cloudError = error; cloudBusy = false; revokeTarget = null; pairing = null }
            }) { Text("Revoke") } },
            dismissButton = { TextButton(onClick = { revokeTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable private fun Input(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
}
