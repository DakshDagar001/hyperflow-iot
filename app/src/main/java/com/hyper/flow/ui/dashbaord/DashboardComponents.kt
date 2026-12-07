package com.hyper.flow.ui.dashboard

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.LevelBand
import com.hyper.flow.device.TankShape
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowColorPalette
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.JetBrainsMonoFamily
import kotlin.math.PI
import kotlin.math.sin

fun bandColor(s: DeviceState): Color = when {
    !s.sensorOk -> HfColors.TextMuted
    s.levelPct <= s.config.criticalLowPct -> HfColors.Danger
    s.band == LevelBand.LOW -> HfColors.Warning
    s.band == LevelBand.HIGH -> HfColors.Blue
    else -> HfColors.Aqua
}

fun bandLabel(s: DeviceState): String = when {
    !s.sensorOk -> "Sensor Error"
    s.levelPct <= s.config.criticalLowPct -> "Critical Low"
    s.band == LevelBand.LOW -> "Low Water"
    s.band == LevelBand.HIGH -> "Tank Full"
    else -> "Optimal"
}

fun levelAccentColor(
    levelPct: Float?,
    sensorOk: Boolean,
    lowWarnPct: Int,
    criticalLowPct: Int,
    highWarnPct: Int,
    colors: HyperFlowColorPalette,
): Color = when {
    !sensorOk || levelPct == null || !levelPct.isFinite() -> colors.textMuted
    levelPct <= criticalLowPct -> colors.danger
    levelPct <= lowWarnPct -> colors.warning
    levelPct >= highWarnPct -> colors.secondary
    else -> colors.primary
}

fun levelBandText(
    levelPct: Float?,
    sensorOk: Boolean,
    lowWarnPct: Int,
    criticalLowPct: Int,
    highWarnPct: Int,
): String = when {
    !sensorOk -> "Sensor Error"
    levelPct == null || !levelPct.isFinite() -> "No Reading"
    levelPct <= criticalLowPct -> "Critical Low"
    levelPct <= lowWarnPct -> "Low Water"
    levelPct >= highWarnPct -> "Tank Full"
    else -> "Optimal"
}

@Composable
fun HfCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    HfSurfaceCard(modifier = modifier.fillMaxWidth(), content = content)
}

@Composable
fun StatusChip(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun StatusRow(label: String, value: String, color: Color) {
    val colors = HyperFlowTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
        StatusChip(value, color)
    }
}

