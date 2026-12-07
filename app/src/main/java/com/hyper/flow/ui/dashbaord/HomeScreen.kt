package com.hyper.flow.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.BuildConfig
import com.hyper.flow.cloud.CloudDevice
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.HardwareStatus
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.MeasurementUnits
import com.hyper.flow.device.PumpMode
import com.hyper.flow.device.Severity
import com.hyper.flow.device.TankCalculations
import com.hyper.flow.device.TankConfig
import com.hyper.flow.device.TankShape
import com.hyper.flow.ui.settings.SettingsViewModel
import com.hyper.flow.ui.splash.HyperFlowLogo
import com.hyper.flow.ui.theme.HfDemoModeBanner
import com.hyper.flow.ui.theme.HfEmptyStateCard
import com.hyper.flow.ui.theme.HfMetricTile
import com.hyper.flow.ui.theme.HfSkeletonCard
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.ThemeViewModel
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToInt

private data class DashboardSnapshot(
    val isDemo: Boolean,
    val tankShape: TankShape,
    val deviceLabel: String,
    val online: Boolean,
    val lastUpdatedLabel: String,
    val levelPct: Float?,
    val currentLitres: Float?,
    val totalCapacityLitres: Float?,
    val remainingLitres: Float?,
    val waterHeightCm: Float?,
    val sensorDistanceCm: Float?,
    val sensorOk: Boolean,
    val pumpOn: Boolean,
    val pumpMalfunction: Boolean,
    val pumpStatusText: String,
    val pumpSubtitle: String,
    val isAutoMode: Boolean,
    val pumpOnPct: Int,
    val pumpOffPct: Int,
    val lowWarnPct: Int,
    val criticalLowPct: Int,
    val highWarnPct: Int,
    val estimatedFillMinutes: Int?,
    val powerRecoveryNote: String,
    val activeAlertTitle: String?,
    val activeAlertDetail: String?,
    val activeAlertCritical: Boolean,
    val alertCount: Int,
    val units: MeasurementUnits,
)

private fun formatAge(ms: Long?): String {
    if (ms == null) return "Waiting for update"
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return when {
        sec < 5 -> "Updated just now"
        sec < 60 -> "Updated ${sec}s ago"
        sec < 3600 -> "Updated ${sec / 60}m ago"
        else -> "Updated ${sec / 3600}h ago"
    }
}

private fun formatVolume(litres: Float?, units: MeasurementUnits): String {
    if (litres == null || !litres.isFinite()) return "—"
    return if (units == MeasurementUnits.IMPERIAL) {
        "${(litres * 0.264172f).roundToInt()} gal"
    } else {
        "${litres.roundToInt()} L"
    }
}

private fun formatLength(cm: Float?, units: MeasurementUnits): String {
    if (cm == null || !cm.isFinite()) return "—"
    return if (units == MeasurementUnits.IMPERIAL) {
        "%.1f in".format(cm / 2.54f)
    } else {
        "%.1f cm".format(cm)
    }
}

private fun formatFillDuration(minutes: Int?): String {
    if (minutes == null) return "—"
    return when {
        minutes <= 1 -> "< 1 min"
        minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
        else -> "~$minutes min"
    }
}

