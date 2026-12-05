package com.hyper.flow.ui.onboarding

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyper.flow.ui.splash.WaterDrop
import com.hyper.flow.ui.theme.HfColors
import kotlin.math.PI
import kotlinx.coroutines.launch

private data class OnboardingPage(
    val title: String,
    val body: String,
    val icon: ImageVector?   // null = show the animated water drop
)

private val pages = listOf(
    OnboardingPage(
        "Know your water",
        "See tank level in percent, litres and centimetres, live, right from your phone.",
        null
    ),
    OnboardingPage(
        "Control the pump",
        "Switch between Automatic and Manual. The app shows when the device has actually accepted your command.",
        Icons.Outlined.PowerSettingsNew
    ),
    OnboardingPage(
        "Safe by design",
        "Overflow and dry-run protection run on the device itself, so your tank stays protected even if the phone or Wi-Fi drops.",
        Icons.Outlined.Shield
    ),
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == pages.lastIndex

    Column(
        Modifier
            .fillMaxSize()
            .background(HfColors.Background)
            .systemBarsPadding()
            .padding(24.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.End) {
            if (!isLast) {
                TextButton(onClick = onDone) { Text("Skip", color = HfColors.TextMuted) }
            }
        }

        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { index ->
            PageContent(pages[index])
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            repeat(pages.size) { i ->
                val selected = pagerState.currentPage == i
                val width by animateDpAsState(if (selected) 28.dp else 8.dp, label = "dot")
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .height(8.dp)
                        .width(width)
                        .clip(CircleShape)
                        .background(if (selected) HfColors.Aqua else HfColors.Surface)
                )
            }
        }

        Button(
            onClick = {
                if (isLast) onDone()
                else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = HfColors.Aqua,
                contentColor = HfColors.Background
            )
        ) {
            Text(if (isLast) "Get started" else "Next", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PageContent(page: OnboardingPage) {
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        0f, (2 * PI).toFloat(),
        infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "phase"
    )

    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(220.dp).clip(CircleShape).background(HfColors.Surface),
            contentAlignment = Alignment.Center
        ) {
            if (page.icon == null) {
                WaterDrop(level = 0.68f, phase = phase, size = 120.dp)
            } else {
                Icon(page.icon, contentDescription = null, tint = HfColors.Aqua, modifier = Modifier.size(96.dp))
            }
        }
        Spacer(Modifier.height(40.dp))
        Text(
            page.title,
            color = HfColors.TextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Text(
            page.body,
            color = HfColors.TextMuted,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}