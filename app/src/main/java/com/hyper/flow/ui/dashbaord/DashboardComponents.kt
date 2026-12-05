package com.hyper.flow.ui.dashboard

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.LevelBand
import com.hyper.flow.ui.theme.HfColors
import kotlin.math.PI
import kotlin.math.sin
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled

fun bandColor(s: DeviceState): Color = when {
    !s.sensorOk -> HfColors.TextMuted
    s.overflowFloatTripped -> HfColors.Danger
    s.band == LevelBand.LOW -> HfColors.Warning
    s.band == LevelBand.HIGH -> HfColors.Blue
    else -> HfColors.Aqua
}

fun bandLabel(s: DeviceState): String = when {
    !s.sensorOk -> "NO READING"
    s.band == LevelBand.LOW -> "LOW"
    s.band == LevelBand.HIGH -> "HIGH"
    else -> "MEDIUM"
}

@Composable
fun HfCard(
    modifier: Modifier = Modifier.fillMaxWidth(),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(HfColors.Surface).padding(16.dp),
        content = content
    )
}

@Composable
fun StatusChip(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
fun StatusRow(label: String, value: String, color: Color) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = HfColors.TextPrimary, fontSize = 15.sp)
        StatusChip(value, color)
    }
}

@Composable
fun Metric(label: String, value: String) {
    Column {
        Text(label, color = HfColors.TextMuted, fontSize = 12.sp)
        Text(value, color = HfColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TankGauge(level: Float, color: Color, modifier: Modifier = Modifier, markers: List<Int> = listOf(25, 50, 75)) {
    val animationsEnabled = rememberAnimationsEnabled()
    val phase = if (animationsEnabled) rememberInfiniteTransition(label = "wave").animateFloat(
        0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "phase"
    ) else null
    val animated by animateFloatAsState(level.coerceIn(0f, 1f), if (animationsEnabled) tween(900) else snap(), label = "level")
    val tankColor = HfColors.Track
    val markerColor = HfColors.TextPrimary.copy(alpha = 0.25f)

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val tank = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(w * 0.14f))) }
        val top = h * (1f - animated)
        val amp = h * 0.012f
        val wave = Path().apply {
            moveTo(0f, top)
            var x = 0f
            while (x <= w) {
                lineTo(x, top + sin(x / w * 2 * PI.toFloat() + (phase?.value ?: 0f)) * amp)
                x += 4f
            }
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }

        drawPath(tank, tankColor)
        clipPath(tank) {
            drawPath(
                wave,
                Brush.verticalGradient(
                    listOf(color, color.copy(alpha = 0.55f)), startY = top, endY = h + 1f
                )
            )
            markers.forEach { pct ->
                val y = h * (1f - pct / 100f)
                drawLine(markerColor, Offset(w * 0.78f, y), Offset(w, y), strokeWidth = 3f)
            }
        }
        drawPath(tank, color, style = Stroke(width = 4f))
    }
}
