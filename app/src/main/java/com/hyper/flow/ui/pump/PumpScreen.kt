package com.hyper.flow.ui.pump

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.device.CommandResult
import com.hyper.flow.device.Interlock
import com.hyper.flow.device.InterlockStatus
import com.hyper.flow.device.PumpMode
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.demo.DemoIndicator
import com.hyper.flow.ui.demo.DemoIndicatorKind
import com.hyper.flow.ui.dashboard.StatusChip
import com.hyper.flow.ui.dashboard.pulsingBorder
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.theme.HfColors

private fun runText(sec: Int) = if (sec >= 60) "${sec / 60} min ${sec % 60} s" else "$sec s"

@Composable
fun PumpScreen(vm: PumpViewModel = viewModel(), cloudVm: CloudViewModel = viewModel()) {
    val s by vm.device.collectAsState()
    val ui by vm.ui.collectAsState()
    val statusColor = when {
        s.safetyLocked -> HfColors.Danger
        s.pumpOn -> HfColors.Aqua
        else -> HfColors.TextPrimary
    }
    val busy = ui.pending != null

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Pump", color = HfColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                "The app can only request. The device enforces every rule locally.",
                color = HfColors.TextMuted, fontSize = 14.sp
            )
        }
        if (!s.simulated) {
            CloudPumpCard(cloudVm)
        } else {
        DemoIndicator(s.simulated, DemoIndicatorKind.PUMP)

        // Motor instrument
        HfCard(Modifier.fillMaxWidth().staggerIn(0)) {
            Text("Motor instrument", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text("relay + current sensor (simulated)", color = HfColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PumpFan(running = s.pumpOn, color = statusColor)
                Spacer(Modifier.width(20.dp))
                Column {
                    Text(
                        when {
                            s.safetyLocked -> "LOCKED"
                            s.pumpOn -> "RUNNING"
                            else -> "IDLE"
                        },
                        color = statusColor, fontSize = 28.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        "mode ${if (s.mode == PumpMode.AUTO) "AUTO" else "MANUAL"} · run ${runText(s.runSeconds)} / ${s.maxRuntimeSec / 60} min",
                        color = HfColors.TextMuted, fontSize = 13.sp
                    )
                    Text(
                        "%.2f A · limit %.0f A".format(s.motorAmps, s.motorLimitAmps),
                        color = HfColors.TextMuted, fontSize = 13.sp
                    )
                }
            }
        }

        // Control
        HfCard(Modifier.fillMaxWidth().staggerIn(1)) {
            Text("Control", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PumpMode.entries.forEach { m ->
                    FilterChip(
                        selected = s.mode == m,
                        enabled = !busy,
                        onClick = { vm.setMode(m) },
                        label = { Text(if (m == PumpMode.AUTO) "Automatic" else "Manual") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = HfColors.Aqua,
                            selectedLabelColor = HfColors.Background,
                            labelColor = HfColors.TextPrimary
                        )
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = vm::startPump,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(52.dp)
                ) { Text("Start pump", fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = vm::stopPump,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HfColors.Danger),
                    modifier = Modifier.weight(1f).height(52.dp)
                ) { Text("Stop pump", color = HfColors.Danger, fontWeight = FontWeight.SemiBold) }
            }
            CommandBanner(ui)
            Text(
                "Commands are requests. The device decides and may refuse with an error code.",
                color = HfColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)
            )
        }

        // Interlock matrix
        HfCard(Modifier.fillMaxWidth().staggerIn(2)) {
            Text("Safety interlock matrix", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text("Live device status", color = HfColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            s.interlocks.forEach { i ->
                InterlockRow(i)
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CloudPumpCard(cloudVm: CloudViewModel) {
    val cloudState by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val status by cloudVm.selectedStatus.collectAsState()
    val command by cloudVm.command.collectAsState()
    val error by cloudVm.commandError.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status?.updatedAtMs) {
        while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) }
    }
    val current = devices.firstOrNull { it.id == selectedDeviceId && !it.revoked }
    val online = cloudState == CloudState.CONNECTED && status?.updatedAtMs?.let { now - it < 20_000 } == true
    val controlsEnabled = online && current != null
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HfCard(Modifier.fillMaxWidth()) {
            Text(if (current?.deviceKind == "VIRTUAL") "VIRTUAL DEVICE — SIMULATED HARDWARE" else "REAL HARDWARE · CLOUD COMMANDS", color = if (current?.deviceKind == "VIRTUAL") HfColors.Warning else HfColors.Aqua, fontWeight = FontWeight.Bold)
            if (devices.isEmpty()) Text("No paired device. Add one in Settings. Demo data is separate.", color = HfColors.TextMuted)
            devices.filterNot { it.revoked }.forEach { device ->
                FilterChip(selectedDeviceId == device.id, { cloudVm.selectDevice(device.id) }, label = { Text(if (device.deviceKind == "VIRTUAL") "Virtual · ${device.name}" else device.name) })
            }
            Text(if (controlsEnabled) "Device online · commands enabled" else "Device/cloud unavailable or stale · remote controls disabled", color = if (controlsEnabled) HfColors.Success else HfColors.Warning)
            if (current?.deviceKind == "VIRTUAL") {
                Text("Simulated relay output: ${status?.relayOutputState ?: "unknown"} · no physical motor is connected", color = HfColors.Warning)
                Text("Virtual Device — Simulated Hardware. State and command results are software simulation only.", color = HfColors.TextMuted, fontSize = 12.sp)
            } else {
                Text("Confirmed relay output: ${status?.relayOutputState ?: "unknown"} · motor operation: ${status?.pumpStatus ?: "unknown"}", color = HfColors.TextPrimary)
                Text("An accepted command is not a running motor. Without a current or flow sensor, only relay output can be confirmed.", color = HfColors.TextMuted, fontSize = 12.sp)
            }
        }
        if (current != null) {
            HfCard(Modifier.fillMaxWidth()) {
                Text(if (current.deviceKind == "VIRTUAL") "Simulated pump controls" else "Physical pump controls", color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("AUTO", "MANUAL").forEach { mode ->
                        FilterChip(selected = status?.pumpMode == mode, enabled = controlsEnabled,
                            onClick = { cloudVm.requestMode(mode) }, label = { Text(mode) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(enabled = controlsEnabled && (current.deviceKind == "VIRTUAL" || status?.safetyState == "READY"), onClick = { cloudVm.requestPump(true) }, modifier = Modifier.weight(1f)) { Text(if (current.deviceKind == "VIRTUAL") "Simulate ON request" else "Request ON") }
                    OutlinedButton(enabled = controlsEnabled, onClick = { cloudVm.requestPump(false) }, modifier = Modifier.weight(1f)) { Text("Request OFF") }
                }
                error?.let { Text(it, color = HfColors.Danger) }
                command?.let {
                    val terminal = it.status in setOf("COMPLETED", "REJECTED", "FAILED", "EXPIRED")
                    Text("${if (current?.deviceKind == "VIRTUAL") "Virtual result · " else "Command "}${it.status.lowercase()} · ${it.id.take(8)}", color = if (terminal && it.status != "COMPLETED") HfColors.Warning else HfColors.TextPrimary)
                    it.result?.let { result -> Text(result, color = HfColors.TextMuted) }
                    if (it.status == "COMPLETED") Text("Completed by device. Verify the latest relay-output telemetry above.", color = HfColors.Success)
                    else if (!terminal) Text("Waiting for device acknowledgement; physical output has not been confirmed.", color = HfColors.Warning)
                }
            }
        }
        status?.faultCodes?.takeIf { it.isNotEmpty() }?.let { faults ->
            HfCard(Modifier.fillMaxWidth()) {
                Text("Device safety state: ${status?.safetyState ?: "unknown"}", color = HfColors.Danger)
                faults.forEach { Text(it, color = HfColors.Danger) }
            }
        }
    }
}

@Composable
private fun CommandBanner(ui: PumpUiState) {
    val pending = ui.pending
    val result = ui.result
    AnimatedVisibility(
        visible = pending != null || result != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val (text, color) = when {
            pending != null -> pending to HfColors.Aqua
            result is CommandResult.Accepted -> "Accepted by device: ${result.message}" to HfColors.Success
            result is CommandResult.Rejected -> "Refused by device (${result.code}): ${result.reason}" to HfColors.Danger
            else -> "" to HfColors.TextMuted
        }
        Row(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(color.copy(alpha = 0.12f))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (pending != null) {
                CircularProgressIndicator(color = color, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = color, fontSize = 13.sp)
        }
    }
}

@Composable
private fun InterlockRow(i: Interlock) {
    val tripped = i.status == InterlockStatus.TRIPPED
    val color = if (tripped) HfColors.Danger else HfColors.Success
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HfColors.Track)
            .then(if (tripped) Modifier.pulsingBorder(HfColors.Danger, 14.dp) else Modifier)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                i.title, color = HfColors.TextPrimary, fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp, modifier = Modifier.weight(1f)
            )
            StatusChip(if (tripped) "TRIPPED" else "ARMED", color)
        }
        Text(i.code, color = HfColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(4.dp))
        Text(i.rule, color = HfColors.TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

/** Spins only while running; eases to a stop when it halts. Rotation is applied in the layer (no recomposition). */
@Composable
private fun PumpFan(running: Boolean, color: Color) {
    val animationsEnabled = rememberAnimationsEnabled()
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(running, animationsEnabled) {
        if (!animationsEnabled) {
            rotation.snapTo(0f)
        } else if (running) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, tween(900, easing = LinearEasing))
                rotation.snapTo(rotation.value % 360f)
            }
        } else {
            rotation.animateTo(rotation.value + 120f, tween(900, easing = FastOutSlowInEasing))
            rotation.snapTo(rotation.value % 360f)
        }
    }

    Box(Modifier.size(110.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(color.copy(alpha = 0.35f), style = Stroke(width = 3.dp.toPx()))
        }
        Canvas(Modifier.fillMaxSize(0.82f).graphicsLayer { rotationZ = rotation.value }) {
            val c = center
            val r = size.minDimension / 2
            repeat(4) { i ->
                rotate(i * 90f, pivot = c) {
                    drawOval(color, topLeft = Offset(c.x - r * 0.2f, c.y - r), size = Size(r * 0.4f, r * 0.9f))
                }
            }
            drawCircle(color, radius = r * 0.14f)
        }
    }
}
