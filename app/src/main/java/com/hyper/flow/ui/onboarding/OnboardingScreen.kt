package com.hyper.flow.ui.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hyper.flow.ui.dashboard.pressScale
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.splash.WaterDrop
import com.hyper.flow.ui.theme.HfResponsiveContainer
import com.hyper.flow.ui.theme.HyperFlowTheme
import kotlinx.coroutines.launch
import kotlin.math.PI

private data class OnboardingPage(
    val title: String,
    val body: String,
    val icon: ImageVector?,
)

private val pages = listOf(
    OnboardingPage(
        title = "Monitor your tank live",
        body = "See water level percentage, volume in liters, remaining capacity, and estimated filling time for your rectangular tank.",
        icon = null,
    ),
    OnboardingPage(
        title = "Automatic & manual control",
        body = "Customize pump start and stop thresholds, or switch to manual mode with synchronized mobile and physical controls.",
        icon = Icons.Outlined.PowerSettingsNew,
    ),
    OnboardingPage(
        title = "Reliable alerts & recovery",
        body = "Stay informed with low-water, tank-full, ultrasonic sensor, and pump malfunction alerts—plus automatic power outage recovery.",
        icon = Icons.Outlined.NotificationsActive,
    ),
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val colors = HyperFlowTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == pages.lastIndex
    val ctaInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .systemBarsPadding(),
    ) {
        HfResponsiveContainer(maxWidth = 520.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isLast) {
                        TextButton(
                            onClick = onDone,
                            modifier = Modifier.testTag("onboarding_skip_button"),
                        ) {
                            Text("Skip", color = colors.textMuted)
                        }
                    }
                }

                HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { index ->
                    PageContent(pages[index], animationsEnabled)
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    repeat(pages.size) { i ->
                        val selected = pagerState.currentPage == i
                        val width by animateDpAsState(
                            targetValue = if (selected) 28.dp else 8.dp,
                            animationSpec = if (animationsEnabled) tween(220) else snap(),
                            label = "onboarding_dot",
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(8.dp)
                                .width(width)
                                .clip(CircleShape)
                                .background(if (selected) colors.primary else colors.border),
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isLast) onDone()
                        else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    },
                    interactionSource = ctaInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .pressScale(ctaInteraction)
                        .testTag("onboarding_primary_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = if (isLast) "Get Started" else "Next",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun PageContent(page: OnboardingPage, animationsEnabled: Boolean) {
    val colors = HyperFlowTheme.colors
    val phase = if (animationsEnabled && page.icon == null) {
        rememberInfiniteTransition(label = "onboarding_wave").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
            label = "onboarding_phase",
        )
    } else {
        null
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(204.dp),
            shape = CircleShape,
            color = colors.surface,
            border = BorderStroke(1.dp, colors.border),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (page.icon == null) {
                    WaterDrop(level = 0.68f, phase = phase?.value ?: 0f, size = 112.dp)
                } else {
                    Icon(
                        imageVector = page.icon,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(84.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(36.dp))
        Text(
            text = page.title,
            color = colors.textPrimary,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = page.body,
            color = colors.textMuted,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}