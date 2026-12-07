package com.hyper.flow.ui.splash

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.hyper.flow.ui.theme.HfColors
import kotlin.math.PI
import kotlin.math.sin

/** Compact vector emblem used in headers, login, and branding badges. */
@Composable
fun HyperFlowLogo(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        drawCircle(
            brush = Brush.linearGradient(listOf(Color(0xFF0E2A47), Color(0xFF091727))),
            radius = w * 0.48f,
            center = Offset(w / 2f, h / 2f),
        )
        drawCircle(
            color = HfColors.Aqua.copy(alpha = 0.45f),
            radius = w * 0.46f,
            center = Offset(w / 2f, h / 2f),
            style = Stroke(width = w * 0.045f),
        )

        val drop = Path().apply {
            moveTo(w * 0.50f, h * 0.17f)
            cubicTo(w * 0.72f, h * 0.42f, w * 0.78f, h * 0.55f, w * 0.78f, h * 0.64f)
            cubicTo(w * 0.78f, h * 0.77f, w * 0.66f, h * 0.85f, w * 0.50f, h * 0.85f)
            cubicTo(w * 0.34f, h * 0.85f, w * 0.22f, h * 0.77f, w * 0.22f, h * 0.64f)
            cubicTo(w * 0.22f, h * 0.55f, w * 0.28f, h * 0.42f, w * 0.50f, h * 0.17f)
            close()
        }
        drawPath(
            drop,
            Brush.verticalGradient(listOf(Color(0xFF38BDF8), Color(0xFF0284C7))),
        )
        clipPath(drop) {
            val wave = Path().apply {
                moveTo(w * 0.20f, h * 0.63f)
                cubicTo(w * 0.35f, h * 0.55f, w * 0.50f, h * 0.70f, w * 0.80f, h * 0.60f)
                lineTo(w * 0.80f, h * 0.88f)
                lineTo(w * 0.20f, h * 0.88f)
                close()
            }
            drawPath(wave, Color(0xFF0369A1))
            val crest = Path().apply {
                moveTo(w * 0.24f, h * 0.63f)
                cubicTo(w * 0.37f, h * 0.56f, w * 0.52f, h * 0.69f, w * 0.76f, h * 0.60f)
            }
            drawPath(crest, Color(0xFF67E8F9), style = Stroke(width = w * 0.05f, cap = StrokeCap.Round))
        }
        drawPath(drop, Color(0xFFBAE6FD), style = Stroke(width = w * 0.03f))
    }
}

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