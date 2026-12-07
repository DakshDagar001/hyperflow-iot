package com.hyper.flow.ui.pump

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.BuildConfig
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.data.SafetyPinViewModel
import com.hyper.flow.device.CommandResult
import com.hyper.flow.device.PumpMode
import com.hyper.flow.ui.dashboard.StatusRow
import com.hyper.flow.ui.dashboard.pressScale
import com.hyper.flow.ui.dashboard.pulsingBorder
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.security.rememberPinGuard
import com.hyper.flow.ui.settings.SettingsViewModel
import com.hyper.flow.ui.theme.HfDemoModeBanner
import com.hyper.flow.ui.theme.HfSectionHeader
import com.hyper.flow.ui.theme.HfSkeletonCard
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun formatRuntime(sec: Int): String =
    if (sec >= 60) "${sec / 60}m ${sec % 60}s" else "${sec}s"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PumpScreen(
    onPairDevice: () -> Unit = {},
    vm: PumpViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
    pinVm: SafetyPinViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val demoState by vm.device.collectAsState()
    val demoUi by vm.ui.collectAsState()
    val config by settingsVm.config.collectAsState()
    val pinState by pinVm.state.collectAsState()
    val pinGuard = rememberPinGuard(pinVm)

    val cloudState by cloudVm.state.collectAsState()
    val cloudDevices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val hardwareStatus by cloudVm.selectedStatus.collectAsState()
    val cloudCommand by cloudVm.command.collectAsState()
    val cloudCommandError by cloudVm.commandError.collectAsState()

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

    val isDemo = demoState.simulated && !hasLiveEspData
    val isLoadingCloud = !isDemo && selectedDevice == null &&
        (cloudState == CloudState.CONNECTING || cloudState == CloudState.SYNCING)

    val hardwareOnline = !isDemo && selectedDevice != null &&
        cloudState == CloudState.CONNECTED &&
        hardwareStatus?.updatedAtMs?.let { nowMs - it < com.hyper.flow.device.DEFAULT_HEARTBEAT_TIMEOUT_MS } == true

    val isConnected = if (isDemo) demoState.connected else hardwareOnline
    val sensorOk = if (isDemo) demoState.sensorOk else hardwareStatus?.ultrasonicStatus == "OK"
    val faults = if (isDemo) emptyList() else hardwareStatus?.faultCodes.orEmpty()
    val interlockCodes = setOf("FLOAT_SWITCHES_NOT_INSTALLED", "FLOAT_POLARITY_UNVERIFIED", "RELAY_CONFIG_UNVERIFIED", "TIME_NOT_SYNCED")
    val criticalFaults = faults.filterNot { it in interlockCodes }
    val hasMalfunction = if (isDemo) {
        !demoState.sensorOk
    } else {
        criticalFaults.any { it.contains("PUMP", ignoreCase = true) || it.contains("RUNTIME", ignoreCase = true) }
    }
    val pumpRunning = if (isDemo) {
        demoState.pumpOn
    } else {
        hardwareStatus?.relayOutputState == "ON" || hardwareStatus?.pumpStatus == "ON"
    }
    val currentMode = if (isDemo) {
        demoState.mode
    } else {
        if ((hardwareStatus?.pumpMode ?: if (config.automaticEnabled) "AUTO" else "MANUAL") == "AUTO") {
            PumpMode.AUTO
        } else {
            PumpMode.MANUAL
        }
    }
    val busy = if (isDemo) demoUi.pending != null else false

    val accentStatusColor = when {
        hasMalfunction -> colors.danger
        pumpRunning -> colors.primary
        !isConnected -> colors.warning
        else -> colors.textMuted
    }

    // Threshold editor state (sliders + numeric inputs)
    var pumpOnPct by remember(config) { mutableIntStateOf(config.pumpOnPct) }
    var pumpOffPct by remember(config) { mutableIntStateOf(config.pumpOffPct) }
    var pumpOnInput by remember(config) { mutableStateOf(config.pumpOnPct.toString()) }
    var pumpOffInput by remember(config) { mutableStateOf(config.pumpOffPct.toString()) }
    var maxRuntimeMinInput by remember(config) { mutableStateOf((config.maxRuntimeSec / 60).toString()) }
    var thresholdSavedBanner by remember { mutableStateOf<String?>(null) }
    var thresholdErrorBanner by remember { mutableStateOf<String?>(null) }

    val parsedRuntimeMin = maxRuntimeMinInput.toIntOrNull()
    val thresholdValidationError = remember(pumpOnPct, pumpOffPct, parsedRuntimeMin, config) {
        when {
            pumpOnPct !in 5..88 -> "Pump start threshold must be between 5% and 88%."
            pumpOffPct !in 15..98 -> "Pump stop threshold must be between 15% and 98%."
            pumpOffPct - pumpOnPct < 10 -> "Pump stop must be at least 10% higher than pump start."
            parsedRuntimeMin == null || parsedRuntimeMin !in 1..480 -> "Max runtime must be between 1 and 480 minutes."
            else -> null
        }
    }
    val thresholdsChanged = pumpOnPct != config.pumpOnPct ||
        pumpOffPct != config.pumpOffPct ||
        (parsedRuntimeMin != null && parsedRuntimeMin * 60 != config.maxRuntimeSec)

    LaunchedEffect(thresholdSavedBanner) {
        if (thresholdSavedBanner != null) {
            delay(3000)
            thresholdSavedBanner = null
        }
    }

    val startInteraction = remember { MutableInteractionSource() }
    val stopInteraction = remember { MutableInteractionSource() }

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
                text = "Pump Control",
                color = colors.textPrimary,
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Automatic scheduling, manual controls, and safety thresholds",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (isDemo) {
            HfDemoModeBanner(label = "Demo Mode · Simulated pump control — no external signals sent")
        }

        // Device selector if 2+ paired hardware devices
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

        if (isLoadingCloud) {
            HfSkeletonCard()
            HfSkeletonCard()
        } else if (!isDemo && selectedDevice == null) {
            HfSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pump_unpaired_banner"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PowerSettingsNew,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ESP8266 Not Connected",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Hardware pump signals are paused until paired. You can configure water-level thresholds below or test all pump controls safely in Demo Mode.",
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
                            .testTag("pump_pair_esp_button"),
                    ) {
                        Text("Pair ESP8266", style = MaterialTheme.typography.labelLarge)
                    }
                    if (BuildConfig.DEBUG) {
                        OutlinedButton(
                            onClick = { settingsVm.setDemoMode(true) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pump_start_demo_button"),
                        ) {
                            Text("Full Demo Mode", color = colors.warning, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        } else {
            // Hero Pump Status & Activity Card
            HfSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggerIn(0)
                    .then(if (hasMalfunction) Modifier.pulsingBorder(colors.danger, 20.dp) else Modifier)
                    .testTag("pump_status_card"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PumpActivityIndicator(
                        running = pumpRunning,
                        faulted = hasMalfunction,
                        color = accentStatusColor,
                        modifier = Modifier.size(96.dp),
                    )
                    Spacer(Modifier.width(18.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HfStatusBadge(
                                text = when {
                                    hasMalfunction -> "FAULT"
                                    pumpRunning -> "RUNNING"
                                    !isConnected -> "OFFLINE"
                                    else -> "STANDBY"
                                },
                                color = accentStatusColor,
                                pulse = pumpRunning && !hasMalfunction,
                            )
                        }
                        Text(
                            text = if (pumpRunning) "Pump is Active" else "Pump is Off",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = when {
                                isDemo && pumpRunning -> "Active ${formatRuntime(demoState.runSeconds)} · Limit ${demoState.maxRuntimeSec / 60} min"
                                !isConnected -> "Controller unreachable"
                                currentMode == PumpMode.AUTO -> "Auto mode · ON ≤ ${config.pumpOnPct}% · OFF ≥ ${config.pumpOffPct}%"
                                else -> "Manual mode · Mobile control ready"
                            },
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = colors.border)
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.TouchApp,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Physical + Mobile Control Ready",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Bolt,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Power recovery",
                            color = colors.success,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            // Operating Mode & Manual Controls Card
            HfSurfaceCard(
                modifier = Modifier.fillMaxWidth().staggerIn(1),
            ) {
                HfSectionHeader(
                    title = "Mode & Manual Control",
                    subtitle = if (currentMode == PumpMode.AUTO) {
                        "Automatic control follows your water-level thresholds"
                    } else {
                        "Manual override lets you turn the pump ON or OFF directly"
                    },
                )
                Spacer(Modifier.height(14.dp))

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    PumpMode.entries.forEachIndexed { index, mode ->
                        val selected = currentMode == mode
                        SegmentedButton(
                            selected = selected,
                            enabled = !busy && isConnected,
                            onClick = {
                                if (!selected) {
                                    val label = if (mode == PumpMode.AUTO) "Automatic" else "Manual"
                                    pinGuard.requirePin(
                                        title = "Confirm Mode Change",
                                        reason = "Switch pump operating mode to $label.",
                                    ) {
                                        if (isDemo) vm.setMode(mode)
                                        else cloudVm.requestMode(mode.name)
                                    }
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = PumpMode.entries.size,
                            ),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = colors.primaryContainer,
                                activeContentColor = colors.primary,
                                inactiveContainerColor = colors.surfaceElevated.copy(alpha = 0.35f),
                                inactiveContentColor = colors.textMuted,
                                activeBorderColor = colors.primary,
                                inactiveBorderColor = colors.border,
                            ),
                            modifier = Modifier.testTag(
                                if (mode == PumpMode.AUTO) "pump_mode_auto" else "pump_mode_manual",
                            ),
                        ) {
                            Text(
                                text = if (mode == PumpMode.AUTO) "Automatic" else "Manual",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                val runtimeFaultLatched = !isDemo && faults.any { it == "PUMP_RUNTIME_EXCEEDED" }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val canStart = !busy && isConnected && !runtimeFaultLatched
                    Button(
                        onClick = {
                            pinGuard.requirePin(
                                title = "Confirm Pump Start",
                                reason = if (isDemo) {
                                    "Enter your Safety PIN to start the simulated pump (no external signal sent)."
                                } else {
                                    "Enter your Safety PIN to turn the water pump ON."
                                },
                            ) {
                                if (isDemo) vm.startPump() else cloudVm.requestPump(true)
                            }
                        },
                        enabled = canStart,
                        interactionSource = startInteraction,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .pressScale(startInteraction)
                            .testTag("pump_start_button"),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Turn ON", style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = {
                            if (isDemo) vm.stopPump() else cloudVm.requestPump(false)
                        },
                        enabled = isConnected,
                        interactionSource = stopInteraction,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, if (isConnected) colors.danger else colors.border),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .pressScale(stopInteraction)
                            .testTag("pump_stop_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Stop,
                            contentDescription = null,
                            tint = if (isConnected) colors.danger else colors.textMuted,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Turn OFF",
                            color = if (isConnected) colors.danger else colors.textMuted,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                if (isDemo) {
                    CommandFeedbackBanner(
                        pendingText = demoUi.pending,
                        result = demoUi.result,
                    )
                } else {
                    CloudCommandFeedback(
                        error = cloudCommandError,
                        status = cloudCommand?.status,
                        detail = cloudCommand?.result,
                    )
                    if (isConnected) {
                        var selectedRelayLevel by remember(selectedDeviceId) { mutableStateOf("LOW") }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Relay trigger:",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            listOf("LOW" to "Active LOW", "HIGH" to "Active HIGH").forEach { (level, label) ->
                                val isChosen = selectedRelayLevel == level
                                OutlinedButton(
                                    onClick = {
                                        selectedRelayLevel = level
                                        selectedDeviceId?.let { id ->
                                            cloudVm.syncDeviceParameters(
                                                id,
                                                org.json.JSONObject().put("relayActiveLevel", level),
                                            )
                                        }
                                    },
                                    border = BorderStroke(1.dp, if (isChosen) colors.primary else colors.border),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isChosen) colors.primary else colors.textMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                        if (runtimeFaultLatched) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    selectedDeviceId?.let { id ->
                                        cloudVm.syncDeviceParameters(
                                            id,
                                            org.json.JSONObject().put("clearRuntimeFault", true),
                                        )
                                    }
                                },
                                border = BorderStroke(1.dp, colors.warning),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Reset Max Runtime Lock", color = colors.warning, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        // Water-Level Automation Thresholds Card (always editable)
        HfSurfaceCard(
            modifier = Modifier.fillMaxWidth().staggerIn(2).testTag("pump_thresholds_card"),
        ) {
            HfSectionHeader(
                title = "Water-Level Thresholds",
                subtitle = "Customize automatic pump start and stop percentages",
            )
            Spacer(Modifier.height(14.dp))

            // Visual Threshold Range Indicator
            ThresholdRangeBar(
                pumpOnPct = pumpOnPct,
                pumpOffPct = pumpOffPct,
                modifier = Modifier.fillMaxWidth().height(26.dp),
            )
            Spacer(Modifier.height(14.dp))

            // Pump Start Threshold (Slider + Numeric Input)
            ThresholdControlRow(
                title = "Pump Start (ON)",
                helper = "Starts filling when level drops to or below",
                percent = pumpOnPct,
                textValue = pumpOnInput,
                valueRange = 5f..88f,
                accentColor = colors.warning,
                testTag = "threshold_pump_on_input",
                onSliderChange = { newVal ->
                    pumpOnPct = newVal
                    pumpOnInput = newVal.toString()
                    thresholdErrorBanner = null
                },
                onTextChange = { text ->
                    pumpOnInput = text.filter { it.isDigit() }.take(3)
                    pumpOnInput.toIntOrNull()?.let { v ->
                        pumpOnPct = v.coerceIn(0, 100)
                    }
                    thresholdErrorBanner = null
                },
            )

            Spacer(Modifier.height(12.dp))

            // Pump Stop Threshold (Slider + Numeric Input)
            ThresholdControlRow(
                title = "Pump Stop (OFF)",
                helper = "Stops filling when tank reaches",
                percent = pumpOffPct,
                textValue = pumpOffInput,
                valueRange = 15f..98f,
                accentColor = colors.success,
                testTag = "threshold_pump_off_input",
                onSliderChange = { newVal ->
                    pumpOffPct = newVal
                    pumpOffInput = newVal.toString()
                    thresholdErrorBanner = null
                },
                onTextChange = { text ->
                    pumpOffInput = text.filter { it.isDigit() }.take(3)
                    pumpOffInput.toIntOrNull()?.let { v ->
                        pumpOffPct = v.coerceIn(0, 100)
                    }
                    thresholdErrorBanner = null
                },
            )

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = maxRuntimeMinInput,
                onValueChange = { maxRuntimeMinInput = it.filter { ch -> ch.isDigit() }.take(3) },
                label = { Text("Max continuous pump runtime (minutes)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.border,
                    focusedLabelColor = colors.primary,
                    unfocusedLabelColor = colors.textMuted,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                ),
                modifier = Modifier.fillMaxWidth().testTag("threshold_max_runtime_input"),
            )

            if (thresholdValidationError != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = thresholdValidationError,
                        color = colors.danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            thresholdErrorBanner?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(msg, color = colors.danger, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = {
                    val runtimeMinutes = parsedRuntimeMin ?: return@Button
                    // Keep alert warning thresholds ordered around the chosen pump thresholds
                    val safeLowWarn = config.lowWarnPct.coerceAtMost(pumpOnPct - 1).coerceAtLeast(6)
                    val safeCritical = config.criticalLowPct.coerceAtMost(safeLowWarn - 1).coerceAtLeast(5)
                    val safeHighWarn = config.highWarnPct.coerceAtLeast(pumpOffPct + 1).coerceAtMost(100)
                    val updated = config.copy(
                        pumpOnPct = pumpOnPct,
                        pumpOffPct = pumpOffPct,
                        lowWarnPct = safeLowWarn,
                        criticalLowPct = safeCritical,
                        highWarnPct = safeHighWarn,
                        maxRuntimeSec = runtimeMinutes * 60,
                    )
                    pinGuard.requirePin(
                        title = "Confirm Threshold Update",
                        reason = "Save automatic start ($pumpOnPct%) and stop ($pumpOffPct%) thresholds.",
                    ) {
                        settingsVm.save(updated) { ok ->
                            if (ok) {
                                thresholdErrorBanner = null
                                if (isDemo) {
                                    thresholdSavedBanner = "Thresholds saved locally (Demo Mode — no external signal sent)"
                                } else {
                                    thresholdSavedBanner = "Thresholds saved · update queued for ESP8266"
                                    selectedDeviceId?.let { id ->
                                        val modeStr = if (updated.automaticEnabled) "AUTO" else "MANUAL"
                                        cloudVm.updateDeviceConfig(
                                            id,
                                            modeStr,
                                            updated.pumpOnPct,
                                            updated.pumpOffPct,
                                            updated.maxRuntimeSec,
                                        ) { err ->
                                            if (err != null) thresholdErrorBanner = err
                                        }
                                        cloudVm.syncDeviceParameters(
                                            id,
                                            org.json.JSONObject()
                                                .put("pumpOnPct", updated.pumpOnPct)
                                                .put("pumpOffPct", updated.pumpOffPct)
                                                .put("maxRuntimeSeconds", updated.maxRuntimeSec)
                                                .put("mode", modeStr),
                                        )
                                    }
                                }
                            } else {
                                thresholdErrorBanner = "Could not save thresholds. Verify level ranges."
                            }
                        }
                    }
                },
                enabled = thresholdsChanged && thresholdValidationError == null,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("threshold_save_button"),
            ) {
                Text("Save Thresholds", style = MaterialTheme.typography.labelLarge)
            }

            AnimatedVisibility(visible = thresholdSavedBanner != null) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = thresholdSavedBanner.orEmpty(),
                        color = colors.success,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Safety & Protection Status Card (strictly within product scope)
        HfSurfaceCard(
            modifier = Modifier.fillMaxWidth().staggerIn(3),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Safety & Protection",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(10.dp))

            StatusRow(
                label = "Ultrasonic sensor",
                value = if (sensorOk) "Normal" else if (!isConnected && !isDemo) "Waiting" else "Sensor Error",
                color = if (sensorOk) colors.success else if (!isConnected && !isDemo) colors.textMuted else colors.danger,
            )
            StatusRow(
                label = "Pump health",
                value = if (hasMalfunction) "Malfunction" else "Normal",
                color = if (hasMalfunction) colors.danger else colors.success,
            )
            StatusRow(
                label = "Max runtime cutoff",
                value = "${config.maxRuntimeSec / 60} min limit",
                color = colors.primary,
            )
            StatusRow(
                label = "Power interruption recovery",
                value = "Active",
                color = colors.success,
            )
            StatusRow(
                label = "Safety PIN protection",
                value = when {
                    !pinState.enabled -> "Disabled"
                    pinState.hasPin -> "Active"
                    else -> "Setup on first tap"
                },
                color = when {
                    !pinState.enabled -> colors.textMuted
                    pinState.hasPin -> colors.success
                    else -> colors.warning
                },
            )

            if (faults.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                faults.forEach { code ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.danger.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Device fault: $code",
                            color = colors.danger,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Safety limits are enforced directly on the controller even if Wi-Fi or mobile access drops.",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ThresholdRangeBar(
    pumpOnPct: Int,
    pumpOffPct: Int,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    Canvas(modifier = modifier) {
        val barH = 10.dp.toPx()
        val y = (size.height - barH) / 2f
        val radius = CornerRadius(barH / 2f, barH / 2f)

        // Base track
        drawRoundRect(
            color = colors.track,
            topLeft = Offset(0f, y),
            size = Size(size.width, barH),
            cornerRadius = radius,
        )

        val startX = (pumpOnPct.coerceIn(0, 100) / 100f) * size.width
        val endX = (pumpOffPct.coerceIn(0, 100) / 100f) * size.width

        // Active auto-fill band
        if (endX > startX) {
            drawRoundRect(
                color = colors.primary.copy(alpha = 0.45f),
                topLeft = Offset(startX, y),
                size = Size(endX - startX, barH),
                cornerRadius = radius,
            )
        }

        // Start & Stop dots
        drawCircle(color = colors.warning, radius = 7.dp.toPx(), center = Offset(startX, size.height / 2f))
        drawCircle(color = colors.success, radius = 7.dp.toPx(), center = Offset(endX, size.height / 2f))
    }
}

@Composable
private fun ThresholdControlRow(
    title: String,
    helper: String,
    percent: Int,
    textValue: String,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    testTag: String,
    onSliderChange: (Int) -> Unit,
    onTextChange: (String) -> Unit,
) {
    val colors = HyperFlowTheme.colors
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                Text(helper, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(10.dp))
            OutlinedTextField(
                value = textValue,
                onValueChange = onTextChange,
                singleLine = true,
                suffix = { Text("%", color = colors.textMuted) },
                textStyle = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = colors.border,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                ),
                modifier = Modifier.width(86.dp).testTag(testTag),
            )
        }
        Slider(
            value = percent.toFloat().coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { onSliderChange(it.roundToInt()) },
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = colors.track,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CommandFeedbackBanner(
    pendingText: String?,
    result: CommandResult?,
) {
    val colors = HyperFlowTheme.colors
    AnimatedVisibility(
        visible = pendingText != null || result != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        val (message, tint) = when {
            pendingText != null -> pendingText to colors.primary
            result is CommandResult.Accepted -> result.message to colors.success
            result is CommandResult.Rejected -> result.reason to colors.danger
            else -> "" to colors.textMuted
        }
        Row(
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.12f))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (pendingText != null) {
                CircularProgressIndicator(
                    color = tint,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Icon(
                    imageVector = if (result is CommandResult.Accepted) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(message, color = tint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CloudCommandFeedback(
    error: String?,
    status: String?,
    detail: String?,
) {
    val colors = HyperFlowTheme.colors
    AnimatedVisibility(
        visible = error != null || status != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        val (message, tint) = when {
            error != null -> error to colors.danger
            status == "COMPLETED" -> (detail ?: "Command confirmed by device") to colors.success
            status in setOf("REJECTED", "FAILED", "EXPIRED") -> (detail ?: "Command ${status?.lowercase()}") to colors.danger
            else -> "Waiting for controller confirmation…" to colors.warning
        }
        Row(
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.12f))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (error == null && status != null && status !in setOf("COMPLETED", "REJECTED", "FAILED", "EXPIRED")) {
                CircularProgressIndicator(color = tint, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            }
            Text(message, color = tint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Smooth rotating turbine indicator with soft pulsing ring while pump is running. */
@Composable
private fun PumpActivityIndicator(
    running: Boolean,
    faulted: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val animationsEnabled = rememberAnimationsEnabled()
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(running, animationsEnabled) {
        if (!animationsEnabled) {
            rotation.snapTo(0f)
        } else if (running) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, tween(950, easing = LinearEasing))
                rotation.snapTo(rotation.value % 360f)
            }
        } else {
            rotation.animateTo(rotation.value + 90f, tween(650, easing = FastOutSlowInEasing))
            rotation.snapTo(rotation.value % 360f)
        }
    }

    val ringPulse = if (running && animationsEnabled && !faulted) {
        rememberInfiniteTransition(label = "pump_halo").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
            label = "halo_p",
        )
    } else {
        null
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val p = ringPulse?.value ?: 0f
            if (running && !faulted && animationsEnabled) {
                drawCircle(
                    color = color.copy(alpha = 0.25f * (1f - p)),
                    radius = r * (0.76f + 0.24f * p),
                    style = Stroke(width = 2.5.dp.toPx()),
                )
            }
            drawCircle(
                color = color.copy(alpha = 0.12f),
                radius = r * 0.84f,
            )
            drawCircle(
                color = color.copy(alpha = 0.45f),
                radius = r * 0.84f,
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        if (faulted) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sensors,
                    contentDescription = "Pump fault indicator",
                    tint = color,
                    modifier = Modifier.size(26.dp),
                )
            }
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize(0.64f)
                    .graphicsLayer { rotationZ = rotation.value },
            ) {
                val c = center
                val r = size.minDimension / 2f
                repeat(4) { i ->
                    rotate(i * 90f, pivot = c) {
                        drawOval(
                            color = color,
                            topLeft = Offset(c.x - r * 0.22f, c.y - r * 0.92f),
                            size = Size(r * 0.44f, r * 0.84f),
                        )
                    }
                }
                drawCircle(color = color, radius = r * 0.22f)
            }
        }
    }
}
