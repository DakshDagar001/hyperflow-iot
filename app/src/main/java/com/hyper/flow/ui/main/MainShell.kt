package com.hyper.flow.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hyper.flow.ui.dashboard.HomeScreen
import com.hyper.flow.ui.theme.HfColors
import com.hyper.flow.ui.pump.PumpScreen
import com.hyper.flow.ui.settings.SettingsScreen

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("tab_home", "Home", Icons.Outlined.Home),
    Tab("tab_tank", "Tank", Icons.Outlined.WaterDrop),
    Tab("tab_pump", "Pump", Icons.Outlined.PowerSettingsNew),
    Tab("tab_history", "History", Icons.Outlined.History),
    Tab("tab_settings", "Settings", Icons.Outlined.Settings),
)

@Composable
fun MainShell(onLogout: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route

    Scaffold(
        containerColor = HfColors.Background,
        bottomBar = {
          if (current != "alerts") NavigationBar(containerColor = HfColors.Surface) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HfColors.Background,
                            selectedTextColor = HfColors.Aqua,
                            indicatorColor = HfColors.Aqua,
                            unselectedIconColor = HfColors.TextMuted,
                            unselectedTextColor = HfColors.TextMuted
                        )
                    )
                }
            }
          }
    ) { padding ->
        NavHost(nav, startDestination = "tab_home", modifier = Modifier.padding(padding)) {
            composable("tab_home") { HomeScreen(onAlerts = { nav.navigate("alerts") }) }
            composable("tab_tank") { TankScreen(onEdit = { nav.navigate("tab_settings") }) }
            composable("tab_pump") { PumpScreen() }
            composable("tab_history") { HistoryScreen() }
            composable("tab_settings") { SettingsScreen(onLogout = onLogout) }
            composable("alerts") { AlertsScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

@Composable
fun ComingSoonScreen(
    title: String,
    description: String,
    extra: @Composable ColumnScope.() -> Unit = {}
) {
    Column(
        Modifier.fillMaxSize().background(HfColors.Background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, color = HfColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(description, color = HfColors.TextMuted, textAlign = TextAlign.Center)
        extra()
    }
}
