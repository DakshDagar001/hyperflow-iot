package com.hyper.flow.ui.dashboard

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay

@Composable
fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { AppPrefs(context.applicationContext) }
    val reduced by prefs.reducedMotion.collectAsState(initial = false)
    val systemEnabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) != 0f
        }.getOrDefault(true)
    }
    return systemEnabled && !reduced
}

/** Subtle fade + short vertical entrance, staggered lightly by index. Respects reduced motion. */
fun Modifier.staggerIn(index: Int): Modifier = composed {
    val progress = remember { Animatable(0f) }
    val enabled = rememberAnimationsEnabled()
    LaunchedEffect(enabled) {
        if (!enabled) {
            progress.snapTo(1f)
        } else {
            delay((index.coerceAtMost(6)) * 45L)
            progress.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
        }
    }
    this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18f
    }
}

/** Tactile micro-interaction that scales slightly while pressed. Respects reduced motion. */
fun Modifier.pressScale(interactionSource: InteractionSource): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val enabled = rememberAnimationsEnabled()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = if (enabled) {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
        } else {
            snap()
        },
        label = "press_scale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Tabular animated numeric readout that glides cleanly to updated values without layout jitter. */
@Composable
fun AnimatedNumber(
    value: Float,
    decimals: Int,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    suffix: String = "",
    fontWeight: FontWeight = FontWeight.Bold,
    fontFamily: FontFamily = JetBrainsMonoFamily,
) {
    val animationsEnabled = rememberAnimationsEnabled()
    val anim = remember { Animatable(value) }
    LaunchedEffect(value, animationsEnabled) {
        if (!value.isFinite()) return@LaunchedEffect
        if (animationsEnabled) {
            anim.animateTo(value, tween(600, easing = FastOutSlowInEasing))
        } else {
            anim.snapTo(value)
        }
    }
    val text by remember(decimals, suffix) {
        derivedStateOf {
            if (!anim.value.isFinite()) "--$suffix"
            else "%.${decimals}f".format(anim.value) + suffix
        }
    }
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        modifier = modifier,
    )
}

/** Lightweight status dot with draw-phase expanding ring. */
@Composable
fun PulseDot(color: Color, active: Boolean = true, modifier: Modifier = Modifier) {
    val animationsEnabled = rememberAnimationsEnabled()
    val progress = if (active && animationsEnabled) {
        rememberInfiniteTransition(label = "pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
            label = "p",
        )
    } else {
        null
    }

    Canvas(modifier.size(12.dp)) {
        val r = size.minDimension / 2f
        val p = progress?.value ?: 0f
        if (active && animationsEnabled) {
            drawCircle(color.copy(alpha = 0.32f * (1f - p)), radius = r * (0.45f + 0.55f * p))
        }
        drawCircle(color, radius = r * 0.48f)
    }
}

@Composable
fun DotPill(text: String, color: Color, pulse: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(start = 7.dp, end = 11.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulseDot(color, active = pulse)
        Spacer(Modifier.width(5.dp))
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
        )
    }
}

/** Soft pulsing warning/fault border drawn strictly in the draw phase. */
fun Modifier.pulsingBorder(color: Color, radius: Dp): Modifier = composed {
    val animationsEnabled = rememberAnimationsEnabled()
    val alpha = if (animationsEnabled) {
        rememberInfiniteTransition(label = "border").animateFloat(
            initialValue = 0.30f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "a",
        )
    } else {
        null
    }
    this.drawBehind {
        drawRoundRect(
            color = color.copy(alpha = alpha?.value ?: 0.75f),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(width = 1.75.dp.toPx()),
        )
    }
}
