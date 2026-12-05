package com.hyper.flow.ui.demo

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.hyper.flow.ui.theme.HfColors

@Composable
fun DemoIndicator(enabled: Boolean, kind: DemoIndicatorKind, modifier: Modifier = Modifier) {
    if (!enabled) return
    val label = when (kind) {
        DemoIndicatorKind.DASHBOARD -> "DEMO · SIMULATED DATA"
        DemoIndicatorKind.PUMP -> "SIMULATED DATA"
        DemoIndicatorKind.ALERTS -> "SIMULATED DATA · In-app notifications"
        DemoIndicatorKind.TANK -> "DEMO MODE · simulated"
        DemoIndicatorKind.HISTORY -> "SIMULATED DATA · Local history"
    }
    Text(label, color = HfColors.Warning, modifier = modifier)
}
