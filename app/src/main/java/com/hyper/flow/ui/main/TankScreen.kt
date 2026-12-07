package com.hyper.flow.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.data.ThresholdValidator
import com.hyper.flow.device.MeasurementUnits
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.TankCalculations
import com.hyper.flow.device.TankShape
import com.hyper.flow.ui.dashboard.Metric
import com.hyper.flow.ui.dashboard.pressScale
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.settings.SettingsViewModel
import com.hyper.flow.ui.theme.HfDemoModeBanner
import com.hyper.flow.ui.theme.HfSectionHeader
import com.hyper.flow.ui.theme.HfStatusBadge
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowSpacing
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private fun formatInputNumber(cm: Float, imperial: Boolean): String {
    if (!cm.isFinite() || cm <= 0f) return ""
    val display = if (imperial) cm / 2.54f else cm
    val rounded = (display * 10f).roundToInt() / 10f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else "%.1f".format(rounded)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TankScreen(
    onEdit: () -> Unit = {},
    settingsVm: SettingsViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val config by settingsVm.config.collectAsState()
    val demo by SimulatedDevice.state.collectAsState()
    val cloudState by cloudVm.state.collectAsState()
    val cloudDevices by cloudVm.devices.collectAsState()
    val selectedDeviceId by cloudVm.selectedDeviceId.collectAsState()
    val status by cloudVm.selectedStatus.collectAsState()

    val activeDevices = remember(cloudDevices) { cloudDevices.filterNot { it.revoked } }
    val selectedDevice = remember(activeDevices, selectedDeviceId) {
        activeDevices.firstOrNull { it.id == selectedDeviceId }
    }
    val hasLiveEspData = selectedDevice != null &&
        status != null &&
        cloudState == CloudState.CONNECTED &&
        status?.updatedAtMs?.let { System.currentTimeMillis() - it < 60_000L } == true
    val usingDemo = demo.simulated && !hasLiveEspData

    val isImperial = config.measurementUnits == MeasurementUnits.IMPERIAL
    val distanceUnit = if (isImperial) "in" else "cm"
    val capacityUnit = if (isImperial) "gal" else "L"
    val toCmFactor = if (isImperial) 2.54f else 1f

    var tankName by remember(config) { mutableStateOf(config.name) }
    var selectedShape by remember(config) { mutableStateOf(config.shape) }
    var lengthText by remember(config) { mutableStateOf(formatInputNumber(config.lengthCm, isImperial)) }
    var widthText by remember(config) { mutableStateOf(formatInputNumber(config.widthCm, isImperial)) }
    var diameterText by remember(config) {
        val seedCm = if (config.diameterCm > 0f) config.diameterCm else 100f
        mutableStateOf(formatInputNumber(seedCm, isImperial))
    }
    var heightText by remember(config) { mutableStateOf(formatInputNumber(config.heightCm, isImperial)) }
    var mountText by remember(config) { mutableStateOf(formatInputNumber(config.sensorMountingDistanceCm, isImperial)) }
    var emptyCalText by remember(config) { mutableStateOf(formatInputNumber(config.calibrationEmptyCm, isImperial)) }
    var fullCalText by remember(config) { mutableStateOf(formatInputNumber(config.calibrationFullCm, isImperial)) }

    var showCalibration by remember { mutableStateOf(false) }
    var justSaved by remember { mutableStateOf(false) }
    var showValidation by remember { mutableStateOf(false) }

    val parsedLengthCm = (lengthText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedWidthCm = (widthText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedDiameterCm = (diameterText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedHeightCm = (heightText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedMountCm = (mountText.toFloatOrNull() ?: -1f) * toCmFactor
    val parsedEmptyCalCm = (emptyCalText.toFloatOrNull() ?: -1f) * toCmFactor
    val parsedFullCalCm = (fullCalText.toFloatOrNull() ?: -1f) * toCmFactor

    val draftConfig = remember(
        config,
        tankName,
        selectedShape,
        parsedLengthCm,
        parsedWidthCm,
        parsedDiameterCm,
        parsedHeightCm,
        parsedMountCm,
        parsedEmptyCalCm,
        parsedFullCalCm,
    ) {
        val temp = config.copy(
            name = tankName.trim(),
            shape = selectedShape,
            lengthCm = parsedLengthCm,
            widthCm = parsedWidthCm,
            diameterCm = parsedDiameterCm,
            heightCm = parsedHeightCm,
            sensorMountingDistanceCm = parsedMountCm,
            calibrationEmptyCm = parsedEmptyCalCm,
            calibrationFullCm = parsedFullCalCm,
        )
        val computedCap = TankCalculations.capacityLitres(temp)
        temp.copy(capacityLitres = computedCap)
    }

    val validationErrors = remember(draftConfig) { ThresholdValidator.validate(draftConfig) }
    val tankFieldKeys = setOf("name", "lengthCm", "widthCm", "diameterCm", "heightCm", "sensorMountingDistanceCm", "calibration")
    val relevantErrors = remember(validationErrors) { validationErrors.filterKeys { it in tankFieldKeys } }
    val hasChanges = remember(draftConfig, config) {
        draftConfig.name != config.name ||
            draftConfig.shape != config.shape ||
            abs(draftConfig.lengthCm - config.lengthCm) > 0.05f ||
            abs(draftConfig.widthCm - config.widthCm) > 0.05f ||
            abs(draftConfig.diameterCm - config.diameterCm) > 0.05f ||
            abs(draftConfig.heightCm - config.heightCm) > 0.05f ||
            abs(draftConfig.sensorMountingDistanceCm - config.sensorMountingDistanceCm) > 0.05f ||
            abs(draftConfig.calibrationEmptyCm - config.calibrationEmptyCm) > 0.05f ||
            abs(draftConfig.calibrationFullCm - config.calibrationFullCm) > 0.05f
    }

    LaunchedEffect(justSaved) {
        if (justSaved) {
            delay(2500)
            justSaved = false
        }
    }

    // Geometry- and height-based volume computation (never capacity * percentage)
    val previewCapacityL = TankCalculations.capacityLitres(draftConfig)
    val liveWaterHeightCm: Float? = when {
        hasLiveEspData && status?.ultrasonicStatus == "OK" -> {
            val reportedPct = status?.levelPct?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)
            val rawDistance = status?.distanceCm?.toFloat()
            when {
                reportedPct != null && draftConfig.heightCm > 0f ->
                    (draftConfig.heightCm * reportedPct / 100f).coerceIn(0f, draftConfig.heightCm)
                rawDistance != null && rawDistance <= draftConfig.calibrationEmptyCm + 5f ->
                    TankCalculations.waterHeightFromSensorCm(
                        sensorDistanceCm = rawDistance,
                        emptyReferenceCm = draftConfig.calibrationEmptyCm,
                        tankHeightCm = draftConfig.heightCm,
                    )
                else -> null
            }
        }
        usingDemo && demo.sensorOk && demo.levelPct.isFinite() -> {
            TankCalculations.waterHeightFromSensorCm(
                sensorDistanceCm = demo.sensorDistanceCm,
                emptyReferenceCm = draftConfig.calibrationEmptyCm,
                tankHeightCm = draftConfig.heightCm,
            )
        }
        else -> null
    }
    val liveLevelPct: Float? = if (hasLiveEspData && status?.ultrasonicStatus == "OK") {
        status?.levelPct?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)
            ?: liveWaterHeightCm?.let { h -> TankCalculations.percentage(h, draftConfig.heightCm) }
    } else {
        liveWaterHeightCm?.let { h -> TankCalculations.percentage(h, draftConfig.heightCm) }
    }
    val currentVolumeL: Float? = liveWaterHeightCm?.let { h ->
        TankCalculations.volumeLitres(draftConfig, h)
    }
    val remainingVolumeL: Float? = liveWaterHeightCm?.let { h ->
        TankCalculations.remainingCapacityLitres(draftConfig, h)
    }

    fun formatVol(litres: Float?): String {
        if (litres == null || !litres.isFinite()) return "—"
        val v = if (isImperial) litres * 0.264172f else litres
        return "${v.roundToInt()} $capacityUnit"
    }

    val saveInteraction = remember { MutableInteractionSource() }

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
                text = "Tank Setup",
                color = colors.textPrimary,
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Select tank shape, internal dimensions, and ultrasonic sensor calibration",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (usingDemo) {
            HfDemoModeBanner(label = "Demo Mode · Local simulation — no external signals sent")
        }

        // Live Capacity & Shape-Matched Tank Schematic Card
        HfSurfaceCard(
            modifier = Modifier
                .fillMaxWidth()
                .staggerIn(0)
                .testTag("tank_capacity_preview_card"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tankName.ifBlank {
                            if (selectedShape == TankShape.CYLINDRICAL) "Cylindrical Tank" else "Rectangular Tank"
                        },
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = if (selectedShape == TankShape.CYLINDRICAL) {
                            "Cylindrical · Vertical axis (internal)"
                        } else {
                            "Rectangular · Internal dimensions"
                        },
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                HfStatusBadge(
                    text = formatVol(previewCapacityL),
                    color = colors.primary,
                    icon = Icons.Outlined.WaterDrop,
                )
            }

            Spacer(Modifier.height(14.dp))

            Crossfade(targetState = selectedShape, label = "tank_blueprint_shape") { shape ->
                TankBlueprintCanvas(
                    shape = shape,
                    fillFraction = (liveLevelPct ?: 60f).coerceIn(0f, 100f) / 100f,
                    hasLiveReading = liveLevelPct != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(154.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            val dimSummary = if (selectedShape == TankShape.CYLINDRICAL) {
                "Internal Ø ${diameterText.ifBlank { "—" }} × H ${heightText.ifBlank { "—" }} $distanceUnit"
            } else {
                "L ${lengthText.ifBlank { "—" }} × W ${widthText.ifBlank { "—" }} × H ${heightText.ifBlank { "—" }} $distanceUnit"
            }
            Text(
                text = dimSummary,
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = colors.border)
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    Metric(label = "Total Capacity", value = formatVol(previewCapacityL), emphasis = true)
                }
                Box(Modifier.weight(1f)) {
                    Metric(label = "Water Volume", value = formatVol(currentVolumeL))
                }
                Box(Modifier.weight(1f)) {
                    Metric(label = "Remaining", value = formatVol(remainingVolumeL))
                }
            }
        }

        if (!usingDemo && selectedDevice != null) {
            val st = status
            HfSurfaceCard(modifier = Modifier.fillMaxWidth().staggerIn(1)) {
                HfSectionHeader(
                    title = "Live ESP8266 Sensor Reading",
                    subtitle = if (st != null) "Telemetry from ${selectedDevice.name} (fw ${st.firmwareVersion ?: "—"})" else "Awaiting telemetry from ${selectedDevice.name}",
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        Metric(
                            label = "Ultrasonic",
                            value = st?.ultrasonicStatus ?: "—",
                            emphasis = st?.ultrasonicStatus == "OK",
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        Metric(
                            label = "Raw Distance",
                            value = st?.distanceCm?.let {
                                val v = if (isImperial) it.toFloat() / 2.54f else it.toFloat()
                                String.format(java.util.Locale.US, "%.1f %s", v, distanceUnit)
                            } ?: "—",
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        Metric(
                            label = "ESP Level",
                            value = st?.levelPct?.let { "${it.roundToInt()}%" } ?: "—",
                        )
                    }
                }
            }
        }

        // Tank Shape & Internal Dimensions Editor
        HfSurfaceCard(
            modifier = Modifier.fillMaxWidth().staggerIn(1),
        ) {
            HfSectionHeader(
                title = "Tank Shape & Dimensions",
                subtitle = "Enter internal measurements in $distanceUnit (not external walls)",
            )
            Spacer(Modifier.height(12.dp))

            // Tank Shape Selector (Rectangular / Cylindrical)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TankShape.entries.forEachIndexed { index, shape ->
                    val selected = selectedShape == shape
                    SegmentedButton(
                        selected = selected,
                        onClick = {
                            selectedShape = shape
                            showValidation = true
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = TankShape.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.primaryContainer,
                            activeContentColor = colors.primary,
                            inactiveContainerColor = colors.surfaceElevated.copy(alpha = 0.35f),
                            inactiveContentColor = colors.textMuted,
                            activeBorderColor = colors.primary,
                            inactiveBorderColor = colors.border,
                        ),
                        modifier = Modifier.testTag(
                            if (shape == TankShape.RECTANGULAR) "tank_shape_rectangular" else "tank_shape_cylindrical",
                        ),
                    ) {
                        Text(
                            text = if (shape == TankShape.RECTANGULAR) "Rectangular" else "Cylindrical",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            TankDimensionField(
                label = "Tank Name",
                value = tankName,
                onValueChange = { tankName = it; showValidation = true },
                error = if (showValidation) relevantErrors["name"] else null,
                keyboardType = KeyboardType.Text,
                testTag = "tank_name_input",
            )
            Spacer(Modifier.height(10.dp))

            AnimatedContent(
                targetState = selectedShape,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "tank_shape_inputs",
            ) { shape ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (shape == TankShape.RECTANGULAR) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TankDimensionField(
                                label = "Length ($distanceUnit)",
                                value = lengthText,
                                onValueChange = { lengthText = it; showValidation = true },
                                error = if (showValidation) relevantErrors["lengthCm"] else null,
                                modifier = Modifier.weight(1f),
                                testTag = "tank_length_input",
                            )
                            TankDimensionField(
                                label = "Width ($distanceUnit)",
                                value = widthText,
                                onValueChange = { widthText = it; showValidation = true },
                                error = if (showValidation) relevantErrors["widthCm"] else null,
                                modifier = Modifier.weight(1f),
                                testTag = "tank_width_input",
                            )
                        }
                    } else {
                        TankDimensionField(
                            label = "Internal Diameter ($distanceUnit)",
                            value = diameterText,
                            onValueChange = { diameterText = it; showValidation = true },
                            error = if (showValidation) relevantErrors["diameterCm"] else null,
                            helperText = "Measure inside diameter across the circular tank interior",
                            testTag = "tank_diameter_input",
                        )
                    }

                    TankDimensionField(
                        label = "Usable Water Height ($distanceUnit)",
                        value = heightText,
                        onValueChange = { heightText = it; showValidation = true },
                        error = if (showValidation) relevantErrors["heightCm"] else null,
                        testTag = "tank_height_input",
                    )
                }
            }
        }

        // Ultrasonic Sensor Calibration Card (Collapsible for uncluttered default view)
        HfSurfaceCard(
            modifier = Modifier.fillMaxWidth().staggerIn(2),
            contentPadding = PaddingValues(horizontal = HyperFlowSpacing.lg, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Sensors,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Ultrasonic Sensor Calibration",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Mount ${mountText.ifBlank { "—" }} $distanceUnit · Empty ${emptyCalText.ifBlank { "—" }} · Full ${fullCalText.ifBlank { "—" }}",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextButton(
                    onClick = { showCalibration = !showCalibration },
                    modifier = Modifier.testTag("tank_calibration_toggle"),
                ) {
                    Text(if (showCalibration) "Hide" else "Edit")
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = if (showCalibration) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = showCalibration || relevantErrors.containsKey("sensorMountingDistanceCm") || relevantErrors.containsKey("calibration"),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = colors.border)
                    Text(
                        text = "Sensor is mounted above the water surface. Water height is calculated as Empty Reference Distance minus the live ultrasonic distance.",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TankDimensionField(
                        label = "Sensor Mounting Offset ($distanceUnit)",
                        value = mountText,
                        onValueChange = { mountText = it; showValidation = true },
                        error = if (showValidation) relevantErrors["sensorMountingDistanceCm"] else null,
                        testTag = "tank_mount_input",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TankDimensionField(
                            label = "Empty Distance ($distanceUnit)",
                            value = emptyCalText,
                            onValueChange = { emptyCalText = it; showValidation = true },
                            error = if (showValidation) relevantErrors["calibration"] else null,
                            modifier = Modifier.weight(1f),
                            testTag = "tank_empty_cal_input",
                        )
                        TankDimensionField(
                            label = "Full Distance ($distanceUnit)",
                            value = fullCalText,
                            onValueChange = { fullCalText = it; showValidation = true },
                            error = null,
                            modifier = Modifier.weight(1f),
                            testTag = "tank_full_cal_input",
                        )
                    }
                }
            }
        }

        // Save / Reset Bar
        Row(
            modifier = Modifier.fillMaxWidth().staggerIn(3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    showValidation = true
                    if (relevantErrors.isEmpty()) {
                        settingsVm.save(draftConfig) { ok ->
                            if (ok) {
                                justSaved = true
                                if (!usingDemo && selectedDevice != null) {
                                    val params = org.json.JSONObject()
                                        .put("emptyDistanceCm", draftConfig.calibrationEmptyCm.toDouble())
                                        .put("fullDistanceCm", draftConfig.calibrationFullCm.toDouble())
                                        .put("tankHeightCm", draftConfig.heightCm.toDouble())
                                        .put("capacityLitres", (draftConfig.capacityLitres ?: 0f).toDouble())
                                        .put("tankName", draftConfig.name)
                                    cloudVm.syncDeviceParameters(selectedDevice.id, params)
                                }
                            }
                        }
                    }
                },
                enabled = hasChanges && relevantErrors.isEmpty(),
                interactionSource = saveInteraction,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .pressScale(saveInteraction)
                    .testTag("tank_save_button"),
            ) {
                Icon(Icons.Outlined.Straighten, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Save Tank Setup", style = MaterialTheme.typography.labelLarge)
            }

            OutlinedButton(
                onClick = {
                    tankName = config.name
                    selectedShape = config.shape
                    lengthText = formatInputNumber(config.lengthCm, isImperial)
                    widthText = formatInputNumber(config.widthCm, isImperial)
                    diameterText = formatInputNumber(if (config.diameterCm > 0f) config.diameterCm else 100f, isImperial)
                    heightText = formatInputNumber(config.heightCm, isImperial)
                    mountText = formatInputNumber(config.sensorMountingDistanceCm, isImperial)
                    emptyCalText = formatInputNumber(config.calibrationEmptyCm, isImperial)
                    fullCalText = formatInputNumber(config.calibrationFullCm, isImperial)
                    showValidation = false
                },
                enabled = hasChanges,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(52.dp).testTag("tank_revert_button"),
            ) {
                Text("Revert")
            }
        }

        AnimatedVisibility(
            visible = justSaved,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Row(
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
                    text = if (!usingDemo && selectedDevice != null) {
                        "${if (selectedShape == TankShape.CYLINDRICAL) "Cylindrical" else "Rectangular"} tank setup saved · update queued for ESP8266"
                    } else {
                        "${if (selectedShape == TankShape.CYLINDRICAL) "Cylindrical" else "Rectangular"} tank configuration saved"
                    },
                    color = colors.success,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TankDimensionField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    modifier: Modifier = Modifier,
    helperText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Decimal,
    testTag: String,
) {
    val colors = HyperFlowTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = when {
            error != null -> ({ Text(error, color = colors.danger) })
            helperText != null -> ({ Text(helperText, color = colors.textMuted) })
            else -> null
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.border,
            focusedLabelColor = colors.primary,
            unfocusedLabelColor = colors.textMuted,
            cursorColor = colors.primary,
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
            focusedContainerColor = colors.surfaceElevated.copy(alpha = 0.45f),
            unfocusedContainerColor = colors.surfaceElevated.copy(alpha = 0.25f),
        ),
        modifier = modifier.fillMaxWidth().testTag(testTag),
    )
}

@Composable
private fun TankBlueprintCanvas(
    shape: TankShape,
    fillFraction: Float,
    hasLiveReading: Boolean,
    modifier: Modifier = Modifier,
) {
    if (shape == TankShape.CYLINDRICAL) {
        CylindricalBlueprintCanvas(fillFraction = fillFraction, hasLiveReading = hasLiveReading, modifier = modifier)
    } else {
        RectangularBlueprintCanvas(fillFraction = fillFraction, hasLiveReading = hasLiveReading, modifier = modifier)
    }
}

@Composable
private fun CylindricalBlueprintCanvas(
    fillFraction: Float,
    hasLiveReading: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cylW = (w * 0.44f).coerceAtMost(156.dp.toPx())
        val ellipseH = 22.dp.toPx()
        val halfEllipse = ellipseH / 2f
        val left = (w - cylW) / 2f
        val right = left + cylW
        val topCenterY = halfEllipse + 8.dp.toPx()
        val bottomCenterY = h - halfEllipse - 8.dp.toPx()
        val bodyH = (bottomCenterY - topCenterY).coerceAtLeast(24f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

        // Cylinder interior clipping silhouette
        val cylBody = Path().apply {
            moveTo(left, topCenterY)
            arcTo(
                rect = Rect(left, topCenterY - halfEllipse, right, topCenterY + halfEllipse),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false,
            )
            lineTo(right, bottomCenterY)
            arcTo(
                rect = Rect(left, bottomCenterY - halfEllipse, right, bottomCenterY + halfEllipse),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false,
            )
            close()
        }

        drawPath(cylBody, color = colors.track.copy(alpha = 0.6f))

        // Water column inside vertical cylinder
        val clampedFill = fillFraction.coerceIn(0f, 1f)
        val waterCenterY = bottomCenterY - bodyH * clampedFill

        clipPath(cylBody) {
            if (clampedFill > 0.01f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            colors.primary.copy(alpha = if (hasLiveReading) 0.72f else 0.35f),
                            colors.secondary.copy(alpha = if (hasLiveReading) 0.52f else 0.22f),
                        ),
                        startY = waterCenterY,
                        endY = bottomCenterY + halfEllipse,
                    ),
                    topLeft = Offset(left, waterCenterY),
                    size = Size(cylW, bottomCenterY + halfEllipse - waterCenterY),
                )
                // Elliptical water surface meniscus
                drawOval(
                    color = colors.primary.copy(alpha = if (hasLiveReading) 0.48f else 0.28f),
                    topLeft = Offset(left, waterCenterY - halfEllipse),
                    size = Size(cylW, ellipseH),
                )
                drawOval(
                    color = colors.primary,
                    topLeft = Offset(left, waterCenterY - halfEllipse),
                    size = Size(cylW, ellipseH),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
        }

        // Back dashed arc of bottom rim
        drawArc(
            color = colors.border.copy(alpha = 0.6f),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(left, bottomCenterY - halfEllipse),
            size = Size(cylW, ellipseH),
            style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash),
        )

        // Front solid arc of bottom rim
        drawArc(
            color = colors.primary.copy(alpha = 0.75f),
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(left, bottomCenterY - halfEllipse),
            size = Size(cylW, ellipseH),
            style = Stroke(width = 2.dp.toPx()),
        )

        // Vertical cylinder side walls
        drawLine(colors.primary.copy(alpha = 0.75f), Offset(left, topCenterY), Offset(left, bottomCenterY), 2.dp.toPx())
        drawLine(colors.primary.copy(alpha = 0.75f), Offset(right, topCenterY), Offset(right, bottomCenterY), 2.dp.toPx())

        // Top elliptical rim
        drawOval(
            color = colors.primary.copy(alpha = 0.75f),
            topLeft = Offset(left, topCenterY - halfEllipse),
            size = Size(cylW, ellipseH),
            style = Stroke(width = 2.dp.toPx()),
        )

        // Internal diameter dimension arrow across top ellipse
        drawLine(
            color = colors.textMuted.copy(alpha = 0.65f),
            start = Offset(left + 6.dp.toPx(), topCenterY),
            end = Offset(right - 6.dp.toPx(), topCenterY),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = dash,
        )

        // Top ultrasonic sensor mounted above center axis
        val sensorX = w / 2f
        val sensorY = topCenterY - 2.dp.toPx()
        drawCircle(color = colors.primary, radius = 4.dp.toPx(), center = Offset(sensorX, sensorY))
        drawLine(
            color = colors.primary.copy(alpha = 0.5f),
            start = Offset(sensorX, sensorY + 5.dp.toPx()),
            end = Offset(sensorX, waterCenterY),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = dash,
        )
    }
}

@Composable
private fun RectangularBlueprintCanvas(
    fillFraction: Float,
    hasLiveReading: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Draw a clean architectural rectangular tank with subtle 3D depth offset
        val depthX = 24.dp.toPx()
        val depthY = 14.dp.toPx()
        val frontW = (w * 0.62f).coerceAtMost(240.dp.toPx())
        val frontH = h - depthY - 12.dp.toPx()
        val left = (w - frontW - depthX) / 2f
        val top = depthY + 4.dp.toPx()
        val right = left + frontW
        val bottom = top + frontH

        // Back face (dashed architectural depth lines)
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        drawRect(
            color = colors.border.copy(alpha = 0.55f),
            topLeft = Offset(left + depthX, top - depthY),
            size = Size(frontW, frontH),
            style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash),
        )

        // Connecting depth corners
        drawLine(colors.border, Offset(left, top), Offset(left + depthX, top - depthY), 1.5.dp.toPx())
        drawLine(colors.border, Offset(right, top), Offset(right + depthX, top - depthY), 1.5.dp.toPx())
        drawLine(colors.border, Offset(right, bottom), Offset(right + depthX, bottom - depthY), 1.5.dp.toPx())

        // Front chamber fill
        val corner = CornerRadius(10.dp.toPx(), 10.dp.toPx())
        val chamber = Path().apply {
            addRoundRect(RoundRect(left, top, right, bottom, corner))
        }
        drawPath(chamber, color = colors.track.copy(alpha = 0.6f))

        clipPath(chamber) {
            val fillH = frontH * fillFraction.coerceIn(0f, 1f)
            val waterTop = bottom - fillH
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        colors.primary.copy(alpha = if (hasLiveReading) 0.72f else 0.35f),
                        colors.secondary.copy(alpha = if (hasLiveReading) 0.52f else 0.22f),
                    ),
                    startY = waterTop,
                    endY = bottom,
                ),
                topLeft = Offset(left, waterTop),
                size = Size(frontW, fillH),
            )
            // Water surface line
            drawLine(
                color = colors.primary,
                start = Offset(left, waterTop),
                end = Offset(right, waterTop),
                strokeWidth = 2.dp.toPx(),
            )
        }

        // Front outline
        drawPath(
            path = chamber,
            color = colors.primary.copy(alpha = 0.75f),
            style = Stroke(width = 2.dp.toPx()),
        )

        // Top ultrasonic sensor glyph centered on tank roof
        val sensorCenterX = (left + right) / 2f + depthX * 0.45f
        val sensorY = top - depthY * 0.45f
        drawCircle(color = colors.primary, radius = 4.dp.toPx(), center = Offset(sensorCenterX, sensorY))
        drawLine(
            color = colors.primary.copy(alpha = 0.45f),
            start = Offset(sensorCenterX, sensorY + 5.dp.toPx()),
            end = Offset(sensorCenterX, bottom - frontH * fillFraction.coerceIn(0f, 1f)),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = dash,
        )
    }
}
