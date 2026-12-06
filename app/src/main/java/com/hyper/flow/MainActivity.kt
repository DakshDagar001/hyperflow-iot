package com.hyper.flow

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.data.LegacyDatabaseCleanup
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.nav.AppNav
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.ThemeMode
import com.hyper.flow.ui.theme.ThemeViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        LegacyDatabaseCleanup.runOnce(applicationContext)
        val prefs = AppPrefs(applicationContext)
        lifecycleScope.launch {
            val repo = SettingsRepository(applicationContext)
            val settings = repo.config.first()
            SimulatedDevice.updateConfig(settings)
            SimulatedDevice.setDemoMode(BuildConfig.DEBUG && settings.demoMode)
            SimulatedDevice.setDeviceName(repo.deviceName.first())
            if (BuildConfig.DEBUG && settings.demoMode) SimulatedDevice.start()
        }
        setContent {
            val themeVm: ThemeViewModel = viewModel()
            val themeMode by themeVm.mode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            SideEffect {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            HyperFlowTheme(themeMode = themeMode) {
                AppNav(prefs)
            }
        }
    }
}
