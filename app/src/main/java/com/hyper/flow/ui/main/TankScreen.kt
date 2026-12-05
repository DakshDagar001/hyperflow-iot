package com.hyper.flow.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.device.*
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.demo.DemoIndicator
import com.hyper.flow.ui.demo.DemoIndicatorKind
import com.hyper.flow.ui.theme.HfColors
import kotlin.math.roundToInt

@Composable
fun TankScreen(onEdit: () -> Unit, cloudVm: CloudViewModel = viewModel()) {
    val demo by SimulatedDevice.state.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val devices by cloudVm.devices.collectAsState()
    val selectedId by cloudVm.selectedDeviceId.collectAsState()
    val status by cloudVm.selectedStatus.collectAsState()
    val config = demo.config
    val enabled = rememberAnimationsEnabled()
    val actualLevel = if (demo.simulated && demo.sensorOk && demo.levelPct.isFinite()) demo.levelPct.toDouble() else status?.takeIf { it.ultrasonicStatus == "OK" }?.levelPct
    val distanceCm = if (demo.simulated && demo.sensorOk) demo.sensorDistanceCm.toDouble() else status?.takeIf { it.ultrasonicStatus == "OK" }?.distanceCm
    val selected = devices.firstOrNull { it.id == selectedId && !it.revoked }
    val lastSeen = selected?.lastSeenMs ?: status?.updatedAtMs ?: status?.timestampMs
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val stale = !demo.simulated && (cloudState != CloudState.CONNECTED || lastSeen == null || now - lastSeen > 20_000)
    val level = remember { Animatable(0f) }
    LaunchedEffect(actualLevel, enabled) {
        val value = actualLevel?.toFloat()?.div(100f)
        if (value != null && value.isFinite()) {
            if (enabled) level.animateTo(value.coerceIn(0f, 1f), tween(900)) else level.snapTo(value.coerceIn(0f, 1f))
        }
    }
    val animateSurface = actualLevel != null && enabled
    val phaseState = remember { Animatable(0f) }
    LaunchedEffect(animateSurface) {
        if (animateSurface) {
            while (true) {
                phaseState.animateTo(1f, tween(4200, easing = LinearEasing))
                phaseState.snapTo(0f)
            }
        } else phaseState.snapTo(0f)
    }
    val phase = phaseState.value
    val distanceUnit = if (config.measurementUnits == MeasurementUnits.METRIC) "cm" else "in"
    val capacityUnit = if (config.measurementUnits == MeasurementUnits.METRIC) "L" else "gal"
    fun distance(cm: Double?) = cm?.let { if (config.measurementUnits == MeasurementUnits.METRIC) it else it / 2.54 }
    fun volume(litres: Double?) = litres?.let { if (config.measurementUnits == MeasurementUnits.METRIC) it else it * 0.264172 }
    val capacityLitres = status?.volumeLitres ?: actualLevel?.let { config.capacityLitres?.toDouble()?.times(it / 100.0) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Tank", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        HfCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(config.name, color = HfColors.TextPrimary, style = MaterialTheme.typography.titleLarge)
                    DemoIndicator(demo.simulated, DemoIndicatorKind.TANK)
                    if (!demo.simulated) Text("${selected?.name ?: "No device selected"} · ${if (stale) "OFFLINE / STALE" else "CONNECTED"}", color = if (stale) HfColors.Warning else HfColors.Success, style = MaterialTheme.typography.labelMedium)
                }
                Text(actualLevel?.let { "${it.roundToInt()}%" } ?: "--", color = HfColors.TextPrimary, fontSize = 28.sp)
            }
            actualLevel?.let {
                Text(if (stale) "Last known sensor value · ${lastSeen?.let { t -> "updated ${(now - t).coerceAtLeast(0) / 1000}s ago" } ?: "update time unavailable"}" else "Live sensor reading", color = if (stale) HfColors.Warning else HfColors.TextMuted)
            }
            if (actualLevel != null) {
                Spacer(Modifier.height(8.dp))
                Canvas(Modifier.fillMaxWidth().height(280.dp)) {
                    val tankWidth = size.width * 0.52f
                    val left = (size.width - tankWidth) / 2f
                    val top = size.height * 0.06f
                    val bottom = size.height * 0.94f
                    val right = left + tankWidth
                    val radius = tankWidth * 0.10f
                    val surfaceY = bottom - (bottom - top) * level.value
                    val tankPath = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(left, top, right, bottom, CornerRadius(radius))) }
                    drawRoundRect(Brush.verticalGradient(listOf(HfColors.Track.copy(alpha = 0.26f), HfColors.Track.copy(alpha = 0.65f))), Offset(left, top), Size(tankWidth, bottom-top), CornerRadius(radius))
                    clipPath(tankPath) {
                        val water = Path().apply {
                            moveTo(left, surfaceY)
                            for (x in 0..24) {
                                val px = left + tankWidth * x / 24f
                                val wave = if (enabled) (kotlin.math.sin(x * 0.42f + phase * 6.283f) * 3.0).toFloat() else 0f
                                lineTo(px, surfaceY + wave)
                            }
                            lineTo(right, bottom); lineTo(left, bottom); close()
                        }
                        drawPath(water, Brush.verticalGradient(listOf(HfColors.Aqua.copy(alpha = 0.68f), HfColors.Blue.copy(alpha = 0.58f)), startY = surfaceY, endY = bottom))
                        val markers = listOf(config.criticalLowPct to HfColors.Danger, config.lowWarnPct to HfColors.Warning, config.pumpOnPct to HfColors.Aqua, config.pumpOffPct to HfColors.Blue, config.highWarnPct to HfColors.Danger)
                        markers.forEach { (pct, color) ->
                            val y = bottom - (bottom-top) * pct / 100f
                            drawLine(color.copy(alpha = .85f), Offset(left, y), Offset(right, y), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 7f)))
                        }
                    }
                    drawRoundRect(Brush.horizontalGradient(listOf(HfColors.Aqua.copy(alpha = .16f), HfColors.TextPrimary.copy(alpha = .7f), HfColors.Aqua.copy(alpha = .10f))), Offset(left, top), Size(tankWidth, bottom-top), CornerRadius(radius), style = Stroke(width = 3f))
                    drawLine(HfColors.TextPrimary.copy(alpha = .32f), Offset(left + tankWidth*.16f, top+12f), Offset(left+tankWidth*.16f, bottom-12f), 2f)
                }
                Text("${actualLevel!!.let { "%.1f".format(it) }}% full", color = HfColors.TextPrimary, fontSize = 22.sp)
                Text("Distance ${distance(distanceCm)?.let { "%.1f $distanceUnit".format(it) } ?: "unavailable"} · Volume ${volume(capacityLitres)?.let { "%.1f $capacityUnit".format(it) } ?: "not configured"}", color = HfColors.TextMuted)
            } else {
                Text(when {
                    selected == null -> "Connect a real HyperFlow device to receive sensor readings."
                    stale && status == null -> "Device offline. Waiting for the first sensor reading."
                    status?.ultrasonicStatus == "FAULT" || status?.ultrasonicStatus == "MISSING" -> "Sensor unavailable. No water percentage is displayed."
                    else -> "Waiting for genuine sensor readings…"
                }, color = HfColors.TextMuted, modifier = Modifier.padding(vertical = 24.dp))
            }
            status?.faultCodes?.takeIf { it.isNotEmpty() }?.forEach { Text(it, color = HfColors.Danger) }
        }
        HfCard(Modifier.fillMaxWidth()) {
            Text("Tank information", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            InfoRow("Shape", config.shape.name.lowercase().replaceFirstChar(Char::uppercase))
            InfoRow("Configured capacity", config.capacityLitres?.let { volume(it.toDouble())?.let { v -> "%.1f $capacityUnit".format(v) } } ?: "Not configured")
            InfoRow("Device", selected?.name ?: "No real device paired")
            InfoRow("Firmware", status?.firmwareVersion ?: "Unknown")
            InfoRow("Sensor", status?.ultrasonicStatus ?: if (demo.simulated) if (demo.sensorOk) "OK" else "FAULT" else "Waiting")
            InfoRow("Sensor mounting", distance(config.sensorMountingDistanceCm.toDouble())?.let { "%.1f $distanceUnit".format(it) } ?: "Not configured")
        }
        OutlinedButton(onClick = onEdit) { Text("Edit tank settings") }
    }
}

@Composable private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = HfColors.TextMuted); Text(value, color = HfColors.TextPrimary)
    }
}
