package com.hyper.flow.ui.main

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.AndroidViewModel
import android.app.Application
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.*
import com.hyper.flow.device.*
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.demo.DemoIndicator
import com.hyper.flow.ui.demo.DemoIndicatorKind
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.CloudState
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ranges = HistoryRange.entries.map { it.label to it.durationMs }

class HistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val _range = MutableStateFlow(ranges[0])
    val range = _range.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()
    private val debugSamples = MutableStateFlow<List<HistorySample>>(emptyList())
    init {
        viewModelScope.launch {
            var lastSample = 0L
            SimulatedDevice.state.collect { state ->
                val now = System.currentTimeMillis()
                if (state.simulated && state.sensorOk && now - lastSample >= 10_000) {
                    debugSamples.update { (it + HistorySample("demo-$now", now, state.levelPct, true)).takeLast(500) }
                    lastSample = now
                }
            }
        }
    }
    val samples = combine(_range, debugSamples) { selected, list ->
        val start = HistoryFilter.since(HistoryRange.entries.first { it.label == selected.first }, System.currentTimeMillis())
        list.filter { it.timestamp >= start }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val events = combine(_range, SimulatedDevice.state) { selected, state ->
        val start = HistoryFilter.since(HistoryRange.entries.first { it.label == selected.first }, System.currentTimeMillis())
        if (!state.simulated) emptyList() else state.events.filter { it.timeMs >= start }.map { HistoryEvent(it.timeMs.toString(), it.timeMs, it.title, it.code, it.severity.name, true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun setRange(value: Pair<String, Long>) { _range.value = value }
}

@Composable
fun HistoryScreen(vm: HistoryViewModel = viewModel(), cloudVm: CloudViewModel = viewModel()) {
    val selection by vm.range.collectAsState(); val samples by vm.samples.collectAsState(); val events by vm.events.collectAsState()
    val loading by vm.loading.collectAsState()
    var inspect by remember { mutableStateOf<Float?>(null) }; var filter by remember { mutableStateOf("All") }
    val device by SimulatedDevice.state.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val cloudDevices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val hardwareHistory by cloudVm.hardwareHistory.collectAsState()
    val hardwareEvents by cloudVm.hardwareEvents.collectAsState()
    if (!device.simulated) {
        HardwareHistoryScreen(cloudState, cloudDevices, selectedDeviceId, hardwareHistory, hardwareEvents, cloudVm::selectDevice)
        return
    }
    val historyTimeFormat = remember(device.config.timeFormat) { SimpleDateFormat(if (device.config.timeFormat == TimeFormat.TWELVE_HOUR) "MMM d, h:mm a" else "MMM d, HH:mm", Locale.getDefault()) }
    val drawProgress = remember { Animatable(0f) }
    val animationsEnabled = rememberAnimationsEnabled()
    LaunchedEffect(samples.size, animationsEnabled) { drawProgress.snapTo(if (animationsEnabled) 0f else 1f); if (animationsEnabled && samples.size > 1) drawProgress.animateTo(1f, tween(900)) }
    val line = HfColors.Aqua; val pumpOn = HfColors.Success; val pumpOff = HfColors.Blue; val low = HfColors.Warning; val high = HfColors.Danger
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("History", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        DemoIndicator(samples.any { it.simulated } || events.any { it.simulated }, DemoIndicatorKind.HISTORY)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { ranges.forEach { r -> FilterChip(selection == r, { vm.setRange(r) }, label = { Text(r.first) }) } }
        HfCard(Modifier.fillMaxWidth().staggerIn(0)) {
            Text("Tank level", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            if (loading) Text("Loading history…", color = HfColors.TextMuted, modifier = Modifier.padding(vertical = 8.dp))
            else if (samples.isEmpty()) Text("No water-level history for this period yet.", color = HfColors.TextMuted, modifier = Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.height(210.dp), verticalArrangement = Arrangement.SpaceBetween) { Text("100%", color = HfColors.TextMuted, style = MaterialTheme.typography.labelSmall); Text("50%", color = HfColors.TextMuted, style = MaterialTheme.typography.labelSmall); Text("0%", color = HfColors.TextMuted, style = MaterialTheme.typography.labelSmall) }
            Canvas(Modifier.weight(1f).height(210.dp).pointerInput(samples) { detectDragGestures(onDrag = { change, _ -> inspect = (change.position.x / size.width).coerceIn(0f, 1f) }) }) {
                listOf(device.config.lowWarnPct to low, device.config.pumpOnPct to pumpOn, device.config.pumpOffPct to pumpOff, device.config.highWarnPct to high).forEach { (pct, c) ->
                    val y = size.height * (1f - pct / 100f); drawLine(c, androidx.compose.ui.geometry.Offset(0f,y), androidx.compose.ui.geometry.Offset(size.width,y), 1.5f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7f,6f)))
                }
                if (samples.size > 1) {
                    val p = androidx.compose.ui.graphics.Path(); val shown = (samples.size * drawProgress.value).roundToInt().coerceAtLeast(1); samples.take(shown).forEachIndexed { i, item -> val x = size.width * i / (samples.size - 1); val y = size.height * (1f - item.levelPct / 100f); if (i == 0) p.moveTo(x,y) else p.lineTo(x,y) }
                    drawPath(p, line, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                }
            }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("${selection.first} start", color = HfColors.TextMuted, style = MaterialTheme.typography.labelSmall); Text("Now", color = HfColors.TextMuted, style = MaterialTheme.typography.labelSmall) }
            Text(inspect?.let { x ->
                val item = samples.getOrNull((x * (samples.size - 1).coerceAtLeast(0)).roundToInt())
                item?.let { "${it.levelPct.roundToInt()}% · ${historyTimeFormat.format(Date(it.timestamp))}" } ?: "No sample"
            } ?: "${samples.size} samples", color = HfColors.TextMuted)
            Text("Thresholds · critical ${device.config.criticalLowPct}% · low ${device.config.lowWarnPct}% · ON ${device.config.pumpOnPct}% · OFF ${device.config.pumpOffPct}% · high ${device.config.highWarnPct}%", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(1)) {
            Text("Range summary", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            val starts = events.filter { it.code == "pump_start" }.sortedBy { it.timestamp }
            val stops = events.filter { it.code == "pump_stop" }.sortedBy { it.timestamp }
            val runtime = starts.sumOf { start -> stops.firstOrNull { it.timestamp > start.timestamp }?.let { it.timestamp - start.timestamp } ?: 0L }
            Text("Pump cycles: ${starts.size}", color = HfColors.TextMuted)
            Text(if (starts.isNotEmpty() && stops.isNotEmpty()) "Pump runtime: ${runtime / 60_000} min" else "Pump runtime: Not enough data", color = HfColors.TextMuted)
            val capacity = device.config.capacityLitres
            val consumed = if (capacity != null && samples.size >= 2) samples.zipWithNext().sumOf { (a, b) -> ((a.levelPct - b.levelPct).coerceAtLeast(0f) * capacity / 100f).toDouble() } else null
            Text(consumed?.let {
                val amount = if (device.config.measurementUnits == MeasurementUnits.IMPERIAL) (it.toFloat() * 0.264172f).roundToInt() else it.roundToInt()
                "Estimated water consumption: $amount ${if (device.config.measurementUnits == MeasurementUnits.IMPERIAL) "gal" else "L"}"
            } ?: "Estimated water consumption: Not enough data", color = HfColors.TextMuted)
            Text("Safety incidents: ${events.count { it.code.startsWith("ERR_") }}", color = HfColors.TextMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("All", "Pump", "Safety").forEach { FilterChip(filter == it, { filter = it }, label = { Text(it) }) } }
        HfCard(Modifier.fillMaxWidth().staggerIn(2)) {
            Text("Events", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            val visibleEvents = events.filter { filter == "All" || (filter == "Pump" && it.code.startsWith("pump_")) || (filter == "Safety" && it.code.startsWith("ERR_")) }
            if (visibleEvents.isEmpty()) Text("No events for this period and filter.", color = HfColors.TextMuted)
            visibleEvents.forEach { e ->
                Text("${historyTimeFormat.format(Date(e.timestamp))} · ${e.title} · ${e.code}", color = when(e.severity) { "CRITICAL" -> HfColors.Danger; "WARNING" -> HfColors.Warning; else -> HfColors.Aqua }, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun HardwareHistoryScreen(
    cloudState: CloudState,
    devices: List<com.hyper.flow.cloud.CloudDevice>,
    selectedId: String?,
    readings: List<com.hyper.flow.cloud.HardwareReading>,
    events: List<com.hyper.flow.cloud.HardwareEvent>,
    onSelect: (String) -> Unit
) {
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Hardware history", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        val selectedDevice = devices.firstOrNull { it.id == selectedId }
        val sourceLabel = if (selectedDevice?.deviceKind == "VIRTUAL") "VIRTUAL DEVICE — SIMULATED HARDWARE" else "REAL HARDWARE"
        Text(if (cloudState == CloudState.CONNECTED) "$sourceLabel · live Firestore history" else "$sourceLabel · cloud unavailable · cached values may be stale", color = if (selectedDevice?.deviceKind == "VIRTUAL") HfColors.Warning else if (cloudState == CloudState.CONNECTED) HfColors.Aqua else HfColors.Warning)
        devices.filterNot { it.revoked }.forEach { FilterChip(selectedId == it.id, { onSelect(it.id) }, label = { Text(it.name) }) }
        HfCard(Modifier.fillMaxWidth()) {
            Text("Measured readings", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            if (readings.isEmpty()) Text("No authenticated physical readings are available. No demo samples are shown here.", color = HfColors.TextMuted)
            readings.forEach { r ->
                Text("${fmt.format(Date(r.timestampMs))} · ${r.levelPct?.let { "%.1f%%".format(it) } ?: "level unavailable"} · ${r.distanceCm?.let { "%.1f cm".format(it) } ?: "distance unavailable"}", color = HfColors.TextPrimary, modifier = Modifier.padding(vertical = 4.dp))
                Text("Relay ${r.relayOutputState ?: "unknown"} · motor ${r.pumpStatus ?: "unknown"} · sensor ${r.sensorStatus ?: "unknown"}${if (r.faultCodes.isEmpty()) "" else " · ${r.faultCodes.joinToString()}"}", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        HfCard(Modifier.fillMaxWidth()) {
            Text("Hardware events and safety alerts", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            val relevant = events.filter { it.isAlert }
            if (relevant.isEmpty()) Text("No hardware safety alerts are recorded.", color = HfColors.TextMuted)
            relevant.forEach { e -> Text("${e.timestampMs?.let { fmt.format(Date(it)) } ?: "Time unavailable"} · ${e.category} · ${e.message}", color = HfColors.Warning, modifier = Modifier.padding(vertical = 5.dp)) }
        }
    }
}
