package com.hyper.flow.ui.settings

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import com.hyper.flow.device.TankConfig
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.theme.HfColors

@Composable
fun DeveloperDemoSettings(config: TankConfig, vm: SettingsViewModel) {
    var showConfirm by remember { mutableStateOf(false) }
    HfCard(Modifier.fillMaxWidth()) {
        Text("Developer Options", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Demo Mode", color = HfColors.TextPrimary)
                Text("Developer testing only", color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = config.demoMode, onCheckedChange = { enabled -> if (enabled) showConfirm = true else vm.setDemoMode(false) })
        }
        if (config.demoMode) Text("DEMO MODE · simulated data only. No real device or pump is connected.", color = HfColors.Warning)
    }
    if (showConfirm) AlertDialog(
        onDismissRequest = { showConfirm = false },
        title = { Text("Enable Demo Mode?") },
        text = { Text("Demo Mode uses simulated information, does not connect to real hardware, does not operate a physical pump, and does not upload readings as real telemetry. A visible Demo Mode indicator will be shown.") },
        confirmButton = { TextButton(onClick = { showConfirm = false; vm.setDemoMode(true) }) { Text("Enable demo") } },
        dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Cancel") } }
    )
}
