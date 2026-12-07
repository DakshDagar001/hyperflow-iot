package com.hyper.flow.ui.main

import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hyper.flow.R
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.ui.dashboard.HomeScreen
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.pump.PumpScreen
import com.hyper.flow.ui.settings.SettingsScreen
import com.hyper.flow.ui.theme.HfResponsiveContainer
import com.hyper.flow.ui.theme.HyperFlowTheme

object MainRoute {
    const val DASHBOARD = "tab_dashboard"
    const val PUMP = "tab_pump"
    const val TANK = "tab_tank"
    const val ALERTS = "tab_alerts"
    const val SETTINGS = "tab_settings"
}

private data class MainTab(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val primaryTabs = listOf(
    MainTab(
        route = MainRoute.DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_dashboard",
    ),
    MainTab(
        route = MainRoute.PUMP,
        labelRes = R.string.nav_pump,
        selectedIcon = Icons.Filled.PowerSettingsNew,
        unselectedIcon = Icons.Outlined.PowerSettingsNew,
        testTag = "nav_pump",
    ),
    MainTab(
        route = MainRoute.TANK,
        labelRes = R.string.nav_tank,
        selectedIcon = Icons.Filled.WaterDrop,
        unselectedIcon = Icons.Outlined.WaterDrop,
        testTag = "nav_tank",
    ),
    MainTab(
        route = MainRoute.ALERTS,
        labelRes = R.string.nav_alerts,
        selectedIcon = Icons.Filled.Notifications,
        unselectedIcon = Icons.Outlined.Notifications,
        testTag = "nav_alerts",
    ),
    MainTab(
        route = MainRoute.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    ),
)

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun MainShell(
    onLogout: () -> Unit,
    onPairDevice: () -> Unit = {},
    onUpdateWifi: () -> Unit = {},
    alertsVm: AlertsViewModel = viewModel(),
    cloudVm: CloudViewModel = viewModel(),
) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: MainRoute.DASHBOARD
    val colors = HyperFlowTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()

    val demoState by SimulatedDevice.state.collectAsState()
    val demoUnread by alertsVm.unreadCount.collectAsState()
    val hardwareStatus by cloudVm.selectedStatus.collectAsState()
    val hardwareEvents by cloudVm.hardwareEvents.collectAsState()
    val importantFaults = hardwareStatus?.faultCodes.orEmpty().filterNot {
        it in setOf("FLOAT_SWITCHES_NOT_INSTALLED", "FLOAT_POLARITY_UNVERIFIED", "RELAY_CONFIG_UNVERIFIED", "TIME_NOT_SYNCED")
    }
    val alertBadgeCount = if (demoState.simulated) {
        maxOf(demoState.alerts.size, demoUnread)
    } else {
        importantFaults.size.takeIf { it > 0 }
            ?: hardwareEvents.count { it.isAlert && it.category !in setOf("SAFETY_EVENT", "SOURCE_TANK_EMPTY", "OVERFLOW_WARNING") }.coerceAtMost(99)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        val useNavRail = maxWidth >= 680.dp

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = colors.surface,
                    windowInsets = WindowInsets.safeDrawing,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    Spacer(Modifier.height(12.dp))
                    primaryTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        val label = stringResource(tab.labelRes)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { nav.navigateToTab(tab.route) },
                            modifier = Modifier.testTag(tab.testTag),
                            icon = {
                                TabIconWithBadge(
                                    icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    label = label,
                                    badgeCount = if (tab.route == MainRoute.ALERTS) alertBadgeCount else 0,
                                )
                            },
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = colors.primary,
                                selectedTextColor = colors.primary,
                                indicatorColor = colors.primaryContainer,
                                unselectedIconColor = colors.textMuted,
                                unselectedTextColor = colors.textMuted,
                            ),
                        )
                    }
                }
                VerticalDivider(thickness = 1.dp, color = colors.border)
                Scaffold(
                    containerColor = colors.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                ) { padding ->
                    MainNavContent(
                        nav = nav,
                        onLogout = onLogout,
                        onPairDevice = onPairDevice,
                        onUpdateWifi = onUpdateWifi,
                        animationsEnabled = animationsEnabled,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = colors.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    Column {
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        NavigationBar(
                            containerColor = colors.surface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars,
                        ) {
                            primaryTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                val label = stringResource(tab.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { nav.navigateToTab(tab.route) },
                                    modifier = Modifier.testTag(tab.testTag),
                                    icon = {
                                        TabIconWithBadge(
                                            icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            label = label,
                                            badgeCount = if (tab.route == MainRoute.ALERTS) alertBadgeCount else 0,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.primary,
                                        selectedTextColor = colors.primary,
                                        indicatorColor = colors.primaryContainer,
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textMuted,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                MainNavContent(
                    nav = nav,
                    onLogout = onLogout,
                    onPairDevice = onPairDevice,
                    onUpdateWifi = onUpdateWifi,
                    animationsEnabled = animationsEnabled,
                    modifier = Modifier.padding(padding),
                )
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    icon: ImageVector,
    label: String,
    badgeCount: Int,
) {
    val colors = HyperFlowTheme.colors
    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = colors.danger,
                    contentColor = androidx.compose.ui.graphics.Color.White,
                ) {
                    Text(if (badgeCount > 9) "9+" else badgeCount.toString())
                }
            },
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = label)
    }
}

@Composable
private fun MainNavContent(
    nav: NavHostController,
    onLogout: () -> Unit,
    onPairDevice: () -> Unit,
    onUpdateWifi: () -> Unit,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        HfResponsiveContainer {
            NavHost(
                navController = nav,
                startDestination = MainRoute.DASHBOARD,
                enterTransition = {
                    if (animationsEnabled) fadeIn(tween(200)) else EnterTransition.None
                },
                exitTransition = {
                    if (animationsEnabled) fadeOut(tween(150)) else ExitTransition.None
                },
                popEnterTransition = {
                    if (animationsEnabled) fadeIn(tween(200)) else EnterTransition.None
                },
                popExitTransition = {
                    if (animationsEnabled) fadeOut(tween(150)) else ExitTransition.None
                },
            ) {
                composable(MainRoute.DASHBOARD) {
                    HomeScreen(
                        onAlerts = { nav.navigateToTab(MainRoute.ALERTS) },
                        onOpenPump = { nav.navigateToTab(MainRoute.PUMP) },
                        onOpenTank = { nav.navigateToTab(MainRoute.TANK) },
                        onPairDevice = onPairDevice,
                    )
                }
                composable(MainRoute.PUMP) {
                    PumpScreen(onPairDevice = onPairDevice)
                }
                composable(MainRoute.TANK) {
                    TankScreen(onEdit = { nav.navigateToTab(MainRoute.SETTINGS) })
                }
                composable(MainRoute.ALERTS) {
                    AlertsScreen(onBack = null)
                }
                composable(MainRoute.SETTINGS) {
                    SettingsScreen(
                        onLogout = onLogout,
                        onPairDevice = onPairDevice,
                        onUpdateWifi = onUpdateWifi,
                    )
                }
            }
        }
    }
}
