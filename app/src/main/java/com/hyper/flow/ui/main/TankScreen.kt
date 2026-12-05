package com.hyper.flow.ui.main

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyper.flow.device.*
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.dashboard.StatusChip
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.theme.HfColors
import kotlin.math.roundToInt

@Composable
fun TankScreen(onEdit: () -> Unit) {
    val s by SimulatedDevice.state.collectAsState()
    val imperial = s.config.measurementUnits == MeasurementUnits.IMPERIAL
    val distUnit = if (imperial) "in" else "cm"
    fun distance(cm: Float) = if (imperial) cm / 2.54f else cm
    fun volume(litres: Float) = if (imperial) litres * 0.264172f else litres
    val volumeUnit = if (imperial) "gal" else "L"
    val aqua = HfColors.Aqua; val warning = HfColors.Warning; val blue = HfColors.Blue; val danger = HfColors.Danger
    val track = HfColors.Track
    val animationsEnabled = rememberAnimationsEnabled()
    val level = remember { Animatable(s.levelPct / 100f) }
    LaunchedEffect(s.levelPct, animationsEnabled) { if (animationsEnabled) level.animateTo(s.levelPct / 100f, tween(800)) else level.snapTo(s.levelPct / 100f) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Tank", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        HfCard(Modifier.fillMaxWidth().staggerIn(0)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (s.simulated) "SIMULATED DATA" else "LIVE DEVICE NOT CONFIGURED", color = HfColors.Warning, style = MaterialTheme.typography.labelMedium)
                if (s.simulated) StatusChip(s.band.name.lowercase().replaceFirstChar(Char::uppercase), when(s.band) { LevelBand.LOW -> warning; LevelBand.MEDIUM -> aqua; LevelBand.HIGH -> blue })
            }
            if (s.simulated) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val left = size.width * 0.25f; val right = size.width * 0.75f
                    val levelY = size.height * (1f - level.value)
                    drawRoundRect(track, Offset(left, 0f), Size(right - left, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(22f))
                    drawRect(aqua.copy(alpha = 0.78f), Offset(left + 4f, levelY.coerceAtLeast(4f)), Size(right - left - 8f, (size.height - levelY - 4f).coerceAtLeast(0f)))
                    val markers = listOf(s.config.criticalLowPct to danger, s.config.lowWarnPct to warning, s.config.pumpOnPct to aqua, s.config.pumpOffPct to blue, s.config.highWarnPct to danger)
                    markers.forEach { (pct, color) ->
                        val y = size.height * (1f - pct / 100f)
                        drawLine(color, Offset(left - 8f, y), Offset(right + 8f, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                    }
                    drawLine(aqua, Offset(left, levelY), Offset(right, levelY), 3f)
                }
            }
            Text("${s.levelPct.roundToInt()}% · ${s.band.name.lowercase().replaceFirstChar(Char::uppercase)}", color = HfColors.TextPrimary, fontSize = 22.sp)
            Text("Critical ${s.config.criticalLowPct}% · Low ${s.config.lowWarnPct}% · Pump ON ${s.config.pumpOnPct}% · Pump OFF ${s.config.pumpOffPct}% · High ${s.config.highWarnPct}%", color = HfColors.TextMuted)
            } else Text("No live sensor reading is available. Enable Demo Mode to use simulated readings.", color = HfColors.TextMuted, modifier = Modifier.padding(vertical = 18.dp))
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(1)) {
            Text("Tank information", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            InfoRow("Tank name", s.config.name)
            InfoRow("Shape", s.config.shape.name.lowercase().replaceFirstChar(Char::uppercase))
            InfoRow("Tank capacity", s.config.capacityLitres?.let { "${volume(it).roundToInt()} $volumeUnit" } ?: "Not configured")
            if (s.simulated) {
                InfoRow("Current level", "${s.levelPct.roundToInt()}%")
                s.litres?.let { InfoRow("Estimated water volume", "${volume(it).roundToInt()} $volumeUnit") }
                s.emptyLitres?.let { InfoRow("Remaining empty capacity", "${volume(it).roundToInt()} $volumeUnit") }
                InfoRow("Remaining empty height", "%.1f %s".format(distance((s.config.heightCm - s.waterCm).coerceAtLeast(0f)), distUnit))
                InfoRow("Sensor status", if (s.sensorOk) "OK" else "Fault")
                TankCalculations.calibratedPercentage(s.sensorDistanceCm, s.config.calibrationEmptyCm, s.config.calibrationFullCm)?.let { InfoRow("Calibrated sensor estimate", "${it.roundToInt()}%") }
                InfoRow("Sensor mounting distance", "%.1f %s".format(distance(s.config.sensorMountingDistanceCm), distUnit))
                InfoRow("Sensor distance", "%.1f %s".format(distance(s.sensorDistanceCm), distUnit))
                InfoRow("Water height", "%.1f %s".format(distance(s.waterCm), distUnit))
            } else InfoRow("Sensor status", "No live reading")
            InfoRow("Calibration", "Empty %.1f %s · Full %.1f %s".format(distance(s.config.calibrationEmptyCm), distUnit, distance(s.config.calibrationFullCm), distUnit))
            if (s.config.capacityLitres != null) Text("Volume is estimated from configured capacity and level percentage.", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = onEdit) { Text("Edit tank settings") }
    }
}

@Composable private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = HfColors.TextMuted); Text(value, color = HfColors.TextPrimary)
    }
}
