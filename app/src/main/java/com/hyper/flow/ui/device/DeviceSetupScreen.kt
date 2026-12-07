package com.hyper.flow.ui.device

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.widget.Toast
import com.hyper.flow.BuildConfig
import com.hyper.flow.cloud.CloudDevice
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.device.ProvisioningStep
import com.hyper.flow.device.HyperFlowDebugLog
import com.hyper.flow.ui.splash.HyperFlowLogo
import com.hyper.flow.device.SetupMode
import com.hyper.flow.device.UsbActionMode
import com.hyper.flow.device.WifiConnectionState
import com.hyper.flow.device.wifiDisconnectReasonLabel
import com.hyper.flow.device.wifiRawStatusLabel
import com.hyper.flow.device.evaluateUsbProvisioningReadiness
import com.hyper.flow.device.evaluateUsbWifiUpdateReadiness
import com.hyper.flow.device.isRecentHeartbeat
import com.hyper.flow.device.resolveDeviceWifiState
import com.hyper.flow.ui.theme.HfResponsiveContainer
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import kotlinx.coroutines.delay

private const val HEARTBEAT_TIMEOUT_MS = com.hyper.flow.device.DEFAULT_HEARTBEAT_TIMEOUT_MS

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSetupScreen(
    cloudVm: CloudViewModel,
    onContinue: () -> Unit,
    onLogout: () -> Unit,
    initialMode: SetupMode = SetupMode.SAME_WIFI,
    initialUsbAction: UsbActionMode = UsbActionMode.INITIAL_SETUP,
    provisioningVm: DeviceProvisioningViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val cloudState by cloudVm.state.collectAsStateWithLifecycle()
    val devices by cloudVm.devices.collectAsStateWithLifecycle()
    val selectedId by cloudVm.selectedDeviceId.collectAsStateWithLifecycle()
    val ui by provisioningVm.uiState.collectAsStateWithLifecycle()
    val debugLines by HyperFlowDebugLog.lines.collectAsStateWithLifecycle()
    var showDebugOverlay by rememberSaveable { mutableStateOf(false) }
    var deleteDeviceTarget by remember { mutableStateOf<CloudDevice?>(null) }

    LaunchedEffect(initialMode, initialUsbAction) {
        provisioningVm.initializeForLaunch(initialMode, initialUsbAction)
    }

    LaunchedEffect(cloudState, devices.size) {
        HyperFlowDebugLog.add("Cloud", "Connection state=$cloudState; visibleDevices=${devices.size}")
    }

    val active = remember(devices) { devices.filterNot { it.revoked } }
    val selectedDevice = remember(active, selectedId) { active.firstOrNull { it.id == selectedId } }
    val virtualSelected = BuildConfig.DEBUG && selectedDevice?.deviceKind == "VIRTUAL"
    var showHardwareProvisioning by rememberSaveable { mutableStateOf(initialUsbAction == UsbActionMode.UPDATE_WIFI) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        HyperFlowDebugLog.add("UI", "Device setup screen opened")
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val resolvedWifiState = remember(
        selectedDevice?.id,
        selectedDevice?.revoked,
        selectedDevice?.lastSeenMs,
        nowMs,
        cloudState,
        ui.espWifiStatus?.wifiState,
    ) {
        resolveDeviceWifiState(
            hasPairedDevice = selectedDevice != null,
            deviceRevoked = selectedDevice?.revoked == true,
            lastSeenMs = selectedDevice?.lastSeenMs,
            nowMs = nowMs,
            cloudState = cloudState,
            usbReportedState = ui.espWifiStatus?.wifiState,
            heartbeatTimeoutMs = HEARTBEAT_TIMEOUT_MS,
        )
    }

    val selectedUsb = ui.selectedUsbDevice
    val usbSetupReadiness = remember(
        cloudState,
        ui.controllerName,
        selectedUsb?.device?.deviceId,
        ui.selectedUsbPortIndex,
        selectedUsb?.portCount,
        selectedUsb?.hasPermission,
        ui.homeSsid,
        ui.homePassword,
        ui.emptyCm,
        ui.fullCm,
        ui.tankHeightCm,
        ui.isBusyForUsb,
    ) {
        evaluateUsbProvisioningReadiness(
            cloudState = cloudState,
            controllerName = ui.controllerName,
            selectedUsbDeviceId = selectedUsb?.device?.deviceId,
            selectedUsbPortIndex = ui.selectedUsbPortIndex,
            selectedUsbPortCount = selectedUsb?.portCount ?: 0,
            usbPermissionGranted = selectedUsb?.hasPermission == true,
            wifiSsid = ui.homeSsid,
            wifiPassword = ui.homePassword,
            emptyDistanceCmText = ui.emptyCm,
            fullDistanceCmText = ui.fullCm,
            tankHeightCmText = ui.tankHeightCm,
            isBusy = ui.isBusyForUsb,
        )
    }

    val usbWifiUpdateReadiness = remember(
        selectedUsb?.device?.deviceId,
        ui.selectedUsbPortIndex,
        selectedUsb?.portCount,
        selectedUsb?.hasPermission,
        ui.homeSsid,
        ui.homePassword,
        ui.isBusyForUsb,
    ) {
        evaluateUsbWifiUpdateReadiness(
            selectedUsbDeviceId = selectedUsb?.device?.deviceId,
            selectedUsbPortIndex = ui.selectedUsbPortIndex,
            selectedUsbPortCount = selectedUsb?.portCount ?: 0,
            usbPermissionGranted = selectedUsb?.hasPermission == true,
            wifiSsid = ui.homeSsid,
            wifiPassword = ui.homePassword,
            isBusy = ui.isBusyForUsb,
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.border,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
    )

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HyperFlowLogo(size = 36.dp)
                    Text(
                        text = if (ui.mode == SetupMode.USB && ui.usbActionMode == UsbActionMode.UPDATE_WIFI) {
                            "Update Controller Wi-Fi"
                        } else {
                            "Connect Controller"
                        },
                        modifier = Modifier.weight(1f),
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = { showDebugOverlay = true }) { Text("Logs") }
                    }
                }
                Text(
                    text = "Configure 2.4 GHz home Wi-Fi or Android mobile hotspot connectivity for your ESP8266 controller.",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )

                // Live Controller Wi-Fi & Cloud Connectivity Card
                HfSurfaceCard(modifier = Modifier.fillMaxWidth().testTag("wifi_connection_status_card")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.Wifi, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                            Text("ESP8266 Wi-Fi Status", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        }
                        HfStatusBadge(
                            text = resolvedWifiState.label,
                            color = when (resolvedWifiState) {
                                WifiConnectionState.CONNECTED -> colors.success
                                WifiConnectionState.AUTH_FAILED -> colors.danger
                                WifiConnectionState.NETWORK_UNAVAILABLE,
                                WifiConnectionState.RECONNECTING,
                                WifiConnectionState.CONNECTING,
                                -> colors.warning
                                WifiConnectionState.WIFI_NOT_CONFIGURED -> colors.textMuted
                            },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = resolvedWifiState.detail,
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    ui.espWifiStatus?.let { usbStatus ->
                        Spacer(Modifier.height(6.dp))
                        val ssidDisplay = usbStatus.ssid.ifBlank { "None" }
                        val rssiDisplay = usbStatus.rssi?.let { " · $it dBm" } ?: ""
                        val disconnectReason = wifiDisconnectReasonLabel(usbStatus.wifiDisconnectReason)
                        Text(
                            text = "USB diagnostic · SSID: $ssidDisplay$rssiDisplay\n" +
                                "Backend: ${if (usbStatus.backendAuthenticated) "verified" else "pending"} · Time sync: ${if (usbStatus.timeSynced) "yes" else "waiting"}\n" +
                                "Telemetry: ${usbStatus.telemetryState} · HTTP ${usbStatus.lastTelemetryHttpStatus} · ${usbStatus.telemetryAttempts} attempts\n" +
                                "Wi-Fi radio: ${wifiRawStatusLabel(usbStatus.wifiRawStatus)} (${usbStatus.wifiRawStatus})" +
                                (disconnectReason?.let { " · $it" } ?: "") + "\n" +
                                "Firmware ${usbStatus.firmwareVersion}",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                // Registered Devices Card
                HfSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Paired Devices", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        HfStatusBadge(
                            text = when (cloudState) {
                                CloudState.CONNECTED -> "Cloud Connected"
                                CloudState.CONNECTING, CloudState.SYNCING -> "Syncing"
                                CloudState.OFFLINE -> "Offline"
                                CloudState.SYNC_FAILED -> "Sync Issue"
                                CloudState.SIGNED_OUT -> "Signed Out"
                                CloudState.NOT_CONFIGURED -> "Unconfigured"
                            },
                            color = if (cloudState == CloudState.CONNECTED) colors.success else colors.warning,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    when (cloudState) {
                        CloudState.NOT_CONFIGURED -> Text("Cloud services are not configured in this build.", color = colors.danger, style = MaterialTheme.typography.bodySmall)
                        CloudState.OFFLINE -> Text("You are offline. Reconnect to the internet to register a new controller.", color = colors.warning, style = MaterialTheme.typography.bodySmall)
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
                                                "Connected · updated ${((nowMs - device.lastSeenMs!!).coerceAtLeast(0) / 1000)}s ago"
                                            } else if (device.lastSeenMs == null) {
                                                "Connecting · waiting for first report"
                                            } else {
                                                "Reconnecting · last seen ${((nowMs - device.lastSeenMs).coerceAtLeast(0) / 1000)}s ago"
                                            },
                                            color = if (online) colors.success else colors.textMuted,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    RadioButton(selected = selectedId == device.id, onClick = { cloudVm.selectDevice(device.id) })
                                    IconButton(onClick = { deleteDeviceTarget = device }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete controller", tint = colors.danger)
                                    }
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
                            Text(if (showHardwareProvisioning) "Hide ESP8266 setup" else "Configure a physical ESP8266")
                        }
                    }
                }

                if (!virtualSelected || showHardwareProvisioning) {
                    HfSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Controller Setup & Wi-Fi", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SetupMode.entries.forEach { option ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = !ui.isProvisioning) { provisioningVm.selectMode(option) }
                                        .padding(vertical = 2.dp)
                                        .testTag("mode_${option.name.lowercase()}_row"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = ui.mode == option,
                                        enabled = !ui.isProvisioning,
                                        onClick = { provisioningVm.selectMode(option) },
                                    )
                                    Text(option.label, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }

                        if (ui.mode == SetupMode.SAME_WIFI || ui.mode == SetupMode.PHONE_HOTSPOT) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = ui.controllerName,
                                onValueChange = provisioningVm::updateControllerName,
                                enabled = !ui.isProvisioning,
                                label = { Text("Controller Name") },
                                singleLine = true,
                                trailingIcon = {
                                    if (ui.controllerName.isNotEmpty() && !ui.isProvisioning) {
                                        IconButton(onClick = { provisioningVm.updateControllerName("") }) {
                                            Icon(Icons.Outlined.Clear, contentDescription = "Clear controller name")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth().testTag("controller_name_input"),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (ui.mode == SetupMode.SAME_WIFI) {
                                    "Keep your phone and controller on the same 2.4 GHz Wi-Fi network. HyperFlow scans automatically."
                                } else {
                                    "Enable your Android 2.4 GHz mobile hotspot, connect the controller to it, then scan below."
                                },
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                enabled = !ui.isScanningWifi && !ui.isProvisioning,
                                onClick = provisioningVm::scanForEsp,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (ui.isScanningWifi) "Scanning local Wi-Fi…" else "Scan Network")
                            }
                            if (ui.discoveredDevices.isEmpty() && !ui.isScanningWifi) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No controller replied. It must already be provisioned and connected to this same 2.4 GHz network. For a phone hotspot, connect the ESP8266 to that hotspot first; use USB for first-time Wi-Fi setup.",
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            ui.discoveredDevices.forEach { esp ->
                                val linkedDevice = active.firstOrNull { it.id == esp.deviceId }
                                Spacer(Modifier.height(8.dp))
                                Card(
                                    onClick = { provisioningVm.selectEspDevice(esp.chipId) },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (ui.selectedEspChipId == esp.chipId) colors.surfaceElevated else colors.surface,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = ui.selectedEspChipId == esp.chipId,
                                            onClick = { provisioningVm.selectEspDevice(esp.chipId) },
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Controller ${esp.chipId}", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = when {
                                                    linkedDevice != null -> "Already paired · ${esp.ipAddress}"
                                                    esp.pairingReady -> "Ready to pair · ${esp.ipAddress}"
                                                    else -> "Claim window closed · open over USB · ${esp.ipAddress}"
                                                },
                                                color = if (linkedDevice != null || esp.pairingReady) colors.success else colors.textMuted,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val selectedEsp = ui.discoveredDevices.firstOrNull { it.chipId == ui.selectedEspChipId }
                            val linked = selectedEsp?.let { esp -> active.firstOrNull { it.id == esp.deviceId } }
                            Button(
                                enabled = !ui.isProvisioning && cloudState == CloudState.CONNECTED && selectedEsp != null &&
                                    (selectedEsp.pairingReady || linked != null),
                                onClick = {
                                    if (linked != null) {
                                        cloudVm.selectDevice(linked.id)
                                        onContinue()
                                    } else {
                                        provisioningVm.startWirelessPairing(cloudVm)
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) {
                                Text(
                                    if (ui.isProvisioning) ui.stageMessage
                                    else if (linked != null) "Open Paired Controller"
                                    else "Pair Selected Controller",
                                )
                            }
                        } else {
                            // USB OTG Provisioning & Wi-Fi Update Section
                            Spacer(Modifier.height(8.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                UsbActionMode.entries.forEachIndexed { index, actionOption ->
                                    SegmentedButton(
                                        selected = ui.usbActionMode == actionOption,
                                        enabled = !ui.isProvisioning,
                                        onClick = { provisioningVm.selectUsbActionMode(actionOption) },
                                        shape = SegmentedButtonDefaults.itemShape(index = index, count = UsbActionMode.entries.size),
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = colors.primaryContainer,
                                            activeContentColor = colors.primary,
                                            inactiveContainerColor = colors.surfaceElevated.copy(alpha = 0.35f),
                                            inactiveContentColor = colors.textMuted,
                                            activeBorderColor = colors.primary,
                                            inactiveBorderColor = colors.border,
                                        ),
                                        modifier = Modifier.testTag("usb_action_${actionOption.name.lowercase()}"),
                                    ) {
                                        Text(actionOption.label)
                                    }
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.primaryContainer.copy(alpha = 0.45f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "2.4 GHz Wi-Fi & Mobile Hotspot Required",
                                    color = colors.primary,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(
                                    text = if (ui.usbActionMode == UsbActionMode.UPDATE_WIFI) {
                                        "Updates only the Wi-Fi SSID & password on your ESP8266 while preserving its existing Device ID and authentication token. ESP8266 does not support 5 GHz Wi-Fi."
                                    } else {
                                        "Enter a 2.4 GHz home Wi-Fi router or Android mobile hotspot (set AP Band to 2.4 GHz). Pump/relay outputs stay safely disabled during Wi-Fi setup."
                                    },
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    text = "The latest HyperFlow ESP8266 firmware must already be installed. This app configures the board over USB; it does not flash firmware.",
                                    color = colors.warning,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            // USB Adapter Detection, Permission & Diagnostics Card
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceElevated.copy(alpha = 0.45f))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Outlined.Usb, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                                        Text("USB Serial Adapter", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                    }
                                    OutlinedButton(
                                        enabled = !ui.isProvisioning,
                                        onClick = provisioningVm::refreshUsbDevices,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("usb_refresh_button"),
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Refresh")
                                    }
                                }

                                if (ui.availableUsb.isEmpty()) {
                                    Text(
                                        text = "No supported USB-UART adapter detected. Connect your ESP8266 (CH340/CP2102) via a USB OTG cable and tap Refresh.",
                                        color = colors.warning,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                } else {
                                    ui.availableUsb.forEach { item ->
                                        val isSelected = ui.selectedUsbDeviceId == item.device.deviceId
                                        Card(
                                            onClick = { if (!ui.isProvisioning) provisioningVm.selectUsbDevice(item.device.deviceId) },
                                            colors = CardDefaults.cardColors(
                                                containerColor = if (isSelected) colors.surface else colors.surface.copy(alpha = 0.65f),
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    RadioButton(
                                                        selected = isSelected,
                                                        enabled = !ui.isProvisioning,
                                                        onClick = { provisioningVm.selectUsbDevice(item.device.deviceId) },
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(item.label, color = colors.textPrimary, style = MaterialTheme.typography.bodySmall)
                                                        Text(
                                                            text = if (item.hasPermission) {
                                                                "USB permission granted · Port ${if (isSelected) ui.selectedUsbPortIndex else 0}"
                                                            } else {
                                                                "USB permission not granted yet"
                                                            },
                                                            color = if (item.hasPermission) colors.success else colors.warning,
                                                            style = MaterialTheme.typography.labelSmall,
                                                        )
                                                    }
                                                }

                                                if (isSelected && item.portCount > 1) {
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Text("Port:", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                                                        (0 until item.portCount).forEach { portIdx ->
                                                            OutlinedButton(
                                                                enabled = !ui.isProvisioning,
                                                                onClick = { provisioningVm.selectUsbPort(portIdx) },
                                                                shape = RoundedCornerShape(8.dp),
                                                            ) {
                                                                Text(if (ui.selectedUsbPortIndex == portIdx) "Port $portIdx ✓" else "Port $portIdx")
                                                            }
                                                        }
                                                    }
                                                }

                                                if (isSelected && !item.hasPermission) {
                                                    OutlinedButton(
                                                        enabled = !ui.isBusyForUsb,
                                                        onClick = provisioningVm::requestSelectedUsbPermission,
                                                        shape = RoundedCornerShape(10.dp),
                                                        modifier = Modifier.fillMaxWidth().testTag("usb_grant_permission_button"),
                                                    ) {
                                                        Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(if (ui.isRequestingPermission) "Waiting for Android USB prompt…" else "Grant USB Permission")
                                                    }
                                                }

                                                if (isSelected) {
                                                    OutlinedButton(
                                                        enabled = !ui.isBusyForUsb,
                                                        onClick = provisioningVm::checkEspWifiStatusOverUsb,
                                                        shape = RoundedCornerShape(10.dp),
                                                        modifier = Modifier.fillMaxWidth().testTag("usb_check_wifi_status_button"),
                                                    ) {
                                                        Icon(Icons.Outlined.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Check ESP8266 Status Over USB")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = ui.homeSsid,
                                onValueChange = provisioningVm::updateHomeSsid,
                                enabled = !ui.isProvisioning,
                                label = { Text("2.4 GHz Wi-Fi or Hotspot Name (SSID)") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth().testTag("usb_wifi_ssid_input"),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = ui.homePassword,
                                onValueChange = provisioningVm::updateHomePassword,
                                enabled = !ui.isProvisioning,
                                label = { Text("Wi-Fi Password (8–63 chars, or blank if open)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth().testTag("usb_wifi_password_input"),
                            )

                            if (ui.usbActionMode == UsbActionMode.INITIAL_SETUP) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = ui.controllerName,
                                    onValueChange = provisioningVm::updateControllerName,
                                    enabled = !ui.isProvisioning,
                                    label = { Text("Controller Name") },
                                    singleLine = true,
                                    trailingIcon = {
                                        if (ui.controllerName.isNotEmpty() && !ui.isProvisioning) {
                                            IconButton(onClick = { provisioningVm.updateControllerName("") }) {
                                                Icon(Icons.Outlined.Clear, contentDescription = "Clear controller name")
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth().testTag("controller_name_input"),
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Tank & Ultrasonic Sensor Calibration (prefilled from Tank Configuration)",
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = ui.emptyCm,
                                    onValueChange = provisioningVm::updateEmptyCm,
                                    enabled = !ui.isProvisioning,
                                    label = { Text("Empty Tank Distance (cm)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth().testTag("usb_empty_cm_input"),
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = ui.fullCm,
                                    onValueChange = provisioningVm::updateFullCm,
                                    enabled = !ui.isProvisioning,
                                    label = { Text("Full Tank Distance (cm)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth().testTag("usb_full_cm_input"),
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = ui.tankHeightCm,
                                    onValueChange = provisioningVm::updateTankHeightCm,
                                    enabled = !ui.isProvisioning,
                                    label = { Text("Usable Tank Height (cm)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth().testTag("usb_height_cm_input"),
                                )
                            } else if (selectedDevice != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Target controller: ${selectedDevice.name} (existing Device ID & auth token preserved)",
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }

                            Spacer(Modifier.height(12.dp))
                            val isUpdateMode = ui.usbActionMode == UsbActionMode.UPDATE_WIFI
                            val canSubmit = if (isUpdateMode) usbWifiUpdateReadiness.canUpdateWifi else usbSetupReadiness.canConfigureOverUsb
                            val blockingReasons = if (isUpdateMode) usbWifiUpdateReadiness.blockingReasons else usbSetupReadiness.blockingReasons

                            Button(
                                enabled = canSubmit,
                                onClick = {
                                    if (isUpdateMode) {
                                        provisioningVm.startUsbWifiUpdate(cloudVm, selectedDevice?.id)
                                    } else {
                                        provisioningVm.startUsbProvisioning(cloudVm)
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag(if (isUpdateMode) "update_wifi_over_usb_button" else "configure_over_usb_button"),
                            ) {
                                if (ui.isProvisioning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.onPrimary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(ui.stageMessage)
                                } else {
                                    Text(
                                        when {
                                            isUpdateMode && ui.step == ProvisioningStep.FAILED -> "Retry Update Wi-Fi Over USB"
                                            isUpdateMode -> "Update Wi-Fi Over USB"
                                            ui.step == ProvisioningStep.FAILED -> "Retry Configure Over USB"
                                            else -> "Configure Over USB"
                                        },
                                    )
                                }
                            }

                            if (ui.isProvisioning || ui.isRequestingPermission) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = provisioningVm::cancelActiveOperation,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("usb_cancel_button"),
                                ) {
                                    Text("Cancel")
                                }
                            }

                            if (!canSubmit && !ui.isBusyForUsb && blockingReasons.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.warning.copy(alpha = 0.10f))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (isUpdateMode) {
                                            "Complete these items to enable Update Wi-Fi Over USB:"
                                        } else {
                                            "Complete these items to enable Configure Over USB:"
                                        },
                                        color = colors.warning,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    blockingReasons.forEach { reason ->
                                        Text(
                                            text = "• $reason",
                                            color = colors.textPrimary,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                        }

                        // Provisioning status & feedback footer
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            when (ui.step) {
                                ProvisioningStep.COMPLETED -> Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(16.dp))
                                ProvisioningStep.FAILED -> Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(16.dp))
                                else -> Unit
                            }
                            Text(
                                text = "Status: ${ui.stageMessage}",
                                color = when (ui.step) {
                                    ProvisioningStep.COMPLETED -> colors.success
                                    ProvisioningStep.FAILED -> colors.danger
                                    else -> colors.textMuted
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        ui.lastFirmwareAck?.let { ack ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "ESP8266 ACK: $ack",
                                color = colors.success,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }

                        ui.successMessage?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(msg, color = colors.success, style = MaterialTheme.typography.bodySmall)
                        }

                        ui.errorMessage?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // Primary navigation to Dashboard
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

        if (BuildConfig.DEBUG) {
            FloatingActionButton(
                onClick = { showDebugOverlay = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 80.dp),
            ) {
                Text("Logs")
            }
        }

        if (BuildConfig.DEBUG && showDebugOverlay) {
            HyperFlowDiagnosticsDialog(
                lines = debugLines,
                onDismiss = { showDebugOverlay = false },
                onClear = HyperFlowDebugLog::clear,
            )
        }

        deleteDeviceTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteDeviceTarget = null },
                title = { Text("Delete controller?") },
                text = { Text("Remove ${target.name} from your account and disable its credentials.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            cloudVm.revokeDevice(target.id) { deleteDeviceTarget = null }
                        },
                    ) { Text("Delete", color = colors.danger) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteDeviceTarget = null }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun HyperFlowDiagnosticsDialog(
    lines: List<String>,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val colors = HyperFlowTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("HyperFlow debug logs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Debug build only. Wi-Fi passwords and device tokens are excluded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
                SelectionContainer {
                    Text(
                        text = lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
                            ?: "No diagnostics recorded yet. Retry USB status or provisioning, then reopen this panel.",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textPrimary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onClear) { Text("Clear") }
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(lines.joinToString("\n")))
                        Toast.makeText(context, "Debug logs copied", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Copy logs") }
            }
        },
    )
}