@Composable
fun Metric(label: String, value: String, emphasis: Boolean = false) {
    val colors = HyperFlowTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
        Text(
            text = value,
            color = if (emphasis) colors.primary else colors.textPrimary,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Shape-aware water tank visualization that automatically matches the configured tank geometry
 * (Rectangular or vertical-axis Cylindrical) with smooth transitions.
 */
@Composable
fun TankLevelVisual(
    shape: TankShape,
    levelPct: Float?,
    sensorOk: Boolean,
    accentColor: Color,
    pumpOnPct: Int,
    pumpOffPct: Int,
    isFilling: Boolean,
    modifier: Modifier = Modifier,
) {
    Crossfade(targetState = shape, label = "dashboard_tank_shape_visual", modifier = modifier) { currentShape ->
        when (currentShape) {
            TankShape.RECTANGULAR -> RectangularTankVisual(
                levelPct = levelPct,
                sensorOk = sensorOk,
                accentColor = accentColor,
                pumpOnPct = pumpOnPct,
                pumpOffPct = pumpOffPct,
                isFilling = isFilling,
                modifier = Modifier.fillMaxSize(),
            )
            TankShape.CYLINDRICAL -> CylindricalTankVisual(
                levelPct = levelPct,
                sensorOk = sensorOk,
                accentColor = accentColor,
                pumpOnPct = pumpOnPct,
                pumpOffPct = pumpOffPct,
                isFilling = isFilling,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Animated vertical-axis cylindrical water tank visualization with perspective top/bottom ellipses,
 * dual-layer wave motion, elliptical water surface meniscus, threshold guides, and center readout.
 */
@Composable
fun CylindricalTankVisual(
    levelPct: Float?,
    sensorOk: Boolean,
    accentColor: Color,
    pumpOnPct: Int,
    pumpOffPct: Int,
    isFilling: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()
    val validLevel = if (sensorOk && levelPct != null && levelPct.isFinite()) {
        (levelPct / 100f).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedLevel by animateFloatAsState(
        targetValue = validLevel,
        animationSpec = if (animationsEnabled) tween(800, easing = FastOutSlowInEasing) else snap(),
        label = "cyl_tank_fill_level",
    )

    val waveDuration = if (isFilling) 1400 else 2400
    val infiniteTransition = rememberInfiniteTransition(label = "cyl_tank_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(waveDuration, easing = LinearEasing)),
        label = "cyl_tank_wave_phase",
    )

    val tankChamberBg = colors.track
    val tankOutline = colors.border
    val onMarkerColor = colors.warning
    val offMarkerColor = colors.success
    val glassHighlight = if (colors.isDark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.45f)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val insetX = 6.dp.toPx()
            val insetY = 4.dp.toPx()
            val cylW = w - insetX * 2
            val ellipseH = (cylW * 0.24f).coerceIn(18.dp.toPx(), 28.dp.toPx())
            val halfE = ellipseH / 2f
            val topCenterY = insetY + halfE
            val bottomCenterY = h - insetY - halfE
            val bodyH = (bottomCenterY - topCenterY).coerceAtLeast(24f)
            val left = insetX
            val right = w - insetX

            val cylPath = Path().apply {
                moveTo(left, topCenterY)
                arcTo(
                    rect = Rect(left, topCenterY - halfE, right, topCenterY + halfE),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = 180f,
                    forceMoveTo = false,
                )
                lineTo(right, bottomCenterY)
                arcTo(
                    rect = Rect(left, bottomCenterY - halfE, right, bottomCenterY + halfE),
                    startAngleDegrees = 0f,
                    sweepAngleDegrees = 180f,
                    forceMoveTo = false,
                )
                close()
            }

            // Cylinder backdrop with subtle horizontal curvature shading
            drawPath(
                path = cylPath,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        tankChamberBg,
                        tankChamberBg.copy(alpha = 0.55f),
                        tankChamberBg,
                    ),
                    startX = left,
                    endX = right,
                ),
            )

            clipPath(cylPath) {
                if (animatedLevel > 0.002f) {
                    val waterY = bottomCenterY - bodyH * animatedLevel
                    val amp = if (animationsEnabled) {
                        (if (isFilling) 7.dp else 4.5.dp).toPx() *
                            (1f - kotlin.math.abs(animatedLevel - 0.5f) * 0.7f).coerceIn(0.6f, 1f)
                    } else {
                        0f
                    }
                    val p = if (animationsEnabled) phase else 0f

                    // Back depth wave
                    val backWave = Path().apply {
                        moveTo(left, waterY)
                        var x = left
                        while (x <= right + 4f) {
                            val norm = (x - left) / cylW
                            val y = waterY + sin(norm * 2f * PI.toFloat() - p * 0.9f + 1.4f) * (amp * 0.85f)
                            lineTo(x, y)
                            x += 4f
                        }
                        lineTo(right, bottomCenterY + halfE)
                        lineTo(left, bottomCenterY + halfE)
                        close()
                    }
                    drawPath(path = backWave, color = accentColor.copy(alpha = 0.34f))

                    // Foreground water column
                    val frontWave = Path().apply {
                        moveTo(left, waterY)
                        var x = left
                        while (x <= right + 4f) {
                            val norm = (x - left) / cylW
                            val y = waterY + sin(norm * 2.2f * PI.toFloat() + p) * amp
                            lineTo(x, y)
                            x += 4f
                        }
                        lineTo(right, bottomCenterY + halfE)
                        lineTo(left, bottomCenterY + halfE)
                        close()
                    }
                    drawPath(
                        path = frontWave,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.92f),
                                colors.secondary.copy(alpha = 0.84f),
                            ),
                            startY = waterY,
                            endY = bottomCenterY + halfE,
                        ),
                    )

                    if (animationsEnabled && isFilling) {
                        val travel = (p / (2f * PI.toFloat()))
                        for (b in 0..2) {
                            val frac = (travel + b * 0.33f) % 1f
                            val bx = left + cylW * (0.28f + b * 0.22f)
                            val by = (bottomCenterY - (bottomCenterY - waterY) * frac).coerceAtLeast(waterY + 6f)
                            drawCircle(
                                color = Color.White.copy(alpha = 0.32f * (1f - frac)),
                                radius = (2.2f + b * 0.6f).dp.toPx(),
                                center = Offset(bx, by),
                            )
                        }
                    }

                    // Subtle elliptical surface meniscus for cylindrical depth
                    drawOval(
                        color = Color.White.copy(alpha = if (colors.isDark) 0.16f else 0.28f),
                        topLeft = Offset(left + 2.dp.toPx(), waterY - halfE * 0.55f),
                        size = Size(cylW - 4.dp.toPx(), ellipseH * 0.55f),
                    )
                }

                // Dashed Pump ON / OFF threshold guides
                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                val onY = bottomCenterY - bodyH * (pumpOnPct.coerceIn(0, 100) / 100f)
                val offY = bottomCenterY - bodyH * (pumpOffPct.coerceIn(0, 100) / 100f)
                drawLine(
                    color = onMarkerColor.copy(alpha = 0.72f),
                    start = Offset(left + 6.dp.toPx(), onY),
                    end = Offset(right - 6.dp.toPx(), onY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = dash,
                )
                drawLine(
                    color = offMarkerColor.copy(alpha = 0.72f),
                    start = Offset(left + 6.dp.toPx(), offY),
                    end = Offset(right - 6.dp.toPx(), offY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = dash,
                )

                // Curved vertical cylinder highlight
                drawLine(
                    color = glassHighlight,
                    start = Offset(left + cylW * 0.18f, topCenterY + halfE),
                    end = Offset(left + cylW * 0.18f, bottomCenterY - 6.dp.toPx()),
                    strokeWidth = 3.5.dp.toPx(),
                )
            }

            val outlineColor = if (sensorOk) accentColor.copy(alpha = 0.58f) else tankOutline
            val stroke = Stroke(width = 2.dp.toPx())

            // Cylinder outer rim and walls
            drawLine(outlineColor, Offset(left, topCenterY), Offset(left, bottomCenterY), 2.dp.toPx())
            drawLine(outlineColor, Offset(right, topCenterY), Offset(right, bottomCenterY), 2.dp.toPx())
            drawArc(
                color = outlineColor,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(left, bottomCenterY - halfE),
                size = Size(cylW, ellipseH),
                style = stroke,
            )
            // Top elliptical lid/rim
            drawOval(
                color = tankChamberBg.copy(alpha = 0.35f),
                topLeft = Offset(left, topCenterY - halfE),
                size = Size(cylW, ellipseH),
            )
            drawOval(
                color = outlineColor,
                topLeft = Offset(left, topCenterY - halfE),
                size = Size(cylW, ellipseH),
                style = stroke,
            )
        }

        // High-contrast center percentage pill
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (colors.isDark) colors.background.copy(alpha = 0.68f)
                    else colors.surface.copy(alpha = 0.86f),
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (sensorOk && levelPct != null && levelPct.isFinite()) {
                AnimatedNumber(
                    value = levelPct,
                    decimals = 0,
                    color = colors.textPrimary,
                    fontSize = 28.sp,
                    suffix = "%",
                )
            } else {
                Text(
                    text = "--%",
                    color = colors.textMuted,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMonoFamily,
                )
            }
        }
    }
}

/**
 * Commercial-grade animated rectangular water tank visualization with dual-layer wave motion,
 * dashed Pump ON / Pump OFF threshold markers, glass highlight, and crisp center readout.
 */
@Composable
fun RectangularTankVisual(
    levelPct: Float?,
    sensorOk: Boolean,
    accentColor: Color,
    pumpOnPct: Int,
    pumpOffPct: Int,
    isFilling: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()
    val validLevel = if (sensorOk && levelPct != null && levelPct.isFinite()) {
        (levelPct / 100f).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedLevel by animateFloatAsState(
        targetValue = validLevel,
        animationSpec = if (animationsEnabled) tween(800, easing = FastOutSlowInEasing) else snap(),
        label = "tank_fill_level",
    )

    val waveDuration = if (isFilling) 1400 else 2400
    val infiniteTransition = rememberInfiniteTransition(label = "tank_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(waveDuration, easing = LinearEasing)),
        label = "tank_wave_phase",
    )

    val tankChamberBg = colors.track
    val tankOutline = colors.border
    val onMarkerColor = colors.warning
    val offMarkerColor = colors.success
    val glassHighlight = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.45f)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val inset = 3.dp.toPx()
            val innerW = w - inset * 2
            val innerH = h - inset * 2
            val radius = 16.dp.toPx()

            val tankPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = inset,
                        top = inset,
                        right = w - inset,
                        bottom = h - inset,
                        cornerRadius = CornerRadius(radius, radius),
                    ),
                )
            }

            // Chamber backdrop
            drawPath(
                path = tankPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        tankChamberBg.copy(alpha = 0.55f),
                        tankChamberBg,
                    ),
                ),
            )

            clipPath(tankPath) {
                if (animatedLevel > 0.002f) {
                    val topY = inset + innerH * (1f - animatedLevel)
                    val amp = if (animationsEnabled) {
                        (if (isFilling) 7.5.dp else 4.8.dp).toPx() *
                            (1f - kotlin.math.abs(animatedLevel - 0.5f) * 0.7f).coerceIn(0.6f, 1f)
                    } else {
                        0f
                    }
                    val p = if (animationsEnabled) phase else 0f

                    // Back depth wave
                    val backWave = Path().apply {
                        moveTo(inset, topY)
                        var x = inset
                        while (x <= w - inset + 4f) {
                            val norm = (x - inset) / innerW
                            val y = topY + sin(norm * 2f * PI.toFloat() - p * 0.9f + 1.4f) * (amp * 0.85f)
                            lineTo(x, y)
                            x += 4f
                        }
                        lineTo(w - inset, h - inset)
                        lineTo(inset, h - inset)
                        close()
                    }
                    drawPath(
                        path = backWave,
                        color = accentColor.copy(alpha = 0.34f),
                    )

                    // Foreground primary water body
                    val frontWave = Path().apply {
                        moveTo(inset, topY)
                        var x = inset
                        while (x <= w - inset + 4f) {
                            val norm = (x - inset) / innerW
                            val y = topY + sin(norm * 2.2f * PI.toFloat() + p) * amp
                            lineTo(x, y)
                            x += 4f
                        }
                        lineTo(w - inset, h - inset)
                        lineTo(inset, h - inset)
                        close()
                    }
                    drawPath(
                        path = frontWave,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.92f),
                                colors.secondary.copy(alpha = 0.84f),
                            ),
                            startY = topY,
                            endY = h - inset,
                        ),
                    )

                    if (animationsEnabled && isFilling) {
                        val travel = (p / (2f * PI.toFloat()))
                        for (b in 0..2) {
                            val frac = (travel + b * 0.33f) % 1f
                            val bx = inset + innerW * (0.28f + b * 0.22f)
                            val by = ((h - inset) - ((h - inset) - topY) * frac).coerceAtLeast(topY + 6f)
                            drawCircle(
                                color = Color.White.copy(alpha = 0.32f * (1f - frac)),
                                radius = (2.2f + b * 0.6f).dp.toPx(),
                                center = Offset(bx, by),
                            )
                        }
                    }
                }

                // Threshold guide lines (Pump ON & Pump OFF)
                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                val onY = inset + innerH * (1f - pumpOnPct.coerceIn(0, 100) / 100f)
                val offY = inset + innerH * (1f - pumpOffPct.coerceIn(0, 100) / 100f)

                drawLine(
                    color = onMarkerColor.copy(alpha = 0.72f),
                    start = Offset(inset + 6.dp.toPx(), onY),
                    end = Offset(w - inset - 6.dp.toPx(), onY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = dash,
                )
                drawLine(
                    color = offMarkerColor.copy(alpha = 0.72f),
                    start = Offset(inset + 6.dp.toPx(), offY),
                    end = Offset(w - inset - 6.dp.toPx(), offY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = dash,
                )

                // Subtle vertical glass reflection
                drawLine(
                    color = glassHighlight,
                    start = Offset(inset + innerW * 0.14f, inset + 14.dp.toPx()),
                    end = Offset(inset + innerW * 0.14f, h - inset - 14.dp.toPx()),
                    strokeWidth = 3.dp.toPx(),
                )
            }

            // Crisp architectural border
            drawPath(
                path = tankPath,
                color = if (sensorOk) accentColor.copy(alpha = 0.55f) else tankOutline,
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        // High-contrast center percentage pill
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (colors.isDark) colors.background.copy(alpha = 0.68f)
                    else colors.surface.copy(alpha = 0.86f),
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (sensorOk && levelPct != null && levelPct.isFinite()) {
                AnimatedNumber(
                    value = levelPct,
                    decimals = 0,
                    color = colors.textPrimary,
                    fontSize = 28.sp,
                    suffix = "%",
                )
            } else {
                Text(
                    text = "--%",
                    color = colors.textMuted,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMonoFamily,
                )
            }
        }
    }
}

/** Legacy alias preserved for smooth compatibility. */
@Composable
fun TankGauge(
    level: Float,
    color: Color,
    modifier: Modifier = Modifier,
    markers: List<Int> = listOf(25, 90),
) {
    RectangularTankVisual(
        levelPct = level * 100f,
        sensorOk = level.isFinite(),
        accentColor = color,
        pumpOnPct = markers.firstOrNull() ?: 25,
        pumpOffPct = markers.getOrNull(1) ?: 90,
        isFilling = false,
        modifier = modifier,
    )
}

/** Compact quick-action card with ripple, press scale, minimum touch target, and optional badge. */
@Composable
fun QuickActionCard(
    label: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeCount: Int = 0,
) {
    val colors = HyperFlowTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier.pressScale(interactionSource),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (badgeCount > 0) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(colors.danger),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (badgeCount > 9) "9+" else "$badgeCount",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Text(
                text = label,
                color = colors.textPrimary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
