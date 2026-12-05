package com.hyper.flow.ui.device

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.DeviceProvisioning
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.theme.HfColors

@Composable
fun DeviceSetupScreen(cloudVm: CloudViewModel, onContinue: () -> Unit, onLogout: () -> Unit) {
    val state by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedId by cloudVm.selectedDeviceId.collectAsState()
    var name by remember { mutableStateOf("HyperFlow ESP8266") }
    var result by remember { mutableStateOf<DeviceProvisioning?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val active = devices.filterNot { it.revoked }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Connect your HyperFlow device to get started.", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        Text("HyperFlow needs a registered device to show genuine tank readings and pump controls. Pair your ESP8266 before opening the dashboard.", color = HfColors.TextMuted)
        HfCard(Modifier.fillMaxWidth()) {
            Text("Device setup", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            when (state) {
                CloudState.NOT_CONFIGURED -> Text("Firebase is not configured in this build. No local account or demo login is available.", color = HfColors.Danger)
                CloudState.OFFLINE -> Text("Cloud is offline. Reconnect to the internet to load and pair your devices.", color = HfColors.Warning)
                CloudState.SYNC_FAILED -> Text("Could not read your cloud devices. Check your connection and try again.", color = HfColors.Warning)
                CloudState.SIGNED_OUT -> Text("Your Firebase session ended. Please sign in again.", color = HfColors.Warning)
                CloudState.CONNECTING, CloudState.SYNCING -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { CircularProgressIndicator(Modifier.size(20.dp)); Text("Checking registered devices…", color = HfColors.TextMuted) }
                CloudState.CONNECTED -> if (active.isEmpty()) Text("No real device is registered to this account yet.", color = HfColors.TextMuted) else {
                    Text("Registered devices", color = HfColors.TextPrimary)
                    active.forEach { device ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(device.name, color = HfColors.TextPrimary)
                                Text("${device.id} · ${if (device.lastSeenMs == null) "Waiting for first report" else "Last seen ${((System.currentTimeMillis() - device.lastSeenMs).coerceAtLeast(0) / 1000)}s ago"}", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            RadioButton(selected = selectedId == device.id, onClick = { cloudVm.selectDevice(device.id) })
                        }
                    }
                }
            }
        }
        HfCard(Modifier.fillMaxWidth()) {
            Text("Add / Pair Real Device", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Text("Pairing creates a one-time device credential. You will enter it in the USB provisioning tool on a computer; keep the pump supply disconnected during setup.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(name, { name = it }, label = { Text("Device name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(enabled = !busy && name.isNotBlank() && state == CloudState.CONNECTED, onClick = {
                busy = true; error = null; result = null
                cloudVm.registerDevice(name.trim()) { value, problem -> result = value; error = problem; busy = false }
            }) { Text(if (busy) "Registering…" else "Add / Pair Real Device") }
            result?.let { provision ->
                Text("Save this one-time token now. It is not shown again.", color = HfColors.Warning)
                Text("Device ID: ${provision.id}", color = HfColors.TextPrimary)
                Text("Device token: ${provision.token}", color = HfColors.TextPrimary)
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(provision.id)) }) { Text("Copy device ID") }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(provision.token)) }) { Text("Copy one-time token") }
                Text("Next: connect the ESP8266 by USB and run `python tools/provision_esp8266.py` from the project directory.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(it, color = HfColors.Danger) }
        }
        if (active.isNotEmpty()) Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue to HyperFlow") }
        TextButton(onClick = onLogout) { Text("Sign out") }
    }
}
