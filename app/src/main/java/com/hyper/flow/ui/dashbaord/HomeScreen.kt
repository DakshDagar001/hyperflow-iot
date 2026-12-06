package com.hyper.flow.ui.dashboard

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.PumpMode
import com.hyper.flow.device.Severity
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.ui.demo.DemoIndicator
import com.hyper.flow.ui.demo.DemoIndicatorKind
import com.hyper.flow.ui.theme.ThemeMode
import com.hyper.flow.ui.theme.ThemeViewModel
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudDevice
import com.hyper.flow.cloud.HardwareStatus
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun ageText(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return when {
        sec < 2 -> "just now"
        sec < 60 -> "${sec}s ago"
        sec < 3600 -> "${sec / 60} min ago"
        else -> "${sec / 3600} h ago"
    }
}

private fun alarmText(minutes: Float?): String {
    if (minutes == null) return "—"
    val m = minutes.toInt()
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

@Composable
fun HomeScreen(vm: DashboardViewModel = viewModel(), themeVm: ThemeViewModel = viewModel(), cloudVm: CloudViewModel = viewModel(), onAlerts: () -> Unit = {}) {
    val s by vm.device.collectAsState()
    val name by vm.userName.collectAsState()
    val unreadAlerts by vm.unreadAlerts.collectAsState()
    val themeMode by themeVm.mode.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val cloudDevices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val hardwareStatus by cloudVm.selectedStatus.collectAsState()
    val timeFmt = remember(s.config.timeFormat) { SimpleDateFormat(if (s.config.timeFormat == com.hyper.flow.device.TimeFormat.TWELVE_HOUR) "h:mm:ss a" else "HH:mm:ss", Locale.getDefault()) }
    val levelColor = bandColor(s)
    val isDark = themeMode == ThemeMode.DARK

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (name.isNotEmpty()) "Hello, $name" else "Hello",
                    color = HfColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold
                )
                Text("Your water system at a glance", color = HfColors.TextMuted, fontSize = 14.sp)
            }
            IconButton(onClick = { themeVm.set(if (isDark) ThemeMode.LIGHT else ThemeMode.DARK) }) {
                Crossfade(isDark, label = "themeIcon") { dark ->
                    Icon(
                        if (dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = "Switch theme", tint = HfColors.Aqua
                    )
                }
            }
            BadgedBox(badge = { if (unreadAlerts > 0) Badge { Text("$unreadAlerts") } }) {
                IconButton(onClick = onAlerts) { Icon(Icons.Outlined.Notifications, contentDescription = "Alerts", tint = HfColors.Aqua) }
            }
        }

        if (!s.simulated) {
            HardwareDashboardCard(cloudState, cloudDevices, selectedDeviceId, hardwareStatus, cloudVm::selectDevice)
        } else {
        // Status pills
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DemoIndicator(s.simulated, DemoIndicatorKind.DASHBOARD)
            if (s.safetyLocked) DotPill("INTERLOCK ACTIVE", HfColors.Danger, pulse = true)
            else DotPill("INTERLOCKS SAFE", HfColors.Success, pulse = true)
        }

        ConnectionCard(s, timeFmt, Modifier.fillMaxWidth().staggerIn(0))

        // Tank hero
        HfCard(Modifier.fillMaxWidth().staggerIn(1)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 130.dp, height = 200.dp), contentAlignment = Alignment.Center) {
                    TankGauge(
                        level = if (s.sensorOk) s.levelPct / 100f else 0f,
                        color = levelColor,
                        modifier = Modifier.fillMaxSize(),
                        markers = listOf(s.config.pumpOnPct, s.config.pumpOffPct, s.config.lowWarnPct, s.config.highWarnPct)
                    )
                    if (s.sensorOk) {
                        AnimatedNumber(
                            s.levelPct, 0,
                            if (s.levelPct > 45f) Color.White else HfColors.TextPrimary,
                            30.sp, suffix = "%"
                        )
                    } else {
                        Text("--", color = HfColors.TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusChip(bandLabel(s), levelColor)
                    if (s.sensorOk) {
                        s.litres?.let { Metric("Available", "${if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) (it * 0.264172f).roundToInt() else it.roundToInt()} ${if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) "gal" else "L"}") }
                        s.emptyLitres?.let { Metric("Empty space", "${if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) (it * 0.264172f).roundToInt() else it.roundToInt()} ${if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) "gal" else "L"}") }
                        Metric("Water height", "%.1f %s".format(if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) s.waterCm / 2.54f else s.waterCm, if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) "in" else "cm"))
                        Metric("Sensor distance", "%.1f %s".format(if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) s.sensorDistanceCm / 2.54f else s.sensorDistanceCm, if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) "in" else "cm"))
                    } else {
                        Text("Waiting for a valid sensor reading", color = HfColors.TextMuted, fontSize = 13.sp)
                    }
                }
            }
        }

        // Flow tiles
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StatTile("INFLOW", if (s.pumpOn) "pump running" else "pump off", Modifier.weight(1f).staggerIn(2)) {
                NumberWithUnit(if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) s.inflowLpm * 0.264172f else s.inflowLpm, 1, if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) "gal/min" else "L/min", HfColors.Aqua)
            }
            StatTile("OUTFLOW", "household draw", Modifier.weight(1f).staggerIn(2)) {
                NumberWithUnit(if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) s.outflowLpm * 0.264172f else s.outflowLpm, 1, if (s.config.measurementUnits == com.hyper.flow.device.MeasurementUnits.IMPERIAL) "gal/min" else "L/min", HfColors.TextPrimary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StatTile("MOTOR CURRENT", "limit %.0f A".format(s.motorLimitAmps), Modifier.weight(1f).staggerIn(3)) {
                NumberWithUnit(s.motorAmps, 2, "A", if (s.motorAmps > 0f) HfColors.Warning else HfColors.TextPrimary)
            }
            StatTile("TIME TO ALARM", "at current draw", Modifier.weight(1f).staggerIn(3)) {
                Text(
                    alarmText(s.minutesToLowAlarm), color = HfColors.TextPrimary,
                    fontSize = 22.sp, fontWeight = FontWeight.Bold
                )
            }
        }

        // Pump + mode
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HfCard(Modifier.weight(1f).staggerIn(4)) {
                Text("Pump", color = HfColors.TextMuted, fontSize = 12.sp)
                Text(
                    if (s.pumpOn) "ON" else "OFF",
                    color = if (s.pumpOn) HfColors.Success else HfColors.TextPrimary,
                    fontSize = 28.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    when {
                        s.safetyLocked -> "Locked by safety"
                        s.pumpOn -> "Running"
                        else -> "Stopped"
                    },
                    color = if (s.safetyLocked) HfColors.Danger else HfColors.TextMuted, fontSize = 12.sp
                )
            }
            HfCard(Modifier.weight(1f).staggerIn(4)) {
                Text("Mode", color = HfColors.TextMuted, fontSize = 12.sp)
                Text(
                    if (s.mode == PumpMode.AUTO) "Auto" else "Manual",
                    color = HfColors.Aqua, fontSize = 28.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    if (s.mode == PumpMode.AUTO) "On ${s.config.pumpOnPct}% · off ${s.config.pumpOffPct}%"
                    else "You control the pump",
                    color = HfColors.TextMuted, fontSize = 12.sp
                )
            }
        }

        // Safety
        HfCard(Modifier.fillMaxWidth().staggerIn(5)) {
            Text("Safety & protection", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            StatusRow(
                "Overflow float switch",
                if (s.overflowFloatTripped) "TRIGGERED" else "Normal",
                if (s.overflowFloatTripped) HfColors.Danger else HfColors.Success
            )
            StatusRow(
                "Source tank float switch",
                if (s.sourceTankEmpty) "EMPTY" else "Water available",
                if (s.sourceTankEmpty) HfColors.Danger else HfColors.Success
            )
            StatusRow(
                "Level sensor",
                if (s.sensorOk) "OK" else "FAULT",
                if (s.sensorOk) HfColors.Success else HfColors.Danger
            )
            Text(
                "Protection runs on the ESP8266 itself, even if this app or Wi-Fi disconnects.",
                color = HfColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }

        // Alerts
        val alerts = s.alerts
        HfCard(Modifier.fillMaxWidth().animateContentSize().staggerIn(6)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Active alerts", color = HfColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f)
                )
                if (alerts.isNotEmpty()) StatusChip("${alerts.size}", HfColors.Warning)
            }
            Spacer(Modifier.height(10.dp))
            if (alerts.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CheckCircle, null, tint = HfColors.Success)
                    Spacer(Modifier.width(10.dp))
                    Text("All systems normal", color = HfColors.TextPrimary)
                }
            } else {
                alerts.forEach { a ->
                    val c = if (a.severity == Severity.CRITICAL) HfColors.Danger else HfColors.Warning
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Icon(
                            if (a.severity == Severity.CRITICAL) Icons.Outlined.ErrorOutline else Icons.Outlined.WarningAmber,
                            null, tint = c
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(a.title, color = c, fontWeight = FontWeight.SemiBold)
                            Text(a.detail, color = HfColors.TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Recent events
        HfCard(Modifier.fillMaxWidth().animateContentSize().staggerIn(7)) {
            Text("Recent events", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            val events = s.events.take(5)
            if (events.isEmpty()) {
                Text("No events yet", color = HfColors.TextMuted, fontSize = 13.sp)
            }
            events.forEach { e ->
                val c = when (e.severity) {
                    Severity.CRITICAL -> HfColors.Danger
                    Severity.WARNING -> HfColors.Warning
                    Severity.INFO -> HfColors.Aqua
                }
                Row(Modifier.padding(vertical = 6.dp)) {
                    Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(e.title, color = HfColors.TextPrimary, fontSize = 14.sp)
                        Text(
                            "${timeFmt.format(Date(e.timeMs))} · ${e.code}",
                            color = HfColors.TextMuted, fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // Simulator
        HfCard(Modifier.fillMaxWidth().staggerIn(8)) {
            Text("Simulator", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(
                "Test safety behaviour without hardware. This card goes away in Phase 2.",
                color = HfColors.TextMuted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            SwitchRow("Source tank empty", s.sourceTankEmpty) { vm.setSourceEmpty(it) }
            SwitchRow("Level sensor fault", !s.sensorOk) { vm.setSensorOk(!it) }
            SwitchRow("Device offline", !s.connected) { vm.setConnected(!it) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { vm.nudgeLevel(-20f) }, modifier = Modifier.weight(1f)) {
                    Text("Drain 20%", color = HfColors.Aqua)
                }
                OutlinedButton(onClick = { vm.nudgeLevel(20f) }, modifier = Modifier.weight(1f)) {
                    Text("Fill 20%", color = HfColors.Aqua)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun HardwareDashboardCard(
    cloudState: CloudState,
    devices: List<CloudDevice>,
    selectedDeviceId: String?,
    status: HardwareStatus?,
    onSelect: (String) -> Unit
) {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) { delay(1000); value = System.currentTimeMillis() }
    }
    val selected = devices.firstOrNull { it.id == selectedDeviceId }
    val ageMs = status?.updatedAtMs?.let { (now - it).coerceAtLeast(0) }
    val online = ageMs != null && ageMs < 20_000 && cloudState == CloudState.CONNECTED
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HfCard(Modifier.fillMaxWidth()) {
            Text(if (selected?.deviceKind == "VIRTUAL") "VIRTUAL DEVICE — SIMULATED HARDWARE" else "REAL HARDWARE", color = if (selected?.deviceKind == "VIRTUAL") HfColors.Warning else HfColors.Aqua, fontWeight = FontWeight.Bold)
            Text(when {
                cloudState == CloudState.OFFLINE -> "Cloud offline · showing last confirmed hardware data"
                cloudState == CloudState.SYNC_FAILED -> "Backend/Firestore unavailable · last data may be stale"
                selected == null -> "No paired hardware device selected"
                online -> "${selected.name} · online · updated ${ageText(ageMs ?: 0)}"
                else -> "${selected.name} · offline / stale · last seen ${ageMs?.let(::ageText) ?: "never"}"
            }, color = if (online) HfColors.Success else HfColors.Warning)
            if (devices.isEmpty()) Text("Add a device in Settings. Demo Mode values are kept local and never uploaded as hardware.", color = HfColors.TextMuted)
            devices.filterNot { it.revoked }.forEach { device ->
                FilterChip(selectedDeviceId == device.id, { onSelect(device.id) }, label = { Text(if (device.deviceKind == "VIRTUAL") "Virtual · ${device.name}" else device.name) })
            }
        }
        if (status != null) {
            HfCard(Modifier.fillMaxWidth()) {
                Text(status.levelPct?.let { "${"%.1f".format(it)}%" } ?: "Level unavailable", color = HfColors.TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("Measured distance ${status.distanceCm?.let { "%.1f cm".format(it) } ?: "unavailable"} · volume ${status.volumeLitres?.let { "%.1f L".format(it) } ?: "not configured"}", color = HfColors.TextMuted)
                Text("Sensor ${status.ultrasonicStatus ?: "unknown"} · overflow ${status.overflowFloatState ?: "unknown"} · source ${status.sourceLowFloatState ?: "unknown"}", color = HfColors.TextMuted)
                Text("Mode ${status.pumpMode ?: "unknown"} · relay output ${status.relayOutputState ?: "unknown"}", color = HfColors.TextPrimary)
                Text(if (selected?.deviceKind == "VIRTUAL") "Simulated relay only · no physical motor is connected" else if (status.pumpStatus == "UNKNOWN") "Motor operation unverified (no current/flow sensor)" else "Pump status ${status.pumpStatus ?: "unknown"}", color = HfColors.Warning)
                if (status.faultCodes.isNotEmpty()) Text("Safety shutdown/fault: ${status.faultCodes.joinToString()}", color = HfColors.Danger)
                Text("Firmware ${status.firmwareVersion ?: "unknown"} · Wi-Fi ${status.wifiRssi?.let { "$it dBm" } ?: "unknown"}", color = HfColors.TextMuted, fontSize = 12.sp)
            }
        } else if (selected != null) {
            HfCard(Modifier.fillMaxWidth()) { Text(if (selected.deviceKind == "VIRTUAL") "Waiting for the authenticated virtual-device status document." else "Waiting for an authenticated hardware status document. No simulated reading is shown.", color = HfColors.TextMuted) }
        }
    }
}

/** Has its own clock so the rest of Home doesn't recompose every second. */
@Composable
private fun ConnectionCard(s: DeviceState, timeFmt: SimpleDateFormat, modifier: Modifier) {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) { delay(1000); value = System.currentTimeMillis() }
    }
    HfCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseDot(if (s.connected) HfColors.Success else HfColors.Danger, active = s.connected)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (s.connected) "ESP8266 online" else "ESP8266 offline",
                    color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Last update ${timeFmt.format(Date(s.lastUpdateMs))} · ${ageText(now - s.lastUpdateMs)}",
                    color = HfColors.TextMuted, fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun StatTile(label: String, sub: String, modifier: Modifier, value: @Composable () -> Unit) {
    HfCard(modifier) {
        Text(label, color = HfColors.TextMuted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        value()
        Text(sub, color = HfColors.TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun NumberWithUnit(value: Float, decimals: Int, unit: String, color: Color) {
    Row(verticalAlignment = Alignment.Bottom) {
        AnimatedNumber(value, decimals, color, 26.sp)
        Spacer(Modifier.width(4.dp))
        Text(unit, color = HfColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = HfColors.TextPrimary, fontSize = 15.sp)
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = HfColors.Aqua, checkedThumbColor = HfColors.Background
            )
        )
    }
}
