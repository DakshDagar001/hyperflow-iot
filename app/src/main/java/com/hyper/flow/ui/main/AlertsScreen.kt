package com.hyper.flow.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.device.Severity
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.ui.dashboard.HfCard
import com.hyper.flow.ui.dashboard.staggerIn
import com.hyper.flow.ui.theme.HfColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AlertsScreen(onBack: () -> Unit, vm: AlertsViewModel = viewModel()) {
    val s by SimulatedDevice.state.collectAsState()
    val events by vm.filtered.collectAsState(); val filter by vm.severity.collectAsState(); val unread by vm.unreadCount.collectAsState()
    val fmt = remember(s.config.timeFormat) { SimpleDateFormat(if (s.config.timeFormat == com.hyper.flow.device.TimeFormat.TWELVE_HOUR) "MMM d, h:mm:ss a" else "MMM d, HH:mm:ss", Locale.getDefault()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = HfColors.Aqua) }
            Text("Alerts", color = HfColors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        }
        if (s.simulated || events.any { it.simulated }) Text("SIMULATED DATA · In-app notifications", color = HfColors.Warning)
        HfCard(Modifier.fillMaxWidth().staggerIn(0)) {
            Text("Active alerts", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            val active = if (s.simulated) s.alerts else emptyList()
            if (active.isEmpty()) Text("No active alerts", color = HfColors.Success)
            active.forEach { a -> Text("${a.title}\n${a.detail}", color = if (a.severity == Severity.CRITICAL) HfColors.Danger else HfColors.Warning, modifier = Modifier.padding(vertical = 6.dp)) }
        }
        HfCard(Modifier.fillMaxWidth().staggerIn(1)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Notification history · $unread unread", color = HfColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = vm::markAllRead, enabled = unread > 0) { Text("Mark all read") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("All", "Info", "Warning", "Critical").forEach { level -> FilterChip(filter == level, { vm.setFilter(level) }, label = { Text(level) }) }
            }
            TextButton(onClick = vm::clearResolved) { Text("Clear resolved") }
            if (events.isEmpty()) Text("No notifications in the last 30 days.", color = HfColors.TextMuted)
            events.forEach { event ->
                val color = when (event.severity) { "CRITICAL" -> HfColors.Danger; "WARNING" -> HfColors.Warning; else -> HfColors.Aqua }
                Column(Modifier.fillMaxWidth().clickable(enabled = !event.isRead) { vm.markRead(event.id) }.padding(vertical = 8.dp)) {
                    Text("${if (event.isRead) "" else "• "}${event.title}", color = color, style = MaterialTheme.typography.bodyLarge)
                    Text(event.description, color = HfColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                    Text("${fmt.format(Date(event.timestamp))} · ${event.severity.lowercase()}${if (event.resolved) " · resolved" else ""}", color = HfColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
