package com.hyper.flow.ui.dashboard

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import com.hyper.flow.data.AppPrefs

@Composable
fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    val reduced by AppPrefs(context).reducedMotion.collectAsState(initial = false)
    val systemEnabled = remember(context) { runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f }.getOrDefault(true) }
    return systemEnabled && !reduced
}

/** Fade + slide up, staggered by index. Runs once when the item first appears. */
@Composable
fun Modifier.staggerIn(index: Int): Modifier {
    val progress = remember { Animatable(0f) }
    val enabled = rememberAnimationsEnabled()
    LaunchedEffect(Unit) {
        if (!enabled) progress.snapTo(1f) else {
            delay(index * 70L)
            progress.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        }
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 36f
    }
}

/** Counts up on first show, then glides to new values. Recomposes only when the shown text changes. */
@Composable
fun AnimatedNumber(
    value: Float,
    decimals: Int,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    suffix: String = "",
    fontWeight: FontWeight = FontWeight.Bold
) {
    val animationsEnabled = rememberAnimationsEnabled()
    val anim = remember { Animatable(0f) }
    LaunchedEffect(value, animationsEnabled) { if (animationsEnabled) anim.animateTo(value, tween(700, easing = FastOutSlowInEasing)) else anim.snapTo(value) }
    val text by remember(decimals, suffix) { derivedStateOf { "%.${decimals}f".format(anim.value) + suffix } }
    Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight, modifier = modifier)
}

/** Status dot with an expanding ring. The animation only exists while [active]. */
@Composable
fun PulseDot(color: Color, active: Boolean = true, modifier: Modifier = Modifier) {
    val animationsEnabled = rememberAnimationsEnabled()
    val progress = if (active && animationsEnabled) {
        rememberInfiniteTransition(label = "pulse").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "p"
        )
    } else null

    Canvas(modifier.size(16.dp)) {
        val r = size.minDimension / 2
        val p = progress?.value ?: 0f   // read in the draw phase: no recomposition per frame
        if (active) drawCircle(color.copy(alpha = 0.35f * (1f - p)), radius = r * (0.45f + 0.55f * p))
        drawCircle(color, radius = r * 0.45f)
    }
}

@Composable
fun DotPill(text: String, color: Color, pulse: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PulseDot(color, active = pulse)
        Spacer(Modifier.width(4.dp))
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
    }
}

/** Soft red pulse around a tripped item. Drawn in the draw phase only. */
@Composable
fun Modifier.pulsingBorder(color: Color, radius: Dp): Modifier {
    val animationsEnabled = rememberAnimationsEnabled()
    val alpha = if (animationsEnabled) rememberInfiniteTransition(label = "border").animateFloat(
        0.25f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a"
    ) else null
    return this.drawBehind {
        drawRoundRect(
            color.copy(alpha = alpha?.value ?: 0.7f),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