private fun buildDemoSnapshot(s: DeviceState, nowMs: Long): DashboardSnapshot {
    val cfg = s.config
    val calculatedCap = TankCalculations.capacityLitres(cfg) ?: cfg.capacityLitres
    val measuredDistanceCm = if (s.sensorOk && s.sensorDistanceCm.isFinite()) s.sensorDistanceCm else null
    val waterHeightCm = if (measuredDistanceCm != null) {
        TankCalculations.waterHeightFromSensorCm(measuredDistanceCm, cfg.calibrationEmptyCm, cfg.heightCm)
    } else {
        null
    }
    val validLevel = waterHeightCm?.let { TankCalculations.percentage(it, cfg.heightCm) }
    val currentL = waterHeightCm?.let { TankCalculations.volumeLitres(cfg, it) }
    val remainingL = waterHeightCm?.let { TankCalculations.remainingCapacityLitres(cfg, it) }
    val targetFillL = if (currentL != null) {
        val targetHeightCm = cfg.heightCm * (cfg.pumpOffPct.coerceIn(0, 100) / 100f)
        val targetVolumeL = TankCalculations.volumeLitres(cfg, targetHeightCm)
        targetVolumeL?.let { (it - currentL).coerceAtLeast(0f) }
    } else {
        null
    }
    val estFillMin = if (s.pumpOn && s.sensorOk && targetFillL != null && s.inflowLpm > 0.5f) {
        ceil(targetFillL / s.inflowLpm).toInt().coerceAtLeast(1)
    } else {
        null
    }

    val scopedAlerts = s.alerts.filterNot {
        it.title.contains("float", ignoreCase = true) || it.title.contains("Source tank", ignoreCase = true)
    }
    val topAlert = scopedAlerts.firstOrNull()
    val pumpRunMin = s.runSeconds / 60
    val pumpRunSec = s.runSeconds % 60

    return DashboardSnapshot(
        isDemo = true,
        tankShape = cfg.shape,
        deviceLabel = cfg.name.ifBlank { "Main Tank" },
        online = s.connected,
        lastUpdatedLabel = formatAge(if (s.lastUpdateMs > 0) nowMs - s.lastUpdateMs else null),
        levelPct = validLevel,
        currentLitres = currentL,
        totalCapacityLitres = calculatedCap,
        remainingLitres = remainingL,
        waterHeightCm = waterHeightCm,
        sensorDistanceCm = measuredDistanceCm,
        sensorOk = s.sensorOk,
        pumpOn = s.pumpOn,
        pumpMalfunction = !s.sensorOk,
        pumpStatusText = when {
            !s.sensorOk -> "LOCKED"
            s.pumpOn -> "ON"
            else -> "OFF"
        },
        pumpSubtitle = when {
            !s.sensorOk -> "Sensor error lock"
            s.pumpOn -> "Running · ${pumpRunMin}m ${pumpRunSec}s"
            else -> "Standby"
        },
        isAutoMode = s.mode == PumpMode.AUTO,
        pumpOnPct = cfg.pumpOnPct,
        pumpOffPct = cfg.pumpOffPct,
        lowWarnPct = cfg.lowWarnPct,
        criticalLowPct = cfg.criticalLowPct,
        highWarnPct = cfg.highWarnPct,
        estimatedFillMinutes = estFillMin,
        powerRecoveryNote = "Auto-resume ready",
        activeAlertTitle = topAlert?.title,
        activeAlertDetail = topAlert?.detail,
        activeAlertCritical = topAlert?.severity == Severity.CRITICAL,
        alertCount = scopedAlerts.size,
        units = cfg.measurementUnits,
    )
}

