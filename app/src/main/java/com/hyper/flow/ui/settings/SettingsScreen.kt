package com.hyper.flow.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.data.SafetyPinViewModel
import com.hyper.flow.data.ThresholdValidator
import com.hyper.flow.device.MeasurementUnits
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.TimeFormat
import com.hyper.flow.device.WifiConnectionState
import com.hyper.flow.device.resolveDeviceWifiState
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.security.PinChangeDialog
import com.hyper.flow.ui.security.PinSetupDialog
import com.hyper.flow.ui.security.PinVerifyDialog
import com.hyper.flow.ui.security.rememberPinGuard
import com.hyper.flow.ui.theme.HfDemoModeBanner
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.ThemeMode
import com.hyper.flow.ui.theme.ThemeViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class TroubleshootItem(val title: String, val steps: String)

private val troubleshootingItems = listOf(
    TroubleshootItem(
        title = "Device shows Offline",
        steps = "Verify the ESP8266 controller has steady power and is within 2.4 GHz Wi-Fi range. Your tank automation continues safely on the device while reconnecting.",
    ),
    TroubleshootItem(
        title = "Ultrasonic Sensor Error",
        steps = "Check that the ultrasonic sensor lens is clean, dry, and mounted straight above the water surface without obstacles or tank walls blocking its beam.",
    ),
    TroubleshootItem(
        title = "Pump Not Starting or Malfunction",
        steps = "Confirm the mode is set to Manual for direct starts, verify no active ultrasonic fault is locking the relay, and check physical switch wiring and mains power.",
    ),
    TroubleshootItem(
        title = "Power Interruption Recovery",
        steps = "After a power outage, HyperFlow automatically reconnects to Wi-Fi, re-reads the ultrasonic tank level, and resumes safe Auto/Manual control without manual reset.",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onLogout: () -> Unit,
    onPairDevice: () -> Unit = {},
    onUpdateWifi: () -> Unit = {},
    themeVm: ThemeViewModel = viewModel(),
    vm: SettingsViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
    pinVm: SafetyPinViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val theme by themeVm.mode.collectAsState()
    val config by vm.config.collectAsState()
    val demoState by SimulatedDevice.state.collectAsState()
    val demoActive = config.demoMode || demoState.simulated
    val pinState by pinVm.state.collectAsState()
    val pinGuard = rememberPinGuard(pinVm)

    val cloudState by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedId by cloudVm.selectedDeviceId.collectAsState()
    val status by cloudVm.selectedStatus.collectAsState()
    val accountEmail = cloudVm.accountEmail.orEmpty()

    val context = LocalContext.current
    val prefs = remember(context) { AppPrefs(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val reducedMotion by prefs.reducedMotion.collectAsState(initial = false)

    val notificationPermission = remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationPermission.value = it
    }

    val selectedDevice = remember(devices, selectedId) { devices.firstOrNull { it.id == selectedId } }
    var deviceName by remember { mutableStateOf("") }
    LaunchedEffect(selectedDevice?.id, selectedDevice?.name) {
        deviceName = selectedDevice?.name.orEmpty()
    }

    var lowWarnInput by remember(config) { mutableStateOf(config.lowWarnPct.toString()) }
    var criticalLowInput by remember(config) { mutableStateOf(config.criticalLowPct.toString()) }
    var highWarnInput by remember(config) { mutableStateOf(config.highWarnPct.toString()) }
    var alertsSaved by remember { mutableStateOf(false) }

    var tokenRotatedNotice by remember { mutableStateOf(false) }
    var showAdvancedSecurity by remember { mutableStateOf(false) }
    var expandedTipIndex by remember { mutableIntStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revokeTarget by remember { mutableStateOf<String?>(null) }

    // Safety PIN management dialog state
    var showPinSetup by remember { mutableStateOf(false) }
    var showPinChange by remember { mutableStateOf(false) }
    var showPinRemoveVerify by remember { mutableStateOf(false) }
    var showPinDisableVerify by remember { mutableStateOf(false) }
    var pinNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pinNotice) {
        if (pinNotice != null) {
            delay(3000)
            pinNotice = null
        }
    }

    LaunchedEffect(alertsSaved) {
        if (alertsSaved) {
            delay(2500)
            alertsSaved = false
        }
    }

    val draftAlertsConfig = remember(config, lowWarnInput, criticalLowInput, highWarnInput) {
        config.copy(
            lowWarnPct = lowWarnInput.toIntOrNull() ?: 0,
            criticalLowPct = criticalLowInput.toIntOrNull() ?: 0,
            highWarnPct = highWarnInput.toIntOrNull() ?: 0,
        )
    }
    val alertErrors = remember(draftAlertsConfig) {
        ThresholdValidator.validate(draftAlertsConfig)["thresholds"]
    }
    val alertsChanged = draftAlertsConfig.lowWarnPct != config.lowWarnPct ||
        draftAlertsConfig.criticalLowPct != config.criticalLowPct ||
        draftAlertsConfig.highWarnPct != config.highWarnPct

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HyperFlowSpacing.lg, vertical = HyperFlowSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HyperFlowSpacing.md),
    ) {
        // Header
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Settings",
                color = colors.textPrimary,
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Device connection, alerts, preferences, and support",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        // 1. Device Status & Connection
        HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(0)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Router, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    Text("Device & Connection", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                }
                HfStatusBadge(
                    text = if (demoActive) "Demo Isolated" else cloudState.friendlyLabel(),
                    color = when {
                        demoActive -> colors.warning
                        cloudState == CloudState.CONNECTED -> colors.success
                        else -> colors.warning
                    },
                )
            }
            Spacer(Modifier.height(10.dp))

            if (demoActive) {
                HfDemoModeBanner(label = "Demo Mode Active · External ESP8266 & cloud commands are isolated")
                Spacer(Modifier.height(10.dp))
            }

            val activeDevices = devices.filterNot { it.revoked }
            if (activeDevices.isEmpty()) {
                Text(
                    text = "No HyperFlow controller is paired yet. Pair your ESP8266 device to monitor live tank levels.",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                activeDevices.forEach { device ->
                    val online = device.lastSeenMs?.let { System.currentTimeMillis() - it < com.hyper.flow.device.DEFAULT_HEARTBEAT_TIMEOUT_MS } == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { cloudVm.selectDevice(device.id) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(
                            selected = selectedId == device.id,
                            onClick = { cloudVm.selectDevice(device.id) },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.name, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                            val ageSec = device.lastSeenMs?.let { ((System.currentTimeMillis() - it).coerceAtLeast(0) / 1000) }
                            Text(
                                text = if (online) "Online · updated ${ageSec}s ago" else ageSec?.let { "Offline · last seen ${it}s ago" } ?: "Waiting for first report",
                                color = if (online) colors.success else colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (selectedDevice != null && !selectedDevice.revoked) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = colors.border)
                Spacer(Modifier.height(10.dp))

                // Connection diagnostics summary
                val wifiConnState = resolveDeviceWifiState(
                    hasPairedDevice = true,
                    deviceRevoked = selectedDevice.revoked,
                    lastSeenMs = selectedDevice.lastSeenMs,
                    nowMs = System.currentTimeMillis(),
                    cloudState = cloudState,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Wi-Fi Status", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = wifiConnState.label,
                        color = when (wifiConnState) {
                            WifiConnectionState.CONNECTED -> colors.success
                            WifiConnectionState.AUTH_FAILED -> colors.danger
                            WifiConnectionState.WIFI_NOT_CONFIGURED -> colors.textMuted
                            else -> colors.warning
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Wi-Fi Signal", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = status?.wifiRssi?.let { "${signalQuality(it)} ($it dBm)" } ?: "—",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Firmware", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = status?.firmwareVersion ?: "Unknown",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Ultrasonic Sensor", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = status?.ultrasonicStatus?.let { st ->
                            val dist = status?.distanceCm?.let { String.format(java.util.Locale.US, " (%.1f cm)", it) }.orEmpty()
                            "$st$dist"
                        } ?: "—",
                        color = if (status?.ultrasonicStatus == "OK") colors.success else colors.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Pump & Relay", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = listOfNotNull(status?.relayOutputState ?: status?.pumpStatus, status?.pumpMode)
                            .takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "—",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Controller Uptime", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = status?.uptimeSeconds?.let { sec ->
                            val h = sec / 3600
                            val m = (sec % 3600) / 60
                            val s = sec % 60
                            if (h > 0) "${h}h ${m}m" else if (m > 0) "${m}m ${s}s" else "${s}s"
                        } ?: "—",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Power Recovery", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text("Auto-resume enabled", color = colors.success, style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("Controller Name") },
                    singleLine = true,
                    trailingIcon = {
                        if (deviceName.isNotEmpty()) {
                            IconButton(onClick = { deviceName = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Clear controller name")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.border,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("settings_device_name_input"),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !demoActive && !busy && deviceName.isNotBlank() && deviceName.trim() != selectedDevice.name,
                        onClick = {
                            if (demoActive) return@OutlinedButton
                            busy = true
                            error = null
                            val nextName = deviceName.trim()
                            cloudVm.renameDevice(selectedDevice.id, nextName) { err ->
                                error = err
                                busy = false
                                if (err == null) {
                                    cloudVm.syncDeviceParameters(
                                        selectedDevice.id,
                                        org.json.JSONObject().put("controllerName", nextName),
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Save Name")
                    }
                    OutlinedButton(
                        enabled = !demoActive && !busy,
                        onClick = {
                            if (!demoActive) cloudVm.refreshDeviceStatus(selectedDevice.id) { error = it }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    enabled = !demoActive && !busy,
                    onClick = {
                        if (demoActive) return@OutlinedButton
                        pinGuard.requirePin(
                            title = "Delete Controller",
                            reason = "Enter your Safety PIN to remove ${selectedDevice.name} from your account.",
                        ) {
                            revokeTarget = selectedDevice.id
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("settings_delete_controller_button"),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete Controller", color = colors.danger)
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                enabled = !demoActive && !busy && cloudState == CloudState.CONNECTED,
                onClick = onPairDevice,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_pair_device_button"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (demoActive) "Exit Demo Mode to Pair ESP8266" else "Pair HyperFlow Device")
            }

            if (selectedDevice != null && !selectedDevice.revoked) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    enabled = !demoActive && !busy,
                    onClick = onUpdateWifi,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_update_wifi_button"),
                ) {
                    Icon(Icons.Outlined.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Change Wi-Fi / Hotspot (USB OTG)")
                }
            }

            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = colors.danger, style = MaterialTheme.typography.bodySmall)
            }
        }

        // 1b. Safety PIN Protection Card
        HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(1).testTag("settings_safety_pin_card")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    Text("Safety PIN Protection", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                }
                HfStatusBadge(
                    text = when {
                        !pinState.enabled -> "Disabled"
                        pinState.hasPin -> "Protected"
                        else -> "Setup needed"
                    },
                    color = when {
                        !pinState.enabled -> colors.textMuted
                        pinState.hasPin -> colors.success
                        else -> colors.warning
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Require 4-digit PIN", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Protects pump ON, mode switches, thresholds, and credentials in both Live and Demo modes",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = pinState.enabled,
                    onCheckedChange = { wantEnabled ->
                        if (wantEnabled) {
                            pinVm.setEnabled(true)
                            if (!pinState.hasPin) showPinSetup = true
                        } else {
                            if (pinState.hasPin) {
                                showPinDisableVerify = true
                            } else {
                                pinVm.setEnabled(false)
                            }
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = colors.primary,
                        checkedThumbColor = colors.onPrimary,
                    ),
                    modifier = Modifier.testTag("settings_pin_enabled_switch"),
                )
            }

            Spacer(Modifier.height(12.dp))
            if (!pinState.hasPin) {
                Button(
                    onClick = { showPinSetup = true },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_pin_setup_button"),
                ) {
                    Text("Set 4-Digit Safety PIN")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showPinChange = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).testTag("settings_pin_change_button"),
                    ) {
                        Text("Change PIN")
                    }
                    OutlinedButton(
                        onClick = { showPinRemoveVerify = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).testTag("settings_pin_remove_button"),
                    ) {
                        Text("Remove PIN", color = colors.danger)
                    }
                }
            }

            pinNotice?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(msg, color = colors.success, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "Emergency Pump OFF is never blocked by PIN.",
                color = colors.textMuted,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        // 2. Alert Thresholds & Notifications
        HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(1)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text("Notifications & Warning Levels", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))

            if (Build.VERSION.SDK_INT >= 33 && !notificationPermission.value) {
                OutlinedButton(
                    onClick = { permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Enable Android Alert Notifications")
                }
                Spacer(Modifier.height(10.dp))
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.success.copy(alpha = 0.10f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(16.dp))
                    Text("System notifications enabled", color = colors.success, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPercentField(
                    label = "Critical (%)",
                    value = criticalLowInput,
                    onValueChange = { criticalLowInput = it.filter(Char::isDigit).take(3) },
                    modifier = Modifier.weight(1f),
                )
                CompactPercentField(
                    label = "Low (%)",
                    value = lowWarnInput,
                    onValueChange = { lowWarnInput = it.filter(Char::isDigit).take(3) },
                    modifier = Modifier.weight(1f),
                )
                CompactPercentField(
                    label = "Full (%)",
                    value = highWarnInput,
                    onValueChange = { highWarnInput = it.filter(Char::isDigit).take(3) },
                    modifier = Modifier.weight(1f),
                )
            }

            if (alertErrors != null) {
                Spacer(Modifier.height(6.dp))
                Text(alertErrors, color = colors.danger, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        vm.save(draftAlertsConfig) { ok -> if (ok) alertsSaved = true }
                    },
                    enabled = alertsChanged && alertErrors == null,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text("Save Alert Levels")
                }
                if (alertsSaved) {
                    Text("Saved", color = colors.success, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // 3. Appearance & Motion
        HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(2)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Palette, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text("Appearance & Motion", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = theme == mode,
                        onClick = { themeVm.set(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = ThemeMode.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.primaryContainer,
                            activeContentColor = colors.primary,
                            inactiveContainerColor = colors.surfaceElevated.copy(alpha = 0.35f),
                            inactiveContentColor = colors.textMuted,
                            activeBorderColor = colors.primary,
                            inactiveBorderColor = colors.border,
                        ),
                        modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}"),
                    ) {
                        Text(mode.name.lowercase().replaceFirstChar(Char::uppercase))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Reduced animations", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    Text("Minimize wave motion and screen transitions", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = reducedMotion,
                    onCheckedChange = { value -> scope.launch { prefs.setReducedMotion(value) } },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = colors.primary,
                        checkedThumbColor = colors.onPrimary,
                    ),
                    modifier = Modifier.testTag("settings_reduced_motion_switch"),
                )
            }
        }

        // 4. Units & Time Format
        HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(3)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text("Units & Display", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))

            Text("Measurement units", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                MeasurementUnits.entries.forEachIndexed { index, unit ->
                    SegmentedButton(
                        selected = config.measurementUnits == unit,
                        onClick = { vm.save(config.copy(measurementUnits = unit)) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = MeasurementUnits.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.primaryContainer,
                            activeContentColor = colors.primary,
                            inactiveContainerColor = colors.surfaceElevated.copy(alpha = 0.35f),
                            inactiveContentColor = colors.textMuted,
                            activeBorderColor = colors.primary,
                            inactiveBorderColor = colors.border,
                        ),
                    ) {
                        Text(if (unit == MeasurementUnits.METRIC) "Metric (cm · L)" else "Imperial (in · gal)")
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Time format", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TimeFormat.entries.forEachIndexed { index, fmt ->
                    SegmentedButton(
                        selected = config.timeFormat == fmt,
                        onClick = { vm.save(config.copy(timeFormat = fmt)) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = TimeFormat.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.primaryContainer,
                            activeContentColor = colors.primary,
                            inactiveContainerColor = colors.surfaceElevated.copy(alpha = 0.35f),
                            inactiveContentColor = colors.textMuted,
                            activeBorderColor = colors.primary,
                            inactiveBorderColor = colors.border,
                        ),
                    ) {
                        Text(if (fmt == TimeFormat.TWELVE_HOUR) "12-hour" else "24-hour")
                    }
                }
            }
        }

        // 5. Troubleshooting Guide
        HfSurfaceCard(
            modifier = Modifier.fillMaxWidth().staggerIn(4),
            contentPadding = PaddingValues(HyperFlowSpacing.lg),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text("Troubleshooting", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            troubleshootingItems.forEachIndexed { index, tip ->
                val expanded = expandedTipIndex == index
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expandedTipIndex = if (expanded) -1 else index }
                        .padding(vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = tip.title,
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (expanded) "Collapse" else "Expand",
                            tint = colors.textMuted,
                        )
                    }
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Text(
                            text = tip.steps,
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (index < troubleshootingItems.lastIndex) {
                    HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
                }
            }
        }

        // 6. Account & Advanced Device Security
        HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(5)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.AccountCircle, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = accountEmail.ifBlank { if (demoActive) "Demo Session" else "HyperFlow Account" },
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = if (accountEmail.isBlank()) "Local demo — not signed into cloud" else "Authenticated session",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(
                    onClick = onLogout,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("settings_signout_button"),
                ) {
                    Text(if (accountEmail.isBlank()) "Sign in" else "Sign out")
                }
            }

            if (selectedDevice != null && !selectedDevice.revoked) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = colors.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvancedSecurity = !showAdvancedSecurity }
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Security, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
                        Text("Device Credential Security", color = colors.textMuted, style = MaterialTheme.typography.labelLarge)
                    }
                    Icon(
                        imageVector = if (showAdvancedSecurity) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = colors.textMuted,
                    )
                }

                AnimatedVisibility(visible = showAdvancedSecurity) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Device ID: ${selectedDevice.id}",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !demoActive && !busy,
                                onClick = {
                                    if (demoActive) return@OutlinedButton
                                    pinGuard.requirePin(
                                        title = "Confirm Token Rotation",
                                        reason = "Generate a new credential token for ${selectedDevice.name}.",
                                    ) {
                                        busy = true
                                        error = null
                                        cloudVm.rotateCredential(selectedDevice.id) { token, issue ->
                                            tokenRotatedNotice = token != null && issue == null
                                            error = issue
                                            busy = false
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text("Rotate Token") }
                            OutlinedButton(
                                enabled = !demoActive && !busy,
                                onClick = {
                                    if (demoActive) return@OutlinedButton
                                    pinGuard.requirePin(
                                        title = "Confirm Device Revoke",
                                        reason = "Verify your Safety PIN before revoking ${selectedDevice.name}.",
                                    ) {
                                        revokeTarget = selectedDevice.id
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text("Revoke", color = colors.danger) }
                        }

                        if (tokenRotatedNotice) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.warning.copy(alpha = 0.12f))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Device credential rotated securely. Tokens are never displayed in the UI — re-provision this controller over USB OTG to apply a new active credential.",
                                    color = colors.warning,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. Debug Demonstration Preview Settings (compiled only in debug builds)
        DeveloperDemoSettings(config, vm)

        Spacer(Modifier.height(8.dp))
    }

    revokeTarget?.let { id ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("Revoke device access?") },
            text = { Text("This immediately disables this controller's credentials and stops future telemetry and commands.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        busy = true
                        cloudVm.revokeDevice(id) {
                            error = it
                            busy = false
                            revokeTarget = null
                            if (it == null) tokenRotatedNotice = false
                        }
                    },
                ) { Text("Revoke", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { revokeTarget = null }) { Text("Cancel") }
            },
        )
    }

    if (showPinSetup) {
        PinSetupDialog(
            onDismiss = { showPinSetup = false },
            onPinCreated = { pin ->
                pinVm.setupPin(pin) { ok ->
                    showPinSetup = false
                    if (ok) pinNotice = "4-digit Safety PIN enabled."
                }
            },
        )
    }

    if (showPinChange) {
        PinChangeDialog(
            onDismiss = { showPinChange = false },
            onVerifyCurrent = { pin, onResult -> pinVm.verifyPin(pin, onResult) },
            onChangeConfirmed = { current, next, onResult ->
                pinVm.changePin(current, next) { ok ->
                    if (ok) pinNotice = "Safety PIN updated."
                    onResult(ok)
                }
            },
        )
    }

    if (showPinRemoveVerify) {
        PinVerifyDialog(
            title = "Remove Safety PIN",
            subtitle = "Enter your current 4-digit PIN to remove it.",
            onDismiss = { showPinRemoveVerify = false },
            onVerify = { pin, onResult ->
                pinVm.removePin(pin) { ok ->
                    onResult(ok)
                    if (ok) {
                        showPinRemoveVerify = false
                        pinNotice = "Safety PIN removed."
                    }
                }
            },
        )
    }

    if (showPinDisableVerify) {
        PinVerifyDialog(
            title = "Disable Safety PIN Lock",
            subtitle = "Enter your current 4-digit PIN to disable control protection.",
            onDismiss = { showPinDisableVerify = false },
            onVerify = { pin, onResult ->
                pinVm.verifyPin(pin) { ok ->
                    onResult(ok)
                    if (ok) {
                        pinVm.setEnabled(false)
                        showPinDisableVerify = false
                        pinNotice = "Safety PIN protection disabled."
                    }
                }
            },
        )
    }
}

@Composable
private fun CompactPercentField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.border,
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
        ),
        modifier = modifier,
    )
}

private fun signalQuality(rssi: Long): String = when {
    rssi >= -60 -> "Strong"
    rssi >= -72 -> "Good"
    rssi >= -82 -> "Fair"
    else -> "Weak"
}

private fun CloudState.friendlyLabel(): String = when (this) {
    CloudState.NOT_CONFIGURED -> "Not configured"
    CloudState.SIGNED_OUT -> "Signed out"
    CloudState.CONNECTING -> "Connecting"
    CloudState.CONNECTED -> "Connected"
    CloudState.OFFLINE -> "Offline"
    CloudState.SYNCING -> "Syncing"
    CloudState.SYNC_FAILED -> "Sync unavailable"
}
