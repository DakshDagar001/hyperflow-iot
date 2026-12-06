package com.hyper.flow.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.data.ThresholdValidator
import com.hyper.flow.device.MeasurementUnits
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.TankCalculations
import com.hyper.flow.device.TankConfig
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
import kotlin.math.roundToInt

private fun formatInputNumber(cm: Float, imperial: Boolean): String {
    val display = if (imperial) cm / 2.54f else cm
    val rounded = (display * 10f).roundToInt() / 10f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else "%.1f".format(rounded)
}

@Composable
fun TankScreen(
    onEdit: () -> Unit = {},
    settingsVm: SettingsViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val config by settingsVm.config.collectAsState()
    val demo by SimulatedDevice.state.collectAsState()
    val status by cloudVm.selectedStatus.collectAsState()

    val isImperial = config.measurementUnits == MeasurementUnits.IMPERIAL
    val distanceUnit = if (isImperial) "in" else "cm"
    val capacityUnit = if (isImperial) "gal" else "L"
    val toCmFactor = if (isImperial) 2.54f else 1f

    var tankName by remember(config) { mutableStateOf(config.name) }
    var lengthText by remember(config) { mutableStateOf(formatInputNumber(config.lengthCm, isImperial)) }
    var widthText by remember(config) { mutableStateOf(formatInputNumber(config.widthCm, isImperial)) }
    var heightText by remember(config) { mutableStateOf(formatInputNumber(config.heightCm, isImperial)) }
    var mountText by remember(config) { mutableStateOf(formatInputNumber(config.sensorMountingDistanceCm, isImperial)) }
    var emptyCalText by remember(config) { mutableStateOf(formatInputNumber(config.calibrationEmptyCm, isImperial)) }
    var fullCalText by remember(config) { mutableStateOf(formatInputNumber(config.calibrationFullCm, isImperial)) }

    var showCalibration by remember { mutableStateOf(false) }
    var justSaved by remember { mutableStateOf(false) }
    var showValidation by remember { mutableStateOf(false) }

    val parsedLengthCm = (lengthText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedWidthCm = (widthText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedHeightCm = (heightText.toFloatOrNull() ?: 0f) * toCmFactor
    val parsedMountCm = (mountText.toFloatOrNull() ?: -1f) * toCmFactor
    val parsedEmptyCalCm = (emptyCalText.toFloatOrNull() ?: -1f) * toCmFactor
    val parsedFullCalCm = (fullCalText.toFloatOrNull() ?: -1f) * toCmFactor

    val draftConfig = remember(
        config,
        tankName,
        parsedLengthCm,
        parsedWidthCm,
        parsedHeightCm,
        parsedMountCm,
        parsedEmptyCalCm,
        parsedFullCalCm,
    ) {
        val temp = config.copy(
            name = tankName.trim(),
            shape = TankShape.RECTANGULAR,
            lengthCm = parsedLengthCm,
            widthCm = parsedWidthCm,
            heightCm = parsedHeightCm,
            sensorMountingDistanceCm = parsedMountCm,
            calibrationEmptyCm = parsedEmptyCalCm,
            calibrationFullCm = parsedFullCalCm,
        )
        val computedCap = TankCalculations.capacityLitres(temp)
        temp.copy(capacityLitres = computedCap)
    }

    val validationErrors = remember(draftConfig) { ThresholdValidator.validate(draftConfig) }
    val tankFieldKeys = setOf("name", "lengthCm", "widthCm", "heightCm", "sensorMountingDistanceCm", "calibration")
    val relevantErrors = remember(validationErrors) { validationErrors.filterKeys { it in tankFieldKeys } }
    val hasChanges = remember(draftConfig, config) {
        draftConfig.name != config.name ||
            kotlin.math.abs(draftConfig.lengthCm - config.lengthCm) > 0.05f ||
            kotlin.math.abs(draftConfig.widthCm - config.widthCm) > 0.05f ||
            kotlin.math.abs(draftConfig.heightCm - config.heightCm) > 0.05f ||
            kotlin.math.abs(draftConfig.sensorMountingDistanceCm - config.sensorMountingDistanceCm) > 0.05f ||
            kotlin.math.abs(draftConfig.calibrationEmptyCm - config.calibrationEmptyCm) > 0.05f ||
            kotlin.math.abs(draftConfig.calibrationFullCm - config.calibrationFullCm) > 0.05f
    }

    LaunchedEffect(justSaved) {
        if (justSaved) {
            delay(2500)
            justSaved = false
        }
    }

    val previewCapacityL = draftConfig.capacityLitres
    val liveLevelPct = when {
        demo.simulated && demo.sensorOk && demo.levelPct.isFinite() -> demo.levelPct
        !demo.simulated && status?.ultrasonicStatus == "OK" -> status?.levelPct?.toFloat()
        else -> null
    }
    val currentVolumeL = if (previewCapacityL != null && liveLevelPct != null) {
        previewCapacityL * (liveLevelPct.coerceIn(0f, 100f) / 100f)
    } else {
        null
    }
    val remainingVolumeL = if (previewCapacityL != null && currentVolumeL != null) {
        (previewCapacityL - currentVolumeL).coerceAtLeast(0f)
    } else {
        null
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
                text = "Rectangular tank dimensions and live capacity calculation",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (demo.simulated) {
            HfDemoModeBanner(label = "Demo Mode · Local simulation — no external signals sent")
        }

        // Live Capacity & Rectangular Tank Schematic Card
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
                Column {
                    Text(
                        text = tankName.ifBlank { "Rectangular Tank" },
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Rectangular geometry",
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

            RectangularBlueprintCanvas(
                fillFraction = (liveLevelPct ?: 60f).coerceIn(0f, 100f) / 100f,
                hasLiveReading = liveLevelPct != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
            )

            Spacer(Modifier.height(10.dp))

            // Dimension summary line
            Text(
                text = "L ${lengthText.ifBlank { "—" }} × W ${widthText.ifBlank { "—" }} × H ${heightText.ifBlank { "—" }} $distanceUnit",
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
                    Metric(label = "Current Volume", value = formatVol(currentVolumeL))
                }
                Box(Modifier.weight(1f)) {
                    Metric(label = "Remaining", value = formatVol(remainingVolumeL))
                }
            }
        }

        // Rectangular Tank Dimensions Editor
        HfSurfaceCard(
            modifier = Modifier.fillMaxWidth().staggerIn(1),
        ) {
            HfSectionHeader(
                title = "Dimensions",
                subtitle = "Enter internal rectangular measurements in $distanceUnit",
            )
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
            Spacer(Modifier.height(10.dp))

            TankDimensionField(
                label = "Usable Water Height ($distanceUnit)",
                value = heightText,
                onValueChange = { heightText = it; showValidation = true },
                error = if (showValidation) relevantErrors["heightCm"] else null,
                testTag = "tank_height_input",
            )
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
                        text = "Measure from the ultrasonic sensor face to the water surface at empty (0%) and full (100%) levels.",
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
                            if (ok) justSaved = true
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
                    lengthText = formatInputNumber(config.lengthCm, isImperial)
                    widthText = formatInputNumber(config.widthCm, isImperial)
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
                    text = "Rectangular tank dimensions saved",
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
        supportingText = error?.let { { Text(it, color = colors.danger) } },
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