private fun buildHardwareSnapshot(
    cloudState: CloudState,
    device: CloudDevice,
    status: HardwareStatus?,
    cfg: TankConfig,
    nowMs: Long,
): DashboardSnapshot {
    val ageMs = status?.updatedAtMs?.let { (nowMs - it).coerceAtLeast(0L) }
    val online = ageMs != null && ageMs < com.hyper.flow.device.DEFAULT_HEARTBEAT_TIMEOUT_MS && cloudState == CloudState.CONNECTED
    val sensorOk = status?.ultrasonicStatus == "OK"
    val measuredDistanceCm = status?.distanceCm?.toFloat()
    val reportedPct = if (sensorOk) status?.levelPct?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0f, 100f) else null
    val waterHeightCm: Float? = if (sensorOk) {
        when {
            reportedPct != null && cfg.heightCm > 0f -> (cfg.heightCm * reportedPct / 100f).coerceIn(0f, cfg.heightCm)
            measuredDistanceCm != null && measuredDistanceCm <= cfg.calibrationEmptyCm + 5f -> {
                TankCalculations.waterHeightFromSensorCm(
                    sensorDistanceCm = measuredDistanceCm,
                    emptyReferenceCm = cfg.calibrationEmptyCm,
                    tankHeightCm = cfg.heightCm,
                )
            }
            else -> null
        }
    } else {
        null
    }
    val levelPct = reportedPct ?: waterHeightCm?.let { TankCalculations.percentage(it, cfg.heightCm) }
    val calculatedCap = TankCalculations.capacityLitres(cfg) ?: cfg.capacityLitres
    val currentL = waterHeightCm?.let { TankCalculations.volumeLitres(cfg, it) }
        ?: status?.volumeLitres?.toFloat()
    val remainingL = waterHeightCm?.let { TankCalculations.remainingCapacityLitres(cfg, it) }
        ?: if (calculatedCap != null && currentL != null) (calculatedCap - currentL).coerceAtLeast(0f) else null
    val relayOutputOn = status?.relayOutputState == "ON"
    val pumpVerifiedOn = status?.pumpStatus == "ON"
    val pumpOn = pumpVerifiedOn || relayOutputOn
    val faults = status?.faultCodes.orEmpty()
    val importantFaults = faults.filterNot {
        it in setOf("FLOAT_SWITCHES_NOT_INSTALLED", "FLOAT_POLARITY_UNVERIFIED", "RELAY_CONFIG_UNVERIFIED", "TIME_NOT_SYNCED")
    }
    val pumpMalfunction = importantFaults.any { it.contains("PUMP", ignoreCase = true) || it.contains("RUNTIME", ignoreCase = true) }

    val alertTitle: String?
    val alertDetail: String?
    val alertCritical: Boolean
    when {
        importantFaults.isNotEmpty() -> {
            alertTitle = if (importantFaults.any { it.contains("RUNTIME") }) "Pump max runtime exceeded" else "Ultrasonic sensor fault"
            alertDetail = importantFaults.joinToString(" · ")
            alertCritical = true
        }
        status != null && !sensorOk -> {
            alertTitle = "Ultrasonic sensor check"
            alertDetail = if (measuredDistanceCm != null) {
                "Sensor reads ${measuredDistanceCm.roundToInt()} cm (calibration ${cfg.calibrationFullCm.roundToInt()}–${cfg.calibrationEmptyCm.roundToInt()} cm)."
            } else {
                "No valid water-level reading. Check TRIG/ECHO wiring and calibration."
            }
            alertCritical = true
        }
        !online -> {
            alertTitle = "Controller offline"
            alertDetail = "Waiting for ESP8266 heartbeat."
            alertCritical = false
        }
        levelPct != null && levelPct <= cfg.criticalLowPct -> {
            alertTitle = "Critical low water"
            alertDetail = "Tank level is ${levelPct.roundToInt()}%."
            alertCritical = true
        }
        levelPct != null && levelPct <= cfg.lowWarnPct -> {
            alertTitle = "Low water warning"
            alertDetail = "Tank level is ${levelPct.roundToInt()}%."
            alertCritical = false
        }
        levelPct != null && levelPct >= cfg.highWarnPct -> {
            alertTitle = "Tank full"
            alertDetail = "Tank level reached ${levelPct.roundToInt()}%."
            alertCritical = false
        }
        else -> {
            alertTitle = null
            alertDetail = null
            alertCritical = false
        }
    }

    return DashboardSnapshot(
        isDemo = false,
        tankShape = cfg.shape,
        deviceLabel = device.name,
        online = online,
        lastUpdatedLabel = formatAge(ageMs),
        levelPct = levelPct,
        currentLitres = currentL,
        totalCapacityLitres = calculatedCap,
        remainingLitres = remainingL,
        waterHeightCm = waterHeightCm,
        sensorDistanceCm = measuredDistanceCm,
        sensorOk = sensorOk,
        pumpOn = pumpOn,
        pumpMalfunction = pumpMalfunction,
        pumpStatusText = when {
            pumpMalfunction -> "FAULT"
            pumpOn -> "ON"
            status == null -> "—"
            else -> "OFF"
        },
        pumpSubtitle = when {
            pumpMalfunction -> "Check pump alerts"
            pumpOn -> "Active filling"
            status == null -> "Awaiting telemetry"
            else -> "Standby"
        },
        isAutoMode = (status?.pumpMode ?: if (cfg.automaticEnabled) "AUTO" else "MANUAL") == "AUTO",
        pumpOnPct = cfg.pumpOnPct,
        pumpOffPct = cfg.pumpOffPct,
        lowWarnPct = cfg.lowWarnPct,
        criticalLowPct = cfg.criticalLowPct,
        highWarnPct = cfg.highWarnPct,
        estimatedFillMinutes = null,
        powerRecoveryNote = if (online) "Recovered & active" else "Auto-resume ready",
        activeAlertTitle = alertTitle,
        activeAlertDetail = alertDetail,
        activeAlertCritical = alertCritical,
        alertCount = if (alertTitle != null && alertCritical) maxOf(1, importantFaults.size) else if (alertTitle != null) 1 else 0,
        units = cfg.measurementUnits,
    )
}

