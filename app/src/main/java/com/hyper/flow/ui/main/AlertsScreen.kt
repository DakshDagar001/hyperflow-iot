package com.hyper.flow.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.device.Severity
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.TimeFormat
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.settings.SettingsViewModel
import com.hyper.flow.ui.theme.HfDemoModeBanner
import com.hyper.flow.ui.theme.HfEmptyStateCard
import com.hyper.flow.ui.theme.HfSectionHeader
import com.hyper.flow.ui.theme.HfSkeletonCard
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ActiveAlertItem(
    val title: String,
    val detail: String,
    val critical: Boolean,
)

private data class ActivityLogItem(
    val id: String,
    val title: String,
    val detail: String,
    val timestampMs: Long?,
    val severity: String,
    val isPumpEvent: Boolean,
    val isRead: Boolean,
    val icon: ImageVector,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(
    onBack: (() -> Unit)? = null,
    vm: AlertsViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val demoState by SimulatedDevice.state.collectAsState()
    val config by settingsVm.config.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val cloudDevices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val hardwareEvents by cloudVm.hardwareEvents.collectAsState()
    val hardwareHistory by cloudVm.hardwareHistory.collectAsState()
    val hardwareStatus by cloudVm.selectedStatus.collectAsState()

    val demoAlerts by vm.filtered.collectAsState()
    val allDemoRecords by vm.alerts.collectAsState()
    val severityFilter by vm.severity.collectAsState()
    val demoUnread by vm.unreadCount.collectAsState()

    val activeDevices = remember(cloudDevices) { cloudDevices.filterNot { it.revoked } }
    val selectedDevice = remember(activeDevices, selectedDeviceId) {
        activeDevices.firstOrNull { it.id == selectedDeviceId }
    }
    val hasLiveEspData = selectedDevice != null &&
        hardwareStatus != null &&
        cloudState == CloudState.CONNECTED &&
        hardwareStatus?.updatedAtMs?.let { System.currentTimeMillis() - it < 90_000L } == true
    val isDemo = demoState.simulated && !hasLiveEspData
    val isLoadingCloud = !isDemo && selectedDevice == null &&
        (cloudState == CloudState.CONNECTING || cloudState == CloudState.SYNCING)

    val timeFmt = remember(config.timeFormat) {
        SimpleDateFormat(
            if (config.timeFormat == TimeFormat.TWELVE_HOUR) "MMM d, h:mm a" else "MMM d, HH:mm",
            Locale.getDefault(),
        )
    }

    var selectedSection by remember { mutableIntStateOf(0) } // 0 = Alerts, 1 = Pump Activity

    val activeAlertItems: List<ActiveAlertItem> = remember(isDemo, demoState, hardwareStatus, config) {
        if (isDemo) {
            demoState.alerts
                .filterNot {
                    it.title.contains("float", ignoreCase = true) ||
                        it.title.contains("Source tank", ignoreCase = true)
                }
                .map { ActiveAlertItem(it.title, it.detail, it.severity == Severity.CRITICAL) }
        } else {
            buildList {
                val st = hardwareStatus
                if (st != null) {
                    if (st.ultrasonicStatus == "FAULT" || st.ultrasonicStatus == "MISSING") {
                        val measuredHint = st.distanceCm?.let { "Measured ${it.toInt()} cm. " }.orEmpty()
                        add(
                            ActiveAlertItem(
                                title = "Ultrasonic sensor check",
                                detail = "${measuredHint}Check TRIG/ECHO wiring and calibration.",
                                critical = true,
                            ),
                        )
                    }
                    val ignoredCodes = setOf("FLOAT_SWITCHES_NOT_INSTALLED", "FLOAT_POLARITY_UNVERIFIED", "RELAY_CONFIG_UNVERIFIED", "TIME_NOT_SYNCED")
                    st.faultCodes.filterNot { it in ignoredCodes }.forEach { code ->
                        add(
                            ActiveAlertItem(
                                title = formatFaultTitle(code),
                                detail = formatFaultDetail(code),
                                critical = true,
                            ),
                        )
                    }
                    val lvl = st.levelPct
                    if (st.ultrasonicStatus == "OK" && lvl != null) {
                        when {
                            lvl <= config.criticalLowPct -> add(
                                ActiveAlertItem("Critical low water", "Tank level is at ${lvl.toInt()}%.", true),
                            )
                            lvl <= config.lowWarnPct -> add(
                                ActiveAlertItem("Low water warning", "Tank level dropped to ${lvl.toInt()}%.", false),
                            )
                            lvl >= config.highWarnPct -> add(
                                ActiveAlertItem("Tank full", "Tank level reached ${lvl.toInt()}%.", false),
                            )
                        }
                    }
                }
            }
        }
    }

    val historyItems: List<ActivityLogItem> = remember(isDemo, demoAlerts, hardwareEvents, severityFilter) {
        if (isDemo) {
            demoAlerts.map { record ->
                val isPump = record.eventType.startsWith("pump_") || record.eventType == "mode_change"
                ActivityLogItem(
                    id = record.id,
                    title = record.title,
                    detail = record.description,
                    timestampMs = record.timestamp,
                    severity = record.severity,
                    isPumpEvent = isPump,
                    isRead = record.isRead,
                    icon = iconForEvent(record.eventType, record.severity),
                )
            }
        } else {
            hardwareEvents
                .filterNot { it.category in setOf("SOURCE_TANK_EMPTY", "OVERFLOW_WARNING", "SAFETY_EVENT") }
                .map { ev ->
                    val sev = when {
                        ev.category in setOf("CRITICAL_LOW_WATER", "SENSOR_FAILURE", "PUMP_RUNTIME_EXCEEDED", "SAFETY_EVENT") -> "CRITICAL"
                        ev.isAlert -> "WARNING"
                        else -> "INFO"
                    }
                    val isPump = ev.category in setOf("PUMP_STARTED", "PUMP_STOPPED", "PUMP_RUNTIME_EXCEEDED")
                    ActivityLogItem(
                        id = ev.id,
                        title = formatHardwareCategory(ev.category),
                        detail = ev.message.ifBlank { formatHardwareCategory(ev.category) },
                        timestampMs = ev.timestampMs,
                        severity = sev,
                        isPumpEvent = isPump,
                        isRead = true,
                        icon = iconForHardwareCategory(ev.category, sev),
                    )
                }
                .filter { severityFilter == "All" || it.severity == severityFilter.uppercase() }
        }
    }

    val pumpHistoryItems: List<ActivityLogItem> = remember(isDemo, allDemoRecords, hardwareEvents) {
        if (isDemo) {
            allDemoRecords
                .filter { it.eventType.startsWith("pump_") || it.eventType == "mode_change" || it.eventType == "err_max_runtime" }
                .map { record ->
                    ActivityLogItem(
                        id = record.id,
                        title = record.title,
                        detail = record.description,
                        timestampMs = record.timestamp,
                        severity = record.severity,
                        isPumpEvent = true,
                        isRead = record.isRead,
                        icon = iconForEvent(record.eventType, record.severity),
                    )
                }
        } else {
            hardwareEvents
                .filter { it.category in setOf("PUMP_STARTED", "PUMP_STOPPED", "PUMP_RUNTIME_EXCEEDED") }
                .map { ev ->
                    ActivityLogItem(
                        id = ev.id,
                        title = formatHardwareCategory(ev.category),
                        detail = ev.message.ifBlank { formatHardwareCategory(ev.category) },
                        timestampMs = ev.timestampMs,
                        severity = if (ev.category == "PUMP_RUNTIME_EXCEEDED") "WARNING" else "INFO",
                        isPumpEvent = true,
                        isRead = true,
                        icon = iconForHardwareCategory(ev.category, "INFO"),
                    )
                }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HyperFlowSpacing.lg, vertical = HyperFlowSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HyperFlowSpacing.md),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = colors.primary)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Alerts & Activity",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "System warnings, sensor health, and pump run log",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (activeAlertItems.isNotEmpty()) {
                HfStatusBadge(
                    text = "${activeAlertItems.size} active",
                    color = if (activeAlertItems.any { it.critical }) colors.danger else colors.warning,
                )
            }
        }

        if (isDemo) {
            HfDemoModeBanner(label = "Demo Mode · Simulated alerts & activity — no external signals sent")
        }

        if (!isDemo && activeDevices.size > 1) {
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

        // Section Switcher: Alerts vs Pump Activity vs Sensor Readings
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val sections = listOf("Alerts", "Pump Activity", "Readings")
            sections.forEachIndexed { index, title ->
                SegmentedButton(
                    selected = selectedSection == index,
                    onClick = { selectedSection = index },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sections.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = colors.primaryContainer,
                        activeContentColor = colors.primary,
                        inactiveContainerColor = colors.surface,
                        inactiveContentColor = colors.textMuted,
                        activeBorderColor = colors.primary,
                        inactiveBorderColor = colors.border,
                    ),
                    modifier = Modifier.testTag(
                        when (index) {
                            0 -> "alerts_tab_alerts"
                            1 -> "alerts_tab_activity"
                            else -> "alerts_tab_readings"
                        },
                    ),
                ) {
                    Text(title, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (isLoadingCloud) {
            HfSkeletonCard()
            HfSkeletonCard()
        } else if (selectedSection == 0) {
            // Active Alerts Card
            HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(0)) {
                HfSectionHeader(
                    title = "Active Alerts",
                    subtitle = "Low water, tank full, pump malfunction & ultrasonic errors",
                )
                Spacer(Modifier.height(12.dp))
                if (activeAlertItems.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.success.copy(alpha = 0.10f))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(22.dp),
                        )
                        Column {
                            Text(
                                text = "All systems normal",
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "No low-water, pump, or ultrasonic sensor faults detected.",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        activeAlertItems.forEach { alert ->
                            val tint = if (alert.critical) colors.danger else colors.warning
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(tint.copy(alpha = 0.12f))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (alert.critical) Icons.Outlined.ErrorOutline else Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = alert.title,
                                        color = tint,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = alert.detail,
                                        color = colors.textMuted,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Alert Notification History Card
            HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(1)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Notification History",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (isDemo) {
                            Text(
                                text = if (demoUnread > 0) "$demoUnread unread" else "All caught up",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (isDemo) {
                        Row {
                            if (demoUnread > 0) {
                                TextButton(
                                    onClick = vm::markAllRead,
                                    modifier = Modifier.testTag("alerts_mark_all_read"),
                                ) {
                                    Text("Mark read")
                                }
                            }
                            if (allDemoRecords.any { it.isRead }) {
                                TextButton(
                                    onClick = vm::clearRead,
                                    modifier = Modifier.testTag("alerts_clear_read"),
                                ) {
                                    Text("Clear read")
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Warning", "Critical").forEach { level ->
                        FilterChip(
                            selected = severityFilter == level,
                            onClick = { vm.setFilter(level) },
                            label = { Text(level) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.primaryContainer,
                                selectedLabelColor = colors.primary,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                val alertOnlyItems = historyItems.filter { !it.isPumpEvent || it.severity != "INFO" }
                if (alertOnlyItems.isEmpty()) {
                    HfEmptyStateCard(
                        icon = Icons.Outlined.NotificationsNone,
                        title = "No alerts recorded",
                        message = "Low-water alerts, tank-full notices, pump malfunctions, and sensor errors will appear here.",
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        alertOnlyItems.forEachIndexed { idx, item ->
                            EventTimelineRow(
                                item = item,
                                timeText = item.timestampMs?.let { timeFmt.format(Date(it)) } ?: "—",
                                onTap = if (isDemo && !item.isRead) ({ vm.markRead(item.id) }) else null,
                            )
                            if (idx < alertOnlyItems.lastIndex) {
                                HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }
        } else if (selectedSection == 1) {
            // Pump Activity History Tab
            AnimatedVisibility(
                visible = true,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                if (pumpHistoryItems.isEmpty()) {
                    HfEmptyStateCard(
                        icon = Icons.Outlined.History,
                        title = "No pump activity yet",
                        message = "Pump started, pump stopped, and automatic mode events will be logged here as your system runs.",
                    )
                } else {
                    HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(0)) {
                        HfSectionHeader(
                            title = "Pump Run History",
                            subtitle = "Recent start, stop, and mode transitions",
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            pumpHistoryItems.forEachIndexed { idx, item ->
                                EventTimelineRow(
                                    item = item,
                                    timeText = item.timestampMs?.let { timeFmt.format(Date(it)) } ?: "—",
                                    onTap = null,
                                )
                                if (idx < pumpHistoryItems.lastIndex) {
                                    HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Live Sensor Telemetry History (Firestore devices/{id}/readings)
            if (isDemo || hardwareHistory.isEmpty()) {
                HfEmptyStateCard(
                    icon = Icons.Outlined.History,
                    title = if (isDemo) "Sensor log unavailable in Demo Mode" else "No sensor readings recorded yet",
                    message = if (isDemo) {
                        "Connect your ESP8266 controller to view live ultrasonic readings from Firestore."
                    } else {
                        "Readings arrive every 5 seconds once the ESP8266 connects to Wi-Fi and syncs NTP time."
                    },
                )
            } else {
                HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(0)) {
                    HfSectionHeader(
                        title = "ESP8266 Telemetry Log",
                        subtitle = "Latest ${hardwareHistory.size} persisted hardware readings",
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        hardwareHistory.take(40).forEachIndexed { idx, reading ->
                            val levelStr = reading.levelPct?.let { "${it.toInt()}%" } ?: "—"
                            val distStr = reading.distanceCm?.let { String.format(Locale.US, "%.1f cm", it) } ?: "—"
                            val sensorStr = reading.sensorStatus ?: "—"
                            val pumpStr = reading.pumpStatus ?: "UNKNOWN"
                            val faultsStr = reading.faultCodes.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "none"
                            val readingItem = ActivityLogItem(
                                id = "reading-${reading.timestampMs}-$idx",
                                title = "Level $levelStr · Dist $distStr ($sensorStr)",
                                detail = "Pump: $pumpStr · Flags: $faultsStr",
                                timestampMs = reading.timestampMs,
                                severity = if (sensorStr == "OK") "INFO" else "WARNING",
                                isPumpEvent = false,
                                isRead = true,
                                icon = if (sensorStr == "OK") Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                            )
                            EventTimelineRow(
                                item = readingItem,
                                timeText = timeFmt.format(Date(reading.timestampMs)),
                                onTap = null,
                            )
                            if (idx < minOf(hardwareHistory.size, 40) - 1) {
                                HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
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
private fun EventTimelineRow(
    item: ActivityLogItem,
    timeText: String,
    onTap: (() -> Unit)?,
) {
    val colors = HyperFlowTheme.colors
    val tint: Color = when (item.severity) {
        "CRITICAL" -> colors.danger
        "WARNING" -> colors.warning
        else -> colors.primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!item.isRead) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                    )
                }
                Text(
                    text = item.title,
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (item.isRead) FontWeight.Medium else FontWeight.Bold,
                )
            }
            Text(
                text = item.detail,
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = timeText,
                color = colors.textMuted.copy(alpha = 0.8f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun iconForEvent(code: String, severity: String): ImageVector = when {
    code == "pump_start" -> Icons.Outlined.PlayArrow
    code == "pump_stop" -> Icons.Outlined.Stop
    code == "mode_change" -> Icons.Outlined.Tune
    severity == "CRITICAL" -> Icons.Outlined.ErrorOutline
    severity == "WARNING" -> Icons.Outlined.WarningAmber
    else -> Icons.Outlined.CheckCircle
}

private fun iconForHardwareCategory(category: String, severity: String): ImageVector = when (category) {
    "PUMP_STARTED" -> Icons.Outlined.PlayArrow
    "PUMP_STOPPED" -> Icons.Outlined.Stop
    "SENSOR_FAILURE", "CRITICAL_LOW_WATER", "PUMP_RUNTIME_EXCEEDED" -> Icons.Outlined.ErrorOutline
    else -> if (severity == "WARNING") Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle
}

private fun formatHardwareCategory(category: String): String = when (category) {
    "LOW_WATER" -> "Low Water Warning"
    "CRITICAL_LOW_WATER" -> "Critical Low Water"
    "HIGH_WATER", "OVERFLOW_WARNING" -> "Tank Full Notification"
    "PUMP_STARTED" -> "Pump Started"
    "PUMP_STOPPED" -> "Pump Stopped"
    "PUMP_RUNTIME_EXCEEDED" -> "Pump Malfunction / Max Runtime"
    "SENSOR_FAILURE" -> "Ultrasonic Sensor Error"
    "DEVICE_DISCONNECTED" -> "Device Offline"
    "DEVICE_RECONNECTED" -> "Device Reconnected (Power Recovered)"
    else -> category.replace('_', ' ').lowercase().replaceFirstChar(Char::uppercase)
}

private fun formatFaultTitle(code: String): String = when {
    code.contains("ULTRASONIC", ignoreCase = true) || code.contains("SENSOR", ignoreCase = true) || code.contains("STALE", ignoreCase = true) -> "Ultrasonic sensor error"
    code == "FLOAT_SWITCHES_NOT_INSTALLED" -> "Float switches not installed"
    code.contains("FLOAT_POLARITY", ignoreCase = true) -> "Float switches not verified"
    code.contains("RELAY_CONFIG", ignoreCase = true) -> "Relay polarity unverified"
    code.contains("TIME_NOT_SYNCED", ignoreCase = true) -> "Controller clock syncing (NTP)"
    code.contains("RUNTIME", ignoreCase = true) || code.contains("PUMP", ignoreCase = true) -> "Pump malfunction / timeout"
    else -> "Controller safety alert ($code)"
}

private fun formatFaultDetail(code: String): String = when {
    code.contains("ULTRASONIC", ignoreCase = true) || code.contains("SENSOR", ignoreCase = true) || code.contains("STALE", ignoreCase = true) -> "The ultrasonic sensor reported an invalid or stale reading. Check TRIG/ECHO wiring and 5V ECHO divider."
    code == "FLOAT_SWITCHES_NOT_INSTALLED" -> "Overflow and source-low float switches are absent; float state is UNKNOWN and pump start is hard-locked."
    code.contains("FLOAT_POLARITY", ignoreCase = true) -> "Float switches are absent or unverified, so float state is UNKNOWN and pump automation remains blocked."
    code.contains("RELAY_CONFIG", ignoreCase = true) -> "Relay output polarity is unverified, so pump GPIO stays high-impedance for safety."
    code.contains("TIME_NOT_SYNCED", ignoreCase = true) -> "Controller is waiting for NTP time sync before sending HTTPS telemetry."
    code.contains("RUNTIME", ignoreCase = true) -> "Pump exceeded its continuous runtime limit and shut down automatically."
    else -> "Inspect your HyperFlow controller and verify normal water-level readings."
}
