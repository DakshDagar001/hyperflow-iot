package com.hyper.flow.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.theme.HyperFlowTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val colors = HyperFlowTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()
    val fill = remember { Animatable(if (animationsEnabled) 0f else 0.85f) }
    val fade = remember { Animatable(if (animationsEnabled) 0f else 1f) }

    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) {
            fill.snapTo(0.85f)
            fade.snapTo(1f)
            delay(350)
            onFinished()
        } else {
            launch { fade.animateTo(1f, tween(450)) }
            fill.animateTo(0.92f, tween(1050, easing = FastOutSlowInEasing))
            delay(200)
            onFinished()
        }
    }

    val phase = if (animationsEnabled) {
        rememberInfiniteTransition(label = "splash_wave").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
            label = "splash_phase",
        )
    } else {
        null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.alpha(fade.value),
        ) {
            WaterDrop(level = fill.value, phase = phase?.value ?: 0f, size = 112.dp)
            Spacer(Modifier.height(24.dp))
            Text(
                text = "HyperFlow",
                color = colors.textPrimary,
                style = MaterialTheme.typography.displaySmall,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Smart water tank & pump automation",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}