@Composable
fun HomeScreen(
    vm: DashboardViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel(),
    themeVm: ThemeViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
    onAlerts: () -> Unit = {},
    onOpenPump: () -> Unit = {},
    onOpenTank: () -> Unit = {},
    onPairDevice: () -> Unit = {},
) {
    val colors = HyperFlowTheme.colors
    val demoState by vm.device.collectAsState()
    val config by settingsVm.config.collectAsState()
    val userName by vm.userName.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val cloudDevices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val hardwareStatus by cloudVm.selectedStatus.collectAsState()

    val activeDevices = remember(cloudDevices) { cloudDevices.filterNot { it.revoked } }
    val selectedDevice = remember(activeDevices, selectedDeviceId) {
        activeDevices.firstOrNull { it.id == selectedDeviceId }
    }

    val nowMs by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(1000)
            value = System.currentTimeMillis()
        }
    }

    val hasLiveEspData = selectedDevice != null &&
        hardwareStatus != null &&
        cloudState == CloudState.CONNECTED &&
        hardwareStatus?.updatedAtMs?.let { nowMs - it < 90_000L } == true

    // Never display simulated readings when real ESP8266 data is available
    val snapshot: DashboardSnapshot? = when {
        hasLiveEspData -> buildHardwareSnapshot(cloudState, selectedDevice!!, hardwareStatus, config, nowMs)
        demoState.simulated -> buildDemoSnapshot(demoState, nowMs)
        selectedDevice != null -> buildHardwareSnapshot(cloudState, selectedDevice, hardwareStatus, config, nowMs)
        else -> null
    }

    val isLoadingCloud = !demoState.simulated &&
        selectedDevice == null &&
        (cloudState == CloudState.CONNECTING || cloudState == CloudState.SYNCING)

    var showPreviewTools by remember { mutableStateOf(false) }
    var connectedBanner by remember { mutableStateOf<String?>(null) }
    var wasOnlineBanner by remember { mutableStateOf(false) }

    LaunchedEffect(snapshot?.online, snapshot?.deviceLabel) {
        val current = snapshot
        val isOnlineNow = current?.online == true
        if (isOnlineNow && !wasOnlineBanner) {
            connectedBanner = "${current.deviceLabel} Connected"
            kotlinx.coroutines.delay(2600)
            connectedBanner = null
        }
        wasOnlineBanner = isOnlineNow
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HyperFlowSpacing.lg, vertical = HyperFlowSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HyperFlowSpacing.md),
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HyperFlowLogo(size = 38.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (userName.isNotEmpty()) "Hello, $userName" else "HyperFlow",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val connColor = when {
                            snapshot?.online == true -> colors.success
                            isLoadingCloud -> colors.primary
                            else -> colors.warning
                        }
                        val connLabel = when {
                            snapshot == null && isLoadingCloud -> "Connecting"
                            snapshot == null -> "No device"
                            snapshot.online -> "Online"
                            else -> "Offline"
                        }
                        HfStatusBadge(
                            text = connLabel,
                            color = connColor,
                            pulse = snapshot?.online == true,
                        )
                        if (snapshot != null) {
                            Text(
                                text = snapshot.deviceLabel,
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { themeVm.toggle(colors.isDark) },
                    modifier = Modifier.testTag("dashboard_theme_toggle"),
                ) {
                    Crossfade(colors.isDark, label = "theme_toggle_icon") { dark ->
                        Icon(
                            imageVector = if (dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            contentDescription = "Switch appearance theme",
                            tint = colors.primary,
                        )
                    }
                }
                BadgedBox(
                    badge = {
                        val count = snapshot?.alertCount ?: 0
                        if (count > 0) {
                            Badge(containerColor = colors.danger, contentColor = Color.White) {
                                Text(if (count > 9) "9+" else "$count")
                            }
                        }
                    },
                ) {
                    IconButton(
                        onClick = onAlerts,
                        modifier = Modifier.testTag("dashboard_alerts_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = "Open alerts",
                            tint = colors.primary,
                        )
                    }
                }
            }
        }

        // Multi-device switcher (only if 2+ paired devices exist and not in demo preview)
        if (!demoState.simulated && activeDevices.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activeDevices.forEach { device ->
                    FilterChip(
                        selected = device.id == selectedDeviceId,
                        onClick = { cloudVm.selectDevice(device.id) },
                        label = { Text(device.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.primaryContainer,
                            selectedLabelColor = colors.primary,
                        ),
                    )
                }
            }
        }

        // Full-App Demo Mode banner (only when simulated readings are actually being displayed)
        AnimatedVisibility(
            visible = snapshot?.isDemo == true,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            HfDemoModeBanner(
                label = "Demo Mode · Local simulation — no external signals sent",
                actionLabel = "Exit",
                onAction = { vm.setDemoPreview(false) },
            )
        }

        AnimatedVisibility(
            visible = connectedBanner != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.success.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, colors.success.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.success, modifier = Modifier.size(18.dp))
                    Text(connectedBanner.orEmpty(), color = colors.success, style = MaterialTheme.typography.titleSmall)
                }
            }
        }

        when {
            isLoadingCloud -> {
                HfSkeletonCard()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HfSkeletonCard(modifier = Modifier.weight(1f))
                    HfSkeletonCard(modifier = Modifier.weight(1f))
                }
            }

            snapshot == null -> {
                HfSurfaceCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_unpaired_card"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WaterDrop,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(26.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ESP8266 Not Connected Yet",
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Configure your tank, thresholds, and Safety PIN freely now — pair your ESP8266 whenever you are ready.",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onPairDevice,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_pair_esp_button"),
                        ) {
                            Text("Pair ESP8266", style = MaterialTheme.typography.labelLarge)
                        }
                        if (BuildConfig.DEBUG) {
                            OutlinedButton(
                                onClick = { vm.setDemoPreview(true) },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dashboard_start_demo_button"),
                            ) {
                                Text("Full Demo Mode", color = colors.warning, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                // Quick Actions remain fully accessible even before ESP8266 pairing
                DashboardQuickActionsRow(
                    alertCount = 0,
                    onOpenPump = onOpenPump,
                    onOpenTank = onOpenTank,
                    onAlerts = onAlerts,
                )
            }

            else -> {
                val levelColor = levelAccentColor(
                    levelPct = snapshot.levelPct,
                    sensorOk = snapshot.sensorOk,
                    lowWarnPct = snapshot.lowWarnPct,
                    criticalLowPct = snapshot.criticalLowPct,
                    highWarnPct = snapshot.highWarnPct,
                    colors = colors,
                )
                val bandText = levelBandText(
                    levelPct = snapshot.levelPct,
                    sensorOk = snapshot.sensorOk,
                    lowWarnPct = snapshot.lowWarnPct,
                    criticalLowPct = snapshot.criticalLowPct,
                    highWarnPct = snapshot.highWarnPct,
                )

                // Hero Water Tank Visualization Card
                HfSurfaceCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .staggerIn(0)
                        .testTag("dashboard_tank_hero"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TankLevelVisual(
                            shape = snapshot.tankShape,
                            levelPct = snapshot.levelPct,
                            sensorOk = snapshot.sensorOk,
                            accentColor = levelColor,
                            pumpOnPct = snapshot.pumpOnPct,
                            pumpOffPct = snapshot.pumpOffPct,
                            isFilling = snapshot.pumpOn,
                            modifier = Modifier.size(width = 126.dp, height = 188.dp),
                        )
                        Spacer(Modifier.width(18.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            HfStatusBadge(
                                text = bandText,
                                color = levelColor,
                                icon = if (snapshot.sensorOk) Icons.Outlined.WaterDrop else Icons.Outlined.ErrorOutline,
                            )
                            Metric(
                                label = "Current Volume",
                                value = formatVolume(snapshot.currentLitres, snapshot.units),
                                emphasis = true,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(Modifier.weight(1f)) {
                                    Metric(
                                        label = "Total Capacity",
                                        value = formatVolume(snapshot.totalCapacityLitres, snapshot.units),
                                    )
                                }
                                Box(Modifier.weight(1f)) {
                                    Metric(
                                        label = "Remaining",
                                        value = formatVolume(snapshot.remainingLitres, snapshot.units),
                                    )
                                }
                            }
                            val shapeLabel = if (snapshot.tankShape == TankShape.CYLINDRICAL) "Cylindrical" else "Rectangular"
                            Text(
                                text = if (snapshot.sensorOk && snapshot.waterHeightCm != null) {
                                    "$shapeLabel · Depth ${formatLength(snapshot.waterHeightCm, snapshot.units)} · ${snapshot.lastUpdatedLabel}"
                                } else {
                                    "$shapeLabel · ${snapshot.lastUpdatedLabel}"
                                },
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Active Alert Banner (appears smoothly only when an alert needs attention)
                AnimatedVisibility(
                    visible = snapshot.activeAlertTitle != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    val alertTint = if (snapshot.activeAlertCritical) colors.danger else colors.warning
                    Surface(
                        onClick = onAlerts,
                        shape = RoundedCornerShape(16.dp),
                        color = alertTint.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, alertTint.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_active_alert_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = if (snapshot.activeAlertCritical) {
                                    Icons.Outlined.ErrorOutline
                                } else {
                                    Icons.Outlined.WarningAmber
                                },
                                contentDescription = null,
                                tint = alertTint,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = snapshot.activeAlertTitle.orEmpty(),
                                    color = alertTint,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = snapshot.activeAlertDetail.orEmpty(),
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Compact 2x2 System Status Grid
                Row(
                    modifier = Modifier.fillMaxWidth().staggerIn(1),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HfMetricTile(
                        label = "PUMP",
                        value = snapshot.pumpStatusText,
                        subtitle = snapshot.pumpSubtitle,
                        icon = Icons.Outlined.PowerSettingsNew,
                        accentColor = when {
                            snapshot.pumpMalfunction -> colors.danger
                            snapshot.pumpOn -> colors.success
                            else -> colors.textMuted
                        },
                        onClick = onOpenPump,
                        modifier = Modifier.weight(1f).testTag("status_tile_pump"),
                    )
                    HfMetricTile(
                        label = "MODE",
                        value = if (snapshot.isAutoMode) "AUTO" else "MANUAL",
                        subtitle = if (snapshot.isAutoMode) {
                            "ON ${snapshot.pumpOnPct}% · OFF ${snapshot.pumpOffPct}%"
                        } else {
                            "Manual control"
                        },
                        icon = Icons.Outlined.Tune,
                        accentColor = colors.primary,
                        onClick = onOpenPump,
                        modifier = Modifier.weight(1f).testTag("status_tile_mode"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().staggerIn(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HfMetricTile(
                        label = "ULTRASONIC",
                        value = if (snapshot.sensorOk) "OK" else "FAULT",
                        subtitle = if (snapshot.sensorDistanceCm != null) {
                            "Dist ${formatLength(snapshot.sensorDistanceCm, snapshot.units)}"
                        } else {
                            "Sensor check needed"
                        },
                        icon = if (snapshot.sensorOk) Icons.Outlined.Sensors else Icons.Outlined.WifiOff,
                        accentColor = if (snapshot.sensorOk) colors.success else colors.danger,
                        onClick = onOpenTank,
                        modifier = Modifier.weight(1f).testTag("status_tile_sensor"),
                    )
                    HfMetricTile(
                        label = if (snapshot.pumpOn) "EST. FILL TIME" else "POWER RECOVERY",
                        value = if (snapshot.pumpOn) {
                            formatFillDuration(snapshot.estimatedFillMinutes)
                        } else {
                            "READY"
                        },
                        subtitle = if (snapshot.pumpOn) {
                            if (snapshot.estimatedFillMinutes != null) {
                                "To ${snapshot.pumpOffPct}% target"
                            } else {
                                "Estimating fill rate"
                            }
                        } else {
                            snapshot.powerRecoveryNote
                        },
                        icon = if (snapshot.pumpOn) Icons.Outlined.Schedule else Icons.Outlined.Bolt,
                        accentColor = if (snapshot.pumpOn) colors.primary else colors.success,
                        modifier = Modifier.weight(1f).testTag("status_tile_fill_time"),
                    )
                }

                // Quick Actions Row
                DashboardQuickActionsRow(
                    alertCount = snapshot.alertCount,
                    onOpenPump = onOpenPump,
                    onOpenTank = onOpenTank,
                    onAlerts = onAlerts,
                    modifier = Modifier.staggerIn(3),
                )

                // Compact Collapsible Preview Controls (Debug Demo Mode only)
                if (snapshot.isDemo && BuildConfig.DEBUG) {
                    HfSurfaceCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.warning,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Demo Preview Controls",
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            TextButton(onClick = { showPreviewTools = !showPreviewTools }) {
                                Text(if (showPreviewTools) "Hide" else "Test states")
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (showPreviewTools) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        AnimatedVisibility(visible = showPreviewTools) {
                            Column(
                                modifier = Modifier.padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HorizontalDivider(color = colors.border)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { vm.nudgeLevel(-20f) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                    ) { Text("Drain 20%") }
                                    OutlinedButton(
                                        onClick = { vm.nudgeLevel(20f) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                    ) { Text("Fill 20%") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { vm.setSensorOk(!demoState.sensorOk) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text(if (demoState.sensorOk) "Simulate Fault" else "Restore Sensor")
                                    }
                                    OutlinedButton(
                                        onClick = { vm.setConnected(!demoState.connected) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text(if (demoState.connected) "Go Offline" else "Go Online")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DashboardQuickActionsRow(
    alertCount: Int,
    onOpenPump: () -> Unit,
    onOpenTank: () -> Unit,
    onAlerts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuickActionCard(
            label = "Pump Control",
            icon = Icons.Outlined.PowerSettingsNew,
            accentColor = colors.primary,
            onClick = onOpenPump,
            modifier = Modifier.weight(1f).testTag("quick_action_pump"),
        )
        QuickActionCard(
            label = "Tank Setup",
            icon = Icons.Outlined.Straighten,
            accentColor = colors.secondary,
            onClick = onOpenTank,
            modifier = Modifier.weight(1f).testTag("quick_action_tank"),
        )
        QuickActionCard(
            label = "Alerts",
            icon = Icons.Outlined.Notifications,
            accentColor = if (alertCount > 0) colors.danger else colors.warning,
            badgeCount = alertCount,
            onClick = onAlerts,
            modifier = Modifier.weight(1f).testTag("quick_action_alerts"),
        )
    }
}
