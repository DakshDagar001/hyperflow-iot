package com.hyper.flow.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hyper.flow.device.TankConfig
import com.hyper.flow.ui.theme.HfDemoModeBanner
import com.hyper.flow.ui.theme.HfSurfaceCard
import com.hyper.flow.ui.theme.HyperFlowTheme

@Composable
fun DeveloperDemoSettings(config: TankConfig, vm: SettingsViewModel) {
    val colors = HyperFlowTheme.colors
    var showConfirm by remember { mutableStateOf(false) }

    HfSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Science, contentDescription = null, tint = colors.warning, modifier = Modifier.size(20.dp))
            Text("Full-App Demo Mode", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Simulate Entire App Locally", color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                Text("All screens, pump controls, alerts, and Safety PIN work normally — zero signals leave the app", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = config.demoMode,
                onCheckedChange = { enabled -> if (enabled) showConfirm = true else vm.setDemoMode(false) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.warning,
                    checkedThumbColor = colors.onPrimary,
                ),
                modifier = Modifier.testTag("settings_demo_mode_switch"),
            )
        }
        if (config.demoMode) {
            Spacer(Modifier.height(10.dp))
            HfDemoModeBanner(label = "Demo Mode Active · Zero external or hardware signals sent")
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Enable Full-App Demo Mode?") },
            text = {
                Text("Every screen, button, threshold, and Safety PIN prompt works identically to live operation, but strictly locally. Zero signals are sent to any physical pump, ESP8266, or cloud controller.")
            },
            confirmButton = {
                TextButton(onClick = { showConfirm = false; vm.setDemoMode(true) }) { Text("Enable Demo Mode") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            },
        )
    }
}
