package com.hyper.flow.ui.demo

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.hyper.flow.ui.theme.HfDemoModeBanner

@Composable
fun DemoIndicator(enabled: Boolean, kind: DemoIndicatorKind, modifier: Modifier = Modifier) {
    if (!enabled) return
    val label = when (kind) {
        DemoIndicatorKind.DASHBOARD -> "Demonstration Data · UI Preview"
        DemoIndicatorKind.PUMP -> "Demonstration Data · Simulated pump"
        DemoIndicatorKind.ALERTS -> "Demonstration Data · Simulated alerts"
        DemoIndicatorKind.TANK -> "Demonstration Data · Simulated level"
        DemoIndicatorKind.HISTORY -> "Demonstration Data · Local preview"
    }
    HfDemoModeBanner(label = label, modifier = modifier)
}
