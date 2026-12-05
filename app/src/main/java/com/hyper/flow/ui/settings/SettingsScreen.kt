package com.hyper.flow.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.DeviceProvisioning
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.device.*
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.ui.theme.ThemeMode
import com.hyper.flow.ui.theme.ThemeViewModel

@Composable
fun SettingsScreen(onLogout: () -> Unit, themeVm: ThemeViewModel = viewModel(), vm: SettingsViewModel = viewModel(), cloudVm: CloudViewModel = viewModel()) {
    val theme by themeVm.mode.collectAsState()
    val config by vm.config.collectAsState()
    val errors by vm.errors.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedId by cloudVm.selectedDeviceId.collectAsState()
    val status by cloudVm.selectedStatus.collectAsState()
    val accountEmail = cloudVm.accountEmail.orEmpty()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion by AppPrefs(context).reducedMotion.collectAsState(initial = false)
    val notificationPermission = remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationPermission.value = it }
    val clipboard = LocalClipboardManager.current
    var name by remember(config) { mutableStateOf(config.name) }
    var shape by remember(config) { mutableStateOf(config.shape) }
    var units by remember(config) { mutableStateOf(config.measurementUnits) }
    var time by remember(config) { mutableStateOf(config.timeFormat) }
    var cap by remember(config) { mutableStateOf(config.capacityLitres?.toString().orEmpty()) }
    var height by remember(config) { mutableStateOf(config.heightCm.toString()) }
    var width by remember(config) { mutableStateOf(config.widthCm.toString()) }
    var length by remember(config) { mutableStateOf(config.lengthCm.toString()) }
    var diameter by remember(config) { mutableStateOf(config.diameterCm.toString()) }
    var mount by remember(config) { mutableStateOf(config.sensorMountingDistanceCm.toString()) }
    var emptyCal by remember(config) { mutableStateOf(config.calibrationEmptyCm.toString()) }
    var fullCal by remember(config) { mutableStateOf(config.calibrationFullCm.toString()) }
    var pumpOn by remember(config) { mutableStateOf(config.pumpOnPct.toString()) }
    var pumpOff by remember(config) { mutableStateOf(config.pumpOffPct.toString()) }
    var low by remember(config) { mutableStateOf(config.lowWarnPct.toString()) }
    var critical by remember(config) { mutableStateOf(config.criticalLowPct.toString()) }
    var high by remember(config) { mutableStateOf(config.highWarnPct.toString()) }
    var runtime by remember(config) { mutableStateOf((config.maxRuntimeSec / 60).toString()) }
    var automatic by remember(config) { mutableStateOf(config.automaticEnabled) }
    var deviceName by remember(selectedId, devices) { mutableStateOf(devices.firstOrNull { it.id == selectedId }?.name.orEmpty()) }
    var pairingName by remember { mutableStateOf("HyperFlow ESP8266") }
    var provision by remember { mutableStateOf<DeviceProvisioning?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revokeTarget by remember { mutableStateOf<String?>(null) }
    val distanceUnit = if (units == MeasurementUnits.METRIC) "cm" else "in"
    val capacityUnit = if (units == MeasurementUnits.METRIC) "L" else "gal"
    val distanceFactor = if (units == MeasurementUnits.METRIC) 1f else 2.54f
    val capacityFactor = if (units == MeasurementUnits.METRIC) 1f else 3.78541f
    fun convertDisplay(value: String, oldFactor: Float, newFactor: Float) = value.toFloatOrNull()?.let { (it * oldFactor / newFactor).toString() } ?: value
    fun changeUnits(next: MeasurementUnits) {
        if (next == units) return
        val oldD = if (units == MeasurementUnits.METRIC) 1f else 2.54f
        val newD = if (next == MeasurementUnits.METRIC) 1f else 2.54f
        val oldC = if (units == MeasurementUnits.METRIC) 1f else 3.78541f
        val newC = if (next == MeasurementUnits.METRIC) 1f else 3.78541f
        height = convertDisplay(height, oldD, newD); width = convertDisplay(width, oldD, newD)
        length = convertDisplay(length, oldD, newD); diameter = convertDisplay(diameter, oldD, newD)
        mount = convertDisplay(mount, oldD, newD); emptyCal = convertDisplay(emptyCal, oldD, newD)
        fullCal = convertDisplay(fullCal, oldD, newD); cap = convertDisplay(cap, oldC, newC)
        units = next; vm.changed()
    }

    fun makeConfig() = TankConfig(
        name = name.trim(), shape = shape, capacityLitres = cap.toFloatOrNull()?.times(capacityFactor),
        heightCm = (height.toFloatOrNull() ?: 0f) * distanceFactor, widthCm = (width.toFloatOrNull() ?: 0f) * distanceFactor,
        lengthCm = (length.toFloatOrNull() ?: 0f) * distanceFactor, diameterCm = (diameter.toFloatOrNull() ?: 0f) * distanceFactor,
        sensorMountingDistanceCm = (mount.toFloatOrNull() ?: -1f) * distanceFactor,
        calibrationEmptyCm = (emptyCal.toFloatOrNull() ?: -1f) * distanceFactor,
        calibrationFullCm = (fullCal.toFloatOrNull() ?: -1f) * distanceFactor,
        pumpOnPct = pumpOn.toIntOrNull() ?: 0, pumpOffPct = pumpOff.toIntOrNull() ?: 0,
        lowWarnPct = low.toIntOrNull() ?: 0, criticalLowPct = critical.toIntOrNull() ?: 0, highWarnPct = high.toIntOrNull() ?: 0,
        automaticEnabled = automatic, maxRuntimeSec = (runtime.toIntOrNull() ?: 0) * 60,
        measurementUnits = units, timeFormat = time, demoMode = config.demoMode
    )
    fun saveAll() {
        val value = makeConfig()
        vm.save(value) { valid ->
            if (valid && selectedId != null) {
                cloudVm.updateDeviceConfig(selectedId!!, if (automatic) "AUTO" else "MANUAL", value.pumpOnPct, value.pumpOffPct, value.maxRuntimeSec) { result -> error = result }
            }
        }
    }
    val formSaved = makeConfig() == config

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)

        SectionTitle("Account", "Firebase Authentication")
        HfCard(Modifier.fillMaxWidth()) {
            Text(accountEmail.ifBlank { "Firebase account" }, color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Text("${cloudState.label()} · Account session managed by Firebase", color = if (cloudState == CloudState.CONNECTED) HfColors.Success else HfColors.TextMuted)
            OutlinedButton(onClick = onLogout) { Text("Sign out") }
        }

        SectionTitle("Device Management", "Pairing, status and device credentials")
        HfCard(Modifier.fillMaxWidth()) {
            Text("Registered hardware", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            if (devices.none { !it.revoked }) Text("No device is paired. Add a real HyperFlow device to enable genuine readings and pump controls.", color = HfColors.TextMuted)
            devices.forEach { device ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RadioButton(selected = selectedId == device.id, enabled = !device.revoked, onClick = { cloudVm.selectDevice(device.id) })
                    Column(Modifier.weight(1f)) {
                        Text(device.name + if (device.revoked) " · revoked" else "", color = HfColors.TextPrimary)
                        val age = device.lastSeenMs?.let { ((System.currentTimeMillis() - it).coerceAtLeast(0) / 1000) }
                        Text("${device.id} · ${age?.let { "last seen ${it}s ago" } ?: "waiting for first report"}", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = !busy && !device.revoked, onClick = {
                        busy = true; error = null
                        cloudVm.rotateCredential(device.id) { token, issue -> provision = token?.let { DeviceProvisioning(device.id, device.name, it) }; error = issue; busy = false }
                    }) { Text("Rotate") }
                    TextButton(enabled = !busy && !device.revoked, onClick = { revokeTarget = device.id }) { Text("Revoke") }
                }
            }
            selectedId?.let { id ->
                val selected = devices.firstOrNull { it.id == id }
                if (selected != null) {
                    deviceName = deviceName.ifBlank { selected.name }
                    Input("Device name", deviceName) { deviceName = it }
                    OutlinedButton(enabled = !busy && deviceName.isNotBlank(), onClick = {
                        busy = true; error = null; cloudVm.renameDevice(id, deviceName.trim()) { error = it; busy = false }
                    }) { Text("Save device name") }
                    Text("${if (selected.lastSeenMs?.let { System.currentTimeMillis() - it < 20_000 } == true) "Connected" else "Offline"} · firmware ${status?.firmwareVersion ?: "unknown"} · sensor ${status?.ultrasonicStatus ?: "waiting"}", color = HfColors.TextMuted)
                    status?.faultCodes?.takeIf { it.isNotEmpty() }?.let { Text("Faults: ${it.joinToString()}", color = HfColors.Danger) }
                    OutlinedButton(enabled = !busy, onClick = { cloudVm.refreshDeviceStatus(id) { error = it } }) { Text("Refresh status") }
                }
            }
        }
        HfCard(Modifier.fillMaxWidth()) {
            Text("Add / Pair Real Device", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Text("Register a device, then provision its one-time token over USB. Keep pump power disconnected while wiring and commissioning.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            Input("New device name", pairingName) { pairingName = it }
            Button(enabled = !busy && pairingName.isNotBlank() && cloudState == CloudState.CONNECTED, onClick = {
                busy = true; error = null; provision = null
                cloudVm.registerDevice(pairingName.trim()) { created, issue -> provision = created; error = issue; busy = false }
            }) { Text(if (busy) "Working…" else "Add device") }
            provision?.let { item ->
                Text("One-time token · save it now; it is shown only in this session", color = HfColors.Warning)
                Text("ID: ${item.id}", color = HfColors.TextPrimary)
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(item.id)) }) { Text("Copy device ID") }
                Text("Token: ${item.token}", color = HfColors.TextPrimary)
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(item.token)) }) { Text("Copy token") }
            }
            error?.let { Text(it, color = HfColors.Danger) }
        }

        SectionTitle("Tank Configuration", "Geometry and measured sensor calibration")
        HfCard(Modifier.fillMaxWidth()) {
            Input("Tank name", name) { name = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TankShape.entries.forEach { choice -> FilterChip(shape == choice, { shape = choice }, label = { Text(if (choice == TankShape.RECTANGULAR) "Rectangular" else "Cylindrical") }) } }
            Input("Height ($distanceUnit)", height) { height = it }
            if (shape == TankShape.RECTANGULAR) { Input("Width ($distanceUnit)", width) { width = it }; Input("Length ($distanceUnit)", length) { length = it } }
            else Input("Diameter ($distanceUnit)", diameter) { diameter = it }
            Input("Capacity ($capacityUnit; blank if unset)", cap) { cap = it }
            Input("Sensor mounting distance ($distanceUnit)", mount) { mount = it }
            Text("Calibration uses measured empty and full sensor distances.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            Input("Empty reading ($distanceUnit)", emptyCal) { emptyCal = it }
            Input("Full reading ($distanceUnit)", fullCal) { fullCal = it }
        }

        SectionTitle("Pump & Automation", "Device-side safety limits remain authoritative")
        HfCard(Modifier.fillMaxWidth()) {
            Input("Pump ON threshold (%)", pumpOn) { pumpOn = it }; Input("Pump OFF threshold (%)", pumpOff) { pumpOff = it }
            Input("Maximum pump runtime (minutes)", runtime) { runtime = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column { Text("Automatic mode enabled", color = HfColors.TextPrimary); Text("When off, the selected device uses manual mode.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall) }
                Switch(automatic, { automatic = it })
            }
            errors.values.forEach { Text(it, color = HfColors.Danger, style = MaterialTheme.typography.bodySmall) }
            Text("Changes are saved locally and pump thresholds are synchronized to the selected device.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle("Alerts & Notifications", "Warning thresholds and Android notifications")
        HfCard(Modifier.fillMaxWidth()) {
            Input("Low-water warning (%)", low) { low = it }; Input("Critical low-water warning (%)", critical) { critical = it }; Input("High-water warning (%)", high) { high = it }
            if (Build.VERSION.SDK_INT >= 33 && !notificationPermission.value) OutlinedButton(onClick = { permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Enable safety notifications") }
            else Text("Safety notifications ${if (notificationPermission.value) "enabled" else "unavailable"}", color = HfColors.TextMuted)
        }

        SectionTitle("Appearance & Accessibility", "Theme and motion preferences")
        HfCard(Modifier.fillMaxWidth()) {
            Text("Theme", color = HfColors.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ThemeMode.entries.forEach { choice -> FilterChip(theme == choice, { themeVm.set(choice) }, label = { Text(choice.name.lowercase().replaceFirstChar(Char::uppercase)) }) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column { Text("Reduced animations", color = HfColors.TextPrimary); Text("Reduce decorative movement and transitions.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall) }
                Switch(reducedMotion, { value -> scope.launch { AppPrefs(context).setReducedMotion(value) } })
            }
        }

        SectionTitle("Regional Preferences", "Units and clock format")
        HfCard(Modifier.fillMaxWidth()) {
            Text("Measurement units", color = HfColors.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MeasurementUnits.entries.forEach { choice -> FilterChip(units == choice, { changeUnits(choice) }, label = { Text(if (choice == MeasurementUnits.METRIC) "Metric" else "Imperial") }) } }
            Text("Time format", color = HfColors.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TimeFormat.entries.forEach { choice -> FilterChip(time == choice, { time = choice }, label = { Text(if (choice == TimeFormat.TWELVE_HOUR) "12 hour" else "24 hour") }) } }
        }

        DeveloperDemoSettings(config, vm)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = ::saveAll) { Text("Save settings") }
            OutlinedButton(onClick = { vm.reset() }) { Text("Reset settings") }
            Text(if (formSaved) "Saved" else "Unsaved changes", color = if (formSaved) HfColors.Success else HfColors.Warning, modifier = Modifier.align(Alignment.CenterVertically))
        }
        Text("Tank dimensions and regional display preferences are stored locally. Pump safety configuration is sent to your selected device through the authenticated backend.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
    revokeTarget?.let { id ->
        AlertDialog(onDismissRequest = { revokeTarget = null }, title = { Text("Revoke device?") }, text = { Text("This immediately disables this device credential and prevents future telemetry and commands.") },
            confirmButton = { TextButton(onClick = { busy = true; cloudVm.revokeDevice(id) { error = it; busy = false; revokeTarget = null; if (it == null) provision = null } }) { Text("Revoke") } },
            dismissButton = { TextButton(onClick = { revokeTarget = null }) { Text("Cancel") } })
    }
}

@Composable private fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = HfColors.TextPrimary, style = MaterialTheme.typography.titleLarge)
        Text(subtitle, color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun Input(label: String, value: String, onChange: (String) -> Unit = {}) {
    val type = if (label.contains("name", true)) KeyboardType.Text else KeyboardType.Decimal
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth())
}

private fun CloudState.label() = when (this) {
    CloudState.NOT_CONFIGURED -> "Firebase not configured"
    CloudState.SIGNED_OUT -> "Signed out"
    CloudState.CONNECTING -> "Connecting"
    CloudState.CONNECTED -> "Connected"
    CloudState.OFFLINE -> "Offline"
    CloudState.SYNCING -> "Syncing"
    CloudState.SYNC_FAILED -> "Cloud sync failed"
}
