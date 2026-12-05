package com.hyper.flow.ui.splash

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.hyper.flow.ui.theme.HfColors
import kotlin.math.PI
import kotlin.math.sin

/** level: 0f..1f, phase: wave offset in radians (animate it for motion). */
@Composable
fun WaterDrop(level: Float, phase: Float, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        val drop = Path().apply {
            moveTo(w / 2, 0f)
            cubicTo(w * 0.85f, h * 0.35f, w, h * 0.55f, w, h * 0.68f)
            cubicTo(w, h * 0.87f, w * 0.78f, h, w / 2, h)
            cubicTo(w * 0.22f, h, 0f, h * 0.87f, 0f, h * 0.68f)
            cubicTo(0f, h * 0.55f, w * 0.15f, h * 0.35f, w / 2, 0f)
            close()
        }

        val top = h * (1f - level.coerceIn(0f, 1f))
        val amp = h * 0.03f
        val wave = Path().apply {
            moveTo(0f, top)
            var x = 0f
            while (x <= w) {
                lineTo(x, top + sin(x / w * 2 * PI.toFloat() * 1.5f + phase) * amp)
                x += 4f
            }
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }

        clipPath(drop) {
            drawPath(
                wave,
                Brush.verticalGradient(
                    listOf(HfColors.Aqua, HfColors.Blue),
                    startY = top, endY = h
                )
            )
        }
        drawPath(drop, HfColors.Aqua, style = Stroke(width = w * 0.035f))
    }
}